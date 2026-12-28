#!/usr/bin/env python3
"""Our own update numbers and release notes. The Qin F25 and the Qin F21 Pro each have their own: a changelog, a number and a
page of the release. A phone gets an update only when there is something in it for that phone.

  release_info.py plan [--all true]
        -> GitHub outputs: source_hash, and for each phone NAME_number (its next update), NAME_last (its
           newest one so far) and NAME_run (whether this build makes an update for it); run (for any of them)
  release_info.py notes PHONE N --date DD.MM.YYYY --upstream-ver 4.2 --upstream-date YYYYMMDD
                  [--upstream-body FILE] [--repo OWNER/NAME] [--other N]
        -> turns the "## הבא" section of the phone's changelog into "## עדכון N ...", and writes notes-PHONE.md (its page),
           changelog-PHONE.txt (this update, for ota.json) and PHONE-changelog.txt (every update, plain text, for its updater)
  release_info.py page PHONE N [the same options]
        -> only those files, for an update that is in the changelog already

A new Infinity-X (--all) is an update for both. A change of ours is one for a phone when its changelog says what is new in it: lines
under "## הבא" of CHANGELOG.md (F25) or CHANGELOG-F21.md. What both get is written in both.

The source hash covers everything that ends up in the image. NAME-update.txt keeps the one its newest update was made of.
"""
import argparse
import json
import re
import subprocess
import sys

SOURCES = ['patch', 'f25', 'f21', 'i18n', 'scripts']
NEXT = '## הבא'
PHONES = {'F25': ('CHANGELOG.md', 'Qin F25'), 'F21': ('CHANGELOG-F21.md', 'Qin F21 Pro')}
MOST = 100000            # letters of a page: GitHub takes 125000


def source_hash():
    out = subprocess.run(['git', 'ls-tree', 'HEAD', '--'] + SOURCES, capture_output=True, text=True, check=True).stdout
    return subprocess.run(['git', 'hash-object', '--stdin'], input=out, capture_output=True, text=True, check=True).stdout.strip()


def read(path):
    try:
        return open(path, encoding='utf-8').read()
    except OSError:
        return ''


def write(path, text):
    open(path, 'w', encoding='utf-8', newline='\n').write(text)


def newest(phone, name):
    """What NAME-update.txt says about the newest update this phone has."""
    m = re.search(r'^%s=(.*)$' % name, read(phone.lower() + '-update.txt'), re.M)
    return m[1].strip() if m else ''


def last(phone):
    return int(newest(phone, 'update') or 0)


def section(text, head):
    """(what is before it, its head, its lines, what follows) of the section that begins with `head`, or None."""
    m = re.search(r'^%s(?=[ \n]|$).*$' % re.escape(head), text, re.M)
    if not m:
        return None
    end = re.search(r'^## ', text[m.end():], re.M)
    stop = m.end() + end.start() if end else len(text)
    return text[:m.start()], m[0], text[m.end():stop].strip(), text[stop:]


def news(phone):
    s = section(read(PHONES[phone][0]), NEXT)
    if not s:
        sys.exit('%s has no "%s" section' % (PHONES[phone][0], NEXT))
    return s[2]


def plan(a):
    try:
        state = json.loads(read('ota.json') or '{}')
    except ValueError:
        state = {}
    h = source_hash()
    print('source_hash=%s' % h)
    some = False
    for phone in PHONES:
        changed = (newest(phone, 'source') or state.get('source_hash')) != h
        run = a.all == 'true' or (changed and bool(news(phone)))
        some = some or run
        if changed and not run:
            print('%s: the sources changed, but nothing is written under "%s" of %s: no update for it' % (phone, NEXT, PHONES[phone][0]),
                  file=sys.stderr)
        print('%s_last=%d' % (phone, last(phone)))
        print('%s_number=%d' % (phone, last(phone) + 1))
        print('%s_run=%s' % (phone, str(run).lower()))
    print('run=%s' % str(some).lower())


def notes(a):
    path = PHONES[a.phone][0]
    text = read(path)
    s = section(text, NEXT)
    if not s:
        sys.exit('%s has no "%s" section' % (path, NEXT))
    if section(text, '## עדכון %d' % a.number):
        sys.exit('%s has an update %d already' % (path, a.number))
    d = a.upstream_date
    up = 'Infinity-X %s מ-%s.%s.%s' % (a.upstream_ver, d[6:8], d[4:6], d[0:4])
    head = '## עדכון %d – %s (%s)' % (a.number, a.date, up)
    same = '(%s)' % up in s[3].split('\n', 1)[0]            # as the update before it
    body = s[2] or '**חדש**\n- ' + ('אותה גרסה, נבנתה מחדש.' if same else 'בסיס חדש: %s. כל התיקונים של %s נשמרו.' % (up, a.phone))
    write(path, s[0] + NEXT + '\n\n' + head + '\n' + body + '\n\n' + s[3].lstrip('\n'))
    page(a)


