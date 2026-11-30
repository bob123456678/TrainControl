# Token efficiency per release

One row per release: the tokens Claude spent on TrainControl between two releases, against the bugs fixed, the features added and the lines written (FR-287). `py -3 docs/tools/efficiency.py <release>` prints the row and its detail (tokens per model, the items counted, the line figures); `--append` writes the row here, replacing that release's row if it has one. The release checklist (`RELEASE.md`, section 5) adds each release's row.

## Columns

- **Release**: the version. "(to date)" until it is tagged; "(partial)" when agents were launched in the window from a session whose agent transcripts are gone, so only the main session and the agents still on disk are counted.
- **Window**: from the previous release's tag to this release's tag, or to now. Bounds are the tag commits' times; a date given with `--from` or `--to` is read as UTC.
- **Sessions / agents**: the Claude Code sessions and the agent (subagent) transcripts with TrainControl turns in the window.
- **Turns**: assistant turns, each message once.
- **Tokens**: input, cache writes, cache reads and output, every model summed. **Output**: output tokens alone (thinking included).
- **Bugs** and **Features**: the OB and FR items that landed in the window and changed something under `src/`. **Tooling**: the items whose landing changed nothing under `src/` (tests, tools, docs).
- **src +/-** and **test +/-**: the `.java` lines added and removed between the two code refs (`git diff --numstat`, renames followed). The detail adds `codesize.py`'s net change in code, comment and blank lines.
- **Per bug**, **Per feature**, **Per 100 src lines**: Tokens / Output divided by that count; per 100 src lines uses the src lines added plus removed. Each divides the whole window's tokens, so they are rates to compare between releases, not what one bug cost.

## How it is measured

- **Tokens** come from the local Claude Code transcripts: every session file in `~/.claude/projects/*/` and its `subagents/` folder, read only. A turn is TrainControl work when its working folder is inside the checkout or one of its worktrees, or a folder holding two or more of them (the builders' scratch folder); `--root` adds another. An agent transcript counts whole when most of its turns are TrainControl work or its brief names one of those folders. A message written on several lines (one per content block) or copied into a resumed session counts once, at its own timestamp.
- **Items** are the OB and FR ids that first-parent merges on dev name in their subject (or a direct commit whose subject starts with one), between the two code refs, plus tracker receipts that name the release ("For 3.1.3") and are fixed. Items receipted for the release and not landed are listed in the detail as open. A release tag sits on master on a release-tree commit; its second parent, the dev commit it was cut from, is the code ref.

## Limits

- **Cache reads dominate**: over 90% of Tokens. They cost far less per token than output or cache writes, so Tokens follows context size times turns more than work done; Output is the steadier figure.
- **Transcripts expire**: Claude Code deletes them after 30 days by default (`cleanupPeriodDays`), and only the machine that ran the sessions has them. Run the script at the release. The 3.1.1 and 3.1.2 rows are partial: the main session's transcript remains, but the transcripts of 193 of 193 and 250 of 261 agents launched in those windows are gone.
- **Work outside the repository is missed**: turns run from another folder (a session started elsewhere that edits TrainControl by path) are not counted, nor work done outside Claude Code.
- **Counting items**: an item that lands in parts counts in each release it lands in (FR-240 in 3.1.2), and an item merged without its id in the subject counts only through a fixed receipt naming the release. Bugs and features are counted, not weighed.

## Ledger

| Release | Window | Sessions / agents | Turns | Tokens | Output | Bugs | Features | Tooling | src +/- | test +/- | Per bug | Per feature | Per 100 src lines |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 3.1.1 (partial) | v3_1_0 to v3_1_1 | 1 / 0 | 2,842 | 835.8M | 1.7M | 15 | 22 | 8 | +5,119 / -4,931 | +16,468 / -4,990 | 55.7M / 115.5k | 38.0M / 78.7k | 8.3M / 17.2k |
| 3.1.2 (partial) | v3_1_1 to v3_1_2 | 2 / 16 | 3,470 | 864.9M | 2.3M | 20 | 18 | 5 | +6,485 / -4,333 | +16,609 / -2,071 | 43.2M / 115.5k | 48.0M / 128.4k | 8.0M / 21.4k |
| 3.1.3 (to date) | v3_1_2 to now | 1 / 84 | 7,867 | 1.4B | 6.5M | 17 | 12 | 6 | +2,217 / -901 | +10,160 / -792 | 79.9M / 383.6k | 113.2M / 543.5k | 43.6M / 209.2k |
