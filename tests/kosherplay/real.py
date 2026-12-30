#!/usr/bin/env python3
# The edition "KosherPlay" on an emulator with the real app from its maker's page, as a phone gets it: what it does to a phone it
# manages, before anybody signed up. Nothing is typed or sent: the app is only opened, and the phone's own pages beside it.
#   real.py new|old SHOTS     old = the phone chose it with the version before (folder "old"), and is then brought up to date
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


def front(): return re.sub(r'.*ActivityRecord\{\S+ \S+ (\S+).*', r'\1', (sh('dumpsys activity activities | grep -m1 -E "ResumedActivity"') or '?').strip())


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
ALL |= {KP}; ALL -= {'x'}
print(sh(f'dumpsys package {KP} | grep -E "versionName|installPermissionsFixed" | head -2')); look('chosen'); pages('chosen')
print('starts again:'); restart(); time.sleep(60); look('second'); pages('second')
if KIND == 'old':
    print('==== the update'); run('adb', 'remount', timeout=90)
    for f, t in (('F25Settings.apk', '/system/priv-app/F25Settings/'), ('f25/system/bin/f25ed.sh', '/system/bin/'), ('f25/system/etc/f25-store', '/system/etc/')): print('  ', run('adb', 'push', f, t, timeout=90).strip()[-90:])
    sh('chmod 755 /system/bin/f25ed.sh'); restart(); time.sleep(60); look('updated'); pages('updated'); restart(); time.sleep(40); look('updated-again')
open(f'{SHOTS}/f25ed.txt', 'w').write(sh('dmesg | grep f25ed:') + sh('logcat -d -b crash | tail -n 400', 60))
open(f'{SHOTS}/kosherplay.txt', 'w').write(sh("logcat -d | grep -iE 'libmdm|DevicePolicyManager|device.?owner|kmarket' | tail -n 1500", 60))
print('trouble:', bad or 'none'); sys.exit(bool(bad))
