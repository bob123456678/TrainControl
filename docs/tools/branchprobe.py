"""Finds the branches a change adds to src/ and mutates each one, to show which have no claim before a validator does.

    py -3 docs/tools/branchprobe.py [--base origin/dev] [--lines File.java:FROM-TO]... [--run pkg.Class[.method]...]
    py -3 docs/tools/branchprobe.py --selftest

It reads the src/*.java lines the working tree adds over its merge-base with --base, and writes one patch per branch
on them into $TC_SCRATCH/branchprobe/ (listed in branches.txt):
  if-invert       an if or else-if condition negated
  else-drop       an else arm emptied
  ternary-invert  a ?: condition negated
  return-drop     a bare `return;` inside an arm removed (an early return)
  catch-empty     a catch block emptied
  call-drop       a call statement inside an if, else, catch or finally arm removed
  method-stub     a new method's body replaced by a default return
--lines keeps only the branches on those lines.  With --run it then runs the claims once per patch through
`redgreen.sh --patches` (one shared compile) and lists every branch whose mutation stays green: "no claim".  An
equivalent mutant (one no behavior can tell apart) also stays green; say so rather than claim it.  A patch that does
not compile is listed and skipped.
"""
import argparse, difflib, os, re, shutil, subprocess, sys, tempfile

ARM = re.compile(r'^\s*(\}\s*)?(else\b|if\s*\(|catch\s*\(|finally\b)')
METHOD = re.compile(r'^\s*((public|protected|private|static|final|synchronized|abstract|native|default)\s+)*'
                    r'(<[^>]*>\s+)?([\w.$\[\]<>?, ]+?)\s+(\w+)\s*\(')
NOT_METHOD = {'if', 'for', 'while', 'switch', 'catch', 'return', 'new', 'else', 'throw', 'synchronized', 'do'}
DEFAULTS = {'void': '', 'boolean': 'return false; ', 'char': "return 'x'; "}


def mask(text):
    """The text with comments, strings and chars blanked (newlines kept), so braces and parens can be counted."""
    out, i, n = list(text), 0, len(text)
    while i < n:
        c, two = text[i], text[i:i + 2]
        if two in ('//', '/*'):
            end = text.find('\n' if two == '//' else '*/', i + 2)
            end = n if end < 0 else end + (0 if two == '//' else 2)
        elif c in '"\'':
            end = i + 1
            while end < n and text[end] != c and text[end] != '\n':
                end += 2 if text[end] == '\\' else 1
            end += 1
        else:
            i += 1
            continue
        for k in range(i, min(end, n)):
            if out[k] != '\n':
                out[k] = ' '
        i = end
    return ''.join(out)


def match(m, at, open_, close):
    """Index of the bracket closing the one at `at` in masked text m."""
    depth = 0
    for k in range(at, len(m)):
        if m[k] == open_:
            depth += 1
        elif m[k] == close:
            depth -= 1
            if depth == 0:
                return k
    return -1


def opener(m, pos):
    """Index of the unmatched { enclosing pos."""
    depth = 0
    for k in range(pos - 1, -1, -1):
        if m[k] == '}':
            depth += 1
        elif m[k] == '{':
            if depth == 0:
                return k
            depth -= 1
    return -1


def header(m, brace):
    """The code before a { back to the previous ; { or }, plus that } (so `} else` reads as an else)."""
    k = brace - 1
    while k >= 0 and m[k] not in ';{}':
        k -= 1
    return m[k if k >= 0 and m[k] == '}' else k + 1:brace].strip()


