# The Claude Code PreToolUse hook for this repository: README.md beside it says how it is installed and what it checks.
#
# Reads the hook's JSON on stdin and answers with a permissionDecision of "deny" or "ask", with a note and no decision,
# or with nothing (the tool goes ahead).  Calls that touch this repository are judged; elsewhere only deletes outside
# the scratch folders, moves of this repository's master and -ExecutionPolicy Bypass are.  It must never stop a call
# because it broke itself, so any error inside it lets the call through.
import glob, json, os, re, subprocess, sys

ROOT = os.path.normcase(os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '..')))
NAME = os.path.basename(ROOT)
SLOT_BASE = os.path.join(os.environ.get('TEMP') or os.environ.get('TMP') or '/tmp', 'traincontrol-battery.lock')


def norm(path):
    """A path as Windows sees it, lower case, so C:/x, C:\\x and /c/x compare equal."""
    if not path:
        return ''
    p = path.replace('\\', '/')
    m = re.match(r'^/([a-zA-Z])(?:/(.*))?$', p)
    if m:
        p = m.group(1) + ':/' + (m.group(2) or '')
    return os.path.normcase(os.path.abspath(p))


def in_repo(path, cwd):
    if not path:
        return False
    p = path if os.path.isabs(path) or re.match(r'^/[a-zA-Z](/|$)', path) else os.path.join(cwd or '', path)
    p = norm(p)
    return p == ROOT or p.startswith(ROOT + os.sep)


def rel(path, cwd):
    p = path if os.path.isabs(path) or re.match(r'^/[a-zA-Z](/|$)', path) else os.path.join(cwd or '', path)
    return os.path.relpath(norm(p), ROOT).replace('\\', '/')


# The first ask, kept until everything has been judged, so a deny later in the same call still wins; and notes, which
# tell Adam and Claude something without stopping the call
ASKED = []
NOTES = []


def answer(decision, why):
    if decision == 'ask':
        if not ASKED:
            ASKED.append(why)
        return
    print(json.dumps({'hookSpecificOutput': {'hookEventName': 'PreToolUse', 'permissionDecision': decision,
                                             'permissionDecisionReason': 'TrainControl guard: ' + why}}))
    sys.exit(0)


def note(why):
    NOTES.append('TrainControl guard: ' + why)


def finish():
    out = {}
    if ASKED:
        out['hookSpecificOutput'] = {'hookEventName': 'PreToolUse', 'permissionDecision': 'ask',
                                     'permissionDecisionReason': 'TrainControl guard: ' + ASKED[0]}
    if NOTES:
        text = '\n'.join(NOTES)
        out['systemMessage'] = text
        out.setdefault('hookSpecificOutput', {'hookEventName': 'PreToolUse'})['additionalContext'] = text
    if out:
        print(json.dumps(out))


def battery_running():
    """The pid in battery.sh's marker, while that process is alive; None otherwise."""
    try:
        pid = open(SLOT_BASE + '.battery').read().strip()
    except OSError:
        return None
    if not pid.isdigit():
        return pid or None
    try:
        out = subprocess.run(['tasklist', '/FI', 'PID eq ' + pid, '/NH'], capture_output=True, text=True,
                             timeout=5).stdout
    except Exception:
        return pid
    return pid if pid in out else None


def dashed(line):
    """An em dash, an en dash or a spaced hyphen in prose.  Code spans, image alt text, a bracketed date range such as
    "[11/2025 - 3/2026]" and a table cell holding only keys such as "+ and -" are not prose.  Same as precommit.py's."""
    prose = re.sub(r'`[^`]*`', '', line)
    prose = re.sub(r'!\[[^\]]*\]', '', prose)
    prose = re.sub(r'\[\d[\d/.]* - [^\]]*\]', '', prose)
    cells = prose.strip().strip('|').split('|') if prose.lstrip().startswith('|') else [prose]
    return any('—' in c or '–' in c or re.search(r'\S - \S', c) for c in cells)


# Root files that are Adam's live state, and the live layout folder
LIVE_FILES = re.compile(r'^(LocDB[^/]*\.data|UIState[^/]*\.data|autonomy\.json)$', re.I)
LIVE_DIR = 'cs2_sample_layout/'


def judge_write(tool, ti, cwd):
    path = ti.get('file_path') or ti.get('notebook_path') or ''
    if not in_repo(path, cwd):
        return
    r = rel(path, cwd)
    if LIVE_FILES.match(r):
        answer('deny', r + ' is Adam\'s live state; it is never written by a session.')
    if r.lower().startswith(LIVE_DIR):
        answer('deny', r + ' is in the live layout, which is never written or reverted by a session.')
    new = ti.get('content') if tool == 'Write' else ti.get('new_string') if tool == 'Edit' else ti.get('new_source')
    new = new or ''
    for e in ti.get('edits') or []:
        new += '\n' + (e.get('new_string') or '')
    if r.endswith('.properties') and any(ord(c) > 127 for c in new):
        bad = sorted(set(c for c in new if ord(c) > 127))
        answer('deny', 'bundles are ASCII: write ' + ', '.join('\\u%04X' % ord(c) for c in bad)
               + ' instead of the characters themselves.')
    if r.lower() in ('readme.md', 'automation.md', 'changelog.md', 'docs/keyboard.md'):
        # Only lines this call adds, so a line it keeps is never judged
        if tool == 'Write':
            try:
                before = open(path, encoding='utf-8').read()
            except OSError:
                before = ''
        else:
            before = (ti.get('old_string') or '') + '\n' + '\n'.join(e.get('old_string') or ''
                                                                    for e in ti.get('edits') or [])
        had = set(before.splitlines())
        for line in new.splitlines():
            if line not in had and dashed(line):
                answer('deny', 'no em dashes, en dashes or spaced hyphens in ' + r + ': "' + line.strip()[:80] + '"')
    if r.endswith('.java') and (r.startswith('src/') or r.startswith('test/')):
        pid = battery_running()
        if pid:
            note('a battery is running (pid ' + pid + '); a .java edit now changes what it measures.')


# A shell command is judged as the simple commands it is made of, each a list of words with its quotes taken off, so
# text inside a quoted argument (a commit message, a grep pattern) is never read as a command.  This catches slips,
# not intent: a script, an alias or a variable can still hide a command.

def drop_heredocs(cmd):
    """cmd without the bodies of its heredocs and PowerShell here-strings, which are data."""
    cmd = re.sub(r'@([\'"])[ \t]*\r?\n.*?\r?\n\1@', "''", cmd, flags=re.S)
    out, ends = [], []
    for line in cmd.split('\n'):
        if ends:
            if line.strip() == ends[0]:
                ends.pop(0)
            continue
        out.append(line)
        ends += [m.group(2) for m in re.finditer(r'(?<!<)<<-?\s*([\'"]?)([A-Za-z_][\w.-]*)\1', line)]
    return '\n'.join(out)


def lex(cmd, ps):
    """The simple commands in cmd as (words, output redirection targets, the separators before it, such as "&&" or
    ";"): split at unquoted ; & | ( ) newlines, backticks in bash, and { } at a word's edge.
    ps: PowerShell quoting, where the backtick escapes."""
    segs, words, targets, between = [], [], [], []
    cur, has, redirect = [], False, None
    esc = '`' if ps else '\\'
    i, n = 0, len(cmd)

    def flush():
        nonlocal cur, has, redirect
        if has:
            w = ''.join(cur)
            if redirect == 'out':
                targets.append(w)
            elif redirect is None:
                words.append(w)
            redirect = None
        cur, has = [], False

    def cut(sep=''):
        nonlocal words, targets, redirect
        flush()
        if words or targets:
            segs.append((words, targets, ''.join(between)))
            between[:] = []
        between.append(sep)
        words, targets, redirect = [], [], None

    while i < n:
        c = cmd[i]
        if c == esc and i + 1 < n:
            nxt = cmd[i + 1]
            if nxt in '\r\n':
                i += 3 if cmd[i + 1:i + 3] == '\r\n' else 2
            elif ps or nxt in ' \t"\'\\$`;&|<>(){}':
                cur.append(nxt)
                has = True
                i += 2
            else:
                cur.append(c)
                has = True
                i += 1
            continue
        if c == "'":
            j = cmd.find("'", i + 1)
            j = n if j < 0 else j
            cur.append(cmd[i + 1:j])
            has, i = True, j + 1
            continue
        if c == '"':
            j, buf = i + 1, []
            while j < n and cmd[j] != '"':
                if cmd[j] == esc and j + 1 < n and (ps or cmd[j + 1] in '"\\$`\n'):
                    buf.append(cmd[j + 1])
                    j += 2
                else:
                    buf.append(cmd[j])
                    j += 1
            cur.append(''.join(buf))
            has, i = True, j + 1
            continue
        if c in ' \t\r':
            flush()
        elif c == '#' and not has:
            while i < n and cmd[i] != '\n':
                i += 1
            continue
        elif c in ';|\n()' or (c == '`' and not ps) or (c in '{}' and not has):
            cut(c)
        elif c == '&':
            if cmd[i + 1:i + 2] == '>':
                flush()
                i += 3 if cmd[i + 2:i + 3] == '>' else 2
                redirect = 'out'
                continue
            cut(c)
        elif c == '>':
            if has and re.match(r'^[0-9*]$', ''.join(cur)):
                cur, has = [], False
            flush()
            i += 1
            if i < n and cmd[i] in '>|':
                i += 1
            if i < n and cmd[i] == '&':
                i += 1
                while i < n and (cmd[i].isdigit() or cmd[i] == '-'):
                    i += 1
            else:
                redirect = 'out'
            continue
        elif c == '<':
            flush()
            while i < n and cmd[i] == '<':
                i += 1
            redirect = 'in'
            continue
        else:
            cur.append(c)
            has = True
        i += 1
    cut()
    return segs


