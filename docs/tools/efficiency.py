#!/usr/bin/env python3
"""A release's token spend against the bugs, features and lines it delivered: one row of docs/reviews/efficiency.md.

    py -3 docs/tools/efficiency.py <release> [--from <tag or date>] [--to <tag or date>] [--append]
    py -3 docs/tools/efficiency.py --selftest

<release> is a version such as 3.1.3.  The window runs from the previous release's tag to this release's tag, or to
now while it is untagged; a date (YYYY-MM-DD, or ISO with a time) is read as UTC.  Prints the ledger row, then the
detail; --append writes the row into the ledger, replacing that release's row if it has one.  docs/reviews/efficiency.md
says what each column means and how it is measured.

Tokens come from the local Claude Code transcripts (~/.claude/projects/*/<session>.jsonl and
*/<session>/subagents/*.jsonl), read only, by lineage: a session counts whole when most of its turns in the window ran
in the checkout or a builder worktree (a scratchpad/w-* folder; --root adds a folder), and an agent counts when its
session counts or its brief names one of those, or a file in the scratch folder holding them (any folder a
scratchpad/w-* worktree seen in the transcripts sits in).  Nothing depends on which worktrees still exist.  Each
message id counts once, at its first timestamp, inside the window.

Work: the OB and FR ids that first-parent merges on dev name in their subject, and the ids leading the subject of any
other commit between the two code refs ("FR-269, FR-270: ..."), plus fixed tracker receipts whose `became` (else
`what`) names a commit between them, or whose `what` names the release; an id an earlier ledger row counted is skipped.  An item is tooling when the commits naming it (Tracker and
Markdown-only commits aside; else the merges naming it) touch nothing under src/, or when its tracker title starts with "Tests:" or "Test:" (a
test-only item whose commits trimmed a line of src/ to meet a guard).  Lines: codesize.py's figures at both
refs and git's added and removed .java lines.  A release tag on master is a release-tree commit; its second parent is
the dev commit it was cut from, and that is the code ref.
"""
import argparse
import glob
import json
import os
import re
import shutil
import sqlite3
import subprocess
import sys
import tempfile
from datetime import datetime, timezone

HERE = os.path.dirname(os.path.abspath(__file__))
LEDGER = "docs/reviews/efficiency.md"
TRACKER = "docs/manual-tests/triage.db"
ITEM = re.compile(r"\b(OB|FR)-(\d+)\b")
TESTS_ITEM = re.compile(r"tests?:", re.I)
TAG = re.compile(r"^v(\d+)_(\d+)_(\d+)[a-z]?$")  # a re-cut release may carry a letter: v3_1_6a
WORKTREE = re.compile(r"[\\/]scratchpad[\\/]+w-[^\\/\"]+", re.I)
SCRATCH = re.compile(r"((?:[a-z]:)?[\\/][^\"*?<>|\s]*?[\\/]scratchpad)[\\/]+w-", re.I)


def git(*args):
    return subprocess.run(("git",) + args, stdout=subprocess.PIPE, check=True).stdout.decode("utf-8", "replace").strip()


def parse_time(text):
    text = text.strip().replace("Z", "+00:00")
    t = datetime.fromisoformat(text if "T" in text or " " in text else text + "T00:00:00+00:00")
    return t.astimezone(timezone.utc) if t.tzinfo else t.replace(tzinfo=timezone.utc)


def norm(path):
    return os.path.normcase(os.path.normpath(path))


def ours(cwd, roots):
    """A working folder inside a root or a builder worktree."""
    c = norm(cwd)
    return bool(WORKTREE.search(c)) or any(c == r or c.startswith(r.rstrip(os.sep) + os.sep) for r in roots)


