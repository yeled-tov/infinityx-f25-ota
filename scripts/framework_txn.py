#!/usr/bin/env python3
"""Binder transaction numbers that f25d needs, read from the image's own framework.jar.

f25d sets the ringer mode with `service call audio N ...` (as root): since Android 15 AudioService ignores
setRingerMode from an app that is not in the foreground ("AudioHardening"), so the F25 app's receiver could
change ring/vibrate only while its screen was open. The numbers depend on the Android build, so they are taken
from the very framework.jar that goes into the image and written to /system/etc/f25-txn.conf.

usage: framework_txn.py framework.jar > f25-txn.conf   (exits non-zero if a number is missing)
"""
import struct
import sys
import zipfile

WANT = {  # conf key: (interface stub class, transaction constant)
    'audio_set_ringer_mode': ('Landroid/media/IAudioService$Stub;', 'TRANSACTION_setRingerModeExternal'),
    'audio_get_ringer_mode': ('Landroid/media/IAudioService$Stub;', 'TRANSACTION_getRingerModeExternal'),
}


def static_ints(dex, cls_name):
    def U(f, o):
        return struct.unpack_from(f, dex, o)

    def uleb(p):
        r = s = 0
        while True:
            b = dex[p]
            p += 1
            r |= (b & 0x7f) << s
            s += 7
            if b < 0x80:
                return r, p

    (_sn, so, _tn, to, _pn, _po, _fn, fo, _mn, _mo, cn, co) = U('<12I', 56)

    def S(i):
        p = U('<I', so + i * 4)[0]
        _l, p = uleb(p)
        return dex[p:dex.index(b'\x00', p)].decode('utf-8', 'replace')

    def T(i):
        return S(U('<I', to + i * 4)[0])

    out = {}
    for i in range(cn):
        cls, _af, _sup, _if, _src, _ann, cdata, sv = U('<8I', co + i * 32)
        if not cdata or T(cls) != cls_name:
            continue
        p = cdata
        sf, p = uleb(p)
        for _ in range(3):
            _, p = uleb(p)
        names, idx = [], 0
        for _ in range(sf):
            d, p = uleb(p)
            idx += d
            _a, p = uleb(p)
            names.append(S(U('<HHI', fo + idx * 8)[2]))
        if not sv:
            continue
        q = sv
        n, q = uleb(q)
        for k in range(n):
            b = dex[q]
            q += 1
            vt, va = b & 0x1f, b >> 5
            if vt in (0x1e, 0x1f):
                continue
            raw = int.from_bytes(dex[q:q + va + 1], 'little')
            q += va + 1
            if vt == 0x04 and k < len(names):
                out[names[k]] = raw
    return out


def main():
    jar = zipfile.ZipFile(sys.argv[1])
    found = {}
    for name in jar.namelist():
        if not name.endswith('.dex'):
            continue
        dex = jar.read(name)
        for key, (cls, const) in WANT.items():
            if key not in found and const.encode() in dex:
                v = static_ints(dex, cls).get(const)
                if v is not None:
                    found[key] = v
    missing = [k for k in WANT if k not in found]
    if missing:
        sys.exit('framework_txn: not found: ' + ', '.join(missing))
    for k in WANT:
        print('%s=%d' % (k, found[k]))


if __name__ == '__main__':
    main()
