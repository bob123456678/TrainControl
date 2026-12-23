# -*- coding: utf-8 -*-
"""Compares what tests checked, assertion by assertion: recordings made by docs/tools/record.sh.

    py -3 docs/tools/recordings.py compare <base>... <new> [--class CLASS ...] [--notes FILE] [--whole] [--all]
    py -3 docs/tools/recordings.py varies <base>...
    py -3 docs/tools/recordings.py show <folder> <class> [<claim>]

Each argument is a folder of .rec files.  compare takes the classes recorded in <new> (or those named with --class, or
every class with --whole) and says of each claim, a test method with its row:

    same         the same assertions in the same order, with the same values and messages
    varies       the baselines themselves differ here; the new record stays inside what they show, compared as a set:
                 every assertion all of them ran is there, nothing of a new form, and no other count where they agree
    count        the same assertions, some more or less often (a loop's rows, or one of two alike dropped)
    order        the same assertions in another order
    message      only messages differ
    guard lost   the assertions are the same, but a raw check (`if (..) throw new AssertionError`, `fail`) the claim
                 used to pass is no longer passed
    differs      anything else: the first difference, what is gone and what is new
    missing, new claims of only one side; two with the same record are paired as "moved?" in the form --notes takes

(setup), (each), (between) and (teardown) stand for what ran around the claims.  Line numbers, helpers and the class a
method is declared in are not recorded, so moving code is no difference.

A record shows the values an assertion was given, not how they were found: assertTrue(a) in place of assertTrue(b) looks
the same where both are true and the message is.  So keep the messages, and run the claim's MUTATION where what it reads
changed.

--notes FILE, one a line, # for comments:
    core.testA.testOne = core.testB.testRows["one"]        the old claim is this new one now; "a + b" joins several,
    core.testA.testOne + core.testA.testTwo = ...          on either side
    core.testA.(setup) : why the difference is meant       listed as "accepted" with the reason, no longer counted

Exit status 0 when every claim is same, varies or accepted; 1 otherwise.
"""
import collections
import glob
import os
import re
import sys

for s in (sys.stdout, sys.stderr):
    s.reconfigure(encoding="utf-8", errors="replace")

GOOD = ("same", "varies", "accepted")
KINDS = ("same", "varies", "accepted", "count", "order", "message", "guard lost", "differs", "missing", "new")

Claim = collections.namedtuple("Claim", "status why seq guards")


def load(folder, classes=None):
    """{class: {claim: Claim}}, and the files that hold no whole recording."""
    found = collections.defaultdict(dict)
    broken = []
    files = sorted(glob.glob(os.path.join(folder, "*.rec")), key=os.path.getmtime)

    if not files:
        sys.exit("no recording (*.rec) in " + folder)

    for path in files:
        name = os.path.basename(path)[:-4]

        if classes is not None and re.sub(r"-\d+$", "", name) not in classes:
            continue

        texts, ended, here = {}, False, collections.defaultdict(dict)

        with open(path, encoding="utf-8", errors="replace", newline="\n") as f:
            for line in f:
                p = line.rstrip("\n").split("\t")

                if p[0] == "D" and len(p) == 3:
                    texts[p[1]] = p[2]
                elif p[0] == "T" and len(p) == 7:
                    seq = [(texts[i.split("*")[0]], int((i + "*1").split("*")[1])) for i in p[5].split()]
                    claim = Claim(p[3], p[4], seq, frozenset(texts[i] for i in p[6].split()))
                    key, n = p[2], 1

                    while key in here[p[1]]:
                        n += 1
                        key = "%s #%d" % (p[2], n)

                    if not (key.startswith("(") and not seq and not claim.guards and claim.status == "PASS"):
                        here[p[1]][key] = claim
                elif p[0] == "X":
                    broken.append("%s: the recorder failed on %s" % (name, p[1:]))
                elif p[0] == "E":
                    ended = True

        if not ended:
            broken.append(name + ": the recording stops before the run's end")

        for cls, claims in here.items():
            found[cls].update(claims)

    return found, broken


