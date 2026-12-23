#!/system/bin/sh
# stands in for f25d.sh on the emulator: the same two calls of f25ed.sh, and it keeps adb alive, which the blocks turn off
DIR=/data/user_de/0/org.f25.settings/files
while [ ! -d "${DIR%/files}" ]; do sleep 1; done
[ -e /dev/wmtWifi ] || { touch /dev/wmtWifi; chmod 660 /dev/wmtWifi; }       # the emulator has no such chip
if [ ! -d "$DIR" ]; then
    p=${DIR%/files}; mkdir "$DIR"; chown "$(stat -c '%u:%g' "$p")" "$DIR"; chmod 0771 "$DIR"; chcon "$(stat -c '%C' "$p")" "$DIR"
fi
( while :; do [ "$(getprop init.svc.adbd)" = running ] || setprop ctl.start adbd; sleep 1; done ) &
sh /system/bin/f25ed.sh boot > /data/local/tmp/ed_boot.log 2>&1
setprop f25.test.booted 1
while :; do
    [ -f "$DIR/edition.req" ] && sh -x /system/bin/f25ed.sh request > /data/local/tmp/ed_request.log 2>&1
    sleep 0.3
done
