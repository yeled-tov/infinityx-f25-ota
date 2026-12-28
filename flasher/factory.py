"""One file of the maker's full version of a phone, for the page "repair" of the flashing program:

    factory.py f25|f21|f21-red ROM_DIR TOOL_DIR OUT_DIR ADDRESS

ROM_DIR is the folder with the scatter file, TOOL_DIR the folder of SP Flash Tool 5. OUT_DIR gets NAME-factory.zip with both, and
NAME-factory.txt, which says where it is: ADDRESS and the name of the file. The program looks for that text beside the updates.
Neither belongs to us: the files go to a place of the seller, never into this repository or its releases."""
import glob, hashlib, os, re, sys, zipfile

PERSONAL = {'nvram', 'nvdata', 'nvcfg', 'proinfo', 'protect1', 'protect2', 'persist', 'seccfg', 'frp', 'metadata', 'otp', 'flashinfo'}


def of_version(rom):
    """the scatter file and what it writes; signed files have another name"""
    scatter, = glob.glob(glob.escape(rom) + '/*scatter*.txt')
    files = {scatter}
    for part in re.split(r'(?m)^(?=- partition_index)', open(scatter, encoding='utf-8-sig').read())[1:]:
        get = lambda k: re.search(r'(?m)^\s*%s\s*:[ \t]*(.*?)\s*$' % k, part).group(1)
        if get('is_download') != 'true':
            continue
        if get('partition_name') in PERSONAL:
            sys.exit('this is a copy of one phone (%s), not a version of the maker' % get('partition_name'))
        name, end = os.path.splitext(get('file_name'))
        files.add(next(f for f in (rom + '/' + name + '-verified' + end, rom + '/' + name + end) if os.path.exists(f)))
    return sorted(files)


def of_tool(tool):
    """without what the tool wrote and read on this computer"""
    for d, folders, names in os.walk(tool):
        folders[:] = [f for f in folders if not re.match(r'(?i)(log|.*_logs?$|backup)', f)]
        for n in names:
            if not re.match(r'(?i)(ROM_|SPBootLatency|history\.ini)|.*\.(log|dmp|bak)$', n):
                yield os.path.join(d, n), 'SP_Flash_Tool/' + os.path.relpath(os.path.join(d, n), tool).replace(os.sep, '/')


def pack(model, rom, tool, out, address, title=None):
    if not os.path.exists(tool + '/flash_tool.exe'):
        sys.exit('no flash_tool.exe in ' + tool)
    here = os.path.abspath(rom)
    title = title or os.path.basename(os.path.dirname(here) if os.path.basename(here).lower() == 'image' else here)
    todo = [(f, title + '/' + os.path.basename(f)) for f in of_version(rom)] + sorted(of_tool(tool), key=lambda x: x[1])
    name, full = '%s/%s-factory' % (out, model), 0
    with zipfile.ZipFile(name + '.zip', 'w', zipfile.ZIP_DEFLATED, compresslevel=6, strict_timestamps=False) as z:
        for f, to in todo:
            z.write(f, to); full += os.path.getsize(f)
    sha = hashlib.sha256()
    with open(name + '.zip', 'rb') as f:
        while b := f.read(1 << 22):
            sha.update(b)
    text = 'title=%s\nurl=%s%s-factory.zip\nsize=%d\nsha256=%s\nfull=%d\n' % (title, address, model, os.path.getsize(name + '.zip'), sha.hexdigest(), full)
    open(name + '.txt', 'w', encoding='utf-8', newline='\n').write(text)
    return text


if __name__ == '__main__':
    if len(sys.argv) != 6 or sys.argv[1] not in ('f25', 'f21', 'f21-red') or not sys.argv[5].startswith('https://') or not sys.argv[5].endswith('/'):
        sys.exit(__doc__)
    print(pack(*sys.argv[1:]))