def base(word):
    """A command word's name: no folder, no .exe, lower case."""
    b = re.split(r'[/\\]', word)[-1].lower()
    return b[:-4] if b.endswith('.exe') else b


PREFIXES = {'env', 'command', 'exec', 'time', 'nice', 'nohup', 'sudo', 'builtin', 'xargs', 'timeout', '!'}
# Shell keywords in front of the command they open: `if true; then rm x; fi` runs rm
KEYWORDS = {'if', 'then', 'else', 'elif', 'while', 'until', 'do', '{'}


def command_at(words):
    """The index of the word naming the command, past variable assignments and prefixes such as env or xargs."""
    i = 0
    while i < len(words):
        w = words[i]
        if re.match(r'^[A-Za-z_]\w*=', w):
            i += 1
        elif w.startswith('$') and words[i + 1:i + 2] == ['=']:
            i += 2
        elif w.lower() in KEYWORDS:
            i += 1
        elif base(w) in PREFIXES:
            i += 1
            while i < len(words) and words[i].startswith('-'):
                i += 2 if words[i] in ('-n', '-I', '-L', '-P', '-d', '-s', '-E', '-a', '-u', '-k', '-C') else 1
            # timeout's duration comes before the command it runs
            if base(w) == 'timeout' and i < len(words) and re.match(r'^\d+(\.\d+)?[smhd]?$', words[i]):
                i += 1
        else:
            return i
    return i


def segments(cmd, dialect, depth=0):
    """Every simple command in cmd as (words, redirection targets, dialect, the separators before it).  The script
    given to bash -c, sh -c, cmd /c, powershell -Command, eval or Invoke-Expression follows the command that runs it,
    as a subshell of its own: opened by a ( before its first command and closed by an empty command after its last,
    so its cds stay inside it.  dialect: bash, ps or cmd."""
    out = []
    for words, targets, sep in lex(drop_heredocs(cmd), dialect != 'bash'):
        out.append((words, targets, dialect, sep))
        ci = command_at(words)
        if depth > 3 or ci >= len(words):
            continue
        name, rest = base(words[ci]), words[ci + 1:]
        inner = None
        if name in ('bash', 'sh', 'zsh', 'dash', 'ksh'):
            at = [k for k, w in enumerate(rest) if re.match(r'^-[a-zA-Z]*c[a-zA-Z]*$', w)]
            if at and at[0] + 1 < len(rest):
                inner = (rest[at[0] + 1], 'bash')
        elif name == 'cmd':
            at = [k for k, w in enumerate(rest) if w.lower() in ('/c', '/k', '//c', '//k')]
            if at:
                inner = (' '.join(rest[at[0] + 1:]), 'cmd')
        elif name in ('powershell', 'pwsh'):
            at = [k for k, w in enumerate(rest) if len(w) > 1 and '-command'.startswith(w.lower())]
            if at:
                inner = (' '.join(rest[at[0] + 1:]), 'ps')
        elif name in ('eval', 'iex', 'invoke-expression'):
            inner = (' '.join(rest), dialect)
        if inner:
            script = segments(inner[0], inner[1], depth + 1)
            if script:
                w, t, d, s = script[0]
                out += [(w, t, d, '(' + s)] + script[1:] + [([], [], dialect, ')')]
    return out


def options(args, takes_next='', takes_rest='', long_takes=()):
    """args as (flags, positionals).  A short letter in takes_next takes the rest of its cluster or the next word as its
    value, one in takes_rest only the rest of its cluster; a long name in long_takes takes the next word unless it has
    an =.  Everything after -- is positional."""
    flags, pos, i = set(), [], 0
    while i < len(args):
        a = args[i]
        if a == '--':
            pos += args[i + 1:]
            break
        if a.startswith('--'):
            name = a[2:].split('=', 1)[0]
            flags.add('--' + name)
            if '=' not in a and name in long_takes:
                i += 1
        elif a.startswith('-') and len(a) > 1:
            for k, ch in enumerate(a[1:]):
                flags.add('-' + ch)
                if ch in takes_next or ch in takes_rest:
                    if ch in takes_next and k == len(a) - 2:
                        i += 1
                    break
        else:
            pos.append(a)
        i += 1
    return flags, pos


# Pathspecs that mean the whole tree
WHOLE = {'.', './', '.\\', '*', ':', ':/', ':/.', ':/*', ':.', ':*', ':(top)'}


def judge_git(glob_opts, sub, args, text, cwds=(ROOT,), ask_cwds=(ROOT,)):
    """Deny or ask about a git command that may run in this checkout: cwds are where it may run, read strictly, for
    the denies; ask_cwds where the delete check places it, for the asks."""
    if any('core.hookspath' in g.lower() for g in glob_opts):
        answer('deny', 'hooks are not skipped; fix what the hook found.')
    if sub in ('checkout', 'restore', 'reset', 'stash', 'clean', 'switch', 'rm', 'mv') and \
            (LIVE_DIR.rstrip('/') in text.lower() or any(in_live_layout(c, [ROOT]) for c in cwds)):
        answer('deny', 'the live layout is never reverted; commit its changes instead.')
    if sub == 'add':
        f, pos = options(args, long_takes=('pathspec-from-file',))
        if f & {'-A', '-u', '--all', '--update'} or any(p in WHOLE or p.startswith('*') for p in pos):
            answer('deny', 'stage files by name: no git add -A, --all, -u, "." or ":/"')
    elif sub == 'commit':
        f, _ = options(args, 'mFCct', 'Su', ('message', 'file', 'author', 'date', 'reuse-message', 'reedit-message',
                                             'fixup', 'squash', 'template', 'cleanup', 'trailer', 'pathspec-from-file'))
        if f & {'-a', '--all'}:
            answer('deny', 'stage files by name: no git commit -a')
        if '-n' in f or any(x.startswith('--no-veri') for x in f):
            answer('deny', 'hooks are not skipped; fix what the hook found.')
    elif '--no-verify' in args:
        answer('deny', 'hooks are not skipped; fix what the hook found.')
    if sub == 'stash' and (not args or args[0] not in ('list', 'show')):
        answer('deny', 'no git stash: it can take Adam\'s uncommitted edits with it.')
    revert = 'this reverts the whole tree, the live layout and Adam\'s uncommitted edits with it.'
    if sub == 'clean':
        f, _ = options(args, 'e', long_takes=('exclude',))
        if f & {'-f', '--force'}:
            answer('deny', 'no git clean -f: it deletes untracked files outright.')
    if sub == 'reset' and '--hard' in args:
        answer('deny', 'no git reset --hard: ' + revert)
    if sub == 'checkout':
        f, pos = options(args, 'bB', long_takes=('orphan', 'conflict', 'pathspec-from-file'))
        if f & {'-f', '--force'} or any(p in WHOLE for p in pos):
            answer('deny', revert)
        # Paths after `--`, from xargs, or a named file or folder that exists: each reverts what it names
        if ask_cwds and ('--' in args or (pos and UNREAD in ask_cwds) or
                         any(os.path.exists(os.path.join(norm(c), p)) for c in ask_cwds if c != UNREAD for p in pos)):
            answer('ask', 'this can throw away uncommitted edits, which may be Adam\'s.')
    if sub == 'switch':
        f, _ = options(args, 'cC', long_takes=('create', 'force-create', 'orphan', 'conflict'))
        if f & {'-f', '--force', '--discard-changes'}:
            answer('deny', revert)
    if sub == 'restore':
        f, pos = options(args, 's', long_takes=('source', 'pathspec-from-file', 'conflict'))
        index_only = f & {'-S', '--staged'} and not f & {'-W', '--worktree'}
        if any(p in WHOLE for p in pos) and not index_only:
            answer('deny', revert)
        if ask_cwds:
            answer('ask', 'this can throw away uncommitted edits, which may be Adam\'s.')


