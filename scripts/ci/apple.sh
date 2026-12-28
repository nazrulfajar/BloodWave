#!/usr/bin/env bash
set -euo pipefail
work="$RUNNER_TEMP/bw-apple"
mac="$work/mac/BloodWave.app"
mkdir -p "$mac/Contents/MacOS" "$mac/Contents/Resources" "$work/sim"
cp dist/bloodwave "$mac/Contents/MacOS/BloodWave"
cp platforms/macos/Info.plist "$mac/Contents/"
cp staging/{LICENSE,COPYING-opus,COPYING-faad} "$mac/Contents/Resources/"
codesign --force --sign - "$mac"
codesign --verify --strict "$mac"
"$mac/Contents/MacOS/BloodWave" --self-test
python scripts/ci/desktop-smoke.py "$mac/Contents/MacOS/BloodWave"
ditto -c -k --keepParent "$mac" dist/bloodwave-macos-arm64.app.zip

core="$RUNNER_TEMP/bw-core"
mkdir -p "$work/device"
cp dist/libbloodwave.a dist/bloodwave.h "$work/device/"
(cd "$core" && blood build bloodwave --target ios-sim-arm64 --emit staticlib \
  --emit-header "$work/sim/bloodwave.h" -o "$work/sim/libbloodwave.a")
python scripts/ci/waveui/ios_host.py "$core/vendor/ui/ios/BloodViewController.m"

build_app() {
  local sdk=$1 target=$2 libdir=$3 app=$4
  mkdir -p "$app"
  cp "$core/vendor/LICENSE-Blood" "$app/"
  cp platforms/ios/Info.plist "$app/"
  local platform=iPhoneOS
  if [[ "$sdk" == iphonesimulator ]]; then platform=iPhoneSimulator; fi
  plutil -insert CFBundleSupportedPlatforms -array "$app/Info.plist"
  plutil -insert CFBundleSupportedPlatforms.0 -string "$platform" "$app/Info.plist"
  plutil -insert DTPlatformName -string "$sdk" "$app/Info.plist"
  cp staging/{LICENSE,COPYING-opus,COPYING-faad} "$app/"
  xcrun --sdk "$sdk" clang -target "$target" -isysroot "$(xcrun --sdk "$sdk" --show-sdk-path)" \
    -fobjc-arc -fblocks -O2 -I"$libdir" -I"$core/vendor/ui" -I"$core/vendor/ui/mac" -Iplatforms/ios \
    platforms/ios/main.m platforms/ios/WaveControls.m "$core/vendor/ui/mac/metal_mac.m" \
    "$libdir/libbloodwave.a" \
    -Wl,-dead_strip -framework CoreGraphics -framework UIKit -framework Foundation -framework UniformTypeIdentifiers -framework AVFoundation \
    -framework CoreMedia -framework AudioToolbox -framework CoreAudio -framework Security -framework QuartzCore \
    -framework Metal -framework CoreVideo -framework IOSurface -framework CoreText -framework ImageIO \
    -o "$app/BloodWave"
  plutil -lint "$app/Info.plist"
  lipo "$app/BloodWave" -verify_arch arm64
}

build_app iphoneos arm64-apple-ios17.4 "$work/device" "$work/Payload/BloodWave.app"
ditto -c -k --keepParent "$work/Payload" dist/bloodwave-ios-arm64-unsigned.ipa
unzip -tq dist/bloodwave-ios-arm64-unsigned.ipa
sim="$work/sim/BloodWave.app"
build_app iphonesimulator arm64-apple-ios17.4-simulator "$work/sim" "$sim"
cp "codec fixtures/ref.wav" "$sim/fixture.wav"
codesign --force --sign - "$sim"
codesign --verify --strict "$sim"
ditto -c -k --keepParent "$sim" dist/bloodwave-ios-simulator-arm64.zip
python scripts/ci/ios-smoke.py "$sim"
