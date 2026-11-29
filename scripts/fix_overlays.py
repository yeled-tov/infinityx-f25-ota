#!/usr/bin/env python3
"""Small fix overlays (static RROs), built next to the translation overlays.

F25Fix_CarrierConfig  (com.android.carrierconfig, res/xml/vendor.xml)
    Drops AES-XCBC (IKE integrity algorithm 5) from the Wi-Fi calling proposals. This kernel has no xcbc(aes), so
    com.google.android.iwlan threw "Unsupported integrity algorithm 5" and crashed on every Wi-Fi calling attempt.
    vendor.xml is merged on top of every carrier's config.

F25Fix_Launcher  (com.android.launcher3)
    The Quickspace clock paints its accent-coloured first digit with a second one-character TextClock laid over the
    first one, both aligned "start". In Hebrew "start" is the right edge, so the colour landed on the last digit.
    The layouts are taken from the image's own launcher (compiled XML) and only the clocks' gravity is made absolute
    (left). The rows of the extended style are also tightened, so a quote line no longer pushes the clock out of
    its box.

usage: fix_overlays.py --image system.img --out DIR --key KEY.pk8 --cert CERT.pem [--sdk SDK]
       fix_overlays.py --patch-test LAUNCHER.apk   (only patch and print what changed)
"""
import argparse
import os
import struct
import subprocess
import sys
import tempfile
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_overlays as bo  # noqa: E402

LAUNCHER_APK = '/system/system_ext/priv-app/Launcher3QuickStep/Launcher3QuickStep.apk'
LAYOUTS = ['quickspace_alternate_double', 'quickspace_doubleline']

ATTR_LAYOUT_GRAVITY = 0x010100b3
ATTR_PADDING_TOP = 0x010100d7
GRAVITY_RELATIVE = 0x00800000          # Gravity.RELATIVE_LAYOUT_DIRECTION: start/end instead of left/right
TYPE_DIMENSION, TYPE_INT_HEX = 0x05, 0x11
DIP_8, DIP_3 = (8 << 8) | 1, (3 << 8) | 1   # complex dimension values

VENDOR_XML = '''<?xml version="1.0" encoding="utf-8"?>
<carrier_config_list>
    <carrier_config>
        <int-array name="iwlan.supported_integrity_algorithms_int_array" num="4">
            <item value="2"/>
            <item value="12"/>
            <item value="13"/>
            <item value="14"/>
        </int-array>
    </carrier_config>
</carrier_config_list>
'''

LAUNCHER_DIMENS = '''<?xml version="1.0" encoding="utf-8"?>
<resources>
    <dimen name="quickspace_alternate_title_size">16sp</dimen>
    <dimen name="quickspace_alternate_subtitle_size">14sp</dimen>
</resources>
'''


def string_pool(buf, off):
    _t, hs, _sz = struct.unpack_from('<HHI', buf, off)
    count, _sc, flags, sstart, _st = struct.unpack_from('<IIIII', buf, off + 8)
    utf8 = flags & 0x100
    offs = struct.unpack_from('<%dI' % count, buf, off + hs)
    out = []
    for o in offs:
        p = off + sstart + o
        if utf8:
            p += 2 if buf[p] & 0x80 else 1
            n = buf[p]
            if n & 0x80:
                n = ((n & 0x7f) << 8) | buf[p + 1]
                p += 2
            else:
                p += 1
            out.append(buf[p:p + n].decode('utf-8', 'replace'))
        else:
            n = struct.unpack_from('<H', buf, p)[0]
            p += 2
            if n & 0x8000:
                n = ((n & 0x7fff) << 16) | struct.unpack_from('<H', buf, p)[0]
                p += 2
            out.append(buf[p:p + n * 2].decode('utf-16le', 'replace'))
    return out


