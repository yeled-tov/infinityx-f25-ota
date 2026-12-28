#!/usr/bin/env python3
"""Tries one edition from start to end on an emulator: the first start, the choice on the screen, the restart, what is
really blocked, the codes in the dialer, and the way back to an open phone. usage: run.py open|filter|store|switch|custom|media|quiet|kosher|rescue|break|codes|wipe OUT_DIR
"media" is the kosher phone with a player and with text messages, "quiet" the same without them.
"filter" gets a stand-in filter from this computer (stand-in/build.sh, folder "filter"), "store" a stand-in shop for kosher apps, "switch" goes from the shop to the filter and back, "rescue" hides something Android cannot start without, and the phone has to help itself.
"break" looks for every way around the blocks of the kosher phone, "codes" tries the codes on it, "wipe" is its factory reset by the code."""
import html
import os
import re
import shutil
import subprocess
import sys
import time

KIND, OUT = sys.argv[1], sys.argv[2]
QUIET = KIND == 'quiet'
if QUIET:
    KIND = 'media'
REAL = os.environ.get('F25_REAL') == '1'                 # the real filter instead of the stand-in (filter-real.yml)
os.makedirs(OUT, exist_ok=True)
MENU, DEV, RESET, APPS = '31415', '271', '1618', '5772'      # only of this test: editions.yml puts them into the system
MORE = KIND if KIND in ('break', 'codes', 'wipe') else ''
if MORE:
    KIND = 'kosher'
SWITCH = KIND == 'switch'                                # from one manager of the phone to the other; the shop is its newer version then
if SWITCH:
    KIND = 'store'
AGAIN = False
PKG = 'org.f25.settings'
TITLES = {'open': 'טלפון רגיל', 'filter': 'מסונן עם פילטרפון', 'custom': 'מותאם אישית', 'media': 'כשר עם נגן ומצלמה', 'kosher': 'כשר לגמרי',
          'store': 'חנות כשר פליי'}
# only the first start speaks Hebrew on this emulator; the menu that the code opens is in its own language
ENGLISH = {'מסונן עם פילטרפון': 'Filtered by FilterPhone', 'חנות כשר פליי': 'KosherPlay store', 'טלפון רגיל': 'Regular phone', 'כן, להגדיר': 'Yes, set it', 'המשך': 'Next', 'מספר המשווק': 'Marketer number', 'שמירה': 'Save', 'תיקיות': 'Folders'}
bad = []


def run(*a, timeout=60):
    try:
        return subprocess.run(['adb', *a], capture_output=True, timeout=timeout).stdout.decode('utf-8', 'replace')
    except subprocess.TimeoutExpired:
        return ''


def sh(c, timeout=60):
    return run('shell', c, timeout=timeout)


def check(name, ok, more=''):
    print(('ok   ' if ok else 'FAIL ') + name + (' : ' + str(more).strip()[:300] if more and not ok else ''), flush=True)
    if not ok:
        bad.append(name)


# (the page of the choice has two names: EditionActivity, and EditionHome while it is the home screen. The tests ask for 'Edition')
def until(f, seconds=60, step=1.0):
    end = time.time() + seconds
    while time.time() < end:
        v = f()
        if v:
            return v
        time.sleep(step)
    return None


def shot(name):
    b = subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout
    open('%s/%s-%s.png' % (OUT, 'quiet' if QUIET else 'switch' if SWITCH else MORE or KIND, name), 'wb').write(b)


unread = 0


def nodes():
    # it gives up on a page that moves all the time (a player that plays): never take the page from before for this one
    for _ in range(2):
        x = sh('rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; cat /data/local/tmp/ui.xml 2> /dev/null')
        if '<node' in x:
            break
    else:
        global unread
        unread += 1
        if unread <= 3:                                   # who keeps the page moving, or takes it away
            print('a page that cannot be read:', sh('uiautomator dump /data/local/tmp/ui.xml 2>&1 | tail -2; timeout 6 uiautomator events 2>&1 | cut -c1-330 | head -14; settings get secure enabled_accessibility_services'))
    out = []
    for m in re.finditer(r'<node [^>]*>', x):
        n = m.group(0)
        g = lambda k: html.unescape((re.search(r' %s="([^"]*)"' % k, n) or [0, ''])[1])
        b = [int(v) for v in re.findall(r'\d+', g('bounds'))]
        if len(b) == 4:
            out.append((g('text'), g('class'), b))
    return out


def find(text, exact=True):
    for t, c, b in nodes():
        if (t == text if exact else text in t) and b[3] - b[1] > 8:
            return b
    return None


def texts():
    return [t for t, c, b in nodes() if t]


def walk(start='', most=9):
    """every text on a page, from its top to its end. start: how to open it"""
    for _ in range(3 if start else 0):                    # the first page of the settings after a start may take its time
        sh('am force-stop com.android.settings; am start -W ' + start)
        if until(lambda: 'settings' in front(), 12) and until(lambda: len(texts()) > 3, 15):
            break
    all_, last = [], None
    for _ in range(most):
        now = texts()
        if now == last:
            break
        all_ += [t for t in now if t not in all_]
        last = now
        sh('input swipe 320 760 320 330 400')
        time.sleep(0.8)
    return all_


def tap(text, scrolls=6, exact=True):
    for start, end in ((700, 300), (300, 700))[:2 if scrolls else 1]:      # on to the end of the page, then back to its beginning
        for _ in range(scrolls + 1):
            b = find(text, exact) or text in ENGLISH and find(ENGLISH[text], exact)
            for _ in range(3):                            # half under the bar at the bottom: the tap would press "back"
                if not b or (b[1] + b[3]) // 2 < 870 or 'org.f25.settings' not in front():
                    break
                sh('input swipe 320 600 320 420 500'); time.sleep(0.7)
                b = find(text, exact) or text in ENGLISH and find(ENGLISH[text], exact)
            if b:
                sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
                time.sleep(1)
                return True
            sh('input swipe 320 %d 320 %d 300' % (start, end))
            time.sleep(0.7)
    return False


def front():
    return sh('dumpsys activity activities | grep -m1 topResumedActivity')


def booted(seconds=240):
    ok = until(lambda: sh('getprop f25.test.booted').strip() == '1' and sh('getprop sys.boot_completed').strip() == '1', seconds, 2)
    run('root')
    run('wait-for-device', timeout=30)
    # until the storage of its user is open, Android finds hardly any app: "unable to resolve Intent" for a browser that is there
    until(lambda: sh('getprop sys.user.0.ce_available').strip() == 'true', 60, 1)
    return ok


def wait_restart():
    before = sh('cat /proc/sys/kernel/random/boot_id').strip()
    def other():
        now = sh('cat /proc/sys/kernel/random/boot_id', 10).strip()
        return len(now) > 20 and now != before
    return before, other


def restrictions():
    return set(re.findall(r'no_\w+', sh('dumpsys user | sed -n "/Restrictions:/,/Effective/p" | head -60')))


def rules():
    """all that holds for the owner of the phone, whoever set it"""
    return set(re.findall(r'no_\w+', sh('dumpsys user | awk "/Effective restrictions:/{f=1;next} f&&/:/{exit} f"')))


def hidden():
    return sh('cat /data/system/f25/hidden').split()


WEB = None


