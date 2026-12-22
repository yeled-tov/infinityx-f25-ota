#!/bin/bash
# Sunset times and the change of the Hebrew date (plain Java, no Android needed), see f25/app/test
set -euo pipefail
APP=$(cd "$(dirname "$0")/../f25/app" && pwd)
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
javac -nowarn -encoding UTF-8 -d "$W" "$APP"/src/org/f25/settings/{Sunset,HebrewDate}.java "$APP"/test/org/f25/settings/HebDayTest.java
java -Dfile.encoding=UTF-8 -cp "$W" org.f25.settings.HebDayTest
