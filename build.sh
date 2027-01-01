#!/bin/bash
# Builds ios4droid.apk without Gradle: aapt2, javac, d8, zipalign, apksigner.
set -e
: "${ANDROID_HOME:?set ANDROID_HOME}"; BT=$ANDROID_HOME/build-tools/35.0.0; AJ=$ANDROID_HOME/platforms/android-35/android.jar
cd "$(dirname "$0")"; rm -rf out; mkdir -p out/cls out/dex out/stage/lib/arm64-v8a
[ -f lib/arm64-v8a/libqemu_ios4.so ] || { echo "build the emulator first: see README"; exit 1; }
[ -f key.jks ] || keytool -genkeypair -keystore key.jks -storepass android -alias a -keyalg RSA -keysize 2048 -validity 10000 -dname CN=ios4droid >/dev/null 2>&1
$BT/aapt2 compile --dir res -o out/res.zip
$BT/aapt2 link -o out/base.apk -A assets -I $AJ --manifest AndroidManifest.xml --java out/gen out/res.zip
javac -source 17 -target 17 -nowarn -cp $AJ -d out/cls $(find src out/gen -name '*.java') 2>&1 | grep -vE 'warning|Picked|^Note' || true
[ -f out/cls/com/techguru/ios4droid/MainActivity.class ] || exit 1
(cd out/cls && jar cf ../cls.jar .)
$BT/d8 --release --min-api 29 --lib $AJ --output out/dex out/cls.jar 2>&1 | grep -iE '^error' || true
cp out/base.apk out/u.apk; cp lib/arm64-v8a/*.so out/stage/lib/arm64-v8a/; cp out/dex/*.dex out/stage/
(cd out/stage && zip -q -r ../u.apk .)
$BT/zipalign -P 16 -f 4 out/u.apk out/a.apk
$BT/apksigner sign --ks key.jks --ks-pass pass:android --out ios4droid.apk out/a.apk
ls -la ios4droid.apk
