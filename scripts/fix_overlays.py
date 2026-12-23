#!/usr/bin/env python3
"""Small fix overlays (static RROs), built next to the translation overlays.

F25Fix_CarrierConfig  (com.android.carrierconfig, res/xml/vendor.xml)
    Drops AES-XCBC (IKE integrity algorithm 5) from the Wi-Fi calling proposals. This kernel has no xcbc(aes), so
    com.google.android.iwlan threw "Unsupported integrity algorithm 5" and crashed on every Wi-Fi calling attempt.
    Keeps IMS away from QNS/iwlan (qns.ims_transport_type_int=0, see VENDOR_XML): MediaTek does Wi-Fi calling.
    vendor.xml is merged on top of every carrier's config.

No power profile overlay: the vendor's power_profile.xml is MediaTek's template (4+4 cores, 4000 mAh) while the
phone has 6+2 cores, but a correct profile changes nothing. Android 17 counts per-app CPU time per frequency with
the BPF program timeInState.bpf, which needs kernel BTF; this kernel (android12-5.10) has none, so the program does
not load and the CPU power model has no input either way.

F25Fix_Launcher  (com.android.launcher3, two dimens)
    The extended Quickspace style's rows are smaller (title 18 -> 16sp, subtitle 16 -> 14sp), so a long random
    sentence no longer pushes the clock out of the quickspace box (checked on the phone with four rows).
    The clock's accent digit is fixed at the source instead, in the launcher's own layouts (scripts/patch_launcher.py).
    Updates 10 and 11 worked around it here with style/QuickSpaceText (a fixed box width); that matched only some
    layouts. Update 5 copied the layouts into an overlay, and references inside them broke (crash loop). Only
    plain values, with no references to launcher resources, belong in this overlay.

F25Fix_Framework  (android, config_defaultAppPredictionService)
    The phone's app prediction service is the F25 settings app's PinnedAppsService instead of Google's Android
    System Intelligence (set by PixelConfigOverlayCommon_GMS, which comes before our overlays). The launcher's
    top row in the app drawer then shows the apps the user pinned (F25 settings > Home screen), in their order,
    instead of machine-learned suggestions that change all the time. See f25/app/src/.../PinnedAppsService.java.

F25Fix_NoShortcuts  (com.android.settings, res/xml/shortcuts.xml)
    An empty list. A long press on the icon of the settings offers Wi-Fi and the use of data, also on a phone where they are
    blocked. The only one here that is not always on: f25ed.sh switches it on where an edition blocks one of them.

usage: fix_overlays.py --out DIR --key KEY.pk8 --cert CERT.pem [--sdk SDK]
"""
import argparse
import glob
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_overlays as bo  # noqa: E402

# qns.ims_transport_type_int = 0 (WWAN only): Wi-Fi calling on this phone is done by MediaTek's own IMS stack
# (its ePDG client registers IMS over Wi-Fi by itself). Android's QNS + Google iwlan also tried to move the IMS
# connection to Wi-Fi with a second ePDG tunnel for the same SIM; the carrier's ePDG refused it
# (IWLAN_IKE_PROTOCOL_EXCEPTION 10500) and the IMS registration dropped and came back in a loop ("VoLTE keeps
# crashing" as soon as Wi-Fi calling was on). Before update 5 iwlan crashed before it reached the ePDG, which is
# why Wi-Fi calling worked then. With 0, QNS leaves IMS alone and MediaTek handles Wi-Fi calling alone again.
VENDOR_XML = '''<?xml version="1.0" encoding="utf-8"?>
<carrier_config_list>
    <carrier_config>
        <int-array name="iwlan.supported_integrity_algorithms_int_array" num="4">
            <item value="2"/>
            <item value="12"/>
            <item value="13"/>
            <item value="14"/>
        </int-array>
        <int name="qns.ims_transport_type_int" value="0"/>
    </carrier_config>
</carrier_config_list>
'''

LAUNCHER_VALUES = '''<?xml version="1.0" encoding="utf-8"?>
<resources>
    <dimen name="quickspace_alternate_title_size">16sp</dimen>
    <dimen name="quickspace_alternate_subtitle_size">14sp</dimen>
</resources>
'''

FRAMEWORK_VALUES = '''<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="config_defaultAppPredictionService" translatable="false">org.f25.settings/org.f25.settings.PinnedAppsService</string>
</resources>
'''


NO_SHORTCUTS = '''<?xml version="1.0" encoding="utf-8"?>
<shortcuts xmlns:android="http://schemas.android.com/apk/res/android" />
'''


def manifest(target, pkg, always):
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="%s">\n'
            '    <overlay android:targetPackage="%s" android:isStatic="%s" android:priority="998" />\n'
            '    <application android:hasCode="false" />\n'
            '</manifest>\n') % (pkg, target, 'true' if always else 'false')


def build(tools, jar, key, cert, outdir, name, target, files, always=True):
    """files: {relative res path: text}"""
    aapt2, zipalign, apksigner = tools
    with tempfile.TemporaryDirectory() as tmp:
        for rel, text in files.items():
            p = os.path.join(tmp, 'res', rel)
            os.makedirs(os.path.dirname(p), exist_ok=True)
            open(p, 'w', encoding='utf-8').write(text)
        open(os.path.join(tmp, 'AndroidManifest.xml'), 'w', encoding='utf-8').write(
            manifest(target, 'org.f25.fix.' + name.lower(), always))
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
    a = ap.parse_args()
    tools = (bo.find_tool(a.sdk, 'aapt2'), bo.find_tool(a.sdk, 'zipalign'), bo.find_tool(a.sdk, 'apksigner'))
    jar = sorted(glob.glob(os.path.join(a.sdk, 'platforms', 'android-*', 'android.jar')))[-1]
    os.makedirs(a.out, exist_ok=True)
    build(tools, jar, a.key, a.cert, a.out, 'CarrierConfig', 'com.android.carrierconfig', {'xml/vendor.xml': VENDOR_XML})
    build(tools, jar, a.key, a.cert, a.out, 'Launcher', 'com.android.launcher3', {'values/values.xml': LAUNCHER_VALUES})
    build(tools, jar, a.key, a.cert, a.out, 'Framework', 'android', {'values/values.xml': FRAMEWORK_VALUES})
    build(tools, jar, a.key, a.cert, a.out, 'NoShortcuts', 'com.android.settings', {'xml/shortcuts.xml': NO_SHORTCUTS}, always=False)


if __name__ == '__main__':
    main()
