# The Java API, and autonomy in TrainControl v2.8.2 and older

This page has 2 parts:

* **[The Java API](#the-java-api)** is for v3.0.0 and newer: control your locomotives, switches and signals from your own program, change the autonomy setup, or let trains run on a railway described in code.
* **[Autonomy in v2.8.2 and older](#autonomy-in-v282-and-older)** describes the graph, the JSON file and the Autonomy tab those versions used.

To set up autonomy in v3.0.0 or newer without programming, see [the autonomy editor guide](Automation.md).

# The Java API

## What a program can do

* Drive locomotives, switch their functions, set switches and signals, and wait for S88 sensors.
* Run the routes stored in TrainControl.
* Change the [autonomy setup](#changing-the-editors-setup-from-a-program) you see in the autonomy editor.
* Describe [a railway in code](#building-a-railway-in-code) and let its trains choose their own routes.

## Your first program

This program connects to the Central Station, sends a locomotive off, and stops it at the sensor with S88 address 1.  Save it as `FirstProgram.java` in the folder with `TrainControl.jar`, and put in your own IP address, locomotive name and sensor.

```java
import org.traincontrol.marklin.MarklinControlStation;

public class FirstProgram
{
    public static void main(String[] args) throws Exception
    {
        MarklinControlStation data = MarklinControlStation.init("192.168.1.10", false, false, true, false);

        data.getLocByName("BR 64").lightsOn().setSpeed(40).waitForOccupiedFeedback("1").stop();

        System.exit(0);
    }
}
```

You need a JDK (Java 8 or newer).  To compile and run the program:

```
javac -cp TrainControl.jar FirstProgram.java
java -cp "TrainControl.jar;." FirstProgram
```

On Mac and Linux, write `TrainControl.jar:.` in the second line.  Close TrainControl first, as only one program on a computer can be connected at a time.

The values given to `init` are the Central Station's address, whether to simulate it, whether to open the TrainControl window, whether to turn the power on, and whether to log extra details.  To try a program without a Central Station, open the station as [`SimulatedStation`](test/examples/SimulatedStation.java) does.

`MarklinControlStation` is your gateway to the locomotives, switches, signals, sensors and routes.  The examples on this page call it `data`.  Two things to know:

* A `waitFor...` or `delay` call holds up your program until it is done.  To control 2 trains at once, give each its own thread.
* This page, [Automation.md](Automation.md) and the example programs show what is meant for your programs.  Other public classes and methods may change without notice.

For details of a class or method, read the Javadoc comments in the source.

## Example programs

* [`ProgrammaticControlExample.java`](src/org/traincontrol/examples/ProgrammaticControlExample.java): most calls for locomotives, switches, signals, sensors and routes, each with a comment.
* [`FeedbackEvents.java`](src/org/traincontrol/examples/FeedbackEvents.java): sets signals and switches as trains reach sensors.
* [`FullAutonomyExample.java`](src/org/traincontrol/examples/FullAutonomyExample.java): the [railway in code](#building-a-railway-in-code) below.
* [`traincontrol_python_example.py`](src/org/traincontrol/examples/traincontrol_python_example.py): the API from Python (Jython).

The folder [`test/examples`](test/examples) has short programs, each for one job:

* [`KnowYourStation`](test/examples/KnowYourStation.java): lists the locomotives, shows how fast the station answers, switches the track power and reads the stored routes.
* [`DriveALocomotive`](test/examples/DriveALocomotive.java): sets direction, speed, lights and other functions, and keeps and restores favorite settings.
* [`SwitchesSignalsAndSensors`](test/examples/SwitchesSignalsAndSensors.java): sets switches and signals by name and by address, reads sensors, and stores and runs a route.
* [`BuildAGraph`](test/examples/BuildAGraph.java): builds, changes, saves and reloads a railway in code.
* [`RunTrainsOnAGraph`](test/examples/RunTrainsOnAGraph.java): lets that railway drive a train, follows it, and changes the timetable it recorded.
* [`ReactToEvents`](test/examples/ReactToEvents.java): switches something or starts a stored route when a train trips a sensor.
* [`ConfigureAutonomy`](test/examples/ConfigureAutonomy.java): changes the autonomy setup and its configurations.

Running one of these 7 by itself is safe, as it uses a simulated station.  To use one on your railway, call its `run` method with the station you get from `init`.

**Caution:** the sensors, addresses and the "Example train" in them are invented.  On a real railway they drive whatever locomotive has that address and throw those switches, and `KnowYourStation` cuts the track power.  Replace them with your own first.

## Changing the editor's setup from a program

*Since v3.1.6.*  `data.getAutonomySetup()` returns the setup the autonomy editor uses.  Change it, then call `save`.

```java
AutonomySetup setup = data.getAutonomySetup();
setup.station("Ashby").setMaxTrainLength(30);
setup.station("Ashby").setPreset(StationPreset.TERMINUS);
setup.setDefaultLocSpeed(40);
setup.save();
```

The classes are in `org.traincontrol.automationui`.  The examples below use these imports:

```java
import org.traincontrol.automation.*;
import org.traincontrol.automationui.*;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory;
```

**Names.**  Use a station's name as the editor shows it.  Upper and lower case count as the same.

**With the TrainControl window open,** the setup is the one the window uses, and `save` also updates the running railway.  The window may save your changes with its own before you call `save`.  You can call the setup from any thread.

**Without a window,** the setup is read from the layout folder on your computer, and `save` writes it there for the next start of TrainControl.  Each call of `getAutonomySetup` reads the files again, so keep the setup you got, change that one, and save it.  After loading another layout, call `getAutonomySetup` again.

**Errors.**  Reading always works while a setup is loaded.  Changes can throw:

* `IllegalStateException` while the autonomy editor, the track diagram editor or `Station Settings` is open, while `Locomotive Settings` has unsaved changes on its `Autonomy` tab, or while trains are running.  You also get it if the layout is not on your computer, or if a station you hold no longer exists.
* `IllegalArgumentException` for a bad value, or an unknown station, page or locomotive.
* `IOException` if a file can't be read or written.

The message is the one the editor would show.  The setup does not ask the editor's follow-up questions, such as whether to move a home locomotive, so check with the `get` calls first.

Opening a setup from an older version may update and save it at once, as the editor does.

### A station's settings

These are the rows of [`Station Settings`](Automation.md#the-station-settings-window).  Each `set` call has a `get` call to match (`setTurning` has `getMayTurn` and `getMustTurn`, and `setStopsAndRunsThrough` has `getStops` and `getRunsThrough`).

| Call on `setup.station("Ashby")` | What it sets |
| --- | --- |
| `setPreset(StationPreset.TERMINUS)` | One of the presets: `STATION`, `TERMINUS`, `PARKING`, `REVERSING_POINT` or `OFF` |
| `setStopsAndRunsThrough(true, false)` | Whether trains can stop here, and whether they can pass through |
| `setTurning(true, false)` | Whether trains may change direction here, and whether they must |
| `setMayChoose(false)` | Whether full autonomy may choose this station |
| `setMaxTrainLength(30)` | The longest train, or 0 for any |
| `setPriority(2)` | Its importance.  Higher is preferred, and negative makes it a last choice |
| `setSpeedPercent(80)` | The speed of arriving trains, from 1 to 200 percent |
| `setHome("BR 111")` | Its home locomotive, or `null` for none |
| `setArrivalAllowed(Side.E, false)` | Whether trains may arrive from a side (`N`, `E`, `S` or `W`).  The last side can't be closed |
| `setUnavailableWhileOccupied(names)` | The stations that make this one unavailable while a train is there |
| `setAllowedTrains(WhichTrains.BLACKLIST, names)` | Which trains can stop here: `ALL`, all but the `BLACKLIST`, or only the `WHITELIST` |

Add a side to set `Allowed trains` for each side trains arrive from.  The second value is `false` for trains that stop and `true` for trains that run through:

```java
AutonomySetup.Station ashby = setup.station("Ashby");
ashby.setAllowedTrains(WhichTrains.BLACKLIST, Arrays.asList("BR 111"));
// Only these trains may stop here when arriving from the east
ashby.setAllowedTrains(Side.E, false, WhichTrains.WHITELIST, Arrays.asList("ICE", "BR 103"));
setup.save();
```

`getWhichTrains` and `getTrainList` read the setting back.

### Guard signals

Give a guard signal by its address:

```java
AutonomySetup.Station ashby = setup.station("Ashby");
ashby.addExitGuard(88);                                       // MM2, unless the signals drawn with address 88 are DCC
ashby.addEntryGuard(89, Accessory.accessoryDecoderType.DCC);
boolean removed = ashby.removeExitGuard(87);                  // false if no exit guard was on 87
List<String> exits = ashby.getExitGuards();                   // "88", or "88 DCC" for a DCC one
setup.save();
```

`clearExitGuards()` and `clearEntryGuards()` remove them all.  A signal can't be added twice, or as both the exit and the entry guard of one station.  If an MM2 and a DCC guard share an address, name the protocol when you remove one: `removeExitGuard(88, Accessory.accessoryDecoderType.DCC)`.

### Autonomy settings

These are the [autonomy settings](Automation.md#autonomy-settings) of the configuration in use.  Each has a `get` call to match, or `is` for the ones that take `true` or `false`.

| Call on `setup` | What it sets |
| --- | --- |
| `setMaxDelay(10)`, `setMinDelay(2)` | How long a train waits before it leaves again, in seconds.  The minimum can't be above the maximum, so to raise both, set the maximum first.  Use a minimum of at least 1, or a waiting train may never get its turn |
| `setDefaultLocSpeed(40)` | The speed of locomotives without a preferred speed, from 1 to 100 |
| `setPreArrivalSpeedReduction(50)` | The speed on the approach, from 1 to 100 percent of the train's speed |
| `setMaxActiveTrains(3)` | How many trains may run at once, or 0 for no limit |
| `setPrioritizeAfterMinutes(10)` | After how many minutes a waiting train goes first, or 0 for never |
| `setPathPreference(Layout.PathPreference.BALANCED_PRIORITY)` | [How trains pick their route](#path-preference) |
| `setAtomicRoutes(false)` | Whether a train holds its whole route until it arrives.  With the window open, `false` is refused while any track or train has no length |
| `setMaxLatency(500)` | Turns the power off when the network is slower than this while trains are running, in milliseconds.  Below 100 turns the check off.  Only the TrainControl window makes this check |
| `setTurnOnFunctionsOnDeparture(true)`, `setTurnOffFunctionsOnArrival(true)` | Whether functions are switched as trains leave and arrive |
| `setActivateRoutes(true)`, `setActivateRouteIDs(Arrays.asList(4, 7))` | Which routes are switched on with this configuration.  Every other route is switched off |

`isSimulate()` tells you whether the railway running in the window is simulated.

### Names and pages

*Since v3.1.7.*

```java
AutonomySetup.Station ashby = setup.station("Ashby");
ashby.setName("Ashby Junction");
if (!ashby.hasCaption()) ashby.showCaption();     // show its name on the track diagram
setup.station("Shed").removeCaptions();           // take a name off the track diagram

for (String page : setup.getPageNames()) System.out.println(page + ": " + setup.isPageEnabled(page));
setup.setPageEnabled("Yard", false);              // as with Exclude Page in the editor
setup.save();
```

`getStationNames()` lists the stations and other named squares.  A name another square has is refused.  `showCaption` is refused where there is no room for the name.  A station you rename, or set up with `setPreset` or `setStopsAndRunsThrough`, shows its name if there is room.

### Bulk tools

*Since v3.1.7.*  These do what the editor's [`Bulk Tools`](Automation.md#bulk-tools) do, without asking first.  Each returns how many squares or stations it changed.

```java
int opened = setup.allowEveryPath();   // every switch, and all one-way or closed track, open both ways (a new setup's switches are one-way)
setup.clearEveryTrackLength();
setup.clearEveryMaxTrainLength();
setup.clearEveryHome();
setup.homeEveryPlacedTrain();          // each train's square becomes its home
setup.clearEveryPlacement();           // take every train off the setup
setup.save();
```

After `clearEveryPlacement`, `save` also takes the trains off the running railway.

### Links

*Since v3.1.7.*  Links and other squares are named by their page, column and row, as in the editor's messages: `"1 - Main 14,5"`.

```java
String link = "1 - Main 14,5";
setup.setLinkName(link, "To the bottom");
System.out.println(setup.getLinks() + ", paired with " + setup.getLinkPartner(link));
setup.setLinkUsed(link, false);    // autonomy leaves this link and its partner alone
setup.unpairLink("1 - Main 0,0");
setup.pairLinks("1 - Main 0,0", "1 - Main 3,6");
setup.save();
```

`getLinks()` lists links and tunnels.  Pair a link with a link, or a tunnel with a tunnel on the same page.  Pairing switches both on.  `getLinkName` and `isLinkUsed` read a link's settings.

### One-way runs and May depart

*Since v3.1.7.*  `setOneWayRun` lets trains run between 2 squares only from the first toward the second, and returns how many squares changed.  It is refused if no track joins them.

`May depart` is set for each road through a station.  `getRoads()` lists the roads by their 2 ends.  Give `setDepartToward` a road's 2 ends and the end trains leave by, or `null` for both ways.

```java
setup.setOneWayRun("1 - Main 21,14", "1 - Main 17,14");
AutonomySetup.Station c = setup.station("BottomMainC");
for (List<Side> road : c.getRoads()) System.out.println(road + " departs " + c.getDepartToward(road.get(0), road.get(1)));
c.setDepartToward(Side.E, Side.W, null);   // both ways again
setup.save();
```

### Track lengths

*Since v3.1.7.*  `getPiecesNeedingALength` gives the steps of `Mass Assign Lengths` on a page: each piece of track without a length, then its switches together, then its crossings.

```java
for (AutonomySetup.Piece piece : setup.getPiecesNeedingALength("1 - Main"))
{
    piece.setLength(piece.getKind() == AutonomySetup.PieceKind.TRACK ? 10 : 3);
}
setup.save();
```

A piece of track's length is shared over its squares.  Each switch (`SWITCHES`) and crossing (`CROSSINGS`) gets the whole length.  A length is from 0 to 999.  `getSquares()` lists the squares, and `getFrom()` and `getTo()` give the ends of a piece of track.

### Pausing a train

*Since v3.1.7.*  This is the train's `Is Active` tick.  It also works while trains are running, and is saved at once.

```java
setup.setLocomotiveActive("BR 111", false);
System.out.println(setup.getPausedLocomotives());
setup.setLocomotiveActive("BR 111", true);
```

### Deleting a locomotive

Stop autonomy first.  `deleteLoc` takes the locomotive out of your database, and `locDeleted` takes it off the railway.

```java
Locomotive loc = data.getLocByName("BR 111");
data.deleteLoc("BR 111");
Layout railway = data.getAutoLayoutIfLoaded();    // null if no configuration is running
if (railway != null) railway.locDeleted(loc);
```

For a [railway in code](#building-a-railway-in-code), call `locDeleted` on your own `layout`.

Without the window, also call `data.saveState(false)`, or the locomotive is back the next time.  The setup still names it until TrainControl next loads that configuration.  To clear its home at once, call `setHome(null)` on the station and `save`.

### Configurations

*Since v3.1.7.*  Each of these calls saves your changes first, and is itself saved at once.

```java
System.out.println(setup.getConfigurationNames() + ", in use: " + setup.getActiveConfiguration());
setup.saveConfigurationAs("Weekend");        // a copy with its trains and timetable
setup.newConfiguration("Blank");             // a copy without them
setup.renameConfiguration("Weekend", "Sunday");
setup.exportConfiguration("Sunday", new File("Sunday.json"));
setup.deleteConfiguration("Sunday");

int filled = setup.importConfiguration("Monday", new File("Sunday.json"));   // how many settings it filled in
setup.setActiveConfiguration("Monday");
```

* If the window is running a configuration, that one stays in use after a copy or an import.  Otherwise the new one is in use, and your next calls change it.
* `setActiveConfiguration` loads the configuration if the window is open.  Without the window, TrainControl loads it the next time it starts.
* An import leaves out locomotives that are not in your database, and writes its messages to the log.  It does not read an `autonomy.json` from an older version.  Import that in TrainControl with `Autonomy` > `Manage Configurations` > `Import...`.

### The timetable

The timetable belongs to the railway running in the window.  `data.getAutoLayoutIfLoaded()` returns that railway, or `null` if there is none.  Get it again after `setup.save()`, which builds a new one.  For a [railway in code](#building-a-railway-in-code), use your own `layout`.  Change the timetable only while no trains are running.

```java
Layout railway = data.getAutoLayoutIfLoaded();
for (TimetablePath entry : railway.getTimetable())
{
    System.out.println(entry.getLoc().getName() + ": " + entry.getStartName() + " to " + entry.getEndName());
}
TimetablePath second = railway.getTimetable().get(1);
second.setSecondsToNext(30000);              // start 30 seconds after the first entry starts
railway.resetTimetable();                    // Restart Timetable
railway.removeTimetableEntry(1, second);     // Delete Entry
```

* `setSecondsToNext` takes milliseconds, despite its name.  The first entry never waits.
* `emptyTimetable()` empties the list.
* Your changes are kept in the configuration when the window next saves it, or when you call `setup.save()`.

## Building a railway in code

You can also describe your layout to TrainControl in code and let its trains run.  Such a railway is separate from the autonomy editor, and is not drawn on the track diagram.

Only one railway can run.  Building or loading another one, also in the TrainControl window, ends this one for good.  So keep your `layout` and call its methods.  Don't call `data.getAutoLayout()`, which builds an empty railway if none is loaded.

The only hardware requirement is that you have feedback modules (S88 sensors) configured at your stations.  The minimum is one S88 per station, but we recommend having sensors before, at, and after the stopping point for the smoothest and most versatile operation.

### Sample layout

Let's consider a minimal layout with two stations.

![Sample layout](assets/sample_layout.gif?raw=true)

### Basic automation

With this simple setup, we could run the trains with the following logic:
* The locomotive at station 1 departs and stops once it arrives back at station 1
* The locomotive at station 2 departs and stops once it arrives back at station 2
* Rinse and repeat

The code below implements this logic, along with some additional commands to turn on light and sound functions (and is itself a great example of using the API):

```java
while (true)
{
    // Fetch the locomotive at Station 1
    data.getLocByName("Loc1")
            // Flip some signals
            .setAccessoryState(1, Accessory.accessoryDecoderType.MM2, true)
            .setAccessoryState(2, Accessory.accessoryDecoderType.MM2, false)
            // Turnout
            .setAccessoryState(10, Accessory.accessoryDecoderType.MM2, true)
            // Wait 2-20 seconds
            .delay(2,20)
            // Turn on locomotive sound and lights
            .setF(3, true)
            .lightsOn()
            // Start rolling
            .setSpeed(40)
            .waitForOccupiedFeedback("3")
            // Signal should now be red
            .setAccessoryState(1, Accessory.accessoryDecoderType.MM2, false)
            // Slow down
            .setSpeed(20)
            // Stop the locomotive when it arrives at the station
            // (S88 address 1)
            .waitForOccupiedFeedback("1")
            .setSpeed(0);

    // Fetch the locomotive at Station 2
    data.getLocByName("Loc2")
            // Do not proceed unless Loc1 is at its station
            .waitForOccupiedFeedback("1")
            // Flip some signals
            .setAccessoryState(1, Accessory.accessoryDecoderType.MM2, false)
            .setAccessoryState(2, Accessory.accessoryDecoderType.MM2, true)
            // Go straight
            .setAccessoryState(10, Accessory.accessoryDecoderType.MM2, false)
            // Wait 2-20 seconds
            .delay(2,20)
            // Turn on locomotive sound and lights
            .setF(3, true)
            .lightsOn()
            // Start rolling
            .setSpeed(40)
            .waitForOccupiedFeedback("3")
            // Signal should now be red
            .setAccessoryState(2, Accessory.accessoryDecoderType.MM2, false)
            // Slow down
            .setSpeed(20)
            // Stop the locomotive when it arrives at the station
            // (S88 address 1)
            .waitForOccupiedFeedback("2")
            .setSpeed(0);
}
```

Unfortunately this approach makes the behavior of the trains entirely predictable (and therefore boring!).  It is also difficult to run trains at the same time, unless they are blocked by signals (which is unnatural).

### Smart automation

How can we make things more dynamic?  The `Layout` class lets us represent the layout as a graph, so that we do not need to define the route or command sequence for any locomotive.  Instead, each locomotive figures out what route to follow, and keeps running routes that are free.

We define a point for each station and for every other S88 feedback sensor, and then we connect them with edges.  The graph below corresponds to the sample layout from the previous example.

![Sample layout represented as a graph](assets/graph.png?raw=true)

Both routes share the edge from "Main Track" to "Pre Arrival", so the two trains can't run at the same time, and therefore can't crash.  You can also think of edges as "blocks".

This graph can then easily be translated into code (the full example is in [`FullAutonomyExample.java`](src/org/traincontrol/examples/FullAutonomyExample.java)).  The edges also list accessory commands, which set turnouts and signals before a locomotive runs along that edge.

```java
// Initialize the graph
Layout layout = new Layout(data);

//
// Define our stations and shared track segments
//
layout.createPoint("Station 1", true, "1");
layout.createPoint("Station 2", true, "2");
layout.createPoint("Pre Arrival", true, "3");

// The train cannot stop here, but we create an extra point so that both routes share a common edge
layout.createPoint("Main Track", false, null);

//
// Define our edges (stations/points connected to each other, and switch/signal commands needed to make those connections)
//
// The addConfigCommand API provides sanity checks for conflicting commands so that a path that includes opposite settings for the same accessory would never be chosen
layout.createEdge("Station 2", "Main Track").addConfigCommand("Signal 2", GREEN);
layout.createEdge("Station 1", "Main Track").addConfigCommand("Signal 1", GREEN);

layout.createEdge("Main Track", "Pre Arrival");

layout.createEdge("Pre Arrival", "Station 1").addConfigCommand("Switch 10", TURN).addConfigCommand("Signal 1", RED);
layout.createEdge("Pre Arrival", "Station 2").addConfigCommand("Switch 10", STRAIGHT).addConfigCommand("Signal 2", RED);

// From here, all we need to do is place our locomotives on the layout and tell them to run!

layout.getPoint("Station 1").setLocomotive(data.getLocByName("SNCF 422365"));
layout.getPoint("Station 2").setLocomotive(data.getLocByName("140 024-1 DB AG"));

//
// Now we can run the locomotives!  Each runs at its preferred speed (saved with the locomotive), and
// the layout automatically chooses and executes an available route, one journey after another.
// Warning: setPreferredSpeed changes the stored preferred speed of these locomotives, and the TrainControl
// UI saves it with its database.
//
data.getLocByName("SNCF 422365").setPreferredSpeed(30);
data.getLocByName("140 024-1 DB AG").setPreferredSpeed(50);
layout.setLocomotivesToRun(Arrays.asList(data.getLocByName("SNCF 422365"), data.getLocByName("140 024-1 DB AG")));
layout.runLocomotives();
```

Set a preferred speed for each locomotive, as above.  A locomotive without one is not started.

You can also set *optional* pre-departure, pre-arrival, and post-arrival callbacks to turn on functions and lights as desired.  In these lambda functions, `loc` is a reference to the locomotive itself.

```java
data.getLocByName("SNCF 422365").setCallback(Layout.CB_ROUTE_START, (loc) -> {loc.lightsOn().delay(1, 3);});
data.getLocByName("140 024-1 DB AG").setCallback(Layout.CB_ROUTE_START, (loc) -> {loc.lightsOn().delay(1, 3).toggleF(11);});

data.getLocByName("SNCF 422365").setCallback(Layout.CB_PRE_ARRIVAL, (loc) -> {loc.toggleF(3);});
data.getLocByName("140 024-1 DB AG").setCallback(Layout.CB_PRE_ARRIVAL, (loc) -> {loc.toggleF(3);});

data.getLocByName("SNCF 422365").setCallback(Layout.CB_ROUTE_END, (loc) -> {loc.delay(1, 3).lightsOff();});
data.getLocByName("140 024-1 DB AG").setCallback(Layout.CB_ROUTE_END, (loc) -> {loc.delay(1, 3).lightsOff();});

// Progress through intermediate stations
data.getLocByName("140 024-1 DB AG").setCallback(Layout.CB_ROUTE_PROG, (lc) ->
{
    for (Edge e : layout.getActiveLocomotives().get(lc))
    {
        if (!layout.getReachedMilestones(lc).contains(e.getEnd()))
        {
            ((MarklinLocomotive) lc).getModel().log("UPDATE: Loc " + lc.getName() + " is at " + e.getStart());
        }
    }
});
```

A callback runs on the train's own thread.  A standing train leaves once it is done, but a moving train rolls on, and TrainControl only looks for its next sensor after the callback.  So keep `CB_ROUTE_PROG` and `CB_PRE_ARRIVAL` short.

Setting a callback replaces the one before.  To take one off, set one that does nothing, `(loc) -> {}`, and not `null`.

`layout.applyDefaultLocCallbacks(loc)` sets callbacks that turn on the locomotive's departure and arrival functions for a moment.  To switch the functions preset in the TrainControl UI, use these instead:

```java
Locomotive train = data.getLocByName("SNCF 422365");
train.setCallback(Layout.CB_ROUTE_START, (loc) -> {loc.applyPreferredFunctions().delay(1, 3);});
train.setCallback(Layout.CB_ROUTE_END, (loc) -> {loc.delay(1, 3).functionsOff();});
```

When the code in `FullAutonomyExample.java` is executed, the following things will happen:
* For both locomotives, the graph will try to pick a path to an unoccupied destination station, as long as that path is not blocked by other trains.
* Since the paths are mutually exclusive, only one locomotive will be allowed to proceed.  All graph edges in that locomotive's path will be locked.
* That locomotive will run from its station to "Pre Arrival" and stop there, because a path can't return to where it started.  The path is then unlocked.
* That same locomotive will then run from "Pre Arrival" back to its original station, since the opposite station is occupied.  The other locomotive can't go to "Pre Arrival" while the first one is there.
* Once the first locomotive reaches its original station, its path is unlocked.
* This process will repeat, with one of the two locomotives being chosen to run.

If you want to try this out for yourself, be sure to change the locomotive names to ones on your layout (as configured in the CS2/CS3).

A few additional notes:
* Each locomotive must already be set to go in the direction modeled in the graph (i.e., forward).  You can also set this in the code by calling `Locomotive.setDirection`.
* `layout.stopLocomotives()` lets each train finish its journey and then stops.  `layout.stopEveryTrainWhereItIs()` stops them all at once.  Each train then still holds its route.  To go on, call `layout.runs().endTheStoppedJourneys()` and wait until `layout.isRunning()` is `false`.  Each train then counts as standing at the last point it passed.  If that is not a station, send it on with `executePath`, as `runLocomotives` starts trains only from stations.
* `layout.setMaxDelay(10)` and `layout.setMinDelay(2)` set how long a train waits before it leaves again, in seconds (default 1 to 5).  To raise both, set the maximum first.  Use a minimum of at least 1, or a waiting train may never get its turn.
* Upon reaching the second-to-last point in its path, each locomotive's speed is halved to make for a more natural stop.  Change this with `layout.setPreArrivalSpeedReduction` (default 0.5, or 50%.  Above 0 and up to 1.00, where 1.00 means no reduction).  The more S88's you have, the better!

### Improving the layout

How could this layout be modified to be a bit more exciting?  Suppose we wanted to allow trains to arrive at the opposite station.
To accomplish this, we can make "Main Track" a valid station (second argument to `true`) with an S88 sensor (hypothetically at address 4), by changing the line that creates it:

```java
layout.createPoint("Main Track", true, "4");
```

With this setup, a train at "Station 1" or "Station 2" could go to "Main Track" after the other train reaches "Pre Arrival".  Two trains can't head for "Main Track" at the same time, because only one train can be sent to a point.

But the graph doesn't know about tracks that cross or touch without sharing a point.  One solution is to add an imaginary point that both routes share, as "Main Track" was in the first graph.  Alternatively, we can list additional edges that should be locked whenever an edge is chosen.  If the two edges into "Main Track" crossed each other:

```java
layout.getEdge("Station 1", "Main Track").addLockEdge(
    layout.getEdge("Station 2", "Main Track")
);
layout.getEdge("Station 2", "Main Track").addLockEdge(
    layout.getEdge("Station 1", "Main Track")
);
```

Do this for every crossing on your layout.

### Settings and JSON

`layout.toJSON()` writes the railway to JSON, and `Layout.fromJSON(json, data)` reads it back.  The format is the one [v2.8.2 and older](#autonomy-in-v282-and-older) used, and its keys and settings still apply here.  Only `maxLatency`, `activateRoutes`, `activateRouteIDs`, `turnOnFunctionsOnDeparture` and `turnOffFunctionsOnArrival` do nothing on a railway in code.  Since v3.0.0 there are some more keys:

| JSON key | Where | What it sets |
| --- | --- | --- |
| `pathPreference` | Top level | How trains pick their route (see below) |
| `pausedLocomotives` | Top level | The names of the paused locomotives |
| `autoDestination` | Point | `false` keeps full autonomy from choosing the station |
| `protectingSignal`, `entrySignal` | Point | Its exit and entry guard signals: one name, or a list |
| `blockedBy` | Point | The stations that make this one unavailable while occupied: one name, or a list |
| `excludedLocsMode` | Point | `"whitelist"` makes `excludedLocs` the only locomotives allowed, instead of the ones kept out |

<a id="path-preference"></a>The values for `pathPreference`, and for `Layout.setPathPreference`, are `RANDOM` (the default), `RANDOM_ANY_STATION`, `FEWEST_STATIONS`, `MOST_STATIONS`, `SHORTEST_LENGTH`, `LONGEST_LENGTH`, `FEWEST_POINTS`, `MOST_POINTS`, `LEAST_RECENTLY_VISITED` and `BALANCED_PRIORITY`.  [Choosing how trains pick their route](Automation.md#choosing-how-trains-pick-their-route) explains each one.

To see the graph TrainControl builds from your track diagram in this format, use `Autonomy` > `Export Raw Graph as JSON (Advanced Users)` in the menu bar.  You can't run autonomy from that file.

### Sending trains home

These calls do what `Return Home` does.  Trains must be stopped first.

* `layout.setHomeLocomotive("Station 1", "BR 111")` sets a station's home locomotive, and `null` removes it.  Set one for each locomotive.  One without goes back to where it stood when you last called `setHomeLocomotive` or `clearHomeLocomotives`.  `clearHomeLocomotives()` removes them all, and `hasHomeLocomotives()` tells you whether there are any.
* `layout.triageReturnToHome()` tells you why there is nothing to do, or returns `null` if there may be moves, and `layout.planReturnToHome()` works out the moves.
* `layout.loadReturnToHomeTimetable()` puts the moves in the timetable in place of your own, and `layout.executeTimetable()` runs them.  It returns once every train has arrived, or `false` if one could not go on.

Keep your own timetable first, and put it back afterwards:

```java
List<TimetablePath> own = new ArrayList<>(layout.getTimetable());
if (layout.loadReturnToHomeTimetable().isPossible()) layout.executeTimetable();
layout.setTimetable(own);
```

### What changed in v3.0.0

If you have a program or an `autonomy.json` written for v2.8.2 or older:

* A point's home locomotive (`getHomeLoc` and `setHomeLoc`) is a `Locomotive`, no longer a name.  `importRoutes` returns how many routes it imported, and `Layout.getPossibleEdges` is gone.
* No path may pass through or end at an inactive point, including one you choose yourself.  A train standing on an inactive point can still be driven away from it.
* A path you run yourself with `executePath` may end at a terminus with a locomotive that can't reverse.  Full autonomy still never chooses one.
* A locomotive excluded from a station is no longer offered that station in the window, also when you send it yourself.  A program can still send it there with `executePath`.
* With `atomicRoutes` off, an edge without a length is held until the measured track after it covers the train, or the path ends.  **If no edge on the path has a length, or the train has none, each edge is unlocked as soon as the train has passed it**, so another train can run into its cars.  Give every edge and train a length.
* The Autonomy tab's graph window is gone.  To use an old `autonomy.json` in the autonomy editor, download your layout (`Layouts` > `Download Central Station Layout Files...`) and import the file from the `Autonomy` menu.  Point names, trains and settings are kept.  The timetable, the linked routes, and each edge's commands, lengths and lock edges are left out, and TrainControl lists what it left.

# Autonomy in v2.8.2 and older

> **This part is only for TrainControl v2.8.2 and older.**  In v3.0.0 and newer, you set up autonomy on the track diagram.  See [the autonomy editor guide](Automation.md).

There are three types of automation in these versions:
* Manually defining basic automation logic and commands [via the Java API](#basic-automation) (good)
* Using TrainControl's `Layout` class to represent your layout as a graph model and [programmatically start autonomous operation](#smart-automation) (better)
* Using TrainControl's UI to represent your layout as a graph model, make visual edits, and monitor operation (best)

As of v2.3.2, all TrainControl code is in the `org.traincontrol` package.  Programs for older versions need to be updated.

## Running and Visualizing via TrainControl UI

To make execution and modifications easier, the logic above can be expressed in a JSON format and executed via the TrainControl UI's "Autonomy" tab.  Points, edges and locomotives can also be edited via the UI, which eliminates the need for you to ever touch the JSON except when backing up a graph.

The following example JSON corresponds to the [code and edge locking](#smart-automation) above.

To get started, paste the JSON in TrainControl's "Autonomy" tab, then click on "Validate Configuration & Open Graph UI".  Any errors (such as non-existing edges or missing points) will be shown in the log.  You can also click on "Initialize New Configuration" and let the program load the sample JSON for you.

If there are no errors, autonomous operation can be activated by clicking on "Start Autonomous Operation".  Locomotives will then continue running until stopped via "Graceful Stop", or reset by the former button.  Graceful Stop is recommended, as this way the state will automatically be saved when you exit the program.  Chosen paths will be shown in the log.

You can also manually specify where each locomotive should go through the "Locomotive Commands" tab.  The list of available paths is automatically calculated based on the graph state and S88 feedback.

```json
{
    "minDelay" : 1,
    "maxDelay" : 5,
    "defaultLocSpeed" : 35,
    "preArrivalSpeedReduction" : 0.5,
    "turnOffFunctionsOnArrival": true,
    "turnOnFunctionsOnDeparture": true,
    "atomicRoutes": true,
    "maxLocInactiveSeconds" : 120,
    "points": [
        {
            "name": "Station 1",
            "station": true,
            "s88" : 1,
            "loc" :
            {
                "name" : "SNCF 422365",
                "reversible" : false,
                "arrivalFunc" : 3,
                "departureFunc" : 2,
                "trainLength" : 3
            },
            "maxTrainLength": 4,
            "priority": 1,
            "x" : 1521,
            "y" : 291
        },
        {
            "name": "Station 2",
            "station": true,
            "s88" : 2,
            "loc" :
            {
                "name": "140 024-1 DB AG",
                "reversible" : false,
                "arrivalFunc" : 3,
                "trainLength" : 4
            },
            "maxTrainLength": 0,
            "x" : 1554,
            "y" : 0
        },
        {
            "name": "Pre Arrival",
            "station": true,
            "s88" : 3,
            "x" : 503,
            "y" : 1241
        },
        {
            "name": "Main Track",
            "station": false,
            "x" : 2056,
            "y" : 1274
        }
    ],
    "edges": [
       {
            "start": "Station 2",
            "end": "Main Track",
            "length" : 0,
            "commands" : [
                {
                    "acc" : "Signal 2",
                    "state" : "green"
                }
            ],
            "lockedges" : [
                {
                   "start": "Station 1",
                   "end": "Main Track"
                }
            ]
        },
        {
            "start": "Station 1",
            "end": "Main Track",
            "length" : 0,
            "commands" : [
                {
                    "acc" : "Signal 1",
                    "state" : "green"
                }
            ],
            "lockedges" : [
                {
                   "start": "Station 2",
                   "end": "Main Track"
                }
            ]
        },
        {
            "start": "Main Track",
            "end": "Pre Arrival",
            "length" : 0
        },
        {
            "start": "Pre Arrival",
            "end": "Station 1",
            "length" : 0,
            "commands" : [
                {
                    "acc" : "Signal 1",
                    "state" : "red"
                },
                {
                    "acc" : "Switch 10",
                    "state" : "turn"
                }
            ]
        },
        {
            "start": "Pre Arrival",
            "end": "Station 2",
            "length" : 0,
            "commands" : [
                {
                    "acc" : "Signal 2",
                    "state" : "red"
                },
                {
                    "acc" : "Switch 10",
                    "state" : "straight"
                }
            ]
        }
    ]
}
```

If the layout is valid, a graph window is also shown, and is updated in real time as the paths execute.

Edge colors:
* Red: path is executing along this edge, edges not yet reached by the incoming train
* Green: path is executing along this edge, edges have been reached
* Gray: edges are locked to avoid collisions, per `lockedges` definition
* Black: edges are unoccupied / unlocked with no active path
* Orange: shown only while editing the edge; indicates that it is within the list of lock edges

Point colors:
* Blue: no active route.  Label indicates if locomotive is stationed.
* Red: active route, locomotive soon to pass through
* Green: active route, locomotive has passed through
* Orange: point is disabled (inactive).  Autonomous routes will never start/stop/pass through this point. (From v2.0.0)  A route you pick yourself may start or finish on a disabled point, but never pass through one.

Point shapes:
* Circle: regular station.  Any train can stop here.
* Square: terminus station.  Only reversible trains can stop here.  They will switch direction on arrival.
* Cross: reversing station (large) or reversing point (small).  Any train can stop here and will switch direction on arrival.  Useful for shunting/parking.
* Diamond: intermediate point that is not a station (trains pass through these while operating between stations; locomotives manually placed here will not be automatically run)

![Sample layout](assets/graph2b.png?raw=true)

## Prettifying the Graph Visualization

For each point, you can specify optional, relative `x` and `y` coordinates in the JSON: these will fix the points to a specific location on the graph.  If any point is missing a coordinate, the points on the graph will assume a random layout.

If you want to adjust the graph once created, maximize it, and use your mouse to move points around.  The coordinates will automatically be saved on exit, or you can use the "Export Current Graph" button to view the updated JSON file.

## Terminus Stations

TrainControl supports terminus stations.  For any `Point` that represents a terminus station (`station` must be `true` in the JSON), also specify `"terminus" : true`.  For the corresponding locomotive, set `"reversible" : true`.  Only such reversible locomotives can travel to a terminus, and they will automatically change direction after arrival.

Terminus stations must have a separate set of directed outgoing edges (without cycles) that only reconnect with the main line after the train has passed through a reversing loop.

If using the Java API, `Point.setTerminus` and `Locomotive.setReversible` correspond to the JSON settings above.

## Reversing stations and parking

Stations can optionally be designated as "reversing" by setting `"reversing": true` on the corresponding `Point`.  These will never be chosen in autonomous operation, only in semi-autonomous operation where you pick the route for the locomotive to follow, and by "Return Home".

Reversing stations are intended for parking/shunting.  For example, if you want to park a train, create a reversing station ahead of the switch to the parking track, and create a reversing station at the parking track.  Then you can follow the route to the parking track.  The train will automatically be reversed at each reversing station it reaches.

If you want to designate a parking space without reversing functionality, change a station to a non-station.  Paths that start from a non-station will never automatically be chosen.  When you want the locomotive to run again, manually trigger a path to another station, or change the point back to a station.

A train standing on an active reversing station will still depart under autonomous operation.  To hold it in place, deactivate the point.  "Return Home" can then no longer reach that station either.

A reversing point that is not a station, such as a reversing loop, is still driven through by autonomous operation.  So mark a point "reversing" when trains should change direction there, and also make it a station when trains should be able to park there.

## Advanced layouts and settings

TrainControl's graph model can be used to automate layouts with complex designs and tons of switches.  A more advanced example can be found in [cs2_sample_layout](cs2_sample_layout/config/): the automation JSON is `autonomy_legacy/autonomy.json`, beside the CS2 layout files.

Everything described below can also be edited via TrainControl's graph UI.

### Train lengths and non-atomic routes

You can specify the train length for any locomotive (via the optional `trainLength` integer JSON key), and the maximum allowed train length for a station (via the `maxTrainLength` integer JSON key), for any entry within the `points` list.  This will force the autonomous operation logic to account for the length of different trains.  When configured correctly, this can prevent long trains from stopping at short stations.  A value of 0 for `maxTrainLength` is default, and disables length restrictions.  These values can also be set programmatically via the `Locomotive` and `Point` APIs.

If `atomicRoutes` is set to `false`, edges will be unlocked as the active train passes them, rather than at the end of each path.  This may make operation more fun/fast-paced, as new routes will start earlier, at the expense of a more complex graph configuration.

To ensure that potential collisions are avoided, each edge must be configured with a length.  Edges will only be unlocked once the cumulative traversed edge length exceeds the current train's length.  A length value of 0 for any edge disables this functionality and will result in instant unlocks.

Lock edges, which should be used for any overlapping/crossing tracks, will never be unlocked early.

### Path selection logic

Paths are selected at random from among the possible stations reachable by any given locomotive, with the following conditions:
* The shortest path is preferred unless it is occupied or locked
* A path with conflicting accessory commands will never be chosen
* You can specify an optional integer `priority` for any station.  Stations with higher priorities will always be chosen over ones with a lower priority unless they are occupied.

You can optionally mark any point as inactive (`"active" : false`).  Automatically chosen paths will never include inactive points.  In semi-autonomous (point-to-point) operation, you can still send a train to one, but not through one.

### Pace of operation

`minDelay` and `maxDelay` specify the minimum and maximum delay, in seconds, between locomotive activations.  The actual value is randomly chosen in this range, and this replaces the need for manual definitions in callbacks.

Locomotives inactive longer than `maxLocInactiveSeconds` seconds will be prioritized until they get a chance to run.  Set to 0 to disable.

`preArrivalSpeedReduction` is the speed on the approach (default 0.5, or 50%.  Above 0 and up to 1.00, where 1.00 means no reduction).

### Functions (sounds / lighting)

TrainControl will enable/disable each locomotive's preferred functions, if any, before departure and upon arrival, respectively.

These preferred functions are set by right-clicking on any keyboard button in the Locomotive Control tab of the UI, and are automatically saved.  Therefore, they cannot be specified in the autonomy JSON.  To avoid turning on the functions on departure, set `turnOnFunctionsOnDeparture` to `false`, for example to skip running sound.  To avoid turning them off on arrival, set `turnOffFunctionsOnArrival` to `false`, for example to keep sounds and lights on between paths.

Unless the `speed` is specified within the `loc` object, each locomotive's preferred speed will be used (as set in the TrainControl UI).  If neither is set, the program will revert to `defaultLocSpeed`.  The optional `arrivalFunc` and `departureFunc` function numbers will be toggled when the locomotive is about to reach its destination and about to depart, respectively.  All these settings can be changed by right-clicking on any point within the graph UI.

### Timetables  (v2.1.0+)

TrainControl provides a timetable feature which can be accessed from within the autonomy tab.  This feature allows the capture and subsequent execution of a predetermined sequence of (valid) paths by specific locomotives.  Timetables are stored in the autonomy JSON file and can thus be saved for later use.

To record a timetable path, a valid graph must be loaded.  Then, press the `Capture Locomotive Commands` button and either start autonomous operation, or issue semi-autonomous locomotive commands manually.  In the latter case, make sure that all required points are marked as active, since a timetable can't use inactive points.  Once you are finished, press the capture button again to un-toggle, and then begin execution by pressing `Execute Timetable`.  It is recommended to have locomotives end where they started.  This way, timetables can be continuously executed.  The `Graceful Stop` button can be used to safely pause timetable execution.

The time between paths will be recorded and replayed.  Timetables can also be built programmatically via `Layout.setTimetable`.

### Locomotive exclusions (v2.1.5+)

You can prevent locomotives from stopping at a given station by adding them to the list within the `excludedLocs` JSON key on any `Point`.  This can also be set by right-clicking the station in the graph UI.  Exclusions on stations only apply in fully autonomous operation, so you can still send a locomotive to these stations yourself, and it can still pass through them.

If you set an exclusion on a non-station, the excluded locomotives will never be able to traverse that point on any path.

### Ensuring network stability (v2.4.7+)

The `maxLatency` setting can be used to configure a network latency threshold (in milliseconds).  If set above 0, whenever the measured network latency between your computer and the Central Station exceeds the threshold, the power will automatically be turned off.  The lowest allowed nonzero threshold is 100ms.

### Speed adjustments (v2.4.8+)

The `speedMultiplier` setting on any `Point` will adjust the speed of the incoming locomotive by the set value.  The allowed range is above 0 up to 2.0, with 1.0 (no change to the speed) being the default.

### Displaying locomotive locations on track diagrams (v2.4.9+)

If you want locomotives to also show up on the track diagram (not just in the graph UI) as they move around, create a text label with the value `"Point:StationName"`, where StationName corresponds to the name of the point at that location.  If a locomotive is present at that point, its name will be shown in the label.

### Locomotive concurrency (v2.4.11+)

Use the `maxActiveTrains` preference to control the maximum number of trains that will run concurrently in full autonomy mode.  Set to 0 to allow unlimited trains.

### Linking routes (v2.6.1+)

If you want your autonomy configuration to require certain routes, set `activateRoutes` to true, then specify the numerical route IDs in `activateRouteIDs`.  These settings are also available in the UI autonomy options tab.  Listed routes will be activated, while others will be deactivated.

The chosen routes are required to have a triggering S88, as otherwise they can't fire on their own.

This feature can be used for emergency stop logic, playing sound effects when locomotives reach a certain location, switching safety signals, etc.

### Returning locomotives home (v2.8.0+)

The `Return Home` button in the autonomy tab sends every locomotive back to the station it belongs at.  You can also right-click the graph, or a station on the track diagram.  Trains must be stopped first, so press `Graceful Stop` if autonomy is running.  If the button is grayed out, its tooltip says why.

By default, a locomotive's home is the station it was on when the graph was loaded, or the first station you placed it on afterwards if no other locomotive has claimed it.  To choose a home yourself, right-click a station and pick `Home locomotive`, or press Control+H over it on the graph.  Each locomotive has one home, and each station one locomotive.  Pick the blank entry at the top of the list to clear a station's home, or `Clear all home locomotives` on the graph's background menu to clear them all.  You can't change homes while trains are running.

Homes are saved in the autonomy JSON, as `home` on each point.  The graph outlines a station with a home locomotive in teal: solid when that locomotive is there, and dotted when it is not.  `Show Home Locomotives` under `Display Options` turns the outlines off.

TrainControl works out an order that gets every train home, moving trains out of each other's way where needed, and runs the moves one at a time.  Your timetable is put back afterwards.  If no order can be found, you are told so and nothing moves.  If a path is blocked during the run, the run stops and says which locomotive was affected, so you can move it clear by hand and try again.
