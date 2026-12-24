# single-switch

**A turnout with two routes through it**, on one page, drawn as one row with a branch that curves away
north.

    y=2                                       bogen  BranchPlatform  buffer
    y=3   buffer  WestEnd  ──  Approach  ──  SWITCH  ──  MainPlatform  buffer

The switch's toe faces WEST, so a train coming from the approach may take either arm and a train coming
back from either arm trails through it. That is the shape this scenario exists for: **two logical routes
over one piece of metal**, which is what lock edges are, and which no hand-built fixture in this suite
has ever had. `test/README.md` recorded that gap as MON-C17 to C21 before a defect walked through it.

It also produces something else the suite has never had by hand: **a split square**. Trains arrive at
`Approach` from both sides, so the builder emits it as two Points sharing one block — `Approach
(eastbound)` and `Approach (westbound)`.

## Invariants — a test may rely on these

- **The page** is `1 - Junction`, page id `1`.
- **The topology** above: four feedback sensors, one `linksweiche` at `5,3` whose trailing direction is
  opened in `setup.json` (a switch defaults to base-to-forks, and an unopened one makes this a one-way
  railway with half the edges missing).
- **The station names**: `WestEnd` (`1,3`), `Approach` (`3,3`), `MainPlatform` (`7,3`),
  `BranchPlatform` (`6,2`). All four are stations.
- **The s88 addresses**: WestEnd 10, MainPlatform 12, BranchPlatform 14, Approach 16. The switch is
  accessory address 1 (`artikel=2` in the file, which the parser halves).
- **The three stub ends are termini** — `WestEnd`, `MainPlatform` and `BranchPlatform` carry
  `mustReverse` in `configuration-Main.json`, because that is what a buffer stop is. Without it an
  unmarked dead end is a trap: the builder emits a plain copy with no way out, and the railway is
  one-way.
- **What it builds to**: 4 reduced points, 5 Points, 6 edges.

## Not invariants — set these in code

- **Lengths.** No tile in this scenario has one. A test that needs measured track calls
  `session.setTileLength(tile, n)` itself. Adam's rule: *"hand-authored for topology, lengths in code."*
- **Train placements and locomotive properties.** Nothing stands anywhere here and no locomotive is
  named. A test creates its own (`model.newMM2Locomotive`) rather than borrowing one from the real
  database — two tests broke on 2026-09-09 for borrowing a real locomotive's length.
- **Priorities, homes, exclusions, timetables, globals.** The configuration is empty of them
  deliberately.

## Used by

- `core.testACoveredSwitchClosesTheOtherRoad`
- `core.testALongTrainIsOfferedNothingOnAOneUnitRailway`
- `core.testATrainIsJudgedOnlyWhereItStops`
- `core.testACompulsoryTurnIsChosenLikeAnyOtherStation`
- `core.testAShutStationIsOneAutonomyWillNotChoose`
- `core.testTwoCentralStationMultiUnitsShareAMember`
- `regression.testTheDiagramCeiling`
- `regression.testALocalLayoutNeverWritesAutonomyJson`
- `regression.testTheAutonomyMenuLinksItsDocumentation`
- `regression.testTheAutonomyEditorKnowsWhichSquare`
- `regression.testTheDebugMenuSwitchesTheEcho`
- `regression.testTheVisibleElementsHeadingIsSpacedLikeTheOthers`
- `core.testAFailedDispatchSaysWhichKindItWas`
- `regression.testTheRouteHighlightAsksWhatATileIs` - for the address COLLISION built into the
  invariants above: WestEnd is s88 10 and the turnout is accessory 1, so "accessory 10" is an
  address nothing here answers to as an accessory and one that a sensor does (MT-462)
- `core.testTheArrowsTellTheWholeStory` - for the switch's two roads under one toe (OB-351)
- `ui.testReturnHomeSetsTheSwitchesOnTheWayHome`
- `ui.testOpenLayoutLeavesTheOldTrainsBehind`
- `ui.testTheTrackEditorByHand` - the track editor driven by its keys, menu and mouse, read back from the saved page
- `ui.testADiagramClickAsksFirst` - the turnout clicked on the diagram with the power off, and a signal added in the
  sandbox copy protecting MainPlatform
- `core.testARunLeavesItsStateBehind` - a simulated run and a Return Home over the switch, read afterwards (FR-136)
- `ui.testTheAutoTabSaysWhyATrainWaits`
- `ui.testTheAutonomyEditorsBulkDoors`
- `core.testATrainMustStopAndCannotPassThrough`
- `core.testWhichTrainsKeepsOneList`
- `ui.testTheKeyboardAsksDuringAnAutonomyRun`
- `ui.testAPageWindowsSquaresAskOverIt`
- `ui.testTheLocomotiveDoorsAskOverTheirWindow`
- `ui.testATimetableEntryKeepsItsSquaresThroughRenames`
- `core.testStandingRulesAnswerAsTheDoorsDo`
- `ui.testPageLinksGoByPageId`
- `ui.testAShortCircuitCutsThePower`
- `ui.testTheWindowShowsTheConnection`
- `ui.testTheLogTabScrollsSideways`
- `core.testATimetableAtRunTime`
- `ui.testTheAutoTabKeepsItsCards`
- `ui.testTheSyncAsksAboutRenamedLocomotives` - a rename from the Sync table with a train standing at MainPlatform
- `core.testTrainsBySide`
- `ui.testAllowedTrainsPerSide`
- `core.testStandingRulesForChosenTrains`
