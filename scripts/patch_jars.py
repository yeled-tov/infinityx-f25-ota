#!/usr/bin/env python3
"""Faults of this system's own code; both phones have them.

framework.jar - minutes of a busy processor after every start. The makers keep a list of 266 settings of their own
(global_device_configs_override) that Google's services may not change, and got its code (DeviceConfigUtils) wrong twice:
  - setDefaultProperties(namespace) is there to write the settings of that namespace again, but compares the two names as
    objects, not as texts, so it writes all 266, whatever namespace was changed
  - shouldDenyDeviceConfigControl, which every single one of these goes through, reads and takes apart the whole list once
    more, and by the same mistake never finds anything
Google's services change hundreds of namespaces after a start: five minutes of the F21's processor, each time. Now only the
settings of the namespace itself are written, and the question that is always answered "no" is answered at once.

framework.jar - every text on every screen asks which font is chosen (FontController), and finds the answer by the name of a
resource, which means reading through the names of all the system's resources: most of the time in which a screen is put
together. Now it asks by the number that this name has.

framework.jar - the keyboard over the dialer. Google's keyboard comes up by itself when a key of the phone's own keypad is pressed
in any field of text. In the dialer it covers the keypad and the green button on the screen. A digit that is pressed in a field for
telephone numbers goes to the app alone now, the keyboard is not asked about it; a touch on such a field, in the contacts for
example, still brings it. (Only to refuse its wish to come up is not enough: it goes on waiting for that, and swallows all keys.)

services.jar - the Play Store closes by itself. The Play Integrity part tells the store (only the store) that this is Android
12, and there an app did not have to say whether other apps may reach a receiver of its own; the store does not say it then, and
the system, which is Android 17, throws the app out for that. Now such a receiver is registered, and closed to other apps, which
is the safe one of the two answers.

services.jar - a new phone on the cable. Before the first questions are answered, Google's setup turns on adb for the trade-in
machines of shops, and through it a computer may skip the questions and get a full adb until the next start (which then empties
the phone). A phone that waits for its edition, or that was reset and gets its blocks back, must not have such a door.

Only a few instructions change, in place, so the files keep their size and everything in them its position.

usage: patch_jars.py SYSTEM.img OUTDIR       writes framework.jar, services.jar and services.jar.prof there, those that changed
exit 0; what does not look as expected is left as it is, with a warning"""
import hashlib
import io
import os
import struct
import sys
import zipfile
import zlib

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'patch'))


class Unknown(Exception):
    pass


def uleb(d, p):
    r = s = 0
    while True:
        b = d[p]; p += 1
        r |= (b & 0x7f) << s; s += 7
        if not b & 0x80:
            return r, p


class Dex:
    def __init__(self, data):
        self.d = d = bytearray(data)
        self.nstr, self.ostr, self.ntyp, self.otyp, _, _, _, _, self.nmet, self.omet, self.ncls, self.ocls = struct.unpack_from('<12I', d, 0x38)
        self.data = d

    def s(self, i):
        _, p = uleb(self.d, struct.unpack_from('<I', self.d, self.ostr + 4 * i)[0])
        return bytes(self.d[p:self.d.index(0, p)]).decode('utf-8', 'replace')

    def t(self, i):
        return self.s(struct.unpack_from('<I', self.d, self.otyp + 4 * i)[0])

    def m(self, i):
        c, _, n = struct.unpack_from('<HHI', self.d, self.omet + 8 * i)
        return self.t(c) + '->' + self.s(n)

    def field(self, cls, name):
        n, o = struct.unpack_from('<II', self.d, 0x50)
        for i in range(n):
            c, _, s = struct.unpack_from('<HHI', self.d, o + 8 * i)
            if self.s(s) == name and self.t(c) == cls:
                return i
        return None

    def method(self, name):
        """(place of its instructions, how many units); None if this file does not have it, or has several"""
        found = self.methods(name)
        return found[0] if len(found) == 1 else None

    def methods(self, name):
        d, cls, found = self.d, name.split('->')[0], []
        for c in range(self.ncls):
            at = self.ocls + 32 * c
            if self.t(struct.unpack_from('<I', d, at)[0]) != cls:
                continue
            p, = struct.unpack_from('<I', d, at + 24)
            if not p:
                return []
            count = []
            for _ in range(4):
                n, p = uleb(d, p); count.append(n)
            for _ in range(2 * (count[0] + count[1])):
                _, p = uleb(d, p)
            for n in count[2:]:
                i = 0
                for _ in range(n):
                    k, p = uleb(d, p); i += k
                    _, p = uleb(d, p)
                    code, p = uleb(d, p)
                    if code and self.m(i) == name:
                        found.append((code + 16, struct.unpack_from('<I', d, code + 12)[0]))
        return found

    def find_method(self, name):
        n = [i for i in range(self.nmet) if self.m(i) == name]
        return n[0] if n else None

    def units(self, where):
        return list(struct.unpack_from('<%dH' % where[1], self.d, where[0]))

    def write(self, where, at, units):
        struct.pack_into('<%dH' % len(units), self.d, where[0] + 2 * at, *units)

    def done(self):
        self.d[12:32] = hashlib.sha1(self.d[32:]).digest()
        struct.pack_into('<I', self.d, 8, zlib.adler32(bytes(self.d[12:])) & 0xffffffff)
        return bytes(self.d)


