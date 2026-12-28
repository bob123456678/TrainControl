# How the tests are organized

The folders, by what a test is FOR rather than by what it happens to import.

| Folder | What lives there | Files |
|---|---|---|
| `core/` | The model, the protocol, the files, the graph. What the program **is**. | 206 |
| `ui/` | Drives a window or a Swing component. Needs a display, or tests view logic. | 163 |
| `regression/` | Written for one named defect, to stop it coming back. | 172 |
| `unit/` | Unit tests: one class through its own API, with no window, station, port or railway. All run in one JVM. | 81 |
| `support/` | Not tests. Fixtures the others use. | 96 |
| `examples/` | Not tests. Sample programs for the Java API, which `core/testTheApiExamplesRun` runs and AutomationAPI.md points to. | 8 |
| `layouts/` | Not tests either. Checked-in **railways**, one folder per shape (see below). | 9 |
| `fixtures/` | Not tests. `tiles/` holds today's tile pictures, which `support.TileMatch` reads. | 150 |

---

## The layers of `support/`

Look here before writing a helper; the rules are in `docs/refactoring.md`, "Tests".  Nothing in `support/` names a test
class, and no test class calls another one.

| Layer | Its job | Where to look |
|---|---|---|
| Scenarios | Which railway, on which disk | `Scenario`, `LayoutSandbox`, `TestStation`, `Diagrams`, `SetupPages`, `TrackPlan` |
| Fixtures | Open it, hold it, close it | `ClosingTest` (a class closes what it opened), `ScenarioTest` (one scenario without a window), `Railway` (the window, shown), `FrozenEditor` with `FrozenWindowTest` (hidden, one for the class), `WindowPerClaimTest`, `SandboxedWindow.with` (hidden, for one claim), `AutonomySessionFixture` (a setup without a window), `PageWindowTest`, `MenuPage`, `StationRig`, `StandInStation`, `TcpStation`, `CS3TestServer`, `Restart`, `SettingsFixture` |
| The track | Lay it, measure it, put a train on it, drive it | `TrackPlan` (rails by hand), `TileLengths`, `TrackTrain`, `StandingTrain`, `CoveredMarks` (what a train covers on the diagram), `TrackRun` (the test throws the sensors), `Trips`, `TrackWatch` (no two trains on one rail), `FastSimulation` |
| Drivers | Press, type, open and read one window | `MainWindow`, `EditorWindow`, `AutonomyPanel`, `PageWindow`, `StationDoors`, `SettingsWindow`, `RouteEditing`, `RouteListDoors`, `SyncTable`, `SetupImport`; `Questions` and `Answering` (dialogs), `Menus`, `Mouse`, `Keys`, `Components`, `Settle` (waiting) |
| Checks | Compare what came of it | `DiskState`, `HeldState`, `Prefs`, `SetupDump`, `GoldenCheck`, `Pixels`, `Rendered`, `TileMatch`, `Contrast`, `Looks`, `LanguageFit`, `SourceOf`, `LogTap`, `WireRecorder` (what went to the station) |

---

## Which folder does a new test go in?

Ask what would make it fail.

**`core/`**: a change to how the railway works (path finding, route parsing, deriving a graph from a diagram).  Most
tests are these.

**`ui/`**: a change to what is on screen.  If it builds a `JFrame`, opens a dialog, or asks whether a cell is grayed,
it goes here.  These skip themselves when there is no display, so a green run that skipped them is not the same as a
green run.

**`regression/`**: a specific defect, named in the class javadoc with the commit or finding that produced it
(`testLocomotiveAddressRules` exists because address 0 got past a dialog).  If you cannot name the defect, it probably
belongs in `core/`.

