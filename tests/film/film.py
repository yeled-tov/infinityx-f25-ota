#!/usr/bin/env python3
"""Takes the pictures for the video about the phone, on an emulator that speaks Hebrew. Every picture NAME.png comes with
NAME.json, the texts on it and where they are, so that the video knows where a finger goes. usage: film.py OUT_DIR"""
import json
import math
import os
import re
import struct
import subprocess
import sys
import time
import wave

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
APP, DEMO = 'org.f25.settings', 'org.f25.demo'
FILES = '/data/user_de/0/org.f25.settings/files'
missing = []


def run(*a, timeout=90):
    try:
        return subprocess.run(['adb', *a], capture_output=True, timeout=timeout).stdout.decode('utf-8', 'replace')
    except subprocess.TimeoutExpired:
        return ''


def sh(c, timeout=90):
    return run('shell', c, timeout=timeout)


def nodes():
    x = ''
    for _ in range(3):
        x = sh('rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; cat /data/local/tmp/ui.xml 2> /dev/null')
        if '<node' in x:
            break
    out = []
    for m in re.finditer(r'<node [^>]*>', x):
        g = lambda k: (re.search(r' %s="([^"]*)"' % k, m.group(0)) or [0, ''])[1]
        b = [int(v) for v in re.findall(r'\d+', g('bounds'))]
        if len(b) == 4:
            out.append({'text': g('text') or g('content-desc'), 'class': g('class'), 'box': b, 'checked': g('checked') == 'true'})
    return out


def picture():
    return subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=90).stdout


def shot(name, texts=True):
    b = picture()
    open('%s/%s.png' % (OUT, name), 'wb').write(b)
    n = nodes() if texts else []
    json.dump(n, open('%s/%s.json' % (OUT, name), 'w', encoding='utf-8'), ensure_ascii=False, indent=0)
    print('picture', name, len(b), [x['text'] for x in n if x['text']][:6], flush=True)


def until(f, seconds):
    end = time.time() + seconds
    while time.time() < end:
        v = f()
        if v:
            return v
        time.sleep(0.7)
    return None


def find(text, exact=True):
    for x in nodes():
        if (x['text'] == text if exact else text in x['text']) and x['box'][3] - x['box'][1] > 8:
            return x['box']


def touch(b):
    sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
    time.sleep(1.2)


def tap(text, scrolls=6, exact=True, low=1800):
    for _ in range(scrolls + 1):
        b = find(text, exact)
        if b and b[3] < low:
            touch(b)
            return True
        if scrolls:
            sh('input swipe 640 1400 640 760 300')
        time.sleep(0.7)
    print('MISSING', text, [x['text'] for x in nodes() if x['text']][:20], flush=True)
    missing.append(text)
    return False


def reach(text, y=420):
    """scrolls until this title stands near the top"""
    for _ in range(30):
        b = find(text)
        if b and abs(b[1] - y) < 60:
            return True
        d = min(700, max(-700, b[1] - y)) if b else 700
        sh('input swipe 640 1300 640 %d 700' % (1300 - d))
        time.sleep(0.7)
    print('MISSING', text, flush=True)
    missing.append(text)
    return False


def size(h=1920):
    sh('wm size 1280x%d; wm density 480' % h)
    time.sleep(4)


def clean_bar():
    sh('settings put global sysui_demo_allowed 1')
    for c in ('enter', 'clock -e hhmm 1010', 'battery -e level 100 -e plugged false', 'network -e wifi show -e level 4',
              'network -e mobile show -e datatype lte -e level 4', 'notifications -e visible false', 'status -e volume hide'):
        sh('am broadcast -a com.android.systemui.demo -e command ' + c)
    time.sleep(1)


def demo(film=0):
    sh('am force-stop %s; am start -W -n %s/org.f25.settings.EditionActivity --ei film %d' % (DEMO, DEMO, film or 1))
    until(lambda: find('איזה טלפון זה יהיה?'), 20)
    time.sleep(1)


def codes(film=False):
    for i, code in enumerate(('246810', '246810', '135790')):
        f = [x['box'] for x in nodes() if x['class'].endswith('EditText')]
        if len(f) < 3:
            missing.append('three fields')
            return
        touch(f[i])
        sh('input text ' + code + '; input keyevent 111')
        time.sleep(0.8)
    if film:
        shot('codes-full')
    tap('המשך')
    until(lambda: find('בטוח?', False), 10)


