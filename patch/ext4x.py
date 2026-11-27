#!/usr/bin/env python3
"""Minimal read-only ext4 image reader (no deps).
usage:
  ext4x.py IMG ls PATH
  ext4x.py IMG cat PATH
  ext4x.py IMG get PATH OUTFILE
  ext4x.py IMG find SUBSTR [START]
  ext4x.py IMG getdir PATH OUTDIR
"""
import os, struct, sys


class Ext4:
    def __init__(self, path):
        self.f = open(path, 'rb')
        sb = self.read_at(1024, 1024)
        if struct.unpack_from('<H', sb, 56)[0] != 0xEF53:
            raise SystemExit('not ext4')
        self.bs = 1024 << struct.unpack_from('<I', sb, 24)[0]
        self.ipg = struct.unpack_from('<I', sb, 40)[0]
        self.isz = struct.unpack_from('<H', sb, 88)[0]
        incompat = struct.unpack_from('<I', sb, 96)[0]
        self.is64 = bool(incompat & 0x80)
        self.dsz = struct.unpack_from('<H', sb, 254)[0] if self.is64 else 32
        if self.dsz == 0:
            self.dsz = 32
        first = struct.unpack_from('<I', sb, 20)[0]
        self.gdt = (first + 1) * self.bs
        self._gd = {}

    def read_at(self, off, n):
        self.f.seek(off)
        return self.f.read(n)

    def itable(self, g):
        if g not in self._gd:
            d = self.read_at(self.gdt + g * self.dsz, self.dsz)
            lo = struct.unpack_from('<I', d, 8)[0]
            hi = struct.unpack_from('<I', d, 0x28)[0] if self.is64 and self.dsz >= 64 else 0
            self._gd[g] = lo | (hi << 32)
        return self._gd[g]

    def inode(self, n):
        g, i = divmod(n - 1, self.ipg)
        return self.read_at(self.itable(g) * self.bs + i * self.isz, self.isz)

    @staticmethod
    def mode(ino):
        return struct.unpack_from('<H', ino, 0)[0]

    @staticmethod
    def size(ino):
        return struct.unpack_from('<I', ino, 4)[0] | (struct.unpack_from('<I', ino, 108)[0] << 32)

    def extents(self, node):
        magic, ent, _mx, depth = struct.unpack_from('<HHHH', node, 0)
        if magic != 0xF30A:
            raise ValueError('bad extent magic')
        out = []
        for k in range(ent):
            o = 12 + k * 12
            if depth == 0:
                lblk, ln, hi, lo = struct.unpack_from('<IHHI', node, o)
                uninit = ln > 32768
                if uninit:
                    ln -= 32768
                out.append((lblk, ln, (hi << 32) | lo, uninit))
            else:
                lblk, lo, hi = struct.unpack_from('<IIH', node, o)
                out.extend(self.extents(self.read_at(((hi << 32) | lo) * self.bs, self.bs)))
        return out

    def blockmap(self, ino):
        ib = struct.unpack_from('<15I', ino, 40)
        out = []
        nper = self.bs // 4

        def ind(b, lvl):
            if b == 0:
                return [0] * (nper ** lvl)
            arr = struct.unpack('<%dI' % nper, self.read_at(b * self.bs, self.bs))
            if lvl == 1:
                return list(arr)
            r = []
            for x in arr:
                r.extend(ind(x, lvl - 1))
            return r
        out.extend(ib[:12])
        need = (self.size(ino) + self.bs - 1) // self.bs
        if need > 12:
            out.extend(ind(ib[12], 1))
        if need > 12 + nper:
            out.extend(ind(ib[13], 2))
        if need > 12 + nper + nper * nper:
            out.extend(ind(ib[14], 3))
        return [(i, 1, b, b == 0) for i, b in enumerate(out[:need])]

    def data(self, n):
        ino = self.inode(n)
        sz = self.size(ino)
        flags = struct.unpack_from('<I', ino, 32)[0]
        m = self.mode(ino)
        if (m & 0xF000) == 0xA000 and sz < 60 and not (flags & 0x80000):
            return ino[40:40 + sz]
        if flags & 0x10000000:  # inline data
            return ino[40:40 + min(sz, 60)]
        exts = self.extents(ino[40:100]) if flags & 0x80000 else self.blockmap(ino)
        buf = bytearray(sz)
        for lblk, ln, pblk, uninit in exts:
            start = lblk * self.bs
            if start >= sz:
                continue
            n_bytes = min(ln * self.bs, sz - start)
            if uninit or pblk == 0:
                continue
            buf[start:start + n_bytes] = self.read_at(pblk * self.bs, n_bytes)
        return bytes(buf)

    def listdir(self, n):
        d = self.data(n)
        o = 0
        res = []
        while o + 8 <= len(d):
            inum, rl, nl, ft = struct.unpack_from('<IHBB', d, o)
            if rl < 8:
                break
            if inum and nl:
                name = d[o + 8:o + 8 + nl].decode('utf-8', 'replace')
                if name not in ('.', '..'):
                    res.append((name, inum, ft))
            o += rl
        return res

    def lookup(self, path):
        n = 2
        for part in [p for p in path.strip('/').split('/') if p]:
            for name, inum, _ft in self.listdir(n):
                if name == part:
                    n = inum
                    break
            else:
                raise FileNotFoundError(path)
            ino = self.inode(n)
            if (self.mode(ino) & 0xF000) == 0xA000:
                pass  # do not follow symlinks
        return n


def walk(fs, n, prefix, out):
    for name, inum, ft in fs.listdir(n):
        p = prefix + '/' + name
        out.append(p)
        if ft == 2:
            walk(fs, inum, p, out)


def main():
    img, cmd = sys.argv[1], sys.argv[2]
    fs = Ext4(img)
    if cmd == 'ls':
        n = fs.lookup(sys.argv[3])
        for name, inum, ft in sorted(fs.listdir(n)):
            ino = fs.inode(inum)
            print('%s %10d %s' % ('d' if ft == 2 else ('l' if ft == 7 else '-'), fs.size(ino), name))
    elif cmd == 'cat':
        sys.stdout.buffer.write(fs.data(fs.lookup(sys.argv[3])))
    elif cmd == 'get':
        with open(sys.argv[4], 'wb') as o:
            o.write(fs.data(fs.lookup(sys.argv[3])))
    elif cmd == 'find':
        start = sys.argv[4] if len(sys.argv) > 4 else '/'
        out = []
        walk(fs, fs.lookup(start), start.rstrip('/'), out)
        for p in out:
            if sys.argv[3] in p:
                print(p)
    elif cmd == 'getdir':
        base = sys.argv[3].rstrip('/')
        outdir = sys.argv[4]
        out = []
        walk(fs, fs.lookup(base), base, out)
        for p in out:
            n = fs.lookup(p)
            ino = fs.inode(n)
            t = fs.mode(ino) & 0xF000
            dst = os.path.join(outdir, p[len(base):].lstrip('/'))
            if t == 0x4000:
                os.makedirs(dst, exist_ok=True)
            elif t == 0x8000:
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                with open(dst, 'wb') as o:
                    o.write(fs.data(n))
            elif t == 0xA000:
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                with open(dst + '.symlink', 'wb') as o:
                    o.write(fs.data(n))


if __name__ == '__main__':
    main()