FONT = 'config_bodyFontFamily'
UTILS = 'Lcom/android/internal/util/infinity/DeviceConfigUtils;'


def deny(x):
    """shouldDenyDeviceConfigControl(a, b): return false"""
    w = x.method(UTILS + '->shouldDenyDeviceConfigControl')
    if not w:
        return False
    u = x.units(w)
    # its last word is "return v2", and v2 = 0 is set before the loop: "no". In the loop two names are compared with "if-ne"
    if u[0] != 0x0071 or u[-1] != 0x020f or 0x0212 not in u or sum(a & 0xff == 0x33 for a in u) < 2:
        raise Unknown('shouldDenyDeviceConfigControl')
    x.write(w, 0, [0x0012, 0x000f] + [0] * (len(u) - 3))        # const/4 v0, 0; return v0
    return True


def defaults(x):
    """setDefaultProperties(namespace, name): leave out the settings of another namespace"""
    w = x.method(UTILS + '->setDefaultProperties')
    if not w:
        return False
    u = x.units(w)
    # if-eqz ns,+5; if-ne ns,X,+3; goto NEXT; if-eqz name,+5; if-ne name,Y,+3; goto NEXT     (name: always null, in both callers)
    hits = [i for i in range(len(u) - 10) if u[i] & 0xff == 0x38 and u[i + 1] == 5 and u[i + 2] & 0xff == 0x33 and u[i + 3] == 3
            and u[i + 4] & 0xff == 0x28 and u[i + 5] & 0xff == 0x38 and u[i + 6] == 5 and u[i + 7] & 0xff == 0x33 and u[i + 8] == 3
            and u[i + 9] & 0xff == 0x28]
    if len(hits) != 1:
        raise Unknown('setDefaultProperties')
    i = hits[0]
    ns, other = u[i + 2] >> 8 & 15, u[i + 2] >> 12
    if u[i] >> 8 != ns:
        raise Unknown('setDefaultProperties: registers')
    nxt = i + 4 + struct.unpack('b', bytes([u[i + 4] >> 8]))[0]
    # the register that is written right after (the length of the array) is free until then
    if u[i + 11] & 0xff != 0x21:
        raise Unknown('setDefaultProperties: what follows')
    free = u[i + 11] >> 8 & 15
    eq = next((k for k in (x.find_method('Ljava/lang/String;->equals'), x.find_method('Ljava/lang/Object;->equals')) if k is not None), None)
    if eq is None or free in (ns, other):
        raise Unknown('setDefaultProperties: equals')
    x.write(w, i, [0x38 | ns << 8, 10,                          # if-eqz ns, on
                   0x206e, eq, other | ns << 4,                 # invoke-virtual {other, ns}, equals
                   0x0a | free << 8,                            # move-result free
                   0x38 | free << 8, (nxt - i - 6) & 0xffff,    # if-eqz free, next
                   0, 0])
    return True