def patch_layout(data, name):
    """Compiled layout XML -> (new bytes, list of changes). Only 4-byte values are rewritten in place."""
    buf = bytearray(data)
    t, hs, size = struct.unpack_from('<HHI', buf, 0)
    if t != 0x0003:
        raise ValueError('%s: not a compiled XML file' % name)
    strings, resmap = [], []
    changes = []
    depth = 0
    off = hs
    while off < size:
        ct, chs, csz = struct.unpack_from('<HHI', buf, off)
        if ct == 0x0001:
            strings = string_pool(buf, off)
        elif ct == 0x0180:
            resmap = list(struct.unpack_from('<%dI' % ((csz - chs) // 4), buf, off + chs))
        elif ct == 0x0102:                                   # start element
            depth += 1
            ext = off + chs
            _ns, el_name, a_start, a_size, a_count = struct.unpack_from('<IIHHH', buf, ext)
            tag = strings[el_name] if el_name < len(strings) else ''
            for i in range(a_count):
                a = ext + a_start + i * a_size
                _ans, an, _raw, _vs, _r0, vtype, vdata = struct.unpack_from('<IIIHBBI', buf, a)
                rid = resmap[an] if an < len(resmap) else 0
                new = None
                if tag == 'TextClock' and rid == ATTR_LAYOUT_GRAVITY and vtype == TYPE_INT_HEX and vdata & GRAVITY_RELATIVE:
                    new = vdata & ~GRAVITY_RELATIVE
                elif (name.startswith('quickspace_alternate') and tag == 'LinearLayout' and depth > 1
                      and rid == ATTR_PADDING_TOP and vtype == TYPE_DIMENSION and vdata == DIP_8):
                    new = DIP_3
                if new is not None:
                    struct.pack_into('<I', buf, a + 16, new)
                    changes.append('%s %s 0x%08x -> 0x%08x' % (tag, 'gravity' if rid == ATTR_LAYOUT_GRAVITY else 'paddingTop', vdata, new))
        elif ct == 0x0103:
            depth -= 1
        off += csz
    return bytes(buf), changes


def layout_paths(aapt2, apk):
    """layout name -> path of its default file inside the APK"""
    out = bo.run(aapt2, 'dump', 'resources', apk)
    paths, cur = {}, None
    for line in out.splitlines():
        s = line.strip()
        if s.startswith('resource 0x') and ' layout/' in s:
            cur = s.split(' layout/')[1].split()[0]
        elif s.startswith('resource 0x'):
            cur = None
        elif cur and s.startswith('() (file) '):
            paths[cur] = s.split('() (file) ')[1].split()[0]
            cur = None
    return paths


def patched_layouts(aapt2, apk):
    paths = layout_paths(aapt2, apk)
    res = {}
    with zipfile.ZipFile(apk) as z:
        for name in LAYOUTS:
            if name not in paths:
                print('::warning::launcher has no layout %s (skipped)' % name)
                continue
            data, changes = patch_layout(z.read(paths[name]), name)
            if not any('gravity' in c for c in changes):
                print('::warning::%s: clock gravity not found (layout changed upstream?)' % name)
            print('%s: %s' % (name, '; '.join(changes) or 'no change'))
            if changes:
                res[name] = data
    return res


def manifest(target, pkg):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="%s">\n'
            '    <overlay android:targetPackage="%s" android:isStatic="true" android:priority="998" />\n'
            '    <application android:hasCode="false" />\n'
            '</manifest>\n') % (pkg, target)


def build(tools, jar, key, cert, outdir, name, target, files, replace=None):
    """files: {relative res path: text}; replace: {zip entry: bytes} swapped in after linking"""
    aapt2, zipalign, apksigner = tools
    with tempfile.TemporaryDirectory() as tmp:
        for rel, text in files.items():
            p = os.path.join(tmp, 'res', rel)
            os.makedirs(os.path.dirname(p), exist_ok=True)
            open(p, 'w', encoding='utf-8').write(text)
        open(os.path.join(tmp, 'AndroidManifest.xml'), 'w', encoding='utf-8').write(
            manifest(target, 'org.f25.fix.' + name.lower()))
        flat = os.path.join(tmp, 'res.zip')
        bo.run(aapt2, 'compile', '--dir', os.path.join(tmp, 'res'), '-o', flat)
        unsigned = os.path.join(tmp, 'unsigned.apk')
        bo.run(aapt2, 'link', '-o', unsigned, '--manifest', os.path.join(tmp, 'AndroidManifest.xml'), '-I', jar,
               '--min-sdk-version', '28', '--target-sdk-version', '28', '--no-resource-removal', flat)
        if replace:
            swapped = os.path.join(tmp, 'swapped.apk')
            seen = set()
            with zipfile.ZipFile(unsigned) as zin, zipfile.ZipFile(swapped, 'w') as zout:
                for info in zin.infolist():
                    data = zin.read(info.filename)
                    if info.filename in replace:
                        data = replace[info.filename]
                        seen.add(info.filename)
                    zout.writestr(info, data)
            missing = set(replace) - seen
            if missing:
                sys.exit('%s: entries not found after linking: %s' % (name, ', '.join(sorted(missing))))
            unsigned = swapped
        aligned = os.path.join(tmp, 'aligned.apk')
        bo.run(zipalign, '-p', '-f', '4', unsigned, aligned)
        apk = os.path.join(outdir, 'F25Fix_%s.apk' % name)
        bo.run(apksigner, 'sign', '--key', key, '--cert', cert, '--out', apk, aligned)
        bo.run(apksigner, 'verify', apk)
    print('built %s' % os.path.basename(apk))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--image')
    ap.add_argument('--out')
    ap.add_argument('--key')
    ap.add_argument('--cert')
    ap.add_argument('--sdk', default=os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT', ''))
    ap.add_argument('--aapt2', default='')
    ap.add_argument('--patch-test', default='')
    a = ap.parse_args()
    if a.patch_test:
        patched_layouts(a.aapt2 or 'aapt2', a.patch_test)
        return
    tools = (bo.find_tool(a.sdk, 'aapt2'), bo.find_tool(a.sdk, 'zipalign'), bo.find_tool(a.sdk, 'apksigner'))
    jar = sorted(__import__('glob').glob(os.path.join(a.sdk, 'platforms', 'android-*', 'android.jar')))[-1]
    os.makedirs(a.out, exist_ok=True)

    build(tools, jar, a.key, a.cert, a.out, 'CarrierConfig', 'com.android.carrierconfig', {'xml/vendor.xml': VENDOR_XML})

    with tempfile.TemporaryDirectory() as tmp:
        l3 = os.path.join(tmp, 'launcher.apk')
        subprocess.run(['debugfs', '-R', 'dump %s %s' % (LAUNCHER_APK, l3), a.image], check=True, capture_output=True)
        if not os.path.getsize(l3):
            print('::warning::launcher APK not found in the image, no launcher fix')
            return
        layouts = patched_layouts(tools[0], l3)
    placeholder = '<View xmlns:android="http://schemas.android.com/apk/res/android" />\n'
    files = {'values/dimens.xml': LAUNCHER_DIMENS}
    files.update({'layout/%s.xml' % n: placeholder for n in layouts})
    build(tools, jar, a.key, a.cert, a.out, 'Launcher', 'com.android.launcher3', files,
          {'res/layout/%s.xml' % n: d for n, d in layouts.items()})


if __name__ == '__main__':
    main()
