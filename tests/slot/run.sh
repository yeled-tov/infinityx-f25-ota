#!/bin/bash
# The start of a phone from an update slot, in a simulated computer with an ARM processor: a real Android kernel, the real first
# program of our system (its installed copy and the one of the new system), and a real Magisk in the ramdisk where a case asks for it.
# Only the maker's ramdisk (first.c) and vendor (three small files) are stand-ins. Permissive, so that it goes on whatever is missing.
# usage: run.sh SYSTEM.img KERNEL MAGISKS CASE     SYSTEM.img: as published, without patch_init.py; MAGISKS: folder with 26.4.apk, 31.1.apk
# (The Magisk of the phone where it happened is a build from after 26.4 that says 26401. It reads the rules of Android 17; 26.4 itself
# does not know one kind of them, nlmsg. So with 26.4 these are taken out of SYSTEM.img, which is changed for that.)
#   broken   installed as published, Magisk 26.4, new system as published     -> the policy never gets to the kernel (what happened)
#   repaired installed as published, Magisk 26.4, new system corrected        -> starts
#   newer    both corrected, Magisk 31.1                                      -> starts
#   clean    both corrected, no Magisk                                        -> starts, and "img" is now "tried"
#   back     both corrected, no Magisk, the new one was tried before          -> the installed system starts
#   rooted   installed corrected, Magisk 26.4, no update                      -> the installed system starts, with Magisk in its policy
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
SYSTEM=$(readlink -f "$1") KERNEL=$(readlink -f "$2") MAGISKS=$(readlink -f "$3") CASE=$4
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
installed=fixed new=fixed magisk= name=img
case "$CASE" in
    broken)   installed=old new=old magisk=26.4 ;;
    repaired) installed=old magisk=26.4 ;;
    newer)    magisk=31.1 ;;
    clean)    ;;
    back)     name=tried ;;
    rooted)   magisk=26.4 name= ;;
    *) echo "no such case"; exit 2 ;;
esac

# ---- the two systems: one file, with the correction written into its blocks where the case wants it
fixed() {
    python3 - "$HERE/../../patch" "$1" <<'P'
import sys
sys.path.insert(0, sys.argv[1])
import patch_gsi as g
fs = g.Ext4(sys.argv[2])
n = fs.lookup(g.INIT)
exts, data = g.file_extents(fs, n), fs.data(n)
if g.patch_init.is_patched(data):
    sys.exit('this system is corrected already, take an older one')
g.assert_exclusive(fs, {n: exts})
g.write_in_place(sys.argv[2], fs, exts, g.patch_init.patched(data))
fs.f.close()
P
}
if [ "$magisk" = 26.4 ]; then
    python3 - "$HERE/../../patch" "$SYSTEM" <<'P'
import re, sys
sys.path.insert(0, sys.argv[1])
import patch_gsi as g
fs = g.Ext4(sys.argv[2])
n = fs.lookup('/system/etc/selinux/plat_sepolicy.cil')
exts, data = g.file_extents(fs, n), fs.data(n)
# a comment of the same length
new, count = re.subn(rb'(?m)^\((?=(?:allowx|auditallowx|dontauditx|neverallowx) \S+ \S+ \(nlmsg )', b';', data)
g.assert_exclusive(fs, {n: exts})
g.write_in_place(sys.argv[2], fs, exts, new)
fs.f.close()
print(count, 'rules that 26.4 does not know')
P
fi
cp --sparse=always "$SYSTEM" "$W/new.img"
[ $new = old ] || fixed "$W/new.img"
if [ $installed = $new ]; then ln "$W/new.img" "$W/installed.img"; else ln -s "$SYSTEM" "$W/installed.img"; fi

# ---- vendor: nothing but the three files the policy asks for
mkdir -p "$W/vendor/etc/selinux" "$W/names/phh" "$W/names/gsi/phh"
echo 30.0 > "$W/vendor/etc/selinux/plat_sepolicy_vers.txt"
# the names of Android 11 that our system knows, as a vendor of Android 11 has them
for d in system system/system_ext system/product; do debugfs -R "dump /$d/etc/selinux/mapping/30.0.cil $W/names.cil" "$SYSTEM" > /dev/null 2>&1; cat "$W/names.cil" 2> /dev/null || true; rm -f "$W/names.cil"; done > "$W/all.cil"
grep -o '[A-Za-z0-9_]*_30_0\b' "$W/all.cil" | sort -u | while read -r n; do grep -q "(typeattribute $n)" "$W/all.cil" || echo "(typeattribute $n)"; done > "$W/vendor/etc/selinux/plat_pub_versioned.cil"
echo "$(wc -l < "$W/vendor/etc/selinux/plat_pub_versioned.cil") names of Android 11"
echo '(typeattribute slot_test)' > "$W/vendor/etc/selinux/vendor_sepolicy.cil"
[ -z "$name" ] || echo a > "$W/names/phh/$name"
python3 "$HERE/disk.py" --metadata-only "$W/names/gsi/phh/lp_metadata" $(($(stat -L -c %s "$W/new.img") / 512))
mke2fs -q -t ext4 -d "$W/vendor" "$W/vendor.img" 8M
mke2fs -q -t ext4 -d "$W/names" "$W/names.img" 16M
python3 "$HERE/disk.py" "$W/disk.img" "$W/installed.img" "$W/new.img" "$W/vendor.img" "$W/names.img"
rm -f "$W/new.img" "$W/installed.img"

