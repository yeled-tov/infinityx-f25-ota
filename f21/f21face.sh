#!/system/bin/sh
# Face unlock on the Qin F21 Pro (f21face.rc, at every start before Android reads what the phone has).
# The newer phone always has a camera on the front (f21red.rc). Of the older one there are two kinds: the maker's kernel has a second
# sensor in it (sp2507, 2 megapixels), and not every phone does. Which one this is only the camera's own service knows, and it is
# asked when Android is up (f21_front in f25d.sh): the answer lies in a file and counts from the next start on.
# Without a camera on the front the app and its settings are covered with an empty folder, and nothing offers to look at a face.
N=/system/etc/f21
[ "$(getprop ro.product.board)" = AGN_3224WPA_F21PRO_C3BW_MV3224_P0_V02 ] && exit 0
if [ -f /data/system/f25/front ]; then
    mount -o bind $N/features-front.xml /system/etc/permissions/f21-features.xml
else
    for d in /system/system_ext/priv-app/FaceUnlock /system/product/overlay/FaceUnlock; do mount -o bind $N/none $d; done
fi
