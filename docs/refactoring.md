# Refactoring: the standing rules

What lasts from the 3.0.3 plan (FR-136, approved by Adam on 2026-10-18: *"I approve the plan and the change to the
comment rule"*).  The full plan, its measurements and phases are in git: `git show c7166fe9:docs/refactor-3.0.3.md`.

## Rulings

- **Keep every public method on the API classes, used or not** (Layout, Edge, Locomotive, MarklinControlStation; the
  list under Dead code): *"these seem useful to an API user, and we should add examples later"*.
- **Keep anything Adam wrote, and ask before removing it.**  Code first written before 2.7.0 (tag `v2_7_0`, or before
  2026-05-01) may move with only its receivers requalified, but is not changed, removed or widened without his word.
- **Keep `ImageUtil.generateImageWithRect`.**
- **Comments:** CLAUDE.md "Comments stay lean" is the rule (it amends the 2026-09-07 "self-contained" ruling; see
  `docs/reviews/README.md`).

## Extracting from a large class

**The method.**  A cluster of methods moves to a `final class X` in its feature's package, built once by a field of the
owner.  A class taken out of the window declares what it asks of it in `public interface Main` and holds it only as that
(`private final Main ui`): `regression.testThePackagesKeepTheirLayers` lets no class outside `gui` name
`TrainControlUI`.  State moves to the class that uses it (`docs/architecture.md`, section 4).  Callers, tests
included, are pointed at the new class and the old method goes; a delegator stays only where switching is unsafe: public
API, a name looked up as text, or a lock (below).  No superclass chain: it breaks `getDeclaredField` and hides where
state lives.  Subclass only where several copies already share a shape.
Done this way: LocomotiveIconActions, TimetableTab, AutonomySettingsTab, LayoutMenus, DiagramTrainKeys, EditorWindows,
AutonomyLifecycle.

**What breaks if you do not look.**
- **Source-scanning tests.**  Many tests read source as text (`SourceOf`, `indexOf("private void x(")` up to
  `"\n    }"`), so they depend on the file, visibility, signature text and indentation.  Negative assertions
  (`assertFalse(source.contains(...))`) go silently vacuous when code moves to another file.  A delegator and its body
  must not both match one needle.
- **Reflection by name.**  `getDeclared*` does not search superclasses, and some tests catch `NoSuch*Exception`, so a
  moved member can pass silently there.
- **Guards keyed by file:** the monitor guard's `ALLOWED` (`File.java#member`) and `SURFACES`,
  `testJavadocsAreAttached`' `ORPHANS_BY_FILE`, `testNoTwoShortcutsShareAKey`' `HANDLERS`, `testEditorSurfaceRules`'
  writer lists, `testNoSelfRecursiveWrappers`' `COLLABORATORS`.  Move the entry with the code; never loosen it.
- **.form classes.**  `initComponents`, the variables block and the guarded handler signatures stay in
  TrainControlUI and LayoutEditor.  Handler bodies may shrink to one-line delegations.  Removing a generated
  component needs the GUI Builder (Adam), not a hand edit.
- **Locks.**  A `synchronized` method keeps the window's lock: leave the synchronized delegator, or take
  `synchronized (ui)`; never lock the new class.

**Before and after each move:** `docs/tools/reflection-audit.py` lists, for each member, every test string literal equal
to its name, every reflective call and name-taking helper, every quoted signature fragment in a test that reads `src/`,
and every `catch (NoSuch*Exception)` near it.  Any name whose declaring file changed has its test edited in the same
commit.

## Tests

How the test code is built (`test/README.md` lists the layers).  For a new test, and for one being cut up:

1. A test class holds claims.  Opening, pressing, finding and comparing belong to `test/support`; look there before
   writing a helper.
2. One owner for each job: a second class that needs your helper means the helper moves to its owner, in the same commit.
3. A class gets its railway in one call: `Scenario` through `ScenarioTest` (no window), `FrozenEditor` through
   `FrozenWindowTest` (one hidden window for the class), `Railway` through `WindowPerClaimTest` (a new window for each
   claim), `StationRig` (a station that answers).
4. Private members of a window are named only in its driver (`MainWindow`, `EditorWindow`, `AutonomyPanel`); a test asks
   the driver.
5. Work on the event thread goes through `Components.run` or `onTheEventThread`; never a try and catch inside
   `invokeAndWait`.
6. Waiting is `Components.waitFor`, `Settle` or `Questions.await...`; no loop around `Thread.sleep`.
7. Claims that differ only in values are one method with a `@DataProvider` whose first column names the case, so a
   failure says which one.
8. A driver fails only with "precondition:"; what a claim is about is asserted in the claim, with a message that says
   what broke.
9. No test class calls another test class.
10. What a class opens it closes, in the fixture and whatever failed before: `closing(...)` of `ClosingTest` where it is
    opened.  A claim never relies on the claim before it.

A new driver goes into `DRIVERS` in `docs/tools/affected.py` with the window it drives, and a new method that opens a
window behind its own sandbox into `WINDOW_HELPERS` of `testSwitchingToACentralStationLayout`.

## Dead code

- A private member referenced only by its own declaration is a candidate; a non-private one referenced nowhere in `src/`
  is a candidate unless it is on an API class or an interface implementation without `@Override` (listener false
  positives are common: check by hand).
- A candidate whose name appears as a test string literal is kept until that test is read.
- Removing code that asks for a message key can leave the key dead and turn `testEveryMessageKeyIsAskedFor` red: check
  each key has another user.
- **Kept by ruling** (unused, but useful to an API user): Layout.hasOnlyReversingIncoming, hasOnlyInactiveIncoming,
  hasOnlyInactiveNeighbors, hasOnlyReversingNeighbors, getPointById, getEdgeById, getPathLength, waitForS88Reached,
  getPointsInActivePath; Edge.clearConfigCommand, clearLockEdges; Locomotive.goForward, goBackward, getNumPaths,
  getTypes; MarklinControlStation.getLastLatency, getMarklinLocomotives.  The `examples/` classes are API samples
  (`core.testTheApiExamplesRun`).

## Proving behavior is unchanged

1. **Comment-only commits:** `docs/tools/comment-strip-compare.py` compares the comment-stripped token streams and the
   `javap -c -p` output without line tables.  Identical bytecode means no behavior change by construction.  Run the
   bookkeeping classes per commit (javadoc, citations, records count, message keys).
2. **Moves:**
   - `docs/tools/javap-members.py`: a member diff of each touched class shows only the planned moves; the public diff
     of Layout, MarklinControlStation, Locomotive, Point, Edge, model/View and every public gui class is empty.
   - `git diff -- '*.properties'` is empty.
   - The reflection audit above, before and after.
   - The touched tests (`docs/tools/affected.py <base>`), then a battery at the end of the phase.
3. **Bookkeeping in the same commit:** the file-keyed guards above, the window census
   (`testEveryWindowWearsTheIcon`, `testEveryWindowWearsTheApplicationsLook`) if a helper makes a window, build.xml and
   battery membership and "Used by" lists for test splits, `DEAD_CITATIONS` when trims drop dead ids, and
   `catalog-findings.py` so `cited_by` follows moved code.
4. **Mutation spot checks:** apply two or three existing `MUTATION:` notes at the code's new place and see them go red
   (methods, not classes).
5. **Review:** one Opus validator round (`docs/reviews/FANOUT.md`) over the phase's diff.
6. **Manual tests** for each feature whose code moved, one MT per feature.
