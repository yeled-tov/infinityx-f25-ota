#!/bin/bash
# The image for the Qin F21 Pro, made from the finished image of the Qin F25. The same system with everything in it, but:
#   - without what that phone cannot use (f21/remove.txt), and smaller, because its "super" partition is
#   - the settings app calls itself "F21" (built with F25_PHONE=F21)
#   - features the vendor declares by mistake are taken back (f21/features.xml)
#   - the system's network program is one that this phone's kernel can work with (scripts/patch_bpf.py, f21/f21net.sh)
#   - the star, the green key and OK of its keypad are known (scripts/f21_keys.py)
#   - the home screen has four rows and the clock on it is as high as one of them (scripts/f21_launcher.py)
#   - its graphics chip is woken before the screen's service comes to it (f21/f21gpu.rc)
#   - updates on the phone take a slot of 4 GiB, as phh-ota had it, not 6: a phone of 32 GB has less to spare
# Everything else that differs is decided on the phone by ro.board.platform (mt6761): f25d.sh, f25keys, Phone.java, rw-system.sh.
# usage: make_f21.sh SYSTEM.img OUT.img F21SETTINGS.apk
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
IN=$1 OUT=$2 APK=$3
# Two boards of this phone are sold. "super" is 4 GiB in one and 3.5 GiB in the other, where the vendor takes 313 MiB, the
# partition table 1 and the group 1 more: what is left there is the most that both can take.
BYTES=$((3268 * 1048576))
python3 "$HERE/shrink_ext4.py" make "$IN" "$OUT" $BYTES "$HERE/../f21/remove.txt"
python3 "$HERE/shrink_ext4.py" check "$IN" "$OUT" "$HERE/../f21/remove.txt"
python3 "$HERE/../patch/patch_gsi.py" "$OUT" --slot-4g
L=$(mktemp) NET=$(mktemp -d)
python3 "$HERE/patch_bpf.py" "$IN" "$NET/netd.o"
python3 "$HERE/f21_keys.py" "$IN" "$NET/mtk-kpd.kl"
echo "$APK /system/priv-app/F25Settings/F25Settings.apk 0644 replace" > "$L"
if python3 "$HERE/f21_launcher.py" "$IN" "$NET/launcher.apk"; then
    echo "$NET/launcher.apk /system/system_ext/priv-app/Launcher3QuickStep/Launcher3QuickStep.apk 0644 replace" >> "$L"
else
    echo "::warning::F21: the clock on the home screen keeps its size and lies over the row below"
fi
echo "$HERE/../f21/features.xml /system/etc/permissions/f21-features.xml 0644" >> "$L"
echo "$NET/netd.o /system/etc/f21/netd.o 0644" >> "$L"
echo "$NET/netd.o.sha256 /system/etc/f21/netd.o.sha256 0644" >> "$L"
echo "$NET/mtk-kpd.kl /system/usr/keylayout/mtk-kpd.kl 0644" >> "$L"
echo "$HERE/../f21/f21net.sh /system/bin/f21net.sh 0755" >> "$L"
echo "$HERE/../f21/f21net.rc /system/etc/init/f21net.rc 0644" >> "$L"
echo "$HERE/../f21/f21gpu.rc /system/etc/init/f21gpu.rc 0644" >> "$L"
bash "$HERE/inject_files.sh" "$OUT" "$L"
rm -rf "$L" "$NET"
[ "$(stat -c %s "$OUT")" = $BYTES ]
