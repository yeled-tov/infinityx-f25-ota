#!/usr/bin/env python3
# The edition "KosherPlay" on an emulator with the real app from its maker's page, as a phone gets it: what it does to a phone it
# manages, before anybody signed up. Nothing is typed or sent: the app is only opened, and the phone's own pages beside it.
#   real.py new|old|probe SHOTS     probe = which pages of the settings it closes, and when; old = the phone chose it with the version before (folder "old"), and is then brought up to date
import os, re, subprocess, sys, time

KIND, SHOTS = sys.argv[1], sys.argv[2]
os.makedirs(SHOTS, exist_ok=True)
DIR = '/data/user_de/0/org.f25.settings/files'; KP = 'com.shapsplus.kmarket'; bad = []


def run(*a, timeout=60):
    try: r = subprocess.run(a, capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired: return '(no answer)'
    return (r.stdout + r.stderr).decode('utf-8', 'replace').replace('\r', '')


def sh(c, timeout=60): return run('adb', 'shell', c, timeout=timeout)


def shot(name):
    with open(f'{SHOTS}/{name}.png', 'wb') as f: subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=60)


def front(): return re.sub(r'.*ActivityRecord\{\S+ \S+ (\S+).*', r'\1', (sh('dumpsys activity activities 2>/dev/null | grep -m1 -E "ResumedActivity"') or '?').strip().split('\n')[0])


def up(seconds=420):
    """waits until Android is up; says how often it began anew on the way"""
    end = time.time() + seconds; seen = []
    while time.time() < end:
        p = sh('pidof system_server; getprop sys.boot_completed; getprop f25.test.booted', 10).split()
        if p and p[0].isdigit() and (not seen or seen[-1] != p[0]): seen.append(p[0]); print('   system_server', p[0], flush=True)
        if len(p) >= 3 and p[1] == '1' and p[2] == '1': run('adb', 'root'); time.sleep(2); return len(seen)
        time.sleep(3)
    print('   IT DOES NOT COME UP', sh('getprop | grep -E "init.svc.(zygote|surfaceflinger)|sys.boot"')); bad.append('up'); return 0


def ask(text): sh(f"printf '{text}' > {DIR}/edition.new; mv {DIR}/edition.new {DIR}/edition.req")


def restart():
    old = sh('cat /proc/sys/kernel/random/boot_id'); sh('sync; reboot', 10); time.sleep(8); again(old)


def again(old, seconds=300):
    end = time.time() + seconds
    while time.time() < end:
        new = sh('cat /proc/sys/kernel/random/boot_id', 10)
        if re.fullmatch(r'[0-9a-f-]{36}\s*', new) and new != old: print('   restarted', flush=True); return up()
        time.sleep(3)
    print('   it did not restart; it says:', sh(f'cat {DIR}/edition*'), sh('tail -5 /data/local/tmp/ed_request.log')); bad.append('restart')


def packages(*a): return set(re.findall(r'^package:(\S+)', sh('pm list packages --user 0 ' + ' '.join(a)), re.M))


def questions():
    """nobody asks the first questions on this emulator (it has no wizard): f25ed.sh ends them, and then the settings open"""
    end = time.time() + 240
    while time.time() < end and sh('settings get secure user_setup_complete').strip() != '1': sh('input keyevent HOME'); time.sleep(5)
    done = sh('settings get secure user_setup_complete; settings get global device_provisioned').split(); print('   the first questions:', done, flush=True)
    if done != ['1', '1']: bad.append('questions')


def regular(tag):
    """a regular phone with this filter on it: the shop of Google, the browser and all of the settings are there"""
    now = packages(); gone = [p for p in ('com.android.vending', 'com.android.chrome', 'com.google.android.youtube', 'com.google.android.googlequicksearchbox') if p in ALL and p not in now]
    if gone: bad.append(f'{tag}: hidden {gone}')
    if KP + '/' not in sh('dpm list-owners'): bad.append(tag + ': it does not manage the phone')
    for n, a in (('settings', 'android.settings.SETTINGS'), ('an app', 'android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.google.android.gm'), ('wifi', 'android.settings.WIFI_SETTINGS')):
        for again in range(3):
            sh(f'am start --user 0 -f 0x10008000 -a {a}'); time.sleep(6); f = front(); print(f'   {n}: {f}', flush=True)
            if KP not in f: break              # until somebody signed up, its own page opens by itself once after every start
        if 'settings' not in f: bad.append(f'{tag}: {n} closed ({f})')
        sh('input keyevent HOME'); time.sleep(1)


