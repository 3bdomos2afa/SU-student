#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android SDK required}}
tools="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-35/android.jar"
src=android/app/src/main
mkdir -p build docs/screens
out=$(mktemp -d build/gallery.XXXXXXXX)
trap 'rm -rf -- "$out"' EXIT
mkdir "$out/classes" "$out/dex" "$out/screens"
# Only a fresh emulator application is used. It cannot read SU++ storage or make network requests.
device=${ANDROID_SERIAL:?Choose the Android emulator with ANDROID_SERIAL}
test "$(adb -s "$device" shell getprop ro.kernel.qemu | tr -d '\r')" = 1
app=eg.suplus.admin.gallery
export SU_ADMIN_PIN=$(printf '%04d' "$((RANDOM % 10000))")
java scripts/GeneratePin.java "$out/assets/unlock.bin"
node scripts/portal-config.mjs "$out/assets/portal-reads.json" --gallery
"$tools/aapt2" compile --dir "$src/res" -o "$out/res.zip"
"$tools/aapt2" link -o "$out/base.apk" --manifest tools/gallery/AndroidManifest.xml \
  -I "$android" -A "$src/assets" -A "$out/assets" "$out/res.zip"
javac --release 11 -encoding UTF-8 -cp "$android" -d "$out/classes" "$src"/java/eg/suplus/admin/*.java tools/gallery/Gallery.java
"$tools/d8" --min-api 26 --lib "$android" --output "$out/dex" "$out"/classes/eg/suplus/admin/*.class
zip -qj "$out/base.apk" "$out/dex/classes.dex"
"$tools/zipalign" -f 4 "$out/base.apk" "$out/aligned.apk"
if [[ ! -f build/gallery.jks ]]; then
  keytool -genkeypair -keystore build/gallery.jks -storepass android -keypass android \
    -alias gallery -keyalg RSA -keysize 2048 -validity 1000 -dname 'CN=SU Gallery Tools'
fi
"$tools/apksigner" sign --ks build/gallery.jks --ks-pass pass:android --out "$out/ui.apk" "$out/aligned.apk"
adb -s "$device" install --no-incremental -r "$out/ui.apk"
adb -s "$device" shell 'input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard'
mode=${1:-all}
[[ "$mode" == core || "$mode" == all ]]
adb -s "$device" shell am instrument -w -e mode "$mode" -e unlock "$SU_ADMIN_PIN" "$app/eg.suplus.admin.Gallery" | tee "$out/report"
grep -q 'INSTRUMENTATION_CODE: -1' "$out/report"
adb -s "$device" exec-out run-as "$app" tar -cf - -C files . | tar -xf - -C "$out/screens"
while read -r name; do
  [[ "$name" =~ ^[a-z_]+$ ]]
  cp "$out/screens/$name.png" docs/screens/
done < <(sed -n 's/^INSTRUMENTATION_STATUS: screen=//p' "$out/report" | tr -d '\r')
