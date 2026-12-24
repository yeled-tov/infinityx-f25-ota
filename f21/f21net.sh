#!/system/bin/sh
# Qin F21 Pro: let Android load the network program that this phone's kernel can work with (/system/etc/f21/netd.o, made by
# scripts/patch_bpf.py, which says why) instead of the original. If the original is not the file it was made from, nothing is
# done. The loader takes programs only from the file system it was itself started from; at any other it stops, and the phone
# waits for it for ever. So it gets a small file system in memory: itself and all of its programs, with this one exchanged.
#   f21net.sh          just before the loading
#   f21net.sh watch    beside it: a loading that does not end is ended by starting the phone again
#   f21net.sh up       the phone is up: the memory is given back
# A phone that starts matters more than its network: every start with it is counted before and taken back once the phone is
# up. After two starts in a row that did not get there the next one goes without it. That may also have been someone who
# switched the phone off half way, so the start after that tries it again; when leaving it out has helped three times it
# stays out, until an update brings another file.
NEW=/system/etc/f21/netd.o
APEX=/apex/com.android.tethering
OWN=/mnt/f21net
TRY=/metadata/f25/net
LOG=/dev/kmsg
LOADER=$APEX/bin/netbpfload
ALL=$APEX/etc/bpf/mainline
OLD=$ALL/netd.o
say() { log -t f21net "$1"; echo "f21net: $1" > $LOG; }
sum() { set -- $(sha256sum < "$1"); echo "$1"; }
label() { set -- $(ls -dZ "$1"); echo "$1"; }
note() { mkdir -p "${TRY%/*}"; echo "$own $1 $2" > $TRY; sync; }
back() { umount $ALL; umount $LOADER; umount $OWN; rmdir $OWN; } 2> /dev/null
put() {
    mkdir -p $OWN && mount -t tmpfs -o mode=755 f21net $OWN || return 1
    cp -r --preserve=all $ALL $OWN/mainline && cp --preserve=all $LOADER $OWN/netbpfload && cat $NEW > $OWN/mainline/netd.o || return 1
    [ "$(sum $OWN/mainline/netd.o)" = "$own" ] && [ "$(label $OWN/mainline/netd.o)" = "$(label $OLD)" ] && [ "$(label $OWN/netbpfload)" = "$(label $LOADER)" ] || return 1
    mount -o bind $OWN/netbpfload $LOADER && mount -o bind $OWN/mainline $ALL
}

if [ "$1" = watch ]; then
    sleep 60
    [ "$(getprop bpf.progs_loaded)" != 1 ] && grep -q " $LOADER " /proc/mounts || exit 0
    say "the loading did not end, starting again"; sync; setprop sys.powerctl reboot
    exit 0
fi
[ -s $NEW ] && [ -f $OLD ] || { say "no file"; exit 0; }
own=$(sum $NEW); of=; n=; helped=
[ -f $TRY ] && read -r of n helped < $TRY
[ "$of" = "$own" ] || { n=0; helped=0; }
n=${n:-0}; helped=${helped:-0}
if [ "$1" = up ]; then
    if [ "$(sum $OLD)" = "$own" ]; then rm -f $TRY; back
    elif [ "$n" -ge 2 ] && [ "$helped" -lt 2 ]; then note 1 $((helped + 1)); fi
    exit 0
fi
[ "$n" -lt 2 ] || { say "the phone did not start with it, left out this time"; exit 0; }
[ "$(sum $OLD)" = "$(cat $NEW.sha256)" ] || { say "the original is another one, left as it is"; exit 0; }
note $((n + 1)) "$helped"
if put; then say "in place"; else back; say "cannot be put in place"; fi
exit 0