# ---- the ramdisk
mkdir "$W/rd"
aarch64-linux-gnu-gcc -static -Os -Wall -Werror -o "$W/rd/init" "$HERE/first.c"
# the drivers of the disk come from the ramdisk that lies beside the kernel: two archives, one after the other, the drivers in the second
mkdir -p "$W/k" "$W/rd/drivers"
python3 - "$(dirname "$KERNEL")/ramdisk.img" "$W/k" <<'P'
import subprocess, sys, zlib
b, n = open(sys.argv[1], 'rb').read(), 0
while b[:2] == b'\x1f\x8b':
    d = zlib.decompressobj(31)
    archive, b, n = d.decompress(b), d.unused_data.lstrip(b'\0'), n + 1
    subprocess.run(['cpio', '-idm', '--quiet', '--no-absolute-filenames', '*virtio_*.ko'], input=archive, cwd=sys.argv[2], check=True)
print(n, 'archives beside the kernel')
P
find "$W/k" -name 'virtio_mmio.ko' -exec cp {} "$W/rd/drivers/" \; -o -name 'virtio_blk.ko' -exec cp {} "$W/rd/drivers/" \;
[ "$(ls "$W/rd/drivers" | wc -l)" = 2 ] || { echo "::error::no driver for the disk"; exit 2; }
(cd "$W/rd" && find init drivers | cpio -o -H newc --quiet -R 0:0 > "$W/ramdisk.cpio")
if [ -n "$magisk" ]; then
    mkdir "$W/m"; unzip -q "$MAGISKS/$magisk.apk" 'lib/*' 'assets/*' -d "$W/m"; cd "$W/m"
    cp lib/x86_64/libmagiskboot.so magiskboot; chmod 755 magiskboot
    cp lib/arm64-v8a/libmagiskinit.so magiskinit
    printf 'KEEPVERITY=true\nKEEPFORCEENCRYPT=true\nRECOVERYMODE=false\n' > config
    cp "$W/ramdisk.cpio" orig.cpio
    if [ $magisk = 26.4 ]; then
        ./magiskboot compress=xz lib/arm64-v8a/libmagisk64.so magisk64.xz; ./magiskboot compress=xz assets/stub.apk stub.xz
        add=("add 0644 overlay.d/sbin/magisk64.xz magisk64.xz" "add 0644 overlay.d/sbin/stub.xz stub.xz")
    else
        ./magiskboot compress=xz lib/arm64-v8a/libmagisk.so magisk.xz; ./magiskboot compress=xz lib/arm64-v8a/libinit-ld.so init-ld.xz
        add=("add 0644 overlay.d/sbin/magisk.xz magisk.xz" "add 0644 overlay.d/sbin/init-ld.xz init-ld.xz")
    fi
    ./magiskboot cpio "$W/ramdisk.cpio" "add 0750 init magiskinit" "mkdir 0750 overlay.d" "mkdir 0750 overlay.d/sbin" "${add[@]}" \
        "patch" "backup orig.cpio" "mkdir 000 .backup" "add 000 .backup/.magisk config"
    cd - > /dev/null
fi

# ---- start it
LOG=${LOG:-$PWD/slot-$CASE.log}
timeout 1500 qemu-system-aarch64 -M virt -cpu cortex-a57 -smp 4 -m 3072 -accel tcg,thread=multi -kernel "$KERNEL" -initrd "$W/ramdisk.cpio" \
    -append "console=ttyAMA0 androidboot.hardware=virt androidboot.selinux=permissive androidboot.boot_devices=a003e00.virtio_mmio androidboot.slot_suffix=_a printk.devkmsg=on ignore_loglevel panic=5" \
    -drive file="$W/disk.img",if=none,id=d,format=raw,cache=unsafe -device virtio-blk-device,drive=d \
    -nographic -no-reboot < /dev/null > "$LOG" 2>&1 || echo "(ended with $?)"
grep -a -E "slot-test|phh |phh_ota|init second stage|policy loaded|policy capability network|magisk" "$LOG" | cut -c1-200 | head -80 || true

# ---- how it went
moved=no;  ! grep -a -q "phh mount returned 0" "$LOG" || moved=yes
policy=no; ! grep -a -q "slot-test: init is u:r:init:s0\|init: init second stage started" "$LOG" || policy=yes
names=$(grep -a -o -E "slot-test: img (yes|no) tried (yes|no)" "$LOG" | tail -1 | cut -d' ' -f2-)
got="moved $moved, policy $policy, $names"
case "$CASE" in
    broken)   want="moved yes, policy no, img yes tried no" ;;
    repaired) want="moved yes, policy yes, img yes tried no" ;;
    newer|clean) want="moved yes, policy yes, img no tried yes" ;;
    back)     want="moved no, policy yes, img no tried yes" ;;
    rooted)   want="moved no, policy yes, img no tried no" ;;
esac
echo "$CASE: $got"
[ "$got" = "$want" ] || { echo "::error::$CASE: $got; expected: $want"; exit 1; }
