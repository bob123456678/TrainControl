# TrainControl architecture: where the code lives

A map for anyone starting a change cold: which package a change goes in, which layer it may reach, and which door it
must use.  Line counts were measured with `wc -l` on 2026-12-14 (about 170,000 lines of Java in `src/`).
`regression.testTheArchitectureDocNamesEveryPackage` fails when the package list below and `src/` disagree.

## 1. The layers

`regression.testThePackagesKeepTheirLayers` holds these layers, top to bottom:

```
entry     TrainControl (the default package)                       may use everything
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

- `automation` (10 files, 16,056 lines): the railway as a graph for autonomy: points, edges, path finding, locking,
  the driving threads, timetables, Return Home's planner.  `Layout` 9,535, `HomeStaging` 2,010, `Point` 1,252,
  `Edge` 727.
- `automationui` (20 files, 29,092 lines): the autonomy setup built from the track diagram, headless: the setup
  files, the tile graph and its reduction, the arrows and badges, the checks.  `AutonomySession` 10,143,
  `AutonomyCompanionStore` 5,090, `TileGraph` 2,252, `TileAnnotation` 2,043.
- `base` (23 files, 10,428 lines): locomotives, accessories, sensors, routes and their conditions, the track diagram's
  model.  `Locomotive` 1,859, `LayoutDiagram` 1,716, `ConditionOutline` 1,650, `LayoutDiagramComponent` 1,165.
- `base.udp` (1 file, 17 lines): `CANMessage`.
- `marklin` (7 files, 10,263 lines): the Central Station, the model the window drives.  `MarklinControlStation` 5,789,
  `MarklinLocomotive` 1,318, `MarklinRoute` 1,183, `MarklinLocomotiveCsv` 1,052.
- `marklin.file` (4 files, 3,363 lines): reading the station's files and track plans.  `CS2File` 3,129,
  `CS3TrackPlan` 139, `FirmwareVersion` 78.
- `marklin.udp` (3 files, 2,137 lines): the network to the station.  `NetworkProxy` 1,306, `CS2Message` 541,
  `CSDetect` 290.
- `model` (4 files, 590 lines): the interfaces between the model and the window: `ViewListener` 349 (the model as the
  window sees it), `View` 174 (the window as the model sees it), `StartUpScreen` 36, `ModelListener` 31.
- `util` (9 files, 3,351 lines): `JarUpdater` 831, `Util` 825, `SelfUpdate` 641, `ImageUtil` 226; also `I18n` (the
  bundles) and `Preference` (the defaults registry).
- `examples` (3 files, 518 lines): API samples that `core.testTheApiExamplesRun` runs.  `ProgrammaticControlExample`
  291, `FullAutonomyExample` 114, `FeedbackEvents` 113.

`resources` holds the message bundles (`messages*.properties`, nine languages) and `gui.resources` the pictures;
neither holds Java.

### Layer 2 to 4: the shared UI

- `gui.util` (16 files, 1,161 lines): small Swing helpers and the doors of section 3.  `TypedText` 156, `UiStyle` 152,
  `HandPointer` 152, `TooltipText` 95; also `Dialogs` and `SystemClipboard`.
- `gui.widgets` (23 files, 4,235 lines): reusable drawn parts: the tile, switch and train art, `PillButton`,
  `InfoMark`, file choosers.  `RowIcons` 614, `QuickFileChooser` 487, `PositionAwareJFrame` 299, `LoadingSpinner` 279.
- `gui.layout` (14 files, 8,313 lines): the track diagram on screen, its pop-out windows, the layout file actions and
  the Layouts menu; `DiagramHost` is the window as the diagram sees it.  `LayoutLabel` 1,959, `LayoutGrid` 1,511,
  `LayoutFileActions` 1,081, `LayoutMenus` 965.

### Layer 5: the features

- `gui.autonomy` (25 files, 13,087 lines): running autonomy: its start and stop, the tabs, the prompts, Return Home,
  timetables, the train keys on the diagram.  `AutonomyConfigurationsPanel` 1,940, `TailCrossedPrompt` 1,303,
  `AutonomyLifecycle` 1,155, `AutonomyLocomotiveStatus` 916.
- `gui.autonomyeditor` (20 files, 15,896 lines): the autonomy editor and Station Settings.  `AutonomyEditorPanel`
  4,757, `StationSettingsWindow` 1,320, `StationSettingsForm` 1,235, `EditorTileMenus` 991.
- `gui.layouteditor` (9 files, 8,551 lines): the track diagram editor.  `LayoutEditor` 5,419,
  `LayoutEditorSelection` 907, `LayoutEditorAddressPopup` 469, `LayoutEditorContextMenu` 418.
- `gui.route` (7 files, 7,161 lines): the Routes tab and the route editor.  `RouteEditorWindow` 3,130,
  `ConditionTable` 1,420, `RouteListPanel` 1,084, `CommandTable` 754.
- `gui.locomotive` (25 files, 12,448 lines): locomotive settings, functions, pictures, the keyboard pages, the
  selector, the sync windows.  `LocomotiveSettingsWindow` 1,917, `LocomotiveFunctionsTab` 1,397,
  `LocomotiveIconCropDialog` 1,105, `LocomotiveIconActions` 832.
- `gui.accessory` (2 files, 550 lines): the accessory keyboard and its counts export.  `AccessoryKeyboard` 500,
  `AccessoryCountsExport` 50.
- `gui.app` (7 files, 1,901 lines): backup and restore, the log, updates, About, the splash.  `RestoreAction` 532,
  `BackupAction` 408, `LogPanel` 381, `UpdateFlow` 354.

### Layer 6: the window

- `gui` (7 files, 20,528 lines): the main window and what only it may do.  `TrainControlUI` 18,858 (its `.form` holds
  the generated controls), `EditorWindows` 552 (opening the editors), `Startup` 273, `RunGates` 255; also
  `ConnectingNotice`, `WindowSetupHost`, `HoverTooltips`.

## 3. Doors

The single ways in that a rule or a guard requires.  Use the door; never add a second one.

| Door | What goes through it | Guard |
|---|---|---|
| `gui.util.Dialogs` | Every message dialog.  `Dialogs.owner(asked, main)` puts it over the window that asked while that window shows, else over the main window (OB-324, OB-452).  The old `JOptionPane.show` and `new JOptionPane(` calls outside it are pinned at 324 and only go down: when you touch a file, move its calls to `Dialogs` and lower the pin. | `regression.testEditorSurfaceRules.testNewMessageDialogsGoThroughTheHelper`, `regression.testEveryDialogHasARealParent`, unit `testDialogs` |
| `gui.util.SystemClipboard` | The only `getSystemClipboard()` in `src/`: `SystemClipboard.copyToClipboard`.  A test never writes the desktop's clipboard: `support.OwnClipboard` puts a clipboard of the test's own in the door (`take`, then `giveBack` in a finally or an alwaysRun teardown), and a test that touches the real one must be in `docs/tools/serial-lane.txt`. | `regression.testEditorSurfaceRules.testTheSystemClipboardHasOneDoor`, `regression.testEveryTestIsInTheBattery.testEveryTestThatReadsTheDesktopIsInTheSerialLane`, unit `testSystemClipboard` |
| A feature's `Main` | Each feature class declares `public interface Main` with what it asks of the window (`AutonomyLifecycle.Main`, `RouteListPanel.Main`, `LayoutMenus.Main`...); `TrainControlUI` implements it and the feature holds the window only as its `Main`.  The window's generated controls are handed over once, after `initComponents()`, in the feature's `Controls` holder (D445 A): `RouteListPanel`, `LayoutMenus`, `AutonomyLifecycle`, `AutonomySettingsTab`, `TimetableTab`, `ReturnHomeController`, `LocomotiveKeyboardPages`. | `regression.testThePackagesKeepTheirLayers` (pin 0), `regression.testTheFeaturesHoldTheirWindow`, `regression.testTheLocomotiveFeaturesHoldTheirWindow` |
| `base.DeviceTile` | A device's picture on screen as the model sees it: `Accessory`, `Feedback` and `Route` take tiles through `addTile(DeviceTile)`; `gui.layout.LayoutLabel` implements it; `DeviceTile.forgetReplaced` drops the tile a rebuilt square replaces. | unit `testDeviceTile`, `core.testLayoutTiles.testARebuiltSquareDropsTheLabelItReplaces` |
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
  `regression.testNothingOnTheEventThreadTakesTheRailwaysMonitor` with the thread it runs on.  Flags the driving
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
  `regression.testTheDefaultsAgree`, `regression.testTheSandboxPutsThePreferenceBack`.

## 5. Where to start

| Job | Where | Test to extend |
|---|---|---|
| A message dialog | `gui.util.Dialogs`, called from the feature | `regression.testEveryDialogHasARealParent`, the feature's own test |
| A menu item | the feature's menu class (`gui.autonomy.AutonomyMenu`, `gui.layout.LayoutMenus`, `gui.locomotive.LocomotiveMenuItems`); the menu bar itself is in the `.form` | `regression.testTheMenuBarIsWired`, `regression.testTheAutonomyAndRoutesMenusKeepTheirWiring` |
| A bundle text in nine languages | `src/org/traincontrol/resources/messages*.properties` through `docs/tools/bundles.py` | `core.testMessageBundles`, `regression.testEveryMessageKeyIsAskedFor`, `core.testMessagesStayShort` |
| A diagram arrow or badge | `automationui.TileAnnotation`, drawn by `gui.layout.LayoutLabel` | `core.testTheArrowsTellTheWholeStory`, `regression.testTheArrowsKeepTheirAim`, `ui.testDiagramLooksRight` |
| Station Settings | `gui.autonomyeditor.StationSettingsWindow`, `StationSettingsForm` | `ui.testStationSettingsWindow` (by methods, never whole), unit `testStationSettingsForm` |
| The autonomy editor | `gui.autonomyeditor.AutonomyEditorPanel`, `EditorAutonomyMode`, `EditorTileMenus` | `ui.testTheAutonomyEditorWearsTheStandard`, `ui.testTheAutonomyEditorsBulkDoors`, unit `testEditorClicks` |
| The track editor | `gui.layouteditor.LayoutEditor` | `ui.testTheTrackEditorByHand`, `ui.testTheEditorNamesItsShortcuts` |
| Routing and path finding | `automation.Layout` (`pickPath`, `isPathClear`) | `core.testLayoutPickPath`, `regression.testFindRoute` |
| Timetables | `automation.Layout`, `gui.autonomy.TimetableTab` | `core.testLayoutTimetable`, `regression.testTimetableCapture` |
| Return Home | `automation.HomeStaging`, `gui.autonomy.ReturnHomeController` | `core.testHomeStaging`, `ui.testReturnHomeShowsItIsWorking` |
| Starting and stopping autonomy | `gui.autonomy.AutonomyLifecycle` | `ui.testStartingAutonomyFromTheWindow` (by methods, never whole) |
| Sync with the Central Station | `marklin.MarklinControlStation.syncWithCS2`, `gui.locomotive.ManualSync` | `core.testSyncDifferences`, unit `testManualSync` |
| The layout file | `marklin.file.CS2File`, `gui.layout.LayoutFileActions` | `core.testParseCS2Layout`, `regression.testLayoutFolderRobustness` |
| The autonomy JSON | `automationui.AutonomyCompanionStore`; the older single file through `automation.Layout.toJSON` and `fromJSON` | `core.testAutonomyDiagramStore`, `core.testAnOldSetupReadsAsItDid`, `regression.testTheImportDoorReadsAnOldFile` |
| Routes | `gui.route.RouteEditorWindow`, `marklin.MarklinRoute` | `regression.testRouteEditorRoundTripCases`, `ui.testRouteEditorValidation` |
| Locomotive settings | `gui.locomotive.LocomotiveSettingsWindow` | `ui.testTheLocomotiveSettingsWindow` |
| A keyboard shortcut | the window or editor that owns the key | `regression.testNoTwoShortcutsShareAKey` |
| Backup and restore | `gui.app.BackupAction`, `gui.app.RestoreAction` | `regression.testBackupArchiveNamesTheLayout` |
| A public API method | `automation.Layout`, `automation.Edge`, `base.Locomotive`, `marklin.MarklinControlStation` (keep every public method: docs/refactoring.md) | `core.testTheApiExamplesRun`, a sample in `src/org/traincontrol/examples` |
| A window test | `test/ui`, with the helpers in `test/support`; `docs/tools/newtest.py` does the bookkeeping | `regression.testEveryTestIsInTheBattery`, `regression.testSwitchingToACentralStationLayout` |
| A unit test | `test/unit`, in the class's package folder for package-private members | `regression.testEveryTestIsInTheBattery` (what a unit test may not use) |
| A new package | `src/org/traincontrol/...`, then a layer in `LAYERS` and a line in section 2 | `regression.testThePackagesKeepTheirLayers`, `regression.testTheArchitectureDocNamesEveryPackage` |

## 6. The model today

`automationui.AutonomySession` (10,143 lines) and `automation.Layout` (9,535 lines) are the two largest model classes
and are being redesigned (design320, a later release).  Today `AutonomySession` holds one layout's setup from the
files to the graph a train runs on: the store, the tile graph, the reduction and the generated configuration, and the
edits that re-derive them.  `Layout` holds the running railway: its points and edges, where each train stands, path
finding and locking, the driving threads, timetables and the JSON form.  This section will be rewritten when the split
lands.

## 7. Other docs

- `CLAUDE.md` and `AGENTS.md`: the rules for every builder.
- `docs/refactoring.md`: moving code out of a large class, and proving behavior unchanged.
- `docs/UI-standards.md`: fonts, colors and the parts new windows are built from.
- `docs/reference/behaviour.md`: what the railway does and why, area by area.
- `test/README.md`: which test folder a test goes in, and the bookkeeping.
- `docs/reviews/README.md`: how a review round runs; `docs/manual-tests/README.md`: manual tests.
- `docs/RELEASE.md`: cutting a release.
- `AutomationAPI.md`, `Automation.md` and `Readme.md`: for users and API programmers.
