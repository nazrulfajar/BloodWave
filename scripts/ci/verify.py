"""Shared GitHub Actions build gates. All subprocess failures stop the job."""
import hashlib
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
    if target == "linux-x86_64":
        lib = DIST / "libwgpu_native.so"
        shutil.copy2(Path(os.environ["RUNNER_TEMP"]) / "wgpu/lib" / lib.name, lib)
        run("patchelf", "--set-rpath", "$ORIGIN", exe)
        linked = run("ldd", exe, capture_output=True, text=True).stdout
        if str(lib.resolve()) not in linked or "not found" in linked:
            raise SystemExit(f"Linux renderer did not link to the bundled library:\n{linked}")
        return [exe, lib, Path("platforms/linux/LICENSE-wgpu-native")]
    return [exe]


def check_waveui():
    # Compile the shared screen without desktop State, audio, networking or host code.
    root = Path(os.environ["RUNNER_TEMP"]) / "bw-ui"
    source = root / "src"
    source.mkdir(parents=True)
    shutil.copy2("scripts/ci/waveui/package.blood", root)
    for directory in ("waveui", "ui"):
        shutil.copytree(Path("src") / directory, source / directory)
    for name in ("track.blood", "media.blood"):
        shutil.copy2(Path("src/core") / name, source / name)
    run("blood", "pkg", "lock", cwd=root)
    run("blood", "test", cwd=root)


def mobile_package():
    # Isolate the portable core: linking the desktop pkg/ui host into a
    # UIKit binary would require desktop window and renderer symbols.
    root = Path(os.environ["RUNNER_TEMP"]) / "bw-core"
    source = root / "src"
    source.mkdir(parents=True)
    manifest = Path("platforms/mobile/package.blood")
    if f'toolchain: "{os.environ["BLOOD_VERSION"]}"' not in manifest.read_text():
        raise SystemExit("Update the mobile Blood toolchain pin")
    shutil.copy2(manifest, root)
    for directory in ("core", "mobile"):
        shutil.copytree(Path("src") / directory, source / directory)
    # Test the sizing rules in the mobile package without linking a window host.
    shutil.copytree(Path("src/waveui/layout"), source / "waveui/layout")
    for name in ("ytmusic.blood", "resolve.blood"):
        shutil.copy2(Path("src/stream") / name, source)
    run("blood", "pkg", "lock", cwd=root)
    run("blood", "test", cwd=root)
    return root


# Same immutable Blood revision as the toolchain installer. Include the original
# host license in the resulting app; no host code is copied into the repository.
BLOOD_HOST = "427981f4d5a53da52eaa1f70b75170bd23c2de46"
HOST_SHA256 = "dfb8e56d2ba0c6db691c971b5eaff9f90c2eaffb21c30b80cf037b14817ba0a6"


def stage_ui_host(root, platform):
    archive = root.parent / "blood-host.tar.gz"
    run("curl", "--retry", "3", "-fsSL", "-o", archive,
        f"https://codeload.github.com/anomalyco/blood/tar.gz/{BLOOD_HOST}")
    with archive.open("rb") as src:
        if hashlib.file_digest(src, "sha256").hexdigest() != HOST_SHA256:
            raise SystemExit("Unexpected Blood host archive")
    vendor = root / "vendor"
    with tarfile.open(archive) as sdk:
        for member in sdk:
            if not member.isfile():
                continue
            path = member.name.removeprefix(f"blood-{BLOOD_HOST}/")
            if path == "LICENSE":
                member.name = "LICENSE-Blood"
            elif path.startswith("pkg/ui/") and path.endswith((".h", ".c", ".inc", ".m", ".java")):
                member.name = path.removeprefix("pkg/")
            else:
                continue
            sdk.extract(member, vendor, filter="data")

    if platform == "android":
        run(sys.executable, "scripts/ci/waveui/android_host.py",
            vendor / "ui/android/java/org/bloodlang/ui/BloodView.java")
    source = root / "src"
    shutil.copytree("src/ui", source / "ui")
    shutil.copytree("src/waveui", source / "waveui", dirs_exist_ok=True)
    hosts = Path("platforms/mobile/waveui")
    shutil.copy2(hosts / f"{platform}.blood", source / "ui_host.blood")
    manifest = hosts / f"{platform}.package.blood"
    if f'toolchain: "{os.environ["BLOOD_VERSION"]}"' not in manifest.read_text():
        raise SystemExit(f"Update {platform} host toolchain pin")
    shutil.copy2(manifest, root / "package.blood")
    run("blood", "pkg", "lock", cwd=root)


def build_mobile(target):
    ios = target == "ios-arm64"
    library = DIST / ("libbloodwave.a" if ios else "libbloodwave.so")
    header = DIST / "bloodwave.h"
    root = mobile_package()
    platform = "ios" if ios else "android"
    stage_ui_host(root, platform)
    run("blood", "build", "bloodwave", "--target", target,
        "--emit", "staticlib" if ios else "cdylib", "--emit-header", header.resolve(), "-o", library.resolve(), cwd=root)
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
    exports = ["bw_version_code", "bw_active_line", "bw_mobile", "bw_next", "bw_api"]
    exports.extend(f"blood_{platform}_{fn}" for fn in ("open", "close", "event", "snapshot"))
    if not ios:
        exports.append("bw_register_view")
    for symbol in exports:
        name = "_" + symbol if ios else symbol
        if not re.search(rf"\bT\s+{name}$", symbols, re.MULTILINE) or symbol not in declarations:
            raise SystemExit(f"Missing public export or declaration: {symbol}")
    return [library, header, root / "vendor/LICENSE-Blood"]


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
    if target == "linux-x86_64":
        check_waveui()
    if target == "android-arm64":
        package(target, build_mobile(target))
    else:
        package(target, build_desktop(target))
        if target == "macos-arm64":
            build_mobile("ios-arm64")
        elif target == "linux-x86_64":
            run("xvfb-run", "-a", sys.executable, "scripts/ci/desktop-smoke.py", "staging/bloodwave")
        else:
            run(sys.executable, "scripts/ci/desktop-smoke.py", "staging/bloodwave.exe")
