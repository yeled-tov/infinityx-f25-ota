#!/usr/bin/env python3
"""What build.yml publishes, without publishing: its own steps from "Decide" on, with small files as images and a stand-in for gh.
Every phone has a page of its own, and the newest release is always the one of the F25, with the descriptions of both.
usage: tests/publish.py"""
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

import yaml

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FLOW = yaml.safe_load(open(os.path.join(HERE, '.github/workflows/build.yml'), encoding='utf-8'))
STEPS = {s['name']: s for s in FLOW['jobs']['build']['steps'] if 'name' in s}
BASH = shutil.which('bash')
bad = 0


def check(what, got, want):
    global bad
    print('ok  ' if got == want else 'FAIL', what, '' if got == want else '\n   got  %r\n   want %r' % (got, want))
    bad |= got != want


def put(name, text):
    with open(name, 'w', encoding='utf-8', newline='\n') as f:
        f.write(text)


def get(name):
    return open(name, encoding='utf-8').read()


GH = r'''#!/bin/bash
# keeps what would be on GitHub in $SITE/<tag>/
echo "gh $*" >> "$SITE/calls"
case "$1 $2" in
"api repos/me/r/releases/latest") cat "$SITE/latest" 2> /dev/null || exit 1 ;;
"release delete") rm -rf "${SITE:?}/$3" ;;
"release upload") for f in "${@:4}"; do case "$f" in -R) break ;; esac; cp "$f" "$SITE/$3/" || exit 1; done ;;
"release create") tag=$3; mkdir -p "$SITE/$tag"; shift 3
    while [ $# -gt 0 ]; do case "$1" in
        -R) shift ;; --latest) echo "$tag" > "$SITE/latest" ;; --latest=false) ;;
        --title) shift; echo "$1" > "$SITE/$tag/.title" ;; --notes-file) shift; cp "$1" "$SITE/$tag/.page" ;;
        *) cp "$1" "$SITE/$tag/" || exit 1 ;; esac; shift; done ;;
esac
'''


class Run:
    """One build. new: a new Infinity-X; fits: the image of the F21 has room"""
    def __init__(self, new=False, fits=True, dry=False):
        self.out = {'up': {'built': str(not new).lower(), 'tag': '2027-01-05' if new else '2026-12-05', 'date': '20270105' if new else '20261205',
                           'version': '4.4' if new else '4.3', 'asset': 'x.img.xz'}, 'patch': {'date': '1', 'android': '17', 'spl': '2026-12-01'}}
        self.dry, self.env, self.failed = dry, dict(os.environ, OUT_REPO='me/r', GITHUB_OUTPUT='out.txt', GITHUB_ENV='env.txt', SITE=SITE,
                                                    PATH=os.path.abspath('bin') + os.pathsep + os.environ['PATH'],
                                                    PYTHONUTF8='1', img_size='11', img_sha256='1' * 64, f21_img_size='12', f21_img_sha256='2' * 64), ''
        for f in os.listdir('.'):
            if f.endswith(('.xz', '.zip')) or f.startswith(('notes-', 'changelog-')):
                os.remove(f)
        put('system.img', 'the image of the F25')
        put('upstream_notes.md', 'news')
        self.step('Decide which phones get an update, and its number', 'go')
        if self.value('steps.go.outputs.F21_run') == 'true' and fits:
            put('f21.img', 'the image of the F21')
        self.out['f21'] = {'outcome': ('success' if fits else 'failure') if self.value('steps.go.outputs.F21_run') == 'true' else 'skipped'}
        for name, sid in (('Compress', 'pack'), ('Release notes', ''), ('The description of the update, for the phones', ''),
                          ('Publish the update of the F21', ''), ('Publish the update of the F25', ''),
                          ('Tell the F21 about its update, when the F25 has none', ''), ('Published', 'published'),
                          ('Keep the descriptions and the changelogs', '')):
            if not self.failed:
                self.step(name, sid)

    def value(self, x):
        x = x.strip()
        if x.startswith('inputs.'):
            return str(self.dry).lower() if x == 'inputs.dry_run' else 'false'
        m = re.fullmatch(r'steps\.(\w+)\.(?:outputs\.)?(\w+)', x)
        if m:
            return self.out.get(m[1], {}).get(m[2], '')
        if 'secrets.' in x or x == 'github.token':
            return 'token'
        raise SystemExit('tests/publish.py does not know ${{ %s }}' % x)

    def step(self, name, sid):
        s = STEPS[name]
        term = s.get('if', 'true')
        term = re.sub(r"(!?)\b((?:steps|inputs)\.[\w.]+)", lambda m: ('not ' if m[1] else '') + ('(%r == "true")' if m[1] or m[2].startswith('inputs') else '%r') % self.value(m[2]), term)
        if not eval(term.replace('&&', ' and ').replace('||', ' or ').replace('true', 'True') if term == 'true' else term.replace('&&', ' and ').replace('||', ' or ')):
            return
        put('step.sh', re.sub(r'\$\{\{(.*?)\}\}', lambda m: self.value(m[1]), s['run']))
        put('out.txt', '')
        r = subprocess.run([BASH, '-e', 'step.sh'], env=self.env, capture_output=True, text=True, encoding='utf-8', errors='replace')
        if r.returncode:
            self.failed = name
            self.why = r.stdout[-1500:] + r.stderr[-1500:]
        self.out[sid or name] = dict(x.split('=', 1) for x in get('out.txt').splitlines() if '=' in x)


