"""flasher/phone on a real Android, as adb's shell: what is put into a phone, saved from it and put into an empty one is the same.
usage: phone.py back.apk (back.sh is taken from flasher/phone)"""
import base64, hashlib, io, json, os, random, subprocess, sys, tarfile, tempfile, time

T = '/data/local/tmp/f25back'
bad = 0


def adb(*a, seconds=240):
    r = subprocess.run(['adb', *a], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=seconds)
    return r.stdout.decode('utf8', 'replace').replace('\r', '')


def sh(c, **k):
    return adb('shell', c, **k)


def check(what, ok, more=''):
    global bad
    bad += not ok
    print(('ok   ' if ok else 'FAIL ') + what + ('' if ok else ': ' + str(more)[:1500]), flush=True)


def back(*a):
    t = time.time()
    r = sh('sh %s/back.sh %s' % (T, ' '.join(a)))
    print('     %s: %s (%.1f s)' % (' '.join(a), ' | '.join(x for x in r.split('\n') if x and not x.startswith('at '))[:900], time.time() - t), flush=True)
    return r


I = 'vnd.android.cursor.item/'
PNG = base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAoAAAAKCAIAAAACUFjqAAAAEklEQVR4nGP4z8CAB+GTG8HSALfKY52fTcuYAAAAAElFTkSuQmCC')


def people(n):
    for i in range(n):
        rows = [{'mimetype': I + 'name', 'data1': 'ישראל כהן %d' % i, 'data2': 'ישראל', 'data3': 'כהן %d' % i},
                {'mimetype': I + 'phone_v2', 'data1': '050-%07d' % i, 'data2': '2'}]
        if i % 3 == 0:
            rows += [{'mimetype': I + 'phone_v2', 'data1': '+97226%06d' % i, 'data2': '0', 'data3': 'חנות "הבית", קומה ב\' | ש'},
                     {'mimetype': I + 'email_v2', 'data1': 'someone%d@example.com' % i, 'data2': '1'}]
        if i % 5 == 0:
            rows += [{'mimetype': I + 'note', 'data1': 'שורה אחת\nושורה שנייה 😀'}, {'mimetype': I + 'organization', 'data1': 'חברה', 'data4': 'מנהל'},
                     {'mimetype': I + 'postal-address_v2', 'data1': 'הרצל 1, חיפה', 'data4': 'הרצל 1', 'data7': 'חיפה'},
                     {'mimetype': I + 'contact_event', 'data1': '1980-02-%02d' % (i % 28 + 1), 'data2': '3'}]
        if i % 7 == 0:
            rows += [{'mimetype': I + 'photo', 'blob15': base64.b64encode(PNG).decode()}]
        yield dict({'starred': 1} if i % 10 == 0 else {}, rows=rows)


def letters(n):
    for i in range(n):
        yield {'address': '+97250%07d' % (i % 40), 'date': str(1700000000000 + i * 60000), 'date_sent': str(1700000000000 + i * 60000 - 1000), 'read': '1', 'seen': '1',
               'type': str(1 + i % 2), 'body': 'הודעה %d\nעם "מרכאות", \'גרש\' ו־😀 ' % i + 'ארוכה ' * (i % 60)}


def calls(n):
    for i in range(n):
        yield {'number': '03%07d' % (i % 50), 'presentation': '1', 'type': str((1, 2, 3, 5)[i % 4]), 'date': str(1710000000000 + i * 90000), 'duration': str(i % 4 and i)}


def simple(kind, l):
    """a line as it can be compared: the phone adds numbers of its own to what it is given"""
    o = json.loads(l)
    if kind in ('contacts', 'google'):
        rows = []
        for r in o['rows']:
            k = r['mimetype'][len(I):]
            rows.append((k, None if k == 'photo' else r.get('data1'), r.get('data2') if k in ('phone_v2', 'email_v2') else None, r.get('data3') if k == 'phone_v2' else None))
        return json.dumps([o.get('starred', 0), sorted(rows, key=str)], ensure_ascii=False)
    return json.dumps([o.get(k) for k in (('address', 'date', 'date_sent', 'type', 'body', 'read') if kind == 'sms' else ('number', 'date', 'type', 'duration'))], ensure_ascii=False)


def numbers():
    r = back('look')
    return {l.split('=')[0]: l.split('=')[1] for l in r.split('\n') if '=' in l and not l.startswith('wrong')}


def empty():
    for p in ('com.android.providers.contacts', 'com.android.providers.telephony'):
        sh('pm clear ' + p)
    # the messages are not where "pm clear" looks
    sh('su 0 rm -f /data/user_de/0/com.android.providers.telephony/databases/mmssms.db /data/user_de/0/com.android.providers.telephony/databases/mmssms.db-journal'
       ' /data/user_de/0/com.android.providers.telephony/databases/mmssms.db-wal /data/user_de/0/com.android.providers.telephony/databases/mmssms.db-shm; su 0 kill $(pidof com.android.phone)')
    time.sleep(8)