def mutations(text, lines_wanted):
    """(line, kind, start, end, replacement) for each branch starting on a wanted line (1-based)."""
    m = mask(text)
    starts = [0]
    for k, ch in enumerate(text):
        if ch == '\n':
            starts.append(k + 1)
    found = []

    def line_of(pos):
        lo, hi = 0, len(starts) - 1
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if starts[mid] <= pos:
                lo = mid
            else:
                hi = mid - 1
        return lo + 1

    def block_after(pos):
        b = m.find('{', pos)
        return (b, match(m, b, '{', '}')) if b >= 0 and m[pos:b].strip() == '' else (-1, -1)

    for ln in sorted(lines_wanted):
        if ln > len(starts):
            continue
        a = starts[ln - 1]
        b = starts[ln] - 1 if ln < len(starts) else len(text)
        code = m[a:b]
        stripped = code.strip()
        if not stripped:
            continue
        for mo in re.finditer(r'\bif\s*\(', code):
            p = a + mo.end() - 1
            q = match(m, p, '(', ')')
            if q > 0:
                found.append((ln, 'if-invert', p + 1, q, '!(' + text[p + 1:q] + ')'))
        mo = re.match(r'(\s*\}?\s*)else\b(?!\s*if)', code)
        if mo:
            s, e = block_after(a + mo.end())
            if s >= 0 and text[s + 1:e].strip():
                found.append((ln, 'else-drop', s + 1, e, '\n'))
        mo = re.search(r'\bcatch\s*\(', code)
        if mo:
            q = match(m, a + mo.end() - 1, '(', ')')
            s, e = block_after(q + 1) if q > 0 else (-1, -1)
            if s >= 0 and text[s + 1:e].strip():
                found.append((ln, 'catch-empty', s + 1, e, '\n'))
        qm = code.find(' ? ')
        if qm > 0 and code.find(' : ', qm) > 0:
            k = a + qm
            depth = 0
            while k > a:
                k -= 1
                if m[k] == ')':
                    depth += 1
                elif m[k] == '(':
                    if depth == 0:
                        break
                    depth -= 1
                elif depth == 0 and (m[k] in ',?:' or m[k - 5:k + 1] == 'return'
                                     or (m[k] == '=' and m[k - 1] not in '=!<>' and m[k + 1] != '=')):
                    break
            s = k + 1
            cond = text[s:a + qm].strip()
            s = text.index(cond, s)
            if cond:
                found.append((ln, 'ternary-invert', s, s + len(cond), '!(' + cond + ')'))
        brace = opener(m, a + len(code) - len(code.lstrip()))
        in_arm = brace >= 0 and ARM.match(header(m, brace)) is not None
        if stripped == 'return;' and in_arm:
            found.append((ln, 'return-drop', a, b, ''))
        call = re.match(r'\s*(this\.|super\.)?[\w$]+(\.[\w$]+|\([^;]*?\)\.[\w$]+)*\s*\(.*\)\s*;\s*$', code)
        if call and in_arm and not re.match(r'\s*(return|throw|new|if|while|for|switch|synchronized|do|else|case)\b', code):
            found.append((ln, 'call-drop', a, b, ''))
        mo = METHOD.match(code)
        if mo and mo.group(5) not in NOT_METHOD and (mo.group(4).split() or ['if'])[-1] not in NOT_METHOD and '=' not in code \
                and not stripped.endswith(';'):
            p = a + mo.end() - 1
            q = match(m, p, '(', ')')
            s, e = block_after(q + 1) if q > 0 else (-1, -1)
            if s < 0:
                rest = m[q + 1:q + 400] if q > 0 else ''
                tm = re.match(r'\s*throws[\w.,\s]+', rest)
                s, e = block_after(q + 1 + tm.end()) if tm else (-1, -1)
            ret = mo.group(4).split()[-1]
            if s >= 0:
                body = DEFAULTS.get(ret, 'return 0; ' if ret in ('int', 'long', 'short', 'byte', 'double', 'float')
                                    else 'return null; ')
                if text[s + 1:e].strip() != body.strip():
                    found.append((ln, 'method-stub', s + 1, e, ' ' + body))
    return found


def added_lines(base):
    mb = subprocess.check_output(['git', 'merge-base', base, 'HEAD'], text=True).strip()
    diff = subprocess.check_output(['git', 'diff', '-U0', '--no-color', mb, '--', 'src'], text=True,
                                   encoding='utf-8', errors='replace')
    got, cur, ln = {}, None, 0
    for line in diff.splitlines():
        if line.startswith('+++ '):
            cur = line[6:] if line.startswith('+++ b/') and line.endswith('.java') else None
        elif line.startswith('@@') and cur:
            mo = re.match(r'@@ -\S+ \+(\d+)(?:,(\d+))? @@', line)
            ln, count = int(mo.group(1)), int(mo.group(2) or 1)
            got.setdefault(cur, set()).update(range(ln, ln + count))
    return got


def patch_for(path, text, start, end, repl):
    new = text[:start] + repl + text[end:]
    return ''.join(difflib.unified_diff(text.splitlines(True), new.splitlines(True), 'a/' + path, 'b/' + path))


