# TrainControl architecture: where the code lives

A map for anyone starting a change cold: which package a change goes in, which layer it may reach, and which door it
must use.  Line counts were measured with `wc -l` on 2026-12-15 (about 170,000 lines of Java in `src/`).
`regression.testTheArchitectureDocNamesEveryPackage` fails when the package list below and `src/` disagree.

## 1. The layers

`regression.testThePackagesKeepTheirLayers` holds these layers, top to bottom:

```
entry     TrainControl (the default package)                       may use all but examples
layer 6   gui                                                      the main window
layer 5   gui.autonomy  gui.autonomyeditor  gui.layouteditor       the features
          gui.route  gui.locomotive  gui.accessory  gui.app
layer 4   gui.layout                                               the track diagram on screen
layer 3   gui.widgets                                              drawn parts
layer 2   gui.util                                                 Swing helpers
layer 1   automation  automationui  base  base.udp  marklin        the model
          marklin.file  marklin.udp  model  util  resources  examples
```

What it checks:

- A package may use its own package and the layers below it, never one above.  The layer 1 packages may use each other.
- A feature on layer 5 may not use another feature, with one exception: `gui.autonomyeditor` may use `gui.autonomy`
  and `gui.layouteditor`.
- No package may use `examples` (the API samples).
- Every package of `src/` must be on a layer: a new package fails until it is placed in `LAYERS` on purpose.
- No `org.traincontrol` package is imported with a wildcard.
- An edge is a qualified `org.traincontrol.<package>.<Class>` in code (an import, an import static or a qualified
  name); comments and strings are blanked first, and simple names are not resolved.
- `test/regression/layers.baseline` holds the forbidden edges that exist today: none.  Any new one fails, and so does
  a baseline line that no longer occurs, so the file only shrinks.
- Its `pin windowNamedOutsideGui 0` line: no class outside `gui` names `TrainControlUI`.
- **The one allowed exception** is the Startup line,
  `allowed marklin.MarklinControlStation -> gui.Startup   (start-up builds the window an API program asks for: D447 design A)`.
  It fails once the edge is gone.

## 2. Packages

Each line: the package, its `.java` files and lines, what lives there, and its biggest classes.

### Entry

`src/TrainControl.java` (94 lines) parses the command line and starts the station and the window.

### Layer 1: the model

- `automation` (16 files, 16,219 lines): the railway as a graph for autonomy: points, edges, path finding, locking,
  the driving threads, timetables, Return Home's planner.  `Layout` 3,465 and its parts (section 6), `HomeStaging` 2,022,
  `Point` 1,252, `Edge` 727.
- `automationui` (37 files, 29,513 lines): the autonomy setup built from the track diagram, headless: the setup
  files, the tile graph and its reduction, the arrows and badges, the checks.  `AutonomySession` 1,369 and
  `AutonomyCompanionStore` 2,012, each with its parts (section 6); `TileGraph` 2,252, `TileAnnotation` 2,001.
- `base` (23 files, 10,387 lines): locomotives, accessories, sensors, routes and their conditions, the track diagram's
  model.  `Locomotive` 1,859, `LayoutDiagram` 1,716, `ConditionOutline` 1,650, `LayoutDiagramComponent` 1,165.
- `base.udp` (1 file, 17 lines): `CANMessage`.
- `marklin` (7 files, 10,264 lines): the Central Station, the model the window drives.  `MarklinControlStation` 5,790,
  `MarklinLocomotive` 1,318, `MarklinRoute` 1,183, `MarklinLocomotiveCsv` 1,052.
- `marklin.file` (4 files, 3,363 lines): reading the station's files and track plans.  `CS2File` 3,129,
  `CS3TrackPlan` 139, `FirmwareVersion` 78.
- `marklin.udp` (3 files, 2,137 lines): the network to the station.  `NetworkProxy` 1,306, `CS2Message` 541,
  `CSDetect` 290.
- `model` (4 files, 634 lines): the interfaces between the model and the window: `ViewListener` 393 (the model as the
  window sees it), `View` 174 (the window as the model sees it), `StartUpScreen` 36, `ModelListener` 31.
- `util` (9 files, 3,323 lines): `JarUpdater` 831, `Util` 797, `SelfUpdate` 641, `ImageUtil` 226; also `I18n` (the
  bundles) and `Preference` (the defaults registry).
- `examples` (3 files, 518 lines): API samples that `core.testTheApiExamplesRun` runs.  `ProgrammaticControlExample`
  291, `FullAutonomyExample` 114, `FeedbackEvents` 113.

`resources` holds the message bundles (`messages*.properties`, ten languages) and `gui.resources` the pictures;
neither holds Java.

