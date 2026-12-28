# The autonomy editor: a user guide

> **This guide is for TrainControl v3.0.0 and newer.** In v2.8.2 and older, autonomy was a graph built in the Autonomy tab or written in JSON: see **[the guide for those versions](AutomationAPI.md#autonomy-in-v282-and-older)**. To control trains from your own Java program, see **[the Java API](AutomationAPI.md#the-java-api)**.

This guide takes you from a track diagram with nothing set up on it to a layout that runs trains on its own. You do all of it in the **autonomy editor**, on the track diagram itself. There are no files to write.

If you are new to autonomy, read [What you need](#what-you-need), [Getting started](#getting-started) and [Example 1](#example-1-a-shuttle-between-two-stations). The rest is there to look things up in.

**Contents**

- [What you need](#what-you-need)
- [How autonomy works](#how-autonomy-works)
- [Getting started](#getting-started)
    - [Optional settings](#optional-settings)
- [The editor window](#the-editor-window)
- [Saving, canceling, and changing page](#saving-canceling-and-changing-page)
- [Which way trains may run](#which-way-trains-may-run)
- [The right-click menu](#the-right-click-menu)
- [The Station Settings window](#the-station-settings-window)
    - [What is allowed here, and the picture](#what-is-allowed-here-and-the-picture)
    - [Several stations at once](#several-stations-at-once)
    - [The Train Placement tab](#the-train-placement-tab)
- [Bulk Tools](#bulk-tools)
- [Test a Path, Why Not Moving? and One-Way Run](#test-a-path-why-not-moving-and-one-way-run)
- [Keyboard shortcuts](#keyboard-shortcuts)
- [The setup check](#the-setup-check)
- [Example 1: a shuttle between two stations](#example-1-a-shuttle-between-two-stations)
- [Example 2: an oval with a passing loop](#example-2-an-oval-with-a-passing-loop)
- [Example 3: a terminus, and trains that must turn around](#example-3-a-terminus-and-trains-that-must-turn-around)
- [Example 4: a through station that only takes trains one way](#example-4-a-through-station-that-only-takes-trains-one-way)
- [Example 5: one train turns around at a station, the others run through](#example-5-one-train-turns-around-at-a-station-the-others-run-through)
- [Track lengths](#track-lengths)
- [Running and watching](#running-and-watching)
- [Trying it out without a Central Station](#trying-it-out-without-a-central-station)
- [Choosing how trains pick their route](#choosing-how-trains-pick-their-route)
- [Timetables](#timetables)
- [Sending every train home](#sending-every-train-home)
- [Autonomy settings](#autonomy-settings)
- [Configurations](#configurations)
- [When trains will not move](#when-trains-will-not-move)

---

## What you need

**S88 feedback sensors (required).** TrainControl follows your trains by their sensors. Every station needs at least one S88 contact. Three are much better (before the stopping point, at it, and after it), as the train can then slow down before it stops.

**Digital switches where routes divide (required).** Autonomy sets every switch on a train's route before the train leaves, so each one needs a decoder, and its address on the diagram.

**Digital signals (optional).** Trains stop on their sensors, with or without signals. TrainControl sets the signals on a route to green along with its switches. To have a signal turn red for a station, pair the two: see [Optional settings](#optional-settings).

**A track diagram stored on this computer.** Draw it in TrainControl's own editor, or get it from your Central Station with `Layouts` > `Download Central Station Layout Files...`. You cannot set up autonomy on a diagram that is read from the Central Station each time TrainControl starts.

**Locomotives you can already drive from TrainControl.** If you cannot drive a locomotive by hand, autonomy cannot either.

A few kinds of track need care:

- Draw a switch you throw by hand with one of the track editor's *(Static)* switch tiles. Autonomy then runs trains through it only from its legs toward the points. Two `Y Switch (Static)` tiles drawn point to point count as a diagonal crossing.
- Scissor switches and turntables cannot be used by autonomy.
- If a page is only a picture, leave it out with `Exclude Page`.

---

## How autonomy works

**Stations are where trains stop.** Any sensor square on your diagram can be a station. You name it and say whether trains may stop there or only pass.

**The track says where a train may go.** TrainControl traces the track on your diagram and works out the connections. You only close the pieces you do not want used, or that should run one way.

**A train has to start somewhere.** You tell TrainControl which train stands at which station. From then on it keeps track of them.

Once you press start, TrainControl picks a train and a station it can reach, sets the switches and signals on the way, sends the train, and follows it from sensor to sensor until it arrives. Then it picks again.

The pictures in this guide show a small demo layout: an oval with stations Ashby and Bramley, a passing loop with Carlton, and a branch to a terminus, Thornbury.

---

## Getting started

**1. Make a configuration.** Choose `Autonomy` > `Add a Configuration...` and give it a name. A configuration holds one way of running your layout, and you can have [several](#configurations). The sample layout TrainControl creates already has one: if `Load this configuration` is shown above the track diagram, press it, and go on with step 2.

![Step 1: the Autonomy menu, with Add a Configuration... marked](assets/automation/02-add-configuration.png)

**2. Open the editor.** Choose `Autonomy` > `Edit Autonomy on Page`, and pick your page. You can also right-click a square of the track diagram and choose `Autonomy Setup` > `Open Autonomy Editor...`, which opens the editor on that square. The `Edit` button under the diagram opens whichever editor you used last.

![Step 2: Edit Autonomy on Page in the Autonomy menu, with the page to open marked](assets/automation/03-edit-on-page.png)

Stop your trains first: the editor does not open while autonomy or a route is running, and no train can be sent while it is open.

**3. Make the track diagram match your layout.** Choose `Track Diagram` under `Editing` to change the track, and `Autonomy Setup` to come back.

- Draw every switch and every crossing in its real place, and give each switch its real address. If a crossing is missing, autonomy can send 2 trains over it at once.
- Put each S88 contact on the square where it really sits, with its real address. If it is on the wrong square, trains stop in the wrong place.
- After a sync, the log names each switch and signal whose protocol (MM2 or DCC) is different at the Central Station. If the Central Station is right, change it on the diagram.
- If your track runs across pages or through tunnels, right-click each page link and tunnel, choose `Pair with a Link...` and pick the one it leads to. Untick `Autonomy Uses This Link` on a link that is only part of the drawing.

**4. Make your stations.** Right-click each sensor where trains should stop, choose `Station Settings...` and click `Station`. TrainControl asks for a name. For a station at the end of a line, click `Terminus` (see [Example 3](#example-3-a-terminus-and-trains-that-must-turn-around)). Leave the sensors that trains only pass as they are. The station's name appears next to it on the diagram. On an s88 double curve, only the curve with the sensor contact is a station. Trains pass along the other curve without stopping.

**5. Open your switches.** On a new setup, trains can run through a switch only from its single end to its two ends. Right-click any square, choose `Bulk Tools` > `Allow Every Path`, and trains can use every switch both ways. Then close, or make one way, the track they should not use.

**6. Measure your trains and your track (recommended).** Pick a unit and use it everywhere. `Bulk Tools` > `Mass Assign Train Lengths (... missing)...` asks for each train's length, and `Mass Assign Lengths...` for the track's. Without lengths, autonomy cannot tell whether a train fits a station, or how much track it covers while it stands there. [Track lengths](#track-lengths) says what to measure first.

**7. Place your trains.** Right-click the station where a train is standing, choose `Place a Locomotive Here...`, and pick the train in the `Train` list. If it is not listed, choose `Another Locomotive...` at the end of the list. When a locomotive is selected in the main window, the menu has `Place` *train* `Here` for that one, and `Place Another Locomotive Here...` for all others.

**8. Check, save and start.** `Things to look at` lists what is still to be done. When the line under it says the setup is ready to run, press `Save Changes`, then `Start Autonomous Operation` above the track diagram.

You can try all of this [without a Central Station](#trying-it-out-without-a-central-station) first.

### Optional settings

| To... | Do this |
| --- | --- |
| Make track one way, or close it | Click the track in the editor, or right-click it and choose `Trains May Depart...` |
| Have a signal turn red for a station | Pick the signal at `Exit guard signal` or `Entry guard signal` in the station's `Station Settings` |
| Keep a station for parking, where only you and Return Home send trains | Click `Parking` in its `Station Settings` |
| Take a station out of service | Untick both `Trains can stop here` and `Trains can pass through` in its `Station Settings` |
| Keep certain trains out of a station | Use `Allowed trains` under `Advanced` in its `Station Settings` |
| Leave a whole page out | Tick `Exclude Page` in the editor |
| Change delays, speeds, or how many trains run at once | See [Autonomy settings](#autonomy-settings) |

---

## The editor window

![The autonomy editor, its parts numbered from 1 to 11](assets/automation/01-editor.png)

1. **`Editing`** switches between drawing track (`Track Diagram`) and setting up autonomy (`Autonomy Setup`).
2. **The message strip** says what your last click did.
3. **Your diagram.** Click track to set which way trains may run, and right-click any square for everything else.
4. **`Things to look at`** lists what the [setup check](#the-setup-check) has found. Click a finding to go to its square, or double-click it to open that station's `Station Settings`. Type in the `Filter` box to narrow the list.
5. **The status line** says whether the setup is ready to run.
6. **`Check Paths`** has [`Test a Path` and `Why Not Moving?`](#test-a-path-why-not-moving-and-one-way-run). Under it, `Mass Edit...` changes [several stations at once](#several-stations-at-once).
7. **`Page Settings`**: `Exclude Page` leaves this page out of autonomy. To put it back, use `Autonomy` > `Pages with Autonomy Enabled`.
8. **`Visible Elements`** chooses what is drawn (see below).
9. **`Station Labels`** chooses what the station captions show: `Station Names`, `Standing Locs` (the train standing there), `Home Locs` (the station's home locomotive), or `Hide`.
10. **`Track Directions`** chooses which arrows are drawn (see below).
11. **`Save Changes`** and **`Cancel`** close the editor.

| Visible Elements | What it shows |
| --- | --- |
| `Grid`, `Addresses` | The grid, and the addresses of switches, signals and sensors |
| `Track Lengths` | The length you gave each square |
| `Unmeasured Track` | Track with no length yet |
| `Show Trains` | The trains standing on the editor's diagram |
| `Text Labels` | Your own text on the diagram |
| `Grayed-out Icons` | The squares autonomy ignores, grayed out. Unticked, they are left empty |

| Track Directions | What it shows |
| --- | --- |
| `Show All` | Every direction, open and closed |
| `Restrictions Only` | Only the directions you have closed |
| `Allowed Only` | Only the directions trains may run |
| `Hide All` | No arrows |
| `Station Arrivals` | At each station where a way in is closed, an arrow at each end: yellow where trains may arrive, gray where they may not |

The icons under `Page` add, rename, copy, move and delete pages. The `Tools` menu has `Sort Pages by Name`, and `Find a Point...`, which finds a point by its name on any page.

To move a train, drag it from its station to another one. `Cancel` undoes every move.

---

## Saving, canceling, and changing page

There is no undo in the autonomy setup. `Cancel` takes back everything since you opened the editor.

`Save Changes` (Control+Enter) saves the setup and closes the editor. You can save a setup with errors and finish it later, but it will not run. If `Setup changes not applied yet` appears above the track diagram, the saved setup has an error, such as an unpaired page link, and autonomy is still using the last one that worked.

`Cancel`, Escape and the window's close box ask first if you have changed anything. Every train goes back to where it stood when the editor opened, but keeps the way it faces now.

If you change page, or switch to `Track Diagram`, with unsaved changes, TrainControl asks whether to `Save and Continue`, `Discard and Continue`, or `Stay Here`. Clicking a finding on another page takes you there and keeps your changes.

When you change the track diagram later, a square you move keeps its station name, length and directions. A square you delete loses them. Look at `Things to look at` again afterward.

The setup is saved in the layout folder, under `config/autonomy`. Back up the whole layout folder, or use `Back Up TrainControl Data...` in the File menu.

---

## Which way trains may run

Click track to change which way trains may run on it. The message strip says what it is now.

| You click | What happens |
| --- | --- |
| Plain track | The whole run between 2 switches or sensors changes: both ways, one way, the other way, closed, then both ways again |
| A switch, crossing or double curve | The next combination of open sides: all open, each route on its own, closed, then the rest |
| A sensor or station | Its `Station Settings` open. Its arrows are set at `May depart` there |
| A page link or tunnel | Nothing: set the track leading up to it |
| A route button drawn on the track | That square alone changes. One with no track through it is grayed |

Shift+click picks several squares, outlined in orange, so that you can give them all the same `Segment Length...`. Drag a station's caption to move it to another free square on the page.

---

## The right-click menu

The menu shows only what applies to the square you right-click. On the track diagram, the setup items are under `Autonomy Setup`, near the bottom.

While trains are running you can look at a station's settings, but the only thing you can change is whether a train is active, from the track diagram.

### On a sensor or a station

| Item | What it does |
| --- | --- |
| *train* `Is Active` | Untick it to pause the train. Autonomy and Return Home then leave it where it stands. On the track diagram this also works while trains are running |
| `Change Direction (now facing` *East* `)` | Turns the train standing here around. If you are not sure which way it faces, leave it: autonomy corrects it the first time the train runs |
| `Change Arrival Side (now` *West* `)` | Changes the side the train came in by, which is where its tail lies |
| *train*`'s Tail Reaches Back To...` | Sets how far back the train's tail lies, where that matters. `Pick on the Diagram...` lets you click the sensor |
| `Station Settings...` | Opens [the Station Settings window](#the-station-settings-window) |
| `Place a Locomotive Here...` or `Place Another Locomotive Here...`, `Change Train at` *station* `...` | Opens [the Train Placement tab](#the-train-placement-tab), to put a train here or change the one that is here |
| `Place` *train* `Here` | Puts the train selected in the main window here |
| `Remove` *train* | Takes the train off this square |
| `Edit` *train* `...` | On the track diagram: opens the `Autonomy` tab of the train's `Locomotive Settings` |
| `Segment Length...` | Sets how long this piece of track is, in your own units; see [Track lengths](#track-lengths) |
| `Show a Station Name Here...`, `Stop Showing` *station* | Puts a station's caption on this square, or takes it off. Each page shows a station once, so a caption already on the page moves here |
| `Bulk Tools` | See [Bulk Tools](#bulk-tools) |

`Change Direction` and `Change Arrival Side` are grayed or left out where the track gives you no other choice.

### On track, switches and signals

`Trains May Depart...` sets the direction. Plain track and signals have `Both Ways`, `Closed to Trains`, and `One Way, Toward` *a side*. On a switch, tick each side trains may leave by (shown in green), or use `Every Branch of This Switch` to open or close them all. To keep trains off one branch altogether, close the track beyond it. On a crossing you set each road by itself.

`Segment Length...` and `Show a Station Name Here...` work as on a station. Names cannot be shown on switches or signals.

### On a page link or tunnel

| Item | What it does |
| --- | --- |
| `Autonomy Uses This Link` | On by default. Untick it for a link that is only part of the drawing. No trains then use it, and it is grayed on the diagram |
| `Pair with a Link...` | Picks the link this one leads to. Each one flashes on the diagram as you go through the list. Page links pair with page links, and tunnels with tunnels on the same page |
| `Go to the Other End (...)...`, `Unpair This Link` | For a link that is paired |
| `Name...`, `Segment Length...` | The link's name, and the length of track it stands for |

### On text and empty squares

`Show a Station Name Here...` puts a station's caption here. On top of your own text it asks first, as the caption hides the text.

---

## The Station Settings window

![Bramley's Station Settings: its settings on the left; the Presets, the table What's allowed here and the picture of the station on the right](assets/station_settings.png)

Right-click a station and choose `Station Settings...`, or point at it and press Control+O. The window stays open while you work, and shows the next station you right-click.

In the autonomy editor, your changes are saved with the rest of the setup, and the editor's `Cancel` undoes them. When you open the window from the track diagram, each change is saved at once. **No train can start while the window is open from the track diagram.** `Done Editing` closes it.

Rest the pointer on an (i) to read what a setting does.

**Presets** set the most common kinds of station with one click:

| Button | What it is for | `Trains can stop here` | `Trains can pass through` | `May choose this station` | `Changing direction` |
| --- | --- | --- | --- | --- | --- |
| `Station` | An ordinary station | on | on | on | `Never` |
| `Terminus` | The end of a line: every train turns around | on | off | on | `Must` |
| `Parking` | A berth only you and Return Home send trains to | on | off | off | `Must` |
| `Reversing` | A place to turn around, which autonomy does not choose | on | on | off | `May` |
| `Off` | An ordinary sensor that trains only pass | off | on | (left as it is) | `Never` |

**The settings:**

| Setting | What it does |
| --- | --- |
| `Name` | The station's name. Two squares cannot have the same one |
| `Changing direction` | `Never`: trains leave the way they were going. `May`: a train may reverse here and carry on. `Must`: every train turns around here |
| `May depart` | The sides trains may leave by. It does not stop trains arriving from a side. Grayed where the track ends on one side, as trains can only leave the other way |
| `Trains can stop here` | Makes the square a station |
| `May choose this station` | Untick it and autonomy never sends a train here. Return Home and the trips you send by hand still do |
| `Maximum train length` | Longer trains are not sent here. `Any` (or 0, or a blank) means any length |
| `May arrive from` | The sides trains may arrive from and stop. Trains can still run through from a side you untick. One side must stay ticked |
| `Exit guard signal` | A signal that is red while a train stands here, and turns green as it leaves |
| `Entry guard signal` | A signal that turns red when a train arrives, until a route needs it again |
| `Home locomotive` | The train [Return Home](#sending-every-train-home) brings here. `Another Locomotive...`, at the end of the list, opens a list of all your locomotives with a `Find` box |
| `Trains can pass through` | Whether trains may run over the square without stopping |
| `Importance` | Under `Advanced`. Autonomy prefers stations with a higher number. 0 is the default, and a negative number makes the station a last choice |
| `Arrival speed` | Under `Advanced`. Trains arrive at this percentage of their own speed, from 1 to 200 |
| `Allowed trains` | Under `Advanced`. `All except`: the trains you list may not stop here. `Only`: no other trains may |
| `Closed while occupied` | Under `Advanced`. No train is sent here while a train stands at one of the stations you list |

A `*` beside `Advanced` means something under it has been changed.

With both `Trains can stop here` and `Trains can pass through` unticked, the station is out of service: no train can come here, but one that is already here can still be sent out. With only `Trains can stop here` ticked, no trip runs through the station, except on Return Home. A train that stops there does not have to turn around.

**Guard signals.** Click the pencil (from the track diagram, this opens the autonomy editor), then add signals with `Click It on the Diagram` or `Enter Its Address...`. You can enter several addresses, with a protocol after one where it matters (`88 DCC`). A signal is remembered by its address, so if you change the signal's address in the track diagram editor, pick it again here. Do not enter the address of a switch, as the switch would then be thrown as trains come and go; TrainControl warns you if you do. A station that trains reach from both ends can have an exit guard signal at each end.

**Allowed trains.** The pencil opens the list of trains. A train kept out of a station can still run through it, but a train kept out of a sensor that is not a station cannot pass it at all. `Only` with an empty list keeps every train out. Tick `Different per side` to use separate lists for each side trains arrive from. They appear under `Trains can stop here` and `Trains can pass through`, and the red X goes back to one list; [Example 5](#example-5-one-train-turns-around-at-a-station-the-others-run-through) uses them.

### What is allowed here, and the picture

The table `What's allowed here` sums up the settings. It says whether trains can be `Sent here`, `Sent through here`, `Sent from here` and `Turned around here`, `Automatically` by autonomy and `Manually` by you. Rest the pointer on an answer for the reason. `Some trains` means a train has to meet a condition, such as the maximum length. `Sent through here` can say `No` although `Trains can pass through` is ticked, as for Bramley above: autonomy then has no trip that runs through the station. To see the answer for particular trains, click the pencil at `Information for` and tick them. The table goes by the settings only: it does not look at where trains are now.

The picture `On the track diagram` shows the station and the track beside it. You can click it to change the setup:

- Click the station to change `May depart`.
- Click an arrow on the track beside it to change that stretch of track. If the line further along would still block the way you opened, TrainControl asks whether to change the rest of the line too.
- Once you have closed a side under `May arrive from`, an arrow at each end of the station shows where trains may arrive (yellow) and where they may not (gray). Click one to change it.

If a train that comes here would have no way out, a red notice under the picture says so.

### Several stations at once

Press `Mass Edit...` in the editor and click the stations you want to change. Click one again to let it go. `Station Settings` then shows the settings they share, and a change goes to all of them.

![Station Settings for 3 stations picked with Mass Edit...: the green banner names Ashby, Bramley and Carlton, above the settings that can be changed for all of them](assets/automation/17-mass-edit.png)

A warning triangle marks a setting on which the stations differ. Each keeps its own until you change it. Stations that use `Different per side` keep their lists per side, and a change to `Allowed trains` goes to every list under `Trains can stop here`. The name, sides, guard signals and home of a station can only be set one station at a time.

### The Train Placement tab

![The Train Placement tab of Bramley's Station Settings: BR 218 standing there, active, facing West](assets/automation/15-train-placement.png)

| Setting | What it does |
| --- | --- |
| `Train` | The locomotive standing here, or `(none)`. `Another Locomotive...` at the end of the list opens all your locomotives, with a `Find` box |
| `Active` | Untick it to pause the train. From the track diagram this also works while trains are running |
| `Facing` | Which way the train points |
| `Arrived` | Which side it came in by. The track on that side, under the train's tail, stays blocked until it moves |
| `Tail lies` | The last sensor the tail has passed |
| `Locomotive Settings...` | Opens the `Autonomy` tab of the locomotive's `Locomotive Settings`, shown below |

![The Autonomy tab of BR 218's Locomotive Settings: Train Length, Reversible, Active, Facing with the Change Direction button, Location, and the Departure Function and Arrival Function](assets/automation/16-locomotive-autonomy.png)

When you put a train on a station, TrainControl may ask which side it came in by. If you are not sure, take the suggestion.

`Train Length` is the length of the whole train, in the same unit as your track. Tick `Can change direction` if the train can run in both directions. `Facing` shows which way the train points. If that is wrong, click `Change Direction`: it changes at once, without `Save`, and nothing is sent to the locomotive. The button is grayed, with the reason in its tooltip, where the track allows only one way, while trains are running, and while the editor is open. `Location` shows the station where the train stands. To move the train, choose another station there and click `Save`. The list holds only the free stations where a train may be placed, and `Not on the track diagram`, which takes the train off. `Departure Function` and `Arrival Function` are switched as the train sets off and arrives.

---

## Bulk Tools

`Bulk Tools` is at the end of every right-click menu in the editor. On the track diagram it is under `Autonomy Setup`.

| Item | What it does |
| --- | --- |
| `One-Way Run` | Closes a stretch of track to one direction; see [below](#test-a-path-why-not-moving-and-one-way-run) |
| `Name Everything...` | Asks for a name for each unnamed sensor on this page |
| `Mass Assign Lengths...` | Asks for a length for each stretch of track on this page that has none |
| `Mass Assign Station Max Train Lengths...` | Asks for a maximum train length for each station on this page that has none |
| `Mass Assign Train Lengths (... missing)...` | Asks for the length of each train that has none |
| `Clear All Locomotives`, `Clear All Home Locomotives` | Takes every train off the layout, or removes every home |
| `Clear All Track Lengths`, `Clear All Station Max Train Lengths` | Removes the lengths on every page |
| `Allow Every Path` | Opens every switch, and all one-way and closed track, both ways on every page. A switch without an address stays one-way |
| `Home All Trains Where They Stand` | Makes the station each train stands at its home |
| `Place All Trains at Their Homes` | Records each train as standing at its home, and takes trains without a home off. No train moves |
| `Activate All Trains`, `Deactivate All Trains` | Activates every paused train, or pauses every train on the layout |

---

## Test a Path, Why Not Moving? and One-Way Run

Each of these stays switched on until you press its button again, press Escape, or right-click.

**`Test a Path`** shows whether a train can get from one sensor to another. Click the first, then the second. The route there is drawn in yellow and the route back in amber, and the message strip counts the routes. A route in purple is one that autonomy will not take but you can send a train over yourself. Changes you have not saved are included.

![Test a Path from Ashby to Carlton: the route there is drawn in yellow, and the message strip counts the routes](assets/automation/07-test-path.png)

**`Why Not Moving?`** shows why a train is not being sent anywhere. Click the square the train is standing on. For each station, the message strip says whether the train can go there now, can go by hand only, or cannot go, and why. The stations are marked green, purple and gray on the diagram in the same order. This tool reads the setup as you last saved it. It is not available during a run, so stop autonomy first.

![Why Not Moving? on BR 218 at Bramley: it can go to Ashby and Carlton, both marked green with the routes to them in yellow, while Thornbury, where ICE 3 is standing, is gray](assets/automation/08-why-not-moving.png)

**`One-Way Run`** (in `Bulk Tools`) makes a longer stretch of track one way. Click one end, then the other, and choose the direction.

---

## Keyboard shortcuts

These work in the autonomy editor, on the square under the pointer.

| Keys | What they do |
| --- | --- |
| Control+O | Open `Station Settings` |
| Control+S | Name the square |
| Control+H | Open `Station Settings` with the `Home locomotive` list open |
| Control+B | Set the station's `Maximum train length` |
| Control+E | Set the `Segment Length...` of the square, or of every square picked |
| Control+N | `Show a Station Name Here...` |
| Control+V | Put the locomotive selected in the main window here |
| Delete | Take the train off the square |
| Control+F | `Find a Point...` |
| Control+G | Show or hide `Track Lengths` |
| Control+L | Go to the next choice under `Station Labels` |
| Control+D | Show or hide `Addresses` |
| Control+K | Show or hide the `Grid` |
| + and - | Next and previous page |
| Shift+click | Pick a square, or let it go |
| Control+Enter | `Save Changes`, or `Done Editing` in `Station Settings` |
| Escape | Put down a tool. With no tool in use, the same as `Cancel` |

---

## The setup check

The setup is checked as you go. **`Things to look at`** lists what the check finds, on this page first and then on the others.

**`Must be fixed`** (red) means that autonomy will not start and no train can be sent. The most common errors:

| What is wrong | What to do |
| --- | --- |
| A station still has its automatic name | Name it in its `Station Settings` |
| A station's name is shown nowhere, or twice on a page | Right-click a square and choose `Show a Station Name Here...` or `Stop Showing` *station* |
| The same locomotive is on 2 squares | Take it off one of them |
| Two pages share a sensor | Give each its own address, or leave one of the pages out with `Exclude Page` |
| A page link that track runs into is not paired | Pair it, or untick `Autonomy Uses This Link` |
| A switch has no address | Set it in the track diagram editor |
| A train faces a way its square no longer allows | Turn it with `Change Direction`, or place it again |
| A train stands on the curve of an s88 double curve that has no contact | Place it again |
| Trains cannot change direction at the end of a line | Click `Terminus` in the station's `Station Settings` |
| Every train turns around at a station that track reaches from more than one side | Leave only one side ticked under `May arrive from`, or set `Changing direction` to `May` |

**`Warnings`** (amber) do not stop autonomy. Examples are a station that no train can reach, and a train with no length.

**`Worth tidying`** (gray) lists small things, such as a sensor with no name or a station with no guard signal.

The same count is shown above the track diagram. Click it, or `Fix it`, to open the editor on the first finding.

---

## Example 1: a shuttle between two stations

Two stations at the ends of a line, and one train that runs back and forth between them.

```
    [ A ]=========================[ B ]
      s88 1                        s88 2
```

Make the configuration and open the editor as in steps 1 and 2 of [Getting started](#getting-started).

**A. Make station A.** Right-click the sensor square at A, choose `Station Settings...` and click `Terminus`, as the track ends here. Give the station a name.

**B. Make station B.** Right-click the sensor square at B. The open window now shows B, so click `Terminus` again.

**C. Place the train.** Right-click station A, choose `Place a Locomotive Here...` (or `Place Another Locomotive Here...`), and pick the train in the `Train` list. On a new setup it is behind `Another Locomotive...`, at the end of the list. The train must really be standing at A. Then click `Locomotive Settings...` in the same window and tick `Can change direction`, as only trains that can run both ways are sent to a terminus.

![Steps A and C on a station's right-click menu: Station Settings..., and Place a Locomotive Here...](assets/automation/04-station-menu.png)

**D. Save.** Press `Save Changes`, at the bottom right of the editor.

![Step D: Save Changes](assets/automation/05-save.png)

**E. Start.** Press `Start Autonomous Operation`, above the track diagram. The train runs to B, waits a moment, runs back to A, and carries on like that.

![Step E: Start Autonomous Operation, above the track diagram](assets/automation/06-start.png)

**Try this.** Stop autonomy, place a second locomotive at B, and start again. Neither train moves, as a station holds one train at a time and each wants the station the other is on. This is the most common reason a layout does nothing; see [When trains will not move](#when-trains-will-not-move).

---

## Example 2: an oval with a passing loop

Two trains and three stations. In the pictures, A is Ashby, B is Bramley and C is Carlton.

```
       ______________[ A ]______________
      /                                 \
     |                                   |
      \______ _______[ B ]_______ ______/
             \_______[ C ]_______/
```

Make the three sensor squares stations with the `Station` button, choose `Bulk Tools` > `Allow Every Path` so that trains can use the switches both ways, and place a train at A and another at B.

When you start, the train at A goes to C, the only free station. That leaves A free, so the next trip can be the other train's. TrainControl reserves the track of each trip before the train leaves, so two trains never need the same piece of track. With more stations than this, several trains run at once wherever their routes do not overlap.

**Try this.** In the editor, click the track on one side of B until the message strip says it is closed. The track now ends at B, so `Things to look at` lists under `Must be fixed` that a train sent there could never leave. Set `Changing direction` to `Must` in B's `Station Settings`, and the setup can run again. Trains now turn around at B, and those that cannot change direction go to C. Closed track is marked on the diagram when `Track Directions` is set to `Restrictions Only`.

![A run of track closed by clicking it: two red arrows on its square, and the message strip saying it is now closed](assets/automation/09-loop-closed.png)

**Try this too.** Open the track again, and set B's `Changing direction` back to `Never`. In C's `Station Settings`, open `Advanced` and set `Importance` higher than at the other stations. Trains now go to C whenever it is free and they can get there. Two of the [routing rules](#choosing-how-trains-pick-their-route) treat importance differently.

---

## Example 3: a terminus, and trains that must turn around

A terminus is a station where the track ends. A train has to leave it the way it came.

```
    ====[ A ]===========[ B ]===========[ T ]
                                       terminus
```

Right-click T, open `Station Settings...` and click `Terminus`.

![Thornbury's Station Settings: the Terminus button pressed, and Changing direction set to Must](assets/automation/10-terminus.png)

Every train now turns around at T before it leaves, and no train is routed through it. Only locomotives that can run in both directions are sent there: tick `Can change direction` on the `Autonomy` tab of the locomotive's `Locomotive Settings`.

If T is a parking track where trains should not end up at random, click `Parking`. Autonomy then leaves T alone. You can still send a train there (right-click the train on the track diagram, and look under `More Destinations`), and [Return Home](#sending-every-train-home) still parks trains there. If track reaches a parking berth from both ends, leave only one side ticked under `May arrive from`, or the setup check stops autonomy.

---

## Example 4: a through station that only takes trains one way

You may want a station to take trains from one side only, for example because a train arriving from the other side would block a junction.

Right-click the station, open `Station Settings...`, and untick the sides you do not want under `May arrive from`. Trains from those sides can still run through, but they do not stop.

![Bramley's Station Settings with only the east ticked under May arrive from: in the picture, a yellow arrow into the station from the east, and a gray one from the west](assets/automation/11-arrivals.png)

The picture in the window then has an arrow at each end of the station, yellow for the open side and gray for the closed one. To see these arrows on the whole page, set `Track Directions` to `Station Arrivals`. Stations that take trains from every side show none.

---

## Example 5: one train turns around at a station, the others run through

Dunmore is a station on a through line. The locomotive Q should stop there when it comes from the east, turn around, and go back. Every other train should run through without stopping.

```
    ====[ A ]=========[ Dunmore ]=========[ B ]====
        west                                east
```

1. Tick `Can change direction` on the `Autonomy` tab of Q's `Locomotive Settings`.
2. Open Dunmore's `Station Settings...` and set `Changing direction` to `May`.
3. Under `Advanced`, tick `Different per side` at the end of the `Allowed trains` row.
4. Set the lists that have appeared:

| | `Allowed from the east` | `Allowed from the west` |
| --- | --- | --- |
| Under `Trains can stop here` | `Only`, with Q on it | `Only`, with nobody on it |
| Under `Trains can pass through` | `All except`, with Q on it | `All` |

Q is now the only train that may stop at Dunmore, and only from the east. As it may not run through from the east, it has to turn around there. If you leave `Changing direction` at `Never`, autonomy never sends Q to Dunmore, and the setup check warns you.

Q turns around at Dunmore only when autonomy sends it there. Full autonomy never turns a train partway through a trip. Return Home and trips you send by hand may.

---

## Track lengths

Autonomy works without lengths, but then it does not check whether trains fit. With them, TrainControl:

- does not send a train to a station that is too short for it;
- blocks the track under the back of a long train that hangs over the end of its platform;
- does not park a train in a berth where it would stand across a switch;
- does not send a train around a loop if it would meet its own tail;
- does not send a train over another leg of a switch that its cars are still on, whether it has turned around or its route loops back there;
- can release the track behind a moving train, so that more trains run at once (`Atomic Routes` in [Autonomy settings](#autonomy-settings)).

Pick a unit, such as a coach, a foot or 10 cm, and use it for trains and track alike.

| Length | Where you set it | What it means |
| --- | --- | --- |
| Train length | `Train Length` on the `Autonomy` tab of `Locomotive Settings`, or `Mass Assign Train Lengths (... missing)...` for every train | How long the whole train is |
| Segment length | Right-click a square > `Segment Length...` (Control+E), or `Mass Assign Lengths...` for a whole page | How much train fits on this piece of track |
| Maximum train length | `Maximum train length` in the station's `Station Settings` (Control+B) | The longest train you want at this station, even if a longer one would fit |

Tick `Track Lengths` under `Visible Elements` to see the lengths on the diagram, and `Unmeasured Track` to see what is missing.

### What to measure

Measure these, and leave the rest if you like:

1. Every square where trains stop, and the track behind it back to the next switch.
2. The track around any loop that brings a train back onto its own line.

Measure a whole stretch or none of it. A square with no length counts as nothing, so a train can be refused although there is room, and a standing train blocks more track than it covers. If a short train blocks a surprising amount of track, look for a square with no length behind it.

If two sensors sit side by side with no track between them, set that stretch to 0. A 0 counts as measured; a blank does not.

### Examples

**A platform with a switch behind it.** The track from the previous sensor to the platform is 6 long, with a switch in the middle: 3 before it and 3 after.

| Train | What happens |
| --- | --- |
| 3 long | It stops clear of the switch, and other trains can use the switch |
| 6 long | It may stop here, but it stands across the switch. Trains that need the switch wait until it leaves |
| 7 long | It is not sent here, as it does not fit |

**The same track as a parking berth** (`May choose this station` unticked). The train that is 6 long is not sent here either, as it would block the switch for as long as it is parked. To park long trains, measure enough track on the station's side of the switch, or use a platform.

**A long platform for short trains.** The platform is 8 long, but you never want more than 4 there. Set its `Maximum train length` to 4 and leave the track at 8.

A standing train uses the square it stands on first. A train 2 long on a platform square 2 long blocks nothing behind it, and a train 3 long blocks 1 unit of the track behind.

When a train is refused because of a loop, the message gives the longest train that would make it. If part of the loop has no length, the message says how many more lengths are needed. With nothing measured around the loop, the trip is not checked at all.

---

## Running and watching

### Starting and stopping

| To... | Do this |
| --- | --- |
| Start | Press `Start Autonomous Operation` above the track diagram or on the Autonomy tab (the third icon on the left of the main window), or Control+G in the main window |
| Stop | Press `Graceful Stop`, or Control+Q in the main window. Every train finishes its route and stops |
| End a run that will not stop | Choose `Autonomy` > `Force End Autonomy...`. It stops every train and turns the track power off |

`Force End Autonomy...` records each moving train at the station it was heading to, which may not be where it stands. **Check your trains and correct their places on the track diagram before you start again.**

**Stop autonomy before you close TrainControl.** If you close it while trains are running, they keep moving with nothing to stop them, so TrainControl asks first. Where every train stands is saved for the next time.

### On the track diagram

![A running layout: ICE 3 on its way from Ashby to Carlton, the track behind it dark gray and the route ahead blue with white arrows; BR 218 standing at Bramley](assets/automation/12-running.png)

- The route ahead of a train is blue, and the track it has driven and still holds is dark gray. White arrows show which way it is going.
- A small locomotive shows where each train is and which way it faces. Orange shows the track the train covers, once you have set lengths.
- The caption at a train's destination is orange, with the train's name.
- Untick `Autonomy Controls` above the diagram to hide all of this.

The mark on a station's square shows what kind of station it is. In the editor, sensors that are not stations have a smaller mark.

| Mark | What it means |
| --- | --- |
| Circle | Trains do not turn around here |
| Diamond | Trains may turn around here |
| Square | Every train turns around here |
| Blue | Autonomy may choose this station |
| Gray | Autonomy does not choose it (`May choose this station` is unticked) |
| Hollow | It has no name yet |
| White dot in the middle | No train runs through it (`Trains can pass through` is unticked) |
| Orange with an X | Out of service |

With autonomy stopped, you can change most things from here. Changes are saved at once.

- **Send a train:** right-click it and pick a station. The stations autonomy does not choose, such as parking berths, are under `More Destinations`. If the train and the station both allow a change of direction, TrainControl asks "Keep direction?" first. While one train you sent is on its way, you can send others.
- **Move a train without driving it:** point at its station and press Control+X, then point at another station and press Control+V. Delete takes the train off. Control+V also places the locomotive selected in the main window.
- **Show station names:** in the editor, right-click a square next to a station and choose `Show a Station Name Here...`. `Station Labels` in the editor chooses whether the captions show the station, its train or its home locomotive.

If you typed text labels such as `Point:StationName` for an older version, TrainControl turns the ones it recognizes into captions. It keeps a `.bak` copy of the page.

### On the Autonomy tab

The Autonomy tab is grayed until a configuration is loaded. It has the tabs `Autonomous Locomotive Commands`, [`Timetable`](#timetables) and [`Settings`](#autonomy-settings).

![The Autonomy tab while autonomy runs: Graceful Stop, and a card for each train saying where it is and where it is going](assets/automation/13-auto-tab.png)

`Autonomous Locomotive Commands` has a card for each train.

- Double-click a station on a card to send the train there.
- Press the pause button to keep a train where it is. The other trains carry on.
- With autonomy stopped, click "No available paths" to see why the train cannot go to each station.
- `*` after a station marks the start of the timetable, and `-` marks a station that autonomy never chooses for this train. A small house means the train is at home.

### Routes while autonomy is running

A route cannot throw a switch under a running train, or turn a signal green at a platform where a train is standing. If you run such a route yourself, TrainControl asks whether to go ahead anyway. If a sensor sets it off, those switches and signals are skipped and the rest of the route runs. An emergency stop in a route is always sent.

---

## Trying it out without a Central Station

In simulation, trains move on the diagram and nothing is sent to a Central Station. It is a good way to check your setup before you power up the layout.

If TrainControl asks for the Central Station's address when it starts, click `Try a simulation` under the address and go on with step 3. If it already knows an address, start it with a command:

1. Open the folder where you keep `TrainControl.jar`. On Windows, click the address bar of the File Explorer window, type `cmd` and press Enter.
2. Run `java -jar TrainControl.jar 0 debug simulate`. All 3 words at the end are needed. If `java` is not recognized, install Java first ([What you need](Readme.md#requirements)).
3. Press `Simulate Autonomous Operation`, above the track diagram.

To start this way again, save the command in a `.bat` file (`.sh` on Mac and Linux) in the same folder.

TrainControl trips the sensors on each train's route for you, after a random wait between `Minimum Action Delay` and `Maximum Action Delay`. Lower both to go faster, and put them back before you run real trains. A simulation does not show you a dead sensor, a sensor drawn on the wrong square, or a switch that does not move.

**TrainControl saves where the simulated trains finished, but your real trains have not moved.** Before you run real trains again, place each one where it really stands.

---

## Choosing how trains pick their route

`Routing Logic`, on the Autonomy tab's `Settings`, sets how TrainControl chooses when a train can go more than one way.

| Setting | What it does |
| --- | --- |
| At Random, Respecting Importance | Any route, to the most important stations first. This is the default |
| Completely at Random | Any route to any station. Importance is ignored |
| Past the Fewest Stations | The most direct route |
| Past the Most Stations | A route past more stations |
| Over the Shortest Track | The shortest route by [track length](#track-lengths). A section with no length counts as 1 |
| Over the Longest Track | The longest route by track length |
| Across the Fewest Sensors | The route with the fewest sensors |
| Across the Most Sensors | The route with the most sensors |
| Least Recently Visited | The station that has gone longest without a train, so that every corner gets visited |
| Weighing Station Importance Against Distance | A near station can beat a more important one that is far away |

Apart from *Completely at Random* and *Weighing Station Importance Against Distance*, every rule serves the stations with the highest importance first.

The "most" and "longest" rules make a small layout look busier, as trains do not keep shuttling between the same two stations.

---

## Timetables

A timetable records trips and plays them back in the same order. It is on the Autonomy tab's `Timetable` tab.

![The Timetable tab with 5 captured entries](assets/automation/14-timetable.png)

1. **Record.** Press `Capture Locomotive Commands`, then start autonomy or send trains yourself. Press the button again to stop recording. New trips are added to the ones already there.
2. **Edit.** Right-click an entry for `Change Delay`, `Delete Entry`, `Restart Timetable` and `Clear Timetable`.
3. **Play it back.** Put the trains back where they were when you started recording, and press `Execute Timetable`. Each entry starts after the pause you recorded, once its track is free.

If an entry cannot run, for example because its train is somewhere else or its track stays blocked for a few minutes, the timetable stops and says why. When you press `Execute Timetable` again, it carries on with the entries that have not run.

End your recording with every train back where it began, and you can play it again and again.

---

## Sending every train home

`Return Home` on the Autonomy tab, `Return Locomotives Home` on the track diagram's right-click menu, or Control+H in the main window sends every train back to its home station. Stop autonomy first.

A train's home is the station it stood on when the configuration was loaded, unless you choose one at `Home locomotive` in a station's `Station Settings` (Control+H in the editor). `Bulk Tools` > `Home All Trains Where They Stand` sets the homes of all trains at once.

TrainControl works out an order that gets every train home, and moves trains out of each other's way where needed. On a crowded layout this can take up to about 15 seconds before the first train moves. If there is no such order, it says so and nothing moves. Paused trains stay where they are.

If you chose a home while its train was facing a certain way, Return Home also turns the train to face that way. A train that cannot change direction can still have a terminus as its home. Return Home takes it there, but you have to drive it out by hand.

If you have carried the trains home by hand, right-click `Return Home` and choose `Place All Trains at Their Homes`. This records each train at its home without driving anything.

To see the homes on the diagram, set `Station Labels` to `Home Locs`. A caption with white text on dark gray means that the station's home locomotive is somewhere else.

---

## Autonomy settings

These are on the Autonomy tab's `Settings` tab (`Autonomy` > `Autonomy Settings...`). They are saved with the configuration, and cannot be changed while trains are running.

| Setting | What it does |
| --- | --- |
| Minimum and Maximum Action Delay | How long a train waits before it leaves again, in seconds. Each wait is a random time between the two |
| Default Locomotive Speed | The speed of a locomotive that has no preferred speed |
| Pre-arrival Speed Multiplier | How much a train slows down at the last sensor before its station |
| Maximum Active Trains | How many trains autonomy runs at once. 0 means no limit. Trains you send yourself do not count |
| Prioritize Locomotives After | A train that has not run for this many minutes goes first. 0 is off |
| Routing Logic | See [Choosing how trains pick their route](#choosing-how-trains-pick-their-route) |
| Atomic Routes | Ticked, a train holds its whole route until it arrives. Unticked, it releases the track behind it as it goes, so more trains can run. You can untick it only when all your trains, and all the track autonomy uses, have a length |
| Maximum Network Latency | Turns the track power off if the network to the Central Station gets too slow. 0 is off |
| Turn On Functions on Departure | Switches on the locomotive's saved functions as it leaves. To save them, tick `Preset` on the `Functions` tab of its `Locomotive Settings`, or press Alt+S |
| Turn Off Functions on Arrival | Switches all of the locomotive's functions off as it arrives. Untick it to keep the sound on |
| Toggle specified routes | Switches the routes you tick on, and every other route off, whenever this configuration is loaded or a run starts. They stay that way after autonomy stops. Only routes that a sensor sets off can be ticked |
| Simulate | Ticked when TrainControl was started [in simulation](#trying-it-out-without-a-central-station) |

A few more are under `Preferences` > `Autonomy`. They are saved on this computer, for every configuration:

| Setting | What it does |
| --- | --- |
| `Path Integrity Validation` | A train waits until the Central Station has confirmed every switch and signal on its route. If one is not confirmed, the train does not leave, and a message names it. On by default, and best left on |
| `Skip Missed Sensors` | If a sensor misses a train, one further along the route counts for it. On by default (see below) |
| `Show Travel Restrictions`, `Show Allowed Directions` | Draw the red and green arrows on the track diagram |
| `Show Inactive Labels` | Shows the names of stations that autonomy never sends a train to |
| `Gray Station Labels` | Draws the station captions in light gray. Unticked, they are blue |

**Skip Missed Sensors.** With this setting off, a train must trip every sensor on its route in order. If one fails, the train runs on, and TrainControl never sees it arrive. With it on, as it is by default, a sensor further along counts too: the ones before it are taken as passed, and the destination's sensor is the arrival. A sensor does not count if it lies past a place where the train may turn around, if it was already occupied, or if the train's own cars may be standing on it. **It has 2 risks. Untick it if your sensors sometimes trip by mistake:**

- If something else trips a sensor on the route, such as a pushed wagon, TrainControl thinks the train has got that far, and may give the track behind it to another train. Without lengths, the train's own last cars, or those of the train ahead, can do the same. Set the length of every train and all track, so that TrainControl knows how far back each train reaches.
- A train that missed the sensors before its station has not slowed down when it gets there. Leave it room to stop.

**Sensors tripped while the track power is off.** When you put a wagon back on the track, your hand or the wagon can trip a sensor, and TrainControl may take that for a train. So if a sensor is tripped while the track power is off, autonomy, a timetable or `Return Home` stops gracefully: once the power is back, trains under way finish their routes, and no other train sets off. The log says why. A train that is still rolling does not stop the run: for 2 seconds after the cut, the last sensor it passed and the next one on its route do not end it. Any other sensor does, and so does any sensor later on. Check that every train stands where the diagram shows it, then start again. This does not depend on `Skip Missed Sensors`. It does not cover:

- Trains stopped with the track power still on. Turn the power off before you touch the track.
- A train you sent by hand while no run was going.

---

## Configurations

A configuration is one way of running your layout. You can have several, for example with different trains or timetables, and switch between them. Everything is on the `Autonomy` menu, and is grayed while trains are running.

| Item | What it does |
| --- | --- |
| `Configuration (`*name*`)` | Lists your configurations. Pick one to load it |
| `Manage Configurations` > `New Configuration...` | Makes a new one with the same stations and settings, and no trains or timetable |
| `Manage Configurations` > `Save As...` | Copies the one that is loaded, trains and timetable included. It can also replace another one, after asking |
| `Manage Configurations` > `Rename...` | Renames the one that is loaded |
| `Manage Configurations` > `Delete...` | Deletes one. If you have several, it asks which |
| `Manage Configurations` > `Import...`, `Export...` | Reads one from a file, including an `autonomy.json` from an older version, or saves the one that is loaded |
| `Manage Configurations` > `Stop Using Autonomy` | Unloads the configuration, and deletes nothing. `Load this configuration`, above the track diagram, brings it back |
| `Manage Configurations` > `Delete This Layout's Whole Autonomy Setup...` | **Deletes every configuration, and every station name, direction and caption.** The track diagram stays |
| `Pages with Autonomy Enabled` | Chooses the pages autonomy uses |

The configuration you used last is loaded when TrainControl starts. To prevent this, untick `Load Autonomy` under `Preferences` > `Startup`.

| Shared by all configurations | Separate for each |
| --- | --- |
| Which squares are stations, and their names and captions | Where each train stands and faces, and which trains are paused |
| Track directions and lengths | `Changing direction`, `Trains can pass through` and `May choose this station` |
| Page links | Each station's home locomotive, `Maximum train length`, `Importance`, `Arrival speed` and `Allowed trains` |
| `May arrive from`, `Closed while occupied`, and guard signals | The timetable |
| The pages autonomy uses | Everything on the Autonomy tab's `Settings` tab |

**Importing an `autonomy.json`.** Its stations, trains and settings are brought across. Its timetable, its linked routes, and the commands, lengths and locks of its connections are not, and the import lists what it left out. If you import into a configuration that already exists, the file only fills in what is not set there. A setting you left at its default counts as not set.

---

## When trains will not move

Look in these places first:

1. Above the track diagram: a red count means the setup has errors.
2. On the train's card on the Autonomy tab, with autonomy stopped: click "No available paths" to see the reason for each station.
3. In the editor, also with autonomy stopped: [`Why Not Moving?`](#test-a-path-why-not-moving-and-one-way-run) shows the same on the diagram.
4. In the log, which lists each route that sets off or finishes, and every warning and error.

### Nothing is sent at all

| Cause | What to do |
| --- | --- |
| The setup has an error | Click the count above the track diagram, and fix what is under `Must be fixed` |
| The track power is off, for example after a short circuit | Turn it on. A run that was interrupted carries on by itself, unless a sensor was tripped meanwhile: then it usually [stops gracefully](#autonomy-settings) |
| The autonomy editor is open | Press `Save Changes` or `Cancel`. `Go to the Open Editor` in the `Autonomy` menu brings it to the front. While it is open you also cannot sync, link multi-units, or change a locomotive's address or decoder |
| `Station Settings` is open from the track diagram | Close it |
| A route is running | Wait for it to finish. The message names it |
| The connection to the Central Station was lost | See [below](#the-connection-to-the-central-station) |
| Autonomy stopped by itself | A train failed partway, and the message names it. **Check where it really stands, and correct its place on the diagram before you start again** |
| `Maximum Active Trains` is reached | Wait for a train to arrive, or raise it |

### The way is blocked

| Cause | What to do |
| --- | --- |
| Every station is occupied | Take a train off, or make another station. There must be a free station for a train to go to |
| The track is closed | Set `Track Directions` to `Restrictions Only` to see it, or try `Test a Path` |
| A station on the way does not let trains through | Tick `Trains can pass through` there |
| Another train is in the way | A long train at a short platform reaches further back than you may expect. The orange line shows how far; see [Track lengths](#track-lengths) |

### One train is left out

| Cause | What to do |
| --- | --- |
| It is paused, and drawn in gray | Press the pause button on its card again, or tick *train* `Is Active` on the right-click menu |
| Every station it could reach is closed to it | `May choose this station` is unticked there, or `Allowed trains` keeps this train out |
| Only a terminus is within reach | Tick `Can change direction` on the `Autonomy` tab of its `Locomotive Settings`, if it can run both ways |
| It is too long for every station | Check the lengths you have given |
| It faces a way that leads to no station | Turn it around with `Change Direction`, or drive it off by hand. If TrainControl does not let you turn it, open the other side under `May arrive from` first |

### A train does not arrive or does not leave

**A sensor does not report.** With `Skip Missed Sensors` ticked, as it is by default, the train is seen again at the next sensor of its route: read [its risks](#autonomy-settings). If that setting is off, or the sensor is the last one of the route, TrainControl never sees the train arrive, and its track stays reserved. After 5 minutes the log names the train. Click the sensor's square on the track diagram to report the train yourself, and the run carries on. Then push a train over the contact by hand and watch its square to find the fault.

**The Central Station does not confirm a switch.** With `Path Integrity Validation` on, the train does not leave. Check the network connection.

**A switch or signal on the route is not in the database.** The route is not used. Set the address of its square in the track diagram editor.

### The connection to the Central Station

While the Central Station does not answer, `Reconnecting...` is shown at the lower right of the main window.

- Trains already on their way carry on, and no new trips start.
- A CS3 is connected over TCP. If the connection drops, TrainControl sends commands over UDP while it tries to get TCP back.
- New trips, and routes set off by a sensor, start again once the state of every sensor has been read.
- On a CS3, TrainControl also asks for the state of a route's sensors before each trip and after it, in case a message was lost. A sensor you clicked on the track diagram, to occupied or to clear, then goes back to what the station says. This is so for each sensor that the station has reported a change of, and has answered for, since you started TrainControl.
- The log says how many commands may not have arrived. They are not sent again.
- If the first try to connect over TCP fails, or TCP does not come back, TrainControl uses UDP and tries TCP again now and then. It changes to TCP only while no train is on a trip and no route is running, and, if a sensor can set off one of your routes, only while every train you drive yourself stands. It stays on UDP after the third loss. The station line on the keyboard tab shows which one is in use. Over UDP TrainControl does not notice if the connection is lost again, so restart it when you can if it stays there.
- If the Central Station does not answer at all, check the network cable, and that CAN broadcasting is on in its settings.
