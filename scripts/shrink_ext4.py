#!/usr/bin/env python3
"""Take files out of a system image and make the image itself smaller.

For a phone whose "super" partition has no room for the full image (Qin F21 Pro). The usual tools do not fit: resize2fs
drops the inodes of the groups it cuts off, and our images use nearly every inode; a new image from a folder would lose
the blocks that identical files share (92 MB) and put every file somewhere else, so no update could be a small one.

Here everything keeps its inode number and, wherever possible, its place. Only what lies behind the new end moves, into
the room of what was taken out. The new image has fewer block groups with more inodes in each.

usage: shrink_ext4.py make IN.img OUT.img BYTES LIST     LIST: a file with one path per line to take out (# = comment, and
                                                         * in the last part of a path). One that is not there is left out
                                                         with a warning: whether there is room decides
       shrink_ext4.py check IN.img OUT.img LIST          every other file: same content, owner, mode, times, attributes

Made for what the Infinity-X images are: 4 KiB blocks, gdt_csum, no journal, no flex_bg, no metadata_csum.
"""
import bisect
import fnmatch
import hashlib
import os
import struct
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'patch'))
from ext4x import Ext4  # noqa: E402

BS = 4096
EXTENTS, INLINE = 0x80000, 0x10000000
u16 = lambda b, o: struct.unpack_from('<H', b, o)[0]  # noqa: E731
u32 = lambda b, o: struct.unpack_from('<I', b, o)[0]  # noqa: E731


def die(msg):
    raise SystemExit('shrink_ext4: ' + msg)


def crc16(data, crc=0xFFFF):
    for b in data:
        crc ^= b
        for _ in range(8):
            crc = (crc >> 1) ^ 0xA001 if crc & 1 else crc >> 1
    return crc


def has_super(g):
    if g < 2:
        return True
    for p in (3, 5, 7):
        n = p
        while n < g:
            n *= p
        if n == g:
            return True
    return False


def runs_of(blocks):
    """sorted block numbers -> [start, count]"""
    out = []
    for b in blocks:
        if out and b == out[-1][0] + out[-1][1]:
            out[-1][1] += 1
        else:
            out.append([b, 1])
    return out


class Image(Ext4):
    def __init__(self, path):
        super().__init__(path)
        sb = self.sb = self.read_at(1024, 1024)
        self.inodes, self.blocks, self.per = u32(sb, 0), u32(sb, 4), u32(sb, 32)
        self.groups = (self.blocks + self.per - 1) // self.per
        if self.bs != BS or self.is64 or self.isz != 256 or u32(sb, 20) != 0:
            die('unexpected geometry')
        if u32(sb, 92) & ~0x28 or u32(sb, 96) != 0x42 or u32(sb, 100) & ~0x407B or not u32(sb, 100) & 0x10:
            die('unexpected features %x %x %x' % (u32(sb, 92), u32(sb, 96), u32(sb, 100)))
        self.uuid = sb[104:120]
        self.desc = [self.read_at(self.gdt + g * 32, 32) for g in range(self.groups)]
        for g, d in enumerate(self.desc):
            if self.sum(g, d) != u16(d, 30):
                die('descriptor checksum of group %d is not as computed here' % g)

    def sum(self, g, d):
        return crc16(self.uuid + struct.pack('<I', g) + d[:30])

    def tree(self, node, nodes):
        """extents of a tree; the blocks that hold the tree go to nodes"""
        magic, ent, _mx, depth = struct.unpack_from('<HHHH', node, 0)
        if magic != 0xF30A:
            die('bad extent tree')
        out = []
        for k in range(ent):
            if depth == 0:
                l, n, hi, lo = struct.unpack_from('<IHHI', node, 12 + k * 12)
                un = n > 32768
                out.append((l, n - 32768 if un else n, hi << 32 | lo, un))
            else:
                _l, lo, _hi = struct.unpack_from('<IIH', node, 12 + k * 12)
                nodes.append(lo)
                out += self.tree(self.read_at(lo * BS, BS), nodes)
        return out

    def used(self):
        """{inode number: (inode, extents, tree blocks)} of everything in use"""
        res = {}
        for n in range(1, self.inodes + 1):
            ino = self.inode(n)
            if not u16(ino, 26) and not (n < 11 and any(ino[:128])):
                continue
            fl, kind = u32(ino, 32), self.mode(ino) & 0xF000
            ext, nodes = [], []
            if fl & INLINE:
                pass
            elif fl & EXTENTS:
                ext = self.tree(ino[40:100], nodes)
            elif kind in (0x8000, 0x4000) or (kind == 0xA000 and self.size(ino) >= 60):
                if any(ino[40:100]):
                    die('inode %d has no extents' % n)
            res[n] = (ino, ext, nodes)
        return res


