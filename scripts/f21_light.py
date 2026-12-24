#!/usr/bin/env python3
"""The light of the keys of the Qin F21 Pro. The maker's lights service switches it off only when it is asked for the colour 1,1,1,
as the maker's own Android did; every other Android asks for 0, and that switches it ON. So it was lit from the first key on, for
ever, also with the screen off. f25keys switches the lamp itself, by the user's choice; what is left is that Android must not ask for
it. Android asks for no light of the keys at all when its brightness is 0 from the start: one number in the system's resources.

usage: f21_light.py SYSTEM.img OUT.apk
exit 0 patched; 2 the file is not as expected (upstream changed)"""
import io
import os
import struct
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, '..', 'patch')]
from ext4x import Ext4  # noqa: E402
from patch_jars import Unknown, exchange, resource  # noqa: E402

APK, NAME, FLOAT = '/system/framework/org.lineageos.platform-res.apk', 'config_buttonBrightnessSettingDefaultFloat', 4

fs = Ext4(sys.argv[1])
apk = fs.data(fs.lookup(APK))
try:
    z = zipfile.ZipFile(io.BytesIO(apk))
    info = z.getinfo('resources.arsc')
    table = bytearray(z.read(info))
    number, places = resource(table, 'dimen', NAME)
    if not places or any(kind != FLOAT for kind, _ in places):
        raise Unknown('%s is not a number: %s' % (NAME, places))
    for _, at in places:
        struct.pack_into('<f', table, at, 0.0)
    out = bytearray(apk)
    exchange(out, info, apk.rfind(b'PK\x05\x06'), bytes(table))
except (Unknown, KeyError, ValueError) as e:
    print('f21_light: %s' % e)
    sys.exit(2)
assert zipfile.ZipFile(io.BytesIO(bytes(out))).testzip() is None and len(out) == len(apk)
with open(sys.argv[2], 'wb') as f:
    f.write(out)
print('f21_light: %s (0x%x) is 0 in %d place(s): the light of the keys is left to f25keys' % (NAME, number, len(places)))