def net(package='com.android.chrome'):
    """as this app (also when it is hidden), can the computer the emulator runs on be reached?"""
    global WEB
    if WEB is None:
        os.makedirs('web', exist_ok=True)
        open('web/hello', 'w').write('hello from outside')
        WEB = subprocess.Popen([sys.executable, '-m', 'http.server', '8099', '--directory', 'web'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        time.sleep(1)
    uid = re.search(r'(?:appId|userId)=(\d+)', sh('dumpsys package ' + package))
    ask = 'printf "GET /hello HTTP/1.0\\r\\n\\r\\n" | timeout 6 nc 10.0.2.2 8099'
    if not uid:
        return None
    got = sh("su %s sh -c '%s' 2>&1" % (uid.group(1), ask))
    if 'hello from outside' not in got:
        print('   network of %s: %s | of root: %s' % (uid.group(1), got.strip()[-150:], sh(ask + ' 2>&1').strip()[-150:]))
    return 'hello from outside' in got


def dial(code, called=False):
    """as a person does it: with the keys on the dialer's screen (typed text does not reach its field). called: written from
    the other side, as it looks in a Hebrew text, and then called"""
    # (a phone whose first questions are over starts with its lock screen, which a person moves away)
    sh('am force-stop com.google.android.dialer; input keyevent WAKEUP; wm dismiss-keyguard; input keyevent HOME')
    time.sleep(2)                                        # or the home screen comes after the dialer, and covers it
    sh('am start -a android.intent.action.DIAL')
    keys = {}
    for k in range(40):
        time.sleep(1)
        keys = {t: b for t, c, b in nodes() if t in tuple('0123456789*#')}
        if len(keys) == 12:
            break
        if k % 5 == 4 and 'dialer' not in front():       # a page that opens by itself after a start came over it: once more
            sh('am start -a android.intent.action.DIAL')
    check('the keys of the dialer', len(keys) == 12, sorted(keys))
    taps = []
    for c in ('#*#*%s*#*#' if called else '*#*#%s#*#*') % code:
        if c in keys:
            b = keys[c]
            taps.append('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
    sh('; '.join(taps))
    if called:
        time.sleep(1)
        shot('d-called')
        x = sh('uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; cat /data/local/tmp/ui.xml')
        b = re.search(r'content-desc="(?:dial|Dial|Call)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x) or re.search(r'resource-id="[^"]*(?:dialpad_(?:voice_)?call|floating_action|call_button)[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        check('the button that calls', b, re.findall(r'content-desc="([^"]+)"', x))
        if b:
            v = [int(n) for n in b.groups()]
            sh('input tap %d %d' % ((v[0] + v[2]) // 2, (v[1] + v[3]) // 2))
    time.sleep(3)


def trace():
    """where a dialled code got lost"""
    print(sh('logcat -d -v brief | grep -iE "secret|f25ed|EditionRec|BroadcastQueue.*f25|SpecialChar|org.f25" | grep -vE "am_|chatty" | tail -25'))
    print(sh('ls -la /data/user_de/0/org.f25.settings/files; cat /data/user_de/0/org.f25.settings/files/edition; tail -30 /data/local/tmp/ed_request.log; ps -A | grep -c f25test'))
    print(sh('dumpsys package org.f25.settings | grep -A3 android_secret_code; dumpsys package org.f25.settings | grep -m2 "stopped="'))


def type_number(digits):
    """into the field of the number, over what is there; and the keyboard of the screen, if it came, goes"""
    field = [b for t, c, b in nodes() if c.endswith('EditText')]
    check('there is a field for the number', field, texts())
    if field:
        sh('input tap %d %d' % ((field[-1][0] + field[-1][2]) // 2, (field[-1][1] + field[-1][3]) // 2)); time.sleep(1)      # (after the one of the name)
    sh('input keyevent KEYCODE_MOVE_END KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL; input text ' + digits); time.sleep(1)
    if 'mInputShown=true' in sh('dumpsys input_method'):
        sh('input keyevent BACK'); time.sleep(1)


def settings_off():
    """the pages of the settings that are switched off, of those that a block may switch off"""
    ours = {re.sub(r'^(\S+)/\.', r'\1/\1.', l.split()[1]) for l in open('f25-parts') if len(l.split()) > 1}
    out = re.findall(r'disabledComponents:\n((?: +[\w.$]+\n)+)', sh('dumpsys package com.android.settings').replace('\r', ''))
    return {'com.android.settings/' + c for c in ''.join(out).split()} & ours


OFF_AT_FIRST = None


def choose(kind):
    global OFF_AT_FIRST
    if OFF_AT_FIRST is None:
        OFF_AT_FIRST = settings_off()
        print('pages that are off before any choice:', sorted(OFF_AT_FIRST))
    check('card "%s" is there' % TITLES[kind], tap(TITLES[kind]))
    if kind == 'store' and AGAIN:
        type_number('1357')
        check('next', tap('המשך'))
    elif kind == 'store':
        check('it asks for the number of the marketer', find('מספר המשווק'), texts())
        type_number('24689')
        check('four digits and not five', find('2468'), texts())
        shot('2-number')
        sh('input keyevent BACK'); time.sleep(1)
        check('back goes to the choice', find('טלפון רגיל'), texts())
        tap(TITLES['store'])
        check('the number is remembered', find('2468'), texts())
        check('next', tap('המשך'))
    if kind == 'custom':
        shot('2-custom')
        for t in ('בלי וי־פיי', 'בלי חנות Google Play', 'בלי התקנה מקובצי APK', 'בלי מצלמה'):
            check('switch "%s"' % t, tap(t))
        shot('3-custom-end')
        check('next', tap('המשך'))
    if kind == 'media':
        shot('2-messages')
        check('with messages or without', find('עם הודעות') and find('בלי הודעות'), texts())
        sh('input keyevent BACK'); time.sleep(1)
        check('back goes to the choice', find('עם הודעות') is None and find('כשר', False), texts())
        tap(TITLES['media'])
        check('the choice of messages', tap('בלי הודעות' if QUIET else 'עם הודעות'))
    check('it asks once more', until(lambda: find('בטוח?', False) or find('are you sure', False), 8), texts())
    check('and says nothing about a code', not any('קוד' in t or 'code' in t.lower() for t in texts()), texts())
    if kind == 'store' and not AGAIN:
        check('it says that there is no browser', find('בלי דפדפן'), texts())
    if AGAIN:
        check('it says who is let go and who comes', AGAIN(texts()), texts())
    shot('6-sure')
    before, other = wait_restart()
    check('yes', tap('כן, להגדיר'))
    if kind in FETCHED and not AGAIN:
        get_filter()
    time.sleep(1)
    shot('7-working')
    ok = until(other, 90, 2)
    if not ok and SWITCH:
        print(sh('logcat -d -s f25ed standin DevicePolicyManager | tail -40; cat /data/user_de/0/org.f25.settings/files/edition; cat /data/local/tmp/ed_request.log | tail -60'), texts())
    if not ok and kind in FETCHED:
        print(sh('logcat -d -s f25ed | tail -12; cat /system/etc/%s; ls -lZ /system/etc/f25-* /data/user_de/0/org.f25.settings/files; cat /data/user_de/0/org.f25.settings/files/filter' % FETCHED[kind][1]))
    check('it restarted by itself', ok, sh('tail -30 /data/local/tmp/ed_request.log'))
    if not ok:
        shot('7-stuck')
        return False
    check('it came up again', booted())
    wrote = sh('cat /data/system/f25/wrote').strip()
    print('the restart waited %s s until Android had written the change' % wrote)
    check('Android had written the change before the restart', wrote.isdigit(), (wrote, sh('cat /data/system/f25/not_written 2>/dev/null')))
    return True


# what is downloaded: its package, the file that says where from, and what the page says about it
FETCHED = {
    'filter': ('com.filterphone.app', 'f25-filter', 'הקובץ הוא לא פילטרפון המקורי', 'הטלפון הזה נמכר עם סינון'),
    'store': ('com.shapsplus.kmarket', 'f25-store', 'הקובץ הוא לא כשר פליי המקורי', 'הטלפון הזה נמכר עם כשר פליי'),
}


def there():
    return bool(sh('pm path --user 0 ' + FETCHED[KIND][0]).strip())


def owner():
    """does the filter manage the phone; the shop for kosher apps manages nothing, it is only there"""
    return there() if KIND == 'store' else 'com.filterphone.app/' in sh('dpm list-owners')


def join_network():
    """one step on the way: the button of the page, or the network in its list"""
    b = find('AndroidWifi', False) or find('בחירת רשת וויי־פיי')         # the list has the button's words as its title
    if b:
        sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
    return False


def get_filter():
    """from "yes" to the filter (or the shop) being installed: first without internet, then with a file that somebody else signed"""
    package, conf, bad_file, again = FETCHED[KIND]
    if REAL:
        # this emulator is cut off from the internet, so it leaves the network by itself: a person chooses it from the list
        check('a network chosen from the list is used', until(lambda: join_network() or 'step=offline' not in sh('cat /data/user_de/0/org.f25.settings/files/filter'), 120, 2),
              str([t for t, c, b in nodes() if t]) + sh('cmd wifi status | head -5; cmd wifi list-scan-results | head -4'))
        shot('f2-joined')
        return
    check('without internet it says so', until(lambda: find('אין אינטרנט', False), 20), [t for t, c, b in nodes() if t])
    shot('f1-offline')
    check('the list of networks', tap('בחירת רשת וויי־פיי'))
    check('the network of the emulator is in it', until(lambda: find('AndroidWifi', False), 60), sh('cmd wifi list-scan-results | head; cmd wifi status'))
    shot('f2-networks')
    until(lambda: join_network() or find('הקובץ הוא לא', False), 60)
    check('it downloads, and refuses what another one signed', until(lambda: find(bad_file, False), 90),
          [t for t, c, b in nodes() if t] + [sh('cat /data/user_de/0/org.f25.settings/files/filter; logcat -d -s f25ed | tail -5; curl -fsSLI http://10.0.2.2:8098/kosherplay1.apk 2>&1 | head -c 300')])
    shot('f3-not-genuine')
    check('and installs nothing', not there() and not owner())
    run('remount')
    sh('cat /data/local/tmp/%s.good > /system/etc/%s' % (conf, conf))
    check('try again', tap('לנסות שוב'))


server = None
FOLDER = 'filter'


def serve():
    """the download page of the filter"""
    global server
    server = subprocess.Popen([sys.executable, '-m', 'http.server', '8098', '--directory', FOLDER], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def after_reset():
    """a factory reset takes the filter away: the phone asks for it again and nothing else can be done"""
    package, conf, bad_file, again = FETCHED[KIND]
    server.kill(); server.wait()                         # or it is installed before anybody can look
    sh('pm enable --user 0 org.f25.settings/.EditionHome; settings put global device_provisioned 0; settings put secure user_setup_complete 0'); time.sleep(12)
    sh('stop'); time.sleep(3)                            # so that Android does not write again what is taken away
    sh('rm -f /data/system/device_owner_2.xml /data/system/device_policies.xml /data/system/device_policy_state.xml;'
       'rm -rf /data/app/*/%s-* /data/data/%s /data/user_de/0/%s; touch /data/system/f25/filter_first /data/system/f25/reset;'
       'sync' % (package, package, package))
    before, other = wait_restart()
    run('reboot', timeout=20); time.sleep(5)
    check('a restart after the reset', until(other, 90, 2) and booted())
    check('the filter is gone', not owner() and not there(), sh('dpm list-owners; pm path --user 0 ' + package))
    check('the filter is asked for', until(lambda: find(again, False), 60),
          front() + str([t for t, c, b in nodes() if t]))
    shot('f4-after-reset')
    sh('input keyevent BACK; sleep 1; input keyevent HOME; sleep 1; input keyevent KEYCODE_APP_SWITCH; sleep 1; cmd statusbar expand-notifications; sleep 1; cmd statusbar expand-settings'); time.sleep(2)
    over = sh('dumpsys window | grep mCurrentFocus').strip()
    check('there is no way around it', 'Edition' in front() and 'Edition' in over, (front(), over))
    before, other = wait_restart()
    serve()

    def goes_on():
        """without internet the phone may have left its network: then one is chosen from the list, as a person does"""
        return other() or join_network()
    check('it installs it and restarts', until(goes_on, 180, 3) and booted(), str([t for t, c, b in nodes() if t]) + sh('logcat -d -s f25ed | tail -4; cmd wifi status | head -5'))
    time.sleep(6)
    check('the filter manages the phone again' if KIND == 'filter' else 'the shop is there again', owner(), sh('dpm list-owners'))
    check('and the phone can be used', 'Edition' not in front(), front())
    # Android opens no shade before the first questions are answered. The emulator has nobody who asks them, so they are answered here
    sh('settings put global device_provisioned 1; settings put secure user_setup_complete 1'); time.sleep(2)
    def shade():
        sh('cmd statusbar expand-notifications'); time.sleep(1.5)
        return 'NotificationShade' in sh('dumpsys window | grep mCurrentFocus')
    check('with its shade', until(shade, 20), sh('dumpsys window | grep mCurrentFocus; dumpsys statusbar | grep -iE "disable" | head -12'))
    sh('cmd statusbar collapse'); time.sleep(1)


def mobile_data():
    """the switch, for every SIM"""
    got = dict(re.findall(r'^mobile_data(\d*)=(\d)', sh('settings list global').replace('\r', ''), re.M))
    return set(v for k, v in got.items() if k) or set(got.values())      # a phone for two SIMs has one for each


def blocks(kind):
    r, h = restrictions(), hidden()
    print('restrictions:', sorted(r))
    print('hidden:', h)
    print(sh('/system/bin/f25ed.sh show | tr "\\n" " "'))
    check('developer options are ' + ('free' if kind == 'open' else 'blocked'), ('no_debugging_features' in r) == (kind != 'open'), r)
    icons = sh('cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep / ').split()
    print('icons:', icons)
    if kind == 'filter':
        check('the filter manages the phone', owner(), sh('dpm list-owners'))
        check('it could set its own rules', 'no_config_vpn' in r, r)
        check('it cannot be removed', 'Success' not in sh('pm uninstall com.filterphone.app 2>&1') and sh('pm path com.filterphone.app').strip())
        sh('settings put secure user_setup_complete 1; settings put global device_provisioned 1')
        check('its page opens by itself, once', until(lambda: 'com.filterphone.app' in front(), 30), front())
        shot('f5-filter-page')
        check('nothing else is blocked', not (r & {'no_config_wifi', 'no_install_apps'}) and set(h[1::2]) <= {'locked'}, (r, h))
        return
    if kind == 'open':
        check('nothing else is blocked', not (r & {'no_config_wifi', 'no_install_unknown_sources', 'no_install_apps', 'no_factory_reset', 'no_safe_boot'}), r)
        check('nothing is hidden', not h, h)
        # on the screen: Android itself gives no network to an app in the background
        sh('am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p com.android.chrome'); time.sleep(5)
        check('apps have a network', until(net, 60), sh('dumpsys netpolicy | grep -c APP_BACKGROUND; cmd wifi status | head -2; iptables -w -S f25net'))      # Wi-Fi may still be connecting
        sh('input keyevent HOME; am force-stop com.android.chrome'); time.sleep(1)
        return
    if kind == 'store':
        shop_blocks(r, h, icons)
        return
    check('no safe mode, no second user of any kind', {'no_safe_boot', 'no_add_user', 'no_add_managed_profile', 'no_add_clone_profile', 'no_add_private_profile'} <= r, r)
    check('no APK files', 'no_install_unknown_sources' in r, r)
    if kind == 'custom':
        check('no Wi-Fi settings', {'no_config_wifi', 'no_change_wifi_state'} <= r, r)
        check('Wi-Fi is off', 'disabled' in sh('cmd wifi status | head -1').lower(), sh('cmd wifi status | head -1'))
        check('mobile data stays free', 'no_config_mobile_networks' not in r and '1' in mobile_data(), sh('settings list global | grep mobile_data'))
        check('no store, no camera', 'com.android.vending' in h and not re.search('camera|vending', ' '.join(icons)), icons)
        check('the messages stayed', 'messaging' in ' '.join(icons), icons)
        return
    check('mobile data is off', mobile_data() == {'0'}, sh('settings list global | grep mobile_data'))
    inside = sh('dumpsys activity service com.android.phone | grep mDataEnabledSettings')
    check('and locked inside the phone service', 'THERMAL=false' in inside and 'THERMAL=true' not in inside, inside)
    check('no internet settings', {'no_config_wifi', 'no_config_tethering', 'no_config_vpn'} <= r, r)
    check('but the ones of the SIM', 'no_config_mobile_networks' not in r, r)
    check('no installing, no accounts, no reset', {'no_install_apps', 'no_modify_accounts', 'no_factory_reset'} <= r, r)
    check('an app has no network', not net())
    check('Google services have no network', not net('com.google.android.gms'))
    check('no browser', not re.search('chrome|browser', ' '.join(icons)), icons)
    allowed = 'dialer|contacts|clock|calculator|settings|stk|launcher' + ('|camera|aperture|photos|gallery|glimpse|recorder|messaging|documentsui' if kind == 'media' else '')
    check('only the allowed icons are left', all(re.search(allowed, i) for i in icons), icons)
    if kind == 'media':
        check('messages as they were chosen', ('no_sms' in r) == QUIET and bool(re.search('messaging', ' '.join(icons))) != QUIET, (icons, r))
        check('the camera stayed', re.search('camera|aperture', ' '.join(icons)), icons)
    if kind == 'kosher':
        check('no messages, no camera', 'no_sms' in r and not re.search('messaging|camera|photos', ' '.join(icons)), icons)
    check('the phone does not ask the first questions', sh('settings get global device_provisioned').strip() == '1')


def allowed_to_install():
    return set(sh('cmd appops query-op --user 0 REQUEST_INSTALL_PACKAGES allow').split())


def signed_up():
    """the button of the stand-in is pressed; what does it hold?"""
    sh('logcat -c'); tap('SIGN UP')
    return re.findall(r'signed up, name=(.*?) dealer=(.*?)\.', sh('logcat -d -s standin'))


def field_says(digits, seconds=30):
    return until(lambda: find(digits), seconds)


def shop_page(digits, name):
    """the page for new customers opens with the number of the marketer in it, and nobody signs up by themselves"""
    check('%s: the number of the marketer is in its page' % name, field_says(digits), (front(), texts(), sh('settings get secure enabled_accessibility_services')))
    shot('k-' + name.replace(' ', '-'))
    check('%s: nothing was pressed' % name, 'signed up' not in sh('logcat -d -s standin'))
    check('%s: the customer signs up with it' % name, signed_up() == [('', digits)], sh('logcat -d -s standin'))
    check('%s: without a payment' % name, 'way=free' in sh('logcat -d -s standin'), sh('logcat -d -s standin; ls -lZ /system/etc/fk /dev/f25ed.fk'))


def a_day_later(stop=True):
    """the service that writes the number has done its work and switches itself off. (While it listens, to the shop only, Android
    does not follow which window is in front, and uiautomator finds no other page: "null root node")"""
    sh('input keyevent HOME;' + stop * ' am force-stop com.shapsplus.kmarket;' + ' settings put global auto_time 0; date @$(($(date +%s) + 90000)) > /dev/null'); time.sleep(1)
    nodes()                                               # (uiautomator lets every such service go and calls it back)
    check('a day later the service has switched itself off', until(lambda: 'DealerService' not in sh('settings get secure enabled_accessibility_services'), 20),
          sh('date; settings get secure enabled_accessibility_services'))


SHOP = 'com.shapsplus.kmarket'
GUARD = SHOP + '/' + SHOP + '.services.AccessService'


def guards():
    """the real shop watches every app with a service of its own, and is an administrator of the phone: its customer allows both in
    the settings. Both have to be possible, and to go on beside our service that writes the number"""
    both = sh('settings get secure enabled_accessibility_services').strip() + ':' + GUARD
    sh('logcat -c; settings put secure enabled_accessibility_services ' + both); time.sleep(3)
    sh('am force-stop com.android.settings; am start -W -a android.settings.SETTINGS'); time.sleep(3)
    told = re.findall(r'guard: told of (\S+), reads (\S+)', sh('logcat -d -s standin'))
    check("the shop's own guard sees the pages beside ours", ('com.android.settings', 'com.android.settings') in told and 'DealerService' in both, (both, told))
    a_day_later(stop=False)                               # (Android switches off the guard of an app that is stopped by force)
    left = sh('settings get secure enabled_accessibility_services').strip()
    check('and stays when ours goes', left in (GUARD, SHOP + '/.services.AccessService'), left)
    # by hand, as its customer does
    sh('settings put secure enabled_accessibility_services ""; settings put secure accessibility_enabled 0; am force-stop com.android.settings;'
       'am start -W -a android.settings.ACCESSIBILITY_SETTINGS'); time.sleep(3)
    check('its line in the accessibility settings', tap('Store stand-in'), texts()); time.sleep(2)
    shot('k-guard')
    check('its switch', tap('Use Store stand-in'), texts()); time.sleep(2)
    shot('k-guard-asks')
    tap('Allow'); time.sleep(2)
    check('it can be switched on', GUARD in sh('settings get secure enabled_accessibility_services'), (texts(), sh('settings get secure enabled_accessibility_services')))
    sh('am start -W -n %s/.bootact.LoadingActivityDefault' % SHOP); time.sleep(3)
    check('the shop asks to be an administrator', tap('guard me', exact=False), texts()); time.sleep(2)
    shot('k-admin')
    tap('Activate this device admin app'); time.sleep(3)
    check('it can be made an administrator', SHOP + '/.Admin' in sh('dumpsys device_policy') or SHOP + '/' + SHOP + '.Admin' in sh('dumpsys device_policy'), texts())
    sh('input keyevent HOME')


def shop_blocks(r, h, icons):
    p = FETCHED['store'][0]
    check('no safe mode, no second user, no reset', {'no_safe_boot', 'no_add_user', 'no_factory_reset'} <= r, r)
    check('installing is not blocked', not r & {'no_install_apps', 'no_install_unknown_sources', 'no_install_unknown_sources_globally', 'no_config_wifi'}, r)
    check("no store of Google's, no browser", 'com.android.vending' in h and not re.search('chrome|browser|vending', ' '.join(icons)), (h, icons))
    check('the shop is there', there() and p in ' '.join(icons), icons)
    check('only the shop may install apps', allowed_to_install() == {p}, allowed_to_install())
    # somebody allows another app to
    sh('cmd appops set --user 0 com.google.android.gm REQUEST_INSTALL_PACKAGES allow; cmd appops set --user 0 com.google.android.dialer REQUEST_INSTALL_PACKAGES allow')
    more = allowed_to_install()
    sh('sh /system/bin/f25ed.sh boot', 90)
    check('and another one that was allowed is not any more', len(more) > 1 and allowed_to_install() == {p}, (more, allowed_to_install()))
    sh('am force-stop com.android.settings; am start -a android.settings.MANAGE_UNKNOWN_APP_SOURCES'); time.sleep(3)
    check('the page that allows it is closed', 'settings' not in front(), front())
    shot('k-sources')
    sh('logcat -c; settings put secure user_setup_complete 1; settings put global device_provisioned 1')
    check('its page opens by itself, once', until(lambda: p in front(), 40), front())
    shop_page('2468', 'first')
    # the customer has another marketer: what was typed over the number stays
    type_number('1357'); time.sleep(4)
    check('another number that was typed stays', signed_up() == [('', '1357')], texts())
    only = re.findall('packageNames="(.*?)"', open('f25/app/res/xml/dealer_service.xml', encoding='utf-8').read())
    check('the service sees only the shop', only == [p] and 'DealerService' in sh('dumpsys accessibility'), only)
    guards()


FILTER = 'com.filterphone.app'
HIDES, STOPS = 'com.google.android.calendar', 'com.google.android.deskclock'      # what the stand-in filter does with them


def owners():
    return re.findall(r'admin=(\S+?)/', sh('dpm list-owners'))


def is_here(p):
    return bool(sh('pm path --user 0 ' + p).strip())


def certificates():
    return len(sh('ls /data/misc/user/0/cacerts-added 2>/dev/null').split())


def stops():
    return 'suspended=true' in sh('dumpsys package %s | grep -E "User 0:"' % STOPS)


def switch():
    """the choice behind the code goes from the shop to the filter, back, and to a regular phone. The phone is in use, with an
    account on it, and nobody has to remove anything by hand"""
    global AGAIN, FOLDER
    check('there is an app to hide and one to stop', is_here(HIDES) and is_here(STOPS), sh('pm list packages com.google.android'))
    check('the shop manages the phone', owners() == [SHOP], sh('dpm list-owners; logcat -d -s f25ed | tail'))
    sh('logcat -c; settings put secure user_setup_complete 1; settings put global device_provisioned 1')
    check('its page opens by itself, once', until(lambda: SHOP in front(), 40), front())
    shop_page('2468', 'the shop as the manager')
    check('its guard is on, as its own installing program does it', GUARD in sh('settings get secure enabled_accessibility_services'), sh('settings get secure enabled_accessibility_services'))
    a_day_later(stop=False)
    check('it could set its own rules, and there is an account', 'no_config_date_time' in rules() and 'a customer' in sh('dumpsys account'), (rules(), sh('dumpsys account | grep -i Account | head; logcat -d -s standin | tail -5')))
    check('it cannot be removed', 'Success' not in sh('pm uninstall %s 2>&1' % SHOP) and is_here(SHOP))
    run('remount'); sh('cat /data/local/tmp/f25-filter.good > /system/etc/f25-filter')

    def change(kind, words):
        global AGAIN
        AGAIN = lambda page: all(any(w in t for t in page) for w in words)
        dial(MENU)
        check('the code opens the menu', until(lambda: 'Edition' in front(), 20), front() + sh('logcat -d -s f25ed | tail -5'))
        time.sleep(3)                                     # it looks who manages the phone
        ok = choose(kind)
        time.sleep(8)
        shot('s-now-' + kind)
        sh('input keyevent WAKEUP; wm dismiss-keyguard'); time.sleep(2)      # this phone is in use: it starts with its lock screen, and what opened by itself waits behind it
        print(sh('logcat -d -s f25ed standin | tail -30'))
        return ok

    if not change('filter', ['KosherPlay manages this phone now', 'From now on FilterPhone manages', 'accounts']):
        return
    check('the filter manages the phone', owners() == [FILTER], sh('dpm list-owners'))
    check('the shop is gone, with what it had set', not is_here(SHOP) and 'no_config_date_time' not in rules(), rules())
    check('no free sign-up is left', not sh('ls /dev/f25ed.fk 2>/dev/null').strip())
    check('the questions of a new phone do not come back', sh('settings get secure user_setup_complete; settings get global device_provisioned').split() == ['1', '1'] and 'Edition' not in front() and 'setup' not in front().lower(), front())
    set_by = lambda: ('no_config_vpn' in rules(), not is_here(HIDES), stops(), certificates(), sh('settings get secure always_on_vpn_app').strip())
    check('and the filter could set all of its own', set_by() == (True, True, True, 1, FILTER), (set_by(), sh('logcat -d -s standin | tail -12')))
    check('it cannot be removed', 'Success' not in sh('pm uninstall %s 2>&1' % FILTER) and is_here(FILTER))
    crashes()
    if not change('store', ['FilterPhone manages this phone now', 'From now on KosherPlay manages']):
        return
    check('the shop manages the phone again', owners() == [SHOP], sh('dpm list-owners'))
    check('nothing of the filter is left', not is_here(FILTER) and set_by() == (False, False, False, 0, 'null'), (is_here(FILTER), set_by()))
    check('its own store is hidden again', not is_here('com.android.vending'))
    check('its page opens with the new number', until(lambda: SHOP in front(), 40) and field_says('1357'), (front(), texts()))
    a_day_later(stop=False)
    crashes()
    if not change('open', ['KosherPlay manages this phone now']):
        return
    check('nobody manages the phone', not owners() and not is_here(SHOP) and not is_here(FILTER), sh('dpm list-owners'))
    r = rules()
    check('and nothing is blocked', not r & {'no_config_date_time', 'no_config_vpn', 'no_factory_reset', 'no_install_apps', 'no_uninstall_apps', 'no_debugging_features'} and not hidden(), (r, hidden()))
    lost = set(sh('pm list packages -u --user 0').split()) - set(sh('pm list packages --user 0').split())
    check('no app stayed hidden', not lost, lost)
    sh('am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p com.android.chrome'); time.sleep(6)
    check('the browser opens and has a network', 'com.android.chrome' in front() and until(net, 60), front())


def new_number():
    """in the menu behind the code: another number for the next customer"""
    def write():
        check('the card of the number', tap('מספר המשווק'))
        type_number('77')
        shot('k-other-number')
        check('save', tap('שמירה'))
    # the time of the menu is over (the self-check above ran "boot"): it may not say that the number was saved
    write()
    check('a menu whose time is over does not save, and says so', until(lambda: find('The time is up. Start again.'), 12) and 'dealer=77' not in sh('cat /data/system/f25/edition'), texts())
    shot('k-too-late')
    tap('OK', 0); time.sleep(1)
    check('and closes', 'Edition' not in front(), front())
    dial(MENU)
    check('the code opens it again', until(lambda: 'Edition' in front(), 15), front())
    write()
    check('it is kept', until(lambda: 'dealer=77' in sh('cat /data/system/f25/edition'), 15), sh('cat /data/system/f25/edition'))
    time.sleep(3)                                         # (the service is on again: this page cannot be read now)
    check('and the menu is there again', 'Edition' in front(), front())
    shot('k-after-saving')
    sh('input keyevent HOME; logcat -c; am force-stop com.shapsplus.kmarket; am start -n com.shapsplus.kmarket/.bootact.LoadingActivityDefault'); time.sleep(3)
    shop_page('77', 'new number')
    a_day_later()


NETWORK = 'Network & internet'


def pages(kind):
    """what is blocked is not on any page of the settings, in their search, or in the quick settings"""
    if kind in ('open', 'custom', 'store'):               # the questions of a new phone are over; until then no settings open
        sh('settings put global device_provisioned 1; settings put secure user_setup_complete 1')
    n = 's' if kind == KIND else 'o'                      # o: the phone was opened again
    home = walk('-a android.settings.SETTINGS')
    sh('am force-stop com.android.settings; am start -W -a android.settings.SETTINGS'); time.sleep(3)
    shot(n + '1-settings')
    check('the settings open', {'Display', 'Battery'} & set(home) and len(home) > 8, home)
    system = walk("-n 'com.android.settings/.Settings$SystemDashboardActivity'")
    sh('am force-stop com.android.settings; am start -W -a android.settings.DEVICE_INFO_SETTINGS'); time.sleep(2)
    for i in range(3):                                    # this page counts the seconds, so its texts cannot be read: pictures
        shot('%s4-about-%d' % (n, i))
        sh('input swipe 320 760 320 200 400'); time.sleep(0.8)
    keys = sh('content query --uri content://com.android.settings/settings/non_indexables_key')
    ours = [k for k in sh('settings get global f25_hide').strip().split(',') if k and k != 'null']
    got = sh('settings get secure sysui_qs_tiles').strip().split(',')
    offer = sh('cmd overlay lookup --user 0 com.android.systemui com.android.systemui:string/quick_settings_tiles_stock').strip().split(',')
    sh('input keyevent HOME'); time.sleep(1)              # away from the page that counts the seconds
    sh('cmd statusbar expand-settings'); time.sleep(3)
    shot(n + '2-tiles')
    panel = [d for d in re.findall(r' content-desc="([^"]+)"', sh('cat /data/local/tmp/ui.xml'))] if texts() else []
    sh('cmd statusbar collapse'); time.sleep(1)
    print('system:', system, '\nhidden rows:', len(ours), '\ntiles:', got, '\noffered:', offer, '\npanel:', panel)
    has = lambda page, *words: [t for t in page if any(w.lower() in t.lower() for w in words)]
    if kind == 'open':
        check('an open phone shows its networks', NETWORK in home and has(system, 'Reset'), (home, system))
        check('and nothing was taken away', not ours and 'internet' in offer and 'internet' in got, (ours, got))
        return
    check('the search leaves the same rows out', ours and all('=' + k in keys.replace('\r', '') for k in ours), [k for k in ours if '=' + k not in keys])
    check('the tiles stayed, without the blocked ones', 'flashlight' in got and 'flashlight' in offer, (got, offer))
    # a button that is no row and leads to a page that is switched off
    sh('am force-stop com.android.settings; am start -W -a android.settings.SETTINGS'); time.sleep(4)
    texts()
    face = re.search(r'resource-id="com.android.settings:id/account_avatar"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', sh('cat /data/local/tmp/ui.xml'))
    if face:
        x1, y1, x2, y2 = map(int, face.groups())
        before = sh('pidof com.android.settings').strip()
        sh('input tap %d %d' % ((x1 + x2) // 2, (y1 + y2) // 2)); time.sleep(3)
        check('the picture at the top does not close the settings', before and sh('pidof com.android.settings').strip() == before, front())
    else:
        print('no picture at the top of these settings')
    hebrew('com.android.settings')
    sh('am force-stop com.android.settings; am start -W -a android.settings.SETTINGS'); time.sleep(4)
    for i in range(3):
        shot('h-settings-%d' % i)
        sh('input swipe 320 760 320 160 400'); time.sleep(1)
    hebrew('com.android.settings', False)
    # the page of our own settings
    f25 = walk('-n org.f25.settings/.MainActivity', 14)
    shot('s3-f25')
    check('our settings open', has(f25, 'Speakerphone'), f25)
    check('no calls over Wi-Fi there', kind == 'store' or 'Wi-Fi calling' not in ' '.join(f25), f25)
    if kind == 'store':
        check('the networks are there, the reset is not', NETWORK in home and 'internet' in got and not has(system, 'Reset'), (home, got, system))
        return
    if kind == 'custom':
        net = walk('-a android.settings.WIRELESS_SETTINGS')
        shot('s5-network')
        check('the page of networks is there', NETWORK in home, home)
        check('without Wi-Fi in it', 'SIMs' in net and not has(net, 'wi-fi', 'wi\u2011fi') and 'Internet' not in net, net)
        check('no tile for Wi-Fi, one for mobile data', not {'internet', 'wifi'} & set(got) and ('cell' in got or 'cell' not in offer), (got, offer))
        return
    net = walk('-a android.settings.WIRELESS_SETTINGS')
    shot('s5-network')
    check('the page of networks has the SIM and the airplane mode', NETWORK in home and 'SIMs' in net and 'Airplane mode' in net, (home, net))
    check('and nothing that is blocked', not [t for t in home + net if BLOCKED.search(t)], (home, net))
    sim = walk('-a android.settings.NETWORK_OPERATOR_SETTINGS', 14)
    shot('s6-sim')
    check('the page of the SIM is as it was', has(sim, 'access point names') and has(sim, 'network'), sim)
    check('without the data', not [t for t in sim if BLOCKED.search(t) or 'roaming' in t.lower()], sim)
    sims = walk('-a android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS')
    shot('s7-sims')
    check('nor in the list of SIMs', len(sims) > 1 and not has(sims, 'data'), sims)
    check('no way to reset', not has(system, 'Reset'), system)
    check('no accounts, no Google', not has(home, 'accounts', 'google'), (home, sh('settings get global f25_hide')))
    check('the settings can be searched', has(home, 'search settings'), home)
    check('no tile for a network', not {'internet', 'wifi', 'cell', 'hotspot', 'vpn', 'saver', 'cast'} & set(got + offer), (got, offer))
    check('and none in the panel', 'Flashlight' in panel and not has(panel, 'internet', 'hotspot', 'mobile data', 'androidwifi'), panel)
    check('no updates from the internet', 'System updates' not in f25, f25)


def hebrew(package, on=True):
    sh("cmd locale set-app-locales %s --user 0 --locales '%s'" % (package, 'he-IL' if on else '')); time.sleep(3)


def pictures():
    """the settings and the self-check of a kosher phone, as large as the video about it needs them (tests/film)"""
    sh('wm size 1280x1920; wm density 480; settings put global sysui_demo_allowed 1'); time.sleep(4)
    for c in ('enter', 'clock -e hhmm 1010', 'battery -e level 100 -e plugged false', 'network -e mobile show -e datatype none -e level 4', 'network -e wifi hide',
              'notifications -e visible false', 'status -e volume hide'):
        sh('am broadcast -a com.android.systemui.demo -e command ' + c)
    hebrew('com.android.settings')
    sh('am force-stop com.android.settings; am start -W -a android.settings.SETTINGS'); time.sleep(4); shot('v-settings')
    hebrew('com.android.settings', False)
    sh('am force-stop com.android.settings; am start -W -n %s/.CheckActivity' % PKG)
    until(lambda: find('הכול חסום כמו שצריך', False), 40); time.sleep(1); shot('v-check')
    sh('am broadcast -a com.android.systemui.demo -e command exit; wm size reset; wm density reset'); time.sleep(4)
    sh('am start -W -n %s/.CheckActivity' % PKG)


def self_check(kind):
    """the page that shows whether all of it is in force, and that it does not say so when it is not"""
    good = 'The phone is open, and all is well' if kind == 'open' else 'Everything is blocked as it should be'

    def result(again):
        if again:
            check('check again', tap('Check again', 9))
        until(lambda: 'Checking\u2026' not in texts() and find('Self-check'), 50)
        time.sleep(1)
    check('the card of the self-check', tap('Self-check', 6))
    result(False)
    shot('c1-check')
    page = walk()
    shot('c2-check-end')
    print('self-check:', page)
    hebrew(PKG)                                           # the same page as the owner of the shop sees it
    until(lambda: find('בדיקה עצמית') and 'Self-check' not in texts(), 20); time.sleep(6)
    shot('h-check'); print('in Hebrew:', texts())
    if kind == 'kosher':
        pictures()
    sh('input swipe 320 760 320 160 400'); time.sleep(1); shot('h-check-end')
    hebrew(PKG, False)
    result(False)
    check('all is as it should be', good in page and 'Not blocked!' not in page, page + [sh('sh /system/bin/f25ed.sh check')])
    check('it says that the service is root, without Magisk', any('runs as root' in t for t in page) and any('Without Magisk' in t for t in page), page)
    if kind in ('open', 'filter'):
        sh('input keyevent BACK'); time.sleep(1)
        return
    # somebody opens three blocks: the page has to see each of them
    sh('pm unhide --user 0 com.android.vending; pm set-user-restriction --user 0 no_config_wifi 0; iptables -w -F f25net')
    result(True)
    shot('c3-tampered')
    page = walk()
    print('after opening three blocks:', page)
    check('it sees what is not blocked', good not in page and 'Not blocked!' in page and any('things are not right' in t for t in page), page)
    sh('sh /system/bin/f25ed.sh boot', 90)
    if kind == 'store':                                   # no tile is blocked there
        result(True)
        page = walk()
        check('and that it is blocked again', good in page and 'Not blocked!' not in page, page)
        sh('input keyevent BACK'); time.sleep(1)
        return
    # a settings app without our change, or a list of tiles that has all of them, is no less a hole
    sh('cmd overlay disable --user 0 com.android.shell:f25_tiles')
    result(True)
    page = walk()
    check('it sees tiles that came back', good not in page, page)
    sh('sh /system/bin/f25ed.sh boot', 90)
    result(True)
    page = walk()
    check('and that it is blocked again', good in page and 'Not blocked!' not in page, page)
    sh('input keyevent BACK'); time.sleep(1)


def wave_file(path, seconds, hz):
    import math
    import struct
    import wave
    w = wave.open(path, 'wb')
    w.setnchannels(1); w.setsampwidth(2); w.setframerate(8000)
    one = b''.join(struct.pack('<h', int(9000 * math.sin(2 * math.pi * hz * i / 8000))) for i in range(8000))
    w.writeframes(one * seconds); w.close()


def player():
    """the player of the kosher phone, with two songs and a long lecture"""
    sh('mkdir -p /sdcard/Music/Songs /sdcard/Music/Lectures')
    for name, seconds, hz in (('Songs/First song.wav', 40, 440), ('Songs/Second song.wav', 40, 520), ('Lectures/Long lecture.wav', 900, 330)):
        wave_file('t.wav', seconds, hz)
        run('push', 't.wav', '/sdcard/Music/' + name)
    sh('content call --uri content://media --method scan_volume --arg external_primary', 60)
    state = lambda: (re.search(r'F25 player.*?state=PlaybackState \{state=(\w+)', sh('dumpsys media_session'), re.S) or [0, ''])[1]
    sh('input keyevent HOME')
    sh('am start -n org.f25.settings/.PlayerActivity')
    time.sleep(4)
    seen = find('First song') and find('Long lecture')
    check('the player shows the files', seen, [t for t, c, b in nodes() if t])
    if not seen:
        print(sh('dumpsys package org.f25.settings | grep -E "READ_(EXTERNAL|MEDIA)"; appops get org.f25.settings'))
        print(sh('content query --uri content://media/external/audio/media --projection title:is_ringtone:is_notification:is_alarm:is_music'))
    check('a tap plays', tap('First song', 0) and until(lambda: 'PLAYING' in state() or state() == '3', 10), state())
    time.sleep(2)
    shot('p1-player')
    sh('input keyevent HOME'); time.sleep(2)
    check('it goes on in the background', 'PLAYING' in state() or state() == '3', state())
    sh('input keyevent 87'); time.sleep(2)               # "next" of a headset
    sh('cmd statusbar expand-notifications'); time.sleep(2)
    shot('p2-notification')
    sh('cmd statusbar collapse'); time.sleep(1)
    playing = lambda: 'PLAYING' in state() or state() == '3'
    texts = lambda: [t for t, c, b in nodes() if t]
    is_now = lambda name: until(lambda: texts().count(name) > 1, 15)     # in the list, and as what plays

    def place():
        """where it is, in seconds: the time that stands before the length and the "back 15" """
        t = texts()
        i = t.index('\u221215') if '\u221215' in t else 0
        m = re.fullmatch(r'(\d+):(\d\d)', t[i - 2]) if i > 1 else None
        return int(m.group(1)) * 60 + int(m.group(2)) if m else -1

    def pause():                                          # by the key of a headset; the page can be read only while it stands
        sh('input keyevent 85')
        return until(lambda: not playing(), 8, 0.5)

    check('the headset key pauses', pause(), state())
    sh('am start -n org.f25.settings/.PlayerActivity')
    check('the headset key went to the next song', is_now('Long lecture'), texts())
    for _ in range(4):
        tap('+15', 0)
    first = place()
    check('four times 15 seconds', 60 <= first < 90, first)
    tap('First song', 0)
    check('another song plays', until(playing, 8), state())
    pause()
    check('and is shown', is_now('First song'), texts())
    tap('Long lecture', 0); until(playing, 8); time.sleep(1); pause()
    second = place()
    check('a lecture goes on from where it stopped', first <= second < first + 20, (first, second))
    tap('תיקיות', 0)
    check('folders', until(lambda: {'Songs', 'Lectures'} <= set(texts()), 10), texts())
    shot('p3-folders')
    tap('All', 0)
    tap('Long lecture', 0); until(playing, 8); time.sleep(25)
    sh('am force-stop org.f25.settings'); time.sleep(1)   # as when the battery runs out: nobody says goodbye
    sh('am start -n org.f25.settings/.PlayerActivity'); time.sleep(3)
    tap('Long lecture', 0); until(playing, 8); time.sleep(1); pause()
    third = place()
    check('also when it was cut off in the middle', second + 10 <= third < second + 50, (second, third))
    sh('input keyevent HOME')


def rescue():
    p = 'com.google.android.packageinstaller'
    sh('pm hide --user 0 %s; echo "%s strict" >> /data/system/f25/hidden' % (p, p))
    before, other = wait_restart()
    time.sleep(12)                                       # Android writes it down after ten seconds
    print(sh('dumpsys package %s | grep -m1 "hidden="' % p))
    run('shell', 'svc power reboot', timeout=20); time.sleep(5)
    check('it restarts', until(other, 90, 2))
    check('it comes up although the installer was hidden', booted(300))
    print(sh('logcat -d -s f25ed | tail -5; ls /data/system/f25'))
    check('that was a real failure to start', sh('getprop sys.system_server.start_count').strip() not in ('', '1'))
    check('nothing is hidden now, and the blocks are in force', not hidden() and {'no_config_wifi', 'no_safe_boot'} <= restrictions(), (hidden(), restrictions()))
    before, other = wait_restart()
    run('reboot', timeout=20); time.sleep(5)
    check('it comes up again', until(other, 90, 2) and booted())


def messages():
    """a real message comes in, and is there - or does not come in at all"""
    run('emu', 'sms', 'send', '5559876', 'hello from the test')
    came = until(lambda: 'hello from the test' in sh('content query --uri content://sms --projection address:body'), 15)
    if QUIET:
        check('no message comes in', not came)
        return
    check('a message comes in', came)
    sh('am start -W -a android.intent.action.MAIN -c android.intent.category.APP_MESSAGING'); time.sleep(8)
    shot('m1-messages')
    check('the messages app stays open', 'messaging' in front(), front())
    sh('am start -W -a android.intent.action.SENDTO -d sms:5557777 --es sms_body written'); time.sleep(5)
    shot('m2-write')
    check('and a message can be written', 'messaging' in front(), front())
    sh('input keyevent HOME')


def every_app():
    """everything that has an icon opens, as on the first day of the phone"""
    for i in sh('cmd package query-activities --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER').split():
        if '/' not in i or 'com.android.stk' in i:       # the menu of the SIM card closes itself without a card that has one
            continue
        p = i.split('/')[0]
        sh('am force-stop %s; am start -W -n %s' % (p, i)); time.sleep(6)
        on = front()
        check('opens: ' + p, p in on or 'permissioncontroller' in on, on)
        shot('a-' + p.split('.')[-1])
    sh('input keyevent HOME')


# they name a network and switch none on: rows of the messages app about its own downloads, and the page that takes a certificate.
# The Play ones are in the emulator's page "Security & privacy", which our phones do not have
OTHERS = ('Auto-download files you receive over mobile data', 'Only download data on Wi-Fi', 'VPN & app user certificate',
          'Google Play Protect', 'Google Play system update')


def search_settings():
    """the search of the settings is there, and finds nothing that is blocked"""
    # Google's services switch their rows on again a while after the start, and f25ed.sh looks for that after four minutes
    began = time.time(); left = lambda: re.findall(r'check: (\S+) is open', sh('/system/bin/f25ed.sh check > /dev/null; logcat -d -s f25ed | tail -20'))
    print('   switched on again:', set(left()))
    until(lambda: int(float(sh('cat /proc/uptime').split()[0])) > 330, 330, 10)
    print('   waited %.0f s; now:' % (time.time() - began), sh('/system/bin/f25ed.sh check | grep parts'))
    # the page that says "nothing was found" has a picture that moves all the time, and a page that moves cannot be read (nodes)
    sh('for i in window_animation_scale transition_animation_scale animator_duration_scale; do settings put global $i 0; done')
    def found(word):
        sh('input keyevent HOME; am force-stop com.google.android.settings.intelligence; am force-stop com.android.settings; am start -W -a android.settings.SETTINGS')
        # the field a person taps; Android writes its name now with a small letter and now with a large one
        bar = until(lambda: next((b for t, c, b in nodes() if t.lower() == 'search settings'), None), 20)
        if not bar:
            return None
        sh('input tap %d %d' % ((bar[0] + bar[2]) // 2, (bar[1] + bar[3]) // 2))
        # the field is told by its class: what it says is looked at there, and not in the rows of what was found
        field = lambda: next(((t, b) for t, c, b in nodes() if c.endswith(('EditText', 'AutoCompleteTextView'))), None)
        until(field, 20); time.sleep(1)
        for _ in range(4):
            f = field()
            if f:
                sh('input tap %d %d; input keycombination 113 29; input keyevent 67' % ((f[1][0] + f[1][2]) // 2, (f[1][1] + f[1][3]) // 2))
                sh("input text '%s'" % word.replace(' ', '%s'))
                if until(lambda: (field() or [''])[0].lower() == word, 6):
                    break
            print('   typed %r, the field:' % word, field(), front(), texts()[:8])
            shot('q-typed-' + word.replace(' ', '-'))
        else:
            return None                                                                          # nothing was searched: no answer
        time.sleep(2); said = texts()
        if 'mInputShown=true' in sh('dumpsys input_method'):                                      # the keyboard hides what it finds
            sh('input keyevent ESCAPE'); time.sleep(1); said += texts()
        return [t for t in said if t.lower() != word]
    check('the search finds a page', until(lambda: any('Dark theme' in t for t in found('dark theme') or []), 90), (front(), texts()))
    shot('q-search')
    check('and the access points of the SIM', any('access point names' in t.lower() for t in found('access point') or []), texts())
    for word in ('wifi', 'hotspot', 'tethering', 'mobile data', 'data usage', 'vpn', 'developer', 'wireless debugging', 'google', 'add account', 'reset'):
        said = found(word); hits = [t for t in said or [] if BLOCKED.search(t) and t not in OTHERS]
        check('it does not find: ' + word, said is not None and not hits, said)
        if hits:
            shot('q-' + word.replace(' ', '-'))
    sh('input keyevent HOME; for i in window_animation_scale transition_animation_scale animator_duration_scale; do settings delete global $i; done')


LISTED = 1                                               # ShortcutManager.FLAG_MATCH_MANIFEST: the shortcuts an app has from the start


def shortcuts():
    return re.findall(r'manifest-shortcut-[\w-]+', sh('cmd shortcut get-shortcuts --user 0 --flags %d com.android.settings' % LISTED))


def build_number():
    """taps the build number twelve times, as everybody knows"""
    sh('settings put global device_provisioned 1; settings put secure user_setup_complete 1')
    sh('am force-stop com.android.settings; am start -W -a android.settings.DEVICE_INFO_SETTINGS'); time.sleep(3)
    # it is the last row of the page. The row above it counts the seconds, so this page can never be read, only seen
    sh('for i in 1 2 3 4 5 6 7 8; do input swipe 320 700 320 250 200; done'); time.sleep(2)
    check('the page with the build number', 'DeviceInfo' in front(), front())
    shot('b-build-number')
    sh('for i in 1 2 3 4 5 6 7 8 9 10 11 12; do input tap 300 845; done'); time.sleep(2)
    shot('b-build-tapped')
    on = sh('settings get global development_settings_enabled').strip() == '1'
    check('twelve taps on the build number ' + ('open' if KIND == 'open' else 'do not open') + ' the developer options', on == (KIND == 'open'), texts())
    sh('input keyevent HOME')
    if KIND == 'open':
        got = shortcuts()
        check('the icon of the settings has its shortcuts', any('wifi' in x for x in got), (got, sh('cmd shortcut get-shortcuts --user 0 --flags 8 com.android.settings | head -20')))


def access_point():
    """the access point of VoLTE: added once for a network that has none, and never beside one that is there"""
    def rows(net):
        return sh("content query --uri content://telephony/carriers --projection apn:type --where \"numeric='%s' and type like '%%ims%%'\"" % net).count('Row:')

    def ask(net):
        sh('am broadcast --user 0 -f 0x20 -n %s/.EditionReceiver -a org.f25.settings.APN --es net %s' % (PKG, net)); time.sleep(2)
    known = re.search(r'numeric=(\d+)', sh("content query --uri content://telephony/carriers --projection numeric --where \"type like '%ims%'\" | head -1"))
    new = '42598'                                         # no such network
    check('no access point there yet', rows(new) == 0)
    ask(new)
    check('it is added', rows(new) == 1, sh('logcat -d -s f25ed | tail -3'))
    ask(new)
    check('and once only', rows(new) == 1)
    if known:
        before = rows(known.group(1)); ask(known.group(1))
        check('a network that has one keeps it', rows(known.group(1)) == before, (known.group(1), before))
    ask("1' or 1=1")
    sh("content delete --uri content://telephony/carriers --where \"numeric='%s'\"" % new)


BLOCKED = re.compile(r"wi[-\u2011\u2010]?fi|hotspot|tether|mobile data|data (usage|saver|warning)|cellular data|\bvpn\b|private dns|developer options"
                     r"|usb debugging|wireless debugging|erase all|factory reset|unknown apps|add account|add a user|guest|private space|google play(?! system update licen)|google account|chrome|youtube|browser|(?<!network & )internet", re.I)
# "this is blocked" is what they may say
SAYS_NO = re.compile(r"blocked by|not allowed|isn.t available|not available|unavailable|can.t (use|change)|restricted|don.t have permission|contact your", re.I)


def look_at(starts):
    """opens each of these as root (which may open anything) and says what is on the screen then: {start: (front, texts)}"""
    open('starts', 'w', newline='\n').write('\n'.join(starts) + '\n')
    run('push', 'starts', '/data/local/tmp/starts'); run('push', 'tests/editions/doors.sh', '/data/local/tmp/doors.sh')
    out = {}
    for b in sh('sh /data/local/tmp/doors.sh /data/local/tmp/starts', 1500).split('@@@ ')[1:]:
        head, _, rest = b.partition('\n')
        out[head.strip()] = ((re.search(r'topResumedActivity.*', rest) or [''])[0], [html.unescape(t) for t in re.findall(r' text="([^"]+)"', rest)])
    check('all of them were tried', len(out) == len(set(starts)), (len(out), len(set(starts))))
    return out


ACTIONS = """android.settings.WIFI_SETTINGS android.settings.WIFI_IP_SETTINGS android.settings.WIRELESS_SETTINGS android.settings.DATA_ROAMING_SETTINGS
android.settings.NETWORK_OPERATOR_SETTINGS android.settings.APN_SETTINGS android.settings.DATA_USAGE_SETTINGS android.settings.MOBILE_DATA_USAGE android.settings.VPN_SETTINGS
android.settings.TETHER_SETTINGS android.settings.AIRPLANE_MODE_SETTINGS android.settings.PRIVATE_DNS_SETTINGS android.settings.CAST_SETTINGS android.settings.WIFI_ADD_NETWORKS
android.settings.panel.action.INTERNET_CONNECTIVITY android.settings.panel.action.WIFI android.settings.NETWORK_PROVIDER_SETTINGS android.net.wifi.PICK_WIFI_NETWORK
android.settings.APPLICATION_DEVELOPMENT_SETTINGS android.settings.ADD_ACCOUNT_SETTINGS android.settings.SYNC_SETTINGS android.settings.MANAGE_UNKNOWN_APP_SOURCES
android.settings.USER_SETTINGS android.settings.PRIVACY_SETTINGS android.settings.BACKUP_AND_RESET_SETTINGS android.settings.SYSTEM_UPDATE_SETTINGS com.android.settings.TETHER_PROVISIONING_UI
android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS android.settings.ADVANCED_MEMORY_PROTECTION_SETTINGS android.intent.action.SAFETY_CENTER android.settings.SECURITY_SETTINGS
android.settings.APP_SEARCH_SETTINGS android.settings.CONDITION_PROVIDER_SETTINGS android.settings.WEBVIEW_SETTINGS android.settings.BLUETOOTH_SETTINGS
android.intent.action.MANAGE_NETWORK_USAGE android.intent.action.CREATE_SHORTCUT android.intent.action.SET_WALLPAPER android.intent.action.ASSIST android.intent.action.WEB_SEARCH
android.settings.LOCALE_SETTINGS android.settings.MANAGE_DEFAULT_APPS_SETTINGS android.settings.NOTIFICATION_SETTINGS""".split()


# what another app may still ask for: these have to stay open (Settings itself first tries a page for large screens, which is off)
WELCOME = 'android.settings.DISPLAY_SETTINGS android.settings.SOUND_SETTINGS android.settings.ACCESSIBILITY_SETTINGS'.split()


# pages by their class, the way the search and other pages open them. The last one has to open, or this shows nothing
CLASSES = """wifi.ConfigureWifiSettings network.NetworkProviderSettings wifi.tether.WifiTetherSettings network.tether.TetherSettings datausage.DataUsageSummary
datausage.DataUsageList datausage.BillingCycleSettings vpn2.VpnSettings network.PrivateDnsSettings accounts.AccountDashboardFragment users.UserSettings
development.DevelopmentSettingsDashboardFragment development.AdbWirelessDebuggingFragment system.ResetDashboardFragment display.DarkModeSettingsFragment""".split()


def switches():
    """whoever gets to a switch, or types what a switch does: nothing connects"""
    online = lambda: re.search(r'mDataConnectionState=2', sh('dumpsys telephony.registry'))
    sh('svc data enable; settings put global mobile_data 1; settings put global mobile_data1 1'); time.sleep(12)
    check('mobile data that is switched on connects nothing', not online() and not net(), sh('dumpsys telephony.registry | grep mDataConnectionState'))
    sh('svc data disable')
    said = sh('cmd wifi start-softap f25test open 2>&1; sleep 3; cmd wifi status | head -3; cmd wifi stop-softap 2>&1')
    check('and nothing goes through a hotspot', '-j REJECT' in sh('iptables -w -S f25fwd'), said)


def break_out():
    """every way around the blocks of the kosher phone that a person, a shortcut or another app could take"""
    build_number()
    switches()
    check('no shortcut on the icon of the settings', not shortcuts(), shortcuts())
    makers = sh('cmd package query-activities --brief --user 0 -a android.intent.action.CREATE_SHORTCUT | grep /').split()
    check('no widget that is a shortcut into the settings', not [m for m in makers if 'com.android.settings/' in m], makers)
    others = sh("dumpsys package resolvers receiver | sed -n '/android_secret_code:/,/^      [a-z_]*:$/p' | grep /")
    left = {m for m in re.findall(r'[\w.]+/[\w.$]+', others)}
    for p in {m.split('/')[0] for m in left}:                 # a receiver that is switched off is still in that list
        off = set(re.findall(r'^ +([\w.$]+)$', ''.join(re.findall(r'disabledComponents:\n((?: +[\w.$]+\n)+)', sh('dumpsys package ' + p))), re.M))
        left = {m for m in left if m.split('/')[0] != p or (p if m.split('/')[1][0] == '.' else '') + m.split('/')[1] not in off}
    check('no other code of the dialer', left == {PKG + '/.EditionReceiver'}, left)
    check('the switch of the Wi-Fi chip is closed', sh('stat -c %a /dev/wmtWifi').strip() == '0', sh('ls -l /dev/wmtWifi'))
    check('nothing goes through the phone to another one', '-j REJECT' in sh('iptables -w -S f25fwd') and 'f25fwd' in sh('iptables -w -S oem_fwd; iptables -w -S FORWARD'))
    check('a new SIM begins without mobile data', sh('getprop ro.com.android.mobiledata').strip() == 'false')
    # apps that are hidden must not be in the list of all apps either
    apps = walk('-a android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS', 14)
    shot('x-all-apps')
    print('all apps:', apps)
    print(sh('grep chrome /data/system/f25/hidden; pm list packages --user 0 | grep -i chrome; pm list packages -u --user 0 | grep -i chrome;'
             ' dumpsys package com.android.chrome | grep -E "User 0|versionName|codePath|hidden"; dumpsys webviewupdate | head -20'))
    GONE = {'Google Play Store', 'Chrome', 'YouTube', 'Google', 'Play Store', 'Google Play services', 'Gmail', 'Maps', 'Photos', 'Drive', 'Camera', 'Google Services Framework'}
    check('no hidden app in the list of apps', not GONE & set(apps), apps)
    # and with the apps of the system, which the menu of that page adds
    sh('am force-stop com.android.settings; am start -W -a android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS'); time.sleep(4)
    menu = re.search(r'content-desc="More options"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',
                     sh('uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; cat /data/local/tmp/ui.xml'))
    if menu:
        x0, y0, x1, y1 = (int(v) for v in menu.groups())
        sh('input tap %d %d' % ((x0 + x1) // 2, (y0 + y1) // 2)); time.sleep(1.5)
    check('the menu that shows the apps of the system', bool(menu) and tap('Show system', 0), texts())
    time.sleep(2)
    apps = walk(most=60)
    shot('x-all-system')
    print('with the system:', apps)
    check('nor after "show system"', len(apps) > 40 and not GONE & set(apps), (len(apps), sorted(GONE & set(apps))))
    # every page of the settings that has a door to the outside
    sys.path.insert(0, 'scripts')
    import glob
    import settings_parts
    aapt = sorted(glob.glob(os.environ['ANDROID_HOME'] + '/build-tools/*/aapt2'))[-1]
    tree = subprocess.run([aapt, 'dump', 'xmltree', 'settings-orig.apk', '--file', 'AndroidManifest.xml'], capture_output=True).stdout.decode('utf-8', 'replace')
    doors = ["-n 'com.android.settings/%s'" % n for n, out in settings_parts.activities(tree) if out]
    half = os.environ.get('F25_HALF')
    if half:
        doors = doors[int(half)::2]
    by_class = ["-n com.android.settings/.SubSettings --es :settings:show_fragment com.android.settings." + c for c in CLASSES]
    asks = [] if half == '1' else by_class + ['-a ' + a for a in WELCOME + ACTIONS] + ['-a android.intent.action.VIEW -d https://www.example.com', '-a android.intent.action.VIEW -d market://details?id=x']
    print(len(doors), 'doors,', len(asks), 'requests')
    crashes()
    bad_pages = []
    seen = look_at(asks + doors)
    sh('logcat -b crash -c')                                  # many pages expect more than their name, and stop
    if half != '1':
        opened = [c for c, b in zip(CLASSES, by_class) if 'com.android.settings/' in seen[b][0]]
        check('no page opens by its class', opened == CLASSES[-1:], opened)
        away = [a for a in WELCOME if 'com.android.settings/' not in seen['-a ' + a][0]]
        check('and what is not blocked opens when another app asks for it', not away, away)
    for start, (on, said) in seen.items():
        if 'NetworkTransparencyActivity' in on:               # of Google's services: tells how much they used, and leads nowhere
            continue
        hits = [t for t in said if BLOCKED.search(t)]
        no = [t for t in said if SAYS_NO.search(t)]
        where = (re.search(r'[\w.]+/[\w.$]+', on) or [''])[0]
        if hits:
            print('  ', 'says no' if no else 'LOOK', start, '|', where, '|', hits[:8], '|', said[:12])
            if not no and 'launcher' not in where:
                bad_pages.append((start, where, hits[:4]))
    check('no page shows anything that is blocked', not bad_pages, bad_pages)
    for i, (start, where, hits) in enumerate(bad_pages[:25]):
        sh('input keyevent HOME; am start ' + start); time.sleep(2.5)
        shot('x-page-%02d' % i)
        print('picture %02d: %s' % (i, start))
    sh('logcat -b crash -c')
    r = restrictions()
    check('all of it is still in force', {'no_config_wifi', 'no_debugging_features', 'no_install_apps'} <= r and not net(), r)


def installed(p):
    return bool(sh('pm path ' + p).strip())


def put_app(file, name):
    """installs a file on the page for it: what the page says in the end"""
    check('the file is found: ' + file, until(lambda: find(file, False), 25), texts())
    tap(file, 2, False)
    check('it says which app it is: ' + name, until(lambda: find(name, False), 25), texts())
    shot('i-ask-' + name.split()[-1])
    tap('Install', 0)
    return until(lambda: [t for t in texts() if 'was installed' in t or 'could not' in t], 60)


def codes():
    """all four codes on the kosher phone, wrong ones, and a code that is called"""
    lock = lambda: sh('cat /data/system/f25/tries')
    # installing
    for f in ('sample', 'browser'):
        run('push', 'sample/%s.apk' % f, '/sdcard/Download/%s.apk' % f)
    sh('am start -W -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/sample.apk 2>&1'); time.sleep(3)
    shot('i-0-blocked')
    check('no file can be installed without the code', not installed('org.f25.sample'), front())
    dial(APPS)
    check('the code opens the page for installing', until(lambda: 'InstallActivity' in front(), 15), front() + sh('logcat -d -s f25ed | tail -5; tail -20 /data/local/tmp/ed_request.log'))
    print(sh('logcat -d -s f25ed | grep "looked at" | tail -2'))
    time.sleep(2); shot('i-1-page')
    print('installing:', put_app('sample.apk', 'Sample app'))
    check('the app is installed', installed('org.f25.sample'), sh('logcat -d -s f25ed | tail -4'))
    shot('i-2-done'); tap('OK', 0)
    said = put_app('browser.apk', 'Sample browser')
    check('it says that a browser stays blocked', any('blocked' in t for t in said or []),
          str(said) + sh('grep browser /data/system/f25/hidden /data/system/f25/allowed; pm list packages org.f25; grep -nE "sample|f25.browser|why=" /data/local/tmp/ed_request.log | tail -40'))
    tap('OK', 0)
    shot('i-3-page')
    hebrew(PKG); until(lambda: find('סיום וחסימה מחדש'), 10); time.sleep(2); shot('h-install'); hebrew(PKG, False)
    check('the button that ends it', tap('Finish and block again', 6))
    check('then installing is blocked again', until(lambda: {'no_install_apps', 'no_usb_file_transfer', 'no_physical_media'} <= restrictions(), 20), restrictions())
    icons = sh('cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep / ')
    check('the new app has an icon, the browser has none', 'org.f25.sample' in icons and 'org.f25.browser' not in icons, icons)
    check('and it has no network', not net('org.f25.sample'))
    before, other = wait_restart()
    run('reboot', timeout=20); time.sleep(5)
    check('a restart', until(other, 90, 2) and booted()); time.sleep(3)
    icons = sh('cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep / ')
    check('it stays', 'org.f25.sample' in icons and 'org.f25.browser' not in icons, icons)
    crashes()
    # the developer options: until the next start
    dial(DEV)
    check('the code opens the developer options', until(lambda: 'no_debugging_features' not in restrictions(), 20))
    sh('am start -W -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS'); time.sleep(3); shot('v-developer')
    check('their page opens', any('USB debugging' in t or 'developer options' in t.lower() for t in texts()), texts())
    before, other = wait_restart()
    run('reboot', timeout=20); time.sleep(5)
    check('one more restart', until(other, 90, 2) and booted()); time.sleep(5)
    check('they are closed again', 'no_debugging_features' in restrictions() and sh('settings get global development_settings_enabled').strip() == '0')
    # the reset: Android's page
    dial(RESET)
    check("the code of the reset opens Android's page", until(lambda: any('erase' in t.lower() for t in texts()), 20), (front(), texts()))
    shot('r-reset')
    sh('input keyevent BACK; input keyevent HOME')
    # written from the other side, and called
    dial(MENU, called=True)
    check('a code that is called opens the menu', until(lambda: 'Edition' in front(), 20), front() + sh('dumpsys package org.f25.settings | grep OUTGOING; logcat -d -s f25ed Telecom:I | tail -12'))
    shot('d-menu')
    check('and there is no call', 'mCallState=0' in sh('dumpsys telephony.registry | grep -m1 mCallState'), sh('dumpsys telephony.registry | grep mCallState'))
    calls = sh('content query --uri content://call_log/calls --projection number')
    check('and it is not in the list of calls', MENU not in calls, calls)
    sh('input keyevent BACK'); time.sleep(2)
    # somebody guesses
    for i in range(5):
        dial('90%d' % i)
    check('five wrong codes are counted', 'n=5' in lock(), lock())
    dial(MENU)
    time.sleep(2); shot('l-locked')
    check('then the right one waits too', 'Edition' not in front(), front())
    sh('mv /data/system/f25/tries /data/local/tmp/')
    dial(MENU)
    check('and later it opens the menu', until(lambda: 'Edition' in front(), 20), front())


def no_questions():
    # (from the lines "START u0": a real phone writes no window events. And some page has to be in it, or nothing was looked at)
    began = sorted(set(re.findall(r'START u0 .*?cmp=([\w.]+/[\w.$]+)', sh('logcat -b system,main -d'))))
    print('   pages since the start:', began)
    check('the pages of this start are known', began)
    check("Google's questions did not come up", not [x for x in began if 'setupwizard' in x], began)


def erase(before, other, kosher=False):
    """what the recovery of a real phone does (the emulator has none): everything in the phone goes, except what is not in /data"""
    sh('stop; for d in /data/* /data/.[a-z]*; do case "$d" in /data/gsi|/data/lost+found) ;; *) rm -rf "$d" 2> /dev/null ;; esac; done; ls -A /data; sync', 90)
    sh('(sleep 1; echo b > /proc/sysrq-trigger) > /dev/null 2>&1 &'); time.sleep(8)
    if kosher:                                            # it closes everything behind a page of its own, and restarts
        check('it comes up', until(other, 200, 2))
        before, other = wait_restart()
        seen = until(lambda: 'Edition' in front() and front(), 240, 2)
        shot('w-closing')
        check('nothing is seen until it is closed', seen, front())
        def over():                                       # the key of the recent apps, and the shade
            sh('input keyevent KEYCODE_APP_SWITCH; cmd statusbar expand-notifications'); time.sleep(1.5)
            return front(), sh('dumpsys window | grep mCurrentFocus').strip()
        what = []
        check('and nothing can be opened over it', until(lambda: what.append(over()) or ('Edition' in what[-1][0] and 'Edition' in what[-1][1]), 40, 1), what[-3:])
        shot('w-over')
        no_questions()
        check('then it restarts', until(other, 300, 3))
    check('it is up', until(other, 200, 3) and booted(300))
    no_questions()
    check('everything was erased', not sh('ls /data/local/tmp/was-here 2> /dev/null').strip(), sh('ls -la /data/local/tmp'))
    time.sleep(10)


def wipe():
    """a real factory reset, by its code: the phone comes back as the same kosher phone"""
    dial(RESET)
    check("Android's page of the reset", until(lambda: any('erase' in t.lower() for t in texts()), 20), (front(), texts()))
    sh('touch /data/local/tmp/was-here')
    kept = sh('grep " /mnt/vendor/nvcfg " /proc/mounts; ls -la /metadata/f25test/f25')
    check('the choice is kept outside of what is erased', 'nvcfg' in kept and 'edition' in kept, kept + sh('dmesg | grep -iE "f25test|nvcfg" | tail -5'))
    before, other = wait_restart()
    for i in range(2):
        b = until(lambda: find('Erase all data') or find('ERASE ALL DATA'), 10)
        shot('w-%d' % i)
        last = [x for t, c, x in nodes() if t.lower() == 'erase all data']
        if last:
            b = max(last, key=lambda x: x[1])
            sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)); time.sleep(3)
    shot('w-pressed')
    print(sh('logcat -d | grep -iE "MasterClear|RecoverySystem|FactoryReset|rebootWipe" | tail -12'))
    check('Android begins to erase the phone', until(lambda: 'FACTORY RESET' in sh('logcat -d -s MasterClear'), 20))
    erase(before, other, kosher=True)
    check('its home screen is the usual one', until(lambda: 'auncher' in front(), 60), front())
    print(sh('logcat -d -s f25ed | tail -12; ls -la /data/system/f25 /mnt/vendor/nvcfg/f25'))
    shot('w-after')
    check('it is the same kosher phone', 'edition 4' in sh('sh /system/bin/f25ed.sh show') and {'no_config_wifi', 'no_install_apps', 'no_debugging_features'} <= restrictions() and hidden(), (restrictions(), hidden()))
    check('and it has no network', not net())
    check('an empty phone speaks Hebrew', re.search(r'config:.*-(iw|he)-', sh('am get-config')), sh('am get-config | head -1; getprop persist.sys.locale; logcat -b all -d | grep f25ed | head -5'))
    # flashed by the computer: erased as well, but with the word that this is a new phone (flasher/data/make_fresh.sh)
    run('push', 'fresh.img', '/data/local/tmp/fresh.img')
    look = sh('mkdir -p /mnt/fresh; mount -t ext4 -o loop,ro /data/local/tmp/fresh.img /mnt/fresh; ls -laZR /mnt/fresh; umount /mnt/fresh')
    print(look)
    check('the word is in the image that the computer writes', re.search(r'metadata_file:s0 +\d+ .*new', look) and look.count('metadata_file') >= 5, look)
    check('and the place for a key', re.search(r'metadata_file:s0 +4096 .*key', look), look)
    # ... which is written into it when the computer kept what was on the phone (flasher/src/Back.cs)
    mine = os.path.expanduser('~/.android/adbkey')            # adb does not always leave the public half beside it: Back.Key asks for it too
    if not os.path.exists(mine): subprocess.run(['adb', 'keygen', mine], timeout=60)
    key = subprocess.run(['adb', 'pubkey', mine], capture_output=True, text=True, timeout=60).stdout.split()[0]
    with open(OUT + '/key', 'w', newline='\n') as f:
        f.write(key + ' shop\n' + '-' * 3000 + '\n')
    run('push', OUT + '/key', '/data/local/tmp/key')
    sh('mkdir -p /metadata/f25; cp /data/local/tmp/key /metadata/f25/key; touch /metadata/f25/new')
    erase(*wait_restart())
    shot('w-back')
    check('the phone waits for what was on it', until(lambda: any('מחזיר את מה שהיה בטלפון' in t for t in texts()), 60), (front(), texts()))
    keys = sh('ls -lZ /data/misc/adb/adb_keys; cut -c1-20 /data/misc/adb/adb_keys; wc -l < /data/misc/adb/adb_keys')
    check('that computer alone is let in', key[:20] in keys and 'adb_keys_file' in keys and 'system shell' in keys and keys.strip().split()[-1] == '1', keys)
    check('it says that it is ready', until(lambda: 'ready' in sh('getprop debug.f25.back'), 90), sh('getprop debug.f25.back; ls /data/system/f25; logcat -d -s f25ed | tail -5'))
    check('debugging is on for it', '1' == sh('settings get global adb_enabled').strip() and 'adb' in sh('getprop persist.sys.usb.config'), sh('getprop persist.sys.usb.config'))
    T = '/data/local/tmp/f25back'
    sh('mkdir -p ' + T); run('push', 'back.apk', T + '/back.apk'); run('push', 'flasher/phone/back.sh', T + '/back.sh')
    rows = {'contacts': '{"rows":[{"mimetype":"vnd.android.cursor.item/name","data1":"ישראל כהן"},{"mimetype":"vnd.android.cursor.item/phone_v2","data1":"0501234567","data2":"2"}]}\n',
            'sms': '{"address":"0501234567","date":"1700000000000","type":"1","read":"1","body":"שלום"}\n{"address":"0501234567","date":"1700000001000","type":"2","read":"1","body":"תודה"}\n',
            'calls': '{"number":"0501234567","date":"1700000000000","type":"1","duration":"5"}\n'}
    for k, l in rows.items():
        with open(OUT + '/' + k, 'w', encoding='utf8', newline='\n') as f:
            f.write(l)
        run('push', OUT + '/' + k, T + '/' + k)
        said = sh('chown -R shell:shell %s; su 2000 sh %s/back.sh put-rows %s' % (T, T, k))
        check('%s go into a new phone of ours' % k, 'ok %d' % l.count('\n') in said, said)
    said = sh('su 2000 sh %s/back.sh look' % T)
    check('and are there', all(x in said for x in ('contacts=1', 'sms=2', 'calls=1')), said)
    n = subprocess.run(['adb', 'exec-in', 'su 2000 sh -c "echo DCIM > %s/p.list; sh %s/back.sh put p"' % (T, T)], input=b'f25\n' + TAR(), capture_output=True, timeout=60)
    check('a picture too', until(lambda: sh('cat /storage/emulated/0/DCIM/f25/1.txt %s/rc' % T).split() == ['picture', '0'], 20), (n.stderr, sh('ls -la /storage/emulated/0/DCIM; cat %s/rc' % T)))
    sh('rm -rf ' + T)
    check('nobody chooses in the middle of it', not any('טלפון רגיל' in t for t in texts()), texts())
    sh('su 2000 setprop debug.f25.back done')
    check('when it is done the choice comes', until(lambda: any('טלפון רגיל' in t for t in texts()), 30), texts())
    shot('w-new')
    left = sh('ls /data/misc/adb/adb_keys /data/system/f25/back /metadata/f25/key 2> /dev/null; getprop debug.f25.back; settings get global adb_enabled; getprop persist.sys.usb.config')
    check('and no computer is let in any more', left.split() in (['over', '0'], ['over', '0', 'none']), left)      # Android itself may make the last one empty
    check('a phone that was flashed asks which phone it will be', until(lambda: 'Edition' in front(), 60), front())
    check('and nothing is blocked yet', 'no_config_wifi' not in restrictions(), restrictions())
    check('the word is used once', not sh('ls /metadata/f25/new 2> /dev/null').strip())


def TAR():
    import io, tarfile
    b = io.BytesIO()
    with tarfile.open(fileobj=b, mode='w') as t:
        i = tarfile.TarInfo('DCIM/f25/1.txt'); i.size = 8; t.addfile(i, io.BytesIO(b'picture\n'))
    return b.getvalue()


def crashes():
    x = sh('logcat -d -b crash -v brief')
    who = {}
    for m in re.finditer(r'Process: ([\w.:]+), PID.*\n.*?: (.*)', x):
        who.setdefault(m.group(1), m.group(2).strip())
    own = re.findall(r'(?:.*\n){1}.*Process: .*\n(?:.*\n){0,24}', x)
    check('no app crashes', not who, who)
    print('\n'.join(own[:2]))
    sh('logcat -b crash -c')


def main():
    global KIND
    helped = KIND == 'rescue'
    if helped:
        KIND = 'custom'
    check('first start', booted(300), sh('logcat -d -s f25ed | tail'))
    ok = until(lambda: 'Edition' in front(), 60)
    check('the choice is on the screen', ok, front())
    if KIND in FETCHED:
        if SWITCH:
            shutil.copy('filter/manager/kosherplay1.apk', 'filter/kosherplay1.apk')
            run('push', 'filter/f25-filter.good', '/data/local/tmp/f25-filter.good')
        serve()
        run('push', 'filter/%s.good' % FETCHED[KIND][1], '/data/local/tmp/%s.good' % FETCHED[KIND][1])
        if not REAL:
            # a new phone knows no network; this one would join its own as soon as Wi-Fi is on
            sh('cmd wifi list-networks | while read -r id rest; do case "$id" in [0-9]*) cmd wifi forget-network $id < /dev/null ;; esac; done;'
               'svc data disable; cmd wifi set-wifi-enabled disabled')
    time.sleep(3)
    shot('1-first')
    sh('input keyevent HOME'); time.sleep(2); sh('input keyevent BACK'); time.sleep(2)
    check('home and back do not leave it', 'Edition' in front(), front())
    if not choose(KIND):
        return
    time.sleep(8)
    shot('8-after')
    if KIND in ('media', 'kosher'):
        sh('input swipe 320 800 320 200 200'); time.sleep(3)
        shot('8-drawer')
        sh('input keyevent HOME')
    check('the choice is gone', 'Edition' not in front(), front())
    if helped:
        rescue()
        return
    if SWITCH:
        switch()
        crashes()
        return
    blocks(KIND)
    if MORE:
        {'break': break_out, 'codes': codes, 'wipe': wipe}[MORE]()
        crashes()
        return
    if KIND != 'filter':
        pages(KIND)
    if KIND == 'media':
        if not QUIET:
            player()
        crashes()
    elif KIND in ('open', 'kosher'):
        check('no player here', 'PlayerActivity' not in sh('cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER'))

    if KIND != 'open':
        r, h = restrictions(), hidden()
        before, other = wait_restart()
        run('reboot', timeout=20); time.sleep(5)
        check('a restart', until(other, 90, 2) and booted())
        time.sleep(3)
        check('after a restart the same is blocked', restrictions() == r and hidden() == h, (sorted(restrictions() ^ r), set(hidden()) ^ set(h)))
        crashes()
        if KIND == 'media':
            messages()
        if KIND in ('media', 'kosher'):
            every_app()
            search_settings()

    crashes()

    if KIND == 'open':
        build_number()
        access_point()
    # the codes, typed in the dialer
    dial('13579')
    check('a wrong code opens nothing', 'Edition' not in front(), front())
    if KIND not in ('open', 'filter'):
        dial('4636')
        check("Android's own page with a switch for mobile data is closed", not re.search('RadioInfo|Testing', front()), front())
    if KIND != 'open':
        dial(DEV)
        ok = until(lambda: 'no_debugging_features' not in restrictions(), 15)
        check('the second code opens the developer options', ok)
        if not ok:
            shot('9-dialled')
            trace()
        dial(DEV)
        check('and closes them', until(lambda: 'no_debugging_features' in restrictions(), 15))
    dial(MENU)
    opened = until(lambda: 'Edition' in front(), 15)
    check('the first code opens the menu', opened, front() + sh('logcat -d -s f25ed | tail -5'))
    time.sleep(2)
    shot('9-menu-again')
    crashes()
    if not opened:
        return
    self_check(KIND)
    crashes()
    if KIND == 'open':
        return
    if KIND == 'filter':
        sh('input keyevent HOME')
        after_reset()
        crashes()
        check('it is still the manager', owner())
        dial(MENU)
        check('the menu once more', until(lambda: 'Edition' in front(), 15), front()); time.sleep(3)
        if choose('open'):
            time.sleep(5)
            check('the choice of a regular phone lets the filter go', not owner() and not there(), sh('dpm list-owners; pm path com.filterphone.app; logcat -d -s f25ed | tail'))
            check('with everything that it had set', 'no_config_vpn' not in rules() and is_here(HIDES) and not stops() and not certificates(), (restrictions(), certificates()))
        crashes()
        return
    if KIND == 'store':
        new_number()
        after_reset()
        sh('am force-stop com.shapsplus.kmarket; logcat -c; am start -W -n com.shapsplus.kmarket/.bootact.LoadingActivityDefault')
        shop_page('77', 'after the reset')
        a_day_later()
        crashes()
    dial(MENU)                                        # its ten minutes may be over by now
    check('the menu once more', until(lambda: 'Edition' in front(), 15), front())
    if choose('open'):
        time.sleep(5)
        shot('10-open-again')
        r = restrictions()
        lost = set(sh('pm list packages -u --user 0').split()) - set(sh('pm list packages --user 0').split())
        check('no app stayed hidden', not lost, lost)
        # if Android had forgotten at the restart that an app was shown again (it did once)
        said = sh('logcat -d -s f25ed | grep "still closed"')
        check('nothing was closed any more after the restart', not said and not sh('ls /data/system/f25/look 2>/dev/null').strip(), said)
        check('no page of the settings stayed closed', settings_off() <= OFF_AT_FIRST, settings_off() - OFF_AT_FIRST)
        sh('pm hide --user 0 com.android.chrome; echo 1 > /data/system/f25/look; sh /system/bin/f25ed.sh boot', 90)
        check('a browser that is hidden after the restart comes back', sh('pm path --user 0 com.android.chrome').strip(), sh('logcat -d -s f25ed | tail -4'))
        if KIND == 'store':                               # the shop went with its edition. Installed by hand it signs up as on any other phone
            check('the shop is gone', not there())
            print(run('install', 'filter/kosherplay1.apk'))
            sh('logcat -c; am start -W -n com.shapsplus.kmarket/.bootact.LoadingActivityDefault'); time.sleep(2)
            check('an open phone has no page without a payment', signed_up() and 'way=pay' in sh('logcat -d -s standin'), sh('logcat -d -s standin; ls -l /dev/f25ed.fk'))
        check('back to an open phone', not hidden() and not (r & {'no_config_wifi', 'no_install_apps', 'no_safe_boot'}), (hidden(), r))
        # (the shop blocks no data, so nobody touched it: it is still off since this test took the internet away)
        check('mobile data is on again', KIND == 'store' or '1' in mobile_data(), sh('settings list global | grep mobile_data; logcat -d -s f25ed | tail -5'))
        began = time.time()                           # Wi-Fi was only just switched on again and has to connect first
        # on the screen: Android itself gives no network to an app in the background (APP_BACKGROUND in dumpsys netpolicy)
        opened = sh('am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p com.android.chrome 2>&1'); time.sleep(8)
        shot('10-chrome')
        fine = 'com.android.chrome' in front()
        if not fine:
            print(front(), sh('pm list packages --user 0 com.android.chrome; echo "switched off:"; pm list packages -d; dumpsys package com.android.chrome | grep -E "User 0|lastDisabled|versionName|hidden|enabled"; '
                              'logcat -d | grep -E "f25ed|com.android.chrome" | grep -vE "avc|dex2oat" | cut -c1-220 | tail -40'))
        check('the browser opens again', fine, opened)
        again = until(net, 60)
        if not again:
            uid = re.search(r'(?:appId|userId)=(\d+)', sh('dumpsys package com.android.chrome')).group(1)
            print(sh('iptables -w -S f25net; ip6tables -w -S f25net; cat /data/system/f25/off; cmd wifi status | head -2; dumpsys netpolicy | grep "UID=%s"' % uid))
        sh('input keyevent HOME')
        check('apps have a network again', again)
        pages('open')
        print('   the network came %.0f s after the look at the open phone' % (time.time() - began))


try:
    main()
except Exception as e:                                # what was found so far still has to be shown
    bad.append(repr(e))
    print('FAIL', repr(e))
print(sh('logcat -d -s f25ed AndroidRuntime:E | tail -40'))
print('%d failed: %s' % (len(bad), bad))
sys.exit(1 if bad else 0)
