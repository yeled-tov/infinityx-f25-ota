#!/usr/bin/env python3
"""Fix the Quickspace clock of the launcher at the source: its own layout files.

The clock is two TextClocks in one FrameLayout: the full time, and over it a second one cut to one character
(maxLength=1) in the accent colour. Both use layout_gravity "start|center_vertical". "start" is a relative
gravity: in a right-to-left language it means the RIGHT edge, so the one-character clock was pinned to the right
end of the time, on the last digit. Here both clocks get "left|center_vertical" (the relative flag cleared), in
every layout that has the pair (regular and extended style), so the accent always covers the first digit. The
FrameLayout itself keeps its place, so the clock stays where it was on the screen.

Only those 4-byte values change, inside the launcher's own compiled XML, so nothing else in the APK moves. (Update
5 put patched copies of the layouts into an overlay instead; references inside them pointed at the overlay, not
the launcher, and the launcher crashed.) The APK keeps its original APK Signing Block: apps on the system
partition are scanned without verifying their digests (only the certificates are read), so the launcher keeps
its platform certificate and permissions.

usage: patch_launcher.py IN.apk OUT.apk
exit 0 patched; 2 the expected layouts/clocks were not found (upstream changed: keep the original APK)
"""
import struct
import sys
import zlib

LAYOUTS = ('res/layout/quickspace_doubleline.xml', 'res/layout/quickspace_alternate_double.xml')
ATTR_LAYOUT_GRAVITY = 0x010100b3
GRAVITY_RELATIVE = 0x00800000          # Gravity.RELATIVE_LAYOUT_DIRECTION (start/end instead of left/right)
TYPE_INT_HEX = 0x11


def string_pool(buf, off):
    _t, hs, _sz = struct.unpack_from('<HHI', buf, off)
    count, _sc, flags, sstart, _st = struct.unpack_from('<IIIII', buf, off + 8)
    utf8 = flags & 0x100
    offs = struct.unpack_from('<%dI' % count, buf, off + hs)
    out = []
    for o in offs:
        p = off + sstart + o
        if utf8:
            p += 2 if buf[p] & 0x80 else 1
            n = buf[p]
            if n & 0x80:
                n = ((n & 0x7f) << 8) | buf[p + 1]
                p += 2
            else:
                p += 1
            out.append(bytes(buf[p:p + n]).decode('utf-8', 'replace'))
        else:
            n = struct.unpack_from('<H', buf, p)[0]
            p += 2
            if n & 0x8000:
                n = ((n & 0x7fff) << 16) | struct.unpack_from('<H', buf, p)[0]
                p += 2
            out.append(bytes(buf[p:p + n * 2]).decode('utf-16le', 'replace'))
    return out