def moves_master(sub, args):
    """Why this git command moves master, when it does: a push to it, or a local branch, ref or fetch that sets,
    renames, copies over or deletes it; None otherwise."""
    moves = False
    if sub == 'push':
        f, pos = options(args, 'o', long_takes=('repo', 'push-option', 'receive-pack', 'exec'))
        if f & {'--all', '--mirror'} or re.search(r'\b(master|main)\b', ' '.join(pos)):
            return 'a push to master waits for Adam\'s go.'
    elif sub == 'branch':
        f, pos = options(args, 'u', long_takes=('set-upstream-to', 'contains', 'no-contains', 'merged', 'no-merged',
                                                'points-at', 'sort', 'format'))
        moves = (f & {'-f', '--force'} and pos[:1] == ['master']) or \
            (f & {'-d', '-D', '--delete', '-m', '-M', '--move'} and 'master' in pos) or \
            (f & {'-c', '-C', '--copy'} and pos[-1:] == ['master'])
    elif sub == 'update-ref':
        _, pos = options(args, 'm')
        moves = any(p in ('refs/heads/master', 'heads/master') for p in pos)
    elif sub in ('checkout', 'switch'):
        # checkout -B and switch -C reset the branch they name to the start point
        for k, a in enumerate(args):
            if re.match(r'^-[A-Za-z]*' + ('B' if sub == 'checkout' else 'C') + '$', a) or a == '--force-create':
                moves = moves or args[k + 1:k + 2] == ['master']
            moves = moves or a in ('-Bmaster' if sub == 'checkout' else '-Cmaster', '--force-create=master')
    elif sub == 'fetch':
        _, pos = options(args, 'oj', long_takes=('depth', 'deepen', 'shallow-since', 'shallow-exclude', 'refmap',
                                                 'server-option', 'upload-pack', 'jobs'))
        moves = any(':' in p and p.rsplit(':', 1)[1] in ('master', 'refs/heads/master') for p in pos)
    elif sub == 'rebase':
        # git rebase <upstream> master checks master out and rebases it
        _, pos = options(args, 'sXxC', long_takes=('onto', 'strategy', 'strategy-option', 'exec', 'empty'))
        moves = pos[1:2] == ['master']
    elif sub == 'worktree' and args[:1] == ['add']:
        moves = any((re.match(r'^-[A-Za-z]*[bB]$', a) and args[k + 1:k + 2] == ['master']) or
                    a in ('-bmaster', '-Bmaster') for k, a in enumerate(args))
    return 'this moves master; changes to master wait for Adam\'s go.' if moves else None


def git_dir_of(folder):
    """The common git folder of the repository holding folder, read from its .git (a worktree's .git is a file naming
    its folder under the main .git); '' when there is none, or on a share or network drive."""
    if not is_local(folder):
        return ''
    f = norm(folder)
    for _ in range(64):
        dot = os.path.join(f, '.git')
        if os.path.isdir(dot):
            return os.path.normcase(dot)
        if os.path.isfile(dot):
            try:
                line = open(dot).read().strip()
            except OSError:
                return ''
            if not line.startswith('gitdir:'):
                return ''
            gd = norm(os.path.join(f, line[7:].strip()))
            try:
                gd = norm(os.path.join(gd, open(os.path.join(gd, 'commondir')).read().strip()))
            except OSError:
                pass
            return gd
        up = os.path.dirname(f)
        if up == f:
            return ''
        f = up
    return ''


REPO_GIT = []


def this_repository(place, gated):
    """Whether git run in place works on this repository: this checkout, one of its worktrees, or (in a call that
    touches this checkout) a folder the guard cannot place."""
    if place == UNREAD:
        return gated
    if in_repo(place, ''):
        return True
    if not REPO_GIT:
        REPO_GIT.append(git_dir_of(ROOT))
    return bool(REPO_GIT[0]) and git_dir_of(place) == REPO_GIT[0]


def git_call(words):
    """(global options, subcommand, its arguments) when the command is git; None otherwise."""
    ci = command_at(words)
    if ci >= len(words) or base(words[ci]) != 'git':
        return None
    i, opts = ci + 1, []
    while i < len(words) and words[i].startswith('-'):
        step = 2 if words[i] in ('-C', '-c', '--git-dir', '--work-tree', '--namespace', '--config-env') else 1
        opts += words[i:i + step]
        i += step
    return (opts, words[i], words[i + 1:]) if i < len(words) else None


# Commands that write every path they name, commands whose destination is the one they write, and in-place editors
ANY_ARG = {'mv', 'move', 'move-item', 'mi', 'ren', 'rename', 'rename-item', 'rni', 'rm', 'rmdir', 'rd', 'del',
           'erase', 'remove-item', 'ri', 'set-content', 'sc', 'add-content', 'ac', 'out-file', 'clear-content', 'clc',
           'new-item', 'ni', 'touch', 'truncate', 'tee', 'tee-object', 'mkdir', 'md', 'unlink', 'shred'}
COPIERS = {'cp', 'copy', 'copy-item', 'cpi', 'install', 'rsync', 'scp', 'ln', 'xcopy', 'robocopy'}
IN_PLACE = {'sed', 'perl', 'gawk'}


def writes(words, targets, hit):
    """Whether this simple command writes or removes a path that hit() picks out."""
    if any(hit(t) for t in targets):
        return True
    ci = command_at(words)
    if ci >= len(words):
        return False
    name, args = base(words[ci]), words[ci + 1:]
    if name in ANY_ARG:
        return any(hit(a) for a in args)
    if name in IN_PLACE:
        return any(re.match(r'^(-[A-Za-z]*i|--in-place|inplace$)', a) for a in args) and any(hit(a) for a in args)
    if name == 'find':
        acts = '-delete' in args or any(a in ('-exec', '-execdir') and k + 1 < len(args) and
                                        base(args[k + 1]) in ANY_ARG | COPIERS for k, a in enumerate(args))
        return acts and any(hit(a) for a in args)
    if name in COPIERS:
        for k, a in enumerate(args):
            low = a.lower()
            if low in ('-t', '--target-directory') or (len(low) >= 3 and '-destination'.startswith(low)):
                return k + 1 < len(args) and hit(args[k + 1])
            if low.startswith('--target-directory=') or low.startswith('-destination:'):
                return hit(a)
        pos = [a for a in args if not a.startswith('-')]
        if name in ('xcopy', 'robocopy'):
            return len(pos) > 1 and hit(pos[1])
        return len(pos) > 1 and hit(pos[-1])
    return False


# Commands whose words are only read or printed: a rule's text in them is never a call
READERS = {'grep', 'egrep', 'fgrep', 'rg', 'ag', 'findstr', 'select-string', 'sls', 'echo', 'printf', 'write-host',
           'write-output', 'write-error', 'cat', 'type', 'get-content', 'gc', 'head', 'tail', 'less', 'more', 'wc',
           'git'}
JAVA = re.compile(r'(?<![\w./\\-])javaw?(?:\.exe)?(?![\w.\\/-])', re.I)
KILL = re.compile(r'(?<![\w.-])(p?kill(all)?|taskkill|tskill|stop-process|spps|wait-process)(?![\w-])|\.kill\b'
                  r'|\bterminate\b', re.I)


def acting(segs):
    """(command name, words from the command on) of each simple command that is not a reader."""
    for words, _ in segs:
        ci = command_at(words)
        if ci < len(words) and base(words[ci]) not in READERS:
            yield base(words[ci]), words[ci:]


# A folder the guard cannot place: one named with a variable, a home folder or an 8.3 short name, or one reached from
# such a folder.  It is judged as this checkout.
UNREAD = '<unread>'

