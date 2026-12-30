#!/usr/bin/env python3
"""Two corrections in /system/bin/init, the first program of Android, for the start from an update slot (phh's OTA).

The init of the installed system reads /metadata/phh/img, makes the new system in /data the root and starts the init of the new
system. Two things go wrong there:

1. Magisk 26 and older (in the boot partition of some F21 that were sold with a changed system) puts files of its own over
   "load" and "enforce" of selinuxfs and waits for the policy there. The new root is out of its sight, so the policy of the new
   system goes into Magisk's file and never into the kernel; the phone cannot start and asks to be erased. The init of the new
   system therefore takes these files away before it loads its policy, and also the init.rc of the old system that Magisk put
   over the new one.
2. A system that does not start was started again and again. Now /metadata/phh/img is renamed to /metadata/phh/tried before the
   new system is started: if it does not come up, the next start is that of the installed system. f25d.sh gives the name back
   once the new system runs.

The code goes into the empty rest of the last page of the program's code; two calls are led there. The length stays the same.
usage: patch_init.py IN OUT
"""
import struct
import sys


class InitError(Exception):
    pass


IMG, TRIED = b'/metadata/phh/img', b'/metadata/phh/tried'
OVER = (b'/sys/fs/selinux/load', b'/sys/fs/selinux/enforce', b'/system/etc/init/hw/init.rc')
UMOUNT2, SYNC, RENAMEAT2, MNT_DETACH = 39, 81, 276, 2


def u32(d, o):
    return struct.unpack_from('<I', d, o)[0]


def segments(d):
    """Code segment of the program, and where the next one starts."""
    if d[:6] != b'\x7fELF\x02\x01' or struct.unpack_from('<H', d, 18)[0] != 183:
        raise InitError('init is not a 64 bit ARM program')
    phoff, phnum = struct.unpack_from('<Q', d, 32)[0], struct.unpack_from('<H', d, 56)[0]
    code, starts = None, []
    for i in range(phnum):
        at = phoff + 56 * i
        kind, flags, off, va, _pa, filesz, memsz, _align = struct.unpack_from('<IIQQQQQQ', d, at)
        if kind != 1:
            continue
        starts.append(off)
        if off != va and flags & 1:
            raise InitError('the code of init is not at its own address')
        if flags & 1:
            if code or filesz != memsz:
                raise InitError('the code of init is not in one piece')
            code = (at, off, off + filesz)
    if not code:
        raise InitError('init has no code')
    return code, min([s for s in starts if s >= code[2]] or [len(d)])


def refs(d, code, text):
    """Places where the address of `text` is put into x0 (adrp + add)."""
    at = d.find(b'\0' + text + b'\0') + 1
    if not at or d.find(b'\0' + text + b'\0', at) >= 0:
        raise InitError('%s is not in init once' % text.decode())
    out = []
    for o in range(code[1], code[2] - 4, 4):
        w = u32(d, o)
        if w & 0x9f00001f != 0x90000000:                                    # adrp x0
            continue
        imm = ((w >> 5) & 0x7ffff) << 2 | (w >> 29) & 3
        page = (o & ~0xfff) + ((imm - (1 << 21) if imm & 1 << 20 else imm) << 12)
        if page == at & ~0xfff and u32(d, o + 4) == 0x91000000 | (at & 0xfff) << 10:       # add x0, x0, #
            out.append(o)
    return out


def call_after(d, at, most):
    """The first call after `at`: (its place, where it goes)."""
    for o in range(at, at + 4 * most, 4):
        w = u32(d, o)
        if w >> 26 == 0x25:
            imm = w & 0x3ffffff
            return o, o + 4 * (imm - (1 << 26) if imm & 1 << 25 else imm)
    raise InitError('no call after 0x%x' % at)


def branch(frm, to, link):
    d = (to - frm) >> 2
    if (to - frm) & 3 or not -(1 << 25) <= d < 1 << 25:
        raise InitError('a jump that is too long')
    return (0x25 if link else 5) << 26 | d & 0x3ffffff


def adr(reg, frm, to):
    d = to - frm
    if not -(1 << 20) <= d < 1 << 20:
        raise InitError('a text that is too far away')
    return 0x10000000 | (d & 3) << 29 | ((d >> 2) & 0x7ffff) << 5 | reg


