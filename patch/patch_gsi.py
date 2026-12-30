#!/usr/bin/env python3
"""Patch an Infinity-X GSI system image (ext4, raw) in place for the Qin F25 (MT6768, TrustKernel Keymaster 4.1).

Only file contents are modified, never sizes or inodes, so the rest of the image stays byte-identical:
/system/bin/rw-system.sh (space for the new lines is taken from comment lines) and one instruction of
/system/bin/phh-ota.

Fixes (both needed for TrustKernel Keymaster 4.1 on GSIs whose bootloader only passes verifiedbootstate):
 1. ro.boot.vbmeta.digest is restored early from /metadata/phh/vbmeta_digest (init no longer sets it).
 2. the TrustKernel HAL binary + the vendor libs that read the version props are rewritten through the GSI's own
    fixSPL() tmpfs/bind-mount mechanism, because the libc per-process "debug.phh.props" redirect no longer works.
Extra:
 3. ro.f25.ota_url points at this project's ota.json for our own updater (F25 settings). Since update 9
   ro.system.ota.json_url stays empty: the Treble app updater would install the full image without root.
 4. phh-ota creates its update slot with a fixed 4 GiB size, but Infinity-X GAPPS images are bigger (4.27 GiB for 4.2),
    so an on-phone update fails at the end of the download. The slot is raised to 6 GiB. Note: the slot is created
    by the phh-ota of the system that is *running* when the update is installed.
 5. the OS sees a locked bootloader / verified boot (INTEGRITY_BLOCK) without Magisk; the TEE keeps the real state.
 6. rw-system.sh does its work in 2 seconds instead of 5: init waits for it at every start (see quicker()).
 7. /system/bin/init starts a new system from the update slot once only, and works with an old Magisk in the boot
    partition (patch_init.py).

usage: patch_gsi.py IMAGE [--ota-url URL] [--date-utc N] [--check]
"""
import argparse
import os
import re
import shlex
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import patch_init  # noqa: E402
from ext4x import Ext4  # noqa: E402

RW = '/system/bin/rw-system.sh'
MARK = '# [f25-fix]'

# The TrustKernel HAL refuses to configure with an empty digest. Its value is not bound to keys (it changes on
# every normal OTA), so a stable per-device value is enough: the saved one, else one derived from the serial
# number and saved, so clean installs on any F25 work too.
DIGEST_BLOCK = (
    '\n' + MARK + ' restore ro.boot.vbmeta.digest for the TrustKernel keymaster\n'
    'if [ -z "$(getprop ro.boot.vbmeta.digest)" ]; then\n'
    '    f=/metadata/phh/vbmeta_digest\n'
    '    [ -s $f ] || { mkdir -p /metadata/phh; echo "$(getprop ro.serialno)-f25" | sha256sum | cut -c1-64 > $f; }\n'
    '    d=$(cut -c1-64 $f 2>/dev/null)\n'
    '    [ -n "$d" ] || d=$(echo "$(getprop ro.serialno)-f25" | sha256sum | cut -c1-64)\n'
    '    resetprop_phh ro.boot.vbmeta.digest "$d"\n'
    'fi\n')

OTA_BLOCK = (
    MARK + ' updates for this phone\n'
    'resetprop_phh ro.f25.ota_url "{url}"\n')

# build date shown to the updater = upstream date + patch revision (lets a re-patched build count as newer)
DATE_BLOCK = MARK + ' build revision\nresetprop_phh ro.system.build.date.utc "{date}"\n'
UPDATE_BLOCK = MARK + ' our update number\nresetprop_phh ro.f25.update "{n}"\n'
# Bluetooth name of a phone with no Bluetooth settings yet (else it is the model id, "F22Pro" in the F25). The F21's chip
# says it can report erroneous data and then refuses the command for it, and Bluetooth starts over and over.
BTNAME_BLOCK = (
    MARK + ' Bluetooth: its name, and what the chip of the F21 cannot do\n'
    'if [ "$(getprop ro.board.platform)" = mt6761 ]; then\n'
    '    resetprop_phh bluetooth.device.default_name "Qin F21 Pro"\n'
    '    resetprop_phh bluetooth.hci.erroneous_data_reporting.enabled false\n'
    'else\n'
    '    resetprop_phh bluetooth.device.default_name "Qin F25"\n'
    'fi\n')

