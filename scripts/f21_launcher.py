#!/usr/bin/env python3
"""The home screen of the Qin F21 Pro. The clock has one row of it, and with five rows on this small screen a row is 82 pixels; the
clock, the date and the line under them need 220, so they lay across the apps and widgets below. Here the home screen begins with
four rows, and the clock and its lines are as high as one of them. Only numbers inside the launcher's own files change (see
patch_launcher.py).

usage: f21_launcher.py SYSTEM.img OUT.apk
exit 0 patched; 2 the files are not as expected (upstream changed: keep the original APK)"""
import os
import struct
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, '..', 'patch')]
import patch_launcher  # noqa: E402

APK = '/system/system_ext/priv-app/Launcher3QuickStep/Launcher3QuickStep.apk'
TEXT_SIZE, PADDING_TOP, MARGIN_TOP, MARGIN_BOTTOM = 0x01010095, 0x010100d7, 0x010100f8, 0x010100fa
INT, SIZE = 0x10, 5


def dp(n): return (n << 8 | 1) & 0xffffffff
def sp(n): return n << 8 | 2


# layout -> what is in it now, how many times, and what comes instead
SIZES = {
    'res/layout/quickspace_doubleline.xml': [
        (TEXT_SIZE, sp(70), 2, sp(32)), (MARGIN_TOP, dp(12), 1, dp(0)), (PADDING_TOP, dp(16), 1, dp(0)),
        (MARGIN_BOTTOM, dp(-10), 1, dp(-14)), (PADDING_TOP, dp(8), 2, dp(0))],
    'res/layout/quickspace_alternate_double.xml': [(PADDING_TOP, dp(8), 4, dp(1))],
}
GRIDS, GRID, ROWS = 'res/xml/device_profiles.xml', '5_by_5', (5, 4)      # the one that this screen gets


def stop(why):
    print('f21_launcher: ' + why); sys.exit(2)


def elements(buf):
    """(name of the element, [(number of the attribute, its name, its text, type, value, where the value is)]) for each"""
    size, off, strings, resmap = struct.unpack_from('<I', buf, 4)[0], 8, [], []
    while off < size:
        kind, head, length = struct.unpack_from('<HHI', buf, off)
        if kind == 0x0001:
            strings = patch_launcher.string_pool(buf, off)
        elif kind == 0x0180:
            resmap = struct.unpack_from('<%dI' % ((length - head) // 4), buf, off + head)
        elif kind == 0x0102:
            name, start, step, count = struct.unpack_from('<4xIHHH', buf, off + head)
            out = []
            for i in range(count):
                a = off + head + start + i * step
                attr, text, vtype, value = struct.unpack_from('<4xII3xBI', buf, a)
                out.append((resmap[attr] if attr < len(resmap) else 0, strings[attr], strings[text] if text < len(strings) else None, vtype, value, a + 16))
            yield strings[name], out
        off += length


def smaller(name, plain):
    buf, found = bytearray(plain), {}
    if name == GRIDS:
        rows = [a for el, attrs in elements(plain) if el == 'grid-option' and any(a[1] == 'name' and a[2] == GRID for a in attrs)
                for a in attrs if a[1] == 'numRows']
        if [(a[3], a[4]) for a in rows] != [(INT, ROWS[0])]:
            stop('the home screen %s is not as expected: %s' % (GRID, rows))
        struct.pack_into('<I', buf, rows[0][5], ROWS[1])
        print('f21_launcher: the home screen has %d rows' % ROWS[1])
        return bytes(buf)
    for _, attrs in elements(plain):
        for number, _, _, vtype, value, where in attrs:
            if vtype == SIZE:
                found.setdefault((number, value), []).append(where)
    for attr, old, count, new in SIZES[name]:
        places = found.get((attr, old), [])
        if len(places) != count:
            stop('%s: %#x = %#x is there %d times, not %d' % (name, attr, old, len(places), count))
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
        f.write(patch_launcher.rewrite(apk, [*SIZES, GRIDS], smaller))


if __name__ == '__main__':
    main()