def turns_of(path, roots, scratch):
    """The transcript's first prompt, then each assistant turn: (id, time, model, usage, TrainControl cwd?, session,
    agent, agents launched).  Adds the scratch folders holding the builder worktrees its turns ran in to scratch."""
    agent = os.path.splitext(os.path.basename(path))[0] if os.path.basename(os.path.dirname(path)) == "subagents" else None
    prompt = None

    with open(path, "rb") as f:
        for line in f:
            if b'"assistant"' not in line and (prompt is not None or b'"user"' not in line):
                continue
            try:
                d = json.loads(line)
            except ValueError:
                continue

            m = d.get("message") or {}

            if prompt is None and d.get("type") == "user":
                prompt = json.dumps(m.get("content"))
                yield prompt

            if d.get("type") != "assistant" or not m.get("usage") or m.get("model") in (None, "<synthetic>"):
                continue

            content = m.get("content") if isinstance(m.get("content"), list) else []
            launched = {c.get("id") for c in content if isinstance(c, dict) and c.get("name") in ("Agent", "Task")}

            scratch.update(norm(f) for f in SCRATCH.findall(d.get("cwd") or ""))
            yield (m.get("id") or d.get("requestId") or d.get("uuid"), parse_time(d["timestamp"]), m["model"],
                   m["usage"], ours(d.get("cwd") or "", roots), d.get("sessionId"), agent, launched)


def weighted(r):
    """A model row's tokens in input-token equivalents; cache writes the usage does not split are 5-minute ones."""
    turns, fresh, writes, reads, output, hour = r
    return fresh + 1.25 * (writes - hour) + 2 * hour + 0.1 * reads + 5 * output


def tokens(projects, roots, start, end):
    """Per model [turns, input, cache writes, cache reads, output, 1-hour writes among the writes] of the TrainControl turns in (start, end], the
    sessions and agents they came from, each session's TrainControl share, and the agents launched by sessions whose
    agent transcripts are gone."""
    roots, read, shares, scratch = [norm(r) for r in roots], [], {}, set()
    files = (glob.glob(os.path.join(projects, "*", "*.jsonl"))
             + glob.glob(os.path.join(projects, "*", "*", "subagents", "*.jsonl")))

    for path in sorted(files):
        if os.path.getmtime(path) < start.timestamp():
            continue

        found = list(turns_of(path, roots, scratch))
        prompt = os.path.normcase("".join(x for x in found if isinstance(x, str)).replace("\\\\", "\\"))
        found = [x for x in found if not isinstance(x, str)]
        agent = os.path.basename(os.path.dirname(path)) == "subagents"
        owner = os.path.basename(os.path.dirname(os.path.dirname(path)) if agent else path[:-len(".jsonl")])
        read.append((path, agent, owner, prompt, found))
        scratch.update(norm(f) for f in SCRATCH.findall(prompt))

        if not agent:
            within = {t[0]: t[4] for t in found if start < t[1] <= end}
            shares[owner] = (sum(within.values()), len(within))

    whole = {s for s, (mine, n) in shares.items() if mine * 2 > n}
    seen, spawns = {}, {}

    for path, agent, owner, prompt, found in read:
        named = any(r in prompt for r in roots) or any(f + os.sep in prompt for f in scratch)
        counted = owner in whole or (agent and named)
        lost = not agent and not os.path.isdir(os.path.join(path[:-len(".jsonl")], "subagents"))

        for t in found:
            if t[0] not in seen or (counted and not seen[t[0]][1]):
                seen[t[0]] = (t, counted, lost)

            spawns.setdefault(t[0], set()).update(t[7])

    models, sessions, agents, launched, missing = {}, set(), set(), 0, 0

    for t, counted, lost in seen.values():
        if counted and start < t[1] <= end:
            u, row = t[3], models.setdefault(t[2], [0] * 6)
            row[0] += 1
            row[1] += u.get("input_tokens") or 0
            row[2] += u.get("cache_creation_input_tokens") or 0
            row[3] += u.get("cache_read_input_tokens") or 0
            row[4] += u.get("output_tokens") or 0
            row[5] += (u.get("cache_creation") or {}).get("ephemeral_1h_input_tokens") or 0
            sessions.add(t[5])
            launched += len(spawns[t[0]])

            if t[6]:
                agents.add(t[6])
            elif lost:
                missing += len(spawns[t[0]])

    return {"models": models, "sessions": len(sessions), "agents": len(agents), "launched": launched, "missing": missing,
            "shares": sorted((v for v in shares.values() if v[0]), reverse=True)}


