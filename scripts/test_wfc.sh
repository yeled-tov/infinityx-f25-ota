#!/bin/bash
# Calls over Wi-Fi: what f25wfc (f25/keys/f25wfc.c) tells MediaTek's program after the files of attempts it finds.
# Runs on the computer that builds: the door is a socket of this test, the numbers are made up.
set -e
cd "$(dirname "$0")/.."
D=$(mktemp -d); trap 'rm -rf "${D:?}"' EXIT
gcc -O1 -Wall -Wextra -Wno-unused-result -Wno-format-truncation -o "$D/f25wfc" f25/keys/f25wfc.c
timeout 60 python3 - "$D" <<'P'
import atexit, os, socket, subprocess, sys, threading, time
D = sys.argv[1]
got = []

def serve(door):
    s = socket.socket(socket.AF_UNIX); s.bind('\0' + door); s.listen(5)
    def run():
        while True:
            c, _ = s.accept(); m = c.recv(200); c.close()
            assert m.endswith(b'"\0'), m
            got.append(m[:-1].decode())
    threading.Thread(target=run, daemon=True).start()

def conf(d, line, number, mnc, asks):
    t = '%s/%d.new' % (D, number)
    open(t, 'w').write('''
conn pdn_%d_%d
    keepalivedelay=20
    leftid=0999990123456789@nai.epc.mnc%03d.mcc425.3gppnetwork.org
    rightauth=%s
    rightsendcert=%s
    rightidr_apn=ims
''' % (line, number, mnc, *(('pubkey', 'always') if asks else ('never', 'never'))))
    os.rename(t, '%s/pdn_%d_%d.conf' % (d, line, number))

def is_(what, want):
    time.sleep(.4)
    assert got == want, 'test_wfc: %s: got %s, expected %s' % (what, got, want)
    got.clear()

def start(name, phone):
    d = '%s/%s' % (D, name); door = 'f25wfc-test-%d-%s' % (os.getpid(), name)
    p = subprocess.Popen([D + '/f25wfc', d, door, phone], stdout=subprocess.DEVNULL)
    atexit.register(p.kill)
    return d, door, p

OFF, ON = 'woemset=%d,"cert_used","0"', 'woemset=%d,"cert_used","1"'

# the F25, two lines; its folder is there from the start
os.mkdir(D + '/a'); d, door, p = start('a', 'f25'); serve(door); time.sleep(.3)
conf(d, 1, 1, 3, True);  is_('Pelephone on the second line', [OFF % 1])
conf(d, 1, 2, 3, False); is_('its next attempt', [])
conf(d, 0, 3, 2, True);  is_('another operator on the first line', [])
conf(d, 0, 4, 2, True);  is_('again', [])
conf(d, 1, 5, 3, True);  is_('the modem has set the second line anew', [OFF % 1])
open(d + '/pdn_x.conf', 'w').close(); open(d + '/other', 'w').write('leftid=.mnc003.mcc425'); is_('other files', [])
open(d + '/pdn_9_1.conf', 'w').write('leftid=1@nai.epc.mnc003.mcc425.x\nrightsendcert=always\n'); is_('a line that cannot be', [])
conf(d, 0, 6, 2, True);  is_('three attempts in a row that are refused', [OFF % 0])
for n in (7, 8): conf(d, 0, n, 2, False); is_('without the question', [])
conf(d, 0, 9, 2, False); is_('it did not help', [ON % 0])
for n in range(10, 15): conf(d, 0, n, 2, True)
is_('not tried again at once', [])
conf(d, 1, 15, 8, False); is_('another SIM in the second line', [ON % 1])
p.kill()

# the F21: the folder comes later, the door even later, and both things that it needs are done at every attempt
KEEP = 'woemset=0,"wdrv_keep_alive","0"'
d, door, p = start('b', 'f21'); time.sleep(.5); os.mkdir(d); time.sleep(5)
conf(d, 0, 1, 3, True); is_('nobody at the door', [])
serve(door)
conf(d, 0, 2, 3, True);  is_('Pelephone on the F21', [OFF % 0, KEEP])
conf(d, 0, 3, 3, False); is_('its next attempt', [KEEP])
conf(d, 0, 4, 1, False); is_('another SIM', [ON % 0, KEEP])
p.kill()
P
echo "test_wfc: ok"
