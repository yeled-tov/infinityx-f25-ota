#!/bin/bash
# Add the translation overlay APKs to the system image:
#   /system/product/overlay/<name>/<name>.apk   (root:root, 0755 dir / 0644 file, u:object_r:system_file:s0)
# The image is checked with e2fsck before and after; any new problem, or a file that does not read back
# identical, fails the build.
# usage: inject_overlays.sh system.img overlay_dir
set -euo pipefail
IMG=$1
DIR=$2
WORK=$(mktemp -d)
LABEL=$WORK/selabel
printf 'u:object_r:system_file:s0\0' > "$LABEL"
BASE=/system/product/overlay

fsck_state() {
  set +e
  e2fsck -fn "$IMG" > "$1.full" 2>&1
  echo $? > "$1.rc"
  set -e
  grep -v -E '^(e2fsck [0-9]|Pass [0-9]|.*: [0-9]+/[0-9]+ files )' "$1.full" > "$1" || true
}

fsck_state "$WORK/before"
echo "e2fsck before: exit $(cat "$WORK/before.rc")"

CMDS=$WORK/cmds
: > "$CMDS"
for apk in "$DIR"/*.apk; do
  n=$(basename "$apk" .apk)
  d=$BASE/$n
  cat >> "$CMDS" <<EOF
mkdir $d
sif $d mode 040755
sif $d uid 0
sif $d gid 0
ea_set -f $LABEL $d security.selinux
cd $d
write $apk $n.apk
cd /
sif $d/$n.apk mode 0100644
sif $d/$n.apk uid 0
sif $d/$n.apk gid 0
ea_set -f $LABEL $d/$n.apk security.selinux
EOF
done
debugfs -w -f "$CMDS" "$IMG" > "$WORK/debugfs.log" 2>&1
cat "$WORK/debugfs.log"
if grep -v '^debugfs' "$WORK/debugfs.log" | grep -q -v -E '^(Allocated inode: [0-9]+)?$'; then
  echo "debugfs reported something unexpected"; exit 1
fi

fsck_state "$WORK/after"
echo "e2fsck after: exit $(cat "$WORK/after.rc")"
if [ "$(cat "$WORK/after.rc")" != "$(cat "$WORK/before.rc")" ] || ! diff "$WORK/before" "$WORK/after"; then
  echo "e2fsck result changed:"; cat "$WORK/after.full"; exit 1
fi

for apk in "$DIR"/*.apk; do
  n=$(basename "$apk" .apk)
  debugfs -R "dump $BASE/$n/$n.apk $WORK/back.apk" "$IMG" 2>/dev/null
  cmp "$apk" "$WORK/back.apk"
  debugfs -R "ea_get $BASE/$n/$n.apk security.selinux" "$IMG" 2>/dev/null | grep -q 'u:object_r:system_file:s0'
  debugfs -R "stat $BASE/$n/$n.apk" "$IMG" 2>/dev/null | grep -q -E 'Mode: +0644'
  echo "ok: $BASE/$n/$n.apk"
done
rm -rf "$WORK"
