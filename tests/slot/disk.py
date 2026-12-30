#!/usr/bin/env python3
"""The disk of tests/slot/run.sh: the installed system, a new one inside userdata as phh-ota leaves it, the partition of the names.
usage: disk.py OUT INSTALLED.img NEW.img VENDOR.img METADATA.img LP_METADATA|--metadata-only LP_METADATA SECTORS"""
import hashlib
import os
import struct
import subprocess
import sys

START = 1 << 20                      # where the new system lies in userdata


def lp_metadata(sectors):
    """liblp's description of one logical partition on userdata (/metadata/gsi/phh/lp_metadata)"""
    def with_sum(b, at):
        return b[:at] + hashlib.sha256(b).digest() + b[at + 32:]
    geometry = with_sum(struct.pack('<II32sIII', 0x616c4467, 52, b'', 65536, 1, 4096), 8).ljust(4096, b'\0')
    parts = struct.pack('<36sIIII', b'system_otaphh_a', 0, 0, 1, 0)
    extents = struct.pack('<QIQI', sectors, 0, START // 512, 0)
    groups = struct.pack('<36sIQ', b'default', 0, 0)
    devices = struct.pack('<QIIQ36sI', START // 512, 4096, 0, START * 2 + sectors * 512, b'userdata', 0)
    tables, desc = b'', b''
    for t in (parts, extents, groups, devices):
        desc += struct.pack('<III', len(tables), 1, len(t))
        tables += t
    header = struct.pack('<IHHI32sI32s', 0x414C5030, 10, 0, 128, b'', len(tables), hashlib.sha256(tables).digest()) + desc
    assert len(header) == 128
    return geometry + with_sum(header, 12) + tables


def main():
    if sys.argv[1] == '--metadata-only':
        with open(sys.argv[2], 'wb') as f:
            f.write(lp_metadata(int(sys.argv[3])))
        return
    out, installed, new, vendor, names = sys.argv[1:6]
    sizes = [('system_a', os.path.getsize(installed)), ('vendor', os.path.getsize(vendor)), ('metadata', os.path.getsize(names)),
             ('userdata', os.path.getsize(new) + 2 * START)]
    at, table, places = 1 << 20, 'label: gpt\n', {}
    for name, size in sizes:
        size = (size + (1 << 20) - 1) >> 20 << 20
        table += 'start=%d, size=%d, name="%s"\n' % (at // 512, size // 512, name)
        places[name] = at
        at += size
    with open(out, 'wb') as f:
        f.truncate(at + (1 << 20))
    subprocess.run(['sfdisk', '-q', out], input=table.encode(), check=True)
    for name, path, more in (('system_a', installed, 0), ('vendor', vendor, 0), ('metadata', names, 0), ('userdata', new, START)):
        subprocess.run(['dd', 'if=' + path, 'of=' + out, 'bs=1M', 'seek=%d' % ((places[name] + more) >> 20),
                        'conv=notrunc,sparse', 'status=none'], check=True)


main()
