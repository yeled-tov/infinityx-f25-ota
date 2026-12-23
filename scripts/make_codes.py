#!/usr/bin/env python3
"""The codes of the dialer (*#*#CODE#*#*), as the system holds them: a salt and what a slow hash makes of every code.

    menu   the choice of an edition again        dev    the developer options
    reset  a factory reset                       apps   installing apps

The codes themselves are nowhere in this repository. They come from the secret F25_CODES of the repository
(Settings > Secrets and variables > Actions), a text like "menu=... dev=... reset=... apps=...", and never reach a log.
Without the secret a dry run gets codes nobody knows, and a build that would be published stops.

usage: F25_CODES="menu=1 dev=2 reset=3 apps=4" make_codes.py OUT [--rounds N] [--random]
       make_codes.py --key CODES_FILE CODE        what the app would answer for this code (for the tests)
"""
import hashlib
import os
import re
import secrets
import sys

NAMES = ('menu', 'dev', 'reset', 'apps')
ROUNDS = 200000          # about a second on the phone (EditionReceiver)
ANDROID = '4636 7780 2664 0588 0842 225 426 759 8351 8350 7262626 2432546 3646633'.split()     # Android answers to these itself


def key(code, salt, rounds):
    return hashlib.pbkdf2_hmac('sha256', code.encode(), bytes.fromhex(salt), rounds).hex()


def main():
    a = sys.argv[1:]
    if a[:1] == ['--key']:
        f = dict(x.split('=', 1) for x in open(a[1]).read().split())
        print(key(a[2], f['salt'], int(f['rounds'])))
        return
    rounds = int(a[a.index('--rounds') + 1]) if '--rounds' in a else ROUNDS
    if '--random' in a:
        codes = {n: ''.join(secrets.choice('0123456789') for _ in range(12)) for n in NAMES}
    else:
        codes = dict(re.findall(r'\b(\w+)\s*[=:]\s*(\d+)', os.environ.get('F25_CODES', '')))
        missing = [n for n in NAMES if n not in codes]
        if missing:
            sys.exit('::error::the secret F25_CODES is not set, or lacks: ' + ', '.join(missing))
        bad = [n for n in NAMES if not 3 <= len(codes[n]) <= 12 or codes[n] in ANDROID]
        if bad or len({codes[n] for n in NAMES}) != len(NAMES):
            sys.exit('::error::codes have 3 to 12 digits, differ from each other and from those of Android: ' + ', '.join(bad))
    salt = secrets.token_hex(16)
    with open(a[0], 'w', newline='\n') as f:
        f.write('salt=%s\nrounds=%d\n' % (salt, rounds))
        for n in NAMES:
            f.write('%s=%s\n' % (n, hashlib.sha256(key(codes[n], salt, rounds).encode()).hexdigest()))
    print('the four codes are in', a[0])


main()