### Layer 2 to 4: the shared UI

- `gui.util` (18 files, 1,260 lines): small Swing helpers and the doors of section 3.  `TypedText` 156, `UiStyle` 152,
  `HandPointer` 152, `TooltipText` 95; also `Dialogs` and `SystemClipboard`.
- `gui.widgets` (23 files, 4,235 lines): reusable drawn parts: the tile, switch and train art, `PillButton`,
  `InfoMark`, file choosers.  `RowIcons` 614, `QuickFileChooser` 487, `PositionAwareJFrame` 299, `LoadingSpinner` 279.
- `gui.layout` (14 files, 8,318 lines): the track diagram on screen, its pop-out windows, the layout file actions and
  the Layouts menu; `DiagramHost` is the window as the diagram sees it.  `LayoutLabel` 1,959, `LayoutGrid` 1,511,
  `LayoutFileActions` 1,086, `LayoutMenus` 965.

### Layer 5: the features

- `gui.autonomy` (25 files, 12,622 lines): running autonomy: its start and stop, the tabs, the prompts, Return Home,
  timetables, the train keys on the diagram.  `AutonomyConfigurationsPanel` 1,350, `TailCrossedPrompt` 1,304,
  `AutonomyLifecycle` 1,156, `AutonomyLocomotiveStatus` 916.
- `gui.autonomyeditor` (20 files, 15,907 lines): the autonomy editor and Station Settings.  `AutonomyEditorPanel`
  4,763, `StationSettingsWindow` 1,320, `StationSettingsForm` 1,235, `EditorTileMenus` 991.
- `gui.layouteditor` (9 files, 8,564 lines): the track diagram editor.  `LayoutEditor` 5,430,
  `LayoutEditorSelection` 907, `LayoutEditorAddressPopup` 469, `LayoutEditorContextMenu` 418.
- `gui.route` (7 files, 6,888 lines): the Routes tab and the route editor.  `RouteEditorWindow` 2,876,
  `ConditionTable` 1,408, `RouteListPanel` 1,070, `CommandTable` 761.
- `gui.locomotive` (26 files, 12,721 lines): locomotive settings, functions, pictures, the keyboard pages, the
  selector, the sync windows.  `LocomotiveSettingsWindow` 1,917, `LocomotiveFunctionsTab` 1,397,
  `LocomotiveIconCropDialog` 1,105, `LocomotiveIconActions` 832.
- `gui.accessory` (2 files, 550 lines): the accessory keyboard and its counts export.  `AccessoryKeyboard` 500,
  `AccessoryCountsExport` 50.
- `gui.app` (7 files, 1,931 lines): backup and restore, the log, updates, About, the splash.  `RestoreAction` 532,
  `BackupAction` 408, `LogPanel` 381, `UpdateFlow` 384.

### Layer 6: the window

- `gui` (7 files, 20,530 lines): the main window and what only it may do.  `TrainControlUI` 18,860 (its `.form` holds
  the generated controls), `EditorWindows` 552 (opening the editors), `Startup` 273, `RunGates` 310; also
  `ConnectingNotice`, `WindowSetupHost`, `HoverTooltips`.

## 3. Doors

The single ways in that a rule or a guard requires.  Use the door; never add a second one.