def font(number):
    """FontController.getCurrentFont: the resource by its number"""
    def change(x):
        w = x.method('Lcom/android/internal/util/android/FontController;->getCurrentFont')
        if not w:
            return False
        u = x.units(w)
        # const-string name; const-string/jumbo "string"; const-string "android"; invoke-virtual getIdentifier; move-result
        hits = [i for i in range(len(u) - 11) if u[i] & 0xff == 0x1a and x.s(u[i + 1]) == FONT and u[i + 2] & 0xff in (0x1a, 0x1b)]
        if len(hits) != 1:
            raise Unknown('getCurrentFont')
        i = hits[0]
        k = i + (4 if u[i + 2] & 0xff == 0x1a else 5)
        k += 2 if u[k] & 0xff == 0x1a else 3
        if u[k] & 0xff != 0x6e or x.m(u[k + 1]) != 'Landroid/content/res/Resources;->getIdentifier' or u[k + 3] & 0xff != 0x0a:
            raise Unknown('getCurrentFont: getIdentifier')
        x.write(w, i, [0x14 | u[k + 3] & 0xff00, number & 0xffff, number >> 16] + [0] * (k + 1 - i))
        return True
    change.__name__ = 'font'
    return change


def keyboard(x):
    """InputMethodManager.dispatchInputEvent(event, ...): a key with a character on it, pressed in a field of a telephone number,
    is for the app alone"""
    manager = 'Landroid/view/inputmethod/InputMethodManager;'
    w = x.method(manager + '->dispatchInputEvent')
    if not w:
        return False
    u = x.units(w)
    printing = x.find_method('Landroid/view/KeyEvent;->isPrintingKey')
    field, kind = x.field(manager, 'mCurrentEditorInfo'), x.field('Landroid/view/inputmethod/EditorInfo;', 'inputType')
    # monitor-enter; if-eqz available,NO; if (event instanceof KeyEvent && the key is SYM) show the picker; 42: a line for the log
    # of developers, 21 units; 63: v0 = mCurBindState ...; 108: NO: monitor-exit; return 0     (v9 this, v10 event)
    if not (len(u) == 115 and u[7] == 0x0038 and u[8] == 101 and u[9] == 0xa020 and u[12] == 0x0038 and u[13] == 30
            and u[42] == 0x0071 and x.m(u[43]).endswith('Flags;->imetrackerProtolog') and u[46] == 0x0038 and u[47] == 17
            and x.m(u[61]).endswith('ProtoLog;->v') and u[63] == 0x9054 and u[108:111] == [0x011e, 0x0a12, 0x0a0f]
            and None not in (printing, field, kind)):
        raise Unknown('dispatchInputEvent')
    x.write(w, 13, [51])                                        # not a key: straight to 63
    x.write(w, 42, [0x0a1f, u[10],                              # check-cast event, KeyEvent
                    0x106e, printing, 0x000a, 0x000a,           # v0 = event.isPrintingKey()
                    0x0038, 15,                                 # if-eqz v0, 63
                    0x9054, field,                              # v0 = this.mCurrentEditorInfo
                    0x0038, 11,                                 # if-eqz v0, 63
                    0x0052, kind,                               # v0 = v0.inputType
                    0x00dd, 0x0f00,                             # v0 &= TYPE_MASK_CLASS
                    0x3312,                                     # v3 = TYPE_CLASS_PHONE
                    0x3032, 49,                                 # if-eq v0, v3, 108
                    0, 0])
    return True