# Tell the OS (Play Protect / Play Integrity BASIC, and apps that read these) that the bootloader is locked and the
# boot is verified, so the phone is seen as a stock F25 - WITHOUT root. This is exactly what the PlayIntegrityFix
# Magisk module used to set; baking it into rw-system.sh means a phone with no Magisk is covered too. It is safe for
# the TrustKernel keymaster: the fixSPL sed below rewrites the HAL + vendor libs to read ro.keymaster.xxx.vbootstt /
# ro.keymaster.xxx.vbmetastat (the real values), so the TEE never sees these OS-level props. The device keeps its
# own real fingerprint (no Pixel/other-device spoof). STRONG/DEVICE still need the root keybox (tricky_store).
INTEGRITY_BLOCK = (
    MARK + ' report a locked/verified bootloader to the OS, no root needed (TEE reads the renamed props)\n'
    'resetprop_phh ro.boot.verifiedbootstate green\n'
    'resetprop_phh vendor.boot.verifiedbootstate green\n'
    'resetprop_phh ro.boot.vbmeta.device_state locked\n'
    'resetprop_phh vendor.boot.vbmeta.device_state locked\n'
    'resetprop_phh ro.boot.flash.locked 1\n')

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


PHH_OTA = '/system/bin/phh-ota'
INIT = '/system/bin/init'
# IImageManager::CreateBackingImage(name, size, flags, ...) is called with the size in x2
SLOT_OLD = struct.pack('<II', 0xD2C00022, 0x2A1F03E3)  # mov x2, #0x100000000 (4 GiB) ; mov w3, wzr
SLOT_NEW = struct.pack('<II', 0xB26107E2, 0x2A1F03E3)  # mov x2, #0x180000000 (6 GiB) ; mov w3, wzr
SLOT_SIZE = 6 << 30


class PatchError(Exception):
    pass


def file_extents(fs, n):
    ino = fs.inode(n)
    if not struct.unpack_from('<I', ino, 32)[0] & 0x80000:
        raise PatchError('inode %d is not extent mapped' % n)
    return fs.extents(ino[40:100])


def assert_exclusive(fs, targets):
    """The image is built with shared_blocks (dedup): make sure no other inode uses the blocks we overwrite."""
    sb = fs.read_at(1024, 1024)
    if not struct.unpack_from('<I', sb, 0x64)[0] & 0x4000:
        return
    blocks = {}
    for n, exts in targets.items():
        for _l, ln, p, _u in exts:
            for b in range(p, p + ln):
                blocks[b] = n
    lo, hi = min(blocks), max(blocks)
    for n in range(1, struct.unpack_from('<I', sb, 0)[0] + 1):
        if n in targets:
            continue
        ino = fs.inode(n)
        if struct.unpack_from('<H', ino, 26)[0] == 0:
            continue
        flags = struct.unpack_from('<I', ino, 32)[0]
        if not flags & 0x80000 or flags & 0x10000000:
            continue
        try:
            exts = fs.extents(ino[40:100])
        except ValueError:
            continue
        for _l, ln, p, _u in exts:
            if p <= hi and p + ln > lo:
                shared = [b for b in range(max(p, lo), min(p + ln, hi + 1)) if b in blocks]
                if shared:
                    raise PatchError('block %d of inode %d is shared with inode %d' % (shared[0], blocks[shared[0]], n))


def insert_after(text, anchor, block, what):
    n = text.count(anchor)
    if n != 1:
        raise PatchError('%s: anchor found %d times: %r' % (what, n, anchor.strip()[:70]))
    return text.replace(anchor, anchor + block)


