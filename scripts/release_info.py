#!/usr/bin/env python3
"""Our own update numbering and release notes.

  release_info.py plan    -> prints GitHub outputs: number (next update number), source_hash, source_changed
  release_info.py notes N --date DD.MM.YYYY --upstream-ver 4.2 --upstream-date YYYYMMDD [--upstream-body FILE]
                          -> turns the "## הבא" section of CHANGELOG.md into "## עדכון N ...", writes
                             notes.md (release notes), changelog.txt (this update, for ota.json) and
                             f25-changelog.txt (every update, plain text, shown in the phone's updater)

The source hash covers everything that ends up in the image, so any change to the fixes, the app, the
service or the translations produces a new numbered update automatically.
"""
import argparse
import json
import re
import subprocess
import sys

SOURCES = ['patch', 'f25', 'f21', 'i18n', 'scripts']
NEXT = '## הבא'


def source_hash():
    out = subprocess.run(['git', 'ls-tree', 'HEAD', '--'] + SOURCES, capture_output=True, text=True, check=True).stdout
    return subprocess.run(['git', 'hash-object', '--stdin'], input=out, capture_output=True, text=True, check=True).stdout.strip()


def load_state():
    try:
        return json.load(open('ota.json', encoding='utf-8'))
    except (OSError, ValueError):
        return {}


def plan():
    st = load_state()
    prev = int(st.get('f25_update') or 0)
    h = source_hash()
    print('number=%d' % (prev + 1))
    print('source_hash=%s' % h)
    print('source_changed=%s' % ('true' if st.get('source_hash') != h else 'false'))


def notes(a):
    text = open('CHANGELOG.md', encoding='utf-8').read()
    d = a.upstream_date
    up = 'Infinity-X %s מ-%s.%s.%s' % (a.upstream_ver, d[6:8], d[4:6], d[0:4])
    head = '## עדכון %d – %s (%s)' % (a.number, a.date, up)
    if NEXT not in text:
        sys.exit('CHANGELOG.md has no "%s" section' % NEXT)
    pre, rest = text.split(NEXT, 1)
    m = re.search(r'^## ', rest, re.M)
    body, after = (rest[:m.start()], rest[m.start():]) if m else (rest, '')
    body = body.strip()
    if not body:
        body = '**חדש**\n- בסיס חדש: %s. כל התיקונים של F25 נשמרו.' % up
    new_text = pre + NEXT + '\n\n' + head + '\n' + body + '\n\n' + after.lstrip('\n')
    open('CHANGELOG.md', 'w', encoding='utf-8', newline='\n').write(new_text)

    upstream = ''
    if a.upstream_body:
        try:
            upstream = open(a.upstream_body, encoding='utf-8').read().strip()
        except OSError:
            pass
    md = ['# עדכון F25 מספר %d' % a.number, '', 'מבוסס על %s.' % up, '', body, '']
    if upstream:
        md += ['', '<details><summary>מה חדש ב-Infinity-X (מהמפתחים, באנגלית)</summary>', '',
               upstream[:6000], '', '</details>', '']
    md += ['', '### התקנה',
           '- **מהטלפון:** הגדרות ← הגדרות F25 (או F21) ← עדכוני מערכת (מעדכון 4 ואילך; בגרסה ישנה יותר: הגדרות ← Treble ← Updater).',
           '- **מהמחשב:** מחלצים את קובץ ה-img.xz (7-Zip) ומריצים את FLASH.bat (fastboot).',
           '- לכל טלפון קובץ משלו: F25-Update ל-Qin F25, ו-F21-Update ל-Qin F21 Pro. אי אפשר להחליף ביניהם.', '']
    open('notes.md', 'w', encoding='utf-8', newline='\n').write('\n'.join(md))
    plain = re.sub(r'\*\*', '', body)
    open('changelog.txt', 'w', encoding='utf-8', newline='\n').write(plain + '\n')
    write_phone_changelog(new_text)
    print(head)


def write_phone_changelog(text):
    '''CHANGELOG.md -> plain text for the phone: every numbered update, newest first.'''
    i = text.find('## עדכון')
    out = []
    for line in (text[i:] if i >= 0 else '').splitlines():
        if line.startswith('## '):
            if out:
                out.append('')
            out.append(line[3:].strip())
        elif line.startswith('**') and line.rstrip().endswith('**'):
            out.append(line.strip().strip('*') + ':')
        elif line.startswith('  ') and out and out[-1].strip():
            out[-1] += ' ' + line.strip().replace('**', '').replace('`', '')   # wrapped bullet: one line on the phone
        else:
            out.append(line.replace('**', '').replace('`', ''))
    open('f25-changelog.txt', 'w', encoding='utf-8', newline='\n').write('\n'.join(out).strip() + '\n')


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest='cmd', required=True)
    sub.add_parser('plan')
    n = sub.add_parser('notes')
    n.add_argument('number', type=int)
    n.add_argument('--date', required=True)
    n.add_argument('--upstream-ver', required=True)
    n.add_argument('--upstream-date', required=True)
    n.add_argument('--upstream-body', default='')
    a = ap.parse_args()
    plan() if a.cmd == 'plan' else notes(a)


if __name__ == '__main__':
    main()
