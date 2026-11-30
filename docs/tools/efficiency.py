#!/usr/bin/env python3
"""A release's token spend against the bugs, features and lines it delivered: one row of docs/reviews/efficiency.md.

    py -3 docs/tools/efficiency.py <release> [--from <tag or date>] [--to <tag or date>] [--append]
    py -3 docs/tools/efficiency.py --selftest

<release> is a version such as 3.1.3.  The window runs from the previous release's tag to this release's tag, or to
now while it is untagged; a date (YYYY-MM-DD, or ISO with a time) is read as UTC.  Prints the ledger row, then the
detail; --append writes the row into the ledger, replacing that release's row if it has one.  docs/reviews/efficiency.md
says what each column means and how it is measured.

Tokens come from the local Claude Code transcripts (~/.claude/projects/*/<session>.jsonl and
*/<session>/subagents/*.jsonl), read only.  An assistant turn is TrainControl work when its cwd is inside this
repository's checkout or one of its current worktrees (--root adds a folder); a subagent transcript counts whole when
most of its turns are.  Each message id counts once, at its first timestamp, inside the window.

Work: the OB and FR ids a first-parent merge on dev names in its subject (or a direct commit whose subject starts with
one) between the two code refs, plus tracker receipts that name the release and are fixed.  An item whose landing
commits touch nothing under src/ is tooling.  Lines: codesize.py's figures at both refs and git's added and removed
.java lines.  A release tag on master is a release-tree commit; its second parent is the dev commit it was cut from,
and that is the code ref.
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
TAG = re.compile(r"^v(\d+)_(\d+)_(\d+)$")


def git(*args):
    return subprocess.run(("git",) + args, stdout=subprocess.PIPE, check=True).stdout.decode("utf-8", "replace").strip()


def parse_time(text):
    text = text.strip().replace("Z", "+00:00")
    t = datetime.fromisoformat(text if "T" in text or " " in text else text + "T00:00:00+00:00")
    return t.astimezone(timezone.utc) if t.tzinfo else t.replace(tzinfo=timezone.utc)


def norm(path):
    return os.path.normcase(os.path.normpath(path))


def inside(cwd, roots):
    c = norm(cwd)
    return any(c == r or c.startswith(r.rstrip(os.sep) + os.sep) for r in roots)


def turns_of(path, roots):
    """The transcript's first prompt, then each assistant turn: (id, time, model, usage, TrainControl cwd?, session,
    agent, agents launched)."""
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

            yield (m.get("id") or d.get("requestId") or d.get("uuid"), parse_time(d["timestamp"]), m["model"],
                   m["usage"], inside(d.get("cwd") or "", roots), d.get("sessionId"), agent, launched)


def tokens(projects, roots, start, end):
    """Per model [turns, input, cache writes, cache reads, output] of the TrainControl turns in (start, end], the
    sessions and agents they came from, and the agents launched by sessions whose agent transcripts are gone."""
    seen, spawns = {}, {}
    roots = [norm(r) for r in roots]
    files = glob.glob(os.path.join(projects, "*", "*.jsonl")) + glob.glob(os.path.join(projects, "*", "*", "subagents", "*.jsonl"))

    for path in sorted(files):
        if os.path.getmtime(path) < start.timestamp():
            continue

        found = list(turns_of(path, roots))
        prompt = os.path.normcase("".join(x for x in found if isinstance(x, str)).replace("\\\\", "\\"))
        found = [x for x in found if not isinstance(x, str)]
        whole = bool(found) and bool(found[0][6]) and (sum(t[4] for t in found) * 2 > len(found)
                                                        or any(r.rstrip(os.sep) in prompt for r in roots))
        lost = not os.path.isdir(os.path.join(path[:-len(".jsonl")], "subagents"))

        for t in found:
            counted = whole if t[6] else t[4]

            if t[0] not in seen or (counted and not seen[t[0]][1]):
                seen[t[0]] = (t, counted, lost)

            spawns.setdefault(t[0], set()).update(t[7])

    models, sessions, agents, launched, missing = {}, set(), set(), 0, 0

    for t, counted, lost in seen.values():
        if counted and start < t[1] <= end:
            u, row = t[3], models.setdefault(t[2], [0] * 5)
            row[0] += 1
            row[1] += u.get("input_tokens") or 0
            row[2] += u.get("cache_creation_input_tokens") or 0
            row[3] += u.get("cache_read_input_tokens") or 0
            row[4] += u.get("output_tokens") or 0
            sessions.add(t[5])
            launched += len(spawns[t[0]])

            if t[6]:
                agents.add(t[6])
            elif lost:
                missing += len(spawns[t[0]])

    return {"models": models, "sessions": len(sessions), "agents": len(agents), "launched": launched, "missing": missing}


def roots_of(listing):
    """The checkout and its worktrees, plus each folder holding two or more of them (a builders' scratch folder)."""
    trees = [line[len("worktree "):] for line in listing.splitlines() if line.startswith("worktree ")]
    parents = [os.path.dirname(os.path.normpath(t)) for t in trees[1:]]
    return trees + sorted({p for p in parents if parents.count(p) > 1})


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


def landed(base, head):
    """{id: set of files its landing commits changed} for the first-parent commits base..head."""
    out = {}

    for row in git("log", "--first-parent", "--format=%H %P%x00%s", base + ".." + head).splitlines():
        shas, subject = row.split("\0", 1)
        sha, *parents = shas.split()
        lead = ITEM.match(subject)
        ids = ITEM.findall(subject) if len(parents) > 1 else [lead.groups()] if lead else []

        if ids:
            files = set(git("diff", "--name-only", parents[0] if parents else sha + "^", sha).splitlines())

            for kind, n in ids:
                out.setdefault(f"{kind}-{n}", set()).update(files)

    return out


def work(release, base, head):
    items = {k: ("tooling" if not any(f.startswith("src/") for f in v) else "product") for k, v in landed(base, head).items()}
    named, titles = re.compile(r"\bfor v?" + re.escape(release) + r"\b", re.I), {}
    open_items = []

    if os.path.exists(TRACKER):
        db = sqlite3.connect("file:" + TRACKER + "?mode=ro", uri=True)
        titles = dict(db.execute("select ref, title from issue"))

        for ref, what, state in db.execute("select ref, what, state from receipt"):
            if ref not in items and named.search(what or ""):
                if (state or "").startswith("fixed"):
                    items[ref] = "tooling" if "tooling" in what.lower() else "product"
                elif state != "declined":
                    open_items.append(ref)

    pick = lambda prefix, kind: sorted((k for k, v in items.items() if k.startswith(prefix) and v == kind), key=lambda k: int(k[3:]))
    return {"bugs": pick("OB", "product"), "features": pick("FR", "product"),
            "tooling": pick("OB", "tooling") + pick("FR", "tooling"), "open": sorted(open_items), "titles": titles}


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
    total = sum(sum(r[1:]) for r in tok["models"].values())
    output = sum(r[4] for r in tok["models"].values())
    turns = sum(r[0] for r in tok["models"].values())
    src_changed = ln["src"].get("added", 0) + ln["src"].get("removed", 0)
    per = lambda n: f"{big(total / n)} / {big(output / n)}" if n else "-"
    churn = lambda a: f"+{a.get('added', 0):,} / -{a.get('removed', 0):,}"

    return (f"| {label} | {window} | {tok['sessions']} / {tok['agents']} | {turns:,} | {big(total)} | {big(output)} "
            f"| {len(w['bugs'])} | {len(w['features'])} | {len(w['tooling'])} | {churn(ln['src'])} | {churn(ln['test'])} "
            f"| {per(len(w['bugs']))} | {per(len(w['features']))} | {per(src_changed / 100)} |")


def append(text, release):
    with open(LEDGER, encoding="utf-8") as f:
        rows = f.read().split("\n")

    mine = [i for i, r in enumerate(rows) if r.startswith(f"| {release} ")]

    if mine:
        rows[mine[0]] = text
    else:
        last = max(i for i, r in enumerate(rows) if r.startswith("|"))
        rows.insert(last + 1, text)

    with open(LEDGER, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(rows))


def detail(start, end, base, head, tok, w, ln):
    print(f"\nwindow (UTC): {start:%Y-%m-%d %H:%M} to {end:%Y-%m-%d %H:%M}; code {base[:9]}..{head[:9]}")
    print(f"\n{'model':<22}{'turns':>9}{'input':>12}{'cache writes':>15}{'cache reads':>15}{'output':>12}")

    for model, r in sorted(tok["models"].items()):
        print(f"{model:<22}" + "".join(f"{v:>{n},}" for v, n in zip(r, (9, 12, 15, 15, 12))))

    print(f"\nsessions {tok['sessions']}, agent transcripts {tok['agents']}; agents launched {tok['launched']:,}, "
          f"{tok['missing']:,} of them from sessions whose agent transcripts are gone")

    for name in ("bugs", "features", "tooling", "open"):
        print(f"\n{name} ({len(w[name])}):" + ("" if w[name] else " none"))

        for ref in w[name]:
            print(f"  {ref}  {(w['titles'].get(ref) or '')[:90]}")

    for area in ("src", "test"):
        a = ln[area]
        print(f"\n{area}: lines {a['lines']:+,} (code {a['code']:+,}, comment {a['comment']:+,}, blank {a['blank']:+,}); "
              f"java lines added {a.get('added', 0):,}, removed {a.get('removed', 0):,}")


def selftest():
    work_dir = tempfile.mkdtemp(prefix="efficiency-selftest-", dir=os.environ.get("TC_SCRATCH"))

    try:
        repo, elsewhere = os.path.join(work_dir, "repo"), os.path.join(work_dir, "other")
        sub = os.path.join(repo, "docs")
        spawn = lambda *ids: [{"type": "tool_use", "name": "Agent", "id": i} for i in ids]

        def line(mid, ts, cwd, model="m-a", u=(1, 10, 100, 1000), session="s1", kind="assistant", content=None):
            usage = dict(zip(("input_tokens", "cache_creation_input_tokens", "cache_read_input_tokens", "output_tokens"), u))
            return json.dumps({"type": kind, "timestamp": ts, "cwd": cwd, "sessionId": session,
                               "message": {"id": mid, "model": model, "usage": usage, "content": content}})

        brief = json.dumps({"type": "user", "message": {"content": "Read " + repo.replace(os.sep, "/") + "/brief.md"}})
        files = {
            ("p1", "s1.jsonl"): [line("a", "2026-01-02T00:00:00Z", repo, content=spawn("t1")),
                                 line("a", "2026-01-02T00:00:00Z", repo, content=spawn("t4")),
                                 line("b", "2026-01-02T01:00:00Z", elsewhere), line("c", "2025-12-31T23:59:59Z", repo),
                                 line("d", "2026-01-03T00:00:01Z", repo), line("e", "2026-01-02T02:00:00Z", sub, "m-b"),
                                 line("f", "2026-01-02T03:00:00Z", repo, "<synthetic>"), line("i", "2026-01-02T20:00:00-05:00", repo),
                                 line("g", "2026-01-02T03:00:00Z", repo, kind="user"), "not json"],
            ("p2", "s2.jsonl"): [line("a", "2026-01-02T00:00:00Z", repo, session="s2"),
                                 line("h", "2026-01-03T00:00:00Z", repo, session="s2", content=spawn("t2", "t3"))],
            ("p1", "s1", "subagents", "agent-x.jsonl"): [line("x1", "2026-01-02T04:00:00Z", repo), line("x2", "2026-01-02T05:00:00Z", repo),
                                                         line("x3", "2026-01-02T06:00:00Z", elsewhere)],
            ("p1", "s1", "subagents", "agent-y.jsonl"): [line("y1", "2026-01-02T04:00:00Z", repo), line("y2", "2026-01-02T05:00:00Z", elsewhere),
                                                         line("y3", "2026-01-02T06:00:00Z", elsewhere)],
            ("p1", "s1", "subagents", "agent-z.jsonl"): [brief, line("z1", "2026-01-02T07:00:00Z", elsewhere, "m-b")],
        }

        for parts, rows in files.items():
            path = os.path.join(work_dir, "projects", *parts)
            os.makedirs(os.path.dirname(path), exist_ok=True)

            with open(path, "w", encoding="utf-8") as f:
                f.write("\n".join(rows) + "\n")

        assert parse_time("2026-01-02T20:00:00-05:00").hour == 1 and parse_time("2026-01-02").hour == 0
        projects = os.path.join(work_dir, "projects")
        got = tokens(projects, [repo], parse_time("2026-01-01"), parse_time("2026-01-03"))

        # a once though written three times, its launches t1 and t4 on two of its lines; b outside; c before; d and i
        # (01-03 01:00 UTC) after; f synthetic; g a user line; x whole by its cwds, z by its brief, y not at all; s2
        # launched two agents and keeps no transcripts.
        assert got["models"] == {"m-a": [5, 5, 50, 500, 5000], "m-b": [2, 2, 20, 200, 2000]}, got["models"]
        assert (got["sessions"], got["agents"], got["launched"], got["missing"]) == (2, 2, 4, 2), got

        late = tokens(projects, [repo], parse_time("2026-01-02T03:00:00Z"), parse_time("2026-01-04"))
        assert late["models"] == {"m-a": [6, 6, 60, 600, 6000], "m-b": [1, 1, 10, 100, 1000]}, late["models"]

        listing = "worktree /r\nHEAD 1\n\nworktree /s/w-a\n\nworktree /s/w-b\n\nworktree /t/w-c\n"
        assert [norm(r) for r in roots_of(listing)] == [norm(p) for p in ("/r", "/s/w-a", "/s/w-b", "/t/w-c", "/s")]
    finally:
        shutil.rmtree(work_dir, ignore_errors=True)

    print("selftest ok")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("release", nargs="?")
    ap.add_argument("--from", dest="start")
    ap.add_argument("--to", dest="end")
    ap.add_argument("--append", action="store_true")
    ap.add_argument("--root", action="append", default=[], help="another folder whose turns count as TrainControl work")
    ap.add_argument("--dev", help="the development branch (default dev, else origin/dev)")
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
    dev = a.dev or next(r for r in ("dev", "origin/dev", "HEAD") if subprocess.run(("git", "rev-parse", "-q", "--verify", r), stdout=subprocess.DEVNULL).returncode == 0)
    earlier = [t for v, t in sorted(tags.items()) if v < version]

    from_label, start, base = bound(a.start, dev, earlier[-1] if earlier else None)
    to_label, end, head = bound(a.end, dev, tags.get(version))

    tok = tokens(a.projects, roots_of(git("worktree", "list", "--porcelain")) + a.root, start, end)
    w, ln = work(a.release, base, head), lines(base, head)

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