d = tempfile.mkdtemp()
adb('unroot'); time.sleep(3); adb('wait-for-device')
print('Android', sh('getprop ro.build.version.release').strip(), sh('id').strip())
check('as the shell', 'uid=2000' in sh('id'), sh('id'))
sh('mkdir -p ' + T); print(adb('push', sys.argv[1], T + '/back.apk').strip().split('\n')[-1])
adb('push', os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'phone', 'back.sh'), T + '/back.sh')


def give(line, data):
    """adb is ready when it has sent everything, and the phone a moment later: it says so in a file"""
    sh('rm -f %s/rc' % T); subprocess.run(['adb', 'exec-in', line], input=data, timeout=120)
    for i in range(180):                                     # an emulator that has just started makes 20 files in a second
        rc = sh('cat %s/rc 2> /dev/null' % T).strip()
        if rc: return rc
        time.sleep(.5)
    print('     no end:', sh('ls -la %s; ps -ef | grep -E "tar|back.sh" | grep -v grep' % T))


def files():
    """pictures and documents: out as a tar, and back into an empty storage"""
    random.seed(5); made = {}
    long = 'תיקייה עם שם ארוך מאוד ' * 4
    for name, size in (('DCIM/Camera/IMG_1.jpg', 300000), ('DCIM/Camera/IMG 2 (1).jpg', 1), ('DCIM/Camera/ריק.jpg', 0), ('Pictures/a\'b $(x) `y` & ;.png', 5000), ('Pictures/-rf', 12),
                       ('Pictures/.hidden/x.jpg', 700), ('Movies/%s/%s/סרט.mp4' % (long, long), 9000000), ('Documents/מסמך "חשוב".pdf', 512), ('התיקייה שלי/קובץ.txt', 1024), ('Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db.crypt15', 4000)):
        made[name.replace('"', '”')] = random.randbytes(size)
    for i in range(300):
        made['DCIM/many/%03d.jpg' % i] = random.randbytes(2000)
    b = io.BytesIO()
    with tarfile.open(fileobj=b, mode='w', format=tarfile.GNU_FORMAT) as t:
        for n, c in made.items():
            i = tarfile.TarInfo(n); i.size = len(c); i.mtime = 1600000000; t.addfile(i, io.BytesIO(c))
    sh('rm -rf /sdcard/DCIM /sdcard/Pictures /sdcard/Movies /sdcard/Documents')
    print('     made with', give('cd /sdcard; trap "" HUP TERM PIPE; tar -xf -; echo $? > %s/rc' % T, b.getvalue()))
    sh('mkdir -p /sdcard/DCIM/.thumbnails && echo x > /sdcard/DCIM/.thumbnails/1.jpg')
    dirs = [x for x in sh('sh %s/back.sh dirs' % T).split('\n') if x]
    check('its folders', {'DCIM', 'Pictures', 'Movies', 'Documents', 'התיקייה שלי', 'Android/media/com.whatsapp'} <= set(dirs) and 'Android' not in dirs, dirs)
    kinds = {'pictures': ['DCIM', 'Pictures', 'Movies'], 'files': ['Documents', 'התיקייה שלי'], 'whatsapp': ['Android/media/com.whatsapp']}
    tars = {}

    def size(k):
        l = sh('sh %s/back.sh size %s' % (T, k)).split()
        return l[-1] == 'end' and (len(l) - 1, sum(map(int, l[:-1])))
    want = {k: [(n, c) for n, c in made.items() if n.startswith(tuple(x + '/' for x in f))] for k, f in kinds.items()}
    for k, f in kinds.items():
        open(d + '/l', 'w', encoding='utf8', newline='\n').write('\n'.join(f) + '\n'); adb('push', d + '/l', T + '/' + k + '.list')
        check('how much there is of ' + k, size(k) == (len(want[k]), sum(len(x[1]) for x in want[k])), size(k))
        t = time.time(); tars[k] = subprocess.run(['adb', 'exec-out', 'sh %s/back.sh save %s' % (T, k)], stdout=subprocess.PIPE, timeout=120).stdout
        with tarfile.open(fileobj=io.BytesIO(tars[k])) as x:
            got = {m.name: x.extractfile(m).read() for m in x.getmembers() if m.isfile()}
        check('all %s are in the tar (%d, %.1f s), it ended with %s' % (k, len(got), time.time() - t, sh('cat %s/rc' % T).strip()), got == dict(want[k]), (sorted(set(got) ^ set(dict(want[k])))[:5], len(tars[k])))
    sh('rm -rf /sdcard/DCIM /sdcard/Pictures /sdcard/Movies /sdcard/Documents "/sdcard/התיקייה שלי" /sdcard/Android/media/com.whatsapp')
    check('they are gone', size('pictures') == (0, 0) and size('whatsapp') == (0, 0), size('pictures'))
    for turn in ('', ' a second time'):                       # after the cable was pulled out
        for k in kinds:
            rc = give('sh %s/back.sh put %s' % (T, k), b'\xef\xbb\xbff25\n' + tars[k])      # the mark that some Windows puts in front
            check('%s are back%s, it ended with %s' % (k, turn, rc), rc == '0' and size(k) == (len(want[k]), sum(len(x[1]) for x in want[k])), size(k))
    again = subprocess.run(['adb', 'exec-out', 'sh %s/back.sh save pictures' % T], stdout=subprocess.PIPE, timeout=120).stdout
    with tarfile.open(fileobj=io.BytesIO(again)) as x:
        ms = [m for m in x.getmembers() if m.isfile()]
        check('and they are the same', {m.name: x.extractfile(m).read() for m in ms} == dict(want['pictures']))
        check('of the same day', {m.mtime for m in ms} == {1600000000}, {m.mtime for m in ms})
    print('    ', sh('content call --uri content://media --method scan_volume --arg external_primary 2>&1').strip()[:200])
    n = 0
    for i in range(20):
        n = sh('content query --uri content://media/external/images/media --projection _id').count('Row:')
        if n >= 303: break
        time.sleep(1)
    check('the gallery knows them', n >= 303, n)


