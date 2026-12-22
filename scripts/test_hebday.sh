#!/bin/bash
# Sunset, the times of the day, Shabbat and holidays, and the change of the Hebrew date, and turning the phone over (plain Java, no Android needed), see f25/app/test
set -euo pipefail
APP=$(cd "$(dirname "$0")/../f25/app" && pwd)
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
javac -nowarn -encoding UTF-8 -d "$W" "$APP"/src/org/f25/settings/{Sunset,HebrewDate,Zmanim,FlipDetector}.java "$APP"/test/org/f25/settings/{HebDayTest,ZmanimTest,FlipTest}.java
java -Dfile.encoding=UTF-8 -cp "$W" org.f25.settings.HebDayTest
java -cp "$W" org.f25.settings.ZmanimTest
java -cp "$W" org.f25.settings.FlipTest
