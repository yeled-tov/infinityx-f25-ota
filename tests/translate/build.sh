#!/bin/bash
# the translation app with the test pages in it, under another name. usage: build.sh OUT.apk (changes the checkout: only for CI)
set -e
cd "$(dirname "$0")/../.."
A=f25/translate/src/main
cp tests/translate/java/*.java $A/java/org/f25/translate/; mkdir -p $A/assets; cp tests/translate/assets/* $A/assets/
sed -i 's#^    </application>#<activity android:name=".Page" android:exported="true" android:theme="@android:style/Theme.DeviceDefault.Light.NoActionBar" /><activity android:name=".Try" android:exported="true" /><activity android:name=".Shot" android:exported="true" android:theme="@android:style/Theme.Translucent.NoTitleBar" /></application>#' $A/AndroidManifest.xml
K=$(mktemp -d)
openssl req -x509 -newkey rsa:2048 -nodes -keyout "$K/key.pem" -out "$K/cert.pem" -days 10000 -subj "/CN=F25 test" 2>/dev/null
openssl pkcs8 -topk8 -inform PEM -outform DER -in "$K/key.pem" -out "$K/key.pk8" -nocrypt
F25_EMULATOR=1 F25_TEST_PACKAGE=org.f25.translate.trial bash scripts/build_translate.sh "$1" "$K/key.pk8" "$K/cert.pem"
rm -rf "$K"
