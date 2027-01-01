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
    launched = False
    for attempt in range(3):
        try:
            sim("launch", uid, "com.nazrulfajar.bloodwave", timeout=90,
                stdout=subprocess.DEVNULL)
            launched = True
            break
        except subprocess.TimeoutExpired:
            if attempt == 2:
                break
            subprocess.run(["xcrun", "simctl", "terminate", uid, "com.nazrulfajar.bloodwave"],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            time.sleep(5)
    if not launched:
        raise SystemExit("Simulator did not launch app after retries")
    captured = False
    for _ in range(30):
        time.sleep(1)
        sim("io", uid, "screenshot", "ui-mobile-home-ios.png")
        try:
            from PIL import Image
            image = Image.open("ui-mobile-home-ios.png").convert("L")
            small = image.resize((64, 128))
            samples = list(small.getdata())
            dark = sum(1 for px in samples if px < 80) / max(1, len(samples))
            if dark > 0.4:
                captured = True
                break
        except Exception:
            captured = True
            break
    if not captured:
        raise SystemExit("Simulator did not show the dark app UI before timeout")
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
