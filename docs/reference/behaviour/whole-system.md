# Things true of the whole system

Part of the behavior reference: [`../behaviour.md`](../behaviour.md) is the index.  Sections keep the numbers and headings they had in the single file, so a citation such as "behaviour.md §5c" still resolves.

## 8. Things that are true of the whole system

### Pages and links

**Pages are SHOWN in the order of the `seite` entries in `gleisbild.cs2`, not by name and not by `.id`** (FR-175). This
replaces Adam's earlier ruling, *"We still order by name"*; his FR-175 answer was *"OK, go for file order."*
`MarklinControlStation.getLayoutList` returns the order the last import read from the index (`layoutOrder`, set where
`syncLayouts` fills the page database, which holds no order of its own), a page the import did not list after those, and
that list is what the window and every menu show, for a Central Station layout too. An id is an identity, not a
position (the autonomy setup is keyed by it, which is why `writeLayoutIndex` keeps each page's id and writes the pages
in the order it is given). The `page=N` line at the top of a page file is preserved exactly as the station wrote it.

**A link goes to a page by the page's ID** (FR-175). Adam: *"each page has an ID, and the ID on the link goes to that
page with that ID. if pages don't have an ID on a remote layout, we number them in the order they appear and use those
IDs."* Page position, name order and display order have no bearing on where a link goes.

- **A layout saved by 3.1.0 writes the ID beside the old number:** `.zielseite=<id>` on the arrow's tile line, and
  `.artikel` still the page's place in the NAME-SORTED list, kept right by every page edit as before, so 3.0.8 reads
  the same layout correctly (3.0.8 carries a key it does not know through load, save and Duplicate; run on `v3_0_8`).
  The cost: the name-sorted repoint stays in the writer.
- **The number is saved beside the ID too** (`.zielartikel`, Adam: *"also save the page no."*). When an arrow's
  `.artikel` no longer matches it, 3.0.8 (which re-picks a page, or deletes one, by `.artikel` alone) or a hand edit
  changed the arrow, and the number wins, read by name order and the ID re-attached. An arrow with an ID and no saved
  number, as dev builds wrote before this, goes by its ID.
- **An arrow with no ID key** (every earlier version wrote only the number) holds a place in the name-sorted list on a
  local layout. It resolves exactly as it always did and `MarklinControlStation.attachLinks` attaches the ID in memory;
  nothing is written until its page is next saved. Two pages sharing the target's ID leave it going by its number until
  the IDs are told apart. Read as an ID instead, all seven of the sample layout's arrows would change aim.
- **A layout from the Central Station:** the arrow's number is the page's ID. A page that states no ID is numbered in
  the order it appears, and pages that share an ID are told apart in memory, by name, the same way at every sync (the
  first by name keeps it, the others take IDs above the highest), because the station's file cannot be written.
  This changes where a station arrow goes when IDs and name positions differ. A copy downloaded to a folder is read as
  a local layout. There is no real station sample with two arrows between pages whose IDs and names sort differently:
  the station case rests on a stand-in.
- **Two pages of a local layout that share an ID** are left alone on read and told apart at the next page edit
  (`writeLayoutIndex`): the page the setup's `pages` map records under the ID keeps it, otherwise the first by name,
  and the others take fresh IDs. Links to the shared ID go to the same keeper before and after.
- **A link to a page that is gone** keeps its ID and says so (tooltip and log); the page coming back with its ID brings
  its links back. An ID that was retired and issued again would revive them, which only happens with no setup to
  remember the highest ID.
- **Labels show the page's name:** "Link to page", the right-click item and the picker. The picker lists pages in the
  order they are shown and hands back the page's ID plus one (0 for no page).

- **The editor's up and down arrows move the selected page** and save at once, as a rename does
  (`LayoutFileActions.movePage`); at the top or bottom the arrow is grayed. **Sort Pages by Name** writes name order
  once, and writes nothing when the pages already are. Both rewrite `gleisbild.cs2` and nothing else, with the writer
  every page edit uses (`writeLayoutIndex`): the order changes, every id and the lines the writer keeps stay, and the
  header block is regenerated, so a `groesse` width a station wrote is dropped, as at every other page edit. Every
  page file and `setup.json` stay byte for byte as they were, and no arrow is re-aimed. A new page, a copy and a combined page go at the end. A Central Station layout cannot be edited, so its
  arrows are refused as other edits are.
- **A layout in name order shows no change**, and 3.0.8, which sorts by name, reads a rearranged layout with every id
  and every arrow as before.

**A page that states no `.id` has id 0.** Adam: *"no .id means id 0 implicitly."* That is the CS2 convention (a key the
station omits carries the zero value) and what the files say: of the index files here, four have a first page with no
`.id`, none states `.id=0`, and the stated ids run consecutively from 1 or 2; on the genuine station export the pages
`0 stationer` .. `7 autonom annotated` have stated ids 1..7. Reading it as the page's POSITION would give two pages one
id, keying both into one space in the autonomy setup.

**A PAGE LINK'S NUMBER IS STILL A POSITION in the name-sorted list on a local layout** (Adam: *"right now, let's make
artikel be the sorted index of the page - which i believe is already how it worked."*), kept beside the ID so that
3.0.8 reads the layout right. So:

- **Every operation that changes the set of page names re-aims the number.** Adding, renaming, duplicating, deleting and
  combining all move the alphabet, and a link follows the page it went to; the ID on it does not change. **Combine is
  covered too**: its copy is written before the re-aim, but the page is then refilled from the corrected sources and
  saved again.
- **An arrow whose page is deleted points at nothing.** Adam: *"set the ID to -1. This shouldn't throw
  any errors, and simply resolve to nothing when clicked. Then, the user can set it to the right page
  on their next edit."* Its number is -1, it keeps the ID, and its tooltip and the log say the page is gone.
- **An arrow may not point at the page it is drawn on.** Adam: *"make sure links can only go to other
  pages, not themselves."* The page being edited is not offered in the list.
- **An unpaired link is not marked on the diagram** (Adam: *"Marking links is not needed since we get error
  messages"*): the setup check's errors say where it is.

**A page whose file will not read keeps its place in the list.** It comes back blank with a text tile at 1,1 saying it
could not be loaded, because the name-sorted list is what an old arrow's number indexes into: a missing page would
re-aim every arrow after it; its own arrows go by their IDs once saved with them. An unhydrated cloud file is enough to cause that. Such a page is never saved, so a blank page is not written over
the file somebody is trying to recover.

**And its autonomy settings are kept, always.** Adam, asked whether the old "these pages
are absent - keep their settings, or were they deleted?" question should be pointed at stand-in pages
instead: *drop it.* Nothing is pruned automatically: a file missing right now is not a page that is gone.
`core.testASetupIsBuiltSavedAndReopenedWhole.testAPageThatWouldNotReadIsNotJudged`: a stand-in must not let a save
judge, and therefore prune, the settings of a page nobody can see. The message says the page is shown blank and that its
file will not be changed until it can be read again; a note on the page says so too.

### The model

- **A square is several Points.** Anything reasoning about "the station" must say which copy it means.
- **`canReverse` is not in the running layout.** Only the setup knows it. **It is a property of the TILE**, not of the
  train: *may a train turn around on this square.* `AutonomyBuilder` splits the square into a plain copy and a turning
  one and never emits the flag, which is why the manual doors read it from the setup. The train's own ability to run in
  either direction is `Locomotive.isReversible` (§3).
- **A route tile carries no track of its own; it conducts what is beside it, like a fixed crossing**
  (OB-160). Adam: *"I am inclined to treat it as a static crossing under the hood"*, and
  *"it just implicitly connects things as if it were a crossing."* Track facing it from two sides is joined through it,
  a straight or a corner; from all four sides it is a crossing, two roads that do not meet. **Two situations are errors
  on the setup's findings list**: track facing it from THREE sides (one arm would be dropped in silence), and two route
  tiles side by side whose run reaches real track (it would splice two lines across diagram with no rails on it). Route
  tiles with no track beside them are a control panel and conduct nothing. **And it takes no length** (5b).
- **Facing is encoded as one-way edges.** There is no direction field on a train's route; the sparse and doubled edges
  *are* the direction.
- **A sensor stays occupied while a train is standing on it.** Adam: *"the sensor
  will remain on while a train is standing there."* So `isPathClear` refuses an edge whose end reports a set sensor, and
  the staging planner refuses a point whose sensor sibling holds a train; because one s88 address is shared by more than
  one Point here (a sensor is not a place key), both refuse the SIBLING square of a standing train as well, the
  refusing direction, and wanted. **The simulation is the odd one out**: `Layout.simAnnounce` and `simClearBehind`
  pulse the feedback, so the railway reads as clearing under a standing train there.
- **Signals and switches are the same device to the protocol, and different things on the railway.** They share one
  address space (a signal and a switch at one address are one accessory, and `accessoryType` only decides the icon).
  Adam: *"they play very
  different roles in what they control; they are just commanded via the same protocol."* Code that looks one up must not
  key on the type, and the diagram must not tell a person the two are interchangeable.

  **One address drawn as a switch and as a signal is one accessory** (OB-405). Every tile at it, on any page, holds the
  database's object and follows its echo; the accessory is never re-created there for a tile of the other kind, so its
  kind and name stay as the database has them. On Adam's layout that is address 131, a turnout on 3 - Top Parking and a
  signal on 5 - Test. At an address with tiles of one kind, a kind changed on the station is still taken. Adam: *"If
  there are 2 tiles with same addr, they should both update."* Red is the turnout's turn and the signal's red, green the
  opposite.
- **Occupancy and reservation are different facts.** A route holds track it intends to use; a standing train covers
  track it is lying on.
- **An accessory record is a counter, not a claim.** Adam: *"there’s no reason to delete
  an accessory, since we just track their actuations; them being in the database doesn’t otherwise
  harm anything."* **Reading one must still not create it**: `getAccessoryState` registers a switch on a miss, right on
  a path about to command it, so route conditions and the keyboard paint use `getAccessoryStateIfPresent`. Creation
  belongs to the path that commands.
- **A speed the railway reports is rounded, not truncated**, so a fine step set from another controller is not lost on
  the way in.

### Loading what a file names

**A configuration that names something the database no longer has loses that one thing, not the
layout.** Adam, on the Load JSON door refusing a whole configuration over one placed train it could not find: *"drop
the train and keep the rest."* Each of these is dropped and named in the log, everything else loads as written, and the
next save writes it back without the dangling name:

- a placed train;
- a home assignment;
- an exclusion from a station;
- a station restriction naming a square (`blockedBy`);
- a locomotive in the run list;
- **a lock edge naming track the file does not contain, and this one loudly.** Adam:
  *"drop the lock edge with a loud log line too."* A lock says two roads are one piece of metal, so if the name is
  misspelt for track that IS there, two trains may now be let onto it. The log line names the track that owns the lock
  and the name that matched nothing, says what that could mean, and says to check the file. The locks beside it are
  still applied.

The legacy importer behaves the same way. A MALFORMED entry is still refused (a lock entry the loader cannot read,
`errorLockEdgeGeneric`, or a placement with no locomotive name, `errorLocomotiveConfigMissingName`): that is a broken
file, not one that has outlived its fleet or its track.

**A Point's name is carried wherever a configuration stores it.** A timetable, a train's road and where the trains stand
all name Points, and a Point is named after its square (the square's name, and a heading where the square is more than
one copy). So a station renamed, or a square given more copies or fewer, carries each to the copy it named:

- every configuration's timetable and roads (the one in use by its build, every other across a rename alone) and, across
  the rebuild the setup's doors make, each train the last run left somewhere, its road and a turn it is owed, to the
  same copy under the square's new name or to the copy facing the same way.
- **By the square, not the name**: a station renamed to the name another has hands that name to the renamed square, so
  each running Point says which square it is a copy of, and a stored name the build now gives another square is traced
  from the square it named. Where no copy of the square faces a train's way there is none to put it on, and the
  direction that would do that is refused while it stands there (6a).
- **The fold reads the running layout the same way**: each running Point is written into the square it says it is a copy
  of, with its copy's facing, so a page ticked out after a run keeps where the run left the trains on it.
- A page renamed, or a square with no name of its own moved on its page, carries the names made from it (*page x,y*)
  into every configuration's timetable and roads; no fold follows a move until the setup is opened again, since the
  running railway still names the squares as they were, nor a square deleted, cut or cleared (the editor's Cancel puts
  back what it removed).
- A move, or a page renamed, moves the squares the railway's Points say they are copies of with the setup's, and a
  Cancel or an undo puts them back, so a carry while a declined edit waits reads each train's square as it now is. What
  the carry remembers of each build moves with a move too, and a Cancel or an undo puts it back with every stored leg,
  so a timetable through stations moved stays on those stations. What the carry remembers is taken as the editor opens,
  so a Cancel after two stations' names were swapped puts every leg back on its station too.
- A piece turned where it stands turns what is kept by side of its square, in every configuration and on the railway:
  the sides closed to arrivals, the facing and the side come in by of the train there, and its home's facing. Four
  turns, or a turn and an undo, are the way back; a straight's second turn is too (OB-689). While the piece lies
  turned, a train's two ways are those of the railway's copies, which turned along. A closed side that meets no track
  stays closed while the piece has it (OB-704). A one-way or closed road turned against other track gives that track no
  direction until the pages are read again, at Save: then the run runs one way, as any other, and the log says so
  (OB-721).
- Track cut on one page and pasted on another brings its settings as on one page (FR-352). Until the paste they stay
  with the squares emptied, which count as there for every save (`AutonomySession.squaresThere`), and the railway folds no
  train meanwhile, as after a move; the editor holds the cut and is asked. Once it is pasted, let go of, or the editor
  closes, the next save tells what no paste took; a station whose empty square is built on is told at once (OB-729), or,
  where a selection is dragged there or a shift closes the gap, which keeps the cut held, once the cut is let go of
  (OB-736). A train whose direction changes meanwhile takes the other way of the piece held (OB-728), but not once its
  empty square is gone. The paste's undo step holds the setup of both pages. What is held after a Discard is what was held when the page's first edit began. A copy brings none. A
  page renamed or deleted from the editor leaves the cut its settings (OB-759); of a page deleted they wait as after a
  shift that closes the gap, so another page action or the autonomy editor, before the paste, lets go of them and says so.
  Names made from its unnamed squares, as in a timetable, follow at the paste (OB-763).
- Cancel also keeps what the railway changed alone while the editor was open (an Auto tab setting, a timetable entry, a
  card's pause), with the legs of a kept timetable carried to the names of the edit's last build (OB-343). That holds
  for a card's pause an editor gesture then overtook, and Cancel asks about the gesture even where it leaves the setup
  as the editor opened it (OB-346). The card's later presses count too: Cancel keeps its last. A Save on the way out
  starts this afresh, so a Cancel after an exit refused later goes back to what was saved.
- Cancel and every Discard put each train back where it stood when the editor opened without changing which way any
  train faces, and send the Central Station nothing: the trains go back in the model alone.
- A station name two pages share is settled over every page, those out of autonomy too, so the plain name does not move
  to the other page while one is out.

**A page ticked out of autonomy keeps its timetable entries** (Adam: *"Just keep the entries, and if a
path is run that contains a point on a disabled page, reject it with an error as we do with other autonomy paths.  Nice
and simple"*). The railway built without the page keeps each entry it cannot build as written: listed like any other
and written back by every fold, whichever door ticks the page, across a restart, or while a page's file has not loaded.
**When a run reaches such an entry it stops there** (trains already under way finish their journeys) **and the window
says which entry and why** (Adam:
*"stop the timetable run upon encountering an invalid path, and let the user know"*): passed over, a train's later
entries would start where it was not. The dialog is shown whatever stop was pressed in an earlier run; a Start Timetable
refused while a Graceful Stop is still being carried out leaves that stop pending. Start Timetable asks where each train
stands of its first entry before the one the run will stop at, and nothing past it. Ticked back in, the page's entries
run again. **Clear clears every entry.** Only a locomotive the database no longer has drops an entry at the load.
`core.testLayoutTimetable`, `regression.testAnEditedPlacementSurvivesTheRebuild`, `regression.testNoSetupEditDuringARun`.

### What waits for a running railway

**A simulation simulates** (FR-267): every simulation is a debug session, and the autonomy setting Simulate follows
it, never saved: ticked in a simulation, unticked otherwise, grayed in both, so no train is sent unsimulated and nothing
asks first. A simulation starts with Echo Sent Commands on (Adam: *"auto-enable echo in simulate too"*), saying so
where it had been turned off; the item stays ticked and grayed. `ui.testStartingAutonomyFromTheWindow`,
`regression.testTheDebugMenuSwitchesTheEcho`, `core.testTheLoaderReadsEveryFileAsBefore`.

**While autonomy runs the Autonomy menu grays what changes the setup** (the configurations, Manage Configurations, the
editor and the pages), each saying why; Autonomy Settings and Documentation stay live (MT-613 and MT-626; Adam: *"why not
grey out the whole menu while running?"*), and the debug export is grayed with the rest, only grayed, as it writes
nothing of the setup (MT-633). Each door that changes the setup still refuses on its own, and the Auto tab's settings
refuse a change while autonomy is busy, Return Home's planning too.
`regression.testNoSetupEditDuringARun.testTheAutonomyMenuIsGreyedWhileAutonomyRuns`.

**While autonomy runs the Layouts menu grays what changes the diagram or the folder**, saying why; opening the folder,
the pop-outs, the picture and the CS3 web app stay live (Adam: *"grey the relevant options, but we need to keep open
CS3 web app available"*). `regression.testNoSetupEditDuringARun.testTheLayoutMenuIsGreyedWhileAutonomyRuns`.

**Closing TrainControl while it drives trains, in any tier, warns and changes no train** (Adam: *"For
simplicity, don't change train state here."*). Keeping TrainControl open is the default, the close presses no Graceful
Stop, and the warning says the trains keep moving with nothing to stop them, and where they are is not saved.
`regression.testNoSetupEditDuringARun.testClosingWhileTrainsRunWarnsAndLeavesTheTrainsAlone`.

**While autonomy is busy the Auto tab grays what waits for the trains** (its settings, Execute Timetable and the capture
toggle, with Activate Routes and its list), each tooltip saying *"Please wait for all active
locomotives to stop."*, whoever grayed it, and gives them back with their own tooltips once the trains have stopped
(Adam: *"Implement the two grey usability fixes"*). Busy is a run, a timetable run, Return Home, a hand dispatch from its
click or a Graceful Stop's coast-down, and Graceful Stop offered; Start's run counts before the railway does. A Start
that starts nothing (every train to run skipped) gives Start back at once, takes Graceful Stop away, and says why. A
click on a grayed setting says nothing and leaves it as the railway has it.
`regression.testNoSetupEditDuringARun.testTheAutoTabIsGreyedWhileAutonomyIsBusy`,
`testARunGreysTheAutoTabAndItsStopGivesItBack`.

**Layouts > Create New Layout waits for autonomy to stop**, as every Layout menu door that changes the diagram does
(MT-141). `regression.testNoSetupEditDuringARun.testCreateNewLayoutWaitsForAutonomyToStop`.

**Which pages autonomy uses is chosen at Autonomy > Pages with Autonomy Enabled**, refused while autonomy runs (MT-141)
and rebuilding the railway after each tick. The Autonomy panel has no Pages dialog of its own.
`regression.testNoSetupEditDuringARun`.

**The Yes to "reloading will stop the trains" stops every train where it is.** Graceful Stop lets each journey finish;
the Yes also counts a stop, which every journey carries from where it was chosen and asks before and after each speed it
writes, so a journey chosen before it sends nothing, a train still claiming its route is given it back unrun, its
switches still to come not thrown, and one reaching its next sensor is not given its speed back. A timetable (Return Home's plan among them) is not started after
it: the Yes and a timetable starting are held apart. A timetable's entries and its own loop count as running until they
leave, and any stop wakes their pauses, so Start cannot come back into a run it would then join. The Yes waits for no
lock a journey holds: it is answered on the window's own thread. `core.testATrainIsDispatchedOnce`.

**Nothing is sent while the track power is off.** Autonomy, Execute Timetable and Return Home wait before they choose a
journey, start a timetable's entry or retry a refused one while the power reads off (cut from the window, by the Central
Station or by a route), and go on when it reads on: the run is not stopped, and the log says once that it is waiting. A
journey still setting its route when the power goes off, or goes off and comes back, is given back unrun: its train is
left where it stood with no speed, the log says so, and the run waits
(`testAJourneyIsNotSetGoingIfThePowerWentOffWhileItsRouteWasSet`, `testAJourneyIsNotSetGoingIfThePowerWentOffAndOnWhileItsRouteWasSet`).
An attempt the power cut does not count against a timetable's entry as a refusal, so it does not end Return Home
(`testPowerCutsDoNotEndAReturnHomeLeg`). A journey that has set off is not touched. The power reads on until the Central
Station says otherwise (at start-up, and always in a simulation without Echo Sent Commands), so a state nobody has
reported never holds a run. Instant Stop is a halt, not a power cut, and autonomy runs on through it (OB-251). A hand
send is not waited for. Start, Execute Timetable, Return Home and a hand send pressed while the power is off, and refused
for nothing else, offer to turn it on (`TrackPower`), after the door's own refusals and questions: after the yes the power
is sent, and once the station confirms it the press is made again from its start, so all but a question already answered is
asked as it is then. If the station does not confirm within 2 s, or another configuration was loaded meanwhile, that is
said and nothing starts. Until then the start is pending, as a pressed Start is (OB-615): the run doors are grayed, and a
Graceful Stop, a power cut or the exit drops it without a word. Only Return Home's plan is worked out after the power is on.
`ui.testStartingWithThePowerOff`,
`core.testATrainIsDispatchedOnce.testAutonomySendsNothingWhileThePowerIsOff`,
`testATimetableStartsNothingWhileThePowerIsOff`.

**A sensor tripped while the track power is off ends the run gracefully** (FR-373; Adam: *"queue then initiate a graceful
stop if sensors are tripped after the power is turned off."*). Any sensor that goes from clear to occupied, by the station's
word or a click on the diagram, with Skip Missed Sensors on or off; not an answer of the station, nor a simulated train's own
sensor. It is Graceful Stop's own stop (`RunControl.stopForATrip`), given at the trip: a train under way finishes once the
power is back, a run with none ends at once, and nothing stays for the next run. The log says why, once. The power's and the
sensors' frames are worked off on one thread, so the order the station said them in decides. Not covered: trains stopped with
the power on, and a hand send without a run.

**Nor does a train still rolling end it** (Adam's ruling D593): for 2 s from the first word of a cut, a sensor that a train under
way waits for now ends nothing, nor does the one it was last counted at (its next axle, `getLatestMilestoneS88`), which
counts nothing either. The journey says which it waits for (`RunControl.isNextOfATrain`): the crossing it has yet to reach, not
the sensor's number, and never past a turn it has yet to make. A journey takes 201 ms to read a contact, so a sensor already
occupied is taken as reached and the one after it as next: two contacts in a row end nothing. A train that stands, its route
being set or turning on the way, waits for nothing. Anything else in those 2 s ends the run, one Skip Missed
Sensors would count included.
`testATrainRollingOntoItsNextSensorAfterTheCutEndsNoRun`, `testEachTrainMayRollOntoItsNextSensorForTwoSeconds`,
`testTheTimeToRollRunsFromTheFirstWordOfTheCut`, `testTheNextSensorOfATrainThatStandsEndsTheRun`.

The claims of the stop itself:
`core.testATrainIsDispatchedOnce.testASensorTrippedWithThePowerOffEndsTheRun`,
`testATrainUnderWayFinishesItsRouteAfterASensorTrippedWithThePowerOff`,
`testASensorAndThePowerCountInTheOrderTheStationSaidThem`, `testAnAnswerWithThePowerOffEndsNoRun`,
`testASimulationsOwnSensorsEndNoRunWithThePowerOff`.

**Outside debug mode the log of a run holds its routes and its trouble** (OB-780; Adam: *"we only want to show to this kind
of info in debug mode"*): each route set off and finished, every refusal, warning and error, and once for each timetable
entry that it has to wait. The steps between (switches set, speeds, points reached, turns, no free path, yielding, a
timetable's waits) go through `Layout.logStep`, which writes in debug mode only. A waiting entry says its reason once,
and again when the reason changes, not at each try (OB-785). `core.testTheLogDuringARun`.

**A dispatch that is refused keeps its own reason** (OB-785): every refusal between the send and the setting off goes
through `RouteSearch.notSent`, which keeps the sentence for the thread that sent the train (`whyRefused`) and logs it. The
hand doors show that sentence, and a timetable's entry writes it itself, so the engine logs an entry's refusals in debug
mode only. The entry's line has the refusal's level (`refusedAt`): a notice for track in use or its own train still
under way, else a warning or an error; after a stop it is the reason alone, as nothing waits any more.
`ui.testAPageWindowsMenuAsksOverIt.testADispatchRefusedIsSaidOverTheWindow`.

**What the station says about a trip is in the log when it changes something** (OB-780, D554 B). From the claim on its route to
its end, a line for the speed, functions or direction of its train and that train's multi-unit, or for a switch or signal
of its route, is left out only when the program's own state already said the same: its own commands come back so, those
given by hand in its window too. What is changed at the station is logged, and so is every line of other trains and
switches. `core.testTheLogDuringARun`.

**An error nobody catches is in the log** (OB-792), whatever thread it ended, the event thread too: `TrainControl.main`
makes `THREAD_ERRORS` the default handler. A second of its kind, thrown at the same line within a second, is on the console only. A program using the
API without `main` keeps its own default handler.
`regression.testTheLogIsStampedAndExports.testAnUncaughtErrorIsLoggedOnceNotForEver`.

**Trains that share track take turns at a minimum delay of 0** (OB-790): a train looks for a route again 250 ms after a trip,
and as long after a look that found none, so the one that waits looks before the one that arrived chooses again. With a
minimum above 0 the two delays set the pace.
`core.testMaxActiveTrains.testTrainsThatShareTrackTakeTurnsWithoutADelay`.

**No new journey starts while a lost connection to a CS3 is replaced** (FR-186). While the station's TCP connection is
being replaced, Autonomy, Execute Timetable and Return Home wait before they choose a journey, as for the power, and the
log says once that they are held and once that they resume. A journey still setting its route when the replacement
begins is given back unrun, a hand send is refused with the reason in the log, and a held send is no timetable attempt.
Journeys already under way carry on. Once TCP is back the hold lasts until every sensor has been asked again, so that no
train is sent into a station that became occupied meanwhile (OB-627, D514 A): about half a second when they answer, and 1 s
after the last query, a little more with many sensors, when one does not. Commands go over TCP meanwhile, and the window no
longer says `Reconnecting...`. A connection lost again during those questions is held as a loss. When TCP does not come
back, and UDP takes over, the hold lasts until the station has answered on UDP and its
sensors have been asked again (OB-625, D509 A):
an answer is a frame with the response bit from the station's own address, received after UDP took over, and the sensors'
two passes end about 2 s later, a little more with many sensors, answered or not. TrainControl pings every 6 s when no window does. A station that
never answers holds new trips until TCP is back or TrainControl is restarted; Stop, Power Off and every other command still go out. Either
hold ends only once every answer received has set its sensor, waiting for that at most 5 s (OB-629). Once
the hold has ended a later silence does not start it again. A CS2, a CS3 on UDP from the start and a simulation are never
held. A hung connection, one that has answered nothing for 3 s since a command was sent, is held only once it is found,
and the station's own routes still fire.
`core.testATrainIsDispatchedOnce.testAutonomyStartsNoRouteWhileTheConnectionIsReplaced`,
`core.testATrainIsDispatchedOnce.testAHandSendIsRefusedWhileTheConnectionIsReplaced`,
`core.testATrainIsDispatchedOnce.testASendWhoseConnectionIsLostWhileItsRouteIsSetIsGivenBack`,
`core.testATrainIsDispatchedOnce.testReturnHomeSpendsNoAttemptOnAHeldSend`, `core.testAutonomyRidesOutADroppedConnection`.

**A CS3 on UDP is tried over TCP again, and changes over only between trips, routes and commands** (FR-370, D587 A). When
the first connection fails, or a lost one falls back to UDP, TrainControl tries again after 5, 10 and 30 s and then every
minute, five times as long apart after a second fall back, and not at all after the third. A try takes nothing from UDP:
a connection is used only once the station has answered a ping on it, no train is on a trip, no route is running and
nothing but pings was sent over UDP for a second; otherwise it is closed again. A train
driven by hand does not hold it back: the connection carries every frame from the station's answer on, so a sensor pressed
while the sensors are asked sets off its route, as during a sync (D139), and only an answer does not. New trips are held
until the sensors have been asked, as after a reconnect, and a trip dispatched just before the change is given back. The
first failure is logged,
later ones are not, and the change is. At the start and at each quick try after a loss, too, a connection is used only
once the station has answered on it, within 2 s of the try; until then UDP carries every command, and what the station
sent on the connection before its answer counts as heard over UDP (OB-854). Known limits: a UDP frame that comes later
than that answer is not heard at all, so a sensor pressed in that moment sets off no route and, with the power off
during a run, does not end the run, and a speed, function, switch, Stop or Go set at the station then is shown wrong
until it next changes (a sensor is not, as it is asked; no train on a trip is touched, as no change happens then); and a
railway a program built for itself, not the one TrainControl has loaded, is not asked about its trips.
`core.testTcpIsTriedAgainLater`.

**A journey asks a CS3 for its route's sensors as it starts and as it ends** (FR-372). Before the route is checked and
locked, the state of each sensor on it is asked for, and the check waits at most 300 ms for the answers; without one it
reads the state it knows. Once the journey has ended, however it did, they are asked again and nothing waits. An answer is
a state, however late it comes and whoever asked: it fires no route, and is no arrival and no progress. It is told from a
press by its frame, whose old state equals its new. That holds for a sensor that has changed since TrainControl started,
as its presses are changes; from another one such a frame is still read as a press. A sensor another train's journey waits
for is not asked, and a state is not applied while a journey waits for the sensor, unless a sync or a reconnect asked for
it during that same journey: theirs brings a train in. A journey asks only sensors that have both changed and answered. A real event after the query beats the answer (OB-418). It is the ask of a
sync and a reconnect, one pass at a time, 5 ms a query: a start whose turn does not come in its 300 ms asks nothing, and an
end asks when its turn comes. The route is claimed first and its sensors are looked at after that, so an answer or a press
that comes as it is claimed refuses the start. Not on a CS2, in a simulated run, or
while a connection is replaced, whose own pass asks every sensor. A state set by a click on the diagram gives way to the station's. `core.testARouteAsksItsSensors`,
`core.testTheSyncAsksTheSensorsTheirState.testASensorAJourneyPutsRightFiresNoRoute`.

**Nothing is held or sent again after a lost connection** (FR-186; Adam: *"I don't think we can do careful resend since
we have to assume we don't know what is going on."*). The handset or another copy of TrainControl may have commanded the
layout since, so a late command could undo a newer one. While the connection is replaced every command goes over UDP at
once; a command that may have been cut off at the drop is counted in the log and never sent again. The lost connection is
reset, so the station drops what it has not read rather than running it late. A Stop, Halt, a train's emergency stop or
a train's speed 0 sent once the connection has answered nothing for 1 s also goes over UDP at once (OB-432), and still on
TCP, so a recovered connection ends at the stop too.
`core.testTheStationIsReachedOverTcp.testAStopOnAnUnansweredConnectionAlsoGoesOverUdp`,
`core.testTheStationIsReachedOverTcp.testASpeedZeroOnAnUnansweredConnectionAlsoGoesOverUdp`,
`core.testTheStationIsReachedOverTcp.testAFrameWrittenBeforeTheDropIsNotSentAgain`,
`core.testTheStationIsReachedOverTcp.testACommandDuringAReconnectGoesOverUdpAtOnce`,
`core.testTheStationIsReachedOverTcp.testAHungConnectionIsResetSoTheStationRunsNothingLate`.

**A switch a journey gave up on is set again by the next one** (OB-567; Adam: *"190 must be retried by B.  the original
command can't be treated as valid.  we also can't expect an echo on the original request if it hadn't arrived after
30s..."*, D320, 2026-12-05). A journey whose switches the station has not confirmed within its wait (30 periods at most
behind a busy station, OB-425) is given up, but the station still carries out the commands it received, in order (D63).
So every switch that journey commanded loses its confirmation: the next journey over it sends its own command and starts
only on an echo that arrives after that command and shows the position it asked for, and gives up as before if none
comes in time. It does not wait for the echo of the given-up command. A journey given back before its train moved, by a
Stop, a power change, a reconnect or the reload's Yes, forgets its switches the same way (D325), and a journey given up
names only the switches it could not confirm. `core.testAutonomyPathValidation.testALateSwitchCommandCannotThrowATurnoutUnderALaterTrain`,
`testAPathThatGivesUpLeavesItsSwitchesUnconfirmed`, `testARetryDoesNotStartOnTheLateEchoesOfTheCommandsItGaveUpOn`,
`testASwitchNoGivenUpPathTouchedStillPassesOnItsLastEcho`, `testAPathGivenBackByAStopLeavesItsSwitchesUnconfirmed`,
`testAFailedPathNamesOnlyItsUnconfirmedSwitches`.

**A switch thrown just before a journey needs it is confirmed only once the station has carried out every throw**
(OB-679). An echo names a position, not a command, and a CS3 sends some twice, so echoes are not counted: each switch
keeps the changes of position TrainControl commanded, by a key, a route or a journey, and the station has not shown yet, and an
echo ends the oldest of them only when it shows that one's position. A repeated command adds none, so a route whose
switches already stand right waits for nothing more. An echo that is lost holds the journey until the station has been
quiet for two periods, once; behind a station busy with other switches the journey is given up at the longest wait, and
60 s after the first change still missing its echo none counts any more, however often the switch was thrown since. Known limits, as before the rule: a throw from the
station's own keyboard or another program is unknown until the station shows it, so a journey can start ahead of one still
queued there; and an echo names no sender, so two or more such throws, there and back, queued ahead of TrainControl's own
there and back, can pass for them. One alone cannot, unless TrainControl threw the switch the same way twice around it.
`core.testAutonomyPathValidation.testASwitchJustThrownIsConfirmedOnlyByItsLastThrow`,
`testALostEchoOfAThrowJustBeforeHoldsThePathOnlySoLong`.

**A short circuit is the track power going off** (OB-426). The station's System Overload is taken as a Stop from the
station: the power reads off, so the rule above holds every new journey, the log names the output that tripped, and a
warning names it once per cut. Go turns the power back on as before. An Overload on any output counts; whether a station
reports one for an output other than the main track is not yet known.
`ui.testAShortCircuitCutsThePower.testAShortCircuitTurnsThePowerOffAndWarnsOnce`,
`ui.testAShortCircuitCutsThePower.testAStopDoesNotWarnButAnOverloadAfterItDoes`.

### Configurations, import and export

**An old autonomy.json goes into the configuration named at the Import prompt** (Adam, choosing between honoring the name
typed and not asking for one: *"(a)"*), created where there is none of that name. It is chosen only while the import
writes into it: the configuration running stays the one in use and the one the next start resumes, whether or not the
reload after the import goes ahead; the imported one is loaded only where nothing was running. The message names the
configuration its trains went into and, where another is in use, where to choose it. It leaves Startup > Load Autonomy
as the operator set it. `regression.testALegacyImportLeavesLoadAutonomyAlone`.

**Once a configuration exists, New Configuration and Save As are the doors to another** (Adam: *"One door: do it"*,
then *"New should create a New, blank setup without locomotives"* and a Save As that duplicates).  New makes a blank
configuration, the stations and settings only.  Save As duplicates the current one, and can replace another saved
configuration after a warning whose default is No, never the one loaded or running.  Add a Configuration is offered
only for the very first.  `regression.testNoSetupEditDuringARun.testManageOffersOneDoorToANewConfiguration`,
`regression.testNoSetupEditDuringARun.testSaveAsReplacesAnotherConfigurationOnlyWhenConfirmed`.

- **Into the configuration in use**: a bundle under that name is refused, and so is a configuration of the older, bare
  shape (the setup folder's own file, or an export from before bundles), with where to choose it once imported under
  another name: each would replace a configuration, and the reload after it captures the running railway straight back
  over it. An old file under that name fills gaps as MT-298 has it and places none of its trains, which its question
  says: what the running layout knows goes into the configuration first, the reload after the import does not capture
  again, and where a train stands on the running railway is the railway's to say (OB-183); the message names the trains
  it did not place, and how to put one down.
- **While autonomy runs every import is refused**, as Delete is, before it asks for a file: into the configuration in
  use the reload's capture would take back what the import brought, and into another the fold after a declined reload
  would read the running railway through names the import had changed. So is every export, before it asks where (MT-601;
  Adam: *"Export should also only be allowed once we are stopped"*), and New Configuration, Save As, Rename and
  Add Configuration, before they ask a name, and with an editor open.
- **At rest**, New Configuration, Save As and Export fold the running railway into the configuration first, so the copy and the
  file have the trains where they are and the settings and timetable as they now run, and the configuration running
  stays the one the next start resumes.
- **No import folds the running layout into the setup while a setup edit a run declined waits for its rebuild**, neither
  the capture first nor the reload; every load then carries each train across from the running layout and lowers the
  flag once a layout carries the edit, and choosing another configuration first carries the one running, which is then
  folded as any configuration left is.
- **A load confirmed while a train is under way** (which holds every point of its path) folds the running layout with
  that train written on one point, the last station on its path whose sensor it has tripped, or where it set off, so the
  Auto tab's settings and a timetable captured this session are kept. The timetable written is the configuration's own,
  not a plan Return Home has borrowed it for; the destination turns the railway has made and not yet written down are
  kept across the load; and a train under way whose last station another has since stopped on is written on the first
  station ahead on its path that it still holds and no other train under way is kept at (or one another is kept at that
  can itself be moved on, along the chain), and no two trains are kept on one square, its copies counting as one.
- **Unload** folds the running layout into the configuration first, as a reload does, so a load after it has the trains
  where the run left them; while a setup edit waits for a load it writes what the railway owns (where the trains stand,
  and the settings and timetable the railway changed) and nothing of the setup's. Unload, and choosing another
  configuration, write the turns the railway owes into the configuration they leave. Unload, a deleted setup and a
  switch of railway forget the railway loaded, so a load after them carries nothing across (a switch only to another
  source, not to the one in use chosen again, the folder the Central Station's layout was downloaded into counting as
  the one in use), and Unload retires the railway it drops, so a train its thread was driving is not driven on. Another
  configuration is not chosen while the one running cannot be used with the edit that waits: the choice is refused, and
  says so, and the one running stays loaded, with its errors where it builds with them, since a setup with errors loads
  so that it can be fixed.
- **No setup edit is made while trains run** (Adam): the diagram's setup menu and its Edit Locomotive are offered only at
  rest and refuse, and say so, when clicked after a run has begun. No train is sent (from the Auto tab either) while the
  editor is open, nor while the diagram reloads after a page door (Duplicate, Add Blank Page, Rename, Delete, Combine
  Linked Pages, the editor's Save and Cancel, counted before the editor closes) until the reset at its end has run, nor
  after the autonomy editor's Save, Cancel or a jump to another page, notice or square until the hand-over behind it has
  run. A discard in the autonomy editor (Cancel's "exit without saving", Discard at a page switch or a jump, or on the
  way out) rebuilds the railway from the restored setup before the window goes, so a door that folds the railway into
  the configuration meanwhile writes the setup as it was. A tail question answered once trains run, and a direction
  change followed once they run, write nothing, so during a run an edit waits only where the run began between an edit
  and its rebuild; at rest one also waits where an edit leaves the setup unable to build (a link unpaired), and the last
  railway that built stays loaded meanwhile (Adam; 6a).

Into a configuration that exists, an old file fills what that configuration does not already say (MT-298), and the door
asks exactly that, *"Fill in what {0} lacks from the file?"*, where a bundle replaces the configuration and asks
to replace it. The question also says that a setting at its default, a home taken off or an emptied exclusion list
counts as not set and takes the file's value (a default is stored as nothing), and that once the configuration has been
loaded each of its stations keeps its own maximum train length, no limit included. A train the configuration already has
standing somewhere is not placed again, and is named in the message; a train that already has a home keeps it, and is
named too; one train in two places refuses the whole configuration. A train the file places faces the way the file ran
it, over the facing the square's last occupant left there; where the file cannot say, the last occupant's stays. A value
the configuration holds is kept, including a station maximum of 0, which a capture writes for every station; whether a
setting at its default should count as set was put to Adam, who kept the gap-fill. A file the import cannot read to its
end leaves the setup as it was: nothing made, chosen or saved.
`core.testASecondImportFillsGapsAndDoesNotOverwrite.testAnImportGoesIntoTheConfigurationNamed`, and
`regression.testTheImportDoorReadsAnOldFile`.