def site():
    return {t: sorted(f for f in os.listdir(os.path.join(SITE, t)) if not f.startswith('.')) for t in sorted(os.listdir(SITE)) if '-update-' in t}


def kv(tag, name):
    return dict(x.split('=', 1) for x in get(os.path.join(SITE, tag, name)).splitlines())


def git(*args):
    return subprocess.run(['git', *args], check=True, capture_output=True, text=True, encoding='utf-8').stdout


def news(name, line):
    put(name, get(name).replace('## הבא\n', '## הבא\n- %s\n' % line, 1))


def source(text):
    put('patch/x', text)
    git('commit', '-qam', text)


top = tempfile.mkdtemp()
SITE = os.path.join(top, 'site').replace('\\', '/')
os.makedirs(SITE)
os.chdir(top)
git('init', '-q', '--bare', '-b', 'main', 'origin.git')
git('clone', '-q', 'origin.git', 'w')
os.chdir('w')
for k, v in (('user.name', 't'), ('user.email', 't@t'), ('core.autocrlf', 'false')):
    git('config', k, v)
git('checkout', '-q', '-B', 'main')
os.makedirs('patch'), os.makedirs('flash'), os.makedirs('bin'), shutil.copytree(os.path.join(HERE, 'scripts'), 'scripts', ignore=shutil.ignore_patterns('__pycache__'))
put('.gitignore', '*.img\n*.xz\nout.txt\nstep.sh\nbin\n')
put('bin/gh', GH)
put('bin/python3', '#!/bin/bash\nexec "%s" -X utf8 "$@"\n' % sys.executable.replace('\\', '/'))
put('bin/zip', '#!/bin/bash\necho zip > "$2"\n')
if not shutil.which('xz'):
    put('bin/xz', '#!/bin/bash\ncat "${@: -1}"\n')
for f in os.listdir('bin'):
    os.chmod('bin/' + f, 0o755)
put('patch/VARIANTS', 'v\n'), put('patch/x', '0'), put('flash/FLASH.bat', '')
OLD = 'https://github.com/me/r/releases/download/f25-update-24/'
for p in ('f25', 'f21'):                                       # as it was when both shared a page
    put(p + '-update.txt', 'update=24\nurl=%s%s-Update-24.img.xz\n' % (OLD, p.upper()))
    put(p + '-changelog.txt', 'עדכון 24 של %s\n' % p)
    put({'f25': 'CHANGELOG.md', 'f21': 'CHANGELOG-F21.md'}[p], '# x\n\n## הבא\n\n## עדכון 24 – 25.12.2026 (Infinity-X 4.3 מ-05.12.2026)\n- ישן של %s\n' % p)
put('ota.json', '{"source_hash": "old", "upstream_tag": "2026-12-05"}\n'), put('f25-pif.json', '{}')
git('add', '-A'), git('commit', '-qm', 'one'), git('push', '-q', 'origin', 'main')
os.makedirs(SITE + '/f25-update-24')
put(SITE + '/latest', 'f25-update-24\n')
FOR_BOTH = ['f21-changelog.txt', 'f21-update.txt']

r = Run()
check('changed, but nothing is written about it: nothing is built', (r.failed, r.value('steps.go.outputs.run'), list(site())), ('', 'false', ['f25-update-24']))

news('CHANGELOG-F21.md', 'חדש ב־21')
source('1')
r = Run()
check('news for the F21 only: a page of its own' + (r.failed and r.why), (r.failed, site()), ('', {
    'f21-update-25': ['F21-Update-25_Infinity-X-4.3-20261205.img.xz', *FOR_BOTH], 'f25-update-24': FOR_BOTH}))
