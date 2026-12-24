#!/bin/bash
# The protection in f21/f21net.sh: a phone that does not start with the network program goes on without it, and one that was
# only switched off half way gets it back. Runs on any computer: the paths are in a folder of its own, "mount" is a copy.
set -eu
cd "$(dirname "$0")/.."
D=$(mktemp -d); trap 'rm -rf "${D:?}"' EXIT
sed -e "s|/system/etc/f21/|$D/new/|" -e "s|/apex/com.android.tethering/etc/bpf/mainline/|$D/old/|" \
    -e "s|/metadata/|$D/metadata/|" -e "s|/dev/kmsg|$D/log|" f21/f21net.sh > "$D/net.sh"
[ "$(grep -v "^#" "$D/net.sh" | grep -c "$D")" = 4 ] || { echo "f21net.sh has other paths now"; exit 1; }
mkdir "$D/bin" "$D/new" "$D/old"
printf '#!/bin/sh\ncat "$3" > "$4"\n' > "$D/bin/mount"
for n in log sync; do printf '#!/bin/sh\n:\n' > "$D/bin/$n"; done; chmod +x "$D/bin/"*
export PATH="$D/bin:$PATH"
echo fixed > "$D/new/netd.o"; echo original | sha256sum | cut -d' ' -f1 > "$D/new/netd.o.sha256"

# start up|dead WITH|WITHOUT: one start of the phone, whether it gets to the end, and what must be in place then
at=0
start() {
    at=$((at + 1)); echo "${3:-original}" > "$D/old/netd.o"
    sh "$D/net.sh"
    got=WITHOUT; [ "$(cat "$D/old/netd.o")" = "$(cat "$D/new/netd.o")" ] && got=WITH
    [ "$got" = "$2" ] || { echo "start $at: $got, and it should be $2"; cat "$D/metadata/f25/net" || true; exit 1; }
    if [ "$1" = up ]; then sh "$D/net.sh" up; fi
}
start up WITH; start up WITH
[ ! -f "$D/metadata/f25/net" ]
start dead WITH; start up WITH; start up WITH; start dead WITH; start up WITH      # one bad start now and then
[ ! -f "$D/metadata/f25/net" ]
start dead WITH; start dead WITH; start up WITHOUT; start up WITH; start up WITH   # switched off half way twice
[ ! -f "$D/metadata/f25/net" ]
start dead WITH; start dead WITH; start up WITHOUT                                 # a phone that never starts with it
start dead WITH; start up WITHOUT; start dead WITH; start up WITHOUT
start up WITHOUT; start up WITHOUT; start dead WITHOUT; start up WITHOUT
echo better > "$D/new/netd.o"; start up WITH; start up WITH                        # an update brought another file
start up WITHOUT something-else; start up WITH                                     # not the file it was made from
rm "$D/new/netd.o"; echo original > "$D/old/netd.o"; sh "$D/net.sh"; sh "$D/net.sh" up; [ "$(cat "$D/old/netd.o")" = original ]
echo "f21net: $at starts, all as they should be"
