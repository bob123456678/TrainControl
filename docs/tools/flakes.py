# Usage: python docs/tools/flakes.py [flakes.tsv]
#        python docs/tools/flakes.py --add <battery output> [--commit <id>] [--to flakes.tsv]
#        python docs/tools/flakes.py --selftest
#
# Adds up battery.sh's rerun log per class: how often it failed and then passed alone (flaky), how often it failed
# both times, when it last did, and its last first failure.  Most often first.
# --add files the "failed, then passed alone" classes of a saved battery output, dated by the file, at --commit (by
# default the commit HEAD's history had then), each unless the log has that class and first failure on that date or
# commit already.  battery.sh files its own flakes as it ends.
import collections, datetime, os, subprocess, sys, tempfile


def read(path):
    rows = [line.rstrip('\r\n').split('\t') for line in open(path, encoding='utf-8')]
    # The battery writes no header, so a log it started has none; the tracked one has
    if rows and rows[0][0].strip().lower() == 'date':
        rows = rows[1:]
    return [r + [''] * (5 - len(r)) for r in rows if r and r[0]]


def summary(path):
    by = collections.OrderedDict()

    for date, commit, cls, outcome, first in read(path):
        seen = by.setdefault(cls, {'flaky': 0, 'failed-twice': 0, 'last': '', 'said': ''})
        seen[outcome] = seen.get(outcome, 0) + 1
        seen['last'], seen['said'] = date + ' ' + commit, first

    for cls, seen in sorted(by.items(), key=lambda kv: -(kv[1]['flaky'] + kv[1]['failed-twice'])):
        print('%-70s flaky %d  failed twice %d  last %s' % (cls, seen['flaky'], seen['failed-twice'], seen['last']))
        print('    ' + seen['said'][:160])

    if not by:
        print('no reruns logged in ' + path)


def add(output, to, commit=None):
    date = datetime.date.fromtimestamp(os.path.getmtime(output)).isoformat()
    if not commit:
        commit = subprocess.run(['git', 'log', '-1', '--format=%h', '--before=@%d' % os.path.getmtime(output)],
                                stdout=subprocess.PIPE, text=True).stdout.strip() or '?'
    firsts, inside = [], False
    for line in open(output, encoding='utf-8', errors='replace'):
        line = line.rstrip('\r\n')
        if line.startswith('classes that failed, then passed alone'):
            inside = True
        elif inside and line.endswith(' (passed on its rerun)'):
            firsts.append(line.strip()[:-len(' (passed on its rerun)')])
        elif inside and line.strip() and firsts:
            break
    have = read(to) if os.path.exists(to) else []
    nl = '\r\n' if os.path.exists(to) and b'\r\n' in open(to, 'rb').read() else '\n'
    added = 0
    for first in firsts:
        cls = first.split(':')[0]
        if any(r[2] == cls and r[4].startswith(first) and (r[0] == date or r[1] == commit) for r in have):
            print('already there: ' + cls)
            continue
        with open(to, 'a', encoding='utf-8', newline='') as f:
            f.write('\t'.join([date, commit, cls, 'flaky', first]) + nl)
        have.append([date, commit, cls, 'flaky', first])
        added += 1
        print('added: %s %s %s' % (date, commit, cls))
    print('%d of %d flakes added to %s' % (added, len(firsts), to))


def selftest():
    d = tempfile.mkdtemp(prefix='flakes-selftest-')
    out, log = os.path.join(d, 'battery.out'), os.path.join(d, 'flakes.tsv')
    with open(out, 'w') as f:
        f.write('classes green: 9\n\nclasses that failed, then passed alone (flaky, in x): 2\n\n'
                '  ui.testA: Total tests run: 3, Failures: 1, Skips: 0 (testOne) (passed on its rerun)\n'
                '  ui.testB: Total tests run: 2, Failures: 1, Skips: 0 (testTwo) (passed on its rerun)\n\nThese ...\n')
    with open(log, 'w') as f:
        f.write('date\tcommit\tclass\toutcome\tfirst failure\n')
    add(out, log, 'abc123')
    add(out, log, 'abc123')
    rows = read(log)
    assert [r[2] for r in rows] == ['ui.testA', 'ui.testB'], rows
    assert rows[0][1] == 'abc123' and rows[0][3] == 'flaky' and rows[0][4].endswith('(testOne)'), rows[0]
    os.remove(out), os.remove(log), os.rmdir(d)
    print('flakes.py selftest: PASS (two flakes filed once, the second --add added none)')


if __name__ == '__main__':
    args = sys.argv[1:]
    if args == ['--selftest']:
        selftest()
    elif args[:1] == ['--add'] and len(args) >= 2:
        opts = dict(zip(args[2::2], args[3::2]))
        add(args[1], opts.get('--to', 'docs/tools/flakes.tsv'), opts.get('--commit'))
    else:
        summary(args[0] if args else 'docs/tools/flakes.tsv')