| Door | What goes through it | Guard |
|---|---|---|
| `gui.util.Dialogs` | Every message dialog.  `Dialogs.owner(asked, main)` puts it over the window that asked while that window shows, else over the main window (OB-324, OB-452).  `Dialogs.yesNo` is every plain Yes/No question: No, Escape and the close box are No, and it starts on No unless told; `ManualReversalPrompt` and `LocomotiveActions.deleteLoc` stay outside it, as both tell a closed question from a No, and `BackupAction`, whose question comes from another thread and starts on Yes.  The old `JOptionPane.show` and `new JOptionPane(` calls outside it are pinned at 286 and only go down: when you touch a file, move its calls to `Dialogs` and lower the pin. | `regression.testEditorSurfaceRules.testNewMessageDialogsGoThroughTheHelper`, `regression.testEveryDialogHasARealParent`, unit `testDialogs` |
| `gui.util.SystemClipboard` | The only `getSystemClipboard()` in `src/`: `SystemClipboard.copyToClipboard`.  A test never writes the desktop's clipboard: `support.OwnClipboard` puts a clipboard of the test's own in the door (`take`, then `giveBack` in a finally or an alwaysRun teardown), and a test that touches the real one must be in `docs/tools/serial-lane.txt`. | `regression.testEditorSurfaceRules.testTheSystemClipboardHasOneDoor`, `regression.testEveryTestIsInTheBattery.testEveryTestThatReadsTheDesktopIsInTheSerialLane`, unit `testSystemClipboard` |
| A feature's `Main` | Each feature class declares `public interface Main` with what it asks of the window (`AutonomyLifecycle.Main`, `RouteListPanel.Main`, `LayoutMenus.Main`...); `TrainControlUI` implements it and the feature holds the window only as its `Main`.  What most of them ask is declared once in `gui.util.FeatureMain`: `getModel` and `frame`, and for a feature that shows or changes the setup `FeatureMain.WithSetup` (FR-364).  `RunGates.Main` stays on the first: the window answers the refusals through `RunGates`.  The window's generated controls are handed over once, after `initComponents()`, in the feature's `Controls` holder (D445 A): `RouteListPanel`, `LayoutMenus`, `AutonomyLifecycle`, `AutonomySettingsTab`, `TimetableTab`, `ReturnHomeController`, `LocomotiveKeyboardPages`. | `regression.testThePackagesKeepTheirLayers` (pin 0), `regression.testTheFeaturesHoldTheirWindow`, `regression.testTheLocomotiveFeaturesHoldTheirWindow` |
| `base.DeviceTile` | A device's picture on screen as the model sees it: `Accessory`, `Feedback` and `Route` take tiles through `addTile(DeviceTile)`; `gui.layout.LayoutLabel` implements it; `DeviceTile.forgetReplaced` drops the tile a rebuilt square replaces, `DeviceTile.updateAll` redraws a device's tiles. | unit `testDeviceTile`, `core.testLayoutTiles.testARebuiltSquareDropsTheLabelItReplaces` |
| `AutonomyEditorPanel.gesture` | Every edit of the setup from the autonomy editor and its windows: `item`, `radio`, a window's press (`pressedFrom`), a diagram click and the keys run their door in it, and it redraws, reads the findings and rebuilds the railway once if the door changed the setup (FR-345).  A door only writes; one that writes and then asks something else announces before it asks. | `ui.testAGestureAnnouncesOnce` |
| `gui.Startup` behind `model.StartUpScreen` | Start-up's Swing (the look, the address question, the busy sign, the main window), each step on the event thread (D447).  `MarklinControlStation` reaches it through the one allowed baseline line. | `regression.testThePackagesKeepTheirLayers` (the allowed line), `regression.testTheStartUpQuestionsAreAskedOnTheEventThread`, unit `testStartup` |
| `LayoutEditor.Main` | The window as the track editor sees it (it extends `gui.layout.DiagramHost`); `LayoutEditorContextMenu` and `LayoutEditorAddressPopup` take it too. | `regression.testThePackagesKeepTheirLayers`, `ui.testTheEditorNamesItsShortcuts` and `ui.testTheTrackEditorByHand` (CLAUDE.md: run both after any `LayoutEditor` change) |
| `EditorAutonomyMode` | The track editor's autonomy mode, package-private in `gui.autonomyeditor`.  The window builds it in `autonomyModeFor` through `AutonomyEditorPanel.forEditor`; the editor sees it only as `LayoutEditor.AutonomyMode`, and the mode sees the editor as `LayoutEditor.ModeHost`.  More of the mode moves out in FR-340. | unit `testEditorAutonomyMode` (its javadoc names the integration claims), `regression.testThePackagesKeepTheirLayers` |

## 4. Where state lives

Only what the code or its comments say.

- **The station and its devices:** `marklin.MarklinControlStation` holds the locomotives, accessories, sensors and
  routes, and saves them to `LocDB.data` (`saveState`).  Its `synchronized` methods take its own monitor;
  `layoutRefreshLock` serializes the layout refreshes, and `autoLayoutLock` guards the running `Layout` reference
  (`getAutoLayout`), apart from the model's monitor so the event thread does not wait behind other work.
