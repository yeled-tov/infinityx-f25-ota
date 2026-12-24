#!/usr/bin/env python3
"""Make the system's network program (netd.o) work on the kernel of the Qin F21 Pro, 4.19.127 as its maker built it.

1. That kernel has a bug: writing from outside into a table of the kind "array" is refused with EINVAL for every place but
   the first one. Android 17 keeps which of its two statistics tables is in use in place 1 of `configuration_map`. When that
   write fails, the connectivity service gives up all of its tables, and then no app has a network: every one of them is held
   to be blocked. (Android's loader knows such kernels: "Critical kernel bug - failure to write into index 1 of 2 element bpf
   map array".) A table of the kind "hash" has the same keys and values, is read and written with the same calls, and this
   kernel handles it properly. So the kind of `configuration_map` is changed, in the two places that hold it: the description
   libbpf reads (BTF) and the older one (.android_maps). A place of a hash that was never written does not exist, and the
   programs take that for 0, as they should at the start; the connectivity service writes both places when it starts.

2. The programs that see every packet, `ingress/stats` and `egress/stats`, have a version for kernels from 4.19 up to 5.4, but
   it is marked for Android 13 to 15 only, since Android 17 asks for a kernel of 5.10 or newer. Without them nothing counts
   the data an app uses, and nothing holds back an app that may not use the network. The mark is taken off that version, as
   on the other programs for this kernel. They are in the same file and work with the same tables.

Nothing changes in size or moves, and no code is touched. f21net.sh puts the result in place of the original at every start.

usage: patch_bpf.py SYSTEM.img OUT        (OUT.sha256 is written too: the sum of the original this was made from)
"""
import hashlib
import io
import os
import struct
import sys
import tempfile
import zipfile

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'patch'))
from ext4x import Ext4  # noqa: E402

ARRAY, HASH = 2, 1
TABLE = b'configuration_map'
APEX = '/system/apex/com.android.tethering'
PROGRAM = '/etc/bpf/mainline/netd.o'
KERNEL, API, NO_END = 0x0413007f, 3700, 0x10000


def sections(b):
    if b[:6] != b'\x7fELF\x02\x01':
        raise SystemExit('patch_bpf: not a 64 bit little-endian ELF file')
    shoff, = struct.unpack_from('<Q', b, 0x28)
    size, count, names = struct.unpack_from('<HHH', b, 0x3a)
    heads = [struct.unpack_from('<IIQQQQIIQQ', b, shoff + i * size) for i in range(count)]
    base = heads[names][4]
    out = {}
    for i, h in enumerate(heads):
        start = base + h[0]
        out[bytes(b[start:b.index(b'\0', start)])] = (h[4], h[5], i)
    return out


def btf_types(b, off):
    """[(offset of the type, name offset, kind, vlen, size or type)], counted from 1, and a function that reads names."""
    magic, _, _, hdr, type_off, type_len, str_off, _ = struct.unpack_from('<HBBIIIII', b, off)
    if magic != 0xeb9f:
        raise SystemExit('patch_bpf: no BTF')
    strings = off + hdr + str_off
    extra = {1: 4, 2: 0, 3: 12, 7: 0, 8: 0, 9: 0, 10: 0, 11: 0, 12: 0, 14: 4, 16: 0, 17: 4, 18: 0}
    each = {4: 12, 5: 12, 6: 8, 13: 8, 15: 12, 19: 12}
    types, p, end = [None], off + hdr + type_off, off + hdr + type_off + type_len
    while p < end:
        name, info, ref = struct.unpack_from('<III', b, p)
        kind, vlen = info >> 24 & 31, info & 0xffff
        types.append((p, name, kind, vlen, ref))
        p += 12 + (extra[kind] if kind in extra else each[kind] * vlen)

    def text(o):
        return bytes(b[strings + o:b.index(b'\0', strings + o)])
    return types, text


