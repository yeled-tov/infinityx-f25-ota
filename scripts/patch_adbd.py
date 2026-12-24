#!/usr/bin/env python3
"""Debugging asks on the phone's screen before it lets a computer in, as Android has it.

The makers of this system took that question out: their adbd writes "no question" (auth_required = false) at every start,
whatever ro.adb.secure says. A computer that is connected to the phone, also to a locked one, then gets a shell, and so does
one in the same Wi-Fi while wireless debugging is on. In the program it is a single instruction, right after the call of
adbd_cloexec_auth_socket(); without it auth_required keeps the value it is built with, true. The trade-in mode has an
instruction of its own further on, which stays.

The program lies in a signed module (an APEX), so it is not changed there: f25adb.sh puts this one over it at every start.

usage: patch_adbd.py SYSTEM.img|adbd OUT      (OUT.sha256 is written too: the sum of the original this was made from)
exit 0 patched; 2 there is no such instruction (the makers took it out: nothing to do)"""
import hashlib
import io
import os
import struct
import sys
import tempfile
import zipfile

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'patch'))
APEX, PROGRAM = '/system/apex/com.android.adbd', '/bin/adbd'
NOP = 0xd503201f


def stop(why):
    print('patch_adbd: ' + why); sys.exit(2)


def original(image):
    from ext4x import Ext4
    fs = Ext4(image)
    for name in (APEX + '.capex', APEX + '.apex'):
        try:
            data = fs.data(fs.lookup(name))
            break
        except (KeyError, FileNotFoundError):
            continue
    else:
        stop('no such module in the image')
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


def patch(raw):
    b = bytearray(raw)
    if b[:6] != b'\x7fELF\x02\x01':
        stop('not a 64 bit little-endian ELF file')
    phoff, shoff = struct.unpack_from('<QQ', b, 0x20)
    phsize, phnum, shsize, shnum = struct.unpack_from('<HHHH', b, 0x36)
    loads = [struct.unpack_from('<IIQQQQQQ', b, phoff + i * phsize) for i in range(phnum)]
    loads = [(p[3], p[2], p[5]) for p in loads if p[0] == 1]                    # address, place in the file, size in the file
    heads = [struct.unpack_from('<IIQQQQIIQQ', b, shoff + i * shsize) for i in range(shnum)]

    def place(address):
        for a, off, size in loads:
            if a <= address < a + size:
                return address - a + off
        stop('%#x is not in the file' % address)

    symbols = {}
    for h in heads:
        if h[1] in (2, 11):                                                     # .symtab, .dynsym
            names = heads[h[6]][4]
            for i in range(h[5] // 24):
                name, _, _, shndx, value, size = struct.unpack_from('<IBBHQQ', b, h[4] + 24 * i)
                if shndx:
                    symbols[bytes(b[names + name:b.index(b'\0', names + name)])] = (value, size)
    try:
        (main, length), (flag, _) = symbols[b'main'], symbols[b'auth_required']
        socket = symbols[b'_Z24adbd_cloexec_auth_socketv'][0]
    except KeyError as e:
        stop('no symbol %s' % e)
    if b[place(flag)] != 1:
        stop('auth_required does not begin as true')
    page, called, found = {}, None, []
    for pc in range(main, main + length, 4):
        i, = struct.unpack_from('<I', b, place(pc))
        if i >> 26 == 0x25:                                                     # bl
            if (((i & 0x3ffffff) ^ 0x2000000) - 0x2000000) * 4 + pc == socket:
                called = pc
        elif i & 0x9f000000 == 0x90000000:                                      # adrp
            n = (i >> 5 & 0x7ffff) << 2 | i >> 29 & 3
            page[i & 31] = (pc & ~0xfff) + ((n ^ 0x100000) - 0x100000) * 4096
        elif i & 0xffc0001f == 0x3900001f:                                      # strb wzr, [xN, #n]
            if page.get(i >> 5 & 31, 0) + (i >> 10 & 0xfff) == flag and called is not None and pc - called <= 32:
                found.append(pc)
    if called is None:
        stop('adbd_cloexec_auth_socket() is not called')
    if not found:
        stop('it asks by itself')
    if len(found) != 1:
        stop('%d such instructions' % len(found))
    struct.pack_into('<I', b, place(found[0]), NOP)
    return bytes(b)


def main():
    with open(sys.argv[1], 'rb') as f:
        src = f.read() if f.read(4) == b'\x7fELF' and not f.seek(0) else None
    src = src or original(sys.argv[1])
    out = patch(src)
    with open(sys.argv[2], 'wb') as f:
        f.write(out)
    with open(sys.argv[2] + '.sha256', 'w', newline='\n') as f:
        f.write(hashlib.sha256(src).hexdigest() + '\n')
    print('patch_adbd: a computer is let in only when it is allowed on the screen (%d bytes of %d)' % (sum(x != y for x, y in zip(src, out)), len(src)))


if __name__ == '__main__':
    main()