def build_new_text(text, ota_url, date_utc='', update=''):
    if MARK in text:
        raise PatchError('image is already patched')
    t = quicker(text)
    extra = (OTA_BLOCK.format(url=ota_url) if ota_url else '') + (DATE_BLOCK.format(date=date_utc) if date_utc else '')
    extra += UPDATE_BLOCK.format(n=update) if update else ''
    extra += BTNAME_BLOCK
    extra += INTEGRITY_BLOCK
    extra += QUICK_BLOCK
    t = insert_after(t, 'setprop sys.usb.ffs.aio_compat true\n', DIGEST_BLOCK + extra, 'digest/ota')
    t = insert_after(t, '        setprop ro.keymaster.brn Android\n', KM_BLOCK, 'keymaster block')
    loop_old = ' $additional; do\n'
    if t.count(loop_old) != 1:
        raise PatchError('fixSPL loop anchor found %d times' % t.count(loop_old))
    t = t.replace(loop_old, ' $additional $kmfix; do\n')
    t = insert_after(t, "                -e 's/ro.product.brand/ro.keymaster.brn/g' \\\n", SED_EXTRA, 'sed list')
    return t


# rw-system.sh is for every phone there is. Seventy times it asks what phone this is, with two new programs each time, and it
# reads whole partitions to look for a name that only phones of Oppo have. On our two phones (mt6761: F21 Pro, mt6768: F25) the
# answers are known: q() says no without asking. Other phones are asked as before.
QUICK_BLOCK = (
    MARK + ' questions about phones of other makers: on ours the answer is no\n'
    'case "$(getprop ro.board.platform)" in mt6761|mt6768) ours=1 ;; *) ours= ;; esac\n'
    'q() { [ -z "$ours" ] || return 1; local n=$1; shift; getprop "$n" | grep "$@"; }\n'
    + MARK + ' files are read in bigger pieces until the phone is up (f25fast.rc)\n'
    'for f in /sys/block/dm-*/queue/read_ahead_kb; do echo 1024 > "$f"; done\n')
# what those properties are on our phones: the F25, the F21 as its maker sells it, and the F21 with a vendor made for older GSIs
OURS = {
    'ro.vendor.build.fingerprint': (
        'QIN/F22Pro-GL/F22Pro:12/SP1A.210812.016/1762503610:user/release-keys',
        'Qin/full_k61v1_64_gms/k61v1_64_bsp:11/RP1A.200720.011/51:user/release-keys',
        'alps/full_k61v1_64_bsp/k61v1_64_bsp:11/RP1A.200720.011/427:user/release-keys',
        'google/sailfish/sailfish:10/QP1A.191005.007.A3/5972272:user/release-keys',
        # the newer F21 Pro (a red strip in its charging socket), versions 2.0.3 and 3.0.2
        'Android/Android/Android:11/RP1A.200720.011/1762416485:user/release-keys',
        'Android/Android/Android:11/RP1A.200720.011/1761551476:user/release-keys'),
    'ro.build.overlay.deviceid': ('',),       # set by this script itself, from the name of an Oppo phone
}
QUESTION = re.compile(r'getprop (%s)[ \t]*\|\s*grep(?=\s)' % '|'.join(re.escape(k) for k in OURS))


def grep_words(text, at):
    """The words that grep gets in the command that goes on at `at`."""
    quote, i = '', at
    while i < len(text):
        c = text[i]
        if c == '\\' and quote != "'":
            i += 2
            continue
        if quote:
            quote = '' if c == quote else quote
        elif c in '"\'':
            quote = c
        elif c in ';&|)\n':
            break
        i += 1
    return shlex.split(text[at:i].replace('\\\n', ' '))


def grep_says(words, value):
    """What `grep WORDS` answers to a line. Only the options this script uses; anything else is an error."""
    flags, patterns, rest = set(), [], list(words)
    while rest:
        w = rest.pop(0)
        if w == '-e' and rest:
            patterns.append(rest.pop(0))
        elif re.fullmatch('-[qiEF]+', w):
            flags |= set(w[1:])
        elif not w.startswith('-') and not patterns:
            patterns.append(w)
        else:
            raise PatchError('a question that cannot be judged: grep %r' % (words,))
    if not patterns or any(c in p for p in patterns for c in '\\$`'):
        raise PatchError('a question that cannot be judged: grep %r' % (words,))
    for p in patterns:
        if 'F' in flags:
            p = re.escape(p)
        elif 'E' not in flags:                # there these are letters like any other
            p = re.sub(r'([()|+?{}])', r'\\\1', p)
        if re.search(p, value, re.I if 'i' in flags else 0):
            return True
    return False