def shape(text):
    return re.sub(r"\d+", "#", re.sub(r", [0-9a-f]{10}$", "", text))


def without_message(text):
    return re.sub(r'  says=.*', "", text, flags=re.S)


def counts(c):
    n = collections.Counter()

    for text, times in c.seq:
        n[text] += times

    return n


def first_seen(c):
    return list(dict.fromkeys(t for t, _ in c.seq))


def short(text, n=330):
    return text if len(text) <= n else text[:n] + "..."


def listed(what, texts):
    return ["%s: %s" % (what, short(t)) for t in texts[:4]] + (["%s: and %d more" % (what, len(texts) - 4)] if len(texts) > 4 else [])


def against(old, new):
    """(kind, detail lines) of a claim whose baselines agree."""
    lost = sorted(old.guards - new.guards)

    if old.status != new.status or (old.why != new.why and old.status != "PASS"):
        return "differs", ["was %s %s" % (old.status, short(old.why)), "now %s %s" % (new.status, short(new.why))]

    if old.seq == new.seq:
        return ("guard lost", listed("guard lost", lost)) if lost else ("same", [])

    a, b = counts(old), counts(new)
    more = listed("guard lost", lost)

    if a == b:
        kind = "order"
    elif set(a) == set(b):
        return "count", ["%d times, was %d: %s" % (b[t], a[t], short(t)) for t in a if a[t] != b[t]][:4] + more
    else:
        kind = "differs"

    if [(without_message(t), n) for t, n in old.seq] == [(without_message(t), n) for t, n in new.seq]:
        kind = "message"

    i = 0

    while i < min(len(old.seq), len(new.seq)) and old.seq[i] == new.seq[i]:
        i += 1

    say = lambda s: "%s%s" % (short(s[i][0], 900), " (%d times)" % s[i][1] if s[i][1] > 1 else "") if i < len(s) else "(nothing more)"

    detail = ["first at step %d of %d, now %d" % (i + 1, len(old.seq), len(new.seq)), "was: " + say(old.seq), "now: " + say(new.seq)]

    if kind == "differs":
        detail += listed("gone", [t for t in first_seen(old) if t not in b]) + listed("added", [t for t in first_seen(new) if t not in a])

    return kind, detail + more


def within(olds, new):
    """(kind, detail lines) of a claim whose baselines differ from each other."""
    if new.status not in [o.status for o in olds]:
        return "differs", ["was %s, now %s %s" % (" or ".join(sorted({o.status for o in olds})), new.status, short(new.why))]

    each = [counts(o) for o in olds]
    now = counts(new)
    always = [t for t in first_seen(olds[0]) if all(t in e for e in each)]
    forms = {shape(t) for e in each for t in e}

    gone = [t for t in always if t not in now]
    added = [t for t in first_seen(new) if shape(t) not in forms]
    other = [t for t in always if t in now and len({e[t] for e in each}) == 1 and now[t] != each[0][t]]
    lost = sorted(frozenset.intersection(*[o.guards for o in olds]) - new.guards)

    if gone or added:
        return "differs", ["(the baselines differ too; compared as a set)"] + listed("gone", gone) + listed("added", added) + listed("guard lost", lost)

    if other:
        return "count", ["(the baselines differ elsewhere)"] + ["%d times, was %d: %s" % (now[t], each[0][t], short(t)) for t in other[:4]]

    if lost:
        return "guard lost", listed("guard lost", lost)

    ranges = ["%d to %d assertions in the baselines, %d now" % (min(sum(e.values()) for e in each), max(sum(e.values()) for e in each), sum(now.values()))]

    return "varies", ranges


