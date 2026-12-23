#!/usr/bin/env python3
"""Tries one edition from start to end on an emulator: the first start, the choice on the screen, the restart, what is
really blocked, the codes in the dialer, and the way back to an open phone. usage: run.py open|filter|custom|media|quiet|kosher|rescue OUT_DIR
"media" is the kosher phone with a player and with text messages, "quiet" the same without them.
"filter" gets a stand-in filter from this computer (stand-in/build.sh, folder "filter"), "rescue" hides something Android cannot start without, and the phone has to help itself."""
import html
import os
import re
import subprocess
import sys
import time

KIND, OUT = sys.argv[1], sys.argv[2]
QUIET = KIND == 'quiet'
if QUIET:
    KIND = 'media'
REAL = os.environ.get('F25_REAL') == '1'                 # the real filter instead of the stand-in (filter-real.yml)
os.makedirs(OUT, exist_ok=True)
MENU, DEV = '45678', '98765'
PKG = 'org.f25.settings'
TITLES = {'open': 'טלפון רגיל', 'filter': 'מסונן עם פילטרפון', 'custom': 'מותאם אישית', 'media': 'כשר עם נגן ומצלמה', 'kosher': 'כשר לגמרי'}
# only the first start speaks Hebrew on this emulator; the menu that the code opens is in its own language
ENGLISH = {'טלפון רגיל': 'Regular phone', 'כן, להגדיר': 'Yes, set it', 'המשך': 'Next', 'תיקיות': 'Folders'}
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
    open('%s/%s-%s.png' % (OUT, 'quiet' if QUIET else KIND, name), 'wb').write(b)


def nodes():
    # it gives up on a page that moves all the time (a player that plays): never take the page from before for this one
    for _ in range(2):
        x = sh('rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; cat /data/local/tmp/ui.xml 2> /dev/null')
        if '<node' in x:
            break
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
    for _ in range(scrolls + 1):
        b = find(text, exact) or text in ENGLISH and find(ENGLISH[text], exact)
        if b:
            sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
            time.sleep(1)
            return True
        sh('input swipe 320 700 320 300 300')
        time.sleep(0.7)
    return False


def front():
    return sh('dumpsys activity activities | grep -m1 topResumedActivity')


def booted(seconds=240):
    ok = until(lambda: sh('getprop f25.test.booted').strip() == '1' and sh('getprop sys.boot_completed').strip() == '1', seconds, 2)
    run('root')
    run('wait-for-device', timeout=30)
    return ok


def wait_restart():
    before = sh('cat /proc/sys/kernel/random/boot_id').strip()
    def other():
        now = sh('cat /proc/sys/kernel/random/boot_id', 10).strip()
        return len(now) > 20 and now != before
    return before, other


def restrictions():
    return set(re.findall(r'no_\w+', sh('dumpsys user | sed -n "/Restrictions:/,/Effective/p" | head -60')))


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


def dial(code):
    """as a person does it: with the keys on the dialer's screen (typed text does not reach its field)"""
    sh('am force-stop com.google.android.dialer; input keyevent HOME')
    time.sleep(2)                                        # or the home screen comes after the dialer, and covers it
    sh('am start -a android.intent.action.DIAL')
    keys = {}
    for _ in range(10):
        time.sleep(1)
        keys = {t: b for t, c, b in nodes() if t in tuple('0123456789*#')}
        if len(keys) == 12:
            break
    check('the keys of the dialer', len(keys) == 12, sorted(keys))
    for c in '*#*#%s#*#*' % code:
        if c in keys:
            b = keys[c]
            sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
    time.sleep(3)


def trace():
    """where a dialled code got lost"""
    print(sh('logcat -d -v brief | grep -iE "secret|f25ed|EditionRec|BroadcastQueue.*f25|SpecialChar|org.f25" | grep -vE "am_|chatty" | tail -25'))
    print(sh('ls -la /data/user_de/0/org.f25.settings/files; cat /data/user_de/0/org.f25.settings/files/edition; tail -30 /data/local/tmp/ed_request.log; ps -A | grep -c f25test'))
    print(sh('dumpsys package org.f25.settings | grep -A3 android_secret_code; dumpsys package org.f25.settings | grep -m2 "stopped="'))


