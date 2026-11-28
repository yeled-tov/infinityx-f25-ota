#!/usr/bin/env python3
"""Find the newest Infinity-X arm64-ab GAPPS GSI release and print GitHub Actions outputs.

Outputs (key=value lines): tag, asset, url, size, version, built (true if we already built this tag).
usage: find_upstream.py [--tag TAG] [--state ota.json]
"""
import argparse
import json
import os
import re
import sys
import urllib.request

UPSTREAM = 'Doze-off/ProjectInfinity-X_gsi'
ASSET_RE = re.compile(r'^Infinity-X-(?P<ver>[0-9.]+)-GSI_treble_arm64-ab-GAPPS-Official-(?P<date>\d{8})\.img\.xz$')


def api(path):
    req = urllib.request.Request('https://api.github.com' + path, headers={'User-Agent': 'f25-ota-builder'})
    tok = os.environ.get('GH_TOKEN') or os.environ.get('GITHUB_TOKEN')
    if tok:
        req.add_header('Authorization', 'Bearer ' + tok)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--tag', default='')
    ap.add_argument('--state', default='ota.json')
    ap.add_argument('--body-out', default='', help='write the upstream release notes here')
    a = ap.parse_args()
    rels = [api('/repos/%s/releases/tags/%s' % (UPSTREAM, a.tag))] if a.tag else api('/repos/%s/releases?per_page=10' % UPSTREAM)
    for rel in rels:
        if rel.get('draft') or rel.get('prerelease'):
            continue
        for asset in rel.get('assets', []):
            m = ASSET_RE.match(asset['name'])
            if not m:
                continue
            built = False
            try:
                st = json.load(open(a.state, encoding='utf-8'))
                built = st.get('upstream_tag') == rel['tag_name'] and st.get('upstream_asset') == asset['name']
            except (OSError, ValueError):
                pass
            print('tag=%s' % rel['tag_name'])
            print('asset=%s' % asset['name'])
            print('url=%s' % asset['browser_download_url'])
            print('size=%d' % asset['size'])
            print('version=%s' % m.group('ver'))
            print('date=%s' % m.group('date'))
            print('built=%s' % ('true' if built else 'false'))
            if a.body_out:
                with open(a.body_out, 'w', encoding='utf-8') as f:
                    f.write(rel.get('body') or '')
            return
    print('no matching upstream asset found', file=sys.stderr)
    sys.exit(1)


if __name__ == '__main__':
    main()
