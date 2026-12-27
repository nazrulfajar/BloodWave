#!/usr/bin/env bash
set -euo pipefail
pkg=com.nazrulfajar.bloodwave
adb shell getprop ro.product.cpu.abilist | grep arm64-v8a
adb install dist/bloodwave-android-arm64.apk
adb shell am start -W -n "$pkg/.PlayerActivity" | tee "$RUNNER_TEMP/launch.txt"
grep -F "Status: ok" "$RUNNER_TEMP/launch.txt"
adb install "$RUNNER_TEMP/bw-android/tests/signed.apk"
adb shell am instrument -w "$pkg.tests/$pkg.PlaybackTest" | tee "$RUNNER_TEMP/playback.txt"
if ! grep -F "playback=passed" "$RUNNER_TEMP/playback.txt"; then
  adb logcat -b crash -d
  exit 1
fi
