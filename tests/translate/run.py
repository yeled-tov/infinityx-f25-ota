#!/usr/bin/env python3
"""The translation of the screen on an emulator: pages of our own, before and after. usage: run.py APK OUT_DIR"""
import os
import re
import subprocess
import sys
import time

APK, OUT = sys.argv[1], sys.argv[2]
P = 'org.f25.translate.trial'
A = P + '/org.f25.translate.'
os.makedirs(OUT, exist_ok=True)
bad = []


def run(*a, timeout=60):
    try:
        return subprocess.run(['adb', *a], capture_output=True, timeout=timeout).stdout.decode('utf-8', 'replace')
    except subprocess.TimeoutExpired:
        return ''


def sh(c, timeout=60):
    return run('shell', c, timeout=timeout)


def check(name, ok, more=''):
    print(('ok   ' if ok else 'FAIL ') + name + (' : ' + str(more).strip()[:400] if more and not ok else ''), flush=True)
    if not ok:
        bad.append(name)


def shot(name):
    open('%s/%s.png' % (OUT, name), 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout)


def until(text, seconds):
    end = time.time() + seconds
    while time.time() < end:
        log = sh('logcat -d -s F25TRY')
        if re.search(text, log):
            return log
        time.sleep(2)
    return ''


print(sh('getprop ro.product.cpu.abilist; settings put system screen_off_timeout 1800000; setenforce 0; getenforce'))
r = run('install', '-r', '-g', APK, timeout=120)
check('installed', 'Success' in r, r)
sh('wm dismiss-keyguard; input keyevent 82')
sh('am start -n %sPage --es p article' % A); time.sleep(6)
sh('screencap -p /data/local/tmp/in.png; chmod 644 /data/local/tmp/in.png')
sh('am start -n %sTry' % A)
log = until('model ready', 90)
check('the Hebrew pack came from Google', log, sh('logcat -d | grep -iE "F25TRY|mlkit|translate" | tail -8'))
time.sleep(5)
log = until(r'ocr \d+ms', 60)
check('the reader of Google Play services', log, sh('logcat -d -s F25TRY | tail -5'))
print('\n'.join(l.split('F25TRY', 1)[1] for l in sh('logcat -d -s F25TRY').splitlines() if 'F25TRY' in l)[:3000])
for page in ('article', 'chat', 'hebrew'):
    sh('am force-stop ' + P)
    sh('am start -n %sPage --es p %s' % (A, page)); time.sleep(5)
    shot(page + '-1-before')
    sh('screencap -p /data/local/tmp/in.png; chmod 644 /data/local/tmp/in.png')
    sh('am start -n %sShot' % A)
    time.sleep(2); shot(page + '-2-at-2s')
    time.sleep(9); shot(page + '-3-after')
    sh('input tap 320 430'); time.sleep(2); shot(page + '-4-tapped')
sh('am start -n %sPacksActivity' % A); time.sleep(4); shot('packs')
crash = sh('logcat -d -b crash | grep -A12 "%s" | head -40' % P)
check('nothing crashed', not crash.strip(), crash)
print('%d failed: %s' % (len(bad), bad))
sys.exit(1 if bad else 0)