def release_tags():
    tags = [(tuple(int(x) for x in m.groups()), t) for t in git("tag").split() for m in [TAG.match(t)] if m]
    return sorted(tags)


def bound(text, dev, default_tag):
    """(label, UTC time, code ref) for a tag, a date or None (the default tag, or now on dev)."""
    text = text or default_tag

    if text is None:
        return "now", datetime.now(timezone.utc), dev

    if git("tag", "--list", text):
        parents = git("log", "-1", "--format=%P", text).split()
        return text, parse_time(git("log", "-1", "--format=%cI", text)), parents[1] if len(parents) > 1 else text

    t = parse_time(text)
    return text, t, git("rev-list", "-1", "--first-parent", "--before=" + t.isoformat(), dev)


def leading(subject):
    """The ids before a subject's first colon, when the subject starts with one ("FR-269, FR-270: ...")."""
    lead = subject.split(":", 1)[0]
    return ["-".join(i) for i in ITEM.findall(lead)] if ITEM.match(lead) else []


def landed(base, head, files=True):
    """{id: files} for the items landed in base..head: the files of the other commits naming the item (Tracker and
    Markdown-only commits aside), else of the merges naming it."""
    own, merged, lead = {}, {}, set()

    for row in git("log", "--first-parent", "--merges", "--format=%H %P%x00%s", base + ".." + head).splitlines():
        shas, subject = row.split("\0", 1)
        sha, first = shas.split()[:2]
        changed = set(git("diff", "--name-only", first, sha).splitlines()) if files else set()

        for kind, n in ITEM.findall(subject):
            merged.setdefault(f"{kind}-{n}", set()).update(changed)

    for chunk in git("log", "--no-merges", "--format=%x01%s", "--name-only", base + ".." + head).split("\x01")[1:]:
        subject, *changed = chunk.strip("\n").split("\n")
        changed = [c for c in changed if c]
        lead.update(leading(subject))
        notes = subject.startswith("Tracker") or all(c.endswith(".md") for c in changed)

        for kind, n in ITEM.findall("" if notes else subject):
            own.setdefault(f"{kind}-{n}", set()).update(changed)

    return {ref: own.get(ref, merged.get(ref, set())) for ref in lead | set(merged)}


def earliest_base(path, dev):
    """The code ref the ledger's earliest row starts from, or None: ids landed after it were counted in some row."""
    starts = [r.split("|")[2].strip().split(" to ")[0] for r in read_rows(path)[1] if r.count("|") > 2]
    tags = [t for v, t in release_tags() if t in starts]
    return bound(tags[0], dev, None)[2] if tags else None


def kind(files):
    return "product" if any(f.startswith("src/") for f in files) else "tooling"