# How many folders a call is followed through; past it, the rest of the call counts as anywhere
MAX_PLACES = 32


def absolute(path, cwd):
    if os.path.isabs(path) or re.match(r'^/[a-zA-Z](/|$)', path):
        return path
    return UNREAD if cwd == UNREAD else os.path.join(cwd or '', path)


# A path the guard cannot read literally: a variable, a home folder, an 8.3 short name
UNRESOLVED = re.compile(r'[$~%]')


def reached(path, places):
    """The folders a path may name from any of these.  One the guard cannot read is a folder it cannot place, unless
    it names the live layout, which it then stands for."""
    if UNRESOLVED.search(path):
        return [os.path.join(ROOT, LIVE_DIR.rstrip('/'))] if LIVE_DIR.rstrip('/') in path.lower() else [UNREAD]
    return [absolute(path, p) for p in places]


def inside_checkout(place):
    return place == UNREAD or in_repo(place, '')


def moves_to(words, places):
    """The folders a cd, pushd, Push-Location or Set-Location may reach, when this simple command is one; None
    otherwise."""
    ci = command_at(words)
    if ci < len(words) and base(words[ci]) in ('cd', 'pushd', 'chdir', 'set-location', 'sl', 'push-location'):
        args = [a for a in words[ci + 1:] if not a.startswith('-')]
        # cmd's `cd /d <folder>`: a lone /x with a folder after it is a switch; alone, /c is the drive
        if len(args) > 1 and re.match(r'^/[A-Za-z]$', args[0]):
            args = args[1:]
        if args:
            return reached(args[0], places)
    return None


def git_places(words, glob_opts, places):
    """The folders a git command may work in.  -C is where git really runs, and env -C where it starts; --git-dir,
    --work-tree and GIT_DIR only add folders, as they can name this checkout from anywhere."""
    out = list(places)
    pre = words[:command_at(words)]
    for k, w in enumerate(pre):
        if w in ('-C', '--chdir') and k > 0 and k + 1 < len(pre):
            out = reached(pre[k + 1], out)
        elif w.startswith('--chdir='):
            out = reached(w.split('=', 1)[1], out)
    for k, o in enumerate(glob_opts):
        if o == '-C' and k + 1 < len(glob_opts):
            out = reached(glob_opts[k + 1], out)
    named = [o.split('=', 1)[1] for o in glob_opts if o.startswith(('--git-dir=', '--work-tree=')) and '=' in o]
    named += [glob_opts[k + 1] for k, o in enumerate(glob_opts) if o in ('--git-dir', '--work-tree')
              and k + 1 < len(glob_opts)]
    named += [w.split('=', 1)[1] for w in words[:command_at(words)] if re.match(r'^GIT_(DIR|WORK_TREE)=', w)]
    for n in named:
        out += reached(n, places)
    return out


def in_live_layout(word, places):
    """Whether a word may name the repository's live layout folder or a path inside it: one the guard cannot read
    literally counts, and a relative one counts if it lands there from any folder the command may run in."""
    low = word.lower()
    if re.search(r'cs2_sa~\d', low):
        return True
    if LIVE_DIR.rstrip('/') not in low:
        return False
    if UNRESOLVED.search(word) or (UNREAD in places and absolute(word, UNREAD) == UNREAD):
        return True
    for p in places:
        if p != UNREAD and in_repo(word, p):
            r = rel(word, p).lower()
            if r == LIVE_DIR.rstrip('/') or r.startswith(LIVE_DIR):
                return True
    return False


# Deletes outside the scratch folders ask, in every session.  Scratch is anything under the temp folder, Claude's
# scratchpads and worktrees with it, spelled from the environment.  A plain delete of literal paths that recycle.py
# would take is refused instead, pointing at recycle.py, so it lands in the Recycle Bin with no prompt for Adam.
RECYCLE = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'recycle.py')
PLAIN_DELETES = {'rm', 'rmdir', 'unlink', 'remove-item', 'ri', 'del', 'erase', 'rd'}
# Each delete reaching outside the scratch folders: its full path when recycle.py could take it in place of the
# command, else None
OUTSIDE = []

def env_dir(name):
    v = os.environ.get(name) or ''
    return v if re.match(r'^([A-Za-z]:[\\/]|/[a-zA-Z]/)', v) else ''


TEMP_DIR = env_dir('TEMP') or env_dir('TMP') or (os.path.join(env_dir('LOCALAPPDATA'), 'Temp')
                                                 if env_dir('LOCALAPPDATA') else '')
SCRATCH = sorted(set(norm(d) for d in (env_dir('TEMP'), env_dir('TMP'), os.path.join(env_dir('LOCALAPPDATA'), 'Temp')
                                        if env_dir('LOCALAPPDATA') else '') if d))
HOME_DIR = env_dir('HOME') or env_dir('USERPROFILE') or os.path.expanduser('~')
KNOWN = dict((k.lower(), env_dir(k)) for k in ('TEMP', 'TMP', 'LOCALAPPDATA', 'USERPROFILE') if env_dir(k))
KNOWN['home'] = HOME_DIR
# A stand-in for a folder made by mktemp, New-TemporaryFile or GetTempPath, which land in the temp folder
MADE_IN_TEMP = os.path.join(TEMP_DIR, 'tmp.made') if TEMP_DIR else None
VAR = re.compile(r'\$\{(\w+)(:?[-=?+])?([^}]*)\}|\$env:(\w+)|\$(\w+)|%(\w+)%', re.I)


def expand(word, names):
    """word with ~, $NAME, ${NAME}, ${NAME:-default} (and :=, :?), $env:NAME and %NAME% put in, from the names this
    call assigned and the environment's temp and home folders; None when some part of it cannot be read."""
    if word == '~' or word[:2] in ('~/', '~\\'):
        word = '$HOME' + word[1:]
    missing = []

    def put(m):
        key = next(g for g in (m.group(1), m.group(4), m.group(5), m.group(6)) if g).lower()
        known = key in names or key in KNOWN
        v = names[key] if key in names else KNOWN.get(key)
        op, rest = m.group(2) or '', m.group(3) or ''
        if m.group(1) and (op.endswith('+') or (rest and not op)):
            v = None  # ${S:+x} and ${S/a/b} are not read
        elif op[-1:] in ('-', '=') and not known:
            v = os.environ.get(key.upper()) or os.environ.get(key) or expand(rest, names)
        if v is None:
            missing.append(key)
        return v or ''
    out = VAR.sub(put, word)
    return None if missing or re.search(r'[$%`~]', VAR.sub('', word)) else out


def full_path(w, place, dialect):
    """An expanded path as an absolute one, from place when it is relative; None when place cannot be read."""
    if dialect == 'bash' and re.match(r'^/tmp([/\\]|$)', w) and TEMP_DIR:
        w = TEMP_DIR + w[4:]  # Git Bash mounts /tmp on the temp folder
    if re.match(r'^[A-Za-z]{2,}:', w) or w[:2] in ('\\\\', '//'):
        return w  # a PowerShell drive such as HKCU:, or a share: never scratch
    if not (w[:1] in '/\\' or re.match(r'^[A-Za-z]:', w)):
        if place == UNREAD:
            return None
        w = os.path.join(place, w)
    w = w.replace('\\', '/')
    m = re.match(r'^/([a-zA-Z])(?:/(.*))?$', w)
    return os.path.abspath(m.group(1) + ':/' + (m.group(2) or '') if m else w)


WORKTREES = os.sep + os.path.join('.claude', 'worktrees')


def in_scratch(path, root_too):
    """Under the temp folder or in a repository's .claude/worktrees, where the Agent tool's isolated worktrees are
    (or either folder itself, with root_too)."""
    c = os.path.normcase(path)
    return any((root_too and c == r) or c.startswith(r.rstrip(os.sep) + os.sep) for r in SCRATCH) or \
        (root_too and c.endswith(WORKTREES)) or (WORKTREES + os.sep) in c


