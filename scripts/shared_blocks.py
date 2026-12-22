#!/usr/bin/env python3
"""Replace files safely in an image built with shared_blocks (identical blocks of different files are stored once).

debugfs knows nothing about sharing: "rm" frees every block of the file, also the ones other files still use, and
the next "write" puts new data there. e2fsck does not report it (shared blocks are legal in such an image).
Update 19 damaged four system apps this way when SystemUI.apk was replaced. inject_files.sh uses this script to

  keep IMG PATH...      print the debugfs commands that mark the blocks other files still use as "in use" again,
                        to run right after "rm PATH..." and before anything is written
  counts IMG            print the debugfs commands that make the free-block counters match the block bitmaps
                        (setb changes only the bitmap)
  sums IMG [PATH...]    one line per file (hash of its type, mode, owner and content), without the given paths:
                        run before and after, any difference is damage
"""
import hashlib
import os
import struct
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'patch'))
from ext4x import Ext4  # noqa: E402

EXTENTS, INLINE = 0x80000, 0x10000000


def blocks_of(fs, ino):
    """the data blocks of an inode, as (start, count)"""
    mode, flags = fs.mode(ino) & 0xF000, struct.unpack_from('<I', ino, 32)[0]
    if flags & INLINE or mode not in (0x8000, 0x4000, 0xA000):
        return []
    if flags & EXTENTS:
        return [(p, ln) for _l, ln, p, _u in fs.extents(ino[40:100])]
    if mode == 0xA000 and fs.size(ino) < 60:
        return []
    return [(p, ln) for _l, ln, p, hole in fs.blockmap(ino) if not hole]


def used_inodes(fs):
    for n in range(1, struct.unpack_from('<I', fs.read_at(1024, 1024), 0)[0] + 1):
        ino = fs.inode(n)
        if n != 1 and struct.unpack_from('<H', ino, 26)[0]:
            yield n, ino


def keep(fs, paths):
    going = {fs.lookup(p) for p in paths}
    freed = set()
    for n in going:
        for p, ln in blocks_of(fs, fs.inode(n)):
            freed.update(range(p, p + ln))
    still = set()
    for n, ino in used_inodes(fs):
        if n not in going:
            for p, ln in blocks_of(fs, ino):
                still.update(b for b in range(p, p + ln) if b in freed)
    run = None
    for b in sorted(still):
        if run and b == run[0] + run[1]:
            run[1] += 1
            continue
        if run:
            print('setb %d %d' % tuple(run))
        run = [b, 1]
    if run:
        print('setb %d %d' % tuple(run))
    print('%d of %d blocks to free are still used by other files' % (len(still), len(freed)), file=sys.stderr)


def counts(fs):
    sb = fs.read_at(1024, 1024)
    blocks, first, per = (struct.unpack_from('<I', sb, o)[0] for o in (4, 20, 32))
    total = 0
    for g in range((blocks - first + per - 1) // per):
        d = fs.read_at(fs.gdt + g * fs.dsz, fs.dsz)
        wide = fs.is64 and fs.dsz >= 64
        free = struct.unpack_from('<H', d, 12)[0] | (struct.unpack_from('<H', d, 0x2C)[0] << 16 if wide else 0)
        if not struct.unpack_from('<H', d, 18)[0] & 2:      # BLOCK_UNINIT: no bitmap on disk, nothing was changed
            at = struct.unpack_from('<I', d, 0)[0] | (struct.unpack_from('<I', d, 0x20)[0] << 32 if wide else 0)
            n = min(per, blocks - first - g * per)
            bits = int.from_bytes(fs.read_at(at * fs.bs, fs.bs), 'little') & ((1 << n) - 1)
            real = n - bin(bits).count('1')
            if real != free:
                print('set_block_group %d free_blocks_count %d' % (g, real))
                print('set_block_group %d checksum calc' % g)
                free = real
        total += free
    if total != struct.unpack_from('<I', sb, 12)[0]:
        print('set_super_value free_blocks_count %d' % total)


def sums(fs, skip):
    out = []

    def walk(n, prefix):
        for name, inum, _ft in fs.listdir(n):
            p, ino = prefix + '/' + name, fs.inode(inum)
            kind = fs.mode(ino) & 0xF000
            if p not in skip:
                h = hashlib.sha256(ino[0:4] + ino[24:26])   # mode, uid, gid
                if kind in (0x8000, 0xA000):
                    h.update(fs.data(inum))
                out.append('%s %s' % (h.hexdigest(), p))
            if kind == 0x4000:
                walk(inum, p)

    walk(2, '')
    sys.stdout.reconfigure(encoding='utf-8', newline='\n')
    print('\n'.join(sorted(out, key=lambda s: s[65:])))


def main():
    cmd, fs, rest = sys.argv[1], Ext4(sys.argv[2]), sys.argv[3:]
    if cmd == 'keep':
        keep(fs, rest)
    elif cmd == 'counts':
        counts(fs)
    elif cmd == 'sums':
        sums(fs, set(rest))
    else:
        raise SystemExit(__doc__)


if __name__ == '__main__':
    main()
