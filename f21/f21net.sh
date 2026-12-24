#!/system/bin/sh
# Qin F21 Pro: put the network program that this phone's kernel can work with (/system/etc/f21/netd.o, made by
# scripts/patch_bpf.py, which says why) over the original, just before Android loads it. If the original is not the file
# it was made from, nothing is done.
# A phone that starts matters more than its network: every start with it is counted before and taken back once the phone is
# up ("f21net.sh up"). After two starts in a row that did not get there it is left out, until an update brings another file.
NEW=/system/etc/f21/netd.o
OLD=/apex/com.android.tethering/etc/bpf/mainline/netd.o
TRY=/metadata/f25/net
say() { log -t f21net "$1"; echo "f21net: $1" > /dev/kmsg; }

[ -s $NEW ] && [ -f $OLD ] || { say "no file"; exit 0; }
own=$(sha256sum < $NEW); own=${own%% *}
read -r of n 2> /dev/null < $TRY
[ "$of" = "$own" ] || n=0
if [ "$1" = up ]; then
    if [ "${n:-0}" -lt 2 ]; then rm -f $TRY; fi
    exit 0
fi
[ "${n:-0}" -lt 2 ] || { say "the phone did not start with it twice, left out"; exit 0; }
sum=$(sha256sum < $OLD)
[ "${sum%% *}" = "$(cat $NEW.sha256)" ] || { say "the original is another one, left as it is"; exit 0; }
mkdir -p "${TRY%/*}"; echo "$own $((${n:-0} + 1))" > $TRY; sync
if mount -o bind $NEW $OLD; then say "in place"; else say "cannot be put in place"; fi
exit 0