def receiver(x):
    """a receiver that does not say who may reach it: not exported, instead of an exception"""
    w = x.method('Lcom/android/server/am/BroadcastController;->registerReceiverWithFeatureTraced')
    if not w:
        return False
    u, d = x.units(w), x.d
    text = [i for i in range(len(u) - 6) if u[i] & 0xff == 0x1a and x.s(u[i + 1]).startswith(': One of RECEIVER_EXPORTED or RECEIVER_NOT_EXPORTED')]
    if len(text) != 1:
        raise Unknown('registerReceiver')
    i = text[0]
    # before: if-eqz enforced,+11 (over this); if-eqz said,+3; goto +7   this: const-string; invoke-static (it throws); return
    # after:  if-nez enforced,+12; and-int; if-nez said; goto EXPORTED;  if-nez; and-int; if-nez; goto; -> "flags stay as they are"
    if not (u[i - 5] & 0xff == 0x38 and u[i - 4] == 11 and u[i - 3] & 0xff == 0x38 and u[i - 2] == 3 and u[i - 1] == 0x0728
            and u[i + 2] & 0xff == 0x71 and u[i + 5] & 0xff in (0x11, 0x27) and u[i + 6] & 0xff == 0x39 and u[i + 7] == 12
            and u[i + 6] >> 8 == u[i - 5] >> 8):
        raise Unknown('registerReceiver: what is around it')
    x.write(w, i, [0x29, 18, 0, 0, 0, 0])                                   # goto/16 to where "if-nez enforced" leads
    return True


def tradein(x):
    """TradeInModeService.startTradeInMode: do nothing"""
    w = x.method('Lcom/android/server/TradeInModeService;->startTradeInMode')
    if not w:
        return False
    u = x.units(w)
    # it says so in the log, sets persist.adb.tradeinmode, switches adb on
    if u[0] & 0xff != 0x1a or u[-1] != 0x000e or not any(
            u[i] & 0xff == 0x6e and x.m(u[i + 1]).endswith('TradeInModeService;->setAdbEnabled') for i in range(len(u) - 2)):
        raise Unknown('startTradeInMode')
    x.write(w, 0, [0x000e] + [0] * (len(u) - 2))                             # return-void
    return True


def resource(arsc, kind, name):
    """the number of a resource, and where its values are: [(kind of the value, place of the value)]"""
    d = arsc

    def pool(o):
        _, h, size, n, _, flags, start, _ = struct.unpack_from('<HHIIIIII', d, o)
        r = []
        for i in range(n):
            p = o + start + struct.unpack_from('<I', d, o + h + 4 * i)[0]
            if flags & 256:
                for _ in range(2):
                    k = d[p]; p += 1
                    if k & 128:
                        k = (k & 127) << 8 | d[p]; p += 1
                r.append(d[p:p + k])
            else:
                k, = struct.unpack_from('<H', d, p)
                r.append(d[p + 2:p + 2 + 2 * k].decode('utf-16le').encode())
        return r

    o = 12 + struct.unpack_from('<I', d, 16)[0]                 # the package comes after the texts
    head, size, package = struct.unpack_from('<2xHII', d, o)
    kinds, keys = (pool(o + struct.unpack_from('<I', d, o + k)[0]) for k in (268, 276))
    kind, name, found, places, q = kinds.index(kind.encode()) + 1, keys.index(name.encode()), set(), [], o + head
    while q < o + size:
        t, h, z = struct.unpack_from('<HHI', d, q)
        if t == 0x201 and d[q + 8] == kind:
            flags, n, start = struct.unpack_from('<xBxxII', d, q + 8)
            for i in range(n):
                index = i
                if flags & 1:
                    index, off = struct.unpack_from('<HH', d, q + h + 4 * i); off *= 4
                elif flags & 2:
                    off, = struct.unpack_from('<H', d, q + h + 2 * i); off = -1 if off == 0xffff else 4 * off
                else:
                    off, = struct.unpack_from('<i', d, q + h + 4 * i)
                if off < 0:
                    continue
                e = q + start + off
                flag, = struct.unpack_from('<H', d, e + 2)
                key = struct.unpack_from('<H', d, e)[0] if flag & 8 else struct.unpack_from('<I', d, e + 4)[0]
                if key == name:
                    found.add(package << 24 | kind << 16 | index)
                    places.append((flag >> 8, e + 4) if flag & 8 else (d[e + 11], e + 12) if not flag & 1 else (None, e))
        q += z
    if len(found) != 1:
        raise Unknown('the resource %s' % name)
    return found.pop(), places