def movz(reg, v):
    return 0xd2800000 | v << 5 | reg


SVC, RET = 0xd4000001, 0xd65f03c0
IN, OUT = 0xa9bf7bfd, 0xa8c17bfd                       # stp / ldp x29, x30


def code_for(base, getenv, setenv):
    """(bytes, address of what replaces getenv, address of what replaces setenv)"""
    def build(at_of):
        w, here = [], lambda: base + 4 * len(w)
        # is this already the new system? What Magisk left over the files of the kernel has to go before the policy is loaded
        first = here()
        w.append(IN)
        w.append(branch(here(), getenv, True))
        skip = len(w)
        w.append(0)
        w.append(0xa9bf7fe0)                           # stp x0, xzr, [sp, #-16]!
        for t in OVER:
            w.extend((adr(0, here(), at_of[t]), movz(1, MNT_DETACH), movz(8, UMOUNT2), SVC))
        w.append(0xa8c17fe0)                           # ldp x0, xzr, [sp], #16
        w[skip] = 0xb4000000 | (len(w) - skip) << 5    # cbz x0, to the end
        w.extend((OUT, RET))
        # the old system, about to start the new one: only this once
        second = here()
        w.append(0xa9bf07e0)                           # stp x0, x1, [sp, #-16]!
        w.append(0xa9bf7fe2)                           # stp x2, xzr, [sp, #-16]!
        w.append(0x92800c60)                           # mov x0, #-100   (AT_FDCWD)
        w.append(adr(1, here(), at_of[IMG]))
        w.append(0x92800c62)                           # mov x2, #-100
        w.append(adr(3, here(), at_of[TRIED]))
        w.extend((movz(4, 0), movz(8, RENAMEAT2), SVC, movz(8, SYNC), SVC))
        w.append(0xa8c17fe2)                           # ldp x2, xzr, [sp], #16
        w.append(0xa8c107e0)                           # ldp x0, x1, [sp], #16
        w.append(branch(here(), setenv, False))
        return w, first, second
    texts = OVER + (IMG, TRIED)
    size = 4 * len(build(dict.fromkeys(texts, base))[0])
    at_of, blob = {}, b''
    for t in texts:
        at_of[t] = base + size + len(blob)
        blob += t + b'\0'
    w, first, second = build(at_of)
    return struct.pack('<%dI' % len(w), *w) + blob, first, second


def patched(d):
    code, following = segments(d)
    # both places are in one function: getenv("PHH_OTA"), and setenv("PHH_STEP4") when /metadata/phh/img has been read
    a, b = refs(d, code, b'PHH_OTA'), refs(d, code, b'PHH_STEP4')
    if len(a) != 1 or len(b) != 1 or not 0 < b[0] - a[0] < 1024:
        raise InitError('the start from an update slot looks different (%s, %s)' % (a, b))
    get, getenv = call_after(d, a[0] + 8, 1)
    if u32(d, get + 4) & 0xff00001f != 0xb5000000:                          # cbnz x0
        raise InitError('the question for PHH_OTA looks different')
    put, setenv = call_after(d, b[0] + 8, 4)
    if call_after(d, refs(d, code, b'PHH_STEP2')[0] + 8, 3)[1] != setenv:
        raise InitError('what follows PHH_STEP4 is not setenv')
    base = (code[2] + 15) & ~15
    blob, first, second = code_for(base, getenv, setenv)
    end = base + len(blob)
    if end > following or (end - 1) & ~0xfff != (code[2] - 1) & ~0xfff:
        raise InitError('no room in the last page of the code')
    if any(d[code[2]:end]):
        raise InitError('the end of the code is not empty')
    out = bytearray(d)
    out[base:end] = blob
    struct.pack_into('<I', out, get, branch(get, first, True))
    struct.pack_into('<I', out, put, branch(put, second, True))
    struct.pack_into('<QQ', out, code[0] + 32, end - code[1], end - code[1])
    return bytes(out)


def is_patched(d):
    return b'\0' + TRIED + b'\0' in d


if __name__ == '__main__':
    with open(sys.argv[1], 'rb') as f:
        new = patched(f.read())
    with open(sys.argv[2], 'wb') as f:
        f.write(new)
    print('init: starts a new system once, and without what an old Magisk left')