def outside(word, place, names, dialect, root_too):
    """Why deleting word from place may reach outside the scratch folders, whether that is sure, and the full path
    when the word is a literal one; None when it stays inside.  A pattern is judged by its literal leading folder, and
    root_too lets that folder (or a find's) be a scratch folder itself."""
    w = expand(word, names)
    if w is None:
        return word + ', a path the guard cannot read,', False, None
    parts = re.split(r'[/\\]', w)
    at = next((k for k, s in enumerate(parts) if re.search(r'[*?\[{]' if dialect == 'bash' else r'[*?\[]', s)), None)
    if at is not None:
        if '..' in parts[at + 1:]:
            return word + ', a pattern that climbs out with "..",', False, None
        w = '/'.join(parts[:at]) or ('/' if w[:1] in '/\\' else '.')
        w, root_too = w + '/' if w.endswith(':') else w, True
    p = full_path(w, place, dialect)
    if p is None:
        return word + ' in a folder the guard cannot place,', False, None
    return None if in_scratch(p, root_too) else (word + ' (' + p + ')', True, None if at is not None else p)


CDS = {'cd', 'pushd', 'chdir', 'set-location', 'sl', 'push-location'}
BASH_DELETES = {'rm', 'rmdir', 'unlink', 'shred'}
PS_DELETES = {'remove-item', 'ri', 'rm', 'del', 'erase', 'rd', 'rmdir', 'clear-content', 'clc'}
CMD_DELETES = {'del', 'erase', 'rd', 'rmdir'}
LISTERS = {'get-childitem', 'gci', 'ls', 'dir', 'get-item', 'gi'}
PS_VALUES = ('filter', 'include', 'exclude', 'credential', 'stream', 'erroraction', 'warningaction',
             'informationaction', 'errorvariable', 'warningvariable', 'informationvariable', 'outvariable', 'outbuffer',
             'pipelinevariable', 'progressaction', 'depth', 'attributes')
PS_SHORT = {'ea', 'wa', 'infa', 'ev', 'wv', 'iv', 'ov', 'ob', 'pv'}


def ps_paths(args):
    """The paths a PowerShell cmdlet's words name: its positionals and its -Path and -LiteralPath values."""
    out, i = [], 0
    while i < len(args):
        a = args[i]
        if a.startswith('-') and len(a) > 1:
            key, colon, val = a[1:].partition(':')
            key = key.lower()
            is_path = key in ('lp', 'pspath') or (len(key) > 1 and 'literalpath'.startswith(key)) or \
                'path'.startswith(key)
            if not colon and (is_path or key in PS_SHORT or (len(key) > 1 and any(v.startswith(key)
                                                                                  for v in PS_VALUES))):
                val = args[i + 1] if i + 1 < len(args) else ''
                i += 1
            if is_path and val:
                out.append(val)
        else:
            out.append(a)
        i += 1
    return [p for w in out for p in w.split(',') if p]


def deleted(name, args, dialect, prev, via_xargs):
    """[(path word, root_too)] that this simple command deletes; None when it deletes nothing; 'input' when it deletes
    paths it reads from its input."""
    if dialect == 'bash' and name in BASH_DELETES:
        _, pos = options(args, 'ns' if name == 'shred' else '', long_takes=('iterations', 'size', 'random-source'))
        return [(p, False) for p in pos] or ('input' if via_xargs else None)
    if dialect == 'bash' and name == 'find':
        acts = '-delete' in args or any(a in ('-exec', '-execdir', '-ok', '-okdir') and k + 1 < len(args) and
                                        base(args[k + 1]) in BASH_DELETES for k, a in enumerate(args))
        if not acts:
            return None
        starts = []
        for a in args:
            if a.startswith('-') or a in ('(', ')', '!'):
                break
            starts.append(a)
        return [(p, True) for p in starts or ['.']]
    if dialect == 'ps' and name in PS_DELETES:
        paths = ps_paths(args)
        if paths:
            return [(p, False) for p in paths]
        # Get-ChildItem x | Remove-Item deletes what the listing names
        if prev and prev[0] in LISTERS:
            return [(p, True) for p in ps_paths(prev[1]) or ['.']]
        return 'input'
    if dialect == 'cmd' and name in CMD_DELETES:
        return [(a, False) for a in args if not re.match(r'^/[A-Za-z?](:\S*)?$', a)] or None
    return None


def assigned(words, ci, dialect, after):
    """{name: value} this simple command assigns, values expanded later; after is the next simple command, which an
    unquoted S=$(mktemp) splits off."""
    out = {}
    if dialect == 'ps':
        m = re.match(r'^\$(?:env:)?(\w+)(=(.*))?$', words[0], re.I) if words else None
        if m and (m.group(2) is not None or words[1:2] == ['=']):
            v = m.group(3) if m.group(2) is not None and len(words) == 1 else \
                words[2] if m.group(2) is None and len(words) == 3 else None
            rest = words[2:] if m.group(2) is None else []
            if len(rest) > 2 and all(w == '+' for w in rest[1::2]):
                v = ''.join(rest[0::2])  # $env:TEMP + "\x"
            elif len(rest) > 1 and rest[0].lower() == 'join-path':
                parts = [w for w in rest[1:] if not w.startswith('-')]
                v = '\\'.join(parts) if len(parts) == 2 else None
            if v is not None and re.match(r'^(New-TemporaryFile|\[(System\.)?IO\.Path\]::GetTemp\w*)$', v, re.I):
                v = MADE_IN_TEMP
            elif v is not None and not re.search(r'[/\\:$%~.]', v):
                v = None  # a command's output, not a path
            out[m.group(1).lower()] = v
        return out
    # S=x cmd sets S for cmd alone, so only a command of assignments, or export and the like, sets names
    pairs = list(words[:ci]) if ci >= len(words) else []
    if ci < len(words) and base(words[ci]) in ('export', 'declare', 'local', 'readonly', 'typeset'):
        pairs += words[ci + 1:]
    for w in pairs:
        m = re.match(r'^([A-Za-z_]\w*)=(.*)$', w, re.S)
        if not m:
            continue
        v = m.group(2)
        made = re.match(r'^\$\(\s*mktemp\b([^)]*)\)$', v)
        margs = made.group(1).split() if made else after[1:] if v == '$' and after and base(after[0]) == 'mktemp' \
            else None
        if margs is not None:
            v = made_by_mktemp(margs)
        out[m.group(1).lower()] = v
    return out


def made_by_mktemp(args):
    """Where mktemp with these arguments makes its file or folder, as a path to expand: in its -p or --tmpdir folder,
    at a template that names a folder, or in the temp folder."""
    folder, template, i = None, None, 0
    while i < len(args):
        a = args[i]
        if a in ('-p', '--tmpdir'):
            folder, i = (args[i + 1] if i + 1 < len(args) else None), i + 1
        elif a.startswith('--tmpdir='):
            folder = a.split('=', 1)[1]
        elif a.startswith('-p') and len(a) > 2:
            folder = a[2:]
        elif not a.startswith('-'):
            template = a
        i += 1
    if template and re.search(r'[/\\]', template):
        return os.path.join(folder, template) if folder else template
    return os.path.join(folder, 'tmp.made') if folder else MADE_IN_TEMP


def place(word, folder, names, dialect):
    """The folder a cd, -C or --chdir to word reaches from folder; UNREAD when the guard cannot read it."""
    x = expand(word, names)
    return (full_path(x, folder, dialect) if x is not None else None) or UNREAD


def cd_target(name, args, dialect):
    """(word, or None) a cd-like command moves to: None for a bare cd to home, '-' for cd -, '' for no move."""
    rest = [a for a in args if not a.startswith('-')]
    # cmd's `cd /d <folder>`: a lone /x with a folder after it is a switch; alone, /c is the drive
    if len(rest) > 1 and re.match(r'^/[A-Za-z]$', rest[0]):
        rest = rest[1:]
    return rest[0] if rest else '-' if '-' in args else None if name == 'cd' and dialect == 'bash' else ''


def is_local(path):
    """Whether path is on a local drive, so the guard may look at it: never a share (\\\\server or //server) or a
    mapped network drive, whose stat can wait on the network."""
    p = path.replace('\\', '/')
    if p.startswith('//'):
        return False
    m = re.match(r'^([A-Za-z]):', p) or re.match(r'^/([A-Za-z])(/|$)', p)
    if not m:
        return not re.match(r'^[A-Za-z]{2,}:', p)
    drive = m.group(1).upper()
    if drive not in DRIVES:
        try:
            import ctypes
            DRIVES[drive] = ctypes.windll.kernel32.GetDriveTypeW(drive + ':\\') not in (4, 5)  # remote, CD
        except Exception:
            DRIVES[drive] = True
    return DRIVES[drive]


DRIVES = {}


def sure_folder(p):
    """Whether a cd to p succeeds: a local folder that exists now."""
    return p != UNREAD and is_local(p) and os.path.isdir(p)


