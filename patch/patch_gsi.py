#!/usr/bin/env python3
"""Patch an Infinity-X GSI system image (ext4, raw) in place for the Qin F25 (MT6768, TrustKernel Keymaster 4.1).

Only /system/bin/rw-system.sh is modified, and only its contents: the file keeps its exact length and inode,
so the rest of the image stays byte-identical. Space for the new lines is taken from comment lines.

Fixes (both needed for TrustKernel Keymaster 4.1 on GSIs whose bootloader only passes verifiedbootstate):
 1. ro.boot.vbmeta.digest is restored early from /metadata/phh/vbmeta_digest (init no longer sets it).
 2. the TrustKernel HAL binary + the vendor libs that read the version props are rewritten through the GSI's own
    fixSPL() tmpfs/bind-mount mechanism, because the libc per-process "debug.phh.props" redirect no longer works.
Extra:
 3. ro.system.ota.json_url is pointed at this project's ota.json so the Treble app updater finds new builds.

usage: patch_gsi.py IMAGE [--ota-url URL] [--check]
"""
import argparse
import os
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from ext4x import Ext4  # noqa: E402

RW = '/system/bin/rw-system.sh'
MARK = '# [f25-fix]'

DIGEST_BLOCK = (
    '\n' + MARK + ' restore ro.boot.vbmeta.digest for the TrustKernel keymaster\n'
    'if [ -z "$(getprop ro.boot.vbmeta.digest)" ] && [ -s /metadata/phh/vbmeta_digest ]; then\n'
    '    resetprop_phh ro.boot.vbmeta.digest "$(cat /metadata/phh/vbmeta_digest)"\n'
    '    echo "phhfix: vbmeta digest restored" > /dev/kmsg 2>/dev/null\n'
    'fi\n')

OTA_BLOCK = (
    MARK + ' updates for this phone\n'
    '[ -z "$(getprop ro.system.ota.json_url)" ] && resetprop_phh ro.system.ota.json_url "{url}"\n')

# build date shown to the updater = upstream date + patch revision (lets a re-patched build count as newer)
DATE_BLOCK = MARK + ' build revision\nresetprop_phh ro.system.build.date.utc "{date}"\n'

KM_BLOCK = (
    '        ' + MARK + ' 17 libc ignores debug.phh.props: rewrite the TrustKernel HAL chain directly\n'
    '        kmfix=""\n'
    '        if [ -f /vendor/bin/hw/android.hardware.keymaster@4.1-service.trustkernel ]; then\n'
    '            setprop ro.keymaster.xxx.vbootstt "$(getprop ro.keymaster.xxx.verifiedbootstate)"\n'
    '            setprop ro.keymaster.xxx.vbmetastat "$(getprop ro.keymaster.xxx.vbmeta_state)"\n'
    '            kmfix="/vendor/bin/hw/android.hardware.keymaster@4.1-service.trustkernel'
    ' /vendor/lib64/libkeymaster4.so /vendor/lib64/libkeymaster4support.so'
    ' /vendor/lib64/libpuresoftkeymasterdevice.so"\n'
    '        fi\n')

SED_EXTRA = (
    "                -e 's/ro.boot.verifiedbootstate/ro.keymaster.xxx.vbootstt/g' \\\n"
    "                -e 's/ro.boot.vbmeta.device_state/ro.keymaster.xxx.vbmetastat/g' \\\n")

for a, b in (('ro.boot.verifiedbootstate', 'ro.keymaster.xxx.vbootstt'),
             ('ro.boot.vbmeta.device_state', 'ro.keymaster.xxx.vbmetastat')):
    assert len(a) == len(b)


class PatchError(Exception):
    pass


def insert_after(text, anchor, block, what):
    n = text.count(anchor)
    if n != 1:
        raise PatchError('%s: anchor found %d times: %r' % (what, n, anchor.strip()[:70]))
    return text.replace(anchor, anchor + block)


def build_new_text(text, ota_url, date_utc=''):
    if MARK in text:
        raise PatchError('image is already patched')
    t = text
    extra = (OTA_BLOCK.format(url=ota_url) if ota_url else '') + (DATE_BLOCK.format(date=date_utc) if date_utc else '')
    t = insert_after(t, 'setprop sys.usb.ffs.aio_compat true\n', DIGEST_BLOCK + extra, 'digest/ota')
    t = insert_after(t, '        setprop ro.keymaster.brn Android\n', KM_BLOCK, 'keymaster block')
    loop_old = ' $additional; do\n'
    if t.count(loop_old) != 1:
        raise PatchError('fixSPL loop anchor found %d times' % t.count(loop_old))
    t = t.replace(loop_old, ' $additional $kmfix; do\n')
    t = insert_after(t, "                -e 's/ro.product.brand/ro.keymaster.brn/g' \\\n", SED_EXTRA, 'sed list')
    return t


def fit_length(text, size):
    """Shrink pure comment lines (never the shebang, never our own) until the encoded size equals `size`."""
    lines = text.split('\n')
    over = len(text.encode('utf-8')) - size
    if over < 0:
        raise PatchError('new text is shorter than the original (unexpected)')
    for i, line in enumerate(lines):
        if over <= 0:
            break
        s = line.strip()
        if i == 0 or not s.startswith('#') or MARK in line or s.startswith('#!'):
            continue
        cur = len(line.encode('utf-8'))
        if cur <= 1:
            continue
        indent = line[:len(line) - len(line.lstrip())]
        new = indent + '#'
        saved = cur - len(new.encode('utf-8'))
        if saved > over:
            new = new + ' ' * (saved - over)
            saved = over
        lines[i] = new
        over -= saved
    if over > 0:
        raise PatchError('not enough comment room (%d bytes short)' % over)
    out = '\n'.join(lines)
    if len(out.encode('utf-8')) != size:
        raise PatchError('length mismatch after fitting')
    return out


def write_in_place(img, fs, exts, data):
    size = len(data)
    written = 0
    with open(img, 'r+b') as f:
        for lblk, ln, pblk, uninit in exts:
            start = lblk * fs.bs
            if start >= size:
                continue
            nb = min(ln * fs.bs, size - start)
            if uninit or not pblk:
                raise PatchError('unexpected uninitialized extent')
            f.seek(pblk * fs.bs)
            f.write(data[start:start + nb])
            written += nb
    if written != size:
        raise PatchError('short write')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('image')
    ap.add_argument('--ota-url', default='')
    ap.add_argument('--date-utc', default='', help='value for ro.system.build.date.utc (upstream + revision)')
    ap.add_argument('--check', action='store_true', help='only verify the patch would apply')
    a = ap.parse_args()
    fs = Ext4(a.image)
    n = fs.lookup(RW)
    ino = fs.inode(n)
    if not struct.unpack_from('<I', ino, 32)[0] & 0x80000:
        raise PatchError('rw-system.sh is not extent mapped')
    exts = fs.extents(ino[40:100])
    orig = fs.data(n)
    text = orig.decode('utf-8')
    new = fit_length(build_new_text(text, a.ota_url, a.date_utc), len(orig)).encode('utf-8')
    if a.check:
        print('OK: patch applies (%d bytes)' % len(orig))
        return
    write_in_place(a.image, fs, exts, new)
    fs.f.close()
    back = Ext4(a.image)
    if back.data(back.lookup(RW)) != new:
        raise PatchError('verification failed')
    print('patched %s (%d bytes, same length)' % (RW, len(orig)))


if __name__ == '__main__':
    try:
        main()
    except PatchError as e:
        print('PATCH FAILED: %s' % e, file=sys.stderr)
        sys.exit(2)