def look(name):
    print(f'== {name}: in front {front()}', flush=True); shot(name)
    now = packages(); print('   hidden:', ' '.join(sorted(ALL - now - {'?'})) or '-'); print('   disabled:', ' '.join(sorted(packages('-d') - OFF)) or '-')
    print('   suspended:', ' '.join(re.findall(r'(?m)^\s+Package \[(\S+)\](?=(?:(?!Package \[)[\s\S])*?suspended=true)', sh('dumpsys package packages', 90))) or '-')
    print('   owner:', sh('dpm list-owners').strip()); print('   services:', sh('settings get secure enabled_accessibility_services').strip())
    print('   restrictions:', ' '.join(sorted(set(re.findall(r'\bno_[a-z_]+', sh('dumpsys user'))))) or '-')
    d = sh('dumpsys device_policy', 60); print('   policy:', ' | '.join(x.strip() for x in d.splitlines() if re.search(r'permitted|lockTask|disabledKeyguard|FactoryReset|alwaysOn|uninstallBlocked|mUserControl|statusBar', x, re.I) and not re.search(r'(null|false|\[\]|=0|\{\})\s*$', x))[:900])
    print('   crashes:', sh("dumpsys dropbox | grep -E 'system_(server|app)_(crash|anr|watchdog)|SYSTEM_RESTART|data_app_crash' | tail -8").strip() or '-', flush=True)


def opens(name, *args):
    out = sh('am start -W --user 0 ' + ' '.join(args) + ' 2>&1 | grep -E "Error|Status|Activity:|Warn"', 40).replace('\n', ' | '); time.sleep(4)
    print(f'   {name}: {front()}   [{out[:200]}]', flush=True); shot(f'{TAG}-{name}'); sh('input keyevent HOME'); time.sleep(2)


def pages(tag):
    global TAG; TAG = tag
    sh('input keyevent WAKEUP; wm dismiss-keyguard'); opens('settings', '-a android.settings.SETTINGS'); opens('f25', '-n org.f25.settings/.MainActivity')
    opens('store', '-a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p com.android.vending'); opens('browser', '-a android.intent.action.VIEW -d https://www.example.com')
    opens('kosherplay', f'-n {KP}/.bootact.LoadingActivityDefault'); time.sleep(1)
    sh(f'am start --user 0 -n {KP}/.bootact.LoadingActivityDefault'); time.sleep(25); shot(tag + '-kosherplay-later'); print('   and later:', front()); look(tag + '-end')


up(); ALL, OFF = packages('-a') | packages(), packages('-d'); print(len(ALL), 'packages;', sh('getprop ro.build.version.release').strip())
print('store page:', sh('cat /system/etc/f25-store').split()[0])
ask('act=filter_get\\nfrom=store\\n')
for i in range(60):
    f = sh(f'cat {DIR}/filter 2>/dev/null; ls -l {DIR}/filter.apk 2>/dev/null')
    if 'step=ready' in f: break
    time.sleep(2)
