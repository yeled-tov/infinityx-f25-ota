#!/usr/bin/env python3
"""The mark of FilterPhone on the version page of the settings (About phone > Android version), in the place of the picture and the
name of Infinity-X there. The row in the list of the settings is an overlay (scripts/fix_overlays.py, F25Fix_Brand); here is what
an overlay cannot change: the title is written in the page itself, not in the table of the words.

The version of Infinity-X, the name of who made it and their own page (Infinity Suite > Team) stay as they are.

usage: settings_brand.py IN.apk MARK.png OUT.apk      exit 2 = this Settings is not as expected, nothing written
"""
import os
import re
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import patch_launcher as pl  # noqa: E402

PAGE = 'res/xml/firmware_version.xml'
OLD, NEW = 'Project Infinity X', 'FilterPhone'
PICTURE = re.compile(r'res/drawable[^/]*/A\d\d\.png')


def rename(xml, old, new):
    """compiled XML with one of its words changed to a shorter one: the length is written anew, the rest is zeros"""
    buf = bytearray(xml)
    off = struct.unpack_from('<H', buf, 2)[0]
    assert struct.unpack_from('<H', buf, off)[0] == 1, 'no words at the head of the page'
    if pl.string_pool(buf, off).count(old) != 1:
        print('settings_brand: "%s" is not in %s' % (old, PAGE))
        sys.exit(2)
    utf8 = struct.unpack_from('<I', buf, off + 16)[0] & 0x100
    if utf8:
        a = bytes((len(old), len(old))) + old.encode() + b'\0'
        b = bytes((len(new), len(new))) + new.encode() + b'\0'
    else:
        a = struct.pack('<H', len(old)) + old.encode('utf-16le') + b'\0\0'
        b = struct.pack('<H', len(new)) + new.encode('utf-16le') + b'\0\0'
    assert buf.count(a) == 1 and len(b) <= len(a)
    at = buf.index(a)
    buf[at:at + len(a)] = b.ljust(len(a), b'\0')
    words = pl.string_pool(buf, off)
    assert new in words and old not in words
    return bytes(buf)


def main():
    src, mark, out = sys.argv[1:]
    raw, png = open(src, 'rb').read(), open(mark, 'rb').read()
    pictures = sorted({m.decode() for m in re.findall(PICTURE.pattern.encode(), raw)})
    if len(pictures) != 1:
        print('settings_brand: the picture of the version was not found: %s' % pictures)
        sys.exit(2)
    new = pl.rewrite(raw, [PAGE] + pictures, lambda name, plain: rename(plain, OLD, NEW) if name == PAGE else png)
    with open(out, 'wb') as f:
        f.write(new)
    print('settings_brand: %s and the title of its page' % pictures[0])


if __name__ == '__main__':
    main()
