#!/system/bin/sh
# Qin F21 Pro: put the network program that this phone's kernel can work with (/system/etc/f21/netd.o, made by
# scripts/patch_bpf.py, which says why) over the original, just before Android loads it. If the original is not the file
# it was made from, nothing is done.
# A phone that starts matters more than its network: every start with it is counted before and taken back once the phone is
# up ("f21net.sh up"). After two starts in a row that did not get there the next one goes without it. That may also have
# been someone who switched the phone off half way, so the start after that tries it again; when leaving it out has helped
# three times it stays out, until an update brings another file.
NEW=/system/etc/f21/netd.o
OLD=/apex/com.android.tethering/etc/bpf/mainline/netd.o
TRY=/metadata/f25/net
say() { log -t f21net "$1"; echo "f21net: $1" > /dev/kmsg; }
sum() { set -- $(sha256sum < "$1"); echo "$1"; }
note() { mkdir -p "${TRY%/*}"; echo "$own $1 $2" > $TRY; sync; }

[ -s $NEW ] && [ -f $OLD ] || { say "no file"; exit 0; }
own=$(sum $NEW); of=; n=; helped=
[ -f $TRY ] && read -r of n helped < $TRY
[ "$of" = "$own" ] || { n=0; helped=0; }
n=${n:-0}; helped=${helped:-0}
if [ "$1" = up ]; then
    if [ "$(sum $OLD)" = "$own" ]; then rm -f $TRY
    elif [ "$n" -ge 2 ] && [ "$helped" -lt 2 ]; then note 1 $((helped + 1)); fi
    exit 0
fi
[ "$n" -lt 2 ] || { say "the phone did not start with it, left out this time"; exit 0; }
[ "$(sum $OLD)" = "$(cat $NEW.sha256)" ] || { say "the original is another one, left as it is"; exit 0; }
note $((n + 1)) "$helped"
if mount -o bind $NEW $OLD; then say "in place"; else say "cannot be put in place"; fi
exit 0
