#!/bin/bash
# What runs on the phone while its people, messages and calls are saved and put back (src/org/f25/back/Back.java).
# usage: build.sh OUT.jar    needs Android's SDK
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); OUT=$(realpath -m "$1"); SDK=${ANDROID_HOME:?}
JAR=$(ls -d "$SDK"/platforms/android-[0-9]* | sort -V | tail -1)/android.jar; D8=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)/d8
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; mkdir "$T/hidden" "$T/out"
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d "$T/hidden" $(find "$HERE/hidden" -name '*.java') 2>&1 | grep -v 'warning\|^Note' || true
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -cp "$T/hidden" -d "$T/out" $(find "$HERE/src" -name '*.java')
"$D8" --release --min-api 30 --lib "$JAR" --classpath "$T/hidden" --output "$T" $(find "$T/out" -name '*.class')
touch -d 2020-01-01 "$T/classes.dex"; rm -f "$OUT"; (cd "$T" && zip -qX "$OUT" classes.dex); ls -l "$OUT"
