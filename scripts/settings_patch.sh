#!/bin/sh
# Settings leaves out every row that is blocked in this phone (scripts/patch_strip.py hide, scripts/strip_patch/X.smali), keeping
# the APK's original signing block like strip_patch.sh.
# usage: settings_patch.sh APKTOOL_JAR IN_APK OUT_APK WORKDIR      exit 3 = this Settings is not as expected, nothing written
AT="$1"; IN="$2"; OUT="$3"; WORK="$4"
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
skip() { echo "::error::settings patch: $1"; exit 3; }
rm -rf "$WORK"; mkdir -p "$WORK"
java -Xmx6g -jar "$AT" d -r -f -o "$WORK/src" "$IN" > "$WORK/d.log" 2>&1 || { tail -3 "$WORK/d.log"; skip "apktool d failed"; }
python3 "$HERE/patch_strip.py" hide "$WORK/src" "$WORK/dexes" || skip "the code that shows a row was not found"
java -Xmx6g -jar "$AT" b "$WORK/src" -o "$WORK/built.apk" > "$WORK/b.log" 2>&1 || { tail -5 "$WORK/b.log"; skip "apktool b failed"; }
python3 "$HERE/patch_strip.py" splice "$IN" "$WORK/built.apk" "$(cat "$WORK/dexes")" "$OUT" || skip "splice failed"
rm -rf "$WORK"
ls -l "$IN" "$OUT"