def editions():
    demo()
    shot('choose')
    for kind, title in (('open', 'טלפון רגיל'), ('filter', 'מסונן עם פילטרפון'), ('media', 'כשר עם נגן ומצלמה'), ('kosher', 'כשר לגמרי')):
        demo(2600 if kind == 'filter' else 1)
        tap(title)
        if kind == 'open':
            shot('codes')
        codes(kind == 'open')
        shot(kind + '-sure')
        b = find('כן, להגדיר') or [0, 0, 2, 2]
        sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
        if kind == 'filter':
            last, n = b'', 0
            for _ in range(60):
                b = picture()
                if b != last:
                    open('%s/steps-%02d.png' % (OUT, n), 'wb').write(b)
                    n += 1
                last = b
                if n > 5 and n % 3 == 0 and find('כך הטלפון ייראה'):
                    break
        else:
            time.sleep(1)
            shot(kind + '-working', False)
        until(lambda: find('כך הטלפון ייראה'), 40)
        time.sleep(0.6)
        shot(kind + '-result')
    custom()


def custom():
    """the list of what can be blocked, whole: its beginning and its end on a long screen, put together"""
    import numpy as np
    from PIL import Image
    demo()
    tap('מותאם אישית')
    size(2880)
    joint = [0]

    def halves(name, tap_on=None):
        sh('for i in 1 2 3; do input swipe 640 700 640 2600 150; done'); time.sleep(1.8)
        n1 = nodes()
        for x in n1:
            if tap_on and x['text'] == tap_on and x['box'][3] < 2500:
                touch(x['box']); tap_on = None; n1 = nodes(); time.sleep(1); break
        open('a.png', 'wb').write(picture())
        sh('for i in 1 2 3; do input swipe 640 2300 640 400 150; done'); time.sleep(1.8)
        n2 = nodes()
        for x in n2:
            if tap_on and x['text'] == tap_on:
                touch(x['box']); tap_on = None; n2 = nodes(); time.sleep(1); break
        open('b.png', 'wb').write(picture())
        if tap_on:
            print('MISSING', tap_on); missing.append(tap_on)
        a, b = (np.asarray(Image.open(p).convert('RGB')).astype(np.int16) for p in ('a.png', 'b.png'))
        if not joint[0]:
            strip = a[2200:2600, 100:1200:7]
            joint[0] = min(range(200, 2100), key=lambda y: np.abs(b[y:y + 400, 100:1200:7] - strip).mean())
            print('the halves meet at', joint[0], np.abs(b[joint[0]:joint[0] + 400, 100:1200:7] - strip).mean())
        d = 2400 - (joint[0] + 200)                      # how much further down the end of the page is
        Image.fromarray(np.vstack([a[:2400], b[2400 - d:]]).astype(np.uint8)).save('%s/%s.png' % (OUT, name))
        for x in n2:
            x['box'] = [x['box'][0], x['box'][1] + d, x['box'][2], x['box'][3] + d]
        json.dump(n1 + n2, open('%s/%s.json' % (OUT, name), 'w', encoding='utf-8'), ensure_ascii=False, indent=0)
        print('picture', name, len(a) + d, flush=True)

    halves('custom-long-0')
    for i, t in enumerate(('בלי נקודה חמה', 'בלי חנות Google Play', 'בלי דפדפן', 'בלי YouTube', 'בלי מיקום')):
        halves('custom-long-%d' % (i + 1), t)
    size()


def wave_file(path, seconds):
    w = wave.open(path, 'wb')
    w.setnchannels(1); w.setsampwidth(2); w.setframerate(8000)
    w.writeframes(b''.join(struct.pack('<h', int(2000 * math.sin(2 * math.pi * 440 * i / 8000))) for i in range(8000)) * seconds); w.close()


def player():
    for name, seconds in (('שירים/ניגון שמח', 214), ('שירים/ניגון שבת', 251), ('שירים/מנגינה שקטה', 187), ('שיעורים/שיעור בפרשה', 2715), ('שיעורים/הדף היומי', 2440),
                          ('שיעורים/מוסר לפני שבת', 1530)):
        wave_file('t.wav', seconds)
        run('push', 't.wav', '/data/local/tmp/t.wav')
        sh('mkdir -p "/sdcard/Music/%s"; cp /data/local/tmp/t.wav "/sdcard/Music/%s.wav"' % (name.split('/')[0], name))
    sh('content call --uri content://media --method scan_volume --arg external_primary')
    sh('pm grant %s android.permission.READ_EXTERNAL_STORAGE; pm grant %s android.permission.READ_MEDIA_AUDIO; pm enable %s/.PlayerActivity; media volume --stream 3 --set 1' % (APP, APP, APP))
    sh('am start -W -n %s/.PlayerActivity' % APP); time.sleep(3)
    shot('player-list')
    tap('תיקיות', 0)
    shot('player-folders')
    tap('הכול', 0)
    tap('הדף היומי', 2)
    time.sleep(3)
    shot('player-plays', False)
    sh('input keyevent 127')


