#!/usr/bin/env python3
"""The table of the keypad of the Qin F21 Pro: the system's own (Generic.kl) and three keys that it does not know. Without them the
star, the green key and OK do nothing, so no code of the dialer can be typed. The newer phone of that name (a red strip in its
charging socket) has another keypad under the same name: the general table knows its star and OK, but its green key is what others
call Enter. The older one has no such key, so one table serves both. Android takes a table with the name of the device
before the general one, also for the copy of the keypad that f25keys makes, so every other keyboard stays as it was.

usage: f21_keys.py SYSTEM.img OUT"""
import os
import re
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'patch'))
from ext4x import Ext4  # noqa: E402

GENERIC, OURS = '/system/usr/keylayout/Generic.kl', {227: 'STAR', 231: 'CALL', 352: 'DPAD_CENTER'}
OTHER = {28: ('ENTER', 'CALL')}               # a key of the newer phone: what the general table says, and what it is
# the other keys of this phone, which the general table has to know (the ones of f25keys.c too: it sends them as this device)
THEIRS = {**{n: str((n - 1) % 10) for n in range(2, 12)}, 522: 'STAR', 523: 'POUND', 353: 'DPAD_CENTER', 158: 'BACK', 139: 'MENU', 103: 'DPAD_UP', 108: 'DPAD_DOWN',
          105: 'DPAD_LEFT', 106: 'DPAD_RIGHT', 113: 'VOLUME_MUTE', 114: 'VOLUME_DOWN', 115: 'VOLUME_UP', 116: 'POWER', 143: 'WAKEUP',
          172: 'HOME', 99: 'SYSRQ', 580: 'APP_SWITCH', 583: 'ASSIST', 164: 'MEDIA_PLAY_PAUSE', 163: 'MEDIA_NEXT', 165: 'MEDIA_PREVIOUS'}

fs = Ext4(sys.argv[1])
text = fs.data(fs.lookup(GENERIC)).decode()
known = {int(n): key for n, key in re.findall(r'^key\s+(\d+)\s+(\w+)', text, re.M)}
wrong = {n: known.get(n) for n, key in THEIRS.items() if known.get(n) != key}
if wrong:
    sys.exit('f21_keys: %s has other keys than expected: %s' % (GENERIC, wrong))
new = {n: key for n, key in OURS.items() if known.get(n) != key}
if any(n in known for n in new):
    sys.exit('f21_keys: %s gives these keys another meaning: %s' % (GENERIC, {n: known[n] for n in new if n in known}))
for n, (was, key) in OTHER.items():
    text, found = re.subn(r'^(key\s+%d\s+)%s\b' % (n, was), r'\g<1>%s' % key, text, flags=re.M)
    if found != 1:
        sys.exit('f21_keys: key %d is not %s in %s' % (n, was, GENERIC))
with open(sys.argv[2], 'w', newline='\n') as f:
    f.write(text.rstrip('\n') + '\n\n# the keypad of the Qin F21 Pro\n' + ''.join('key %-5d %s\n' % k for k in sorted(new.items())))
print('f21_keys: %d keys of the system, %d of the phone: %s' % (len(known), len(new) + len(OTHER), ', '.join([*new.values(), *(k for _, k in OTHER.values())])))