def selftest():
    sample = '''class T
{
    int f(int x)
    {
        String s = "if (no) { }";  // if (comment)
        if (x > 0 && g("(", x))
        {
            log(x);
            return 1;
        }
        else
        {
            x = -x;
        }
        try
        {
            g("a", x);
        }
        catch (RuntimeException e)
        {
            return 2;
        }
        if (x == 5)
        {
            return;
        }
        return x != 3 ? 4 : 5;
    }

    private boolean g(String a, int b)
    {
        return b > 1;
    }
}
'''
    got = mutations(sample, set(range(1, 40)))
    kinds = sorted((ln, k) for ln, k, *_ in got)
    want = [(3, 'method-stub'), (6, 'if-invert'), (8, 'call-drop'), (11, 'else-drop'), (19, 'catch-empty'), (23, 'if-invert'),
            (25, 'return-drop'), (27, 'ternary-invert'), (30, 'method-stub')]
    assert kinds == want, 'found %s' % kinds
    by = {k: (s, e, r) for ln, k, s, e, r in got if ln != 23}
    s, e, r = by['if-invert']
    assert sample[s:e] == 'x > 0 && g("(", x)' and r == '!(x > 0 && g("(", x))', sample[s:e]
    s, e, r = by['ternary-invert']
    assert sample[s:e] == 'x != 3', sample[s:e]
    tmp = tempfile.mkdtemp(prefix='branchprobe-selftest-')
    try:
        os.makedirs(os.path.join(tmp, 'src'))
        with open(os.path.join(tmp, 'src', 'T.java'), 'w', newline='') as f:
            f.write(sample)
        for k, (ln, kind, s, e, r) in enumerate(got):
            with open(os.path.join(tmp, 'p.patch'), 'w', newline='') as f:
                f.write(patch_for('src/T.java', sample, s, e, r))
            subprocess.check_call(['git', 'apply', '--check', 'p.patch'], cwd=tmp)
    finally:
        shutil.rmtree(tmp)
    print('branchprobe.py selftest: PASS (%d branches of 7 kinds found, every patch applies)' % len(want))


def main():
    if sys.argv[1:] == ['--selftest']:
        return selftest()
    ap = argparse.ArgumentParser(usage=__doc__.split('\n\n')[1])
    ap.add_argument('--base', default='origin/dev')
    ap.add_argument('--lines', action='append', default=[])
    ap.add_argument('--run', nargs='+')
    a = ap.parse_args()
    scratch = os.environ.get('TC_SCRATCH')
    if not scratch or not os.path.isdir(scratch):
        raise SystemExit('TC_SCRATCH must name a scratch directory')
    out = os.path.join(scratch, 'branchprobe')
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out)
    keep = []
    for spec in a.lines:
        f, rng = spec.rsplit(':', 1)
        lo, hi = (int(x) for x in rng.split('-'))
        keep.append((f, lo, hi))
    index = []
    for path, lines in sorted(added_lines(a.base).items()):
        if keep:
            lines = {ln for ln in lines for f, lo, hi in keep if path.endswith(f) and lo <= ln <= hi}
        if not lines:
            continue
        with open(path, newline='', encoding='utf-8') as f:
            text = f.read()
        for ln, kind, s, e, r in mutations(text, lines):
            name = '%03d-%s-L%d-%s.patch' % (len(index) + 1, os.path.basename(path)[:-5], ln, kind)
            with open(os.path.join(out, name), 'w', newline='', encoding='utf-8') as f:
                f.write(patch_for(path, text, s, e, r))
            index.append('%s  %s:%d  %s' % (name, path, ln, text.splitlines()[ln - 1].strip()[:90]))
    with open(os.path.join(out, 'branches.txt'), 'w') as f:
        f.write('\n'.join(index) + '\n')
    print('\n'.join(index))
    print('%d branches, patches in %s' % (len(index), out))
    if not a.run or not index:
        return
    tools = os.path.dirname(os.path.abspath(__file__))
    proc = subprocess.run(['bash', os.path.join(tools, 'redgreen.sh'), '--patches', out] + a.run,
                          stdout=subprocess.PIPE, text=True, encoding='utf-8', errors='replace')
    print(proc.stdout, end='')
    bad = [l.split()[-1] for l in proc.stdout.splitlines() if l.strip().startswith(('NOT RED', 'DOES NOT'))]
    lost = [i for i in index if i.split()[0] in bad]
    print('no claim (the mutation stayed green, or did not compile):' if lost else 'every branch has a claim')
    for i in lost:
        print('  ' + i)
    sys.exit(proc.returncode)


if __name__ == '__main__':
    main()
