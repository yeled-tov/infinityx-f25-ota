#!/bin/bash
# Self-test of inject_files.sh on a small image where two files share blocks, like the real system image.
# 1. control: a plain "rm" + "write" (what update 19 did) damages the other file, and the file comparison catches it
# 2. inject_files.sh replaces the same file and nothing else changes
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); I=$T/img; BS=4096
free_blocks() { debugfs -R stats "$I" 2>/dev/null | sed -n 's/^Free blocks: *//p'; }

mkdir -p "$T/root/system/app"
head -c $((100 * BS)) /dev/urandom > "$T/root/system/app/victim.apk"
{ cat "$T/root/system/app/victim.apk"; head -c $((200 * BS)) /dev/urandom; } > "$T/root/system/app/target.apk"
mke2fs -q -t ext4 -b $BS -I 256 -O ^has_journal,^metadata_csum,^resize_inode,uninit_bg -m 0 -d "$T/root" "$I" 4M

# store the beginning the two files have in common once: point the target at the victim's blocks
cat > "$T/share.py" <<'PY'
import struct, sys
sys.path.insert(0, 'patch')
from ext4x import Ext4
fs = Ext4(sys.argv[1])
v, t = fs.lookup('/system/app/victim.apk'), fs.lookup('/system/app/target.apk')
ve, te = ([x[:3] for x in fs.extents(fs.inode(n)[40:100])] for n in (v, t))
_, n, vp = [x for x in ve if x[0] == 0][0]
assert n >= 10, ve
new, gone = [(0, n, vp)], []
for l, c, p in te:
    cut = min(max(n - l, 0), c)
    if cut:
        gone.append((p, cut))
    if c > cut:
        new.append((l + cut, c - cut, p + cut))
assert len(new) <= 4, (ve, te)
node = struct.pack('<HHHHI', 0xF30A, len(new), 4, 0, 0)
node += b''.join(struct.pack('<IHHI', l, c, p >> 32, p & 0xffffffff) for l, c, p in new)
g, i = divmod(t - 1, fs.ipg)
at = fs.itable(g) * fs.bs + i * fs.isz
with open(sys.argv[1], 'r+b') as f:
    f.seek(at + 40)
    f.write(node.ljust(60, b'\0'))
    f.seek(at + 28)
    f.write(struct.pack('<I', sum(x[1] for x in new) * fs.bs // 512))
print('feature shared_blocks')
for p, c in gone:
    print('freeb %d %d' % (p, c))
print('test image: %d shared blocks; victim %s, target %s -> %s' % (n, ve, te, new), file=sys.stderr)
PY
python3 "$T/share.py" "$I" > "$T/share"
debugfs -w -f "$T/share" "$I" > /dev/null 2>&1
python3 scripts/shared_blocks.py counts "$I" > "$T/counts"
debugfs -w -f "$T/counts" "$I" > /dev/null 2>&1
e2fsck -fn "$I" > "$T/fsck" 2>&1 || { cat "$T/fsck"; echo "bad test image"; exit 1; }
for f in target victim; do
  debugfs -R "dump /system/app/$f.apk $T/f" "$I" 2>/dev/null; cmp "$T/f" "$T/root/system/app/$f.apk"
done

# leave only 40 free blocks
head -c $((($(free_blocks) - 40) * BS)) /dev/urandom > "$T/fill"
debugfs -w -R "write $T/fill fill" "$I" > /dev/null 2>&1
echo "free blocks: $(free_blocks)"
head -c $((150 * BS + 5)) /dev/urandom > "$T/new"
# for the control: so big that it can only fit on blocks the victim still uses
head -c $((($(free_blocks) + 300 - 5) * BS)) /dev/urandom > "$T/big"

cp "$I" "$T/plain"
python3 scripts/shared_blocks.py sums "$T/plain" /system/app/target.apk > "$T/before"
printf 'cd /system/app\nrm target.apk\nwrite %s target.apk\n' "$T/big" > "$T/cmds"
debugfs -w -f "$T/cmds" "$T/plain" > /dev/null 2>&1
python3 scripts/shared_blocks.py sums "$T/plain" /system/app/target.apk > "$T/after"
if cmp -s "$T/before" "$T/after"; then echo "control: the plain replacement did no damage, so this test proves nothing"; exit 1; fi
if e2fsck -fn "$T/plain" > /dev/null 2>&1; then quiet="e2fsck does not notice"; else quiet="e2fsck notices"; fi
echo "control ok: a plain replacement damages $(diff "$T/before" "$T/after" | sed -n 's/^> [0-9a-f]* //p' | tr '\n' ' ')($quiet)"

echo "$T/new /system/app/target.apk 0644 replace" > "$T/list"
echo "link:/dev/nowhere.yet /system/etc/a-link 0777" >> "$T/list"
bash scripts/inject_files.sh "$I" "$T/list" > "$T/log" 2>&1 || { cat "$T/log"; echo "inject_files.sh failed"; exit 1; }
grep -E 'still used by other files|^unchanged' "$T/log"
debugfs -R "stat /system/etc/a-link" "$I" 2>/dev/null | grep -E "Type: symlink|link dest"
debugfs -R "stat /system/etc/a-link" "$I" 2>/dev/null | grep -q 'link dest: "/dev/nowhere.yet"'
debugfs -R "dump /system/app/victim.apk $T/f" "$I" 2>/dev/null; cmp "$T/f" "$T/root/system/app/victim.apk"
echo "test_inject: ok"
rm -rf "$T"
