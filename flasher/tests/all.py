"""All tests of the program at the same time: all.py OUT_DIR [SHOTS_DIR] [only...]"""
import os, shutil, subprocess, sys, tarfile, tempfile, time

out, shots = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2]) if len(sys.argv) > 2 else None
here = os.path.dirname(os.path.abspath(__file__))
names = sys.argv[3:] or ['files', 'flash', 'packs', 'cuts', 'back', 'back2', 'back3', 'back4', 'doctor', 'window', 'keep', 'state', 'repair', 'repair2', 'unlock', 'google']
runs = []
for i, name in enumerate(names):
    w = tempfile.mkdtemp(prefix='f25-' + name + '-'); port = 8460 + i
    shutil.copytree(out + '/fake', w + '/fake'); shutil.copy(out + '/Tests.exe', w)
    subprocess.run([sys.executable, here + '/xz_files.py', w + '/xz'], check=True)
    subprocess.run([sys.executable, here + '/apk_files.py', w + '/apk'], check=True)
    server = subprocess.Popen([sys.executable, here + '/server.py', w, str(port)], stdout=subprocess.PIPE)
    server.stdout.readline()                                   # it serves
    log = open(w + '/log.txt', 'wb')
    args = [w + '/Tests.exe', name, w, w + '/fake', 'http://127.0.0.1:%d/' % port] + ([shots] if name in ('window', 'keep', 'state', 'repair', 'repair2', 'unlock') and shots else [])
    runs.append((name, w, server, subprocess.Popen(args, stdout=log, stderr=subprocess.STDOUT), time.time()))
bad = 0
for name, w, server, p, began in runs:
    try:
        code = p.wait(420)
    except subprocess.TimeoutExpired:
        p.kill(); code = 'too long'
    server.kill()
    # what the phone will read, read by another program
    if name == 'files' and code == 0:
        with tarfile.open(w + '/apps.tar') as t:
            for m in t.getmembers():
                n = m.name.split('/')[0]
                if m.isfile() and n != 'f25apps' and t.extractfile(m).read() not in [open(w + '/apk/' + f, 'rb').read() for f in os.listdir(w + '/apk')]:
                    code = 'the tar holds something else: ' + m.name
    text = open(w + '/log.txt', encoding='utf8', errors='replace').read()
    sys.stdout.buffer.write(('=== %s: %s, %d s\n%s\n' % (name, code, time.time() - began, text)).encode('utf8')); sys.stdout.flush()
    if code == 0:
        shutil.rmtree(w, ignore_errors=True)
    else:
        bad += 1
        log = [os.path.join(d, f) for d, _, fs in os.walk(w + '/program/logs') for f in fs]
        for f in log[-1:]:
            sys.stdout.buffer.write(('--- the end of its log\n' + open(f, encoding='utf8').read()[-6000:] + '\n').encode('utf8'))
print(bad, 'of', len(runs), 'failed')
sys.exit(1 if bad else 0)