- **The running railway:** `automation.Layout`.  Its `synchronized` methods take the one monitor a driving thread holds
  for a whole dispatch, so a call from the event thread freezes the window; every call from a UI class is listed in
  `regression.testNothingOnTheEventThreadTakesTheRailwaysMonitor` with the thread it runs on.  Every running train
  takes the lock of `activeLocomotives` at each sensor, so no thread holds the two together (OB-778).  Flags the driving
  threads read (`running`, `atomicRoutes`, the timetable's) are `volatile`.
- **The autonomy setup:** `automationui.AutonomySession`, one per layout; every edit goes through it and re-derives.
  Every rebuild runs on the event thread; the reduced graph and the indexes it hands out are published through
  `volatile` fields.  The window reaches it through `gui.autonomy.AutonomyRun`, the run's state, which
  `AutonomyLifecycle` holds.
- **The setup on disk:** `automationui.AutonomyCompanionStore`, only the decisions a person made, in the track diagram
  folder: `config/autonomy/setup.json` and one `configuration-<name>.json` per configuration.
- **The window's remaining state:** fields of `TrainControlUI`, among them the keyboard mapping pages, saved to
  `UIState.data` (`BackupAction.DATA_FILE_NAME`).  Its `synchronized` methods hold the window's lock: a method moved out
  keeps a synchronized delegator or takes `synchronized (ui)` (docs/refactoring.md).  State moves to the class that
  uses it (D446 A).
- **Preferences:** `util.Preference` is the defaults registry, every key with its default; nodes come from
  `Util.preferencesFor`, and a test run gets its own node under `traincontrol-test-runs`.  Guards:
  `regression.testTheDefaultsAgree`, `regression.testTheSandboxPutsThePreferenceBack`.  A new run setting (one that every
  railway obeys, like `Layout.COUNT_LATER_SENSORS`) goes in `TrainControlUI.applyRunSettings` (FR-365).

## 5. Where to start

| Job | Where | Test to extend |
|---|---|---|
| A message dialog | `gui.util.Dialogs`, called from the feature | `regression.testEveryDialogHasARealParent`, the feature's own test |
| A menu item | the feature's menu class (`gui.autonomy.AutonomyMenu`, `gui.layout.LayoutMenus`, `gui.locomotive.LocomotiveMenuItems`); the menu bar itself is in the `.form` | `regression.testTheMenuBarIsWired`, `regression.testTheAutonomyAndRoutesMenusKeepTheirWiring` |
| A bundle text in ten languages | `src/org/traincontrol/resources/messages*.properties` through `docs/tools/bundles.py` | `core.testMessageBundles`, `regression.testEveryMessageKeyIsAskedFor`, `core.testMessagesStayShort` |
| A diagram arrow or badge | `automationui.TileAnnotation`, drawn by `gui.layout.LayoutLabel` | `core.testTheArrowsTellTheWholeStory`, `ui.testDiagramLooksRight` |
| Station Settings | `gui.autonomyeditor.StationSettingsWindow`, `StationSettingsForm` | `ui.testStationSettingsWindow` (by methods, never whole), unit `testStationSettingsForm` |
| The autonomy editor | `gui.autonomyeditor.AutonomyEditorPanel`, `EditorAutonomyMode`, `EditorTileMenus` | `ui.testTheAutonomyEditorWearsTheStandard`, `ui.testTheAutonomyEditorsBulkDoors`, unit `testEditorClicks` |
| The track editor | `gui.layouteditor.LayoutEditor` | `ui.testTheTrackEditorByHand`, `ui.testTheEditorNamesItsShortcuts` |
| Routing and path finding | `automation.RouteSearch`, behind `Layout.pickPath` and `isPathClear` | `core.testLayoutPickPath`, `core.testARouteIsFoundPastATerminus` |
| Timetables | `automation.TimetableRun`, `gui.autonomy.TimetableTab` | `core.testLayoutTimetable`, `regression.testTimetableCapture` |
| Return Home | `automation.HomeStaging`, `gui.autonomy.ReturnHomeController` | `core.testHomeStaging`, `ui.testReturnHomeShowsItIsWorking` |
| Starting and stopping autonomy | `gui.autonomy.AutonomyLifecycle` | `ui.testStartingAutonomyFromTheWindow` (by methods, never whole) |
| Sync with the Central Station | `marklin.MarklinControlStation.syncWithCS2`, `gui.locomotive.ManualSync` | `core.testSyncDifferences`, unit `testManualSync` |
| The layout file | `marklin.file.CS2File`, `gui.layout.LayoutFileActions` | `core.testParseCS2Layout`, `regression.testLayoutFolderRobustness` |
| The autonomy JSON | `automationui.AutonomyCompanionStore`; the older single file in `automation.LayoutFile` | `core.testAutonomyDiagramStore`, `core.testAnOldSetupReadsAsItDid`, `regression.testTheImportDoorReadsAnOldFile` |
| Routes | `gui.route.RouteEditorWindow`, `marklin.MarklinRoute` | `regression.testRouteEditorRoundTripCases`, `ui.testRouteEditorValidation` |
| Locomotive settings | `gui.locomotive.LocomotiveSettingsWindow` | `ui.testTheLocomotiveSettingsWindow` |
| A keyboard shortcut | the window or editor that owns the key | `regression.testNoTwoShortcutsShareAKey` |
| Backup and restore | `gui.app.BackupAction`, `gui.app.RestoreAction` | `regression.testBackupArchiveNamesTheLayout` |
| A public API method | `automation.Layout`, `automation.Edge`, `base.Locomotive`, `marklin.MarklinControlStation` (keep every public method: docs/refactoring.md) | `core.testTheApiExamplesRun`, a sample in `src/org/traincontrol/examples` |
| A window test | `test/ui`, with the helpers in `test/support`; `docs/tools/newtest.py` does the bookkeeping | `regression.testEveryTestIsInTheBattery` |
| A unit test | `test/unit`, in the class's package folder for package-private members | `regression.testEveryTestIsInTheBattery` (what a unit test may not use) |
| A new package | `src/org/traincontrol/...`, then a layer in `LAYERS` and a line in section 2 | `regression.testThePackagesKeepTheirLayers`, `regression.testTheArchitectureDocNamesEveryPackage` |

## 6. The model today

Three model classes keep the state and its locks, and hand the work to parts in the same package (FR-343).  A part
holds its owner, is reached through the owner's accessor, and takes the owner's locks, never one of its own.  A public
method Adam declared, or that a document or an example names, is still on the owner.  The parts call each other through
the owner; `regression.testNoSelfRecursiveWrappers` fails on calls that would go round for ever.

**`automation.Layout`**: the running railway's points, edges, journeys, flags and monitor.

| Part | Accessor | What it does |
|---|---|---|
| `RouteSearch` | `routes()` | Finds a train's routes: the path preference, the searches, whether a route is clear |
| `PathLocks` | `locks()` | Sets and locks a route, and the signals that protect standing trains |
| `Journeys` | `journeys()` | Drives a train along its route, and turns it at the end |
| `StandingTrains` | `standingTrains()` | Where each train's body and tail lie, and what they cover |
| `RunControl` | `runs()` | Claims a run, stops it and paces its trains |
| `TimetableRun` | `timetable()` | Records the timetable and runs it |
| `TrainFit` | `fit()` | Whether a train fits a route and the track at its end |
| `LayoutExplanations` | `explanations()` | Why a train cannot start or a station cannot be reached |
| `LayoutFile` | static | The older single file, behind `toJSON` and `fromJSON` |

**`automationui.AutonomySession`**: one layout's setup, from the files to the graph a train runs on: opening, the
rebuild and saving.

| Part | Accessor | What it does |
|---|---|---|
| `SetupStations` | `stations()` | Stations: their flags, presets, train lists and names |
| `SetupTrains` | `trains()` | Trains: where each stands, its facing and its home |
| `SetupLengths` | `lengths()` | Track and station lengths, and Mass Assign Lengths |
| `SetupDirections` | `directions()` | One-way roads and the marks drawn for them |
| `SetupGuards` | `guards()` | Guard and protecting signals |
| `SetupCaptions` | `captions()` | The squares that show a station's name |
| `SetupChecks` | `checks()` | The findings |
| `CoveredSquares` | `covered()` | What standing trains cover and block on the diagram |
| `SessionEdits` | `edits()` | Undo, Cancel, the note a crash leaves, and names carried across a rename |
| `RailwayFold` | `fold()` | Takes the running railway's trains and settings into the setup |
| `SessionImport` | `imports()` | Importing a setup or an older file |
| `SetupMigration` | `migration()` | Older setups brought up to date as they open |

**`automationui.AutonomyCompanionStore`**: the decisions a person made, loaded and saved.

| Part | Accessor | What it does |
|---|---|---|
| `ConfigurationFiles` | `configurationFiles()` | Creating, importing, renaming and deleting whole configurations |
| `PageIndex` | `pages()` | Page ids, and what is kept for pages that are absent |
| `SetupBundles` | `bundles()` | Exporting and importing one configuration |
| `SetupRepairs` | `repairs()` | Renames and renumbers carried into every configuration |
| `EditNote` | `editNote()` | The note of an edit under way |

## 7. Other docs

- `CLAUDE.md` and `AGENTS.md`: the rules for every builder.
- `docs/refactoring.md`: moving code out of a large class, and proving behavior unchanged.
- `docs/UI-standards.md`: fonts, colors and the parts new windows are built from.
- `docs/reference/behaviour.md`: what the railway does and why, area by area.
- `test/README.md`: which test folder a test goes in, and the bookkeeping.
- `docs/reviews/README.md`: how a review round runs; `docs/manual-tests/README.md`: manual tests.
- `docs/RELEASE.md`: cutting a release.
- `Readme.md`, `Changelog.md`, `Automation.md`, `docs/keyboard.md` and `AutomationAPI.md`: for users and API programmers.
