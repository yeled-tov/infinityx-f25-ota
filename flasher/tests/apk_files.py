"""Makes small apps for the tests: apk_files.py OUT_DIR. Only what the program reads of one: its manifest and the texts of its name."""
import os, struct, sys, zipfile

out = sys.argv[1]
os.makedirs(out, exist_ok=True)


def chunk(kind, head, body):
    return struct.pack('<HHI', kind, 8 + len(head), 8 + len(head) + len(body)) + head + body


def pool(words, utf8):
    data, at = b'', []
    for w in words:
        at.append(len(data))
        if utf8:
            data += bytes([len(w), len(w.encode())]) + w.encode() + b'\0'
        else:
            data += struct.pack('<H', len(w)) + w.encode('utf-16le') + b'\0\0'
    data += bytes(-len(data) % 4)
    start = 28 + 4 * len(words)
    return chunk(1, struct.pack('<IIIII', len(words), 0, 0x100 if utf8 else 0, start, 0), struct.pack('<%dI' % len(words), *at) + data)


NONE = 0xFFFFFFFF


def manifest(package, version, label=None, title=None, split=None, utf8=False, says=()):
    """label: a number of a text in resources.arsc. title: the text itself"""
    words = ['versionName', 'label', 'package', 'split', 'manifest', 'application', package, version, split or '', title or ''] + list(says)

    def tag(name, attrs):
        body = struct.pack('<IIHHHHHH', NONE, name, 20, 20, len(attrs), 0, 0, 0)
        for n, kind, data in attrs:
            body += struct.pack('<IIIHBBI', NONE, n, data if kind == 3 else NONE, 8, 0, kind, data)
        return chunk(0x102, struct.pack('<II', 1, NONE), body)
    top = [(2, 3, 6), (0, 3, 7)] + ([(3, 3, 8)] if split else [])
    app = [(1, 1, label)] if label else [(1, 3, 9)] if title else []
    return chunk(3, b'', pool(words, utf8) + chunk(0x180, b'', struct.pack('<II', 0x0101021C, 0x01010001)) + tag(4, top) + tag(5, app))


def resources(names, sparse=False):
    """names: language -> text, or a number of another text; the name is 0x7f020001"""
    texts = [t for t in names.values() if isinstance(t, str)]
    types = b''
    for lang, t in names.items():
        config = struct.pack('<I', 32) + bytes(4) + lang.encode().ljust(2, b'\0') + bytes(22)
        value = struct.pack('<HBBI', 8, 0, 3, texts.index(t)) if isinstance(t, str) else struct.pack('<HBBI', 8, 0, 1, t)
        entry = struct.pack('<HHI', 8, 0, 0) + value
        index = struct.pack('<HH', 1, 0) if sparse else struct.pack('<II', NONE, 0)
        head = struct.pack('<BBHII', 2, 1 if sparse else 0, 0, 1 if sparse else 2, 20 + len(config) + len(index)) + config
        types += chunk(0x201, head, index + entry)
    package = chunk(0x200, struct.pack('<I', 0x7F) + 'x'.encode('utf-16le').ljust(256, b'\0') + bytes(20), types)
    return chunk(2, struct.pack('<I', 1), pool(texts, True) + package)


def apk(name, m, r=None, more=0):
    with zipfile.ZipFile(out + '/' + name, 'w') as z:
        z.writestr('AndroidManifest.xml', m, zipfile.ZIP_DEFLATED)
        if r:
            z.writestr('resources.arsc', r)
        z.writestr('classes.dex', b'dex' * more)


NAME = 0x7F020001
apk('luach.apk', manifest('org.example.luach', '9.1', NAME), resources({'': 'Calendar', 'fr': 'Calendrier', 'iw': 'לוח שנה'}), 90000)
apk('luach-arm64.apk', manifest('org.example.luach', '9.1', split='config.arm64_v8a', utf8=True), None, 7)
apk('notes.apk', manifest('org.example.notes', '4', NAME, utf8=True), resources({'': 'Notes', 'fr': 'Notes (fr)'}, sparse=True), 511)
apk('siddur.apk', manifest('org.example.siddur', '3.1.11', title='סידור'))
apk('shop.apk', manifest('com.shapsplus.kmarket', '7.9', title='KosherPlay'), None, 300)
apk('shop-new.apk', manifest('com.shapsplus.kmarket', '8.0', title='KosherPlay'), None, 301)
apk('no-name.apk', manifest('org.example.bare', '1'))
# a player, as sites give it: one file with its parts in it, and with those for other phones
apk('p-base.apk', manifest('org.example.player', '1.14', title='Player', says=['android.intent.category.APP_MUSIC']), None, 900)
apk('p-arm64.apk', manifest('org.example.player', '1.14', split='config.arm64_v8a'), None, 5)
with zipfile.ZipFile(out + '/player.apk_', 'w') as z:
    for name, f in (('base.apk', 'p-base'), ('split_config.arm64_v8a.apk', 'p-arm64'), ('split_config.armeabi_v7a.apk', 'p-arm64'), ('split_config.x86.apk', 'p-arm64')):
        z.write(out + '/' + f + '.apk', name)
    z.writestr('icon.png', b'x'); z.writestr('apk+.json', '{}')
# one that is too big for the newer F21
import random
with zipfile.ZipFile(out + '/office.apk', 'w') as z:
    z.writestr('AndroidManifest.xml', manifest('org.example.office', '1', title='Office')); z.writestr('big.bin', random.Random(1).randbytes(3 << 20))
open(out + '/not-an-app.apk', 'wb').write(b'PK\3\4 this is no app at all')
with zipfile.ZipFile(out + '/zip.apk', 'w') as z:
    z.writestr('readme.txt', 'hello')