def patch_layout(data):
    """compiled XML -> (new bytes, number of TextClock gravities made absolute)"""
    buf = bytearray(data)
    t, hs, size = struct.unpack_from('<HHI', buf, 0)
    if t != 0x0003:
        raise ValueError('not a compiled XML file')
    strings, resmap, n = [], [], 0
    off = hs
    while off < size:
        ct, chs, csz = struct.unpack_from('<HHI', buf, off)
        if ct == 0x0001:
            strings = string_pool(buf, off)
        elif ct == 0x0180:
            resmap = list(struct.unpack_from('<%dI' % ((csz - chs) // 4), buf, off + chs))
        elif ct == 0x0102:
            ext = off + chs
            _ns, el, a_start, a_size, a_count = struct.unpack_from('<IIHHH', buf, ext)
            if el < len(strings) and strings[el] == 'TextClock':
                for i in range(a_count):
                    a = ext + a_start + i * a_size
                    _ans, an, _raw, _vs, _r0, vtype, vdata = struct.unpack_from('<IIIHBBI', buf, a)
                    rid = resmap[an] if an < len(resmap) else 0
                    if rid == ATTR_LAYOUT_GRAVITY and vtype == TYPE_INT_HEX and vdata & GRAVITY_RELATIVE:
                        struct.pack_into('<I', buf, a + 16, vdata & ~GRAVITY_RELATIVE)
                        n += 1
        off += csz
    return bytes(buf), n


def rewrite(raw, layouts, change):
    """APK bytes -> the same APK with some files changed: change(name, plain bytes) gives the new ones"""
    e = raw.rfind(b'PK\x05\x06')
    if e < 0 or len(raw) - e > 22 + 0xffff:
        sys.exit('no end of central directory')
    _sig, _d, _dcd, n_disk, n_total, cd_size, cd_off, clen = struct.unpack_from('<IHHHHIIH', raw, e)
    sig_block = b''
    if raw[cd_off - 16:cd_off] == b'APK Sig Block 42':
        bsize = struct.unpack_from('<Q', raw, cd_off - 24)[0]
        sig_block = raw[cd_off - bsize - 8:cd_off]
    entries = []
    p = cd_off
    for _ in range(n_total):
        (sig, _vm, _vn, _fl, method, _tm, _dt, crc, csize, usize, nlen, xlen, mlen,
         _dn, _ia, _ea, loff) = struct.unpack_from('<IHHHHHHIIIHHHHHII', raw, p)
        assert sig == 0x02014b50
        name = raw[p + 46:p + 46 + nlen].decode('utf-8')
        entries.append({'cd': bytearray(raw[p:p + 46 + nlen + xlen + mlen]), 'name': name, 'method': method,
                        'crc': crc, 'csize': csize, 'usize': usize, 'loff': loff})
        p += 46 + nlen + xlen + mlen
    names = {x['name'] for x in entries}
    if not all(l in names for l in layouts):
        print('patch_launcher: layouts not found'); sys.exit(2)

    out = bytearray()
    for x in sorted(entries, key=lambda x: x['loff']):
        lo = x['loff']
        (sig, ver, fl, method, tm, dt, crc, csize, usize, nlen, xlen) = struct.unpack_from('<IHHHHHIIIHH', raw, lo)
        assert sig == 0x04034b50, x['name']
        # sizes and CRC come from the central directory (an entry with a data descriptor has zeros here); the
        # entry is written back without a descriptor, with the real values in its local header
        fl &= ~0x08
        name_b = raw[lo + 30:lo + 30 + nlen]
        extra = raw[lo + 30 + nlen:lo + 30 + nlen + xlen]
        data = raw[lo + 30 + nlen + xlen:lo + 30 + nlen + xlen + x['csize']]
        crc, csize, usize = x['crc'], x['csize'], x['usize']
        if x['name'] in layouts:
            new = change(x['name'], zlib.decompress(data, -15) if x['method'] == 8 else data)
            crc, usize = zlib.crc32(new) & 0xffffffff, len(new)
            if x['method'] == 8:
                c = zlib.compressobj(9, zlib.DEFLATED, -15)
                data = c.compress(new) + c.flush()
            else:
                data = new
            csize = len(data)
        if x['method'] == 0:                       # keep stored entries aligned (4, shared libraries 4096)
            a = 4096 if x['name'].endswith('.so') else 4
            pad = (-(len(out) + 30 + nlen)) % a
            if 0 < pad < 4:
                pad += a
            extra = (struct.pack('<HH', 0xd935, pad - 4) + b'\0' * (pad - 4)) if pad else b''
        new_off = len(out)
        out += struct.pack('<IHHHHHIIIHH', 0x04034b50, ver, fl, method, tm, dt, crc, csize, usize, nlen, len(extra))
        out += name_b + extra + data
        cd = x['cd']
        struct.pack_into('<H', cd, 8, struct.unpack_from('<H', cd, 8)[0] & ~0x08)
        struct.pack_into('<III', cd, 16, crc, csize, usize)
        struct.pack_into('<I', cd, 42, new_off)
    out += sig_block
    new_cd_off = len(out)
    for x in entries:
        out += x['cd']
    out += struct.pack('<IHHHHIIH', 0x06054b50, 0, 0, n_disk, n_total, len(out) - new_cd_off, new_cd_off, 0)
    print('patch_launcher: %d bytes, signing block of %d bytes kept' % (len(out), len(sig_block)))
    return bytes(out)


def clocks(name, plain):
    new, n = patch_layout(plain)
    if n != 2:
        print('patch_launcher: %s has %d relative TextClock gravities, expected 2' % (name, n)); sys.exit(2)
    print('patch_launcher: %s: clock gravity start -> left (%d)' % (name, n))
    return new


def main():
    with open(sys.argv[1], 'rb') as f:
        new = rewrite(f.read(), LAYOUTS, clocks)
    with open(sys.argv[2], 'wb') as f:
        f.write(new)


if __name__ == '__main__':
    main()
