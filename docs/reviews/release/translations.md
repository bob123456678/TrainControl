# Translation review of TrainControl {RELEASE}: every string added or changed since {LAST_TAG}

Model: Sonnet. Read-only. Prefix `{PREFIX}`.

## Rules

- **Repository:** C:/Users/adamo/OneDrive/Documents/NetBeansProjects/TrainControl, a Java 8 Swing app that drives a Marklin model railway through a Central Station 2/3.
- **Read** with `git show {DEV}:<path>` and `git diff {LAST_TAG} {DEV} -- <path>`. Don't rely on the main checkout's working files. Don't commit, merge or push; change no file in the repository.
- **Read first:** `CLAUDE.md`, the orchestrator's `builder-rules.md`.
- **Never** read or write `cs2_sample_layout/`, LocDB.data, UIState.data or preferences. No window tests. Scripts for counting and comparing go in your own scratch folder only.
- When the orchestrator says a calibration run is on, don't read tracker items filed or commented on after `{FREEZE}`.

## Method

1. **List the keys:** `git diff {LAST_TAG} {DEV} -- src/org/traincontrol/resources/messages.properties` gives the English keys added or changed. Count new and changed.
2. **Check every key in all 7 other bundles** (`messages_de`, `_fr`, `_nl`, `_es`, `_it`, `_pl`, `_da`): the battery checks the mechanical points and you read for meaning:
   - the mechanical points run in the battery: `core.testMessageBundles` (presence, ASCII, apostrophes) and `core.testTranslationsKeepTheirShape` (placeholders, line breaks, HTML tags, text left in English, key names shown as text, and each language's terms and register in its TERMS table, Fahrstra\u00dfe and Route included for `route.*` keys only). Read their allowlists only to propose a term rule they lack;
   - the Routes tab's German texts whose keys are outside `route.*` (the import, export and delete texts, `ui.main.addRoute`, `layout.route`) must still say Fahrstra\u00dfe, never Route, which is autonomy's word: the test cannot tell them apart, so read them;
   - the same meaning as the English, with placeholders in a sensible order;
   - no text likely to overflow: flag a button, menu or column label over about 1.5 times its English length, and say where it is shown (a fixed-width column is worth a look; a sentence is not);
   - register and terms match the same language's older keys (formal or informal "you" in es and nl, and so on).
3. **Changed English keys:** if the English change was only spelling (UK to US), the translations are not stale. If the meaning changed, the translation must change.
4. **Meaning:** read at least a third of the new keys in every language, newest features first, and every key that carries a warning or a confirmation. Last time the mechanical pass was clean and only the reading found wording defects.

## Grades and report

- **B:** a mistranslation that reverses a warning, or a mechanical fault the battery missed (say which check lacks the rule).
- **C:** tone, terminology, length, a weaker sentence.

Report to the file the orchestrator names: a title; `**Status:** open`; `**Prefix:** {PREFIX}`; `**Reviewed:** dev {DEV} against {LAST_TAG}, <date>`; a method paragraph with the counts (keys, new, changed; how many read by eye per language). Then one table with columns key, language, problem, suggested text (the first cell is a key, never id-like). Then a `### {PREFIX}-B1` or `-C1` heading with a `| **Disposition** | open |` table for anything that needs a decision rather than a one-line text swap.

End with the report line: counts by grade; each B in one line; what wasn't reached (languages or keys checked only mechanically); `Converged: yes` or `Converged: no`.