def quicker(text):
    kept = []

    def one(m):
        words = grep_words(text, m.end())
        if any(grep_says(words, value) for value in OURS[m[1]]):      # yes on one of our phones: it has to be asked
            kept.append(' '.join(words))
            return m[0]
        return 'q ' + m[1]
    t, n = QUESTION.subn(one, text)
    if n - len(kept) < 40:
        raise PatchError('only %d questions about other phones found; upstream changed rw-system.sh?' % n)
    print('rw-system.sh: %d of %d questions about other phones need no answer; still asked: %s' % (n - len(kept), n, kept))
    # The place of the version is in the head of a vbmeta partition, and that is never longer than 64 KiB (VBMETA_MAX_SIZE of
    # libavb). The rest of these partitions, tens of megabytes, is empty.
    for old, new, what in (
            ('$(strings -n 2 /dev/block/by-name/vbmeta* |',
             '$(for v in /dev/block/by-name/vbmeta*; do head -c 65536 "$v"; done | strings -n 2 |', 'vbmeta'),
            ('    if [ -b "$part" ];then\n', '    if [ -z "$ours" ] && [ -b "$part" ];then\n', 'name of an Oppo phone')):
        if t.count(old) != 1:
            raise PatchError('%s: found %d times' % (what, t.count(old)))
        t = t.replace(old, new)
    return t


def fit_length(text, size):
    """Shrink pure comment lines (never the shebang, never our own) until the encoded size equals `size`; what is too short gets
    a last line of comment."""
    short = size - len(text.encode('utf-8'))
    if short > 0:
        text += ('' if text.endswith('\n') else '\n')
        short = size - len(text.encode('utf-8'))
        return text + ('#' * (short - 1) + '\n' if short else '')
    lines = text.split('\n')
    over = -short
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
    """Write `data` over the file's blocks. Holes (sparse files such as phh-ota) must stay all-zero."""
    size = len(data)
    covered = []
    for lblk, ln, pblk, uninit in exts:
        start = lblk * fs.bs
        if start >= size:
            continue
        if uninit or not pblk:
            raise PatchError('unexpected uninitialized extent')
        covered.append((start, min(start + ln * fs.bs, size), pblk))
    pos = 0
    for a, b, _p in sorted(covered):
        if a > pos and any(data[pos:a]):
            raise PatchError('non-zero data would fall into a hole of the file')
        pos = max(pos, b)
    if any(data[pos:size]):
        raise PatchError('data is longer than the mapped blocks')
    with open(img, 'r+b') as f:
        for a, b, pblk in covered:
            f.seek(pblk * fs.bs)
            f.write(data[a:b])


def phh_ota_new_data(fs):
    """Returns (inode, new bytes) or (None, reason)."""
    try:
        n = fs.lookup(PHH_OTA)
    except FileNotFoundError:
        return None, 'phh-ota not in image'
    data = fs.data(n)
    if SLOT_OLD not in data and data.count(SLOT_NEW) == 1:
        return None, 'phh-ota already uses 6 GiB'
    if data.count(SLOT_OLD) != 1:
        return None, 'phh-ota slot-size instruction not found (%d matches); upstream changed it?' % data.count(SLOT_OLD)
    return n, data.replace(SLOT_OLD, SLOT_NEW)


