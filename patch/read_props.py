#!/usr/bin/env python3
"""Print properties from /system/build.prop of a raw ext4 GSI image. usage: read_props.py IMAGE KEY..."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from ext4x import Ext4  # noqa: E402

fs = Ext4(sys.argv[1])
props = {}
for line in fs.data(fs.lookup('/system/build.prop')).decode('utf-8', 'replace').splitlines():
    if '=' in line and not line.startswith('#'):
        k, v = line.split('=', 1)
        props.setdefault(k.strip(), v.strip())
for k in sys.argv[2:]:
    print('%s=%s' % (k.replace('.', '_'), props.get(k, '')))
