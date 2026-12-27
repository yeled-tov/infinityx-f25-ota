#!/bin/bash
# What runs on the phone while its people, messages and calls are saved and put back (src/org/f25/back): a program, and an app too.
# It is signed with a key that is made here and thrown away: it is on a phone for a moment, and never beside an older one.
# usage: build.sh OUT.apk    needs Android's SDK
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); OUT=$(realpath -m "$1"); SDK=${ANDROID_HOME:?}
JAR=$(ls -d "$SDK"/platforms/android-[0-9]* | sort -V | tail -1)/android.jar; B=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; mkdir "$T/hidden" "$T/out"
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d "$T/hidden" $(find "$HERE/hidden" -name '*.java') 2>&1 | grep -v 'warning\|^Note' || true
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -cp "$T/hidden" -d "$T/out" $(find "$HERE/src" -name '*.java')
"$B/d8" --release --min-api 30 --lib "$JAR" --classpath "$T/hidden" --output "$T" $(find "$T/out" -name '*.class')
"$B/aapt2" link -o "$T/a.apk" -I "$JAR" --manifest "$HERE/AndroidManifest.xml"
(cd "$T" && zip -qX a.apk classes.dex); "$B/zipalign" -f 4 "$T/a.apk" "$T/b.apk"
keytool -genkeypair -keystore "$T/k" -storepass moment -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname CN=f25back 2> /dev/null
"$B/apksigner" sign --ks "$T/k" --ks-pass pass:moment --out "$OUT" "$T/b.apk"; rm -f "$OUT.idsig"; ls -l "$OUT"
