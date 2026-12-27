"""Edits a message key in all ten bundles (src/org/traincontrol/resources/messages*.properties) at once.

    py -3 docs/tools/bundles.py set KEY --en "..." --cs "..." --da "..." --de "..." --es "..." --fr "..." --it "..." --nl "..." --pl "..." --sv "..." [--after KEY]
    py -3 docs/tools/bundles.py remove KEY
    py -3 docs/tools/bundles.py rename OLD NEW
    py -3 docs/tools/bundles.py show KEY
    py -3 docs/tools/bundles.py --selftest

set adds the key or changes its value; it needs all ten languages.  A value is written as given (so \\n stays \\n),
except that every non-ASCII character becomes a lowercase \\uXXXX escape and a straight apostrophe becomes \\u2019
(MessageFormat eats a straight one; core.testMessageBundles refuses it).  A new key goes right after --after KEY, else
after the last key sharing the longest dotted prefix with it (the end of its group), else at the end of the file.
It refuses a missing language, and {0}, {1}... placeholders that differ between the languages.  Each file keeps its
line endings and the order of every other line.  --dir names another bundle folder (the self-test's copy).
"""
import argparse, os, re, shutil, sys, tempfile

LANGS = ['en', 'cs', 'da', 'de', 'es', 'fr', 'it', 'nl', 'pl', 'sv']
DIR = os.path.join('src', 'org', 'traincontrol', 'resources')


def path(d, lang):
    return os.path.join(d, 'messages.properties' if lang == 'en' else 'messages_%s.properties' % lang)


def load(d, lang):
    with open(path(d, lang), 'rb') as f:
        data = f.read().decode('ascii')
    nl = '\r\n' if '\r\n' in data else '\n'
    return data.split(nl), nl


def save(d, lang, lines, nl):
    with open(path(d, lang), 'wb') as f:
        f.write(nl.join(lines).encode('ascii'))


def key_of(line):
    if not line or line.lstrip().startswith(('#', '!')) or '=' not in line:
        return None
    return line.split('=', 1)[0].strip()


def find(lines, key):
    return next((i for i, l in enumerate(lines) if key_of(l) == key), None)


def escape(text):
    out = []
    for ch in text.replace("'", '’'):
        cp = ord(ch)
        if cp < 128:
            out.append(ch)
        elif cp > 0xffff:
            cp -= 0x10000
            out.append('\\u%04x\\u%04x' % (0xd800 + (cp >> 10), 0xdc00 + (cp & 0x3ff)))
        else:
            out.append('\\u%04x' % cp)
    return ''.join(out)


def unescape(text):
    return re.sub(r'\\u([0-9a-fA-F]{4})', lambda m: chr(int(m.group(1), 16)), text).encode(
        'utf-16', 'surrogatepass').decode('utf-16')


def placeholders(text):
    return sorted(set(re.findall(r'\{(\d+)[,}]', text)))


def common(a, b):
    n = 0
    for x, y in zip(a.split('.'), b.split('.')):
        if x != y:
            break
        n += 1
    return n


def insert_at(lines, key, after):
    if after is not None:
        i = find(lines, after)
        if i is None:
            raise SystemExit('--after %s: no such key' % after)
        return i + 1
    best, at = 0, None
    for i, l in enumerate(lines):
        k = key_of(l)
        if k is not None and common(k, key) >= best and common(k, key) > 0:
            best, at = common(k, key), i
    if at is not None:
        return at + 1
    end = len(lines)
    while end > 0 and lines[end - 1] == '':
        end -= 1
    return end


def cmd_set(d, key, values, after):
    missing = [l for l in LANGS if values.get(l) is None]
    if missing:
        raise SystemExit('refused: no value for ' + ', '.join(missing))
    want = placeholders(values['en'])
    wrong = ['%s %s' % (l, placeholders(values[l])) for l in LANGS if placeholders(values[l]) != want]
    if wrong:
        raise SystemExit('refused: placeholders differ from en %s: %s' % (want, '; '.join(wrong)))
    for lang in LANGS:
        lines, nl = load(d, lang)
        line = '%s=%s' % (key, escape(values[lang]))
        i = find(lines, key)
        if i is not None:
            lines[i] = line
        else:
            lines.insert(insert_at(lines, key, after), line)
        save(d, lang, lines, nl)
    print('set %s in %d bundles' % (key, len(LANGS)))