**`unit/`**: one class on its own, through its own API.  It never builds `TrainControlUI` or a
`MarklinControlStation`, binds no port and opens no layout; a Swing component built alone is fine, laid out and painted
without a window.  A class that tests package-private members lives in a package folder below `unit/`, in that package
(`unit/org/traincontrol/gui/layout/testDiagramHighlights.java` is `package org.traincontrol.gui.layout;`); the others are `package
unit;`.  `ant test-unit` runs the whole folder and its package folders in one JVM in seconds, and the battery runs it
class by class like every other folder.  `testEveryTestIsInTheBattery` refuses a file here that, comments aside, names `TrainControlUI`,
`MarklinControlStation`, `NetworkProxy`, `DatagramSocket`, `LayoutSandbox` or `Scenario`, or uses a `support` helper
other than `Components` and `Pixels` (the list is in that class: add a helper there only after reading it and finding it
builds no window, station or sandbox).  Under `ant test` a unit failure still lets the per-class list run, and the build
fails at the end.

**Unit or integration?**  Every test in `core/`, `ui/` and `regression/` that drives a window or a flow is an
integration test.  A new class gets both: a unit test class of its own in `unit/` for its rules, and at least one
integration test that goes red when the class's main behavior breaks in the real window.

**The import is not the rule.**  `testLayoutEditorBulkEdits` imports `LayoutEditor` and lives in `regression/`,
because it tests the setup-follows-the-track rule.  A test is filed by what it is about.

---

## Three things that are easy to get wrong

**They are in packages.**  Every file starts `package core;`, `package ui;`, `package regression;` or `package unit;`
(or, in a package folder of `unit/`, that package).
A class in a named package **cannot see a class in the default package**, so fixtures live in `support/` and are
imported.

**`build.xml` needs a line per class**, or the class does not run (a `unit/` class excepted: `test-unit` runs its
folder).  It runs one class per JVM, because `NetworkProxy` binds a fixed UDP port and only one control station can
exist per JVM.  The macro matches on `**/<class>.java`, so the
folders do not change those entries.

**The power state is set by an ECHO, not by `go()`.**  `model.go()` and `model.stop()` send a command and return; the
flag is written when the reply comes back, on another thread (`receiveMessage` hands it to `locMessageProcessor`).  So
`model.go(); assertTrue(model.getPowerState())` is a race that passes alone and fails in a battery.  Use
`model.waitForPowerState(true, ms)` in both directions, including before SAMPLING the power after a route that carries
a stop.

---

## Running them

**The gate is `docs/tools/battery.sh`, not `ant test`.**  `ant test` runs everything except `testAutoDetect` (which
probes the network for a real Central Station), one class per JVM; use it (or the runners below) for a fast
loop on the classes you are changing.  It is weaker in two ways: a class that skips every test (a `SkipException`, or
a `@BeforeClass` failure) reads as green, where `battery.sh` classifies "0 passed, N skipped" separately and fails on
it; and `battery.sh` fingerprints `cs2_sample_layout` before and after the run and shouts if anything wrote to it.
Both set `-Dtraincontrol.anyReceivePort=true`, which lets tests share a machine without binding the same UDP port
(`ant test` through `build.xml`'s `test-sys-prop.traincontrol.anyReceivePort`, which the TestNG macro turns into a
`-D` on the fork).  What `ant test` cannot be given is `-Xmx` and the skipped-class rule; `build.xml` says why at the
property.

CLAUDE.md ("Working efficiently") has the commands for running classes.

