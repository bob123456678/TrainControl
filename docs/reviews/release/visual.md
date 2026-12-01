# Visual review of TrainControl {RELEASE}: every window and tab, as a person sees it

Model: Opus (reads pictures). Read-only. Prefix `{PREFIX}`.

Adam, 2026-12-01: "add the visual review". The language fit tests measure every window, and each change's pictures are looked at before its merge; nobody looks at all the windows together. This review does.

## Rules

- **Repository:** C:/Users/adamo/OneDrive/Documents/NetBeansProjects/TrainControl, a Java 8 Swing app that drives a Marklin model railway through a Central Station 2/3.
- **Work** in the detached worktree the orchestrator names, at `{DEV}`. Don't commit, merge or push; change no tracked file.
- **Read first:** `CLAUDE.md`, `docs/UI-standards.md` (it outranks older windows), the orchestrator's `builder-rules.md`.
- **Never** read or write Adam's `cs2_sample_layout/`, LocDB.data, UIState.data or preferences. Window tests only through the orchestrator's hidden-desktop runner (`slotrun4.sh`), never on Adam's screen.

## Method

1. **Pictures:** run the four `ui.testEveryLanguageFits*` classes with `TC_TREE_DUMP=1` and `TC_LANGUAGES=en,de` in one `one.sh` call through the runner. `support.LanguageFit` writes every window and tab it draws, with its component tree, to `TC_SCRATCH/language-shots`. List the windows and tabs; compare the list with the app's menus and buttons and name any window nobody drew (a census, not a sample).
2. **Look at every picture** in English, and in German wherever the English has anything to look at twice. For each: text cut off or overlapping; controls out of line with their column; uneven gaps or margins against the same window's other rows; a control taller or wider than its neighbors of the same kind; labels not dark blue or an (i) mark missing where `docs/UI-standards.md` asks for one; grayed controls with no tooltip saying why; icons blurred or misaligned; a window bigger or smaller than its content needs at its default size.
3. **Changed windows first:** `git diff {LAST_TAG} {DEV} --stat -- src` names the windows this release touched; look at their minimum size too (resize in a temporary test class, deleted by its literal path).
4. **Since the last release:** where `{LAST_TAG}`'s pictures exist in the orchestrator's snapshot folder, compare them side by side and say what changed and whether the release meant it (the changelog block under `* {RELEASE}` says what it meant).

## Grades and report

- **B:** something a user would read wrongly or cannot use: cut or overlapping text, a control hidden or unreachable, a misleading gray.
- **C:** alignment, spacing, size, an inconsistent style.
- **D:** a window checked clean (name it).

Report to the file the orchestrator names: a title; `**Status:** open`; `**Prefix:** {PREFIX}`; `**Reviewed:** dev {DEV} against {LAST_TAG}, <date>`; the census (windows and tabs drawn, any not drawn). Then one `### {PREFIX}-B1` or `-C1` heading per finding, with the picture's file name, a letter-badged crop if it helps, what is wrong, and the smallest fix. Then the D list.

End with the report line: counts by grade; each B in one line; what wasn't reached; `Converged: yes` or `Converged: no`.