def cmd_remove(d, key):
    files = {lang: load(d, lang) for lang in LANGS}
    gone = [lang for lang in LANGS if find(files[lang][0], key) is None]
    if gone:
        raise SystemExit('refused: %s is not in %s' % (key, ', '.join(gone)))
    for lang, (lines, nl) in files.items():
        del lines[find(lines, key)]
        save(d, lang, lines, nl)
    print('removed %s from %d bundles' % (key, len(LANGS)))


def cmd_rename(d, old, new):
    files = {lang: load(d, lang) for lang in LANGS}
    bad = [lang for lang in LANGS if find(files[lang][0], old) is None or find(files[lang][0], new) is not None]
    if bad:
        raise SystemExit('refused: %s missing or %s already there in %s' % (old, new, ', '.join(bad)))
    for lang, (lines, nl) in files.items():
        i = find(lines, old)
        lines[i] = new + '=' + lines[i].split('=', 1)[1]
        save(d, lang, lines, nl)
    print('renamed %s to %s in %d bundles (grep src and test for the old name)' % (old, new, len(LANGS)))


def cmd_show(d, key):
    out = open(sys.stdout.fileno(), 'w', encoding='utf-8', closefd=False)
    for lang in LANGS:
        lines, _ = load(d, lang)
        i = find(lines, key)
        out.write('%s  %s\n' % (lang, '(missing)' if i is None else unescape(lines[i].split('=', 1)[1])))
    out.flush()


def selftest():
    tmp = tempfile.mkdtemp(prefix='bundles-selftest-')
    try:
        for lang in LANGS:
            shutil.copy(path(DIR, lang), path(tmp, lang))
        before = {lang: load(tmp, lang) for lang in LANGS}
        vals = {l: 'Zug {0} fährt' for l in LANGS}
        vals['en'] = "Train {0}'s run \U0001F682"
        cmd_set(tmp, 'ui.zzSelfTest', vals, 'ui.ok')
        lines, nl = load(tmp, 'en')
        assert nl == before['en'][1], 'line endings changed'
        assert lines[find(lines, 'ui.ok') + 1] == 'ui.zzSelfTest=Train {0}\\u2019s run \\ud83d\\ude82', lines[find(lines, 'ui.ok') + 1]
        de, _ = load(tmp, 'de')
        assert de[find(de, 'ui.ok') + 1] == 'ui.zzSelfTest=Zug {0} f\\u00e4hrt'
        cmd_set(tmp, 'ui.zzOwnGroup', {l: 'x' for l in LANGS}, None)
        lines, _ = load(tmp, 'en')
        assert key_of(lines[find(lines, 'ui.zzOwnGroup') - 1]).startswith('ui.'), 'not in its group'
        for bad, why in (({l: 'x' for l in LANGS if l != 'pl'}, 'no value for pl'),
                         (dict({l: '{0}' for l in LANGS}, fr='{1}'), 'placeholders differ')):
            try:
                cmd_set(tmp, 'ui.zzBad', bad, None)
                raise AssertionError('accepted: ' + why)
            except SystemExit as e:
                assert why in str(e), str(e)
        assert find(load(tmp, 'en')[0], 'ui.zzBad') is None, 'a refused set wrote'
        cmd_rename(tmp, 'ui.zzSelfTest', 'ui.zzRenamed')
        assert find(load(tmp, 'it')[0], 'ui.zzRenamed') is not None
        cmd_remove(tmp, 'ui.zzRenamed')
        cmd_remove(tmp, 'ui.zzOwnGroup')
        for lang in LANGS:
            assert load(tmp, lang) == before[lang], lang + ' not back to the original after set/rename/remove'
        print('bundles.py selftest: PASS')
    finally:
        shutil.rmtree(tmp)


def main():
    if sys.argv[1:] == ['--selftest']:
        return selftest()
    p = argparse.ArgumentParser(usage=__doc__.split('\n\n')[1])
    p.add_argument('action', choices=['set', 'remove', 'rename', 'show'])
    p.add_argument('key')
    p.add_argument('new', nargs='?')
    p.add_argument('--after')
    p.add_argument('--dir', default=DIR)
    for lang in LANGS:
        p.add_argument('--' + lang)
    a = p.parse_args()
    if a.action == 'set':
        cmd_set(a.dir, a.key, {l: getattr(a, l) for l in LANGS}, a.after)
    elif a.action == 'remove':
        cmd_remove(a.dir, a.key)
    elif a.action == 'rename':
        if not a.new:
            raise SystemExit('rename needs OLD NEW')
        cmd_rename(a.dir, a.key, a.new)
    else:
        cmd_show(a.dir, a.key)


if __name__ == '__main__':
    main()
