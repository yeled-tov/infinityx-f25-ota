#!/bin/bash
# Build the "F25 settings" app (f25/app) without Gradle: aapt2 + javac + d8 + zipalign + apksigner.
# usage: build_f25app.sh OUT.apk KEY.pk8 CERT.pem
# F25_PHONE=F21 writes that name in every text instead of F25 (the same app in the image of the other phone)
# F25_TEST_PACKAGE=name builds it under another package name, to try it next to the installed system app
# F25_MANIFEST=file takes another manifest: f25/demo/AndroidManifest.xml with F25_TEST_PACKAGE=org.f25.demo is the choice of
# an edition as an app without any permission, to show how it looks
set -euo pipefail
OUT=$1; KEY=$2; CERT=$3
SDK=${ANDROID_HOME:-$ANDROID_SDK_ROOT}
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
JAR=$(ls "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)
APP=$(cd "$(dirname "$0")/../f25/app" && pwd)
W=$(mktemp -d)
echo "build-tools: $BT"; echo "android.jar: $JAR"

cp -r "$APP/res" "$W/res"
if [ -n "${F25_PHONE:-}" ]; then sed -i "/<string/s/F25/$F25_PHONE/g" "$W"/res/values*/strings.xml; grep -h 'name="app_name"' "$W"/res/values*/strings.xml; fi
"$BT/aapt2" compile --dir "$W/res" -o "$W/res.zip"
mkdir -p "$W/gen" "$W/classes" "$W/dex" "$W/stubs"
# the provider's authority carries the package name, so that a test build can live next to the system app
sed "s/\${applicationId}/${F25_TEST_PACKAGE:-org.f25.settings}/" "${F25_MANIFEST:-$APP/AndroidManifest.xml}" > "$W/AndroidManifest.xml"
"$BT/aapt2" link -o "$W/app.apk" -I "$JAR" --manifest "$W/AndroidManifest.xml" \
    --min-sdk-version 30 --target-sdk-version 30 --java "$W/gen" \
    ${F25_TEST_PACKAGE:+--rename-manifest-package "$F25_TEST_PACKAGE"} "$W/res.zip"
# compile-only stubs of @SystemApi classes that the public android.jar lacks (the app prediction service);
# they are never packaged, the framework's real classes are used at run time (see f25/app/stubs)
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d "$W/stubs" \
    $(find "$APP/stubs" -name '*.java') 2>&1 | grep -v 'bootstrap classpath\|^1 warning\|source value 8\|target value 8\|obsolete' || true
test -f "$W/stubs/android/service/appprediction/AppPredictionService.class"
(cd "$W/stubs" && zip -q -r "$W/stubs.jar" .)
# (core-lambda-stubs.jar: what javac needs for lambdas and android.jar lacks; d8 turns them into plain classes)
javac -nowarn -source 8 -target 8 -bootclasspath "$BT/core-lambda-stubs.jar:$JAR" -classpath "$W/stubs" -d "$W/classes" \
    $(find "$W/gen" "$APP/src" -name '*.java') 2>&1 | grep -v 'bootstrap classpath\|^1 warning\|source value 8\|target value 8\|obsolete' || true
test -f "$W/classes/org/f25/settings/MainActivity.class"
test -f "$W/classes/org/f25/settings/PinnedAppsService.class"
test -f "$W/classes/org/f25/settings/DrawerAppsActivity.class"
test -f "$W/classes/org/f25/settings/GoogleWeather.class"
test -f "$W/classes/org/f25/settings/EditionActivity.class"
test -f "$W/classes/org/f25/settings/PlayerActivity.class"
test -f "$W/classes/org/f25/settings/CheckActivity.class"
test -f "$W/classes/org/f25/settings/InstallActivity.class"
! find "$W/classes" -path '*/android/*' -name '*.class' | grep -q .   # no stub may end up in the app
"$BT/d8" --release --min-api 30 --lib "$JAR" --classpath "$W/stubs.jar" --output "$W/dex" $(find "$W/classes" -name '*.class')
(cd "$W/dex" && zip -q -j "$W/app.apk" classes.dex)
"$BT/zipalign" -p -f 4 "$W/app.apk" "$W/aligned.apk"
"$BT/apksigner" sign --key "$KEY" --cert "$CERT" --out "$OUT" "$W/aligned.apk"
"$BT/apksigner" verify "$OUT"
"$BT/aapt2" dump badging "$OUT" | head -3
rm -rf "$W"
