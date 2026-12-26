#!/usr/bin/env python3
"""Each phone has its own updates: which one gets an update, its number, its page, its changelog. usage: tests/release.py"""
import os
import re
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOOL = os.path.join(HERE, 'scripts', 'release_info.py')
sys.path.insert(0, os.path.join(HERE, 'patch'))
import patch_gsi                                            # noqa: E402
bad = 0


def check(what, got, want):
    global bad
    print('ok  ' if got == want else 'FAIL', what, '' if got == want else '\n   got  %r\n   want %r' % (got, want))
    bad |= got != want


def put(name, text):
    open(name, 'w', encoding='utf-8', newline='\n').write(text)


def get(name):
    return open(name, encoding='utf-8').read()


def tool(*args):
    r = subprocess.run([sys.executable, '-X', 'utf8', TOOL, *args], capture_output=True, text=True, encoding='utf-8')
    if r.returncode:
        return 'error: ' + r.stderr.strip()
    return r.stdout


def plan(*args):
    kv = dict(x.split('=', 1) for x in tool('plan', *args).splitlines())
    return ' '.join('%s %s %s' % (p, kv[p + '_number'], kv[p + '_run']) for p in ('F25', 'F21')) + ' | ' + kv['run']


def git(*args):
    subprocess.run(['git', '-c', 'user.name=t', '-c', 'user.email=t@t', '-c', 'core.autocrlf=false', *args], check=True, capture_output=True)


def commit(source):
    os.makedirs('patch', exist_ok=True)
    put('patch/x', source)
    git('add', '-A')
    git('commit', '-qm', source, '--allow-empty')


def log(phone, news, *older):
    put({'F25': 'CHANGELOG.md', 'F21': 'CHANGELOG-F21.md'}[phone],
        '# יומן %s\n\n## הבא\n%s\n%s' % (phone, news, ''.join('\n## עדכון %d – 1.1.2026 (Infinity-X 4.3 מ-05.12.2026)\n- %s של %s\n' % (n, w, phone)
                                                          for n, w in older)))


def done(phone, number, of, tag=None):
    h = re.search('source_hash=(.*)', tool('plan'))[1]
    put(phone.lower() + '-update.txt', 'update=%d\nurl=https://github.com/me/r/releases/download/%s/x.img.xz\nsource=%s\n'
        % (number, tag or '%s-update-%d' % (phone.lower(), number), h if of else 'old'))


UP = ['--date', '2.1.2026', '--upstream-ver', '4.3', '--upstream-date', '20261205', '--repo', 'me/r']
os.chdir(tempfile.mkdtemp())
git('init', '-q')
put('ota.json', '{}')
log('F25', '', (24, 'ישן'))
log('F21', '', (7, 'ישן'))
commit('one')
done('F25', 24, True)
done('F21', 7, True)
check('nothing changed: nobody', plan(), 'F25 25 false F21 8 false | false')
check('a new Infinity-X, or a test: both, each with its own number', plan('--all', 'true'), 'F25 25 true F21 8 true | true')
commit('two')
check('changed, and nothing written about it: nobody', plan(), 'F25 25 false F21 8 false | false')
log('F21', '- חדש רק שם\n  וממשיך', (7, 'ישן'))
check('written for the F21 only', plan(), 'F25 25 false F21 8 true | true')
log('F25', '- חדש גם פה', (24, 'ישן'))
check('written for both', plan(), 'F25 25 true F21 8 true | true')
done('F21', 7, True)
check('the F21 has these sources already', plan(), 'F25 25 true F21 8 false | true')
os.remove('f21-update.txt')
put('ota.json', '{"source_hash": "other"}')
check('its first update', plan(), 'F25 25 true F21 1 true | true')
done('F21', 7, False, 'f25-update-24')

tool('notes', 'F21', '8', *UP)
page = get('notes-f21.md')
check('the changelog of the F21 has the update', [x for x in get('CHANGELOG-F21.md').split('\n') if x.startswith('## ')],
      ['## הבא', '## עדכון 8 – 2.1.2026 (Infinity-X 4.3 מ-05.12.2026)', '## עדכון 7 – 1.1.2026 (Infinity-X 4.3 מ-05.12.2026)'])
check('the changelog of the F25 is as it was', 'חדש גם פה' in get('CHANGELOG.md') and '## עדכון 25' not in get('CHANGELOG.md'), True)
check('its page: its news in one line, its older update, nothing of the F25',
      ('- חדש רק שם וממשיך' in page, 'ישן של F21' in page, 'של F25\n' in page), (True, True, False))
check('and a link to the page of the F25', re.findall(r'releases/tag/[^)]*', page), ['releases/tag/f25-update-24'])
check('what its phone shows', get('f21-changelog.txt'), 'עדכון 8 – 2.1.2026 (Infinity-X 4.3 מ-05.12.2026)\n- חדש רק שם וממשיך\n\n'
      'עדכון 7 – 1.1.2026 (Infinity-X 4.3 מ-05.12.2026)\n- ישן של F21\n')
check('only this update', get('changelog-f21.txt'), '- חדש רק שם\n  וממשיך\n')
check('twice the same number is an error', tool('notes', 'F21', '8', *UP).startswith('error: CHANGELOG-F21.md has an update 8 already'), True)
tool('notes', 'F25', '25', '--other', '8', *UP)
page = get('notes-f25.md')
check('both at once: the page of the F25 leads to the new one of the F21', re.findall(r'releases/tag/[^)]*', page), ['releases/tag/f21-update-8'])
check('and holds nothing of it', 'חדש רק שם' in page or 'של F21\n' in page, False)
tool('notes', 'F25', '26', *UP)
check('built again with no news', 'אותה גרסה, נבנתה מחדש' in get('notes-f25.md'), True)
UP[5] = '20270105'
tool('notes', 'F25', '27', *UP)
check('a new Infinity-X with no news of ours', 'בסיס חדש: Infinity-X 4.3 מ-05.01.2027' in get('notes-f25.md'), True)
tool('page', 'F25', '24')
page = get('notes-f25.md')
check('the page of an older update', ('# עדכון F25 מספר 24' in page, 'חדש גם פה' in page, 'ישן של F25' in page), (True, False, True))
log('F25', '- x', *[(n, 'א' * 3000) for n in range(60, 0, -1)])
tool('notes', 'F25', '61', *UP)
page = get('notes-f25.md')
check('a long history: whole updates, not more than a page takes', (90000 < len(page) <= 101000, page.rstrip().endswith('של F25\n\n</details>')), (True, True))

# the number inside the image of the F21, which is made from the image of the F25: the file keeps its length
sh = '#!/system/bin/sh\n# a comment that can become shorter\necho\n# F25 our update number\nresetprop_phh ro.f25.update "%s"\nresetprop_phh x "7"\n'
for old, new in ((25, 26), (99, 100), (30, 7)):
    data = (sh % old).encode()
    out = patch_gsi.renumbered(data, new)
    check('number %d becomes %d' % (old, new), (len(out) == len(data), re.findall(rb'update "(\d+)"', out)), (True, [b'%d' % new]))
try:
    patch_gsi.renumbered(b'nothing here\n', 5)
    check('an image without a number', 'passed', 'an error')
except patch_gsi.PatchError:
    check('an image without a number is an error', 1, 1)
sys.exit(bad)
