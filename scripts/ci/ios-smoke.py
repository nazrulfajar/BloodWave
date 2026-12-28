"""Boot an installed iPhone runtime and require a real UI + audio playback callback."""
import json
import subprocess
import sys
import time


def sim(*args, **kwargs):
    return subprocess.run(["xcrun", "simctl", *args], check=True, **kwargs)


devices = json.loads(sim("list", "devices", "available", "-j", capture_output=True).stdout)["devices"]
phones = [d for runtime, group in devices.items() if ".iOS-" in runtime
          for d in group if d["name"].startswith("iPhone") and d["isAvailable"]]
if not phones:
    raise SystemExit("No iPhone simulator runtime installed")
phone = phones[-1]
print("Simulator:", phone["name"], flush=True)
uid = phone["udid"]
try:
    sim("bootstatus", uid, "-b", timeout=240)
    sim("install", uid, sys.argv[1])
    sim("launch", uid, "com.nazrulfajar.bloodwave", timeout=60,
        stdout=subprocess.DEVNULL)
    time.sleep(3)
    sim("io", uid, "screenshot", "ui-mobile-home-ios.png")
    sim("terminate", uid, "com.nazrulfajar.bloodwave")
    outcome = sim("launch", "--console", uid, "com.nazrulfajar.bloodwave", "--smoke",
                  timeout=90, stdout=subprocess.PIPE, text=True)
    print(outcome.stdout)
    if "BloodWave WaveUI frame OK" not in outcome.stdout:
        raise SystemExit("No shared WaveUI frame from iOS")
    if "BloodWave playback OK" not in outcome.stdout:
        raise SystemExit("No playback confirmation from iOS")
finally:
    sim("shutdown", uid)
