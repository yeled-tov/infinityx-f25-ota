#!/bin/bash
# f21/f21key.sh changes the one instruction it is meant to change, and nothing where it does not find it. Runs on any computer:
# the paths are in a folder of its own, "mount" copies.
set -eu
cd "$(dirname "$0")/.."
D=$(mktemp -d); trap 'rm -rf "${D:?}"' EXIT
sed -e "s|^LIB=.*|LIB=$D/lib.so|" -e "s|^OWN=.*|OWN=$D/own|" -e "s|^LOG=.*|LOG=$D/log|" f21/f21key.sh > "$D/key.sh"
[ "$(grep -c "$D" "$D/key.sh")" = 3 ] || { echo "f21key.sh has other paths now"; exit 1; }
mkdir "$D/bin"
printf '#!/bin/sh\n[ "$1" = -t ] || cp "$3" "$4"\n' > "$D/bin/mount"
for n in log umount; do printf '#!/bin/sh\n:\n' > "$D/bin/$n"; done; chmod +x "$D/bin/"*
export PATH="$D/bin:$PATH"
OLD='\x5f\x20\x00\xf1\x02\x02\x00\x54\xe1\x0f\x40\xf9\x81\x02\x00\xf9\x28\x00\x40\x39'
NEW='\x5f\x14\x01\xf1\x02\x02\x00\x54\xe1\x0f\x40\xf9\x81\x02\x00\xf9\x28\x00\x40\x39'
start() {                                              # BEFORE AFTER WHAT
    printf "$1" > "$D/lib.so"; printf "$2" > "$D/want"; rm -rf "$D/own"
    sh "$D/key.sh"
    cmp "$D/lib.so" "$D/want" || { echo "f21key: $3"; cat "$D/log"; exit 1; }
}
start "\x01\x02\x03\x04$OLD\x05\x06\x07\x08" "\x01\x02\x03\x04$NEW\x05\x06\x07\x08" "the instruction is corrected"
start "\x01\x02\x03\x04$NEW\x05\x06\x07\x08" "\x01\x02\x03\x04$NEW\x05\x06\x07\x08" "a right one stays"
start "$OLD$OLD" "$OLD$OLD" "two of them: no way to know which"
start "\x01$OLD" "\x01$OLD" "not where an instruction can be"
start "nothing" "nothing" "another library"
echo "f21key: 5 cases"
