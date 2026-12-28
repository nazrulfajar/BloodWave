#!/usr/bin/env bash
# Package the same compiled classes, resources and native libraries into APK and AAB.
set -euo pipefail
work="$RUNNER_TEMP/bw-android"
mkdir -p "$work"/{classes,base/{manifest,dex,lib/arm64-v8a,assets}}
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
tools="$ANDROID_HOME/build-tools/35.0.0"
cc="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android28-clang"
app=platforms/android
base="$work/base"
cp "$RUNNER_TEMP/bw-core/vendor/LICENSE-Blood" "$base/assets/"
cp dist/libbloodwave.so "$base/lib/arm64-v8a/"
"$cc" -shared -fPIC -Wall -Werror -Idist "$app/bridge.c" -Ldist -lbloodwave \
  -Wl,--no-undefined,-z,max-page-size=16384,-soname,libbw_jni.so -o "$base/lib/arm64-v8a/libbw_jni.so"
for lib in "$base"/lib/arm64-v8a/*.so; do
  readelf -lW "$lib" | awk '$1=="LOAD" {seen=1; if ($NF!="0x4000" && $NF!="0x10000") exit 1} END {if (!seen) exit 1}'
done
# The staged BloodView sources (patched for the WaveUI action/readiness
# listener) compile into the same app jar as the activity classes.
blood_ui="${BW_BLOOD_ANDROID_DIR:-$RUNNER_TEMP/bw-core/vendor/ui/android}"
blood_java="$blood_ui/java/org/bloodlang/ui"
if [[ ! -f "$blood_java/BloodView.java" ]]; then
  echo "Staged BloodView.java missing at $blood_java/BloodView.java" >&2
  exit 1
fi
python3 scripts/ci/waveui/android_host.py "$blood_java/BloodView.java"
javac --release 8 -encoding UTF-8 -cp "$sdk" -d "$work/classes" "$app"/*.java "$blood_java"/*.java
jar cf "$work/app.jar" -C "$work/classes" .
"$tools/d8" --min-api 28 --lib "$sdk" --output "$base/dex" "$work/app.jar"
"$tools/aapt2" compile --dir "$app/res" -o "$work/resources.zip"
"$tools/aapt2" link -I "$sdk" --manifest "$app/AndroidManifest.xml" \
  --proto-format -o "$work/resources.apk" "$work/resources.zip"
unzip -q "$work/resources.apk" -d "$base"
mv "$base/AndroidManifest.xml" "$base/manifest/"
cp LICENSE "$base/assets/"
for codec in opus faad; do cp "native/vendor/$codec/COPYING" "$base/assets/COPYING-$codec"; done
(cd "$base" && zip -qr "$work/base.zip" .)

jar="$work/bundletool.jar"
curl --retry 3 -fsSL https://github.com/google/bundletool/releases/download/1.18.3/bundletool-all-1.18.3.jar -o "$jar"
echo "a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29  $jar" | sha256sum -c -
aab=dist/bloodwave-android-arm64.aab
apk=dist/bloodwave-android-arm64.apk
java -jar "$jar" build-bundle --modules="$work/base.zip" --output="$aab"
java -jar "$jar" validate --bundle="$aab"
# A disposable test identity only; never publish this key or use it for store signing.
keytool -genkeypair -keystore "$work/debug.jks" -storepass android -keypass android \
  -alias debug -keyalg RSA -keysize 2048 -validity 365 -dname "CN=BloodWave Test"
java -jar "$jar" build-apks --bundle="$aab" --mode=universal --output="$work/app.apks" \
  --ks="$work/debug.jks" --ks-key-alias=debug --ks-pass=pass:android --key-pass=pass:android
unzip -p "$work/app.apks" universal.apk > "$work/universal.apk"
"$tools/zipalign" -P 16 -f 4 "$work/universal.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$work/debug.jks" --ks-pass pass:android --out "$apk" "$work/aligned.apk"
rm -f "$apk.idsig"
"$tools/zipalign" -c -P 16 4 "$apk"
"$tools/apksigner" verify --verbose "$apk"
"$tools/aapt" dump badging "$apk" > "$work/badging"
grep -F "launchable-activity: name='com.nazrulfajar.bloodwave.PlayerActivity'" "$work/badging"
for lib in libbloodwave.so libbw_jni.so; do unzip -tq "$apk" "lib/arm64-v8a/$lib"; done

# The instrumentation runner and synthetic audio are only in a separate test APK.
tests="$work/tests"
mkdir -p "$tests"/{classes,assets,dex}
cp "codec fixtures/ref.wav" "$tests/assets/"
javac --release 8 -encoding UTF-8 -cp "$sdk:$work/app.jar" -d "$tests/classes" "$app/tests/PlaybackTest.java"
jar cf "$tests/code.jar" -C "$tests/classes" .
"$tools/d8" --min-api 28 --lib "$sdk" --classpath "$work/app.jar" --output "$tests/dex" "$tests/code.jar"
"$tools/aapt2" link -I "$sdk" --manifest "$app/tests/AndroidManifest.xml" -A "$tests/assets" -o "$tests/test.apk"
(cd "$tests/dex" && zip -q "$tests/test.apk" classes.dex)
"$tools/zipalign" -f 4 "$tests/test.apk" "$tests/aligned.apk"
"$tools/apksigner" sign --ks "$work/debug.jks" --ks-pass pass:android --out "$tests/signed.apk" "$tests/aligned.apk"
