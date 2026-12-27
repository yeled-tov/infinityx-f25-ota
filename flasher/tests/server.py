"""The place where versions are published, for the tests: server.py WORK_DIR PORT. Makes WORK_DIR/www and serves it.
The first request for a large file is cut in the middle, as it happens; requests that go on from there are written to /log."""
import hashlib, http.server, lzma, os, random, struct, sys, threading, time

work, port = sys.argv[1], int(sys.argv[2])
www = work + '/www'
random.seed(3)


def image(n):
    """a file that looks like a system: an ext4 superblock, and something to unpack"""
    size = 6 << 20
    b = bytearray((random.randbytes(200_000) + bytes(300_000) + b'F25 %d ' % n * 60_000) * 8)[:size]
    b += bytes(size - len(b))
    b[1024:2048] = bytes(1024)
    struct.pack_into('<I', b, 1028, size // 4096); struct.pack_into('<I', b, 1048, 2); struct.pack_into('<H', b, 1080, 0xEF53)
    return bytes(b)


def put(name, data):
    os.makedirs(os.path.dirname(www + '/' + name), exist_ok=True)
    open(www + '/' + name, 'wb').write(data)


base = 'http://127.0.0.1:%d/' % port
for n, folder in ((22, '22'), (23, '23'), (24, 'bad'), (23, 'slow')):
    raw = image(n)
    packed = lzma.compress(raw, preset=1)
    info = ('back=%d\nupdate=%d\nversion=4.3\ndate=23.12.2026\nurl=%s%s/f25-%d.img.xz\nsize=%d\nsha256=%s\nimg_size=%d\nimg_sha256=%s\n'
            % (n > 22, n, base, folder, n, len(packed), hashlib.sha256(packed).hexdigest(), len(raw), hashlib.sha256(raw).hexdigest()))
    if folder == 'bad':
        packed = packed[:5000] + bytes([packed[5000] ^ 1]) + packed[5001:]
    put('%s/f25-%d.img.xz' % (folder, n), packed)
    put(folder + '/f25-update.txt', info.encode())
    if n == 23:                                                # the other phone has files of its own, and none in 22
        raw = image(121); packed = lzma.compress(raw, preset=1)
        put(folder + '/f21-23.img.xz', packed)
        put(folder + '/f21-update.txt', ('back=1\nupdate=23\nversion=4.3\ndate=24.12.2026\nurl=%s%s/f21-23.img.xz\nsize=%d\nsha256=%s\nimg_size=%d\nimg_sha256=%s\n'
            % (base, folder, len(packed), hashlib.sha256(packed).hexdigest(), len(raw), hashlib.sha256(raw).hexdigest())).encode())
put('23/f25-flasher.txt', b'version=9.1.0\nurl=%s23/F25-Setup.exe\nsha256=%s\nsize=10\n' % (base.encode(), b'0' * 64))
seen, log = set(), []


class H(http.server.BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(self, *a):
        pass

    def do_GET(self):
        if self.path == '/log':
            return self.give('\n'.join(log).encode())
        f = www + self.path
        if '..' in self.path or not os.path.isfile(f):
            self.send_response(404); self.send_header('Content-Length', '0'); self.end_headers(); return
        d = open(f, 'rb').read()
        r = self.headers.get('Range', '')
        log.append(self.path + ' ' + r)
        at = int(r[6:].split('-')[0]) if r.startswith('bytes=') else 0
        cut = self.path.endswith('.xz') and self.path not in seen and 'bad' not in self.path
        seen.add(self.path)
        self.send_response(206 if at else 200)
        if at:
            self.send_header('Content-Range', 'bytes %d-%d/%d' % (at, len(d) - 1, len(d)))
        self.send_header('Content-Length', str(len(d) - at)); self.end_headers()
        if cut:
            self.wfile.write(d[at:at + len(d) // 2]); self.wfile.flush(); self.close_connection = True; self.connection.close(); return
        if '/slow/' in self.path:
            for i in range(at, len(d), 1 << 16):
                self.wfile.write(d[i:i + (1 << 16)]); time.sleep(0.05)
        else:
            self.wfile.write(d[at:])

    def give(self, b):
        self.send_response(200); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)


http.server.ThreadingHTTPServer.allow_reuse_address = False
s = http.server.ThreadingHTTPServer(('127.0.0.1', port), H)
s.handle_error = lambda *a: None
threading.Timer(900, lambda: os._exit(0)).start()             # never forgotten
print('serving', flush=True)
s.serve_forever()