def build_tree(ext, node_blocks, take):
    """the 60 bytes for the inode, {block: content}, the blocks that are used for it"""
    def pack(entries, depth, room):
        h = struct.pack('<HHHHI', 0xF30A, len(entries), room, depth, 0)
        return h + b''.join(entries)
    level = []
    for l, n, p, un in ext:
        level.append((l, struct.pack('<IHHI', l, n + 32768 if un else n, p >> 32, p & 0xFFFFFFFF)))
    out, used, depth = {}, [], 0
    while len(level) > 4:
        up = []
        for i in range(0, len(level), 340):
            part = level[i:i + 340]
            b = node_blocks.pop(0) if node_blocks else take()
            used.append(b)
            out[b] = pack([e for _l, e in part], depth, 340).ljust(BS, b'\0')
            up.append((part[0][0], struct.pack('<IIHH', part[0][0], b, 0, 0)))
        level, depth = up, depth + 1
    return pack([e for _l, e in level], depth, 4).ljust(60, b'\0'), out, used


def read_list(fs, path):
    out = []
    with open(path, encoding='utf-8') as f:
        for ln in (x.strip() for x in f):
            if not ln or ln.startswith('#'):
                continue
            parent, name = os.path.split(ln)
            try:
                found = [parent + '/' + e[0] for e in fs.listdir(fs.lookup(parent)) if fnmatch.fnmatchcase(e[0], name)]
            except FileNotFoundError:
                found = []
            if not found:
                print('::warning::not in the image: ' + ln)
            out += found
    return out