PIPE = re.compile(r'(?<!\|)\|(?!\|)')
OPENERS = {'if', 'while', 'until', 'for', 'case', 'select'}
CLOSERS = {'fi', 'done', 'esac'}
# Prefixes that run a cd in a child, where it moves nothing
CHILDREN = {'env', 'timeout', 'nohup', 'exec', 'sudo', 'xargs', 'nice'}
MOVERS = {'mv', 'move', 'move-item', 'mi', 'ren', 'rename', 'rename-item', 'rni'}


def new_level(places):
    """A shell level: where it may be, where the current && chain runs (None outside one), whether every command
    so far in that chain is a cd sure to succeed, and the folders pushd left."""
    return {'places': list(places), 'chain': None, 'fine': True, 'pushed': []}


def follow(segs, cwd):
    """The call as the asks read it: (why its first delete that may reach outside the scratch folders asks, or None;
    for each simple command, (the folders it may run in, the names assigned before it, whether it surely runs)).

    A cd places what follows only when it surely runs in this shell and surely succeeds: a literal local folder that
    exists, that nothing earlier in the call deletes or moves, reached by a cd at the top of its level (not after ||,
    not after && unless every command before it in the chain is such a cd, not in an if, loop, function or skipped
    brace body, not in a pipe stage, the background or a child such as env).  Then everything after it at its level
    runs there, whatever the separator; in a subshell, to its end.  Any other cd only adds its folder, and places
    only what is joined to it by && (and, after `cd X || exit` or `|| { ...; exit; }`, the rest of its level)."""
    level = new_level([cwd])
    outer, frames, names, prev, xargs_open, why, loops = [], [], {}, None, False, None, {}
    out, last_cd, block, braces, ticks, gone, lost = [], None, 0, 0, False, [], False
    # Whether each simple command is in an and-or list that a lone & sends to the background, where a cd stays
    background = [False] * len(segs)
    for k in range(len(segs) - 1, -1, -1):
        after = segs[k + 1][3] if k + 1 < len(segs) else ''
        background[k] = after.strip(' \n') == '&' or bool(
            k + 1 < len(segs) and background[k + 1] and ('&&' in after or '||' in after or PIPE.search(after)))

    def in_body(dialect):
        return block > 0 or any(f['maybe'] for f in frames) if dialect == 'bash' else dialect == 'ps' and braces > 0

    def gone_under(folder):
        c = os.path.normcase(folder)
        return lost or any(c == g or c.startswith(g.rstrip(os.sep) + os.sep) for g in gone)

    for k, (words, _, dialect, sep) in enumerate(segs):
        after = segs[k + 1][3] if k + 1 < len(segs) else ''
        kind = 'or' if '||' in sep else 'pipe' if PIPE.search(sep) else 'and' if '&&' in sep else 'list'
        ci = command_at(words)
        name = base(words[ci]) if ci < len(words) else ''
        was_cd, last_cd, settled = last_cd, None, False

        def settle():
            # How this command joins the one before, on the level it starts at
            if re.match(r'^\|\|\n*$', sep) and was_cd is not None and name in ('exit', 'return') and \
                    not background[k] and not in_body(dialect):
                level['places'], level['chain'] = was_cd, None  # cd X || exit: the rest of this level runs in X
            elif kind == 'list':
                level['chain'], level['fine'] = None, True
            elif kind == 'or':
                level['chain'], level['fine'] = None, False
        # The separators in order: ) and a closing ` end a subshell, ( and an opening ` start one, { and } a group
        for at, ch in enumerate(sep):
            if ch == ')' or (ch == '`' and ticks and dialect == 'bash'):
                ticks = ticks and ch != '`'
                if outer:
                    level = outer.pop()
                    level['fine'] = False  # the subshell may have failed
            elif ch == '(' or (ch == '`' and dialect == 'bash'):
                if not settled:
                    settle()
                    settled = True
                ticks = ticks or ch == '`'
                outer.append(level)
                level = new_level(level['chain'] if level['chain'] is not None else level['places'])
            elif ch == '{' and dialect == 'bash':
                if not settled:
                    settle()
                    settled = True
                head = sep[:at]
                function = '()' in head or (k > 0 and segs[k - 1][0][:1] == ['function'])
                frames.append({'maybe': function or block > 0 or '&&' in head or '||' in head or bool(PIPE.search(head)),
                               'exit_to': was_cd if '||' in head and not function else None, 'exits': False,
                               'depth': len(outer), 'level': level})
            elif ch == '}' and dialect == 'bash' and frames:
                frame = frames.pop()
                # cd X || { echo no; exit 1; }: past the braces, the level runs in X
                if frame['exits'] and frame['level'] is level and not in_body(dialect):
                    level['places'], level['chain'] = frame['exit_to'], None
        if not settled:
            settle()
        if dialect == 'ps':
            braces = max(0, braces + sep.count('{') - sep.count('}'))
        lead = [w.lower() for w in words[:ci + 1]]
        if dialect == 'bash':
            block = max(0, block + sum(w in OPENERS for w in lead) - (words[0] in CLOSERS if words else 0))
        if name in ('exit', 'return') and (kind == 'list' or sep.rstrip(' \n').endswith('{')) and frames and \
                frames[-1]['exit_to'] is not None and frames[-1]['depth'] == len(outer):
            frames[-1]['exits'] = True
        runs = not (in_body(dialect) or kind in ('or', 'pipe') or PIPE.search(after) or background[k])
        # for d in a b; do ...: d is each of the listed words in turn (and PowerShell's foreach ($d in ...))
        if dialect == 'bash' and words[ci:ci + 1] == ['for'] and words[ci + 2:ci + 3] == ['in'] and \
                re.match(r'^[A-Za-z_]\w*$', words[ci + 1]):
            loops[words[ci + 1].lower()] = words[ci + 3:]
            names.pop(words[ci + 1].lower(), None)
        elif dialect == 'ps' and len(words) > 2 and words[1].lower() == 'in' and re.match(r'^\$\w+$', words[0]) \
                and k > 0 and segs[k - 1][0][-1:] and segs[k - 1][0][-1].lower() == 'foreach':
            items = words[3:] if base(words[2]) in LISTERS else None
            loops[words[0][1:].lower()] = [os.path.join(p, '*') for p in ps_paths(items) or ['.']] \
                if items is not None else ps_paths(words[2:]) if not re.match(r'^[\w-]+$', words[2]) else []
            names.pop(words[0][1:].lower(), None)
            out.append(([UNREAD], dict(names), runs))
            continue
        sets = assigned(words, ci, dialect, segs[k + 1][0] if k + 1 < len(segs) else None)
        for n, v in sets.items():
            names[n] = expand(v, names) if v is not None else None
        here = list(level['chain'] if level['chain'] is not None else level['places'])
        # xargs -I {} rm {}: the braces end the xargs words, so the rm after them reads its input too
        via_xargs, xargs_open = xargs_open or any(base(w) == 'xargs' for w in words[:ci]), \
            ci >= len(words) and any(base(w) == 'xargs' for w in words)
        if words and (ci >= len(words) or (dialect == 'ps' and sets)):
            level['fine'] = False
        if ci >= len(words) or (dialect == 'ps' and sets):
            out.append((here, dict(names), runs))
            continue
        args = words[ci + 1:]
        if name in CDS or name in ('popd', 'pop-location'):
            out.append((here, dict(names), runs))
            if name in ('popd', 'pop-location') or (name in ('pushd', 'push-location') and
                                                     not [a for a in args if not a.startswith('-')]):
                # popd, or a bare pushd, which swaps: back where pushd left, if surely, else that is only possible
                back = level['pushed'].pop() if level['pushed'] else None
                if back and name in ('popd', 'pop-location') and runs and \
                        (kind == 'list' or (kind == 'and' and level['fine'])):
                    level['places'], level['chain'] = back, None
                else:
                    level['places'] += [m for m in back or [] if m not in level['places']]
                    level['chain'], level['fine'] = None, False
                continue
            if name == 'pushd' and '-n' in args:
                level['fine'] = False  # pushd -n only notes the folder
                continue
            # The path words: a second one makes cd fail (PowerShell's -Path and -ErrorAction values read as such)
            spoken = ps_paths(args) if dialect == 'ps' else \
                [a for a in args if not a.startswith('-') and not re.match(r'^/[A-Za-z]$', a)]
            to = (spoken[0] if spoken else '') if dialect == 'ps' else cd_target(name, args, dialect)
            if to == '':
                continue
            new = [UNREAD] if to == '-' else [HOME_DIR] if to is None else [place(to, p, names, dialect) for p in here]
            new = [m for n, m in enumerate(new) if m not in new[:n]]
            value = expand(to, names) if to else None
            maybe = not runs or (kind == 'and' and not level['fine']) or \
                any(base(w) in CHILDREN for w in words[:ci]) or len(spoken) > 1 or \
                (to and '$' in to and value is not None and re.search(r'\s', value))
            if not maybe and all(sure_folder(m) and not gone_under(m) for m in new):
                if name in ('pushd', 'push-location'):
                    level['pushed'].append(level['places'])
                level['places'], level['chain'] = new, None
                last_cd = new
            else:
                level['places'] += [m for m in new if m not in level['places']]
                if len(level['places']) > MAX_PLACES:
                    level['places'] = [p for p in level['places'][:MAX_PLACES] if p != UNREAD] + [UNREAD]
                if kind != 'pipe' and not PIPE.search(after):
                    # cd A || cd S: either may have run, so the cd after || starts no chain
                    level['chain'] = None if kind == 'or' else new
                level['fine'], last_cd = False, level['chain']
            continue
        level['fine'] = False
        # env -C and git -C move the one command they run
        for j, w in enumerate(words[:ci]):
            if w in ('-C', '--chdir') and j > 0 and j + 1 < ci:
                here = [place(words[j + 1], p, names, dialect) for p in here]
            elif w.startswith('--chdir='):
                here = [place(w.split('=', 1)[1], p, names, dialect) for p in here]
        out.append((here, dict(names), runs))
        what, verb = deleted(name, args, dialect, prev, via_xargs), 'deletes '
        g = git_call(words)
        if g and g[1] in ('worktree', 'clean'):
            for j, o in enumerate(g[0]):
                if o == '-C' and j + 1 < len(g[0]):
                    here = [place(g[0][j + 1], p, names, dialect) for p in here]
            if g[1] == 'worktree' and g[2][:1] == ['remove']:
                _, pos = options(g[2][1:])
                what, verb = [(p, False) for p in pos[:1]] or None, 'removes the worktree '
            elif g[1] == 'clean':
                f, pos = options(g[2], 'e', long_takes=('exclude',))
                if f & {'-f', '--force'}:
                    what, verb = [(p, True) for p in pos or ['.']], 'deletes the untracked files in '
        prev = (name, args)
        # What this command deletes or moves away: a later cd into it may fail
        away = what if isinstance(what, list) else []
        if name in MOVERS:
            sources = ps_paths(args)[:1] if dialect != 'bash' else options(args, 'tS', long_takes=(
                'target-directory', 'suffix'))[1][:-1]
            away = away + [(s, False) for s in sources]
        lost = lost or what == 'input'
        for word, _ in away:
            for p, value in [(p, v) for p in here for v in each_value(word, loops, names)]:
                x = expand(word, value)
                full = full_path(re.split(r'[*?\[{]', x)[0] or '.', p, dialect) if x is not None else None
                if full is None:
                    lost = True
                else:
                    gone.append(os.path.normcase(full))
        if what == 'input':
            OUTSIDE.append(None)
            why = why or 'this deletes paths it reads from its input, which may be outside the scratch folders ' \
                '(under ' + TEMP_DIR + '); a delete there waits for Adam\'s go.'
        plain = verb == 'deletes ' and name in PLAIN_DELETES
        for word, root_too in (what if isinstance(what, list) else []):
            if dialect == 'ps' and re.match(r'^(env|variable|function|alias):', word, re.I):
                continue  # a session's variable or function, not a file
            for p, value in [(p, v) for p in here for v in each_value(word, loops, names)]:
                bad = outside(word, p, value, dialect, root_too)
                if bad:
                    # A relative path from a folder that is not sure is not one recycle.py can be given
                    lit = expand(word, value) or ''
                    sure = len(here) == 1 or bool(re.match(r'^([A-Za-z]:[\\/]|/[a-zA-Z](/|$))', lit))
                    # Git Bash's /usr, /etc, /bin are Git's own folders, which the guard reads as C:\usr
                    sure = sure and not (dialect == 'bash' and lit[:1] == '/' and
                                         not re.match(r'^/[a-zA-Z](/|$)', lit))
                    OUTSIDE.append(bad[2] if plain and not root_too and sure and
                                   re.match(r'^[A-Za-z]:[\\/]', bad[2] or '') else None)
                    why = why or 'this ' + verb + bad[0] + (', which is outside' if bad[1] else
                                                            ' so it may be outside') + \
                        ' the scratch folders (under ' + TEMP_DIR + '); a delete there waits for Adam\'s go.'
    return why, out


