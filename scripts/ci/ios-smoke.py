"""Boot an installed iPhone runtime and require a real UI + audio playback callback."""
import json
import subprocess
import sys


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
    outcome = sim("launch", "--console", uid, "com.nazrulfajar.bloodwave", "--smoke",
                  timeout=55, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    print(outcome.stdout)
    if "BloodWave playback OK" not in outcome.stdout:
        raise SystemExit("No playback confirmation from iOS")
finally:
    sim("shutdown", uid)