def page(a):
    path, name = PHONES[a.phone]
    s = section(read(path), '## עדכון %d' % a.number)
    if not s:
        sys.exit('%s has no update %d' % (path, a.number))
    head, body, older = s[1], s[2], s[3].strip()
    base = re.search(r'\((Infinity-X [^)]*)\)', head)
    of = 'https://github.com/%s/releases/' % a.repo
    other = [p for p in PHONES if p != a.phone][0]
    md = ['# עדכון %s מספר %d' % (a.phone, a.number), '',
          'לטלפון **%s** בלבד.%s' % (name, ' מבוסס על %s.' % base[1] if base else ''), '', body, '']
    upstream = read(a.upstream_body).strip() if a.upstream_body else ''
    if upstream:                                       # (below, a line break inside a point is one on GitHub's page too)
        md += ['<details><summary>מה חדש ב-Infinity-X (מהמפתחים, באנגלית)</summary>', '', upstream[:6000], '', '</details>', '']
    md += ['### התקנה']
    if a.phone == 'F25':
        md += ['- **מהטלפון:** הגדרות ← הגדרות F25 ← עדכוני מערכת (מעדכון 4 ואילך; בגרסה ישנה יותר: הגדרות ← Treble ← Updater).',
               '- **מהמחשב:** מורידים את F25-Setup.exe מהקבצים שלמטה, בוחרים F25, ועושים מה שכתוב.'
               ' בלי התוכנה: מחלצים את קובץ ה-img.xz ‏(7-Zip) ומריצים את FLASH.bat, שנמצא ב-F25-flash-kit.zip.']
    else:
        md += ['- **מהטלפון:** הגדרות ← הגדרות F21 ← עדכוני מערכת.',
               '- **מהמחשב:** מורידים את [F25-Setup.exe](%slatest/download/F25-Setup.exe), בוחרים F21, ועושים מה שכתוב.' % of,
               '- **ב־F21 Pro החדש הפס שבשקע הטעינה אדום, והחלקים שבפנים אחרים.** בפעם הראשונה צורבים אותו רק עם תוכנת הצריבה 1.4.0 ומעלה,'
               ' ורק אם הוא כבר פתוח ועם גרסת היצרן 3.0.2. התוכנה בודקת את זה לפני שהיא מוחקת משהו.']
    n, tag = a.other or last(other), re.search(r'/download/([^/]+)/', newest(other, 'url'))
    tag = tag[1] if tag and not a.other else '%s-update-%d' % (other.lower(), n)
    if n:
        md += ['', 'ל־%s יש עדכונים משלו: [עדכון %s מספר %d](%stag/%s).' % (PHONES[other][1], other, n, of, tag)]
    md += ['']
    text = unwrap('\n'.join(md))
    older = unwrap(older)
    if older:
        room = MOST - len(text)
        if len(older) > room:                      # whole updates only
            older = older[:max(0, older.rfind('\n## ', 0, room))].strip()
        text += '\n<details><summary>העדכונים הקודמים של %s</summary>\n\n%s\n\n</details>\n' % (a.phone, older) if older else ''
    write('notes-%s.md' % a.phone.lower(), text)
    write('changelog-%s.txt' % a.phone.lower(), body.replace('**', '') + '\n')
    write('%s-changelog.txt' % a.phone.lower(), plain(head + '\n' + body + '\n\n' + s[3]))
    print(head)


def unwrap(text):
    """A point of the changelog goes on in the next lines, two spaces in; GitHub's page would break it there."""
    return re.sub(r'\n  (?=[^\s*-])', ' ', text)


def plain(text):
    '''From "## עדכון" on, as plain text for the phone: every update, newest first.'''
    out = []
    for line in text.splitlines():
        if line.startswith('## '):
            if out and out[-1]:
                out.append('')
            out.append(line[3:].strip())
        elif line.startswith('**') and line.rstrip().endswith('**'):
            out.append(line.strip().strip('*') + ':')
        elif line.startswith('  ') and out and out[-1].strip():
            out[-1] += ' ' + line.strip().replace('**', '').replace('`', '')   # wrapped bullet: one line on the phone
        else:
            out.append(line.replace('**', '').replace('`', ''))
    return '\n'.join(out).strip() + '\n'


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest='cmd', required=True)
    p = sub.add_parser('plan')
    p.add_argument('--all', default='', help='true: an update for every phone')
    for cmd in ('notes', 'page'):
        n = sub.add_parser(cmd)
        n.add_argument('phone', choices=list(PHONES))
        n.add_argument('number', type=int)
        n.add_argument('--date', default='', required=cmd == 'notes')
        n.add_argument('--upstream-ver', default='', required=cmd == 'notes')
        n.add_argument('--upstream-date', default='', required=cmd == 'notes')
        n.add_argument('--upstream-body', default='')
        n.add_argument('--repo', default='yeled-tov/infinityx-f25-ota')
        n.add_argument('--other', type=int, default=0, help='the update of the other phone that is published with this one')
    a = ap.parse_args()
    {'plan': plan, 'notes': notes, 'page': page}[a.cmd](a)


if __name__ == '__main__':
    main()
