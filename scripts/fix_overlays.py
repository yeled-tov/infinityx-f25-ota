#!/usr/bin/env python3
"""Small fix overlays (static RROs), built next to the translation overlays.

F25Fix_CarrierConfig  (com.android.carrierconfig, res/xml/vendor.xml)
    Drops AES-XCBC (IKE integrity algorithm 5) from the Wi-Fi calling proposals. This kernel has no xcbc(aes), so
    com.google.android.iwlan threw "Unsupported integrity algorithm 5" and crashed on every Wi-Fi calling attempt.
    vendor.xml is merged on top of every carrier's config.

F25Fix_PowerProfile  (android, res/xml/power_profile.xml)
    The vendor's power profile is MediaTek's template: 4+4 cores at 2.0/3.0 GHz and a 4000 mAh battery. This phone
    (MT6768) has 6 Cortex-A55 up to 1.8 GHz and 2 Cortex-A75 up to 2.0 GHz, 16 steps each, and a 2946 mAh battery.
    With the wrong cluster layout Android cannot model the CPU at all, so the battery screen showed only the screen
    and never which app used the processor. The CPU numbers below come from this kernel's own energy model
    (/sys/kernel/debug/energy_model, mW per core at each frequency), converted to battery current. Everything else
    is the vendor's file unchanged.

(Update 5 also had F25Fix_Launcher, a copy of two compiled launcher layouts with the clock gravity changed. It made
the launcher crash in a loop: references inside a layout copied from the target are not resolved against the
target when the layout is loaded from an overlay. It was removed in update 7; the clock needs another way.)

usage: fix_overlays.py --out DIR --key KEY.pk8 --cert CERT.pem [--sdk SDK]
"""
import argparse
import glob
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_overlays as bo  # noqa: E402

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

# kernel energy model of the F25 (kHz, mW per core); cpufreq policy0 = cpu0-5, policy6 = cpu6-7
EM_CLUSTERS = [
    (6, [(500000, 17), (774000, 29), (850000, 35), (900000, 39), (950000, 43), (999000, 46), (1050000, 51),
         (1100000, 56), (1175000, 63), (1275000, 74), (1325000, 80), (1375000, 85), (1450000, 95),
         (1500000, 101), (1625000, 119), (1800000, 154)]),
    (2, [(850000, 106), (909000, 122), (998000, 146), (1087000, 176), (1176000, 206), (1295000, 253),
         (1354000, 280), (1443000, 321), (1532000, 365), (1621000, 417), (1710000, 470), (1800000, 526),
         (1850000, 560), (1900000, 589), (1950000, 619), (2000000, 649)]),
]
BATTERY_MV = 3850          # nominal cell voltage
PMIC_EFFICIENCY = 0.9      # buck converter efficiency, battery -> CPU rail
BATTERY_MAH = 2946         # charge_full of this phone's fuel gauge

# vendor values kept as they are (vendor/overlay/FrameworkResOverlay power_profile.xml)
VENDOR_ITEMS = [
    ('ambient.on', '100'), ('screen.on', '90'), ('screen.full', '100'), ('bluetooth.active', '10'),
    ('bluetooth.on', '1'), ('wifi.on', '3'), ('wifi.active', '200'), ('wifi.scan', '100'), ('audio', '10'),
    ('video', '50'), ('camera.flashlight', '160'), ('camera.avg', '550'), ('gps.on', '50'),
    ('radio.active', '200'), ('radio.scanning', '10'), ('cpu.idle', '1.11'), ('cpu.suspend', '5'),
    ('cpu.active', '2.55'), ('cpu.cluster_power.cluster0', '2.11'), ('cpu.cluster_power.cluster1', '2.22'),
    ('wifi.controller.idle', '0'), ('wifi.controller.rx', '0'), ('wifi.controller.tx', '0'),
    ('wifi.controller.voltage', '0'), ('modem.controller.sleep', '0'), ('modem.controller.idle', '0'),
    ('modem.controller.rx', '0'), ('modem.controller.voltage', '0'), ('gps.voltage', '0'),
]
VENDOR_ARRAYS = [
    ('radio.on', ['2', '1']), ('memory.bandwidths', ['22.7']),
    ('wifi.batchedscan', ['.0002', '.002', '.02', '.2', '2']), ('modem.controller.tx', ['0'] * 5),
    ('gps.signalqualitybased', ['0', '0']),
]


def power_profile():
    def arr(name, values):
        return '    <array name="%s">\n%s    </array>\n' % (
            name, ''.join('        <value>%s</value>\n' % v for v in values))

    ma = 1000.0 / (BATTERY_MV * PMIC_EFFICIENCY)          # mW -> mA at the battery
    out = ['<?xml version="1.0" encoding="utf-8"?>\n', '<device name="Android">\n',
           '    <item name="battery.capacity">%d</item>\n' % BATTERY_MAH]
    out += ['    <item name="%s">%s</item>\n' % kv for kv in VENDOR_ITEMS]
    out.append(arr('cpu.clusters.cores', [str(n) for n, _ in EM_CLUSTERS]))
    for i, (_n, steps) in enumerate(EM_CLUSTERS):
        freqs = [f for f, _ in steps]
        if freqs != sorted(freqs) or len(set(freqs)) != len(freqs):
            sys.exit('power profile: cluster %d frequencies must be ascending and unique' % i)
        out.append(arr('cpu.core_speeds.cluster%d' % i, [str(f) for f in freqs]))
        out.append(arr('cpu.core_power.cluster%d' % i, ['%.1f' % (mw * ma) for _f, mw in steps]))
    out += [arr(name, values) for name, values in VENDOR_ARRAYS]
    out.append('</device>\n')
    return ''.join(out)


def manifest(target, pkg):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="%s">\n'
            '    <overlay android:targetPackage="%s" android:isStatic="true" android:priority="998" />\n'
            '    <application android:hasCode="false" />\n'
            '</manifest>\n') % (pkg, target)


def build(tools, jar, key, cert, outdir, name, target, files):
    """files: {relative res path: text}"""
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
        aligned = os.path.join(tmp, 'aligned.apk')
        bo.run(zipalign, '-p', '-f', '4', unsigned, aligned)
        apk = os.path.join(outdir, 'F25Fix_%s.apk' % name)
        bo.run(apksigner, 'sign', '--key', key, '--cert', cert, '--out', apk, aligned)
        bo.run(apksigner, 'verify', apk)
    print('built %s' % os.path.basename(apk))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--out')
    ap.add_argument('--key')
    ap.add_argument('--cert')
    ap.add_argument('--sdk', default=os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT', ''))
    ap.add_argument('--print-power-profile', action='store_true')
    a = ap.parse_args()
    if a.print_power_profile:
        sys.stdout.write(power_profile())
        return
    tools = (bo.find_tool(a.sdk, 'aapt2'), bo.find_tool(a.sdk, 'zipalign'), bo.find_tool(a.sdk, 'apksigner'))
    jar = sorted(glob.glob(os.path.join(a.sdk, 'platforms', 'android-*', 'android.jar')))[-1]
    os.makedirs(a.out, exist_ok=True)
    build(tools, jar, a.key, a.cert, a.out, 'CarrierConfig', 'com.android.carrierconfig', {'xml/vendor.xml': VENDOR_XML})
    build(tools, jar, a.key, a.cert, a.out, 'PowerProfile', 'android', {'xml/power_profile.xml': power_profile()})


if __name__ == '__main__':
    main()
