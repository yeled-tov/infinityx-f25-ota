#!/bin/bash
# How the numbers of contacts are rewritten (Numbers.java), with Google's library, which is what Android has inside.
# usage: test_numbers.sh        (downloads libphonenumber from Maven Central, for the test alone)
set -euo pipefail
APP=$(cd "$(dirname "$0")/../f25/app" && pwd)
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
V=8.13.50
J=com/googlecode/libphonenumber/libphonenumber/$V/libphonenumber-$V.jar      # Maven Central, or Google's copy of it when it is busy
curl -fsSL --retry 1 -o "$W/lib.jar" "https://repo1.maven.org/maven2/$J" \
    || curl -fsSL --retry 5 -o "$W/lib.jar" "https://maven-central.storage-download.googleapis.com/maven2/$J"
javac -nowarn -encoding UTF-8 -cp "$W/lib.jar" -d "$W" "$APP"/src/org/f25/settings/Numbers.java "$APP"/test/org/f25/settings/NumbersTest.java
java -Dfile.encoding=UTF-8 -cp "$W/lib.jar:$W" org.f25.settings.NumbersTest
