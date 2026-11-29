#!/usr/bin/env python3
"""Block delta between two system images, so a phone on the previous update downloads only what changed.

Only the ext4 filesystem part of each image is used (blocks_count * block_size from the superblock): that is
exactly what the phone has in system_a after an update was finished (the AVB data behind it is not needed,
verification is off on these phones).

Output:
  PREFIX.runs    text, one line per run of changed blocks: "<first block> <count>" (blocks of the new image)
  PREFIX.bin.xz  the new content of those blocks, in order, xz compressed
  PREFIX.json    sizes and sha256 values (base and result) for f25-update.txt

On the phone (f25d): check that the running system's filesystem part has base_sha256, copy it into the update
slot, write every run at its place, check result_sha256.

usage: make_delta.py OLD.img NEW.img PREFIX
"""
import hashlib
import json
import os
import struct
import subprocess
import sys

CHUNK = 4 << 20


def fs_bytes(path):
    with open(path, 'rb') as f:
        f.seek(1024)
        sb = f.read(1024)
    if struct.unpack_from('<H', sb, 0x38)[0] != 0xEF53:
        sys.exit('%s: no ext4 superblock' % path)
    blocks = struct.unpack_from('<I', sb, 4)[0]
    if struct.unpack_from('<I', sb, 0x60)[0] & 0x80:      # 64bit feature: high half of the block count
        blocks |= struct.unpack_from('<I', sb, 0x150)[0] << 32
    bs = 1024 << struct.unpack_from('<I', sb, 24)[0]
    return blocks, bs


def main():
    old, new, prefix = sys.argv[1:4]
    ob, obs = fs_bytes(old)
    nb, nbs = fs_bytes(new)
    if obs != nbs:
        sys.exit('block sizes differ')
    bs = nbs
    old_len, new_len = ob * bs, nb * bs
    h_old, h_new = hashlib.sha256(), hashlib.sha256()
    runs = []
    changed = 0
    with open(old, 'rb') as fo, open(new, 'rb') as fn, open(prefix + '.bin', 'wb') as out:
        pos = 0
        while pos < max(old_len, new_len):
            a = fo.read(min(CHUNK, max(0, old_len - pos))) if pos < old_len else b''
            b = fn.read(min(CHUNK, max(0, new_len - pos))) if pos < new_len else b''
            h_old.update(a)
            h_new.update(b)
            if a == b:          # fast path: nothing changed in this chunk
                pos += CHUNK
                continue
            for i in range(0, len(b), bs):
                blk = (pos + i) // bs
                nbk = b[i:i + bs]
                if a[i:i + bs] != nbk:
                    out.write(nbk)
                    changed += 1
                    if changed * 2 > nb:
                        out.close()
                        os.remove(prefix + '.bin')
                        print('delta: more than half of the blocks changed (new base?), no delta')
                        sys.exit(3)
                    if runs and runs[-1][0] + runs[-1][1] == blk:
                        runs[-1][1] += 1
                    else:
                        runs.append([blk, 1])
            pos += CHUNK
    with open(prefix + '.runs', 'w', newline='\n') as f:
        for s, c in runs:
            f.write('%d %d\n' % (s, c))
    subprocess.run(['xz', '-T0', '-9', '-f', prefix + '.bin'], check=True)
    info = {
        'block_size': bs,
        'base_blocks': ob, 'base_sha256': h_old.hexdigest(),
        'result_blocks': nb, 'result_sha256': h_new.hexdigest(),
        'changed_blocks': changed, 'runs': len(runs),
        'bin_xz_size': os.path.getsize(prefix + '.bin.xz'),
        'bin_xz_sha256': hashlib.sha256(open(prefix + '.bin.xz', 'rb').read()).hexdigest(),
        'runs_sha256': hashlib.sha256(open(prefix + '.runs', 'rb').read()).hexdigest(),
    }
    json.dump(info, open(prefix + '.json', 'w'), indent=1)
    print('delta: %d of %d blocks changed in %d runs, %.1f MB compressed'
          % (changed, nb, len(runs), info['bin_xz_size'] / 1048576.0))


if __name__ == '__main__':
    main()
