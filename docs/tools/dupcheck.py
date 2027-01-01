"""Merge check: which copy groups a branch's diff touches, and whether it touched every copy.

Usage: py -3 docs/tools/dupcheck.py <worktree> <base>
Runs test/support/CopyScan.java over <worktree>'s src/ and reads `git diff <base>..HEAD` there.  For each group with a
copy on a changed line it prints how many of its copies the diff touched:
  PARTIAL  some copies changed and not the others: the rule may now say two things
  NEW      every copy sits on added lines: the branch wrote a new copy
  ALL      every copy changed together
Exit code 1 when anything is PARTIAL or NEW.
"""
import os, re, subprocess, sys

from codesize import copy_scan

wt, base = sys.argv[1], sys.argv[2]
tools = os.path.dirname(os.path.abspath(__file__))
groups = re.findall(r'\((\d+)\)", // (.+)', copy_scan(os.path.join(tools, '..', '..'), [os.path.abspath(wt) + '/src'])[0])

diff = subprocess.run(['git', '-C', wt, 'diff', '-U0', base + '..HEAD', '--', 'src'], capture_output=True,
                      text=True, encoding='utf-8', errors='replace', stdin=subprocess.DEVNULL).stdout
changed, added, path = {}, {}, None
for line in diff.splitlines():
    if line.startswith('+++ '):
        path = line.split('/')[-1] if line.startswith('+++ b/') else None  # CopyScan names a file without its folder
    m = re.match(r'@@ -\d+(?:,(\d+))? \+(\d+)(?:,(\d+))? @@', line)
    if m and path:
        old_n = int(m.group(1)) if m.group(1) is not None else 1
        start, n = int(m.group(2)), int(m.group(3)) if m.group(3) is not None else 1
        lines = set(range(start, start + max(n, 1)))
        changed.setdefault(path, set()).update(lines)
        if old_n == 0:
            added.setdefault(path, set()).update(range(start, start + n))

flagged = 0
for tokens, places in groups:
    members = re.findall(r'(\S+):(\d+)-(\d+)', places)
    touched, fresh = 0, 0
    for name, first, last in members:
        span = set(range(int(first), int(last) + 1))
        if span & changed.get(name, set()):
            touched += 1
        if span <= added.get(name, set()):
            fresh += 1
    if not touched:
        continue
    kind = 'NEW' if fresh == len(members) else 'ALL' if touched == len(members) else 'PARTIAL'
    flagged += kind != 'ALL'
    print(f"{kind:7s} {touched}/{len(members)} copies, {tokens} tokens: " +
          '; '.join(f"{name}:{first}-{last}" for name, first, last in members[:6]))

print(f"{flagged} group(s) to look at" if flagged else "no copy group was changed in part or written new")
sys.exit(1 if flagged else 0)