**On Java 21:** `TC_JAVA=21` before `one.sh`, `battery.sh` or `wsl.sh` runs the test JVMs on Java 21 (on Windows
`TC_JAVA21`, Android Studio's runtime by default), on classes JDK 8 still compiles for Java 8.  `docs/tools/java21.sh`
holds the flags and why each is there; unset, the runners run Java 8 as before.  Java 9 and later lay text out with
the screen's scale but a picture painted at 1x can draw text wider or narrower than the screen does, so a claim or picture that
judges whether text fits paints at the screen's transform.

**A one-off probe opens `support.LayoutSandbox` before it builds a model or a window**, exactly as a test does, or it
is run through `one.sh` where the fingerprint can see it.  There is no third safe option: the layout path is a
machine-global preference, and a probe that skips this reads and writes the operator's live railway.

**Before hunting for the class that wrote to `cs2_sample_layout`, look for a running TrainControl.**  A running
railway rewrites that folder as trains move (`config/autonomy/setup-before-edit.json` is its unfinished-edit
snapshot), and no fingerprint can tell it from a test.  A leftover application also holds the UDP port: that is what
a `BindException` in a tool that does not pass `-Dtraincontrol.anyReceivePort=true` means.

---

## One thing that bites when a test moves

`getClass().getResource("LocDB2_5_16.data")` is **package-relative**: from `core/` it looks for
`/core/LocDB2_5_16.data`, returns null, and surfaces as a configuration failure in `@BeforeClass`, easy to skim past.
The fixture files stay at the root of `test/` for every folder, so every lookup is **absolute**:
`getResource("/LocDB2_5_16.data")`.  Keep new ones that way.

---

## What the fixtures cannot see

A blind spot nobody has written down is found the expensive way, by a defect walking through it.

### What now exists: `test/layouts/`

Adam's design: *"hand-authored for topology, lengths in code."*  One folder per SHAPE, each with a `README.md` stating
what a test may rely on and what it may not, opened in one call by `support.Scenario`:

    use(support.Scenario.open("single-switch"));         // in a ScenarioTest: copies to a sandbox, builds model + session
    Layout built = scenario.build();                     // and again after any change; closed after the last claim

| Scenario | What shape it is | What it made possible |
|---|---|---|
| `single-switch/` | A turnout with two routes through it, and a square trains arrive at from both sides | Lock edges and shared metal, and a **split square** |
| `curve-into-platform/` | A station approached round a curve, with a straight station beside it as the control | The side a rail LEAVES by differs from the compass direction of the neighbor |
| `live-snapshot/` | Adam's whole railway, taken from `git show HEAD:` and frozen | Complex pathing and random movement, against ground truth that cannot move.  The base for mutations |
| `one-page/` | The sample layout cut down to its first page, with nothing set up | The setup moving onto a one-page layout (`testASetupMovesToAOnePageLayout`) |
| `saved-by-3-1-0/` | `single-switch` as 3.1.0 saves it with FR-111's new settings | Opening a newer setup in an older build (`docs/tools/old-setups.sh --opens-in`) |
| `saved-by-3-1-6/` | `single-switch` with a guard picked on a square and one typed by address, as 3.1.6 saves them (FR-326) | Opening a newer setup in an older build (`docs/tools/old-setups.sh --opens-in`) |
| `autonomy-bundles/` | Not a railway: three setups Adam exported, imported over another fixture's pages | `testRouteInventory`'s bundle claims, which read his gitignored `tc_backup/` and skipped everywhere else |

**Lengths, train placements and locomotive properties are never in a scenario.**  A test sets them itself, so no two
tests inherit one author's numbers.  Every scenario README says so under its own heading.

**`testEveryScenarioIsUsedAndSaysSo` keeps the library from rotting:** it requires that heading, fails a folder under
`test/layouts` that no test names, and compares each README's "Used by" list against the classes that reference the
scenario (that list changes when a *different* file changes).

### The wired railway

A "real layout" test builds the wired railway: `support.LayoutSandbox.wired` runs the application's own wiring loop,
and the railway reduces to 128 edges and builds to 149.  A second `CS2File` that never wires the accessories gives a
five-edge skeleton; a guard in `testEveryTestIsInTheBattery` stops that recipe coming back.

**`blockedPoints` is empty in all four `setup.json` files**, so the `blockedBy` restriction is reached only through
hand-built fixtures, never through a loaded layout.  One entry in a checked-in setup would close that; it is
deliberately not done, because changing a shared fixture while Adam is testing against it makes a green suite lie
about a railway he is looking at.
