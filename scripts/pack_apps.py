#!/usr/bin/env python3
"""The apps that a seller puts into blocked phones, as f25ed.sh reads them (pack). The program of the shop writes the same
(flasher/src/Pack.cs); this one is for tests.

usage: pack_apps.py OUT.tar EDITIONS:PACKAGE:FILE.apk[,FILE.apk...] ...        e.g. 34:com.example.notes:notes.apk
"""
import hashlib
import io
import os
import sys
import tarfile

INDEX = 8192


def main(out, *apps):
    lines, files = ['f25apps 1'], []
    for a in apps:
        editions, package, names = a.split(':', 2)
        h = hashlib.sha256()
        for n in names.split(','):
            data = open(n, 'rb').read()
            h.update(data)
            files.append((package + '/' + os.path.basename(n), data))
        lines.append('%s %s %s' % (editions, package, h.hexdigest()[:12]))
    index = ('\n'.join(lines) + '\n').encode()
    if len(index) > INDEX:
        raise SystemExit('pack_apps: too many apps')
    with tarfile.open(out, 'w', format=tarfile.USTAR_FORMAT) as t:
        for name, data in [('f25apps', index.ljust(INDEX, b'\0'))] + files:
            i = tarfile.TarInfo(name)
            i.size, i.mode = len(data), 0o600
            t.addfile(i, io.BytesIO(data))
    print('pack_apps: %d apps, %d bytes' % (len(apps), os.path.getsize(out)))


if __name__ == '__main__':
    if len(sys.argv) < 3:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
