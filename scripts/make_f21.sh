#!/bin/bash
# The image for the Qin F21 Pro, made from the finished image of the Qin F25. The same system with everything in it, but:
#   - without what that phone cannot use (f21/remove.txt), and smaller, because its "super" partition is
#   - the settings app calls itself "F21" (built with F25_PHONE=F21)
#   - features the vendor declares by mistake are taken back (f21/features.xml)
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
L=$(mktemp)
echo "$APK /system/priv-app/F25Settings/F25Settings.apk 0644 replace" > "$L"
echo "$HERE/../f21/features.xml /system/etc/permissions/f21-features.xml 0644" >> "$L"
bash "$HERE/inject_files.sh" "$OUT" "$L"
rm -f "$L"
[ "$(stat -c %s "$OUT")" = $BYTES ]
