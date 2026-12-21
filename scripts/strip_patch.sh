#!/bin/sh
# Hook the Hebrew date into every at-a-glance date one system APK formats, keeping the APK's
# original signing block (we cannot re-sign - the system only reads the certificate, see scripts/patch_strip.py).
# usage: strip_patch.sh APKTOOL_JAR IN_APK OUT_APK TARGET WHICH DEXNAME WORKDIR
#   exit 0 = patched (OUT_APK written);  exit 3 = skipped (OUT_APK is a copy of IN_APK, Hebrew date not added)
AT="$1"; IN="$2"; OUT="$3"; TARGET="$4"; WHICH="$5"; DEX="$6"; WORK="$7"
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
skip() { echo "::warning::strip patch skipped for $DEX: $1"; cp -f "$IN" "$OUT"; exit 3; }
rm -rf "$WORK"; mkdir -p "$WORK"
java -jar "$AT" d -r -f -o "$WORK/src" "$IN" > "$WORK/d.log" 2>&1 || skip "apktool d failed"
python3 "$HERE/patch_strip.py" inject "$WORK/src" "$TARGET" "$WHICH"; rc=$?
[ $rc -eq 3 ] && skip "the date code changed upstream"
[ $rc -eq 0 ] || skip "inject failed to run (exit $rc)"
java -jar "$AT" b "$WORK/src" -o "$WORK/built.apk" > "$WORK/b.log" 2>&1 || { tail -3 "$WORK/b.log"; skip "apktool b failed"; }
python3 "$HERE/patch_strip.py" splice "$IN" "$WORK/built.apk" "$DEX" "$OUT" || skip "splice failed"
echo "strip patch applied: $DEX in $(basename "$OUT")"
