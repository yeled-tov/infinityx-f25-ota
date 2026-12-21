#!/usr/bin/env python3
"""Fetch the current Pixel 9 Pro (caiman) BETA build fingerprint and write f25-pif.json.

Why: the phone passes Play Integrity BASIC only while it reports a *current* Pixel beta build - Google retires
each beta after a while, and when ours expires the phone drops to Labels: [] and the Play Store blocks apps
(this happened 2026-12). A beta fingerprint is used on purpose: Google does not enforce hardware key attestation
for beta builds, so the phone passes on the software path (spoofProvider=true) without a keybox, which the Qin F25
keymaster cannot provide anyway. The fingerprint comes straight from Google's public beta OTA download pages
(no login, no Flash-Tool API) - the OTA zip's metadata block, in the first few KB, holds post-build etc.

Output: a one-line f25-pif.json (same shape the ROM's built-in PIF reads from secure setting spoof_pif_config).
On the phone, f25d pif_sync fetches this file from the repo and refreshes the live config twice a day.

  fetch_pif.py [--out f25-pif.json]      # exit 0 and write only on success; exit 2 and touch nothing on failure
"""
import argparse
import json
import re
import sys
import urllib.request

UA = {'User-Agent': 'Mozilla/5.0 (f25-ota)'}
# Pixel 9 Pro. We always spoof this one device, so these never change; only the build does.
DEVICE, PRODUCT, MODEL = 'caiman', 'caiman_beta', 'Pixel 9 Pro'
# newest beta channel first; each is an "about/versions" OTA page that lists the <product>_beta OTA zips
PAGES = ['https://developer.android.com/about/versions/18/download-ota',
         'https://developer.android.com/about/versions/17/download-ota',
         'https://developer.android.com/about/versions/16/download-ota']


def get(url, rng=None):
    req = urllib.request.Request(url, headers=dict(UA))
    if rng:
        req.add_header('Range', 'bytes=%d-%d' % rng)
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def newest_caiman_ota():
    """Return (fingerprint, security_patch) for the newest caiman beta OTA we can find, or (None, None)."""
    for page in PAGES:
        try:
            html = get(page).decode('utf-8', 'replace')
        except Exception as e:                       # noqa: BLE001 - any network/HTTP error -> try the next page
            print('page %s: %s' % (page, e), file=sys.stderr)
            continue
        m = re.search(r'https://dl\.google\.com/developers/android/[^"\s<>]+?/caiman_beta-ota-[^"\s<>]+?\.zip', html)
        if not m:
            continue
        zip_url = m.group(0)
        try:
            head = get(zip_url, (0, 32767)).decode('latin1')      # metadata lives at the very start of an OTA zip
        except Exception as e:                       # noqa: BLE001
            print('zip %s: %s' % (zip_url, e), file=sys.stderr)
            continue
        fp = re.search(r'post-build=([^\n\x00]+)', head)
        sp = re.search(r'post-security-patch-level=([^\n\x00]+)', head)
        if fp and '/caiman_beta/' in fp.group(1):
            return fp.group(1).strip(), (sp.group(1).strip() if sp else '')
    return None, None


def build_config(fp, patch):
    # fingerprint: BRAND/PRODUCT/DEVICE:RELEASE/ID/INCREMENTAL:TYPE/TAGS
    m = re.match(r'(\w+)/([\w.]+)/(\w+):([^/]+)/([^/]+)/([^:]+):(\w+)/([\w-]+)', fp)
    if not m:
        raise ValueError('unexpected fingerprint: ' + fp)
    brand, product, device, release, bid, incr, typ, tags = m.groups()
    if device != DEVICE:
        raise ValueError('fingerprint is not %s: %s' % (DEVICE, fp))
    return {
        'TYPE': typ, 'TAGS': tags, 'ID': bid, 'BRAND': brand, 'DEVICE': device,
        'FINGERPRINT': fp, 'MANUFACTURER': 'Google', 'MODEL': MODEL, 'PRODUCT': product,
        'RELEASE': release, 'SECURITY_PATCH': patch or '', 'DEVICE_INITIAL_SDK_INT': '34',
        # software path: spoof the build to Google only, and make the keystore throw so the broken Qin keymaster
        # is never asked for an attestation (that is what kept the phone at Labels: [] once the keybox expired).
        'spoofBuild': 'true', 'spoofProps': 'true', 'spoofProvider': 'true', 'spoofSignature': 'false',
        'spoofVendingBuild': 'false', 'spoofVendingSdk': 'true', 'DEBUG': 'false',
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--out', default='f25-pif.json')
    a = ap.parse_args()
    fp, patch = newest_caiman_ota()
    if not fp:
        print('no caiman beta OTA found on any page', file=sys.stderr)
        return 2
    cfg = build_config(fp, patch)
    if not patch:
        print('warning: no security patch level found', file=sys.stderr)
    open(a.out, 'w', encoding='utf-8', newline='\n').write(json.dumps(cfg, separators=(',', ':')) + '\n')
    print(fp)
    return 0


if __name__ == '__main__':
    sys.exit(main())