check('an empty phone', numbers() == {'contacts': '0', 'google': '0', 'sms': '0', 'calls': '0'}, numbers())
files()
made = {'contacts': list(people(400)), 'sms': list(letters(1200)), 'calls': list(calls(300))}
first = {}
old = int(sh('getprop ro.build.version.sdk')) < 31
if old:
    made.pop('calls')
for k, rows in made.items():
    f = d + '/' + k
    with open(f, 'w', encoding='utf8', newline='\n') as o:
        o.writelines(json.dumps(r, ensure_ascii=False) + '\n' for r in rows)
    adb('push', f, T + '/' + k)
    r = back('put-rows', k)
    check('all %s are put' % k, 'ok %d' % len(rows) in r, r)
    r = back('save-rows', k)
    check('and all are saved', 'ok %d' % len(rows) in r, r)
    adb('pull', T + '/' + k, f + '.out')
    got = sorted(simple(k, l) for l in open(f + '.out', encoding='utf8')) if os.path.exists(f + '.out') else []
    want = sorted(simple(k, json.dumps(r)) for r in rows)
    check('they are the same', got == want, [x for x in zip(got, want) if x[0] != x[1]][:2])
    first[k] = got
C = '0' if old else '300'
check('the numbers', numbers() == {'contacts': '400', 'google': '0', 'sms': '1200', 'calls': C}, numbers())
if old:                                                        # a real call, so that there is something to read
    sh('am start -a android.intent.action.CALL -d tel:5551234'); time.sleep(6); sh('input keyevent KEYCODE_ENDCALL'); time.sleep(6)
    n = numbers(); r = back('save-rows', 'calls'); adb('pull', T + '/calls', d + '/calls')
    l = open(d + '/calls', encoding='utf8').read().strip().split('\n') if os.path.exists(d + '/calls') else []
    check('a call of Android 11', n.get('calls') == '1' and 'ok 1' in r and json.loads(l[0])['number'] == '5551234', (n, r))
    C = '1'
# a second time, after the cable was pulled in the middle: nothing twice
for k in made:
    r = back('put-rows', k)
    check('%s are not put twice' % k, 'ok %d' % len(made[k]) in r, r)
check('the numbers are the same', numbers() == {'contacts': '400', 'google': '0', 'sms': '1200', 'calls': C}, numbers())
# into an empty phone
empty()
print('emptied:', numbers())
for k in made:
    back('put-rows', k); back('save-rows', k); adb('pull', T + '/' + k, d + '/' + k + '.2')
    got = sorted(simple(k, l) for l in open(d + '/' + k + '.2', encoding='utf8')) if os.path.exists(d + '/' + k + '.2') else []
    check('the same %s in a new phone' % k, got == first[k], [x for x in zip(got, first[k]) if x[0] != x[1]][:2])
photo = [r for l in open(d + '/contacts.2', encoding='utf8') for r in json.loads(l)['rows'] if r['mimetype'].endswith('/photo')]
check('with their pictures', len(photo) == len(range(0, 400, 7)) and all(len(r['blob15']) > 50 for r in photo), len(photo))
# people of an account are counted apart
sh("content insert --uri content://com.android.contacts/raw_contacts --bind account_type:s:com.google --bind account_name:s:x@example.com")
sh("content insert --uri content://com.android.contacts/raw_contacts --bind account_type:s:com.whatsapp --bind account_name:s:WhatsApp")
n = numbers(); check('those of an account are counted apart, and the copies of apps not at all', n.get('google') == '1' and n.get('contacts') == '400', n)
check('nothing of it stays', 'org.f25' not in sh('pm list packages') and 'allow' not in sh('appops get com.android.shell WRITE_SMS'), sh('appops get com.android.shell WRITE_SMS'))
sh('rm -rf ' + T)
print(bad, 'failed'); sys.exit(1 if bad else 0)