def work(release, base, head, since):
    span = lambda a, b: set(git("rev-list", a + ".." + b).split())
    inside, before = span(base, head), span(since, base) if since else set()
    earlier = set(landed(since, base, False)) if since and since != base else set()
    named, titles, open_items = re.compile(r"\bfor v?" + re.escape(release) + r"\b", re.I), {}, []
    receipts, fixes = [], {}

    if os.path.exists(TRACKER):
        db = sqlite3.connect("file:" + TRACKER + "?mode=ro", uri=True)
        titles = dict(db.execute("select ref, title from issue"))

        receipts = db.execute("select ref, what, state, became from receipt").fetchall()

    for ref, what, state, became in receipts:
        if (state or "").startswith("fixed"):
            for text in (became, what):
                shas = {c for h in re.findall(r"\b[0-9a-f]{7,40}\b", text or "") for c in inside | before if c.startswith(h)}

                if shas:
                    break

            if shas & before:
                earlier.add(ref)
            elif shas:
                fixes[ref] = shas

    items = {k: kind(v) for k, v in landed(base, head).items() if k not in earlier}

    for ref, shas in fixes.items():
        if ref not in items and ref not in earlier:
            items[ref] = kind([f for c in shas for f in git("diff", "--name-only", c + "^1", c).splitlines()])

    for ref, what, state, became in receipts:
        if ref not in items and ref not in earlier and named.search(what or ""):
            if (state or "").startswith("fixed"):
                items[ref] = "tooling" if "tooling" in what.lower() else "product"
            elif state != "declined":
                open_items.append(ref)

    for ref in items:
        if items[ref] == "product" and TESTS_ITEM.match(titles.get(ref, "")):
            items[ref] = "tooling"

    pick = lambda prefix, kind: sorted((k for k, v in items.items() if k.startswith(prefix) and v == kind),
                                       key=lambda k: int(k[3:]))
    return {"bugs": pick("OB", "product"), "features": pick("FR", "product"),
            "tooling": pick("OB", "tooling") + pick("FR", "tooling"),
            "open": sorted(open_items), "skipped": sorted(earlier & set(landed(base, head, False))), "titles": titles}


def lines(base, head):
    sys.path.insert(0, HERE)
    import codesize

    a, b = codesize.measure(base, 0)["areas"], codesize.measure(head, 0)["areas"]
    out = {area: {k: b[area][k] - a[area][k] for k in ("lines", "code", "comment", "blank")} for area in ("src", "test")}

    for row in git("diff", "--numstat", "-M", base, head, "--", "src", "test").splitlines():
        added, removed, path = row.split("\t", 2)

        if path.endswith((".java", ".java}")) and added != "-" and path.split("/")[0] in out:
            area = out[path.split("/")[0]]
            area["added"] = area.get("added", 0) + int(added)
            area["removed"] = area.get("removed", 0) + int(removed)

    return out


def big(n):
    for size, unit in ((1e9, "B"), (1e6, "M"), (1e3, "k")):
        if abs(n) >= size:
            return f"{n / size:.1f}{unit}"
    return str(round(n))


def row(label, window, tok, w, ln):
    total = sum(sum(r[1:5]) for r in tok["models"].values())
    cost = sum(weighted(r) for r in tok["models"].values())
    output = sum(r[4] for r in tok["models"].values())
    turns = sum(r[0] for r in tok["models"].values())
    src_changed = ln["src"].get("added", 0) + ln["src"].get("removed", 0)
    per = lambda n: f"{big(cost / n)} / {big(output / n)}" if n else "-"
    churn = lambda a: f"+{a.get('added', 0):,} / -{a.get('removed', 0):,}"

    return (f"| {label} | {window} | {tok['sessions']} / {tok['agents']} | {turns:,} | {big(total)} | {big(output)} | {big(cost)} "
            f"| {len(w['bugs'])} | {len(w['features'])} | {len(w['tooling'])} | {churn(ln['src'])} | {churn(ln['test'])} "
            f"| {per(len(w['bugs']))} | {per(len(w['features']))} | {per(src_changed / 100)} |")


def read_rows(path):
    """(every line of the ledger, its table rows)."""
    with open(path, encoding="utf-8") as f:
        rows = f.read().split("\n")

    return rows, [r for r in rows if r.startswith("| ") and not r.startswith("| Release |")]


def append(text, release, path=LEDGER):
    rows = read_rows(path)[0]
    mine = [i for i, r in enumerate(rows) if r.startswith(f"| {release} ")]
    version = lambda v: tuple(int(x) for x in v.split("."))
    later = [i for i, r in enumerate(rows) for m in [re.match(r"\| (\d+(?:\.\d+)+)", r)] if m and version(m[1]) > version(release)]

    if mine:
        rows[mine[0]] = text
    elif later:
        rows.insert(later[0], text)
    else:
        rows.insert(max(i for i, r in enumerate(rows) if r.startswith("|")) + 1, text)

    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(rows))