check('the newest release is still the one of the F25', get(SITE + '/latest').strip(), 'f25-update-24')
d = kv('f25-update-24', 'f21-update.txt')
check('and tells the F21 where its update is', (d['update'], d['version'], d['url']),
      ('25', 'F21 עדכון 25 · Infinity-X 4.3', 'https://github.com/me/r/releases/download/f21-update-25/F21-Update-25_Infinity-X-4.3-20261205.img.xz'))
check('the flashing program goes beside the newest one', r.value('steps.published.outputs.latest'), 'f25-update-24')
check('its page', [get(SITE + '/f21-update-25/.title').strip(), 'חדש ב־21' in get(SITE + '/f21-update-25/.page'), 'של f25' in get(SITE + '/f21-update-25/.page')],
      ['F21 עדכון 25 · Infinity-X 4.3', True, False])
check('what is kept', (git('log', '-1', '--format=%s', 'origin/main').strip(), sorted(git('show', '--format=', '--name-only').split())),
      ('F21 update 25: Infinity-X 4.3-20261205', ['CHANGELOG-F21.md', *FOR_BOTH]))
r = Run()
check('the day after: nothing', (r.failed, r.value('steps.go.outputs.run')), ('', 'false'))

news('CHANGELOG.md', 'חדש ב־25')
r = Run()
check('news for the F25 only, of a change that the F21 has already' + (r.failed and r.why), (r.failed, sorted(site()), site()['f25-update-25']), ('', ['f21-update-25', 'f25-update-24', 'f25-update-25'],
      ['F25-Update-25_Infinity-X-4.3-20261205.img.xz', 'F25-flash-kit.zip', *FOR_BOTH, 'f25-changelog.txt', 'f25-pif.json', 'f25-update.txt', 'ota.json']))
check('it is the newest, and still tells the F21 about its own', (get(SITE + '/latest').strip(), kv('f25-update-25', 'f21-update.txt')['url'].split('/')[-2]), ('f25-update-25', 'f21-update-25'))
check('the flashing program goes there', r.value('steps.published.outputs.latest'), 'f25-update-25')
check('nothing of the F21 on its page', 'חדש ב־21' in get(SITE + '/f25-update-25/.page'), False)

before = site()
r = Run(dry=True)
check('a test publishes nothing' + (r.failed and r.why), (r.failed, r.value('steps.pack.outputs.F25_name') != '', r.value('steps.pack.outputs.F21_name') != '', site()), ('', True, True, before))
git('checkout', '-q', '.')

r = Run(new=True)
check('a new Infinity-X: both, each on its page' + (r.failed and r.why), (r.failed, sorted(site())[-2:], sorted(site())[1]), ('', ['f25-update-25', 'f25-update-26'], 'f21-update-26'))
check('the newest one tells both', [kv('f25-update-26', p + '-update.txt')['url'].split('/')[-2] for p in ('f25', 'f21')], ['f25-update-26', 'f21-update-26'])
check('the pages lead to each other', [re.findall('releases/tag/([^)]*)', get(SITE + '/%s/.page' % t)) for t in ('f25-update-26', 'f21-update-26')], [['f21-update-26'], ['f25-update-26']])
order = [x.split()[3] for x in get(SITE + '/calls').splitlines() if x.startswith('gh release create')][-2:]
check('the F21 first: nobody is told of a page that is not there', order, ['f21-update-26', 'f25-update-26'])
check('the state for the next build', (json.loads(get('ota.json'))['f25_update'], json.loads(get('ota.json'))['upstream_tag']), (26, '2027-01-05'))

news('CHANGELOG-F21.md', 'לא נכנס'), news('CHANGELOG.md', 'נכנס')
source('2')
r = Run(fits=False)
check('no room on the F21: the F25 gets its update' + (r.failed and r.why), (r.failed, sorted(site())[-1], 'f21-update-27' in site(), kv('f25-update-27', 'f21-update.txt')['update']), ('', 'f25-update-27', False, '26'))
check('and the news of the F21 wait', 'לא נכנס' in get('CHANGELOG-F21.md').split('## עדכון')[0], True)
r = Run(fits=False)
check('no room, and nothing for the F25: the build says so', (r.failed, 'f21-update-27' in site(), get(SITE + '/latest').strip()), ('Compress', False, 'f25-update-27'))
os.chdir(HERE)
shutil.rmtree(top, ignore_errors=True)
sys.exit(bad)
