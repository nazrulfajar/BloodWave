"""Shared GitHub Actions build gates. All subprocess failures stop the job."""
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import zipfile

DIST = Path("dist")
FIXTURES = Path("codec fixtures")


def run(*args, **kwargs):
    print("+", *args, flush=True)
    return subprocess.run(args, check=True, **kwargs)


def check_sources():
    manifest = Path("package.blood").read_text(encoding="utf-8")
    if f'toolchain: "{os.environ["BLOOD_VERSION"]}"' not in manifest:
        raise SystemExit("CI and package.blood disagree on the Blood version")
    run("blood", "--version")
    run("blood", "pkg", "lock")
    run("blood", "check")
    result = subprocess.run(["blood", "test"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    print(result.stdout, flush=True)
    result.check_returncode()
    if not re.search(r"executed=[1-9]\d* .*failed=0 skipped=0 refused=0", result.stdout):
        raise SystemExit("Expected at least one test and no skipped or refused tests")
    # Blood also exits nonzero for warnings. Only tolerate that specific case.
    lint = subprocess.run(["blood", "lint", "--json"], stdout=subprocess.PIPE)
    report = json.loads(lint.stdout)
    for item in report["findings"]:
        if item["severity"] != "advice":
            span = item["span"]
            print(f'{span["file"]}:{span["line"]}: {item["rule"]}: {item["message"]}')
    print("lint:", {key: report[key] for key in ("errors", "warnings", "advice")})
    if report["errors"] or lint.returncode not in (0, 1) or (lint.returncode and not report["warnings"]):
        raise SystemExit("Blood lint failed")


def build_desktop(target):
    windows = target == "windows-x86_64"
    exe = DIST / ("bloodwave.exe" if windows else "bloodwave")
    run("blood", "build", "bloodwave.main", "-o", exe)
    run(exe, "--self-test")
    run(exe, "--engine-selftest")
    for flag, sample in (("--decode-check", "sample.webm"), ("--decode-check-aac", "sample.ts")):
        decoded = run(exe, flag, FIXTURES / sample, FIXTURES / "ref.wav",
                      stdout=subprocess.PIPE, text=True)
        print(decoded.stdout)
        # Two seconds at 48 kHz stereo; allow AAC priming/lag, reject short decodes.
        count = re.search(r"frames=(\d+)", decoded.stdout)
        if not count or int(count[1]) < 172800:
            raise SystemExit(f"Incomplete decode: {sample}")
    return [exe]


def build_mobile(target):
    ios = target == "ios-arm64"
    library = DIST / ("libbloodwave.a" if ios else "libbloodwave.so")
    header = DIST / "bloodwave.h"
    run("blood", "build", "bloodwave.mobile", "--target", target,
        "--emit", "staticlib" if ios else "cdylib", "--emit-header", header, "-o", library)
    if ios:
        run("lipo", library, "-verify_arch", "arm64")
        nm = ["nm", "-gU"]
    else:
        elf = run("readelf", "-h", library, stdout=subprocess.PIPE, text=True).stdout
        if "AArch64" not in elf or "ELF64" not in elf:
            raise SystemExit("Expected an AArch64 ELF64 library")
        nm = ["nm", "-D", "--defined-only"]
    symbols = run(*nm, library, stdout=subprocess.PIPE, text=True).stdout
    declarations = header.read_text(encoding="utf-8")
    for symbol in ("bw_version_code", "bw_active_line", "bw_mobile", "bw_next"):
        name = "_" + symbol if ios else symbol
        if not re.search(rf"\bT\s+{name}$", symbols, re.MULTILINE) or symbol not in declarations:
            raise SystemExit(f"Missing public export or declaration: {symbol}")
    return [library, header]


def package(target, files):
    staging = Path("staging")
    staging.mkdir()
    for path in [*files, Path("README.md"), Path("LICENSE")]:
        shutil.copy2(path, staging / path.name)
    for codec in ("opus", "faad"):
        shutil.copy2(f"native/vendor/{codec}/COPYING", staging / f"COPYING-{codec}")
    archive = shutil.make_archive(str(DIST / f"bloodwave-{target}"),
                                  "zip" if target.startswith("windows") else "gztar", staging)
    if archive.endswith(".zip"):
        with zipfile.ZipFile(archive) as z:
            if z.testzip():
                raise SystemExit("Damaged ZIP")
            names = set(z.namelist())
    else:
        with tarfile.open(archive) as tar:
            names = {Path(entry.name).name for entry in tar if entry.isfile() and entry.size}
    if names != {p.name for p in staging.iterdir()}:
        raise SystemExit(f"Incomplete archive: {archive}")


if __name__ == "__main__":
    target = sys.argv[1]
    DIST.mkdir(exist_ok=True)
    check_sources()
    if target == "android-arm64":
        package(target, build_mobile(target))
    else:
        package(target, build_desktop(target))
        if target == "macos-arm64":
            build_mobile("ios-arm64")