def detail(start, end, base, head, tok, w, ln):
    print(f"\nwindow (UTC): {start:%Y-%m-%d %H:%M} to {end:%Y-%m-%d %H:%M}; code {base[:9]}..{head[:9]}")
    print(f"\n{'model':<22}{'turns':>9}{'input':>12}{'cache writes':>15}{'cache reads':>15}{'output':>12}{'1h writes':>12}")

    for model, r in sorted(tok["models"].items()):
        print(f"{model:<22}" + "".join(f"{v:>{n},}" for v, n in zip(r, (9, 12, 15, 15, 12, 12))))

    print(f"\nsessions {tok['sessions']}, agent transcripts {tok['agents']}; agents launched {tok['launched']:,}, "
          f"{tok['missing']:,} of them from sessions whose agent transcripts are gone")
    print("sessions with TrainControl turns in the window (TrainControl / all; counted whole above half): "
          + (", ".join(f"{mine:,}/{n:,}" for mine, n in tok["shares"]) or "none"))

    names = {"open": "receipted for the release, not counted (open, or folded into another item)",
             "skipped": "landed again, counted in an earlier row"}

    for name in ("bugs", "features", "tooling", "open", "skipped"):
        print(f"\n{names.get(name, name)} ({len(w[name])}):" + ("" if w[name] else " none"))

        for ref in w[name]:
            print(f"  {ref}  {(w['titles'].get(ref) or '')[:90]}")

    for area in ("src", "test"):
        a = ln[area]
        print(f"\n{area}: lines {a['lines']:+,} (code {a['code']:+,}, comment {a['comment']:+,}, blank {a['blank']:+,}); "
              f"java lines added {a.get('added', 0):,}, removed {a.get('removed', 0):,}")


def selftest():
    # Not under TC_SCRATCH or any scratchpad/w-* folder: the token counts would take the test's folders for worktrees
    home = next(d for d in (tempfile.gettempdir(), os.path.expanduser("~"), "/") if not WORKTREE.search(norm(d) + os.sep))
    work_dir = tempfile.mkdtemp(prefix="efficiency-selftest-", dir=home)
    here = os.getcwd()

    try:
        selftest_tokens(work_dir)
        selftest_work(work_dir)
    finally:
        os.chdir(here)
        shutil.rmtree(work_dir, ignore_errors=True)

    print("selftest ok")