def joined(claims):
    """Several claims as one: a table of cases took the place of single claims, or the other way round."""
    bad = [c for c in claims if c.status != "PASS"]
    seq = []

    for c in claims:
        for t, n in c.seq:
            if seq and seq[-1][0] == t:
                seq[-1] = (t, seq[-1][1] + n)
            else:
                seq.append((t, n))

    return Claim(bad[0].status if bad else "PASS", bad[0].why if bad else "", seq, frozenset().union(*[c.guards for c in claims]))


def read_notes(path):
    moves, accepted = [], {}

    for line in open(path, encoding="utf-8-sig") if path else []:
        line = line.strip()

        if not line or line.startswith("#"):
            continue

        if " = " in line:
            moves.append([side.strip().split(" + ") for side in line.split(" = ", 1)])
        elif " : " in line:
            name, why = line.split(" : ", 1)
            accepted[name.strip()] = why.strip()
        else:
            sys.exit("not a line for --notes: " + line)

    return moves, accepted


def flat(run):
    return {"%s.%s" % (cls, key): c for cls, claims in run.items() for key, c in claims.items()}


def class_of(name):
    return re.match(r"(?:[a-z][\w]*\.)*\w+(?=\.)", name).group(0)


def judge(bases, new, moves=()):
    """[(old name, new name, kind, detail)] over {name: Claim} dictionaries."""
    result = []
    new = dict(new)
    bases = [dict(b) for b in bases]

    for old_names, new_names in moves:
        wrong = [n for n in old_names if not any(n in b for b in bases)] + [n for n in new_names if n not in new]

        if wrong:
            result.append((" + ".join(old_names), " + ".join(new_names), "missing", ["no such claim: " + n for n in wrong]))
            continue

        after = joined([new.pop(n) for n in new_names])
        before = [joined([b[n] for n in old_names]) for b in bases if all(n in b for n in old_names)]

        for b in bases:
            for n in old_names:
                b.pop(n, None)

        result.append((" + ".join(old_names), " + ".join(new_names)) + verdict(before, after))

    for name in sorted(set().union(*bases)):
        olds = [b[name] for b in bases if name in b]

        if name in new:
            result.append((name, name) + verdict(olds, new.pop(name)))
        elif len(olds) < len(bases):
            result.append((name, "", "varies", ["not in every baseline either"]))
        else:
            result.append((name, "", "missing", ["%d assertions were checked" % sum(n for _, n in olds[0].seq)]))

    for name in sorted(new):
        result.append(("", name, "new", ["%d assertions" % sum(n for _, n in new[name].seq)]))

    return result


def verdict(olds, now):
    # A baseline that failed by chance stops early and must excuse nothing
    olds = [o for o in olds if o.status == "PASS"] or olds

    if all((o.status, o.why, o.seq, o.guards) == (olds[0].status, olds[0].why, olds[0].seq, olds[0].guards) for o in olds):
        return against(olds[0], now)

    return within(olds, now)


