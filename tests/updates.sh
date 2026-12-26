#!/bin/bash
# Where the phone looks for updates, and which page it shows for them: first the public repository that holds only updates, then the one it was built for.
# Runs the functions of f25d.sh with a stand-in for curl. usage: tests/updates.sh
cd "$(dirname "$0")/.." || exit 1
D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
sed -n '/^ota_base() {/,/^# \$1: "" = the app/p' f25/system/bin/f25d.sh > "$D/ota.sh"
. "$D/ota.sh"
DIR=$D; AVAIL=$D/avail; bad=0; UPDATE=f25-update.txt NEWS=f25-changelog.txt AT=f25-update-23
own() { :; }; ota_fail() { echo "fail: $1" >> "$D/said"; }
getprop() { case "$1" in ro.f25.ota_url) echo "$PROP" ;; ro.f25.update) echo 22 ;; esac; }
H=$(printf 'a%.0s' $(seq 64))
curl() { for u in "$@"; do :; done; echo "$u" >> "$D/asked"
    for r in $THERE; do case "$u" in https://github.com/$r/releases/latest/download/$HAS)
        printf 'update=%s\nurl=https://github.com/%s/releases/download/%s/x.img.xz\nsize=1\nsha256=%s\nimg_size=1\nimg_sha256=%s\n' "$NEW" "$r" "$AT" "$H" "$H"; return 0 ;;
        https://github.com/$r/*) echo text; return 0 ;; esac; done
    for r in $PAGE; do case "$u" in https://github.com/$r/*) echo '<html>blocked</html>'; return 0 ;; esac; done
    return 22; }
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: $2, not $3"; bad=1; fi; }
go() { rm -f "$D/asked" "$D/said" "$AVAIL"; ota_fetch; got=$?; page=$(sed -n 's/^page=//p' "$AVAIL" 2> /dev/null); }
PROP=https://github.com/me/source/releases/latest/download/ota.json
NEW=23 HAS=f25-update.txt
THERE="me/source" PAGE=""; go;               check "no public repository yet: the old place" "$got $page" "0 https://github.com/me/source/releases/tag/f25-update-23"
THERE="me/source me/f25-updates"; go;        check "both: the public one"                   "$got $page" "0 https://github.com/me/f25-updates/releases/tag/f25-update-23"
THERE="me/f25-updates"; go;                  check "the source is private"                  "$got $page" "0 https://github.com/me/f25-updates/releases/tag/f25-update-23"
THERE="me/source" PAGE="me/f25-updates"; go; check "a page that is no update"               "$got $page" "0 https://github.com/me/source/releases/tag/f25-update-23"
check "the changelog of the F25" "$(tail -1 "$D/asked")" "https://github.com/me/source/releases/latest/download/f25-changelog.txt"
THERE="" PAGE=""; go;                        check "nothing there"                          "$got $(cat "$D/said")" "1 fail: cannot fetch f25-update.txt"
PROP=https://github.com/me/f25-updates/releases/latest/download/ota.json
THERE="me/f25-updates"; go;                  check "built for the public one: asked once"   "$got $(grep -c f25-update.txt "$D/asked")" "0 1"
PROP=https://raw.githubusercontent.com/me/source/main/ota.json
check "an old address stays as it is" "$(ota_base)" "https://raw.githubusercontent.com/me/source/main"
# the F21 has an image of its own: it never takes the one of the F25
eval "$(sed -n '/^PHONE=F25; UPDATE=/,/^\[ /p' f25/system/bin/f25d.sh)"; check "the F25 asks for its own" "$PHONE $UPDATE" "F25 f25-update.txt"
getprop() { case "$1" in ro.f25.ota_url) echo "$PROP" ;; ro.board.platform) echo mt6761 ;; esac; }
eval "$(sed -n '/^PHONE=F25; UPDATE=/,/^\[ /p' f25/system/bin/f25d.sh)"; check "the F21 asks for its own" "$PHONE $UPDATE" "F21 f21-update.txt"
PROP=https://github.com/me/source/releases/latest/download/ota.json THERE="me/source"
go;                                          check "no update for the F21"                  "$got $(cat "$D/said")" "1 fail: cannot fetch f21-update.txt"
HAS=f21-update.txt AT=f21-update-7; go;                            check "an update for the F21, on its own page" "$got $page" "0 https://github.com/me/source/releases/tag/f21-update-7"
check "and its own changelog" "$(tail -1 "$D/asked")" "https://github.com/me/source/releases/latest/download/f21-changelog.txt"
exit $bad