def selftest_tokens(work_dir):
    repo, elsewhere = os.path.join(work_dir, "repo"), os.path.join(work_dir, "other")
    tree, sub = os.path.join(work_dir, "scratchpad", "w-x"), os.path.join(repo, "docs")
    spawn = lambda *ids: [{"type": "tool_use", "name": "Agent", "id": i} for i in ids]

    def line(mid, ts, cwd, model="m-a", u=(1, 10, 100, 1000), session="s1", kind="assistant", content=None, hour=0):
        usage = dict(zip(("input_tokens", "cache_creation_input_tokens", "cache_read_input_tokens", "output_tokens"), u))

        if hour:
            usage["cache_creation"] = {"ephemeral_5m_input_tokens": u[1] - hour, "ephemeral_1h_input_tokens": hour}

        return json.dumps({"type": kind, "timestamp": ts, "cwd": cwd, "sessionId": session,
                           "message": {"id": mid, "model": model, "usage": usage, "content": content}})

    brief = lambda where: json.dumps({"type": "user", "message": {"content": f"Read {where.replace(os.sep, '/')}/brief.md"}})
    files = {
        ("p1", "s1.jsonl"): [line("a", "2026-01-02T00:00:00Z", repo, content=spawn("t1")),
                             line("a", "2026-01-02T00:00:00Z", repo, content=spawn("t4")),
                             line("b", "2026-01-02T01:00:00Z", elsewhere), line("c", "2026-01-01T00:00:00Z", repo),
                             line("d", "2026-01-03T00:00:01Z", repo), line("e", "2026-01-02T02:00:00Z", sub, "m-b", hour=4),
                             line("f", "2026-01-02T03:00:00Z", repo, "<synthetic>"),
                             line("i", "2026-01-02T20:00:00-05:00", repo),
                             line("g", "2026-01-02T03:00:00Z", repo, kind="user"), "not json"],
        ("p2", "s2.jsonl"): [line("a", "2026-01-02T00:00:00Z", repo, session="s2"),
                             line("h", "2026-01-03T00:00:00Z", tree, session="s2", content=spawn("t2", "t3"))],
        ("p2", "s3.jsonl"): [line("k1", "2026-01-02T00:00:00Z", repo, session="s3"),
                             line("k2", "2026-01-02T01:00:00Z", elsewhere, session="s3"),
                             line("k3", "2026-01-02T02:00:00Z", elsewhere, session="s3")],
        ("p1", "s1", "subagents", "agent-x.jsonl"): [line("x1", "2026-01-02T04:00:00Z", elsewhere)],
        ("p2", "s3", "subagents", "agent-y.jsonl"): [line("y1", "2026-01-02T04:00:00Z", repo, session="s3")],
        ("p2", "s3", "subagents", "agent-q.jsonl"): [brief(os.path.dirname(tree)),
                                                     line("q1", "2026-01-02T08:00:00Z", elsewhere, "m-b", session="s3")],
        ("p2", "s3", "subagents", "agent-v.jsonl"): [brief(os.path.join(work_dir, "two", "scratchpad", "w-y")),
                                                     line("v1", "2026-01-02T09:00:00Z", elsewhere, "m-b", session="s3")],
        ("p2", "s3", "subagents", "agent-z.jsonl"): [brief(repo),
                                                     line("z1", "2026-01-02T07:00:00Z", elsewhere, "m-b", session="s3")],
    }

    for parts, rows in files.items():
        path = os.path.join(work_dir, "projects", *parts)
        os.makedirs(os.path.dirname(path), exist_ok=True)

        with open(path, "w", encoding="utf-8") as f:
            f.write("\n".join(rows) + "\n")

    assert parse_time("2026-01-02T20:00:00-05:00").hour == 1 and parse_time("2026-01-02").hour == 0
    projects = os.path.join(work_dir, "projects")
    got = tokens(projects, [repo], parse_time("2026-01-01"), parse_time("2026-01-03"))

    # s1 counts whole (b too, though run elsewhere): a once though written three times, its launches t1 and t4 on two of
    # its lines; c on the open start and d and i (01-03 01:00 UTC) after are out, h on the closed end is in; f
    # synthetic, g a user line.  s2 counts by its worktree turn and keeps no agent transcripts (t2, t3 missing).  s3
    # is mostly elsewhere: k1 and its agent y out, though run in the checkout; z in by its brief naming the checkout, v
    # by its brief naming a worktree, q by its brief naming a file in the scratch folder s2's worktree turn ran in; x
    # in by its session.
    assert got["models"] == {"m-a": [4, 4, 40, 400, 4000, 0], "m-b": [4, 4, 40, 400, 4000, 4]}, got["models"]
    # 4 + 1.25 * 40 (or * 36 + 2 * 4) + 0.1 * 400 + 5 * 4000
    assert [weighted(got["models"][m]) for m in ("m-a", "m-b")] == [20094, 20097]
    none = {"bugs": ["OB-1"] * 2, "features": [], "tooling": []}
    cells = [c.strip() for c in row("9.9.9", "w", got, none, {"src": {}, "test": {}}).split("|")[1:-1]]
    assert cells[4:7] == ["8.9k", "8.0k", "40.2k"] and cells[-3] == "20.1k / 4.0k", cells
    assert (got["sessions"], got["agents"], got["launched"], got["missing"]) == (3, 4, 4, 2), got
    assert got["shares"] == [(2, 3), (2, 2), (1, 3)], got["shares"]

    late = tokens(projects, [repo], parse_time("2026-01-02T03:00:00Z"), parse_time("2026-01-04"))
    assert late["models"] == {"m-a": [4, 4, 40, 400, 4000, 0], "m-b": [3, 3, 30, 300, 3000, 0]}, late["models"]


