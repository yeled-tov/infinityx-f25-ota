"""Makes small .xz files of every kind for the reader of the program: xz_files.py OUT_DIR. files.txt says what must come out of each."""
import hashlib, lzma, os, random, struct, sys, zlib

out = sys.argv[1]
os.makedirs(out, exist_ok=True)
random.seed(5)
words = [bytes(random.choices(b'abcdefghijklmnopqrstuvwxyz\n ', k=random.randint(2, 9))) for _ in range(700)]
text = b' '.join(random.choices(words, k=150_000))
mixed = text + bytes(3_000_000) + random.randbytes(400_000) + text[:300_000]


def varint(n):
    b = b''
    while n > 127:
        b += bytes([n & 127 | 128]); n >>= 7
    return b + bytes([n])


def blocks(data, size, sizes=True):
    """as "xz -T0" writes it: many blocks, each with its sizes"""
    r = b'\xfd7zXZ\0' + b'\0\1' + struct.pack('<I', zlib.crc32(b'\0\1'))
    index = []
    for i in range(0, len(data), size):
        part = data[i:i + size]
        packed = lzma.compress(part, lzma.FORMAT_RAW, filters=[{'id': lzma.FILTER_LZMA2, 'preset': 6, 'dict_size': 1 << 23}])
        h = b'\xc0' + varint(len(packed)) + varint(len(part)) + b'\x21\x01\x16'
        n = (len(h) + 1 + 3) // 4 * 4
        h = bytes([(n + 4) // 4 - 1]) + h + bytes(n - len(h) - 1)
        h += struct.pack('<I', zlib.crc32(h))
        index.append((len(h) + len(packed) + 4, len(part)))
        r += h + packed + bytes(-len(packed) % 4) + struct.pack('<I', zlib.crc32(part))
    x = b'\0' + varint(len(index)) + b''.join(varint(a) + varint(b) for a, b in index)
    x += bytes(-len(x) % 4)
    x += struct.pack('<I', zlib.crc32(x))
    f = struct.pack('<I', len(x) // 4 - 1) + b'\0\1'
    return r + x + struct.pack('<I', zlib.crc32(f)) + f + b'YZ'


files = {}
for name, d in {'empty': b'', 'one': b'a', 'mixed': mixed, 'random': random.randbytes(300_000)}.items():
    files[name + '-6'] = (lzma.compress(d, preset=6), d)
    files[name + '-1'] = (lzma.compress(d, preset=1, check=lzma.CHECK_CRC32), d)
    files[name + '-p'] = (lzma.compress(d, lzma.FORMAT_XZ, lzma.CHECK_SHA256, filters=[{'id': lzma.FILTER_LZMA2, 'dict_size': 1 << 20, 'lc': 1, 'lp': 3, 'pb': 4}]), d)
files['blocks'] = (blocks(mixed, 700_001), mixed)
assert lzma.decompress(files['blocks'][0]) == mixed         # the file is right
good = files['blocks'][0]
files['cut'] = (good[:len(good) // 2], None)
files['broken'] = (good[:len(good) // 2] + bytes([good[len(good) // 2] ^ 9]) + good[len(good) // 2 + 1:], None)
with open(out + '/files.txt', 'w', newline='\n') as t:
    for n, (packed, d) in files.items():
        open('%s/%s.xz' % (out, n), 'wb').write(packed)
        t.write('%s.xz %s\n' % (n, hashlib.sha256(d).hexdigest() if d is not None else 'bad'))
