#!/bin/bash
# The protection in f21/f21net.sh: a phone that does not start with the network program goes on without it, and one that was
# only switched off half way gets it back. Runs on any computer: the paths are in a folder of its own, and "mount" and
# "umount" are copies.
set -eu
cd "$(dirname "$0")/.."
ALL=$(mktemp -d); trap 'rm -rf "${ALL:?}"' EXIT
phone() {                                              # a new phone with nothing noted yet: a folder of its own
D=$ALL/$1; mkdir "$D"
sed -e "s|^NEW=/system/etc/f21/|NEW=$D/new/|" -e "s|^APEX=.*|APEX=$D/apex|" -e "s|^OWN=.*|OWN=$D/own|" \
    -e "s|^TRY=/metadata/|TRY=$D/metadata/|" -e "s|^LOG=.*|LOG=$D/log|" f21/f21net.sh > "$D/net.sh"
[ "$(grep -c "$D" "$D/net.sh")" = 5 ] || { echo "f21net.sh has other paths now"; exit 1; }
mkdir "$D/bin" "$D/new"
cat > "$D/bin/mount" <<'E2'
#!/bin/sh
[ "$1 $2" = "-t tmpfs" ] && exit 0
[ ! -f "$BROKEN" ] || [ -f "$3" ] || exit 1
rm -rf "$4.was"; cp -r "$4" "$4.was"; if [ -d "$3" ]; then cp "$3"/* "$4/"; else cp "$3" "$4"; fi
E2
cat > "$D/bin/umount" <<'E2'
#!/bin/sh
if [ -e "$1.was" ]; then rm -rf "$1"; mv "$1.was" "$1"; elif [ "${1##*/}" = own ]; then rm -rf "$1"; mkdir "$1"; else exit 1; fi
E2
printf '#!/bin/sh\necho "label $2"\n' > "$D/bin/ls"
for n in log sync; do printf '#!/bin/sh\n:\n' > "$D/bin/$n"; done; chmod +x "$D/bin/"*
export PATH="$D/bin:$PATH" BROKEN="$D/broken"
echo fixed > "$D/new/netd.o"; echo original | sha256sum | cut -d' ' -f1 > "$D/new/netd.o.sha256"

at=0; P=$D/apex/etc/bpf/mainline
}

# start up|dead WITH|WITHOUT: one start of the phone, whether it gets to the end, and what must be in place then
start() {
    at=$((at + 1)); rm -rf "$D/apex" "$D/own"; mkdir -p "$P" "$D/apex/bin"
    echo loader > "$D/apex/bin/netbpfload"; echo other > "$P/clatd.o"; echo "${3:-original}" > "$P/netd.o"
    sh "$D/net.sh"
    got=WITHOUT; [ "$(cat "$P/netd.o")" = "$(cat "$D/new/netd.o")" ] && got=WITH
    [ "$got $(cat "$P/clatd.o" "$D/apex/bin/netbpfload" | tr '\n' ' ')" = "$2 other loader " ] || { echo "start $at: $got, and it should be $2"; cat "$D/metadata/f25/net" "$D/log" || true; exit 1; }
    [ "$1" = up ] || return 0
    sh "$D/net.sh" up
    [ "$(cat "$P/netd.o")" = "${3:-original}" ] && [ ! -e "$D/own" ] || { echo "start $at: something stays in memory"; exit 1; }
}
none() { [ ! -f "$D/metadata/f25/net" ] || { echo "something is still noted"; exit 1; }; }

# what happens to each phone; they are tried at the same time
good()    { start up WITH; start up WITH; none; start dead WITH; start up WITH; start up WITH; start dead WITH; start up WITH; none; }      # one bad start now and then
offtwice() { start dead WITH; start dead WITH; start up WITHOUT; start up WITH; start up WITH; none; }                                     # switched off half way twice
never() {                                              # it never starts with it, until an update brings another file
    start dead WITH; start dead WITH; start up WITHOUT; start dead WITH; start up WITHOUT; start dead WITH; start up WITHOUT
    start up WITHOUT; start dead WITHOUT; start up WITHOUT; echo better > "$D/new/netd.o"; start up WITH; none
}
others() {
    start up WITHOUT something-else; start up WITH     # not the file it was made from
    touch "$BROKEN"; start up WITHOUT; rm "$BROKEN"; start up WITH; none     # half of it could not be put in place
    rm "$D/new/netd.o"; sh "$D/net.sh"; sh "$D/net.sh" up; [ "$(cat "$P/netd.o")" = original ]
}
for x in good offtwice never others; do ( phone $x; $x; echo "f21net, $x: $at starts, all as they should be" ) > "$ALL/$x.txt" 2>&1 & echo $! > "$ALL/$x.pid"; done
bad=0
for x in good offtwice never others; do wait "$(cat "$ALL/$x.pid")" || { bad=1; echo "f21net, $x: FAILED"; }; cat "$ALL/$x.txt"; done
exit $bad
