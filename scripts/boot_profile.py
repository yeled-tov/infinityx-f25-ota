#!/usr/bin/env python3
"""What Android shall compile of its own framework. A phone's maker gives a list of it with the system (boot-image.prof, written by
running the phone for hours), and Android compiles that much when it starts for the first time. This system comes without the list,
so only the core of the language was compiled, and everything that draws a screen or opens an app was read out word by word each
time: that is what made the F21 slow, and the F25 slower than it has to be. Here the list is made from the names of the packages
that this is about: all of what draws, opens, stores and sends, and nothing of what an app seldom needs.

Android compiles by it once after an update (in the F21 about two minutes, and 110 MB of /data).

usage: boot_profile.py SYSTEM.img OUT [JAR ...]     JARs that go into the image later (patch_jars.py), in place of its own
       boot_profile.py --show FILE                  what a list holds"""
import io
import os
import struct
import sys
import zipfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, '..', 'patch')]
from patch_jars import Dex, uleb  # noqa: E402

JARS = ('framework.jar', 'framework-graphics.jar', 'framework-location.jar', 'ext.jar')
PACKAGES = tuple('L' + p for p in (
    'android/view/ android/widget/ android/content/ android/graphics/ android/os/ android/text/ android/util/ android/app/ '
    'android/animation/ android/window/ android/transition/ android/internal/ android/hardware/display android/hardware/input '
    'android/provider/ android/database/ android/net/Uri android/icu/impl android/icu/text android/icu/util android/sysprop '
    'android/tracing android/media/ android/compat android/permission android/accessibilityservice com/android/internal/ '
    'android/telephony/Tel android/telephony/Sub com/android/graphics').split())
MAGIC, VERSION = b'pro\0', b'016\0'                             # the form for the framework; apps have another one (015)
FILES, _, CLASSES, METHODS = range(4)
HOT, STARTUP, LATER = 1, 2, 4                                   # LATER: after the start


def wanted(data):
    """(types, methods of the image, numbers of the classes, numbers of their methods)"""
    x = Dex(data)
    d, classes, methods = x.d, set(), set()
    for c in range(x.ncls):
        at = x.ocls + 32 * c
        number, = struct.unpack_from('<I', d, at)
        if not x.t(number).startswith(PACKAGES):
            continue
        classes.add(number)
        p, = struct.unpack_from('<I', d, at + 24)
        if not p:
            continue
        n = []
        for _ in range(4):
            v, p = uleb(d, p); n.append(v)
        for _ in range(2 * (n[0] + n[1])):
            _, p = uleb(d, p)
        for k in n[2:]:
            i = 0
            for _ in range(k):
                v, p = uleb(d, p); i += v
                _, p = uleb(d, p)
                _, p = uleb(d, p)
                methods.add(i)
    return x.ntyp, x.nmet, sorted(classes), sorted(methods)


def steps(numbers):
    return b''.join(struct.pack('<H', b - a) for a, b in zip([0] + numbers, numbers))


def write(dexes):
    """[(name, sum, types, methods in the file, numbers of classes, numbers of methods)] -> the list as Android reads it"""
    files, classes, methods = struct.pack('<H', len(dexes)), b'', b''
    for i, (name, crc, types, count, own, hot) in enumerate(dexes):
        name = name.encode()
        files += struct.pack('<IIIH', crc, types, count, len(name)) + name
        if own:
            classes += struct.pack('<HH', i, len(own)) + steps(own)
        if hot:
            # a bit for every method of the file: used while starting, and the same for later
            bits = 0
            for m in hot:
                bits |= 1 << m | 1 << (count + m)
            body = struct.pack('<H', HOT | STARTUP | LATER) + bits.to_bytes((2 * count + 7) // 8, 'little')
            body += b''.join(struct.pack('<HH', b - a, 0) for a, b in zip([0] + hot, hot))
            methods += struct.pack('<HI', i, len(body)) + body
    sections = [(k, s) for k, s in ((FILES, files), (CLASSES, classes), (METHODS, methods)) if s]
    out, at = MAGIC + VERSION + struct.pack('<I', len(sections)), 12 + 16 * len(sections)
    packed = [(k, len(s), zlib.compress(s, 9) if k != FILES else None, s) for k, s in sections]
    for k, plain, small, s in packed:
        out += struct.pack('<IIII', k, at, len(small if small else s), plain if small else 0)
        at += len(small if small else s)
    return out + b''.join(small if small else s for _, _, small, s in packed)


def read(b):
    """the same the other way round; no more than what write() makes"""
    assert b[:4] == MAGIC and b[4:8] == VERSION, b[:8]
    s = {}
    for k in range(struct.unpack_from('<I', b, 8)[0]):
        kind, at, size, plain = struct.unpack_from('<4I', b, 12 + 16 * k)
        s[kind] = zlib.decompress(b[at:at + size]) if plain else b[at:at + size]
    out, d, p = [], s[FILES], 2
    for _ in range(struct.unpack_from('<H', d, 0)[0]):
        crc, types, count, n = struct.unpack_from('<IIIH', d, p); p += 14
        out.append([d[p:p + n].decode(), crc, types, count, [], []]); p += n
    d, p = s.get(CLASSES, b''), 0
    while p < len(d):
        i, n = struct.unpack_from('<HH', d, p); p += 4
        at = 0
        for v in struct.unpack_from('<%dH' % n, d, p):
            at += v; out[i][4].append(at)
        p += 2 * n
    d, p = s.get(METHODS, b''), 0
    while p < len(d):
        i, n = struct.unpack_from('<HI', d, p); p += 6
        flags, = struct.unpack_from('<H', d, p)
        q, at = p + 2 + (out[i][3] * bin(flags & ~HOT).count('1') + 7) // 8, 0
        while q < p + n:
            v, caches = struct.unpack_from('<HH', d, q); q += 4
            assert not caches, 'calls that were seen are not read here'
            at += v; out[i][5].append(at)
        p += n
    return [tuple(x) for x in out]


def main():
    if sys.argv[1] == '--show':
        with open(sys.argv[2], 'rb') as f:
            for name, crc, types, count, own, hot in read(f.read()):
                print('%-40s %08x %6d types %6d methods: %6d classes, %6d methods' % (name, crc, types, count, len(own), len(hot)))
        return
    from ext4x import Ext4
    fs, given, dexes = Ext4(sys.argv[1]), {os.path.basename(p): p for p in sys.argv[3:]}, []
    for jar in JARS:
        if jar in given:
            with open(given[jar], 'rb') as f:
                data = f.read()
        else:
            data = fs.data(fs.lookup('/system/framework/' + jar))
        z = zipfile.ZipFile(io.BytesIO(data))
        for info in z.infolist():
            if not info.filename.endswith('.dex'):
                continue
            types, count, own, hot = wanted(z.read(info))
            # the way Android names a dex file inside a jar: the first one by the jar alone
            name = jar if info.filename == 'classes.dex' else jar + '!' + info.filename
            if own:
                dexes.append((name, info.CRC, types, count, own, hot))
    out = write(dexes)
    assert read(out) == dexes and sum(len(d[5]) for d in dexes) > 50000
    with open(sys.argv[2], 'wb') as f:
        f.write(out)
    print('boot_profile: %d classes, %d methods of %d files in %d bytes' % (sum(len(d[4]) for d in dexes), sum(len(d[5]) for d in dexes),
                                                                             len(dexes), len(out)))


if __name__ == '__main__':
    main()