def selftest_work(work_dir):
    repo = os.path.join(work_dir, "git")
    os.makedirs(repo)
    os.chdir(repo)
    run = lambda *args: git("-c", "user.name=selftest", "-c", "user.email=selftest@example.invalid", *args)

    def commit(subject, path):
        os.makedirs(os.path.dirname(path), exist_ok=True)

        with open(path, "a", encoding="utf-8") as f:
            f.write(subject + "\n")

        run("add", path)
        run("commit", "-q", "-m", subject)
        return git("rev-parse", "HEAD")

    run("init", "-q", "-b", "main")
    since = commit("first", "src/A.java")
    old = commit("an old fix, no id", "src/A.java")
    base = commit("OB-5: an earlier fix", "src/A.java")
    run("checkout", "-q", "-b", "b")
    commit("FR-2, OB-3: build it", "src/B.java")
    commit("OB-6: its test", "test/T.java")
    commit("OB-5: again", "src/A.java")
    commit("Runner: wait longer (OB-6, FR-10)", "docs/tools/r.sh")
    commit("The fix the claim found (OB-7)", "src/A.java")
    fix = commit("a fix only its receipt names", "src/F.java")
    note = commit("a runner fix only its receipt names", "docs/tools/s.sh")
    run("checkout", "-q", "main")
    commit("Tracker: OB-9 filed, OB-8 merged", "docs/triage.db")
    commit("Changelog: the OB-8 fix", "docs/Readme.md")
    run("merge", "-q", "--no-ff", "-m", "Merge b: the thing (FR-2, OB-6)", "b")
    run("checkout", "-q", "-b", "c")
    commit("the fix, no id", "src/C.java")
    run("checkout", "-q", "main")
    run("merge", "-q", "--no-ff", "-m", "Merge c: (OB-8)", "c")
    merge = git("rev-parse", "--short=9", "HEAD")
    commit("FR-11: a watcher", "src/E.java")
    head = commit("OB-7 round 2: a claim", "test/U.java")
    os.makedirs(os.path.dirname(TRACKER))
    db = sqlite3.connect(TRACKER)
    db.execute("create table issue (ref, title)")
    db.execute("create table receipt (ref, what, state, became)")
    db.executemany("insert into receipt values (?, ?, ?, ?)", [
        ("OB-20", "Fixed.", "fixed validated", fix[:9]), ("OB-21", f"Fixed in {note[:9]}.", "fixed unvalidated", "-"),
        ("OB-22", "Fixed.", "fixed validated", old[:9]), ("OB-23", "Waits.", "pending", fix[:9]),
        ("OB-24", "Fixed.", "fixed validated", merge), ("OB-25", f"Fixed; red on {old[:9]}.", "fixed validated", fix[:9])])
    db.executemany("insert into issue values (?, ?)", [("FR-11", "Tests: a watcher"), ("FR-2", "A feature")])
    db.commit()
    db.close()

    # OB-3 leads a branch commit; OB-6 is tooling by the commits naming it though its merge touched src/, OB-7 a product
    # bug by one naming it at the end; OB-8 a product bug by its merge, the Tracker and changelog commits naming it
    # aside; FR-10 only named, OB-9 only by a Tracker commit; OB-5 was counted before the window.
    w = work("9.9.9", base, head, since)
    got = (w["bugs"], w["features"], w["tooling"], w["skipped"])
    # FR-11 touched src/ but its tracker title says Tests:, so it is tooling
    assert got == (["OB-3", "OB-7", "OB-8", "OB-20", "OB-24", "OB-25"], ["FR-2"], ["OB-6", "OB-21", "FR-11"],
                   ["OB-5"]), got
    assert work("9.9.9", base, head, None)["bugs"] == ["OB-3", "OB-5", "OB-7", "OB-8", "OB-20", "OB-24", "OB-25"]

    ledger = os.path.join(work_dir, "ledger.md")

    with open(ledger, "w", encoding="utf-8") as f:
        f.write("text\n\n| Release | Window |\n|---|---|\n| 3.1.10 | v3_1_9 to v3_1_10 |\n| 3.1.1 | v3_1_0 to v3_1_1 |\n")

    append("| 3.1.1 (partial) | v3_1_0 to v3_1_1 |", "3.1.1", ledger)
    append("| 3.1.11 (to date) | v3_1_10 to now |", "3.1.11", ledger)
    append("| 3.1.11 | v3_1_10 to v3_1_11 |", "3.1.11", ledger)
    append("| 3.1.9 | v3_1_8 to v3_1_9 |", "3.1.9", ledger)
    rows = read_rows(ledger)[1]
    assert rows == ["| 3.1.9 | v3_1_8 to v3_1_9 |", "| 3.1.10 | v3_1_9 to v3_1_10 |", "| 3.1.1 (partial) | v3_1_0 to v3_1_1 |",
                    "| 3.1.11 | v3_1_10 to v3_1_11 |"], rows

    run("tag", "v3_1_0", since)
    run("tag", "v3_1_9", base)
    assert git("rev-parse", earliest_base(ledger, "main")) == since


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("release", nargs="?")
    ap.add_argument("--from", dest="start")
    ap.add_argument("--to", dest="end")
    ap.add_argument("--append", action="store_true")
    ap.add_argument("--root", action="append", default=[], help="another folder whose turns count as TrainControl work")
    ap.add_argument("--dev", help="the development branch (default origin/dev, else dev)")
    ap.add_argument("--projects", default=os.path.join(os.path.expanduser("~"), ".claude", "projects"))
    ap.add_argument("--selftest", action="store_true")
    a = ap.parse_args()

    if a.selftest:
        return selftest()

    if not a.release:
        ap.error("name a release, such as 3.1.3")

    os.chdir(git("rev-parse", "--show-toplevel"))

    version = tuple(int(x) for x in a.release.split("."))
    tags = dict(release_tags())
    exists = lambda r: subprocess.run(("git", "rev-parse", "-q", "--verify", r), stdout=subprocess.DEVNULL).returncode == 0
    dev = a.dev or next(r for r in ("origin/dev", "dev", "HEAD") if exists(r))
    earlier = [t for v, t in sorted(tags.items()) if v < version]

    from_label, start, base = bound(a.start, dev, earlier[-1] if earlier else None)
    to_label, end, head = bound(a.end, dev, tags.get(version))

    checkout = git("worktree", "list", "--porcelain").splitlines()[0][len("worktree "):]
    tok = tokens(a.projects, [checkout] + a.root, start, end)
    w, ln = work(a.release, base, head, earliest_base(LEDGER, dev)), lines(base, head)

    label = a.release + ("" if version in tags and not a.end else " (to date)")

    if tok["missing"]:
        label += " (partial)"

    text = row(label, f"{from_label} to {to_label}", tok, w, ln)
    print(text)
    detail(start, end, base, head, tok, w, ln)

    if tok["missing"]:
        print(f"\npartial: {tok['missing']:,} agents were launched from sessions whose agent transcripts are gone")

    if a.append:
        append(text, a.release)
        print(f"\nrow written to {LEDGER}")


if __name__ == "__main__":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except AttributeError:
        pass

    sys.exit(main())
