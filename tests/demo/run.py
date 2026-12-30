#!/usr/bin/env python3
"""The demonstration app of the editions: goes through every choice to its last page and takes pictures. usage: run.py OUT_DIR"""
import os
import re
import subprocess
import sys
import time

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
APP = 'org.f25.demo'
bad = []


def sh(c, timeout=60):
    try:
        return subprocess.run(['adb', 'shell', c], capture_output=True, timeout=timeout).stdout.decode('utf-8', 'replace')
    except subprocess.TimeoutExpired:
        return ''


def check(name, ok, more=''):
    print(('ok   ' if ok else 'FAIL ') + name + (' : ' + str(more).strip()[:400] if not ok else ''), flush=True)
    if not ok:
        bad.append(name)


def shot(name):
    b = subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout
    open('%s/%s.png' % (OUT, name), 'wb').write(b)
    check('picture ' + name, b[:4] == b'\x89PNG')


def nodes():
    x = sh('rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; cat /data/local/tmp/ui.xml 2> /dev/null')
    out = []
    for m in re.finditer(r'<node [^>]*>', x):
        g = lambda k: (re.search(r' %s="([^"]*)"' % k, m.group(0)) or [0, ''])[1]
        b = [int(v) for v in re.findall(r'\d+', g('bounds'))]
        if len(b) == 4:
            out.append((g('text'), g('class'), b, g('checked')))
    return out


def until(f, seconds):
    end = time.time() + seconds
    while time.time() < end:
        v = f()
        if v:
            return v
        time.sleep(0.7)
    return None


def tap(text, scrolls=8):
    for _ in range(scrolls + 1):
        for t, c, b, k in nodes():
            if t == text and b[3] - b[1] > 8 and b[3] < 940:
                sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
                time.sleep(1)
                return True
        sh('input swipe 320 700 320 380 250')
        time.sleep(0.6)
    return False


def shows(text):
    return any(text in t for t, c, b, k in nodes())


def down(n=6):
    for _ in range(n):
        sh('input swipe 320 800 320 200 150')
    time.sleep(0.8)


KINDS = [('open', 'טלפון רגיל'), ('filter', 'מסונן עם פילטרפון'), ('store', 'מסונן עם כשר פליי'), ('custom', 'מותאם אישית'), ('media', 'כשר עם נגן ומצלמה'), ('kosher', 'כשר לגמרי')]
STATE = 'dumpsys user | sed -n "/Restrictions:/,/Can have/p"; pm list packages -d | sort; settings list global | grep -E "^(development|adb|wifi_on|mobile_data)"'
def settled():
    """a phone that has just started still switches off apps for parts it does not have"""
    a = sh(STATE); time.sleep(12)
    return a if a == sh(STATE) else None


before = until(settled, 150)
sh('am start -W -n %s/org.f25.settings.EditionActivity' % APP)
check('it opens', until(lambda: shows('איזה טלפון זה יהיה?'), 20), sh('logcat -d -s AndroidRuntime:E | tail -30'))
shot('0-choice')
down()
shot('0-choice-end')
for kind, title in KINDS:
    sh('input swipe 320 300 320 900 150'); sh('input swipe 320 300 320 900 150'); time.sleep(0.6)
    check(kind + ': the card', tap(title))
    if kind == 'custom':
        shot('2-custom-top')
        check('the filter switch', tap('סינון של פילטרפון'))
        for t in ('בלי נתונים סלולריים', 'בלי YouTube', 'בלי חנות Google Play', 'בלי מיקום'):
            check('switch "%s"' % t, tap(t))
        shot('2-custom-end')
        check('next', tap('המשך'))
    if kind == 'store':
        check('the number of the marketer', until(lambda: shows('מספר המשווק'), 8))
        field = [b for t, c, b, k in nodes() if c.endswith('EditText')]
        check('one field for it', len(field) == 1)
        if field:
            sh('input tap %d %d' % ((field[0][0] + field[0][2]) // 2, (field[0][1] + field[0][3]) // 2)); time.sleep(1)
        sh('input text 24689'); time.sleep(1)
        if 'mInputShown=true' in sh('dumpsys input_method'):
            sh('input keyevent BACK'); time.sleep(1)
        check('four digits and not five', shows('2468') and not shows('24689'))
        shot('store-number')
        check('next', tap('המשך'))
    if kind == 'media':
        check('with messages or without', until(lambda: shows('עם הודעות') and shows('בלי הודעות'), 8))
        shot('3-messages')
        check('without', tap('בלי הודעות'))
    if kind == 'kosher':
        check('with a player or without', until(lambda: shows('עם נגן') and shows('בלי נגן'), 8))
        shot('3-player')
        check('with it', tap('עם נגן'))
    time.sleep(1)
    check(kind + ': are you sure', until(lambda: shows('בטוח?'), 8))
    shot(kind + '-sure')
    check(kind + ': no word about a code', not any('קוד' in t for t, c, b, k in nodes()))
    check(kind + ': yes', tap('כן, להגדיר'))
    if kind in ('filter', 'store', 'custom'):
        time.sleep(1.2)
        shot(kind + '-installing')
    ok = until(lambda: shows('כך הטלפון ייראה'), 40)
    check(kind + ': the phone that comes out', ok, [t for t, c, b, k in nodes() if t])
    shot(kind + '-result')
    if kind == 'media':
        check('the block of messages is listed', tap('בלי הודעות SMS'))
    down()
    shot(kind + '-result-end')
    check(kind + ': again', tap('להתחיל מחדש'))
after = sh(STATE)
changed = [x for x in (before + after).split('\n') if (x in before) != (x in after)]
who = {x: sh('dumpsys package %s | grep -m1 -o "lastDisabledCaller: .*"' % x[8:]).strip() for x in changed if x.startswith('package:')}
print('changed meanwhile:', changed, who)
# the phone itself switches some of its parts off in its first minutes, and writes down who did it
check('nothing on the phone changed', not [x for x in changed if 'f25' in who.get(x, 'f25')], (changed, who))
perms = sh('dumpsys package %s | grep -A30 "requested permissions:"' % APP)
asked = set(re.findall(r'^\s+([\w.]+\.permission\.\w+)', perms, re.M)) - {'android.permission.POST_NOTIFICATIONS'}    # Android adds this one itself
check('it has no permission', not asked, asked)
crash = sh('logcat -d -s AndroidRuntime:E | grep -A12 "%s" | head -40' % APP)
check('no crash', not crash.strip(), crash)
print('%d failed: %s' % (len(bad), bad))
sys.exit(1 if bad else 0)
