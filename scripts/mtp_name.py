#!/usr/bin/env python3
"""The name a computer shows for the phone when files are copied. The file transfer app (MtpService) hands the computer the model
as the maker wrote it: "F22Pro" for a Qin F25. That one has to stay as it is, parts of the phone look for it, so only this app says
another name now.

In its code "take the model of the phone" becomes "take this text", which is as long. The text gets the place of the name of a
source file, which nothing needs (it would only be seen in a report of a crash), and the file before it takes the letters that are
left over, so everything else keeps its position. In a dex file the texts are in the order of the alphabet: a place is looked for
where the name fits in.

usage: mtp_name.py SYSTEM.img NAME OUT.apk          exit 2 = the app is not as expected, nothing written
"""
import os
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from patch_jars import Unknown, replace, uleb  # noqa: E402

APK = '/system/priv-app/MtpService/MtpService.apk'


def place(x, text):
    """a source file's name that can become this text, and the one before it"""
    named = set()                                               # what a type, a field, a method or a signature is called
    for at, size, off in ((0x40, 4, 0), (0x48, 12, 0), (0x50, 8, 4), (0x58, 8, 4)):
        n, o = struct.unpack_from('<II', x.d, at)
        named |= {struct.unpack_from('<I', x.d, o + size * i + off)[0] for i in range(n)}
    where = [struct.unpack_from('<I', x.d, x.ostr + 4 * i)[0] for i in range(x.nstr)]
    for k in range(2, x.nstr - 1):
        a, b = x.s(k - 1), x.s(k)
        if not (b.endswith(('.kt', '.java')) and a.endswith(('.kt', '.java'))) or k in named or k - 1 in named:
            continue
        spare = len(b) - len(text)
        if spare < 0 or len(a) + spare > 127 or where[k] != where[k - 1] + len(a) + 2 or not (a + b).isascii():
            continue
        if x.s(k - 2) < a + '.' * spare < text < x.s(k + 1):
            return k, a + '.' * spare, where[k - 1]
    raise Unknown('no place for "%s"' % text)


def says(text):
    def model(x):
        w, f = x.method('Lcom/android/mtp/MtpService;->startServer'), x.field('Landroid/os/Build;', 'MODEL')
        if not w or f is None:
            return False
        u = x.units(w)
        at = [i for i in range(len(u) - 1) if u[i] & 0xff == 0x62 and u[i + 1] == f]            # sget-object
        if len(at) != 1:
            return False
        k, before, pos = place(x, text)
        new = b''.join(bytes([len(s)]) + s.encode() + b'\0' for s in (before, text))
        x.d[pos:pos + len(new)] = new
        struct.pack_into('<I', x.d, x.ostr + 4 * k, pos + len(before) + 2)
        x.write(w, at[0], [u[at[0]] & 0xff00 | 0x1a, k])                                         # const-string
        assert x.s(k) == text and x.s(k - 1) == before
        assert all(x.s(i) < x.s(i + 1) for i in range(k - 3, k + 3) if 0 <= i < x.nstr - 1)
        return True
    return model


def main():
    from ext4x import Ext4
    img, text, out = sys.argv[1:]
    fs = Ext4(img)
    try:
        apk, _ = replace(fs.data(fs.lookup(APK)), (says(text),))
    except (Unknown, KeyError, FileNotFoundError) as e:
        print('mtp_name: %s' % e)
        sys.exit(2)
    with open(out, 'wb') as f:
        f.write(apk)
    print('mtp_name: a computer sees "%s"' % text)


if __name__ == '__main__':
    main()