def patch(b):
    b = bytearray(b)
    sec = sections(b)
    types, text = btf_types(b, sec[b'.BTF'][0])

    def number(ref):
        """__uint(name, N) of a map's description is a pointer to an array of N ints."""
        _, _, kind, _, to = types[ref]
        if kind != 2 or not to or types[to][2] != 3:
            return None
        return struct.unpack_from('<I', b, types[to][0] + 20)[0]

    maps = [t for t in types[1:] if t[2] == 14 and text(t[1]) == TABLE]
    if len(maps) != 1:
        raise SystemExit('patch_bpf: %d descriptions of %s' % (len(maps), TABLE.decode()))
    at, _, kind, members, _ = types[maps[0][4]]
    if kind != 4:
        raise SystemExit('patch_bpf: the description of the table is not a struct')
    fields = {}
    for i in range(members):
        name, ref, _ = struct.unpack_from('<III', b, at + 12 + 12 * i)
        fields[text(name)] = (at + 12 + 12 * i + 4, ref)
    where, ref = fields[b'type']
    if number(ref) != ARRAY or number(fields[b'max_entries'][1]) != 2:
        raise SystemExit('patch_bpf: the table is not an array of 2 places any more: look at it again')
    same = [i for i in range(1, len(types)) if types[i][2] == 2 and number(i) == HASH]
    if not same:
        raise SystemExit('patch_bpf: no description of the number %d to point at' % HASH)
    struct.pack_into('<I', b, where, same[0])

    old = {label: at for label, at in marked(b, sec, b'.android_maps')}
    at = old.get(TABLE + b'_def')
    if at is None or struct.unpack_from('<IIII', b, at) != (ARRAY, 4, 4, 2):    # type, key size, value size, places
        raise SystemExit('patch_bpf: the older description of the table is not the one that is known')
    struct.pack_into('<I', b, at, HASH)

    # struct bpf_prog_def: type, attach type, uid, gid, kernel from, kernel to, optional, Android from, Android to, …
    progs = {label: at for label, at in marked(b, sec, b'.android_progs')}
    for way in (b'ingress', b'egress'):
        fits = []
        for label, at in progs.items():
            if label.startswith(way + b'_stats_'):
                low, high, _, first, last = struct.unpack_from('<IIIII', b, at + 16)
                if low <= KERNEL < high:
                    if first <= API < last:
                        raise SystemExit('patch_bpf: %s is loaded by itself now: look at it again' % label.decode())
                    fits.append((label, at, last))
        if [f[0] for f in fits] != [way + b'_stats_4_19_t_def']:
            raise SystemExit('patch_bpf: programs for this kernel: %s' % [f[0].decode() for f in fits])
        struct.pack_into('<I', b, fits[0][1] + 32, NO_END)
    return bytes(b)


def marked(b, sec, section):
    """The names in one section, and where each of them is in the file."""
    start, _, number = sec[section]
    symbols, size, _ = sec[b'.symtab']
    names = sec[b'.strtab'][0]
    for i in range(size // 24):
        name, info, _, shndx, value, _ = struct.unpack_from('<IBBHQQ', b, symbols + 24 * i)
        if shndx == number and info & 15 != 3:
            yield bytes(b[names + name:b.index(b'\0', names + name)]), start + value


def original(image):
    """netd.o out of the network module (an APEX, compressed or not) of a system image."""
    fs = Ext4(image)
    for name in (APEX + '.capex', APEX + '.apex'):
        try:
            data = fs.data(fs.lookup(name))
            break
        except (KeyError, FileNotFoundError):
            continue
    else:
        raise SystemExit('patch_bpf: no network module in the image')
    z = zipfile.ZipFile(io.BytesIO(data))
    if 'original_apex' in z.namelist():
        z = zipfile.ZipFile(io.BytesIO(z.read('original_apex')))
    fd, tmp = tempfile.mkstemp(suffix='.img')
    try:
        os.write(fd, z.read('apex_payload.img'))
        os.close(fd)
        inner = Ext4(tmp)
        out = inner.data(inner.lookup(PROGRAM))
        inner.f.close()
        return out
    finally:
        os.remove(tmp)


def main():
    src = original(sys.argv[1])
    out = patch(src)
    open(sys.argv[2], 'wb').write(out)
    open(sys.argv[2] + '.sha256', 'w', newline='\n').write(hashlib.sha256(src).hexdigest() + '\n')
    print('patch_bpf: %d bytes changed of %d' % (sum(x != y for x, y in zip(src, out)), len(src)))


if __name__ == '__main__':
    main()