def choose(kind, codes):
    check('card "%s" is there' % TITLES[kind], tap(TITLES[kind]))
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
    if codes:
        shot('4-codes')
        fields = [b for t, c, b in nodes() if c.endswith('EditText')]
        check('fields for the codes', len(fields) >= 2, fields)
        for i, code in enumerate((MENU, MENU, DEV)):
            f = [b for t, c, b in nodes() if c.endswith('EditText')]
            if i >= len(f):
                sh('input swipe 320 600 320 300 300')
                time.sleep(1)
                f = [b for t, c, b in nodes() if c.endswith('EditText')]
            b = f[min(i, len(f) - 1)]
            sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
            time.sleep(0.7)
            sh('input text ' + code)
            time.sleep(0.5)
            sh('input keyevent 111')                 # closes the keyboard
            time.sleep(0.7)
        shot('5-codes-typed')
        check('next', tap('המשך'))
    shot('6-sure')
    before, other = wait_restart()
    check('yes', tap('כן, להגדיר'))
    if kind == 'filter':
        get_filter()
    time.sleep(1)
    shot('7-working')
    ok = until(other, 90, 2)
    check('it restarted by itself', ok, sh('tail -30 /data/local/tmp/ed_request.log'))
    if not ok:
        shot('7-stuck')
        return False
    check('it came up again', booted())
    return True


def owner():
    return 'com.filterphone.app/' in sh('dpm list-owners')


def join_network():
    """one step on the way: the button of the page, or the network in its list"""
    b = find('AndroidWifi', False) or find('בחירת רשת וויי־פיי')         # the list has the button's words as its title
    if b:
        sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
    return False


def get_filter():
    """from "yes" to the filter being installed: first without internet, then with a file that somebody else signed"""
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
    check('it downloads, and refuses what another one signed', until(lambda: find('הקובץ הוא לא פילטרפון המקורי', False), 90),
          [t for t, c, b in nodes() if t] + [sh('cat /data/user_de/0/org.f25.settings/files/filter; logcat -d -s f25ed | tail -5; curl -fsSL http://10.0.2.2:8098/FilterPhone.json 2>&1 | head -c 300')])
    shot('f3-not-genuine')
    check('and installs nothing', not sh('pm path com.filterphone.app').strip() and not owner())
    run('remount')
    sh('cat /data/local/tmp/f25-filter.good > /system/etc/f25-filter')
    check('try again', tap('לנסות שוב'))


server = None