print('download:', f.replace('\n', ' '))
was = sh('cat /proc/sys/kernel/random/boot_id'); ask('act=choose\\nwant=6\\n'); print('starts:', again(was)); time.sleep(30)
print(sh("dmesg | grep f25ed: | tail -12"))
if KIND != 'old': questions()
ALL |= {KP}; ALL -= {'x'}
print(sh(f'dumpsys package {KP} | grep -E "versionName|installPermissionsFixed" | head -2'))
if KIND == 'probe':     # who closes the settings, which pages, and until when
    GUARD = f'{KP}/{KP}.services.AccessService'
    PAGES = {'home': 'android.settings.SETTINGS', 'wifi': 'android.settings.WIFI_SETTINGS', 'display': 'android.settings.DISPLAY_SETTINGS', 'sound': 'android.settings.SOUND_SETTINGS',
             'bluetooth': 'android.settings.BLUETOOTH_SETTINGS', 'battery': 'android.intent.action.POWER_USAGE_SUMMARY', 'date': 'android.settings.DATE_SETTINGS', 'language': 'android.settings.LOCALE_SETTINGS',
             'about': 'android.settings.DEVICE_INFO_SETTINGS', 'apps': 'android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS', 'app-other': 'android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.google.android.gm',
             'app-self': f'android.settings.APPLICATION_DETAILS_SETTINGS -d package:{KP}', 'accessibility': 'android.settings.ACCESSIBILITY_SETTINGS', 'security': 'android.settings.SECURITY_SETTINGS'}

    def probe(when):
        print('==', when, '| service', sh('settings get secure enabled_accessibility_services').strip().replace(KP, 'KP'), flush=True)
        for n, a in PAGES.items():
            sh(f'am start --user 0 -f 0x10008000 -a {a}'); time.sleep(1.5); one = front().split()[0]; time.sleep(3); two = front().split()[0]
            print(f'   {n:14} {"STAYS " if "settings" in two else "CLOSED"} {one} -> {two}', flush=True)
            if n == 'home': shot(when.replace(' ', '-') + '-home')
            sh('input keyevent HOME'); time.sleep(1)

    def screen(name):
        shot(name); sh('uiautomator dump /data/local/tmp/ui.xml', 30); x = sh('cat /data/local/tmp/ui.xml')
        print('  ', name, front().split()[0], '|', ' / '.join(t for t in re.findall(r' text="([^"]+)"', x))[:900], flush=True); return x

    sh('input keyevent WAKEUP; wm dismiss-keyguard'); sh('logcat -c'); probe('as it comes')
    open(f'{SHOTS}/log-closed.txt', 'w').write(sh("logcat -d | grep -vE 'nativeloader|artd|dex2oat' | tail -n 3000", 60))
    sh('settings delete secure enabled_accessibility_services'); time.sleep(4); probe('service off')
    sh(f'settings put secure enabled_accessibility_services {GUARD}'); time.sleep(4)
    sh(f'am start --user 0 -n {KP}/.bootact.LoadingActivityDefault'); time.sleep(20); x = screen('welcome'); probe('app was opened')
    # only on, page by page, to what it asks. Nothing is typed, and nothing that would sign anybody up is pressed
    sh(f'am start --user 0 -n {KP}/.bootact.LoadingActivityDefault'); time.sleep(8); x = screen('again')
    for i in range(4):
        m = re.search(r'text="(Continue|CONTINUE|Next|NEXT|המשך|הבא)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        if not m or 'EditText' in x: break
        sh(f'input tap {(int(m[2]) + int(m[4])) // 2} {(int(m[3]) + int(m[5])) // 2}'); time.sleep(8); x = screen(f'on-{i}')
    probe('after its first page'); look('probe-end'); sys.exit(bool(bad))
look('chosen'); pages('chosen')
if KIND == 'new': regular('new')
if KIND == 'again':     # it lets the phone go, and the next start has to make it the manager: many times, because a start is not always the same
    for i in range(12):
        print('== round', i, sh(f'CLASSPATH=/system/priv-app/F25Settings/F25Settings.apk app_process / org.f25.settings.Owner release {KP}; rm -f /data/system/f25/managed').strip().split('\n')[-1], '|', sh('dpm list-owners').strip(), flush=True)
        restart(); end = time.time() + 40
        while time.time() < end and KP + '/' not in sh('dpm list-owners'): time.sleep(2)
        print(sh('logcat -d -s f25ed | grep " I f25ed"').strip()[:1500]); ok = KP + '/' in sh('dpm list-owners'); print('   round', i, 'manager' if ok else 'NOT the manager', flush=True)
        if not ok: bad.append(f'round {i}')
    # with a code on the screen: the start goes on without waiting for it, and the manager comes when it was typed
    print('== with a code:', sh(f'CLASSPATH=/system/priv-app/F25Settings/F25Settings.apk app_process / org.f25.settings.Owner release {KP}; rm -f /data/system/f25/managed; locksettings set-pin 1234').strip().split('\n')[-1], flush=True)
    restart(); time.sleep(20); print('   before the code:', sh('am get-started-user-state 0').strip(), '|', sh('dpm list-owners').strip(), '|', sh('getprop f25.test.booted').strip(), flush=True)
    if KP + '/' in sh('dpm list-owners'): bad.append('it was the manager before the code: nothing was tried')
    sh('input keyevent WAKEUP; input keyevent 82'); time.sleep(3); sh('input text 1234; input keyevent 66'); end = time.time() + 60
    while time.time() < end and KP + '/' not in sh('dpm list-owners'): time.sleep(2)
    print('   after the code:', sh('am get-started-user-state 0').strip(), '|', sh('dpm list-owners').strip()); print(sh('logcat -d -s f25ed | grep " I f25ed"').strip()[:1500])
    if KP + '/' not in sh('dpm list-owners'): bad.append('with a code')
    print('trouble:', bad or 'none'); sys.exit(bool(bad))
print('starts again:'); restart(); time.sleep(60); look('second'); pages('second')
if KIND == 'old':
    print('==== the update'); run('adb', 'remount', timeout=90)
    for f, t in (('F25Settings.apk', '/system/priv-app/F25Settings/'), ('f25/system/bin/f25ed.sh', '/system/bin/'), ('f25/system/etc/f25-store', '/system/etc/')): print('  ', run('adb', 'push', f, t, timeout=90).strip()[-90:])
    sh('chmod 755 /system/bin/f25ed.sh'); restart(); time.sleep(60); print(sh("logcat -d -s f25ed | tail -40")); look('updated')
    if KP + '/' not in sh('dpm list-owners'): bad.append('updated: it does not manage the phone after the first start')
    pages('updated'); restart(); time.sleep(40); questions(); look('updated-again'); regular('old')
open(f'{SHOTS}/f25ed.txt', 'w').write(sh('dmesg | grep f25ed:') + sh('logcat -d -b crash | tail -n 400', 60))
open(f'{SHOTS}/kosherplay.txt', 'w').write(sh("logcat -d | grep -iE 'libmdm|DevicePolicyManager|device.?owner|kmarket' | tail -n 1500", 60))
print('trouble:', bad or 'none'); sys.exit(bool(bad))