def each_value(word, loops, names):
    """The names to judge word with: one set for each value a for loop's variable in word takes (none listed or
    one this call reassigned is left unread)."""
    sets = [names]
    for var, values in loops.items():
        if var not in names and re.search(r'\$\{?' + var + r'\b', word, re.I):
            sets = [dict(s, **{var: expand(v, s) if '$' in v or '~' in v else v}) for s in sets for v in values] or \
                [dict(s, **{var: None}) for s in sets]
            if len(sets) > 4 * MAX_PLACES:
                return [dict(names, **{var: None})]  # too many to follow: unread, so it asks
    return sets


def git_places_loose(words, glob_opts, seen, dialect):
    """The folders a git command may work in, as the asks place it (seen: follow()'s entry for it), with -C
    and --git-dir or --work-tree read as git reads them."""
    here, names = seen[0], seen[1]
    for k, o in enumerate(glob_opts):
        if o == '-C' and k + 1 < len(glob_opts):
            here = [place(glob_opts[k + 1], p, names, dialect) for p in here]
    named = [o.split('=', 1)[1] for o in glob_opts if o.startswith(('--git-dir=', '--work-tree='))]
    named += [glob_opts[k + 1] for k, o in enumerate(glob_opts) if o in ('--git-dir', '--work-tree')
              and k + 1 < len(glob_opts)]
    named += [w.split('=', 1)[1] for w in words[:command_at(words)] if re.match(r'^GIT_(DIR|WORK_TREE)=', w)]
    return here + [place(n, p, names, dialect) for n in named for p in seen[0]]


def asks_here(folder):
    """Whether a repository ask about uncommitted edits applies in folder: this checkout, but not an isolated agent's
    worktree inside it (.claude/worktrees), and a folder the guard cannot place."""
    if folder == UNREAD:
        return True
    return in_repo(folder, '') and not rel(folder, '').lower().startswith('.claude/worktrees')


LIVE_STATE = re.compile(r'(^|[/\\])(LocDB\.data|UIState\.data|autonomy\.json)$', re.I)


def live_state(word, seen, dialect):
    """Whether word may be this checkout's own LocDB.data, UIState.data or autonomy.json, from where the delete check
    places the command (seen); a worktree's copy is not.  Without seen, any path ending in one of those names."""
    if not LIVE_STATE.search(word):
        return False
    x = expand(word, seen[1]) if seen else None
    if x is None:
        return True
    for p in seen[0]:
        full = full_path(x, p, dialect)
        if full is None or os.path.normcase(os.path.dirname(full)) == ROOT:
            return True
    return False


def head_of(folder):
    """(the worktree's own git folder, the branch its HEAD is on, '' when detached), read from its .git files; None
    when folder is in no repository (or on a share or network drive, which the guard never looks at)."""
    if not is_local(folder):
        return None
    f = norm(folder)
    for _ in range(64):
        dot = os.path.join(f, '.git')
        gd = None
        if os.path.isdir(dot):
            gd = dot
        elif os.path.isfile(dot):
            try:
                line = open(dot).read().strip()
            except OSError:
                return None
            gd = os.path.join(f, line[7:].strip()) if line.startswith('gitdir:') else None
            if not gd:
                return None
        if gd:
            try:
                head = open(os.path.join(gd, 'HEAD')).read().strip()
            except OSError:
                head = ''
            return norm(gd), head[16:] if head.startswith('ref: refs/heads/') else ''
        up = os.path.dirname(f)
        if up == f:
            return None
        f = up
    return None


# The git commands whose folder matters to master: they may move it by name, by switching to it, or on it
MASTER_SUBS = {'push', 'branch', 'update-ref', 'checkout', 'switch', 'fetch', 'rebase', 'worktree', 'merge',
               'cherry-pick', 'commit', 'reset', 'pull', 'revert', 'am'}