def compare(folders, classes, notes, whole, all_claims):
    moves, accepted = read_notes(notes)
    new, broken = load(folders[-1], classes)
    wanted = set(classes or new) | {class_of(n) for m in moves for n in m[0]}
    bases = []

    for f in folders[:-1]:
        run, b = load(f, None if whole else wanted)
        broken += ["baseline %s: %s" % (os.path.basename(f.rstrip("/\\")), x) for x in b]
        bases.append(flat(run))

    new = flat(new)
    rows = judge(bases, new, moves)
    used, by_class, total = set(), collections.defaultdict(list), collections.Counter()

    # A claim gone and a claim come with one and the same record: most likely a rename
    gone = [r for r in rows if r[2] == "missing" and r[0] in bases[0] and bases[0][r[0]].seq]
    come = [r for r in rows if r[2] == "new"]
    pairs = []

    for g in gone:
        for c in come:
            if new[c[1]].seq == bases[0][g[0]].seq and new[c[1]].status == bases[0][g[0]].status:
                pairs.append("%s = %s" % (g[0], c[1]))
                come.remove(c)
                break

    for old, now, kind, detail in rows:
        name = old or now

        if kind not in GOOD and name in accepted:
            used.add(name)
            detail = ["meant: " + accepted[name], "(%s) " % kind + (detail or [""])[0]]
            kind = "accepted"

        total[kind] += 1
        by_class[class_of(name)].append((name if old == now or not old or not now else "%s = %s" % (old, now), kind, detail))

    for cls in sorted(by_class):
        n = collections.Counter(k for _, k, _ in by_class[cls])
        print("%s: %s" % (cls, ", ".join("%d %s" % (n[k], k) for k in KINDS if n[k])))

        for name, kind, detail in by_class[cls]:
            if kind != "same" or all_claims:
                print("  %-10s %s" % (kind, name[len(cls) + 1:]))

                for d in detail:
                    print("             " + d)

    if pairs:
        print("\nmoved?  The same record under another name; for --notes, once checked:")
        print("\n".join(pairs))

    for name in sorted(set(accepted) - used):
        print("accepted in the notes, but no difference there: " + name)

    for b in broken:
        print("*** NOT WHOLE: " + b)

    print("\nTotal claims: %d in %d classes: %s" % (sum(total.values()), len(by_class), ", ".join("%d %s" % (total[k], k) for k in KINDS if total[k])))

    return 1 if broken or any(total[k] for k in KINDS if k not in GOOD) else 0


def varies(folders):
    runs, broken = [], []

    for f in folders:
        run, b = load(f)
        runs.append(run)
        broken += ["%s: %s" % (f, x) for x in b]
        print("%s: %d classes, %d claims, %d assertions, %s" % (f, len(run), sum(not k.startswith("(") for c in run.values() for k in c),
            sum(n for c in run.values() for x in c.values() for _, n in x.seq),
            ", ".join("%d %s" % (n, s) for s, n in sorted(collections.Counter(x.status for c in run.values() for k, x in c.items() if not k.startswith("(")).items()))))

    first = flat(runs[0])
    total = collections.Counter()

    for f in runs[1:]:
        for old, now, kind, detail in judge([first], flat(f)):
            total[kind] += 1

            if kind != "same":
                print("%-10s %s" % (kind, old or now))
                print("             " + (detail or [""])[0])

    for b in broken:
        print("*** NOT WHOLE: " + b)

    print("\nTotal claims: " + ", ".join("%d %s" % (total[k], k) for k in KINDS if total[k]))

    return 0


def show(folder, cls, claim=None):
    for key, c in load(folder, {cls})[0][cls].items():
        if claim is None or key.startswith(claim):
            print("%s  %s %s" % (key, c.status, c.why))

            for t, n in c.seq:
                print("    %s%s" % ("%d x " % n if n > 1 else "", short(t, 100000 if claim else 200)))

            for t in sorted(c.guards):
                print("    guard: " + short(t, 200))

    return 0


def main(args):
    if len(args) < 2 or args[0] not in ("compare", "varies", "show"):
        sys.exit(__doc__)

    folders, classes, notes, flags, i = [], [], None, set(), 1

    while i < len(args):
        if args[i] == "--class":
            while i + 1 < len(args) and not args[i + 1].startswith("--"):
                i += 1
                classes.append(args[i])
        elif args[i] == "--notes":
            i += 1
            notes = args[i]
        elif args[i] in ("--whole", "--all"):
            flags.add(args[i])
        elif args[i].startswith("--"):
            sys.exit("unknown: " + args[i])
        else:
            folders.append(args[i])

        i += 1

    if args[0] == "show":
        return show(*folders)

    if len(folders) < 2:
        sys.exit("name a baseline and a new recording")

    if args[0] == "varies":
        return varies(folders)

    return compare(folders, set(classes) or None, notes, "--whole" in flags, "--all" in flags)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