def make(src, dst, size, wanted):
    fs = Image(src)
    removed = read_list(fs, wanted)
    inodes = {n: list(v) for n, v in fs.used().items()}
    end = size // BS
    if end >= fs.blocks:
        die('the image is not bigger than that')

    # --- take out
    refs = {}
    for n, (ino, ext, nodes) in inodes.items():
        for _l, c, p, _u in ext:
            for b in range(p, p + c):
                refs[b] = refs.get(b, 0) + 1
        for b in nodes + ([u32(ino, 104)] if u32(ino, 104) else []):
            refs[b] = refs.get(b, 0) + 1
    dirty = {}                                                      # changed folder blocks, by their old place
    links = {}

    def forget(n):
        if fs.mode(inodes[n][0]) & 0xF000 == 0x4000:
            for _name, k, _t in fs.listdir(n):
                forget(k)
            del inodes[n]
            return
        links[n] = links.get(n, u16(inodes[n][0], 26)) - 1
        if links[n] == 0:
            del inodes[n], links[n]

    for path in removed:
        parent, name = os.path.split(path.rstrip('/'))
        up, n = fs.lookup(parent), fs.lookup(path)
        isdir = fs.mode(inodes[n][0]) & 0xF000 == 0x4000
        for _l, c, p, _u in inodes[up][1]:
            for b in range(p, p + c):
                d = bytearray(dirty.get(b) or fs.read_at(b * BS, BS))
                o, prev = 0, None
                while o < BS:
                    k, rl, nl = u32(d, o), u16(d, o + 4), d[o + 6]
                    if k == n and d[o + 8:o + 8 + nl] == name.encode():
                        if refs[b] != 1:
                            die('folder block %d is shared' % b)
                        if prev is None:
                            struct.pack_into('<I', d, o, 0)
                        else:
                            struct.pack_into('<H', d, prev + 4, u16(d, prev + 4) + rl)
                        dirty[b] = bytes(d)
                        break
                    prev, o = o, o + rl
                else:
                    continue
                break
            else:
                continue
            break
        else:
            die('no entry for ' + path)
        forget(n)
        if isdir:
            links[up] = links.get(up, u16(inodes[up][0], 26)) - 1
    for n, k in links.items():
        ino = bytearray(inodes[n][0])
        struct.pack_into('<H', ino, 26, k)
        inodes[n][0] = bytes(ino)

    # --- the new groups
    groups = (end + fs.per - 1) // fs.per
    ipg = -(-fs.inodes // groups)
    ipg = (ipg + 15) // 16 * 16                                     # whole blocks of inodes
    itb = ipg // 16
    if itb < fs.ipg // 16:
        die('that should not happen: fewer inodes in a group')
    meta = set()
    for g in range(groups):
        d, at = fs.desc[g], g * fs.per + (2 if has_super(g) else 0)
        if (u32(d, 0), u32(d, 4), u32(d, 8)) != (at, at + 1, at + 2):
            die('group %d is laid out in another way' % g)
        if at + 2 + itb >= min(end, (g + 1) * fs.per):
            die('the last group is too small, choose another size')
        meta.update(range(g * fs.per, at + 2 + itb))

    # --- what has to move, and where there is room
    data = set()
    for ino, ext, nodes in inodes.values():
        for _l, c, p, _u in ext:
            data.update(range(p, p + c))
        data.update(nodes)
        if u32(ino, 104):
            data.add(u32(ino, 104))
    move = sorted(b for b in data if b >= end or b in meta)
    stay = {b for b in data if b < end and b not in meta}
    holes = runs_of(b for b in range(end) if b not in stay and b not in meta)
    room = sum(c for _s, c in holes)
    print('%d blocks -> %d; %d files and folders left; %d blocks in use, %d move, room for %d'
          % (fs.blocks, end, len(inodes), len(data), len(move), room))
    if room < len(move) + 64:
        die('no room: %d blocks (%d MB) too many' % (len(move) + 64 - room, (len(move) + 64 - room) * BS >> 20))
    free = sorted((c, s) for s, c in holes)                         # by size: the smallest hole that fits
    new = {}

    def place(s, c):
        while c:
            i = bisect.bisect_left(free, (c, -1))
            n, at = free.pop(i if i < len(free) else -1)
            k = min(n, c)
            for j in range(k):
                new[s + j] = at + j
            if n > k:
                bisect.insort(free, (n - k, at + k))
            s, c = s + k, c - k

    def take():
        n, at = free.pop(0)
        if n > 1:
            bisect.insort(free, (n - 1, at + 1))
        return at

    moving = runs_of(move)
    for s, c in moving:
        place(s, c)

    # --- write
    with open(src, 'rb') as fi, open(dst, 'wb+') as fo:
        left = end * BS
        while left:
            buf = fi.read(min(left, 8 << 20))
            fo.write(buf)
            left -= len(buf)

        def put(block, content):
            fo.seek(block * BS)
            fo.write(content)
        for s, c in moving:
            b = s
            while b < s + c:
                k = 1
                while b + k < s + c and new[b + k] == new[b] + k and k < 2048:
                    k += 1
                put(new[b], fs.read_at(b * BS, k * BS))
                b += k
        for b, content in dirty.items():
            put(new.get(b, b), content)
        taken = set()
        table = {}
        for n, (ino, ext, nodes) in inodes.items():
            acl = u32(ino, 104)
            ino = bytearray(ino)
            if acl:
                struct.pack_into('<I', ino, 104, new.get(acl, acl))
                taken.add(new.get(acl, acl))
            if u32(ino, 32) & EXTENTS and not u32(ino, 32) & INLINE:
                parts = []
                for l, c, p, un in ext:
                    for j in range(c):
                        q = new.get(p + j, p + j)
                        a = parts[-1] if parts else None
                        if a and a[0] + a[1] == l + j and a[2] + a[1] == q and a[3] == un and a[1] < (32767 if un else 32768):
                            a[1] += 1
                        else:
                            parts.append([l + j, 1, q, un])
                        taken.add(q)
                if parts != [list(e) for e in ext] or any(b in new for b in nodes):
                    root, content, used = build_tree(parts, [new.get(b, b) for b in nodes], take)
                    for b, c in content.items():
                        put(b, c)
                    ino[40:100] = root
                    struct.pack_into('<I', ino, 28, u32(ino, 28) + 8 * (len(used) - len(nodes)))
                else:
                    used = nodes
                taken.update(used)
            table[n] = bytes(ino)
        total_free = total_ifree = 0
        gdt = b''
        for g in range(groups):
            at, last = g * fs.per + (2 if has_super(g) else 0), min(end, (g + 1) * fs.per)
            bits = bytearray(BS)
            busy = 0
            for b in range(g * fs.per, (g + 1) * fs.per):
                if b >= last or b in taken or b in meta:
                    bits[(b % fs.per) >> 3] |= 1 << (b & 7)
                    busy += b < last
            nfree = last - g * fs.per - busy
            ibits = bytearray(b'\xff' * BS)
            it = bytearray(itb * BS)
            nused = dirs = top = 0
            for i in range(ipg):
                n = g * ipg + i + 1
                if n in table:
                    it[i * 256:i * 256 + 256] = table[n]
                    dirs += fs.mode(table[n]) & 0xF000 == 0x4000
                elif n < 11:
                    it[i * 256:i * 256 + 256] = fs.inode(n)
                if n in table or n < 11:
                    nused, top = nused + 1, i + 1
                else:
                    ibits[i >> 3] &= ~(1 << (i & 7)) & 0xFF
            put(at, bits)
            put(at + 1, ibits)
            put(at + 2, it)
            d = struct.pack('<IIIHHHHIHHH', at, at + 1, at + 2, nfree, ipg - nused, dirs, 4, 0, 0, 0, ipg - top)
            gdt += d + struct.pack('<H', fs.sum(g, d))
            total_free, total_ifree = total_free + nfree, total_ifree + ipg - nused
        zero = bytes(BS)
        for b in range(end):                                        # nothing of what was taken out is left behind
            if b not in taken and b not in meta:
                put(b, zero)
        sb = bytearray(fs.sb)
        for off, v in ((0, ipg * groups), (4, end), (8, 0), (12, total_free), (16, total_ifree), (40, ipg), (0x248, 0)):
            struct.pack_into('<I', sb, off, v)
        for g in range(groups):
            if has_super(g):
                struct.pack_into('<H', sb, 90, g)
                fo.seek(g * fs.per * BS + (1024 if g == 0 else 0))
                fo.write(bytes(sb))
                put(g * fs.per + 1, gdt.ljust(BS, b'\0'))
        fo.flush()
        if os.path.getsize(dst) != end * BS:
            die('unexpected size of the result')
    print('done: %d bytes, %d free blocks (%d MB), %d free inodes' % (end * BS, total_free, total_free * BS >> 20, total_ifree))


def listing(fs):
    """path -> everything that has to stay the same"""
    out, seen = {}, {}

    def walk(n, path):
        ino = fs.inode(n)
        kind = fs.mode(ino) & 0xF000
        if n not in seen:
            i = bytearray(ino)
            for a, b in ((26, 32), (40, 100), (104, 108)):          # links and blocks, the map, the place of the attributes
                i[a:b] = bytes(b - a)
            h = hashlib.sha256(bytes(i))
            if u32(ino, 104):
                h.update(fs.read_at(u32(ino, 104) * BS, BS))
            if kind == 0x8000 or (kind == 0xA000):
                h.update(fs.data(n))
            elif kind != 0x4000:
                h.update(ino[40:100])
            seen[n] = h.hexdigest()
        out[path] = (n, seen[n], u16(ino, 26))
        if kind == 0x4000:
            for name, k, _t in fs.listdir(n):
                walk(k, path + '/' + name)
    walk(2, '')
    return out


def check(src, dst, wanted):
    fs = Image(src)
    removed = read_list(fs, wanted)
    a, b = listing(fs), listing(Image(dst))
    gone = [p for p in a if any(p == r or p.startswith(r + '/') for r in removed)]
    parents = {os.path.dirname(r) for r in removed}
    for p in gone:
        if p in b:
            die('still there: ' + p)
        del a[p]
    if set(a) != set(b):
        die('other files: %s' % sorted(set(a) ^ set(b))[:5])
    bad = [p for p in a if a[p][:2] != b[p][:2] or (a[p][2] != b[p][2] and p not in parents)]
    if bad:
        die('%d files changed: %s' % (len(bad), bad[:5]))
    print('checked: %d files and folders are the same, %d are out' % (len(a), len(gone)))


def main():
    if len(sys.argv) == 6 and sys.argv[1] == 'make':
        make(sys.argv[2], sys.argv[3], int(sys.argv[4]), sys.argv[5])
    elif len(sys.argv) == 5 and sys.argv[1] == 'check':
        check(sys.argv[2], sys.argv[3], sys.argv[4])
    else:
        raise SystemExit(__doc__)


if __name__ == '__main__':
    main()
