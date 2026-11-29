#!/bin/bash
# Add files to the system image with debugfs.
# LIST has one file per line:  LOCAL_FILE  IMAGE_PATH  MODE [replace]   (e.g. "f25d.sh /system/bin/f25d.sh 0755")
# "replace" allows overwriting a file that is already in the image (it gets the same owner/mode/label rules).
# New files and missing parent folders get root:root and u:object_r:system_file:s0 (folders 0755).
# The image is checked with e2fsck before and after; any new problem, or a file that does not read back
# identical, fails the build.
# usage: inject_files.sh system.img LIST
set -euo pipefail
IMG=$1
LIST=$2
WORK=$(mktemp -d)
LABEL=$WORK/selabel
printf 'u:object_r:system_file:s0\0' > "$LABEL"

fsck_state() {
  set +e
  e2fsck -fn "$IMG" > "$1.full" 2>&1
  echo $? > "$1.rc"
  set -e
  grep -v -E '^(e2fsck [0-9]|Pass [0-9]|.*: [0-9]+/[0-9]+ files )' "$1.full" > "$1" || true
}

exists() { debugfs -R "stat $1" "$IMG" 2>&1 | grep -q '^Inode:'; }

fsck_state "$WORK/before"
echo "e2fsck before: exit $(cat "$WORK/before.rc")"

CMDS=$WORK/cmds
: > "$CMDS"
declare -A made
while read -r src dst mode flag; do
  [ -n "${src:-}" ] || continue
  case "$src" in \#*) continue ;; esac
  test -f "$src"
  if exists "$dst"; then
    if [ "${flag:-}" = replace ]; then printf 'rm %s\n' "$dst" >> "$CMDS"; else echo "already in image: $dst"; exit 1; fi
  fi
  # create missing parent folders, top-down
  parent=$(dirname "$dst"); todo=()
  while [ "$parent" != / ] && [ -z "${made[$parent]:-}" ] && ! exists "$parent"; do
    todo=("$parent" "${todo[@]}"); parent=$(dirname "$parent")
  done
  for d in "${todo[@]}"; do
    made[$d]=1
    printf 'mkdir %s\nsif %s mode 040755\nsif %s uid 0\nsif %s gid 0\nea_set -f %s %s security.selinux\n' \
      "$d" "$d" "$d" "$d" "$LABEL" "$d" >> "$CMDS"
  done
  printf 'cd %s\nwrite %s %s\ncd /\nsif %s mode 0100%s\nsif %s uid 0\nsif %s gid 0\nea_set -f %s %s security.selinux\n' \
    "$(dirname "$dst")" "$(readlink -f "$src")" "$(basename "$dst")" "$dst" "${mode#0}" "$dst" "$dst" "$LABEL" "$dst" >> "$CMDS"
done < "$LIST"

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

while read -r src dst mode flag; do
  [ -n "${src:-}" ] || continue
  case "$src" in \#*) continue ;; esac
  debugfs -R "dump $dst $WORK/back" "$IMG" 2>/dev/null
  cmp "$src" "$WORK/back"
  debugfs -R "ea_get $dst security.selinux" "$IMG" 2>/dev/null | grep -q 'u:object_r:system_file:s0'
  debugfs -R "stat $dst" "$IMG" 2>/dev/null | grep -q -E "Mode: +0*${mode#0}"
  echo "ok: $dst ($mode)"
done < "$LIST"
rm -rf "$WORK"
