#!/usr/bin/env bash
# Build a standalone signed test APK with Android's SDK tools and a local test key.
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Set ANDROID_SDK_ROOT or ANDROID_HOME}}
tools="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-35/android.jar"
src=android/app/src/main
mkdir -p build
output=$(mktemp -d build/tmp.XXXXXXXX)
trap 'rm -rf -- "$output"' EXIT
mkdir -p "$output/classes" "$output/dex"
java scripts/GeneratePin.java "$output/assets/unlock.bin"
node scripts/portal-config.mjs "$output/assets/portal-reads.json"
sed 's/<manifest /<manifest package="eg.suplus.admin" /' "$src/AndroidManifest.xml" > "$output/AndroidManifest.xml"
"$tools/aapt2" compile --dir "$src/res" -o "$output/res.zip"
"$tools/aapt2" link -o "$output/unsigned.apk" --manifest "$output/AndroidManifest.xml" \
  -I "$android" -A "$src/assets" -A "$output/assets" "$output/res.zip"
javac --release 11 -encoding UTF-8 -classpath "$android" -d "$output/classes" "$src"/java/eg/suplus/admin/*.java
"$tools/d8" --min-api 26 --lib "$android" --output "$output/dex" "$output"/classes/eg/suplus/admin/*.class
zip -qj "$output/unsigned.apk" "$output/dex/classes.dex"
"$tools/zipalign" -f 4 "$output/unsigned.apk" "$output/aligned.apk"
key=build/test-key.jks
if [[ ! -f "$key" ]]; then
  keytool -genkeypair -keystore "$key" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 3072 -validity 10000 \
    -dname 'CN=SU Plus Plus Local Test,O=Android,C=EG'
fi
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --out "$output/SU++.apk" "$output/aligned.apk"
"$tools/apksigner" verify --verbose "$output/SU++.apk"
mv "$output/SU++.apk" build/SU++.apk
echo 'Built build/SU++.apk'
