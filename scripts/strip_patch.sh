#!/bin/sh
# Hook the Hebrew date into every at-a-glance date one system APK formats, and (launcher, WHICH=0) add the
# "Custom settings" entry to the launcher's settings and free its long press from Google's app, keeping the APK's original signing block
# (we cannot re-sign - the system only reads the certificate, see scripts/patch_strip.py). In the launcher, and in the dialer
# (WHICH=2, where this is all), a digit of the keypad begins to dial.
# usage: strip_patch.sh APKTOOL_JAR IN_APK OUT_APK TARGET[,TARGET] WHICH DEXNAME[,DEXNAME] WORKDIR
#   exit 0 = patched (OUT_APK written);  exit 3 = skipped (OUT_APK is a copy of IN_APK)
AT="$1"; IN="$2"; OUT="$3"; TARGET="$4"; WHICH="$5"; DEX="$6"; WORK="$7"
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
skip() { echo "::warning::strip patch skipped for $DEX: $1"; cp -f "$IN" "$OUT"; exit 3; }
rm -rf "$WORK"; mkdir -p "$WORK"
java -jar "$AT" d -r -f -o "$WORK/src" "$IN" > "$WORK/d.log" 2>&1 || skip "apktool d failed"
# independent patches: one that no longer fits is left out, the other still goes in
n=0
if [ "$WHICH" = 2 ]; then :
elif python3 "$HERE/patch_strip.py" inject "$WORK/src" "$TARGET" "$WHICH"; then n=1; else echo "::warning::$DEX: no Hebrew date (exit $?; 3 = the date code changed upstream)"; fi
if [ "$WHICH" = 0 ]; then
    if python3 "$HERE/patch_strip.py" settings "$WORK/src"; then n=1; else echo "::warning::$DEX: no custom settings entry (exit $?; 3 = the settings code changed upstream)"; fi
    if python3 "$HERE/patch_strip.py" hold "$WORK/src"; then n=1; else echo "::warning::$DEX: the long press on the navigation handle needs Google's app (exit $?)"; fi
fi
case $WHICH in 0) SCREEN=com/android/launcher3/Launcher.smali ;; 2) SCREEN=$TARGET ;; *) SCREEN= ;; esac
if [ -n "$SCREEN" ]; then
    if python3 "$HERE/patch_strip.py" dial "$WORK/src" "$SCREEN"; then n=1; else echo "::warning::$DEX: a digit of the keypad does not begin to dial (exit $?)"; fi
fi
[ $n -eq 1 ] || skip "nothing to patch"
java -jar "$AT" b "$WORK/src" -o "$WORK/built.apk" > "$WORK/b.log" 2>&1 || { tail -3 "$WORK/b.log"; skip "apktool b failed"; }
python3 "$HERE/patch_strip.py" splice "$IN" "$WORK/built.apk" "$DEX" "$OUT" || skip "splice failed"
echo "strip patch applied: $DEX in $(basename "$OUT")"