def content():
    """the pages of the settings, with the choices of somebody who uses them"""
    now = int(time.time())
    put = lambda path, text: (open('t.txt', 'w', encoding='utf-8', newline='\n').write(text), run('push', 't.txt', '/data/local/tmp/t.txt'),
                              sh('mkdir -p "${0%%/*}"; cat /data/local/tmp/t.txt > "$0"; o=$(stat -c %%u:%%g /data/user_de/0/%s); chown $o "$0" "${0%%/*}"; restorecon "$0" "${0%%/*}"'.replace('$0', path).replace('${0%/*}', os.path.dirname(path)) % APP))
    prefs = '/data/user/0/%s/shared_prefs' % APP
    sh('am force-stop ' + APP)
    put(prefs + '/hebday.xml', "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n<string name=\"city\">jerusalem</string>\n<boolean name=\"sunset\" value=\"false\" />\n</map>\n")
    modes = [dict(id='a', name='שבת וחג', on=True, when=3, days=127, before=40, act=0), dict(id='b', name='בכולל', on=True, when=0, days=31, **{'from': 540}, to=780, act=2),
             dict(id='c', name='לילה', on=True, when=0, days=127, **{'from': 1410}, to=390, act=0, starred=True)]
    put(prefs + '/modes.xml', "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n<string name=\"list\">%s</string>\n</map>\n" % json.dumps(modes, ensure_ascii=False).replace('&', '&amp;').replace('"', '&quot;'))
    put(FILES + '/status', 'update=22\ninfinity=Infinity-X_4.3-20261205\nandroid=17\napplied=%d\n' % now)
    put(FILES + '/available', 'update=23\nversion=F25 עדכון 23\nsize=1503238553\nchecked=%d\n' % now)
    put(FILES + '/ota', 'phase=idle\npct=0\nt=%d\nmsg=\n' % now)
    put(FILES + '/f25.conf', 'charge_limit=80\nflip_mute=1\n')


def pages():
    sh('am start -W -n %s/.ZmanimActivity' % APP); time.sleep(2)
    shot('zmanim')
    sh('am start -W -n %s/.ModesActivity' % APP); time.sleep(2)
    shot('modes')
    sh('am start -W -n %s/.MainActivity' % APP); time.sleep(2)
    shot('main')
    for t, name in (('צלצול ושקט', 'quiet'), ('סוללה', 'battery'), ('שיחות', 'calls'), ('שיחות ברמקול (דיבורית)', 'speaker'), ('עדכוני מערכת', 'updates')):
        sh('am force-stop %s; am start -W -n %s/.MainActivity' % (APP, APP)); time.sleep(1.5)
        if reach(t):
            shot(name)


def home():
    """the widgets on the home screen"""
    for page, button in (('.HomeSettingsActivity', 'הוספה למסך הבית'), ('.ZmanimActivity', 'הוספה למסך הבית')):
        sh('am start -W -n %s/%s' % (APP, page)); time.sleep(2)
        tap(button)
        time.sleep(2)
        print([x['text'] for x in nodes() if x['text']])
        for t in ('הוספה למסך הבית', 'הוספה אוטומטית', 'הוספה', 'Add to home screen', 'Add automatically'):
            b = [x['box'] for x in nodes() if x['text'] == t and x['class'].endswith('Button')]
            if b:
                touch(b[-1]); break
        time.sleep(2)
        sh('input keyevent HOME'); time.sleep(2)
        shot('home' + page.replace('.', '-'))


def dialer():
    """the secret code, key by key"""
    sh('pm grant com.google.android.dialer android.permission.READ_CONTACTS; input keyevent HOME'); time.sleep(1)
    sh('am start -a android.intent.action.DIAL'); time.sleep(4)
    keys = {x['text'][:1]: x['box'] for x in nodes() if x['text'][:1] in tuple('0123456789*#') and len(x['text']) < 9}
    print('keys', sorted(keys))
    shot('dial-0')
    for i, c in enumerate('*#*#246810#*#'):
        if c in keys:
            b = keys[c]; sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)); time.sleep(0.5)
            shot('dial-%d' % (i + 1), False)


size()
sh('settings put secure user_setup_complete 1; settings put global device_provisioned 1; settings put global window_animation_scale 0; settings put global transition_animation_scale 0;'
   'settings put global animator_duration_scale 0; settings put system screen_off_timeout 1800000; svc power stayon true; wm dismiss-keyguard; settings put secure show_ime_with_hard_keyboard 0')
sh('pm disable-user --user 0 com.android.stk; settings put global auto_time 0; settings put global auto_time_zone 0; cmd alarm set-timezone Asia/Jerusalem; setprop persist.sys.timezone Asia/Jerusalem')
sh('date 122210102026; am broadcast -a android.intent.action.TIME_SET')
print(sh('getprop persist.sys.locale; getprop persist.sys.timezone; date'))
clean_bar()
for part in (editions, content, player, pages, home, dialer):
    try:
        clean_bar(); part()
    except Exception as e:
        print('STOPPED', part.__name__, repr(e), flush=True); missing.append(part.__name__)
print(len(missing), 'missing:', missing)
