"""flasher/phone on a real Android, as adb's shell: what is put into a phone, saved from it and put into an empty one is the same.
usage: phone.py back.jar"""
import base64, json, os, subprocess, sys, tempfile, time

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
    r = sh('CLASSPATH=%s/back.jar app_process / org.f25.back.Back %s' % (T, ' '.join(a)))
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
    time.sleep(6)


d = tempfile.mkdtemp()
adb('unroot'); time.sleep(3); adb('wait-for-device')
print('Android', sh('getprop ro.build.version.release').strip(), sh('id').strip())
check('as the shell', 'uid=2000' in sh('id'), sh('id'))
sh('mkdir -p ' + T); print(adb('push', sys.argv[1], T + '/back.jar').strip().split('\n')[-1])
sh('appops set com.android.shell WRITE_SMS allow')
check('an empty phone', numbers() == {'contacts': '0', 'google': '0', 'sms': '0', 'calls': '0'}, numbers())
made = {'contacts': list(people(400)), 'sms': list(letters(1200)), 'calls': list(calls(300))}
first = {}
for k, rows in made.items():
    f = d + '/' + k
    with open(f, 'w', encoding='utf8', newline='\n') as o:
        o.writelines(json.dumps(r, ensure_ascii=False) + '\n' for r in rows)
    adb('push', f, T + '/' + k)
    r = back('put', k, T + '/' + k)
    check('all %s are put' % k, 'ok %d' % len(rows) in r, r)
    r = back('save', k, T + '/' + k + '.out')
    check('and all are saved', 'ok %d' % len(rows) in r, r)
    adb('pull', T + '/' + k + '.out', f + '.out')
    got = sorted(simple(k, l) for l in open(f + '.out', encoding='utf8')) if os.path.exists(f + '.out') else []
    want = sorted(simple(k, json.dumps(r)) for r in rows)
    check('they are the same', got == want, [x for x in zip(got, want) if x[0] != x[1]][:2])
    first[k] = got
check('the numbers', numbers() == {'contacts': '400', 'google': '0', 'sms': '1200', 'calls': '300'}, numbers())
# a second time, after the cable was pulled in the middle: nothing twice
for k in made:
    r = back('put', k, T + '/' + k + '.out')
    check('%s are not put twice' % k, 'ok %d' % len(made[k]) in r, r)
check('the numbers are the same', numbers() == {'contacts': '400', 'google': '0', 'sms': '1200', 'calls': '300'}, numbers())
# into an empty phone
empty()
sh('appops set com.android.shell WRITE_SMS allow')
print('emptied:', numbers())
for k in made:
    r = back('put', k, T + '/' + k + '.out'); back('save', k, T + '/' + k + '.2'); adb('pull', T + '/' + k + '.2', d + '/' + k + '.2')
    got = sorted(simple(k, l) for l in open(d + '/' + k + '.2', encoding='utf8')) if os.path.exists(d + '/' + k + '.2') else []
    check('the same %s in a new phone' % k, got == first[k], [x for x in zip(got, first[k]) if x[0] != x[1]][:2])
photo = [r for l in open(d + '/contacts.2', encoding='utf8') for r in json.loads(l)['rows'] if r['mimetype'].endswith('/photo')]
check('with their pictures', len(photo) == len(range(0, 400, 7)) and all(len(r['blob15']) > 50 for r in photo), len(photo))
# people of an account are counted apart
sh("content insert --uri content://com.android.contacts/raw_contacts --bind account_type:s:com.google --bind account_name:s:x@example.com")
sh("content insert --uri content://com.android.contacts/raw_contacts --bind account_type:s:com.whatsapp --bind account_name:s:WhatsApp")
n = numbers(); check('those of an account are counted apart, and the copies of apps not at all', n.get('google') == '1' and n.get('contacts') == '400', n)
sh('appops set com.android.shell WRITE_SMS default; rm -rf ' + T)
print(bad, 'failed'); sys.exit(1 if bad else 0)
