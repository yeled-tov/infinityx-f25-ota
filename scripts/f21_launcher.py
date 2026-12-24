#!/usr/bin/env python3
"""The clock on the home screen of the Qin F21 Pro. It has one row of the home screen, and there a row is 96 pixels; the clock and
the date under it need 204, so they lay across the row below, over the apps and widgets that stand in it. Here both are as high as
the row. Only sizes inside the launcher's own layouts change (see patch_launcher.py).

usage: f21_launcher.py SYSTEM.img OUT.apk
exit 0 patched; 2 the layouts are not as expected (upstream changed: keep the original APK)"""
import os
import struct
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, '..', 'patch')]
import patch_launcher  # noqa: E402

APK = '/system/system_ext/priv-app/Launcher3QuickStep/Launcher3QuickStep.apk'
TEXT_SIZE, PADDING_TOP, MARGIN_TOP, MARGIN_BOTTOM = 0x01010095, 0x010100d7, 0x010100f8, 0x010100fa


def dp(n): return (n << 8 | 1) & 0xffffffff
def sp(n): return n << 8 | 2


# layout -> what is in it now, how many times, and what comes instead
SIZES = {
    'res/layout/quickspace_doubleline.xml': [
        (TEXT_SIZE, sp(70), 2, sp(40)), (MARGIN_TOP, dp(12), 1, dp(0)), (PADDING_TOP, dp(16), 1, dp(0)),
        (MARGIN_BOTTOM, dp(-10), 1, dp(-13)), (PADDING_TOP, dp(8), 2, dp(0))],
    'res/layout/quickspace_alternate_double.xml': [(PADDING_TOP, dp(8), 4, dp(1))],
}


def smaller(name, plain):
    buf = bytearray(plain)
    size, off, resmap, found = struct.unpack_from('<I', buf, 4)[0], 8, [], {}
    while off < size:
        kind, head, length = struct.unpack_from('<HHI', buf, off)
        if kind == 0x0180:
            resmap = struct.unpack_from('<%dI' % ((length - head) // 4), buf, off + head)
        elif kind == 0x0102:
            start, step, count = struct.unpack_from('<HHH', buf, off + head + 8)
            for i in range(count):
                a = off + head + start + i * step
                attr, vtype, value = struct.unpack_from('<4xI7xBI', buf, a)
                if vtype == 5 and attr < len(resmap):            # 5: a size
                    found.setdefault((resmap[attr], value), []).append(a + 16)
        off += length
    for attr, old, count, new in SIZES[name]:
        places = found.get((attr, old), [])
        if len(places) != count:
            print('f21_launcher: %s: %#x = %#x is there %d times, not %d' % (name, attr, old, len(places), count)); sys.exit(2)
        for p in places:
            struct.pack_into('<I', buf, p, new)
    print('f21_launcher: %s fits in one row' % name)
    return bytes(buf)


def main():
    if sys.argv[1].endswith('.apk'):
        with open(sys.argv[1], 'rb') as f:
            apk = f.read()
    else:
        from ext4x import Ext4
        fs = Ext4(sys.argv[1])
        apk = fs.data(fs.lookup(APK))
    with open(sys.argv[2], 'wb') as f:
        f.write(patch_launcher.rewrite(apk, SIZES, smaller))


if __name__ == '__main__':
    main()