ON_BRANCH = {'merge', 'rebase', 'cherry-pick', 'commit', 'reset', 'pull', 'revert', 'am', 'push'}


def switched_to(sub, args):
    """The branch a checkout or switch puts HEAD on ('' when detached), or None when it is no branch switch."""
    if sub == 'checkout' and '--' not in args:
        f, pos = options(args, '', long_takes=('orphan', 'conflict', 'pathspec-from-file'))
        made = [args[k + 1] for k, a in enumerate(args[:-1]) if re.match(r'^-[A-Za-z]*[bB]$', a) or a == '--orphan']
        if made:
            return made[0]
        if '--detach' in f or len(pos) > 1:
            return '' if '--detach' in f else None
        return pos[0] if pos else None
    if sub == 'switch':
        f, pos = options(args, '', long_takes=('conflict',))
        made = [args[k + 1] for k, a in enumerate(args[:-1]) if re.match(r'^-[A-Za-z]*[cC]$', a) or
                a in ('--create', '--force-create', '--orphan')]
        return made[0] if made else '' if f & {'-d', '--detach'} else pos[0] if pos else None
    return None


def moves_current(sub, args, folders):
    """Whether this git command, run on a branch, moves that branch."""
    if sub in ('merge', 'rebase', 'cherry-pick', 'revert', 'am'):
        return not set(args) & {'--abort', '--quit', '--skip', '--show-current-patch'}
    if sub == 'push':
        f, pos = options(args, 'o', long_takes=('repo', 'push-option', 'receive-pack', 'exec'))
        if f & {'--tags', '--delete', '-d'}:
            return False
        # No refspec pushes the current branch (push.default simple), and so does HEAD
        return len(pos) < 2 or any(r.lstrip('+') in ('HEAD', '@') for r in pos[1:])
    if sub == 'reset':
        before = args[:args.index('--')] if '--' in args else args
        _, pos = options(before)
        # A commit moves the branch; a path only resets the index
        return any(not any(os.path.exists(os.path.join(norm(p), r)) for p in folders if p != UNREAD) for r in pos)
    return True


def judge_master(sub, args, folders, mine, on_master, runs=True):
    """Ask before a git command that moves master: a push to it from any repository (folders: where the command may
    run), or in this repository (mine) a command that moves it by name (moves_master) or runs on it, because the
    worktree's HEAD is there or this call switched it there (on_master keeps those).  The last switch that surely
    runs wins; one that may not (after ||, in a body) leaves master possible."""
    if sub == 'push' or mine:
        why = moves_master(sub, args)
        if why:
            answer('ask', why)
    look = folders if sub in ('push', 'checkout', 'switch') else mine
    heads = [(p, head_of(p)) for p in look if p != UNREAD] + ([(UNREAD, head_of(ROOT))] if UNREAD in mine else [])
    keys = [h[0] if h else p for p, h in heads]
    branch = switched_to(sub, args)
    if branch == 'master' or (branch is not None and runs):
        on_master.update((key, branch == 'master') for key in keys)
    elif sub in ON_BRANCH and any(on_master[key] if key in on_master else bool(h and h[1] == 'master')
                                  for (p, h), key in zip(heads, keys)) and moves_current(sub, args, look):
        answer('ask', 'this ' + sub + ' runs on master; changes to master wait for Adam\'s go.')


def judge_shell(cmd, cwd, ps):
    segs3 = segments(cmd, 'ps' if ps else 'bash')
    segs = [(w, t) for w, t, _, _ in segs3]
    for name, words in acting(segs):
        text = ' '.join(words)
        if (re.search(r'(?<![\w-])(powershell|pwsh)(\.exe)?(?![\w-])', text, re.I) and
                re.search(r'(?<![\w-])-(ep|ex\w*)[\s:]+bypass\b', text, re.I)) or \
                re.search(r'\bset-executionpolicy\b.*\bbypass\b', text, re.I):
            answer('deny', '-ExecutionPolicy Bypass is never used; run the script another way.')
    try:
        removal, soft = follow(segs3, cwd)
    except Exception:
        removal, soft = None, None
    gated = in_repo(cwd, '') or NAME.lower() in cmd.lower()
    # A cd earlier in the call adds a folder the rest may run in, and never takes one away: a cd can fail, a subshell
    # ends, and the shell is then still where it was.  Only git -C, which git itself obeys, moves a git command.  That
    # strict placement is the denies'; the asks use follow()'s, which knows a cd to a folder that exists succeeds.
    places, on_master = [cwd], {}
    for k, (words, targets) in enumerate(segs):
        moved = moves_to(words, places)
        if moved:
            places += [m for m in moved if m not in places]
            if len(places) > MAX_PLACES:
                places = [p for p in places[:MAX_PLACES] if p != UNREAD] + [UNREAD]
            continue
        g = git_call(words)
        if g:
            at = git_places(words, g[0], places)
            loose = git_places_loose(words, g[0], soft[k], segs3[k][2]) if soft else at
            if g[1] in MASTER_SUBS:
                judge_master(g[1], g[2], loose, [p for p in loose if this_repository(p, gated)], on_master,
                             soft[k][2] if soft else False)
            inside = [p for p in at if inside_checkout(p)] if gated else []
            if inside:
                ci = command_at(words)
                via_xargs = any(base(w) == 'xargs' for w in words[:ci])
                judge_git(g[0], g[1], g[2] + (['--'] if via_xargs and g[1] in ('checkout', 'restore') else []),
                          ' '.join(words), inside, [p for p in loose if asks_here(p)])
        # Run from inside the layout folder, a write of a relative path is a write into it
        in_layout = gated and any(p != UNREAD and in_live_layout(p, [ROOT]) for p in places)
        if gated and writes(words, targets, lambda w: in_live_layout(w, places)
                            or (in_layout and absolute(w, ROOT) != w)):
            answer('deny', 'the live layout is never written or reverted by a session; its changes are committed.')
    if gated:
        # Across pipes: Get-Process java | Stop-Process names java in one command and kills in the next.  A java that
        # is itself the command being run is not a name to kill by.
        named = killed = False
        for name, words in acting(segs):
            named = named or any(JAVA.search(w) for w in words[1:])
            killed = killed or KILL.search(' '.join(words)) is not None or \
                (name == 'wmic' and re.search(r'\b(delete|terminate)\b', ' '.join(words), re.I) is not None)
        if named and killed:
            answer('deny', 'never kill or wait on java by name: Adam\'s TrainControl may be one of them.  Use the '
                           'run\'s reaper.')
        if any(writes(words, targets, lambda w: live_state(w, soft[k] if soft else None, segs3[k][2]))
               for k, (words, targets) in enumerate(segs)):
            answer('ask', 'this may write or remove Adam\'s live LocDB.data, UIState.data or autonomy.json.')
    if removal:
        recycled = recyclable() if not ASKED else None
        if recycled:
            answer('deny', removal.replace('; a delete there waits for Adam\'s go.', '.') + '  Deletes there go to '
                   'the Recycle Bin instead, with no prompt for Adam: run python "' + RECYCLE.replace('\\', '/') +
                   '" ' + ' '.join('"' + p.replace('\\', '/') + '"' for p in recycled) + ' in place of the delete.')
        answer('ask', removal)


def recyclable():
    """The paths of this call's deletes outside the scratch folders, when recycle.py would take every one of them in
    place of the call's deletes; None otherwise."""
    if not OUTSIDE or None in OUTSIDE:
        return None
    try:
        sys.path.insert(0, os.path.dirname(RECYCLE))
        import recycle
        paths = sorted(set(OUTSIDE), key=OUTSIDE.index)
        return None if recycle.refusal(paths) else paths
    except Exception:
        return None


def main():
    try:
        data = json.load(sys.stdin)
    except Exception:
        return
    tool = data.get('tool_name') or ''
    ti = data.get('tool_input') or {}
    cwd = data.get('cwd') or os.getcwd()
    if tool in ('Write', 'Edit', 'NotebookEdit'):
        judge_write(tool, ti, cwd)
    elif tool in ('Bash', 'PowerShell'):
        judge_shell(ti.get('command') or '', cwd, tool == 'PowerShell')
    finish()


if __name__ == '__main__':
    try:
        main()
    except SystemExit:
        raise
    except Exception:
        pass
