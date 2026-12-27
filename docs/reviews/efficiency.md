# Token efficiency per release

One row per release: the tokens Claude spent on TrainControl between two releases, against the bugs fixed, the features added and the lines written (FR-287). `py -3 docs/tools/efficiency.py <release>` prints the row and its detail (tokens per model, the items counted, the line figures); `--append` writes the row here, replacing that release's row if it has one. The release checklist (`RELEASE.md`, section 5) adds each release's row.

## Columns

- **Release**: the version. "(to date)" until it is tagged; "(partial)" when agents were launched in the window from a session whose agent transcripts are gone, so only the main session and the agents still on disk are counted.
- **Window**: from the previous release's tag to this release's tag, or to now. Bounds are the tag commits' times; a date given with `--from` or `--to` is read as UTC.
- **Sessions / agents**: the Claude Code sessions and the agent (subagent) transcripts with TrainControl turns in the window.
- **Turns**: assistant turns, each message once.
- **Tokens**: input, cache writes, cache reads and output, every model summed. **Output**: output tokens alone (thinking included).
- **Bugs** and **Features**: the OB and FR items that landed in the window and changed something under `src/`. **Tooling**: the items whose commits changed nothing under `src/` (tests, tools, docs), and the items whose tracker title starts with "Tests:". Each id counts once, in the first row that counts it; one that lands again later (FR-240 in parts) is listed in the detail as skipped. An item folded into another (FR-255 into FR-263, FR-266 and OB-527 into FR-267, OB-526 answered by OB-542) counts only under its host, never on its own.
- **src +/-** and **test +/-**: the `.java` lines added and removed between the two code refs (`git diff --numstat`, renames followed). The detail adds `codesize.py`'s net change in code, comment and blank lines.
- **Per bug**, **Per feature**, **Per 100 src lines**: Tokens / Output divided by that count; per 100 src lines uses the src lines added plus removed. Each divides the whole window's tokens, so they are rates to compare between releases, not what one bug cost.

## How it is measured

- **Tokens** come from the local Claude Code transcripts: every session file in `~/.claude/projects/*/` and its `subagents/` folder, read only. They are counted by lineage. A session counts whole when most of its turns in the window ran inside the checkout or a builder worktree (a `scratchpad/w-*` folder); `--root` adds a folder. An agent counts when its session counts, or when its brief names the checkout or a file in the shared scratch folder (any folder that a `scratchpad/w-*` worktree seen in the transcripts sits in, which also holds the briefs). Nothing depends on which worktrees still exist, so the row is the same before and after merged worktrees are removed. A message written on several lines (one per content block) or copied into a resumed session counts once, at its own timestamp. The detail prints each session's share of TrainControl turns.
- **Items** are the OB and FR ids that first-parent merges on dev name in their subject, the ids leading the subject of any other commit between the two code refs ("FR-269, FR-270, FR-271: ..."; "Tracker:" commits aside), and tracker receipts that name the release ("For 3.1.3") and are fixed. An item is tooling when the commits naming it anywhere in their subject ("Tracker:" commits aside), or else the merges naming it, change nothing under `src/`. Items receipted for the release and not counted are listed in the detail. A release tag sits on master on a release-tree commit; its second parent, the dev commit it was cut from, is the code ref.

## Limits

- **Cache reads dominate**: over 90% of Tokens. They cost far less per token than output or cache writes, so Tokens follows context size times turns more than work done; Output is the steadier figure.
- **Transcripts expire**: Claude Code deletes them after 30 days by default (`cleanupPeriodDays`), and only the machine that ran the sessions has them. Run the script at the release. The 3.1.1 and 3.1.2 rows are partial: the main session's transcript remains, but the transcripts of the 195 and 252 agents it launched in those windows are gone.
- **Work outside Claude Code is missed**, and so is a session run mostly outside the checkout and its worktrees that touches TrainControl only now and then (its agents still count when their briefs name the checkout or a worktree).
- **Counting items**: an item named only in prose (a "Tracker:" commit, a tracker comment, a fold) counts only through a fixed receipt naming the release. Bugs and features are counted, not weighed.

## Ledger

| Release | Window | Sessions / agents | Turns | Tokens | Output | Bugs | Features | Tooling | src +/- | test +/- | Per bug | Per feature | Per 100 src lines |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 3.1.1 (partial) | v3_1_0 to v3_1_1 | 1 / 0 | 2,929 | 860.6M | 1.8M | 16 | 22 | 8 | +5,119 / -4,931 | +16,468 / -4,990 | 53.8M / 110.9k | 39.1M / 80.6k | 8.6M / 17.6k |
| 3.1.2 (partial) | v3_1_1 to v3_1_2 | 2 / 16 | 3,416 | 860.3M | 2.3M | 19 | 18 | 6 | +6,485 / -4,333 | +16,609 / -2,071 | 45.3M / 120.3k | 47.8M / 127.0k | 8.0M / 21.1k |
| 3.1.3 | v3_1_2 to v3_1_3 | 1 / 89 | 8,306 | 1.4B | 6.9M | 18 | 10 | 13 | +2,221 / -912 | +10,756 / -796 | 80.1M / 382.2k | 144.1M / 688.0k | 46.0M / 219.6k |
| 3.1.4 | v3_1_3 to v3_1_4 | 1 / 167 | 9,059 | 1.3B | 7.6M | 7 | 12 | 7 | +1,782 / -1,307 | +9,452 / -6,869 | 182.2M / 1.1M | 106.3M / 630.4k | 41.3M / 244.9k |
| 3.1.6 | v3_1_5 to v3_1_6a | 1 / 134 | 9,321 | 1.5B | 8.0M | 6 | 7 | 1 | +4,589 / -2,472 | +12,898 / -643 | 253.1M / 1.3M | 217.0M / 1.1M | 21.5M / 114.0k |
| 3.1.7 (to date) | v3_1_6a to now | 1 / 83 | 7,160 | 1.2B | 6.4M | 12 | 7 | 0 | +2,984 / -1,854 | +10,946 / -910 | 96.2M / 533.8k | 164.9M / 915.2k | 23.9M / 132.4k |
| 3.1.8 (to date) | v3_1_7 to now | 3 / 616 | 43,226 | 8.1B | 52.0M | 153 | 14 | 14 | +45,748 / -41,522 | +107,780 / -102,667 | 52.7M / 339.6k | 576.1M / 3.7M | 9.2M / 59.5k |
