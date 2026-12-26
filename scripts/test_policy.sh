#!/bin/bash
# Self-test of f25/policy/f25policy.c with a stand-in for the real secilc: when the kept rules are given back, and when they
# must not be. Everything it does on a phone at every start is done here, but in folders of this computer.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
W=$(mktemp -d)
trap 'umount "$W/meta" 2> /dev/null || sudo umount "$W/meta" 2> /dev/null || true; rm -rf "$W"' EXIT
mkdir "$W/meta" "$W/in"
gcc -O2 -Wall -Wextra -Werror -static -DREAL="\"$W/real\"" -DROOM="\"$W/meta\"" -DHOME="\"$W/meta/f25\"" -o "$W/secilc" "$HERE/../f25/policy/f25policy.c"

# the stand-in: writes the sum of every file it is given, in their order, and counts how often it was asked
cat > "$W/real" << 'X'
#!/bin/bash
D=$(dirname "$0"); echo x >> "$D/count"
[ ! -f "$D/fail" ] || exit 3
a=("$@"); out=
for i in "${!a[@]}"; do [ "${a[$i]}" != -o ] || out=${a[$((i+1))]}; done
{ echo "args $#"; for f in "${a[@]}"; do case "$f" in /*) ;; *) echo "$f" ;; esac; done; for f in "${a[@]}"; do case "$f" in *.cil) sha256sum < "$f" ;; esac; done; } > "$out"
X
chmod +x "$W/real"
for i in 1 2 3; do head -c $((i * 70001)) /dev/urandom > "$W/in/$i.cil"; done
: > "$W/in/4.cil"                    # some parts are empty files: the mapping of /product in this system is one
: > "$W/count"
n=0
ok() { echo "ok: $1"; }
bad() { echo "FAILED: $1"; exit 1; }
# change FILE PLACE: another byte there. (The parts are random: a fixed one is there already once in 256 times)
change() { python3 -c 'import sys
with open(sys.argv[1], "r+b") as f:
    f.seek(int(sys.argv[2])); b = f.read(1)[0]; f.seek(int(sys.argv[2])); f.write(bytes([(b + 1) % 256]))' "$@"; }
# go NAME EXPECTED(asked|kept) [ARG...]: the same call as init's
go() {
  local name=$1 want=$2 v=${3:-30} before after got p rc=0
  before=$(wc -l < "$W/count")
  echo old > "$W/out"
  rm -rf "$W"/parts.*; p=$(mktemp -d "$W/parts.XXXXXX"); cp "$W"/in/*.cil "$p"          # init: a new folder at every start
  "$W/secilc" "$p/1.cil" -m -M true -G -N -c "$v" "$W/in/2.cil" -o "$W/out" -f /sys/fs/selinux/null "$p/3.cil" "$p/4.cil" || rc=$?
  after=$(wc -l < "$W/count")
  [ "$after" = "$before" ] && got=kept || got=asked
  [ "$got" = "$want" ] || bad "$name: $got, not $want"
  if [ -f "$W/fail" ]; then [ $rc = 3 ] || bad "$name: exit $rc"; ok "$name"; return 0; fi
  [ $rc = 0 ] || bad "$name: exit $rc"
  # what the real one says to the same call
  cp "$W/out" "$W/mine"
  "$W/real" "$W/in/1.cil" -m -M true -G -N -c "$v" "$W/in/2.cil" -o "$W/out" -f /sys/fs/selinux/null "$W/in/3.cil" "$W/in/4.cil"
  cmp "$W/mine" "$W/out" || bad "$name: not the rules of the real one"
  ok "$name ($got)"
}

go "no place of its own: nothing is kept" asked
[ ! -e "$W/meta/f25" ] || bad "it kept something in the system's own folder"
if ! mount -t tmpfs none "$W/meta" 2> /dev/null; then sudo mount -t tmpfs -o "uid=$(id -u)" none "$W/meta"; fi
go "first start" asked
go "second start" kept
go "third start" kept
[ "$(stat -c %a "$W/meta/f25/policy")" = 600 ] && [ "$(stat -c %a "$W/meta/f25")" = 700 ] || bad "others can read or write it"
go "another version is asked for" asked 31
go "and back again: only the last one is kept" asked
change "$W/in/3.cil" 100000
go "one byte of one part is different" asked
go "and is known from then on" kept
printf x > "$W/in/4.cil"
go "the empty part is empty no more" asked
cp "$W/in/2.cil" "$W/t"; cp "$W/in/1.cil" "$W/in/2.cil"; cp "$W/t" "$W/in/1.cil"
go "two parts changed places" asked
go "and the same once more" kept
P=$W/meta/f25/policy
change "$P" $(($(stat -c %s "$P") - 5))
go "a kept file with a mistake in it" asked
go "is written anew" kept
truncate -s -7 "$P"; go "a kept file that was cut off" asked
: > "$P"; go "an empty kept file" asked
echo junk > "$P"; go "a kept file that is something else" asked
rm "$P"; mkdir "$P"; go "a folder in its place" asked; rmdir "$P"
go "after that" asked
go "it is well again" kept
echo rest > "$P.new"; change "$W/in/1.cil" 5
go "a rest of a start that was cut off" asked
[ ! -e "$P.new" ] || bad "the rest is still there"
go "and then" kept
change "$W/in/1.cil" 6
touch "$W/fail"; go "the real one fails: so do we, and keep nothing" asked; rm "$W/fail"
go "the next start asks again" asked
go "and knows" kept
trap '' CHLD                      # whoever starts us does not care how its children end, and we inherit that
change "$W/in/1.cil" 7
go "started by a program that ignores its children" asked
go "then too it is kept" kept
trap - CHLD
# the sum itself, against the computer's own
python3 - "$P" "$W/out" << 'X'
import hashlib, sys
d = open(sys.argv[1], 'rb').read()
assert d[:8] == b'F25POL1\n' and d[80:] == open(sys.argv[2], 'rb').read() and hashlib.sha256(d[80:]).digest() == d[40:72]
print('ok: SHA-256')
X
touch "$W/nothing"; mv "$W/real" "$W/real2"; printf '#!/bin/sh\nfor a; do last=$a; done; : > "$last"\n' > "$W/real"; chmod +x "$W/real"
rm -f "$P"; "$W/secilc" "$W/in/1.cil" -o "$W/nothing"
[ ! -e "$P" ] || bad "rules with nothing in them were kept"
mv "$W/real2" "$W/real"; ok "rules with nothing in them are not kept"
# a call that names no file, or one that is not there, is not ours to judge
before=$(wc -l < "$W/count"); "$W/secilc" -h -o "$W/out" > /dev/null || true
"$W/secilc" "$W/in/none.cil" -o "$W/out" || true
[ "$(wc -l < "$W/count")" = $((before + 2)) ] || bad "strange calls do not reach the real one"
ok "strange calls go to the real one"
echo "all well"