def slot_4g(img):
    if os.path.getsize(img) > 4 << 30:
        raise PatchError('image is bigger than a slot of 4 GiB')
    fs = Ext4(img)
    n = fs.lookup(PHH_OTA)
    data = fs.data(n)
    if data.count(SLOT_NEW) != 1:
        if SLOT_OLD in data:
            print('phh-ota has a slot of 4 GiB')
            return
        raise PatchError('phh-ota slot-size instruction not found')
    exts, new = file_extents(fs, n), data.replace(SLOT_NEW, SLOT_OLD)
    assert_exclusive(fs, {n: exts})
    write_in_place(img, fs, exts, new)
    fs.f.close()
    if Ext4(img).data(n) != new:
        raise PatchError('verification failed for phh-ota')
    print('patched %s: update slot 6 GiB -> 4 GiB' % PHH_OTA)


def renumbered(orig, number):
    text, found = re.subn(r'^(resetprop_phh ro\.f25\.update ")\d+(")$', r'\g<1>%d\2' % number, orig.decode('utf-8'), flags=re.M)
    if found != 1:
        raise PatchError('our update number: found %d times' % found)
    return fit_length(text, len(orig)).encode('utf-8')


def renumber(img, number):
    """The Qin F21 Pro counts its own updates: its image, made from the one of the F25, gets its own number."""
    fs = Ext4(img)
    n = fs.lookup(RW)
    new, exts = renumbered(fs.data(n), number), file_extents(fs, n)
    assert_exclusive(fs, {n: exts})
    write_in_place(img, fs, exts, new)
    fs.f.close()
    if Ext4(img).data(n) != new:
        raise PatchError('verification failed for our update number')
    print('patched %s: update number %d' % (RW, number))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('image')
    ap.add_argument('--ota-url', default='')
    ap.add_argument('--date-utc', default='', help='value for ro.system.build.date.utc (upstream + revision)')
    ap.add_argument('--f25-update', default='', help='our update number (ro.f25.update)')
    ap.add_argument('--slot-4g', action='store_true', help='only give phh-ota its slot of 4 GiB back (Qin F21 Pro)')
    ap.add_argument('--renumber', type=int, default=0, help='only exchange our update number (ro.f25.update)')
    ap.add_argument('--check', action='store_true', help='only verify the patch would apply')
    a = ap.parse_args()
    if a.slot_4g or a.renumber:
        if a.slot_4g:
            slot_4g(a.image)
        if a.renumber:
            renumber(a.image, a.renumber)
        return
    if os.path.getsize(a.image) > SLOT_SIZE:
        raise PatchError('image is bigger than the 6 GiB update slot')
    fs = Ext4(a.image)
    n = fs.lookup(RW)
    exts = file_extents(fs, n)
    orig = fs.data(n)
    text = orig.decode('utf-8')
    new = fit_length(build_new_text(text, a.ota_url, a.date_utc, a.f25_update), len(orig)).encode('utf-8')
    on, onew = phh_ota_new_data(fs)
    writes = {n: (exts, new)}
    # a start from an update slot: once only, and without what an old Magisk left (patch_init.py). A phone that cannot return from
    # an update by itself is not what we promise, so without this there is no update.
    i = fs.lookup(INIT)
    try:
        writes[i] = (file_extents(fs, i), patch_init.patched(fs.data(i)))
    except patch_init.InitError as e:
        raise PatchError('%s: %s' % (INIT, e))
    if on is None:
        print('::warning::%s' % onew)
    else:
        writes[on] = (file_extents(fs, on), onew)
    assert_exclusive(fs, {k: v[0] for k, v in writes.items()})
    if a.check:
        print('OK: patch applies (%s)' % ', '.join(str(k) for k in writes))
        return
    for k, (e, d) in writes.items():
        write_in_place(a.image, fs, e, d)
    fs.f.close()
    back = Ext4(a.image)
    for k, (_e, d) in writes.items():
        if back.data(k) != d:
            raise PatchError('verification failed for inode %d' % k)
    print('patched %s (%d bytes, same length)' % (RW, len(orig)))
    print('patched %s: a new system is started once, and without what an old Magisk left' % INIT)
    if on is not None:
        print('patched %s: update slot 4 GiB -> 6 GiB' % PHH_OTA)


if __name__ == '__main__':
    try:
        main()
    except PatchError as e:
        print('PATCH FAILED: %s' % e, file=sys.stderr)
        sys.exit(2)
