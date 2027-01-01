#!/usr/bin/env bash
set -euo pipefail
pkg=com.nazrulfajar.bloodwave
adb shell getprop ro.product.cpu.abilist | grep arm64-v8a
adb install dist/bloodwave-android-arm64.apk
adb shell am start -W -n "$pkg/.PlayerActivity" | tee "$RUNNER_TEMP/launch.txt"
grep -F "Status: ok" "$RUNNER_TEMP/launch.txt"
# Match the 412x892 logical reference frame at mdpi so 1 dp is 1 pixel.
adb shell wm size 412x892
adb shell wm density 160
# Emulate a tall display cutout so the safe-area status inset matches the 56 px reference.
adb shell cmd overlay enable --user 0 com.android.internal.display.cutout.emulation.tall 2>/dev/null || true
adb shell am force-stop "$pkg"
adb shell am start -W -n "$pkg/.PlayerActivity"
sleep 3
adb exec-out screencap -p > ui-mobile-home.png
test -s ui-mobile-home.png
adb install "$RUNNER_TEMP/bw-android/tests/signed.apk"
adb shell am instrument -w "$pkg.tests/$pkg.PlaybackTest" | tee "$RUNNER_TEMP/playback.txt"
if ! grep -F "playback=passed" "$RUNNER_TEMP/playback.txt"; then
  adb logcat -b crash -d
  adb logcat -d -s WaveUI BloodAndroid AndroidRuntime
  adb shell pm list features | grep -i vulkan || true
  exit 1
fi

grep -F "waveui=passed" "$RUNNER_TEMP/playback.txt"
