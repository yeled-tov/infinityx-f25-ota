#!/bin/bash
# The image for the Qin F21 Pro, made from the finished image of the Qin F25. The same system with everything in it, but:
#   - without what that phone cannot use (f21/remove.txt), and smaller, because its "super" partition is
#   - the settings app calls itself "F21" (built with F25_PHONE=F21)
#   - features the vendor declares by mistake are taken back (f21/features.xml; on the newer phone fewer, f21/f21red.rc)
#   - face unlock only on a phone that has a camera on the front (f21/f21face.sh)
#   - the system's network program is one that this phone's kernel can work with (scripts/patch_bpf.py, f21/f21net.sh)
#   - the star, the green key and OK of its keypad are known (scripts/f21_keys.py)
#   - the home screen has four rows and the clock on it is as high as one of them (scripts/f21_launcher.py)
#   - nothing is drawn blurred: its graphics chip is too weak for that
#   - its video encoder is used
#   - Android leaves the light of the keys alone, f25keys switches it (scripts/f21_light.py)
#   - compiling in the background leaves two of its four cores free (f21/f21cpu.rc)
#   - its graphics chip is woken before the screen's service comes to it (f21/f21gpu.rc)
#   - a phone with a PIN can be opened: a mistake in the maker's part for the keys is corrected at every start (f21/f21key.sh)
#   - a computer sees it as "Qin F21 Pro" (scripts/mtp_name.py)
#   - MediaTek's part for calls over the network is the one that knows its modem: calls over Wi-Fi
#   - updates on the phone take a slot of 4 GiB, as phh-ota had it, not 6: a phone of 32 GB has less to spare
# Everything else that differs is decided on the phone by ro.board.platform (mt6761): f25d.sh, f25keys, Phone.java, rw-system.sh.
# usage: make_f21.sh SYSTEM.img OUT.img F21SETTINGS.apk F21MTP.apk F21IMS.apk.gz NUMBER   (of this phone's update: it counts its own)
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
IN=$1 OUT=$2 APK=$3 MTP=$4 IMS=$5 NUMBER=$6
# There are two phones of this name. "super" is 4 GiB in the older one and 3.5 GiB in the newer (a red strip in its charging socket), where the vendor takes 313 MiB, the
# partition table 1 and the group 1 more: 3268 MiB is the most that both can take. 64 of them are left for the apps that a shop puts into a
# kosher phone. Never more than this again: a phone that has such apps could not finish an update that is bigger.
BYTES=$((3204 * 1048576))
python3 "$HERE/shrink_ext4.py" make "$IN" "$OUT" $BYTES "$HERE/../f21/remove.txt"
python3 "$HERE/shrink_ext4.py" check "$IN" "$OUT" "$HERE/../f21/remove.txt"
python3 "$HERE/../patch/patch_gsi.py" "$OUT" --slot-4g --renumber "$NUMBER"
L=$(mktemp) NET=$(mktemp -d)
python3 "$HERE/patch_bpf.py" "$IN" "$NET/netd.o"
python3 "$HERE/f21_keys.py" "$IN" "$NET/mtk-kpd.kl"
echo "$APK /system/priv-app/F25Settings/F25Settings.apk 0644 replace" > "$L"
if python3 "$HERE/f21_launcher.py" "$IN" "$NET/launcher.apk"; then
    echo "$NET/launcher.apk /system/system_ext/priv-app/Launcher3QuickStep/Launcher3QuickStep.apk 0644 replace" >> "$L"
else
    echo "::warning::F21: the clock on the home screen keeps its size and lies over the row below"
fi
if python3 "$HERE/f21_light.py" "$IN" "$NET/lineage-res.apk"; then
    echo "$NET/lineage-res.apk /system/framework/org.lineageos.platform-res.apk 0644 replace" >> "$L"
else
    echo "::warning::F21: Android switches the light of the keys on for ever; f25keys puts it out twice a minute"
