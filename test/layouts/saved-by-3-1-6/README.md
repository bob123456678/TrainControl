# saved-by-3-1-6

**`single-switch`, as 3.1.6 saves its guards by address (FR-326)**, for opening in an older build.  The same topology,
page, names and addresses as `single-switch`, whose README states them, plus one signal off the track.

- A signal at `2,5`, address 81 (`artikel=162`), joined to nothing.
- `Approach` (`3,3`) has two exit guards: the signal at `2,5`, picked on its square, and address 88, typed, on no
  square.  The square list older builds read (`stationSignals`) holds the first; `stationSignalAddresses` holds both.

`docs/tools/old-setups.sh --opens-in v3_1_5` runs `core.testAGuardSavedByAddressOpensInAnOlderBuild` in the older
build over these files, then reads back what that build saved.

## Not invariants

- **Lengths, train placements and locomotives.**  A test sets them itself.

## Used by

- `core.testAGuardSavedByAddressOpensInAnOlderBuild`
- `ui.testTheLocationInLocomotiveSettings`