def serve():
    """the download page of the filter"""
    global server
    server = subprocess.Popen([sys.executable, '-m', 'http.server', '8098', '--directory', 'filter'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def after_reset():
    """a factory reset takes the filter away: the phone asks for it again and nothing else can be done"""
    server.kill(); server.wait()                         # or it is installed before anybody can look
    sh('pm enable --user 0 org.f25.settings/.EditionHome; settings put global device_provisioned 0; settings put secure user_setup_complete 0'); time.sleep(12)
    sh('stop'); time.sleep(3)                            # so that Android does not write again what is taken away
    sh('rm -f /data/system/device_owner_2.xml /data/system/device_policies.xml /data/system/device_policy_state.xml;'
       'rm -rf /data/app/*/com.filterphone.app-* /data/data/com.filterphone.app /data/user_de/0/com.filterphone.app; touch /data/system/f25/filter_first /data/system/f25/reset;'
       'sync')
    before, other = wait_restart()
    run('reboot', timeout=20); time.sleep(5)
    check('a restart after the reset', until(other, 90, 2) and booted())
    check('the filter is gone', not owner() and not sh('pm path com.filterphone.app').strip(), sh('dpm list-owners; pm path com.filterphone.app'))
    check('the filter is asked for', until(lambda: find('הטלפון הזה נמכר עם סינון', False), 60),
          front() + str([t for t, c, b in nodes() if t]))
    shot('f4-after-reset')
    sh('input keyevent BACK; sleep 1; input keyevent HOME'); time.sleep(2)
    check('there is no way around it', 'EditionActivity' in front(), front())
    before, other = wait_restart()
    serve()

    def goes_on():
        """without internet the phone may have left its network: then one is chosen from the list, as a person does"""
        return other() or join_network()
    check('it installs it and restarts', until(goes_on, 180, 3) and booted(), str([t for t, c, b in nodes() if t]) + sh('logcat -d -s f25ed | tail -4; cmd wifi status | head -5'))
    time.sleep(6)
    check('the filter manages the phone again', owner(), sh('dpm list-owners'))
    check('and the phone can be used', 'EditionActivity' not in front(), front())


def blocks(kind):
    r, h = restrictions(), hidden()
    print('restrictions:', sorted(r))
    print('hidden:', h)
    print(sh('/system/bin/f25ed.sh show | tr "\\n" " "'))
    check('developer options are blocked', 'no_debugging_features' in r)
    icons = sh('cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep / ').split()
    print('icons:', icons)
    if kind == 'filter':
        check('the filter manages the phone', owner(), sh('dpm list-owners'))
        check('it could set its own rules', 'no_config_vpn' in r, r)
        check('it cannot be removed', 'Success' not in sh('pm uninstall com.filterphone.app 2>&1') and sh('pm path com.filterphone.app').strip())
        sh('settings put secure user_setup_complete 1; settings put global device_provisioned 1')
        check('its page opens by itself, once', until(lambda: 'com.filterphone.app' in front(), 30), front())
        shot('f5-filter-page')
        check('nothing else is blocked', not (r & {'no_config_wifi', 'no_install_apps'}) and not h, (r, h))
        return
    if kind == 'open':
        check('nothing else is blocked', not (r & {'no_config_wifi', 'no_install_unknown_sources', 'no_install_apps', 'no_factory_reset', 'no_safe_boot'}), r)
        check('nothing is hidden', not h, h)
        check('apps have a network', net())
        return
    check('no safe mode, no second user', {'no_safe_boot', 'no_add_user'} <= r, r)
    check('no APK files', 'no_install_unknown_sources' in r, r)
    if kind == 'custom':
        check('no Wi-Fi settings', {'no_config_wifi', 'no_change_wifi_state'} <= r, r)
        check('Wi-Fi is off', 'disabled' in sh('cmd wifi status | head -1').lower(), sh('cmd wifi status | head -1'))
        check('mobile data stays free', 'no_config_mobile_networks' not in r)
        check('no store, no camera', 'com.android.vending' in h and not re.search('camera|vending', ' '.join(icons)), icons)
        check('the messages stayed', 'messaging' in ' '.join(icons), icons)
        return
    check('no internet settings', {'no_config_wifi', 'no_config_mobile_networks', 'no_config_tethering', 'no_config_vpn'} <= r, r)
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


NETWORK = 'Network & internet'


def pages(kind):
    """what is blocked is not on any page of the settings, in their search, or in the quick settings"""
    if kind in ('open', 'custom'):                        # the questions of a new phone are over; until then no settings open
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
    check('no calls over Wi-Fi there', 'Wi-Fi calling' not in ' '.join(f25), f25)
    if kind == 'custom':
        net = walk('-a android.settings.WIRELESS_SETTINGS')
        shot('s5-network')
        check('the page of networks is there', NETWORK in home, home)
        check('without Wi-Fi in it', 'SIMs' in net and not has(net, 'wi-fi', 'wi\u2011fi') and 'Internet' not in net, net)
        check('no tile for Wi-Fi, one for mobile data', not {'internet', 'wifi'} & set(got) and ('cell' in got or 'cell' not in offer), (got, offer))
        return
    check('no networks at all', not has(home, NETWORK, 'internet', 'hotspot', 'wi-fi', 'wi\u2011fi'), home)
    check('no way to reset', not has(system, 'Reset'), system)
    check('no accounts, no Google', not has(home, 'accounts', 'google'), (home, sh('settings get global f25_hide')))
    check('no field to search in', not has(home, 'search settings'), home)
    check('no tile for a network', not {'internet', 'wifi', 'cell', 'hotspot', 'vpn', 'saver', 'cast'} & set(got + offer), (got, offer))
    check('and none in the panel', 'Flashlight' in panel and not has(panel, 'internet', 'hotspot', 'mobile data', 'androidwifi'), panel)
    check('no updates from the internet', 'System updates' not in f25, f25)


def hebrew(package, on=True):
    sh("cmd locale set-app-locales %s --user 0 --locales '%s'" % (package, 'he-IL' if on else '')); time.sleep(3)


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


def search_settings():
    """the search of the settings would find the rows of pages that are gone: there is none"""
    out = sh('am start -W -a android.settings.APP_SEARCH_SETTINGS 2>&1'); time.sleep(3)
    check('no search in the settings', 'intelligence' not in front(), (out, front()))
    sh('input keyevent HOME')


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
    ok = until(lambda: 'EditionActivity' in front(), 60)
    check('the choice is on the screen', ok, front())
    if KIND == 'filter':
        serve()
        run('push', 'filter/f25-filter.good', '/data/local/tmp/f25-filter.good')
        if not REAL:
            # a new phone knows no network; this one would join its own as soon as Wi-Fi is on
            sh('cmd wifi list-networks | while read -r id rest; do case "$id" in [0-9]*) cmd wifi forget-network $id < /dev/null ;; esac; done;'
               'svc data disable; cmd wifi set-wifi-enabled disabled')
    time.sleep(3)
    shot('1-first')
    sh('input keyevent HOME'); time.sleep(2); sh('input keyevent BACK'); time.sleep(2)
    check('home and back do not leave it', 'Edition' in front(), front())
    if not choose(KIND, True):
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
    blocks(KIND)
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

    # the codes, typed in the dialer
    dial('13579')
    check('a wrong code opens nothing', 'Edition' not in front(), front())
    if KIND not in ('open', 'filter'):
        dial('4636')
        check("Android's own page with a switch for mobile data is closed", not re.search('RadioInfo|Testing', front()), front())
    dial(DEV)
    ok = until(lambda: 'no_debugging_features' not in restrictions(), 15)
    check('the second code opens the developer options', ok)
    if not ok:
        shot('9-dialled')
        trace()
        print('sent by hand:', sh('am broadcast --user 0 -a android.telephony.action.SECRET_CODE -d android_secret_code://' + DEV))
        time.sleep(4)
        check('   the same code sent by hand', 'no_debugging_features' not in restrictions())
        trace()
    dial(DEV)
    check('and closes them', until(lambda: 'no_debugging_features' in restrictions(), 15))
    dial(MENU)
    opened = until(lambda: 'EditionActivity' in front(), 15)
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
        check('the card of the open phone', tap(TITLES['open']))
        check('yes', tap('כן, להגדיר'))
        check('another choice does not remove the filter', until(lambda: find('הסינון עדיין מנהל', False) or find('The filter is still the manager', False), 20),
              [t for t, c, b in nodes() if t])
        shot('9-filter-stays')
        check('it is still the manager', owner())
        after_reset()
        crashes()
        return
    if choose('open', False):
        time.sleep(5)
        shot('10-open-again')
        r = restrictions()
        check('back to an open phone', not hidden() and not (r & {'no_config_wifi', 'no_install_apps', 'no_safe_boot'}), (hidden(), r))
        began = time.time()                           # Wi-Fi was only just switched on again and has to connect first
        again = until(net, 45)
        if not again:
            # Android itself may keep an app that was never opened away from the network: what does it say about this one?
            uid = re.search(r'(?:appId|userId)=(\d+)', sh('dumpsys package com.android.chrome')).group(1)
            print('   not in the background. bucket %s, uptime %s' % (sh('am get-standby-bucket com.android.chrome').strip(), sh('uptime').strip()))
            print(sh('iptables -w -S f25net; ip6tables -w -S f25net; cat /data/system/f25/off; cmd wifi status | sed -n -e 1p -e 5p'))
            print(sh('dumpsys netpolicy | grep -E "Restrict|Device idle|Power save|UID=%s|App idle|chain|Background" | head -40' % uid))
            print(sh('dumpsys connectivity trafficcontroller | grep -E "^ *(%s|sUid|mUid|.*MATCH) " | head -20; dumpsys connectivity trafficcontroller | grep -w %s' % (uid, uid)))
            print(sh('dumpsys battery | head -12; dumpsys deviceidle | grep -E "mState|mLightState|mForceIdle"; cmd appops get com.android.chrome RUN_ANY_IN_BACKGROUND'))
            sh('am start -W -n com.android.chrome/com.google.android.apps.chrome.Main'); time.sleep(6)
            shot('10-chrome')
            again = until(net, 45)
            sh('input keyevent HOME')
        check('apps have a network again', again)
        pages('open')
        print('   the network came %.0f s after the look at the open phone' % (time.time() - began))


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


def search_settings():
    """the search of the settings would find the rows of pages that are gone: there is none"""
    out = sh('am start -W -a android.settings.APP_SEARCH_SETTINGS 2>&1'); time.sleep(3)
    check('no search in the settings', 'intelligence' not in front(), (out, front()))
    sh('input keyevent HOME')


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
    ok = until(lambda: 'EditionActivity' in front(), 60)
    check('the choice is on the screen', ok, front())
    if KIND == 'filter':
        serve()
        run('push', 'filter/f25-filter.good', '/data/local/tmp/f25-filter.good')
        if not REAL:
            # a new phone knows no network; this one would join its own as soon as Wi-Fi is on
            sh('cmd wifi list-networks | while read -r id rest; do case "$id" in [0-9]*) cmd wifi forget-network $id < /dev/null ;; esac; done;'
               'svc data disable; cmd wifi set-wifi-enabled disabled')
    time.sleep(3)
    shot('1-first')
    sh('input keyevent HOME'); time.sleep(2); sh('input keyevent BACK'); time.sleep(2)
    check('home and back do not leave it', 'Edition' in front(), front())
    if not choose(KIND, True):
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
    blocks(KIND)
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

    # the codes, typed in the dialer
    dial('13579')
    check('a wrong code opens nothing', 'Edition' not in front(), front())
    if KIND not in ('open', 'filter'):
        dial('4636')
        check("Android's own page with a switch for mobile data is closed", not re.search('RadioInfo|Testing', front()), front())
    dial(DEV)
    ok = until(lambda: 'no_debugging_features' not in restrictions(), 15)
    check('the second code opens the developer options', ok)
    if not ok:
        shot('9-dialled')
        trace()
        print('sent by hand:', sh('am broadcast --user 0 -a android.telephony.action.SECRET_CODE -d android_secret_code://' + DEV))
        time.sleep(4)
        check('   the same code sent by hand', 'no_debugging_features' not in restrictions())
        trace()
    dial(DEV)
    check('and closes them', until(lambda: 'no_debugging_features' in restrictions(), 15))
    dial(MENU)
    opened = until(lambda: 'EditionActivity' in front(), 15)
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
        check('the card of the open phone', tap(TITLES['open']))
        check('yes', tap('כן, להגדיר'))
        check('another choice does not remove the filter', until(lambda: find('הסינון עדיין מנהל', False) or find('The filter is still the manager', False), 20),
              [t for t, c, b in nodes() if t])
        shot('9-filter-stays')
        check('it is still the manager', owner())
        after_reset()
        crashes()
        return
    if choose('open', False):
        time.sleep(5)
        shot('10-open-again')
        r = restrictions()
        check('back to an open phone', not hidden() and not (r & {'no_config_wifi', 'no_install_apps', 'no_safe_boot'}), (hidden(), r))
        began = time.time()                           # Wi-Fi was only just switched on again and has to connect first
        again = until(net, 100)
        check('apps have a network again', again)
        pages('open')
        print('   the network came %.0f s after the look at the open phone' % (time.time() - began))
        if not again:
            print(sh('iptables -w -S f25net; ip6tables -w -S f25net; cmd wifi status | head -5; cat /data/system/f25/off'))


try:
    main()
except Exception as e:                                # what was found so far still has to be shown
    bad.append(repr(e))
    print('FAIL', repr(e))
print(sh('logcat -d -s f25ed AndroidRuntime:E | tail -40'))
print('%d failed: %s' % (len(bad), bad))
sys.exit(1 if bad else 0)
