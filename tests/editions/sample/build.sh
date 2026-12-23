#!/bin/bash
# two apps to install by the code: one that is allowed anywhere, and a browser. usage: build.sh OUT_DIR KEY.pk8 CERT.pem
set -euo pipefail
OUT=$1; KEY=$2; CERT=$3; mkdir -p "$OUT"; M=$(dirname "$0")/AndroidManifest.xml; W=$(mktemp -d)
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1); JAR=$(ls "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -1)
WEB='<intent-filter><action android:name="android.intent.action.VIEW" /><category android:name="android.intent.category.DEFAULT" /><category android:name="android.intent.category.BROWSABLE" /><data android:scheme="https" /></intent-filter>'
cp "$M" "$W/sample.xml"
sed -e 's/org.f25.sample/org.f25.browser/; s/Sample app/Sample browser/' -e "s#</activity>#$WEB</activity>#" "$M" > "$W/browser.xml"
for n in sample browser; do
    "$BT/aapt2" link -o "$W/$n.a" -I "$JAR" --manifest "$W/$n.xml" --min-sdk-version 30 --target-sdk-version 35
    "$BT/zipalign" -p -f 4 "$W/$n.a" "$W/$n.b"
    "$BT/apksigner" sign --v4-signing-enabled false --key "$KEY" --cert "$CERT" --out "$OUT/$n.apk" "$W/$n.b"
done
ls -l "$OUT"
