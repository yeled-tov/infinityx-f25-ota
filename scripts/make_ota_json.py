#!/usr/bin/env python3
"""Write ota.json in the format read by the Treble app updater (me.phh.treble.app.UpdaterActivity):
{"date": <ro.system.build.date.utc>, "version": "...", "variants": [{"name": ..., "size": ..., "url": ...}]}
Extra keys (upstream_*, sha256) are ignored by the phone and used by the builder.
"""
import argparse
import json

ap = argparse.ArgumentParser()
ap.add_argument('--out', default='ota.json')
ap.add_argument('--date', required=True, help='ro.system.build.date.utc of the patched image')
ap.add_argument('--version', required=True)
ap.add_argument('--url', required=True)
ap.add_argument('--size', required=True, type=int)
ap.add_argument('--sha256', required=True)
ap.add_argument('--img-size', default='', help='size of the uncompressed system image')
ap.add_argument('--img-sha256', default='', help='sha256 of the uncompressed system image')
ap.add_argument('--variants', default='infinity_gsi', help='comma separated variant names')
ap.add_argument('--patch-rev', default='')
ap.add_argument('--f25-update', required=True, type=int)
ap.add_argument('--source-hash', required=True)
ap.add_argument('--changelog-file', default='')
ap.add_argument('--upstream-tag', required=True)
ap.add_argument('--upstream-asset', required=True)
a = ap.parse_args()
doc = {
    'date': str(a.date),
    'version': a.version,
    'variants': [{'name': v.strip(), 'size': str(a.size), 'url': a.url} for v in a.variants.split(',') if v.strip()],
    'sha256': a.sha256,
    'img_size': str(a.img_size),
    'img_sha256': a.img_sha256,
    'f25_update': a.f25_update,
    'source_hash': a.source_hash,
    'changelog': open(a.changelog_file, encoding='utf-8').read().strip() if a.changelog_file else '',
    'upstream_tag': a.upstream_tag,
    'upstream_asset': a.upstream_asset,
}
with open(a.out, 'w', encoding='utf-8') as f:
    json.dump(doc, f, ensure_ascii=False, indent=2)
    f.write('\n')
print(json.dumps(doc, ensure_ascii=False))
