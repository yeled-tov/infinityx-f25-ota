#!/system/bin/sh
# Debugging asks on the screen before it lets a computer in: this system's program for it (adbd) does not, and
# /system/etc/f25/adbd, made from it by scripts/patch_adbd.py, does. The original lies in a signed module, so this one is put
# over it at every start, before anything starts it. If the original is not the file it was made from, nothing is done.
NEW=${F25ADB_NEW:-/system/etc/f25/adbd}
OLD=${F25ADB_OLD:-/apex/com.android.adbd/bin/adbd}
OWN=${F25ADB_OWN:-/mnt/f25adb}
say() { log -t f25adb "$1"; echo "f25adb: $1" > /dev/kmsg; } 2> /dev/null
sum() { set -- $(sha256sum < "$1"); echo "$1"; }
label() { set -- $(ls -dZ "$1"); echo "$1"; }
# in memory, because it needs the owner and the label of the original
put() {
    mkdir -p $OWN && mount -t tmpfs -o mode=755 f25adb $OWN || return 1
    cp --preserve=all $OLD $OWN/adbd && cat $NEW > $OWN/adbd || return 1
    [ "$(sum $OWN/adbd)" = "$(sum $NEW)" ] && [ "$(label $OWN/adbd)" = "$(label $OLD)" ] || return 1
    mount -o bind $OWN/adbd $OLD
}
[ -s $NEW ] && [ -f $OLD ] || { say "no file"; exit 0; }
[ "$(sum $OLD)" = "$(cat $NEW.sha256)" ] || { say "the original is another one, left as it is"; exit 0; }
if put; then say "in place"; else umount $OWN 2> /dev/null; rmdir $OWN 2> /dev/null; say "cannot be put in place"; fi
exit 0
