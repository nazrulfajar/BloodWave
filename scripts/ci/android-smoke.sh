#!/usr/bin/env bash
set -euo pipefail
pkg=com.nazrulfajar.bloodwave
adb shell getprop ro.product.cpu.abilist | grep arm64-v8a
adb install dist/bloodwave-android-arm64.apk
adb shell am start -W -n "$pkg/.PlayerActivity"
for _ in {1..12}; do
  if adb shell uiautomator dump /sdcard/ui.xml >/dev/null &&
     adb shell cat /sdcard/ui.xml | grep -Fq 'Open audio'; then
    adb shell pidof "$pkg"
    adb install "$RUNNER_TEMP/bw-android/tests/signed.apk"
    adb shell am instrument -w "$pkg.tests/$pkg.PlaybackTest" | tee "$RUNNER_TEMP/playback.txt"
    grep -F "playback=passed" "$RUNNER_TEMP/playback.txt"
    exit 0
  fi
done
adb logcat -b crash -d
exit 1
