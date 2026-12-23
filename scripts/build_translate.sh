#!/bin/bash
# Build the "F25 translate" app (f25/translate) with Gradle; ML Kit comes from Google's Maven repository.
# usage: build_translate.sh OUT.apk KEY.pk8 CERT.pem
# F25_TEST_PACKAGE=name builds it under another package name, F25_EMULATOR=1 for an emulator (x86, with a text reader in it)
set -euo pipefail
OUT=$(realpath -m "$1"); KEY=$(realpath "$2"); CERT=$(realpath "$3")
SDK=${ANDROID_HOME:-$ANDROID_SDK_ROOT}
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
JAR=$(ls "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)
ROOT=$(cd "$(dirname "$0")/.." && pwd)
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
[ -n "${JAVA_HOME_17_X64:-}" ] && export JAVA_HOME=$JAVA_HOME_17_X64 PATH=$JAVA_HOME_17_X64/bin:$PATH
[ -d "$SDK/platforms/android-35" ] || yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" "platforms;android-35" > /dev/null

GRADLE=8.10.2
curl -fsSL --retry 5 -o "$W/gradle.zip" "https://services.gradle.org/distributions/gradle-$GRADLE-bin.zip"
echo "31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26  $W/gradle.zip" | sha256sum -c -
unzip -q "$W/gradle.zip" -d "$W"

mkdir "$W/stubs"
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d "$W/stubs" "$ROOT"/f25/app/stubs/android/app/contextualsearch/*.java 2>&1 |
    grep -v 'bootstrap classpath\|warning\|obsolete' || true
(cd "$W/stubs" && jar cf "$W/stubs.jar" .)

"$W/gradle-$GRADLE/bin/gradle" -p "$ROOT/f25/translate" --no-daemon -q --project-cache-dir "$W/cache" \
    -PsystemStubs="$W/stubs.jar" ${F25_TEST_PACKAGE:+-PtestPackage="$F25_TEST_PACKAGE"} ${F25_EMULATOR:+-Pabi=x86_64 -PownReader=1} assembleRelease
A=$(ls "$ROOT"/f25/translate/build/outputs/apk/release/*.apk)
"$BT/zipalign" -P 16 -f 4 "$A" "$W/aligned.apk"
"$BT/apksigner" sign --key "$KEY" --cert "$CERT" --out "$OUT" "$W/aligned.apk"
"$BT/apksigner" verify "$OUT"
rm -rf "$ROOT/f25/translate/build"
"$BT/aapt2" dump badging "$OUT" | head -3
unzip -v "$OUT" | grep -E "\.so$|\.dex$"
