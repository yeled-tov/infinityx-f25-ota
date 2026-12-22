#!/bin/bash
# Self-test of inject_files.sh on a small image where two files share blocks, like the real system image.
# 1. control: a plain "rm" + "write" (what update 19 did) damages the other file, e2fsck stays silent, and the
#    file comparison catches it   2. inject_files.sh replaces the same file and nothing else changes
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); I=$T/img; BS=4096
mkdir -p "$T/root/system/app"
head -c $((100 * BS)) /dev/urandom > "$T/root/system/app/victim.apk"
{ cat "$T/root/system/app/victim.apk"; head -c $((200 * BS)) /dev/urandom; } > "$T/root/system/app/target.apk"
mke2fs -q -t ext4 -b $BS -I 256 -O ^has_journal,^metadata_csum,^resize_inode,uninit_bg -m 0 -d "$T/root" "$I" 4M

# store the common 100 blocks once
python3 - "$I" > "$T/share" <<'PY'
import struct, sys
sys.path.insert(0, 'patch')
from ext4x import Ext4
fs = Ext4(sys.argv[1])
v, t = fs.lookup('/system/app/victim.apk'), fs.lookup('/system/app/target.apk')
(_, vl, vp, _), = fs.extents(fs.inode(v)[40:100])
(_, tl, tp, _), = fs.extents(fs.inode(t)[40:100])
assert (vl, tl) == (100, 300), (vl, tl)
node = struct.pack('<HHHHI', 0xF30A, 2, 4, 0, 0) + struct.pack('<IHHI', 0, 100, 0, vp) + struct.pack('<IHHI', 100, 200, 0, tp + 100)
g, i = divmod(t - 1, fs.ipg)
with open(sys.argv[1], 'r+b') as f:
    f.seek(fs.itable(g) * fs.bs + i * fs.isz + 40); f.write(node.ljust(60, b'\0'))
    f.seek(fs.itable(g) * fs.bs + i * fs.isz + 28); f.write(struct.pack('<I', 300 * 8))
print('feature shared_blocks\nfreeb %d 100' % tp)
PY
debugfs -w -f "$T/share" "$I" > /dev/null 2>&1
python3 scripts/shared_blocks.py counts "$I" > "$T/counts"; debugfs -w -f "$T/counts" "$I" > /dev/null 2>&1
e2fsck -fn "$I" > "$T/fsck" 2>&1 || { cat "$T/fsck"; echo "bad test image"; exit 1; }
debugfs -R "dump /system/app/target.apk $T/t" "$I" 2>/dev/null; cmp "$T/t" "$T/root/system/app/target.apk"
debugfs -R "dump /system/app/victim.apk $T/v" "$I" 2>/dev/null; cmp "$T/v" "$T/root/system/app/victim.apk"

free=$(debugfs -R stats "$I" 2>/dev/null | sed -n 's/^Free blocks: *//p')
fill=$((free - 40)); head -c $((fill * BS)) /dev/urandom > "$T/fill"
debugfs -w -R "write $T/fill fill" "$I" > /dev/null 2>&1
head -c $((230 * BS + 5)) /dev/urandom > "$T/new"

cp "$I" "$T/plain"
python3 scripts/shared_blocks.py sums "$T/plain" /system/app/target.apk > "$T/before"
printf 'cd /system/app\nrm target.apk\nwrite %s target.apk\n' "$T/new" > "$T/cmds"
debugfs -w -f "$T/cmds" "$T/plain" > /dev/null 2>&1
python3 scripts/shared_blocks.py sums "$T/plain" /system/app/target.apk > "$T/after"
if cmp -s "$T/before" "$T/after"; then echo "control: the plain replacement did no damage, so this test proves nothing"; exit 1; fi
e2fsck -fn "$T/plain" > /dev/null 2>&1 && quiet="e2fsck did not notice" || quiet="e2fsck noticed"
echo "control ok: a plain replacement damages $(diff "$T/before" "$T/after" | sed -n 's/^> [0-9a-f]* //p' | tr '\n' ' ')($quiet)"

echo "$T/new /system/app/target.apk 0644 replace" > "$T/list"
bash scripts/inject_files.sh "$I" "$T/list" > "$T/log" 2>&1 || { cat "$T/log"; echo "inject_files.sh failed"; exit 1; }
grep -E 'still used by other files|^unchanged' "$T/log"
debugfs -R "dump /system/app/victim.apk $T/v" "$I" 2>/dev/null; cmp "$T/v" "$T/root/system/app/victim.apk"
echo "test_inject: ok"
rm -rf "$T"