def exchange(b, info, end, new):
    """a stored entry of the zip file in b (its directory's end is at `end`) gets other content of the same length"""
    h, crc = info.header_offset, zlib.crc32(new) & 0xffffffff
    at = h + 30 + sum(struct.unpack_from('<HH', b, h + 26))
    if info.compress_type or len(new) != info.file_size:
        raise Unknown(info.filename + ' is compressed')
    b[at:at + len(new)] = new
    if struct.unpack_from('<I', b, h + 14)[0] == info.CRC:
        struct.pack_into('<I', b, h + 14, crc)
    elif not struct.unpack_from('<H', b, h + 6)[0] & 8:         # else the sum stands behind the data
        raise Unknown(info.filename + ': its head')
    else:
        k = at + len(new)
        k += 4 if bytes(b[k:k + 4]) == b'PK\x07\x08' else 0
        assert struct.unpack_from('<I', b, k)[0] == info.CRC
        struct.pack_into('<I', b, k, crc)
    p, = struct.unpack_from('<I', b, end + 16)
    while bytes(b[p:p + 4]) == b'PK\x01\x02':
        n, e, c = struct.unpack_from('<HHH', b, p + 28)
        if struct.unpack_from('<I', b, p + 42)[0] == h:
            assert struct.unpack_from('<I', b, p + 16)[0] == info.CRC
            struct.pack_into('<I', b, p + 16, crc)
        p += 46 + n + e + c
    return crc


def replace(jar, changes):
    """(the jar with the same size, {name of a dex: (old crc, new crc)}); every change has to be found in one of its dex files"""
    b, z, crcs, open_ = bytearray(jar), zipfile.ZipFile(io.BytesIO(jar)), {}, list(changes)
    end = jar.rfind(b'PK\x05\x06')
    for info in z.infolist():
        if not info.filename.endswith('.dex') or not open_:
            continue
        x, did = Dex(z.read(info)), []
        for c in list(open_):
            if c(x):
                open_.remove(c); did.append(c)
        if not did:
            continue
        crc = exchange(b, info, end, x.done())
        crcs[info.filename] = (info.CRC, crc)
    if open_:
        raise Unknown(', '.join(c.__name__ for c in open_) + ' not found')
    out = bytes(b)
    assert zipfile.ZipFile(io.BytesIO(out)).testzip() is None and len(out) == len(jar)
    return out, crcs


def profile(prof, crcs):
    """a profile names the dex files by their sums; with another sum it would count for nothing, and the system server run uncompiled"""
    b = bytearray(prof)
    if b[:4] != b'pro\0':
        raise Unknown('the profile')
    for k in range(struct.unpack_from('<I', b, 8)[0]):
        kind, off, size, inflated = struct.unpack_from('<4I', b, 12 + 16 * k)
        if kind == 0 and not inflated:
            for old, new in crcs.values():
                p = bytes(b).find(struct.pack('<I', old), off, off + size)
                if p < 0:
                    raise Unknown('the profile: a sum')
                struct.pack_into('<I', b, p, new)
            return bytes(b)
    raise Unknown('the profile: its list')


def main():
    from ext4x import Ext4
    fs, out = Ext4(sys.argv[1]), sys.argv[2]
    os.makedirs(out, exist_ok=True)

    def get(p):
        return fs.data(fs.lookup('/system/framework/' + p))

    try:
        number = resource(zipfile.ZipFile(io.BytesIO(get('framework-res.apk'))).read('resources.arsc'), 'string', FONT)[0]
        fonts = (font(number),)
    except (Unknown, ValueError) as e:
        print('::warning::the number of %s: %s' % (FONT, e)); fonts = ()
    for jar, changes in (('framework.jar', (deny, defaults, keyboard) + fonts), ('services.jar', (receiver, tradein))):
        try:
            new, crcs = replace(get(jar), changes)
            files = {jar: new}
            try:
                old = get(jar + '.prof')
            except (KeyError, FileNotFoundError):
                old = None
            if old:
                files[jar + '.prof'] = profile(old, crcs)
        except Unknown as e:
            print('::warning::%s is not as expected (%s): left as it is' % (jar, e)); continue
        for n, data in files.items():
            with open(os.path.join(out, n), 'wb') as f:
                f.write(data)
        print('patch_jars: %s (%s) and %d more' % (jar, ', '.join(c.__name__ for c in changes), len(files) - 1))


if __name__ == '__main__':
    main()
