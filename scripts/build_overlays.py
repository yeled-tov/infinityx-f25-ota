#!/usr/bin/env python3
"""Build Hebrew translation overlays (static RROs) from i18n/<target package>.json.

Each JSON maps a string resource name of the target app to its Hebrew text. One overlay APK per target:
  F25Hebrew_<target>.apk  ->  /system/product/overlay/F25Hebrew_<target>/F25Hebrew_<target>.apk
Needs the Android SDK (aapt2, zipalign, apksigner, platforms/android-XX/android.jar) and a signing key.

targetSdkVersion 28 on purpose: for preinstalled overlays below Q the system does not enforce <overlayable>
policies, so strings of targets that declare overlayables (framework-res, SystemUI ...) can be translated too.

The strings go into values-iw and values-iw-rIL. Infinity-X's own apps ship a values-iw-rIL (from their
translation site) in which untranslated strings are simply the English text. A phone set to Hebrew (Israel)
prefers iw-rIL over plain iw, so an overlay with only values-iw lost to that English: most of the launcher stayed
English until update 8. With the same iw-rIL folder the overlay wins (same configuration, overlay comes last).

usage: build_overlays.py --i18n DIR --out DIR --key KEY.pk8 --cert CERT.pem [--sdk DIR]
"""
import argparse
import glob
import json
import os
import re
import subprocess
import sys
import tempfile
from xml.sax.saxutils import escape

LOCALES = ('values-iw', 'values-iw-rIL')
PH = re.compile(r'%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([sdfxXcobeEgG%])')


def placeholders(s):
    out, i = [], 0
    for m in PH.finditer(s):
        if m.group(2) == '%':
            continue
        i += 1
        out.append((int(m.group(1)) if m.group(1) else i, m.group(2)))
    return sorted(out)


def android_escape(s):
    """Text -> body of an Android <string> element."""
    s = s.replace('\\', '\\\\').replace('"', '\\"').replace("'", "\\'").replace('\n', '\\n').replace('\t', '\\t')
    s = escape(s)
    if s[:1] in ('@', '?'):
        s = '\\' + s
    return s


def overlay_name(target):
    return 'F25Hebrew_' + re.sub(r'[^A-Za-z0-9]+', '_', target)


def strings_xml(entries):
    lines = ['<?xml version="1.0" encoding="utf-8"?>', '<resources>']
    for name in sorted(entries):
        text = entries[name]
        if isinstance(text, list):          # string-array: same number of items, in the same order as the target
            lines.append('    <string-array name="%s">' % name)
            for item in text:
                lines.append('        <item>%s</item>' % android_escape(item))
            lines.append('    </string-array>')
            continue
        attr = ''
        if '%' in text and not placeholders(text):
            attr = ' formatted="false"'
        lines.append('    <string name="%s"%s>%s</string>' % (name, attr, android_escape(text)))
    lines.append('</resources>')
    return '\n'.join(lines) + '\n'


def manifest(target, pkg):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="%s">\n'
            '    <overlay android:targetPackage="%s" android:isStatic="true" android:priority="999" />\n'
            '    <application android:hasCode="false" android:label="%s" />\n'
            '</manifest>\n') % (pkg, target, overlay_name(target))


def find_tool(sdk, name):
    cands = sorted(glob.glob(os.path.join(sdk, 'build-tools', '*', name)))
    if not cands:
        sys.exit('missing %s in %s/build-tools' % (name, sdk))
    return cands[-1]


def run(*cmd):
    r = subprocess.run(cmd, capture_output=True, text=True, encoding='utf-8', errors='replace')
    if r.returncode != 0:
        sys.exit('command failed: %s\n%s%s' % (' '.join(cmd), r.stdout, r.stderr))
    return r.stdout


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--i18n', required=True)
    ap.add_argument('--out', required=True)
    ap.add_argument('--key', required=True)
    ap.add_argument('--cert', required=True)
    ap.add_argument('--sdk', default=os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT', ''))
    a = ap.parse_args()
    aapt2 = find_tool(a.sdk, 'aapt2')
    zipalign = find_tool(a.sdk, 'zipalign')
    apksigner = find_tool(a.sdk, 'apksigner')
    jars = sorted(glob.glob(os.path.join(a.sdk, 'platforms', 'android-*', 'android.jar')),
                  key=lambda p: int(re.sub(r'\D', '', p.split('android-')[-1]) or 0))
    if not jars:
        sys.exit('no android.jar in %s/platforms' % a.sdk)
    os.makedirs(a.out, exist_ok=True)
    total = 0
    for path in sorted(glob.glob(os.path.join(a.i18n, '*.json'))):
        target = os.path.basename(path)[:-5]
        entries = json.load(open(path, encoding='utf-8'))
        if not entries:
            continue
        name = overlay_name(target)
        pkg = 'org.f25.hebrew.' + re.sub(r'[^A-Za-z0-9]+', '_', target).lower()
        with tempfile.TemporaryDirectory() as tmp:
            for folder in LOCALES:
                res = os.path.join(tmp, 'res', folder)
                os.makedirs(res)
                with open(os.path.join(res, 'strings.xml'), 'w', encoding='utf-8') as f:
                    f.write(strings_xml(entries))
            with open(os.path.join(tmp, 'AndroidManifest.xml'), 'w', encoding='utf-8') as f:
                f.write(manifest(target, pkg))
            flat = os.path.join(tmp, 'compiled.zip')
            run(aapt2, 'compile', '--dir', os.path.join(tmp, 'res'), '-o', flat)
            unsigned = os.path.join(tmp, 'unsigned.apk')
            run(aapt2, 'link', '-o', unsigned, '--manifest', os.path.join(tmp, 'AndroidManifest.xml'),
                '-I', jars[-1], '--min-sdk-version', '28', '--target-sdk-version', '28',
                '--no-resource-deduping', '--no-resource-removal', flat)
            # every string must really be in the APK (without --no-resource-removal aapt2 silently drops
            # strings that have no default value, which left the overlays of update 3 empty)
            got = run(aapt2, 'dump', 'resources', unsigned).count('resource 0x')
            if got != len(entries):
                sys.exit('%s: %d of %d strings in the APK' % (name, got, len(entries)))
            aligned = os.path.join(tmp, 'aligned.apk')
            run(zipalign, '-p', '-f', '4', unsigned, aligned)
            apk = os.path.join(a.out, name + '.apk')
            run(apksigner, 'sign', '--key', a.key, '--cert', a.cert, '--out', apk, aligned)
            run(apksigner, 'verify', apk)
        total += len(entries)
        print('%-44s %4d strings -> %s' % (target, len(entries), os.path.basename(apk)))
    print('total %d strings' % total)


if __name__ == '__main__':
    main()