fi
# ro.surface_flinger.supports_background_blur: the graphics chip is too weak. debug.stagefright.c2inputsurface=-1 is for phones whose
# video encoder is of the new kind (Codec2); it hides those of the old kind (OMX), which this phone has, and then no video is recorded
found=0
for P in /system/product/etc/build.prop /system/system_ext/etc/build.prop /system/build.prop; do
    debugfs -R "dump $P $NET/prop" "$IN" > /dev/null 2>&1
    N="$NET/$(echo $P | tr / _)"
    sed -e 's/^ro.surface_flinger.supports_background_blur=1$/ro.surface_flinger.supports_background_blur=0/' \
        -e 's/^debug.stagefright.c2inputsurface=-1$/debug.stagefright.c2inputsurface=0/' "$NET/prop" > "$N"
    if ! cmp -s "$NET/prop" "$N"; then echo "$N $P 0600 replace" >> "$L"; fi
    ! grep -q '^debug.stagefright.c2inputsurface=0$' "$N" || found=1
done
[ $found = 1 ] || echo "::warning::F21: the setting for its video encoder was not found, no video may be recorded"
echo "$HERE/../f21/features.xml /system/etc/permissions/f21-features.xml 0644" >> "$L"
echo "$HERE/../f21/features-red.xml /system/etc/f21/features-red.xml 0644" >> "$L"
echo "$HERE/../f21/f21red.rc /system/etc/init/f21red.rc 0644" >> "$L"
# face unlock, for phones with a camera on the front: its two overlays go into one folder, which can be covered like that of the app
for A in FaceUnlockOverlay FaceUnlock__infinity_gsi__auto_generated_rro_product; do
    debugfs -R "dump /system/product/overlay/$A.apk $NET/$A.apk" "$IN" > /dev/null 2>&1
    [ -s "$NET/$A.apk" ] || { echo "::error::F21: $A.apk is not in the image, face unlock would not work"; exit 1; }
    echo "$NET/$A.apk /system/product/overlay/FaceUnlock/$A.apk 0644" >> "$L"
done
echo "nothing" > "$NET/nothing"
echo "$NET/nothing /system/etc/f21/none/nothing 0644" >> "$L"
echo "$HERE/../f21/features-front.xml /system/etc/f21/features-front.xml 0644" >> "$L"
echo "$HERE/../f21/f21face.sh /system/bin/f21face.sh 0755" >> "$L"
echo "$HERE/../f21/f21face.rc /system/etc/init/f21face.rc 0644" >> "$L"
echo "$NET/netd.o /system/etc/f21/netd.o 0644" >> "$L"
echo "$NET/netd.o.sha256 /system/etc/f21/netd.o.sha256 0644" >> "$L"
echo "$NET/mtk-kpd.kl /system/usr/keylayout/mtk-kpd.kl 0644" >> "$L"
echo "$HERE/../f21/f21net.sh /system/bin/f21net.sh 0755" >> "$L"
echo "$HERE/../f21/f21net.rc /system/etc/init/f21net.rc 0644" >> "$L"
echo "$HERE/../f21/f21cpu.rc /system/etc/init/f21cpu.rc 0644" >> "$L"
echo "$HERE/../f21/f21gpu.rc /system/etc/init/f21gpu.rc 0644" >> "$L"
echo "$HERE/../f21/f21key.sh /system/bin/f21key.sh 0755" >> "$L"
echo "$HERE/../f21/f21key.rc /system/etc/init/f21key.rc 0644" >> "$L"
gzip -t "$IMS"
echo "$IMS /system/etc/f25-ims.apk.gz 0644 replace" >> "$L"
[ ! -s "$MTP" ] || echo "$MTP /system/priv-app/MtpService/MtpService.apk 0644 replace" >> "$L"
bash "$HERE/inject_files.sh" "$OUT" "$L"
rm -rf "$L" "$NET"
[ "$(stat -c %s "$OUT")" = $BYTES ]
