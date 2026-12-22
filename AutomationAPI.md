# Automating your layout (TrainControl v2.8.2 and older) and the Java API

> **This guide pertains to TrainControl v2.8.2 and older.**  It describes autonomy as it was set up before v3.0.0: a
> graph of points and edges, written in JSON or built in the Autonomy tab, and watched in a graph window.
>
> **Using v3.0.0 or newer?**  Autonomy is set up on the track diagram itself, in the autonomy editor - see
> **[the autonomy editor guide](Automation.md)**.  The Autonomy tab and the graph window described below are gone; an
> `autonomy.json` written for an older version can still be imported from the Autonomy menu.
>
> **What still applies in v3.0.0:** the Java API - `MarklinControlStation`, and the `Layout` class with `createPoint`,
> `createEdge`, `addConfigCommand`, `addLockEdge`, `setLocomotive`, `runLocomotives`, the callbacks and `fromJSON` /
> `toJSON` - works as described here, as do the JSON keys and the settings in the reference sections at the bottom.  A
> layout built in code runs on its own; it is not drawn on the track diagram.  Notes marked *Since v3.0.0* say where
> the newer version behaves differently.  Changed in the API: a point's home locomotive (`getHomeLoc` / `setHomeLoc`) is
> a `Locomotive` rather than a name, `importRoutes` returns how many routes it imported, and `Layout.getPossibleEdges`
> is gone.
>
> To see the graph TrainControl builds from your track diagram, in the format this page describes, use Autonomy →
> Export Raw Graph as JSON (Advanced Users).  It is offered once a configuration is loaded and has no errors; the
> file is for reading, not one autonomy runs from.


## Changing the editor's setup from a program

*Since v3.1.6.*  `data.getAutonomySetup()` returns the setup the autonomy editor uses.  Its calls change what the editor shows, and what autonomy runs from once you save.  The `Layout` and `Point` calls on the rest of this page still work, but they build a separate railway in code, which the editor never sees.  Use the setup to change a layout drawn on the track diagram; use `Layout` to build one in code.

```java
AutonomySetup setup = data.getAutonomySetup();
setup.station("Ashby").setMaxTrainLength(30);
setup.station("Ashby").setPreset(StationPreset.TERMINUS);
setup.setDefaultLocSpeed(40);
setup.save();
```

* A station is named as the editor shows it.  Case and spaces around the name are ignored.
* Reading always works.  A change, and `save`, throw an `IllegalStateException` while the editor or the track diagram's `Station Settings` is open, while `Locomotive Settings` holds unsaved changes on its `Autonomy` tab, or while a run holds the setup.  A bad value, or an unknown station or locomotive, throws an `IllegalArgumentException`.  Both carry the editor's own message.
* The setup does not ask the editor's follow-up questions, such as whether to move a home or a warning that trains are shut out.  Check with the getters first.
* With the window open, the setup is the window's own, and `save` rebuilds the running railway from it.  A setup you keep follows the window: after the pages are read again, another layout is loaded or the configuration is unloaded, its calls go to the window's setup as it is then, and throw an `IllegalStateException` while the window has none.  A `Station` you keep follows its name the same way, and throws an `IllegalStateException` where no square, or two, then have that name.  Without a window, each `getAutonomySetup` reads it from the local layout folder the station loaded its pages from, and a setup you keep stays on that layout, so get it again after loading another; `save` only writes it.  Where the pages did not come from a local folder, `getAutonomySetup` throws an `IllegalStateException`.
* Getting the setup opens it where it is not open yet, and opening a setup from an older version may save it at once, as the editor does when it opens it: the squares brought to the way their arrows run, and old station labels moved into the setup.  Apart from that, only `save` and the configuration calls below write the file.
* With the window open, a change lands in the window's setup at once, so whatever the window saves or builds from its setup before your `save`, such as after a change on the `Autonomy` tab, carries it too.  Before the window writes where the trains stand into its setup, as it does when the editor opens, at a step on the `Autonomy` tab, when the pages are read again and at `Restore`, it first saves your changes as `save` does, so they are not replaced.  Where `save` would be refused, such as while a run holds the setup, it writes your changes to the file with where the trains stand, and the running railway gets them at your next `save`, or sooner when the window next builds it from the setup.  Each call, a read or a change, is made on the window's event thread, so a program may call from any thread.
* The sections below show the call for each setting.  [`ConfigureAutonomy`](test/examples/ConfigureAutonomy.java) is a complete program.

### Configurations, names, captions, pages and the editor's tools

*Since v3.1.7.*  The configurations on the `Autonomy` tab can be copied, renamed, exported, imported, chosen and deleted.  Each of these first saves your changes as `save` does, so a copy or an export has them, and is then saved at once, as on the tab.  `newConfiguration` copies the configuration in use without its trains and timetable, and `saveConfigurationAs` copies it with them.  While the window runs a configuration, it stays the one in use; otherwise the copy becomes the one your other calls change.  A name another configuration has is refused with the tab's message.  `exportConfiguration` writes the file the tab's `Import` reads.

```java
System.out.println(setup.getConfigurationNames() + ", in use: " + setup.getActiveConfiguration());
setup.setDefaultLocSpeed(45);
setup.saveConfigurationAs("Weekend");     // saves the speed first, so "Weekend" has it too
setup.newConfiguration("Blank");
setup.renameConfiguration("Weekend", "Sunday");
setup.exportConfiguration("Sunday", new File("Sunday.json"));
setup.deleteConfiguration("Sunday");
```

`importConfiguration` brings in a file the tab's `Export` wrote as a new configuration, as the tab's `Import` does, and returns how many settings it filled in.  Locomotives your database does not have are left out, and what the import has to say goes to the log.  While the window runs a configuration, that one is loaded again; otherwise the import becomes the one in use.  A name another configuration has is refused, and so is an `autonomy.json` from an older version: import that one with `Autonomy` > `Manage Configurations` > `Import...` in the menu bar.  `setActiveConfiguration` chooses the configuration in use, as choosing it on the tab does.  With the window open it is loaded and runs, and one that cannot be built is refused while the one before stays in use; without the window, the next start loads it.

```java
int filled = setup.importConfiguration("Monday", new File("Sunday.json"));
setup.setActiveConfiguration("Monday");
```

A station is renamed as its `Name` row in `Station Settings` renames it.  Quotation marks are dropped and spaces around the name trimmed; a name another square has is refused with the editor's message.  The `Station` you hold follows the new name, and so do the squares showing it.

```java
AutonomySetup.Station ashby = setup.station("Ashby");
ashby.setName("Ashby Junction");
setup.save();
```

A station's caption is its name drawn on the track diagram.  As in the editor, a station you make with `setStopsAndRunsThrough` or `setPreset`, or rename, gets one where it has none.  `showCaption` puts one where the editor would, and is refused where there is no room; `removeCaptions` takes the name off every square showing it and returns how many did.

```java
AutonomySetup.Station ashby = setup.station("Ashby Junction");
AutonomySetup.Station shed = setup.station("Shed");
shed.removeCaptions();
if (!ashby.hasCaption()) ashby.showCaption();
setup.save();
```

A track diagram page can be left out of autonomy, as with `Exclude Page` in the editor.  Pages are named as on the track diagram; an unknown one is refused.

```java
for (String page : setup.getPageNames()) System.out.println(page + ": " + setup.isPageEnabled(page));
setup.setPageEnabled("Yard", false);
setup.save();
```

Most of the editor's `Bulk Tools` are on the setup too, each returning how many squares or stations it changed, without the editor's question first: `allowEveryPath()`, `clearEveryTrackLength()`, `clearEveryMaxTrainLength()`, `clearEveryHome()`, `homeEveryPlacedTrain()` and `clearEveryPlacement()`, which is `Clear All Locomotives`: at the next save the trains leave the running railway too, as they do in the editor.

```java
int opened = setup.allowEveryPath();   // every one-way or closed piece of track open both ways
setup.clearEveryHome();
setup.homeEveryPlacedTrain();   // each placed train's square becomes its home
setup.clearEveryPlacement();    // then every train off the setup
setup.save();
```

### Links, One-Way Run, May depart, lengths and pausing

*Since v3.1.7.*  A square that is not a station is named as the editor's messages show it: the page, a space, then the square's column and row, such as `"1 - Main 14,5"`.  `getLinks()` lists every link and tunnel that way.  A link is named, switched off and on (its partner follows), paired and unpaired as its right-click menu does it; `getLinkName` and `isLinkUsed` read its name and whether autonomy uses it.  `pairLinks` pairs a link only with a link, and a tunnel only with a tunnel on its own page, as `Pair with a Link...` offers them; pairing switches both on.  A square with no link, or a name in another form, is refused.

```java
String link = "1 - Main 14,5";
setup.setLinkName(link, "To the bottom");
System.out.println(setup.getLinks() + ", paired with " + setup.getLinkPartner(link));
setup.setLinkUsed(link, false);    // autonomy leaves this link and its partner alone
setup.unpairLink("1 - Main 0,0");
setup.pairLinks("1 - Main 0,0", "1 - Main 3,6");
setup.save();
```

`setOneWayRun(from, to)` is the editor's `One-Way Run`: trains may run along the track joining the two squares only from the first toward the second.  It returns how many squares changed, and is refused where the first square is one autonomy ignores, where both are the same square, or where no track joins them.  A station's `May depart` is set per road: `getRoads()` lists its roads by their two compass ends, each a `TilePorts.Side` (in `org.traincontrol.automationui`), and `setDepartToward` takes a road's two ends and the end trains leave by, or `null` for both ways.  A road whose track runs out one way stays as it is, refused with the window's reason.

```java
setup.setOneWayRun("1 - Main 21,14", "1 - Main 17,14");
AutonomySetup.Station c = setup.station("BottomMainC");
for (List<TilePorts.Side> road : c.getRoads()) System.out.println(road + " departs " + c.getDepartToward(road.get(0), road.get(1)));
c.setDepartToward(TilePorts.Side.E, TilePorts.Side.W, null);   // both ways again
setup.save();
```

`getPiecesNeedingALength(page)` gives the steps of `Mass Assign Lengths` on a page, in its order: each piece of track with no length (`TRACK`; `getFrom()` and `getTo()` name the squares it runs from and to), then the page's switches together (`SWITCHES`), then its crossings (`CROSSINGS`), each with `getKind()`, and `getSquares()` listing its squares.  `setLength` answers a step as the editor's prompt does: a piece's whole length is shared over its squares, and switches and crossings each get the length.  0 is an answer: track of no length.  It returns false for a piece measured meanwhile.

```java
for (AutonomySetup.Piece piece : setup.getPiecesNeedingALength("1 - Main"))
{
    piece.setLength(piece.getKind() == AutonomySetup.PieceKind.TRACK ? 10 : 3);
}
setup.save();
```

`setLocomotiveActive` pauses a train or sets it going, as its `Is Active` tick does, and is saved as the tick saves it.  Unlike every other change it is allowed while a run holds the setup: the train is paused or set going in the run, as with the tick.  An open editor still refuses it.  `getPausedLocomotives()` lists the trains the configuration in use pauses.

```java
setup.setLocomotiveActive("BR 111", false);
System.out.println(setup.getPausedLocomotives());
setup.setLocomotiveActive("BR 111", true);
```

### The timetable

The timetable is not part of the setup: it belongs to the running railway, `data.getAutoLayout()`, and the existing `Layout` calls change it as the `Timetable` tab does.  `getTimetable()` lists the entries.  An entry's `setSecondsToNext` sets its delay, in milliseconds despite its name: how long after the entry before it starts this one starts.  The first entry a run sends never waits.  `resetTimetable()` is `Restart`, and `removeTimetableEntry(index, entry)` is `Delete Entry` (it removes the entry only if that row still holds it).  `emptyTimetable()` empties the railway's list only.  The tab's `Clear` also empties, at once, the copy the configuration in use keeps; after `emptyTimetable()` that copy stays until the railway's settings are next saved into it, and a railway rebuilt from the configuration before then (after a page is left out, for example) has the old entries back.  The tab refuses these while a run holds the railway, so call them only when nothing runs.  [`RunTrainsOnAGraph`](test/examples/RunTrainsOnAGraph.java) records a timetable and changes it.

```java
Layout railway = data.getAutoLayout();
for (TimetablePath entry : railway.getTimetable())
{
    System.out.println(entry.getLoc().getName() + ": " + entry.getStartName() + " to " + entry.getEndName());
}
TimetablePath second = railway.getTimetable().get(1);
second.setSecondsToNext(30000);    // start 30 seconds after the first entry starts
railway.resetTimetable();
railway.removeTimetableEntry(1, second);
```

Beyond its GUI, the TrainControl software can be used to programmatically control your Marklin layout, and even fully automate it.  This means that you can specify exactly how and when you want your trains, switches, signals, and accessories to behave.

There are three types of automation described on this page:
* Manually defining basic automation logic and commands via the Java API (good)
* Using TrainControl's `Layout` class to represent your layout as a graph model and programmatically start autonomous operation (better)
* Using TrainControl's UI to represent your layout as a graph model, make visual edits, and monitor operation (best - and since v3.0.0 this is done on the track diagram itself; see [Automation.md](Automation.md))

The only hardware requirement is that you have feedback modules (S88 sensors) configured at your stations.  The minimum is one S88 per station, but we recommend having sensors before, at, and after the stopping point for the smoothest and most versatile operation.

## API

Before jumping into layout automation, it is important to understand the basics of the TrainControl Java API.  
The `MarklinControlStation` class is your gateway to the CS2/CS3's database of locomotives, switches, signals, and accessories. Several examples are provided in [`ProgrammaticControlExample.java`](src/org/traincontrol/examples/ProgrammaticControlExample.java), where it is initialized and accessible via the `data` variable.

Note that as of v2.3.2, all TrainControl code has been moved into the org.traincontrol package.  Custom code using older versions would therefore need to be updated.

For class and method details, read the Javadoc comments in the source: most public classes and methods carry one.

The API is what this manual, [Automation.md](Automation.md) and the example programs name.  The parts behind `Layout` and the autonomy setup, for example what `layout.journeys()` returns, are public only so that TrainControl's own packages can reach them.  They are internal and may change without notice.

### More examples

Besides the program above, the folder [`test/examples`](test/examples) holds seven short ones, each for one job you may want to do.  They are compiled with the tests (they are not in the program's jar) and a test runs every one of them, so they keep working as the program changes.

* [`KnowYourStation`](test/examples/KnowYourStation.java): lists the locomotives, shows how fast the station answers, switches the track power and reads the stored routes.
* [`DriveALocomotive`](test/examples/DriveALocomotive.java): sets direction, speed, lights and other functions of one locomotive, and keeps and restores its favorite settings.
* [`SwitchesSignalsAndSensors`](test/examples/SwitchesSignalsAndSensors.java): sets switches and signals by name and by address, reads sensors, and stores and runs a route.
* [`BuildAGraph`](test/examples/BuildAGraph.java): builds the two-station layout below in code, asks it questions, changes it, and saves and reloads it.
* [`RunTrainsOnAGraph`](test/examples/RunTrainsOnAGraph.java): lets the layout drive a train, and shows where the train started, which sensors it passed and when it arrived; then changes the timetable the run recorded.
* [`ReactToEvents`](test/examples/ReactToEvents.java): switches something when a train trips a sensor, starts a stored route from a sensor, and counts the commands the program sends.
* [`ConfigureAutonomy`](test/examples/ConfigureAutonomy.java): changes a station's settings and two of the Autonomy tab's settings in the autonomy editor's setup, saves, and reads them back; then renames a station, leaves a page out and back in, uses the editor's bulk tools, names a link, makes a One-Way Run, sets May depart, gives lengths with Mass Assign Lengths and pauses a train, and copies, renames, exports, imports, chooses and deletes a configuration.

Each program has a `run` method that takes the station as its only argument, so you can hand it your own.  Its `main` method uses a simulated station that sends nothing, so running one by itself is safe.  To use one on your railway, call `run` with the station you get from `MarklinControlStation.init("192.168.1.10", false, false, true, false)`, with your Central Station's address in place of the sample one.  Caution: the examples' graph, sensors, switch and signal addresses and the "Example train" are invented, so on a real railway replace them with your own track's first.  Run as they are, they drive whatever decoder answers to the address, throw those switch addresses and, in `KnowYourStation`, cut the track power.

## Sample Layout

Let's consider a minimal layout with two stations.

![Sample layout](assets/sample_layout.gif?raw=true)

# Basic automation

With this simple setup, we could run the trains with the following logic:
* The locomotive at station 1 departs and stops once it arrives back at station 1
* The locomotive at station 2 departs and stops once it arrives back at station 2
* Rinse and repeat

The code below implements this logic, along with some additional commands to turn on light and sound functions (and is itself a great example of using the API):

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

Unfortunately this approach makes the behavior of the trains entirely predictable (and therefore boring!).  
It is also difficult to concurrently operate trains unless they are run in sequence or somehow blocked by signals (which is unnatural).

# Smart automation

How can we make things more dynamic? The `Layout` class enables us to represent the layout as a graph so that we do not need to explicitly define the route or command sequence for any locomotive.  
Instead, each locomotive will figure out what route to follow, and it will continuously execute unoccupied routes.

Before we can use this class, we first need to come up with a graph representation of the layout.  The graph below corresponds to the sample layout from the previous example.
We define a point for each station and for every other S88 feedback sensor, and then we connect them with edges.

Notice the shared edge from "Main Track" to "Pre Arrival": this design ensures that the routes are mutually exclusive (the two trains won't be able to run simultaneously, and therefore can't crash).  Conceptually (and perhaps more commonly), edges can also be referred to as "Blocks".

![Sample layout represented as a graph](assets/graph.png?raw=true)

This graph representation can then easily be translated into code (the full example is in [`FullAutonomyExample.java`](src/org/traincontrol/examples/FullAutonomyExample.java)).  
Note that the edge definitions also include accessory commands, such as setting turnouts and signals correctly.  
These commands will execute before that edge is traversed by a locomotive.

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

The `Layout` class also allows *optional* pre-departure, pre-arrival, and post-arrival callbacks to be set to turn on functions and lights as desired.
In these lambda functions, `loc` is a reference to the locomotive itself.
                
    // You can also simply use layout.applyDefaultLocCallbacks(data.getLocByName("SNCF 422365")) to use the preferred functions set in the TrainControl UI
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

Now we have everything we need to proceed.
When the code in `FullAutonomyExample.java` is executed, the following things will happen:
* For both locomotives, the graph will try to pick a path to an unoccupied destination station, as long as that path is not blocked by other trains
* Since the paths are mutually exclusive, only one locomotive will be allowed to proceed.  All graph edges in that locomotive's path will be locked.
* That locomotive will run from its station to "Pre Arrival".  It will stop there (because in the current graph implementation, cycles are not allowed).  The prior path gets unlocked.
* That same locomotive will then run from "Pre Arrival" back to its original station, since the opposite station is occupied.  Note that the other locomotive cannot go to "Pre Arrival", because it is marked as occupied by the first locomotive.
* Once the first locomotive reaches its original station, its path is unlocked.
* This process will repeat, with one of the two locomotives being chosen to run.

If you want to try this out for yourself, be sure to change the locomotive names to ones on your layout (as configured in the CS2/CS3).

A few additional notes:
* The layout class assumes that each locomotive is already set to go in the direction modeled in the graph (i.e., forward).  This can also be set explicitly in the code by calling `Locomotive.setDirection`.
* Upon reaching the second-to-last point in its path, the layout class will halve each locomotive's speed to make for a more natural stop.  This value can be overridden by `preArrivalSpeedReduction` in the JSON (default 0.5, or 50%. Range 0.01 - 1.00, where 1.00 means no reduction).  The more S88's you have, the better!

# Improving the layout

How could this layout be modified to be a bit more exciting?  Suppose we wanted to allow trains to arrive at the opposite station.
To accomplish this, we can convert "Main Track" to a valid station (second argument to `true`) and give it an S88 sensor (hypothetically at address 4):

    layout.createPoint("Main Track", true, "4");

With this setup, a train at "Station 1" or "Station 2" could go to "Main Track" after the other train reaches "Pre Arrival".  
But there's a problem!  Since the path from "Station 1" to "Main Track" shares no edges with "Station 2" to "Main Track", the graph might allow two trains to proceed at the same time.
One solution would be to add an imaginary point between the two stations and "Main Track", and then connect them with a shared edge, similar to what we already did with "Pre Arrival".

Alternatively, for any edge, the graph actually allows us to explicitly specify a list of additional edges that should be locked whenever it is chosen. 
This way, we can make the two paths to "Main Track" mutually exclusive without adding any more points or edges to the graph:

    layout.getEdge("Station 1", "Main Track").addLockEdge(
        layout.getEdge("Station 2", "Main Track")
    );
    layout.getEdge("Station 2", "Main Track").addLockEdge(
        layout.getEdge("Station 1", "Main Track")
    );

This functionality is essential when your layout includes crossings, since these cannot easily be modeled with a directed graph.

# Running and Visualizing via TrainControl UI

> **Since v3.0.0 the "Autonomy" tab described here is gone.**  Download the layout (Layouts → Download Central Station Layout Files), then import your `autonomy.json` from the Autonomy menu and set the rest up on the track diagram (see [Automation.md](Automation.md)).  The import brings the points' names, trains and settings across; the timetable, the route activations (`activateRoutes`), and each edge's `commands`, `length` and `lockedges` - which the track diagram decides now - are left behind, and the import lists what it left.

To make execution and modifications easier, the logic above can be expressed in a JSON format and executed via the TrainControl UI's "Autonomy" tab. 
Moreover, to make it easier to create graphs, all state associated with graphs (Points, Edges, and Locomotives) can be edited via the TrainControl UI.  All locomotive settings can also be edited via the UI, which eliminates the need for you to ever touch the JSON except when backing up a graph.

The following example JSON corresponds to the above code/layout and edge locking.

To get started, paste the JSON in TrainControl's "Autonomy" tab, then click on "Validate Configuration".  Any errors (such as non-existing edges or missing points) will be shown in the log.  You can also click on "Initialize New Configuration" and let the program load the sample JSON for you.

If there are no errors, autonomous operation can be activated by clicking on "Start Autonomous Operation".  
Locomotives will then continue running per the specified layout until stopped via "Graceful Stop", or reset by the former button.  Graceful Stop is recommended, as this way the state will automatically be saved when you exit the program.   Chosen paths will be shown in the log.

You can also manually specify where each locomotive should go through the "Locomotive Commands" tab.  The list of available paths is automatically calculated based on the graph state and S88 feedback. 

Details on advanced configuration parameters can be found at the end of this document.

```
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
                "trainLength" : 3,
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

> **The graph window this section describes was removed in v3.0.0.** Its colors and shapes are kept here for anybody reading an older `autonomy.json`; on the track diagram a running train's route is drawn along the track instead (see [Automation.md](Automation.md)).

When the "Validate JSON" button was pressed, if the layout was valid, a visual representation was also shown, updated in real time as the paths executed.

Edge colors:
* Red - path is executing along this edge, edges not yet reached by the incoming train
* Green - path is executing along this edge, edges have been reached
* Gray - edges are locked to avoid collisions, per `lockedges` definition
* Black - edges are unoccupied / unlocked with no active path
* Orange - shown only while editing the edge; indicates that it is within the list of lock edges

Point colors:
* Blue - no active route.  Label indicates if locomotive is stationed.
* Red - active route - locomotive soon to pass through
* Green - active route - locomotive has passed through
* Orange - point is disabled (inactive).  Autonomous routes will never start/stop/pass through this point. (From v2.0.0)  Since v3.0.0 a route you pick yourself may not pass through one or finish on one either; only a train already standing on one may still be driven away from it.  (Until then a route you picked could finish on a disabled point, which kept a disabled station within your own reach.)  Disabling a point you only ever drive across takes it out of service completely.

Point shapes and sizes work together: the SHAPE says whether trains turn here, the SIZE says whether it is a station (large) or a passing point that is not a station (small - trains pass through these while operating between stations; locomotives manually placed here will not be automatically run).

* Circle - trains do not turn here.  A large circle is a regular station any train can stop at; a small circle is an ordinary point.
* Diamond - trains MAY turn here, as a choice rather than a requirement - a reversing station (large) or reversing point (small).  Useful for shunting/parking.
* Square - trains ALWAYS turn here on arrival - a terminus station (large) or a point where reversing is compulsory (small).  Only reversible locomotives are sent here, unless it is a parking berth (see Terminus Stations below).  *Since v3.0.0*, on the track diagram, a station whose track runs out on one side is drawn as a square too, whatever its turning setting.
* *Since v3.0.0*, on the track diagram, an orange circle with an X marks a square out of service: nothing may pass or stop there.  A station's is solid orange with a white X; a point's is smaller, white inside an orange ring.  (The graph window drew such a point orange - see Point colors above.)

![Sample layout](assets/graph2b.png?raw=true)

# Prettifying the Graph Visualization

> **The graph window described below was removed in v3.0.0.** Autonomy is now set up and watched on the track diagram (see [Automation.md](Automation.md)). The JSON format on this page is still what an older `autonomy.json` is written in, and the Autonomy menu can import one; the coordinates and window instructions in this section no longer have anything to act on.

For each point, you can specify optional, relative `x` and `y` coordinates in the JSON: these will fix the points to a specific location on the graph.  If any point is missing a coordinate, the points on the graph will assume a random layout.

If you want to adjust the graph once created, maximize it, and simply use your mouse to move points around.  The coordinates will automatically be saved on exit, or you can use the "Export Current Graph" button to view the updated JSON file.

# Terminus Stations

TrainControl supports terminus stations.  For any `Point` that represents a terminus station (`station` must be `true` in the JSON),
also specify `"terminus" : true`.  For the corresponding locomotive, set `"reversible" : true`, and it will automatically change direction after arrival.

*Since v3.0.0*, **a terminus is only for a reversible locomotive** - in full autonomy, and when you send a train by hand - unless it is a parking berth (`May choose this station` unticked in its `Station Settings`), where you may still back in a train that cannot reverse.

The three tiers differ, and it is worth knowing which is which:

* **By hand, from the right-click menu or the Auto tab:** a terminus autonomy may choose is not offered to a locomotive that cannot reverse, unless the track leads on through it, because the train could not leave again.  A parking berth - a terminus with `May choose this station` unticked in its `Station Settings` - is still offered to any locomotive the track can take there; whether a train that cannot reverse should go in is then your judgement.
* **In full autonomy:** a terminus is never chosen for a locomotive that cannot reverse.
* **Returning home:** a non-reversible locomotive may be homed at a terminus.  *Since v3.0.0* Return Home takes the first clear route there, as you would by hand: where one exists, the train is driven straight in, nose first, and has to be backed out by hand.  Only where it cannot get there directly (facing away from it, say) does it rest the train first on another terminus that leads straight to its home, or turn it at a reversing point on the way, and back it in.  The setup check warns about a home on a parking berth with no way to back in at all.  (The planner only names a locomotive when it can prove there is no route at all, which is a claim about the track.)

Separately, a train can be refused for being too long to back in, when the approach has recorded lengths whose total is shorter than the train.

Terminus stations must have a separate set of directed outgoing edges (without cycles) that only reconnect with the main line after the train has passed through a reversing loop.

If using the Java API, `Point.setTerminus` and `Locomotive.setReversible` correspond to the JSON settings above.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.station("Ashby").setPreset(StationPreset.TERMINUS);
setup.save();
```

# Reversing stations and parking

Stations can optionally be designated as "reversing" by setting `"reversing": true` on the corresponding `Point`. These will never be chosen in autonomous operation, rather only semi-autonomous operation where you pick the route for the locomotive to follow.

Reversing stations are intended for parking/shunting.  For example, if you want to park a train, create a reversing station ahead of the switch to the parking track, and create a reversing station at the parking track.  Then you can simply follow the route to the parking track.  The train will automatically be reversed at each reversing station it reaches.

"Return home" may also send a locomotive to a reversing station, which is what makes them usable as end-of-session parking: autonomous operation will never choose one, but return home will, and so will a route you pick yourself.  This means a parking track can be left active - deactivating it would put it out of reach of return home as well.

If you want to designate a parking space without reversing functionality, simply change a station to a non-station. Paths that start from a non-station will never automatically be chosen.  When you want the locomotive to run again, manually trigger a path to another station, or change the point back to a station.

A reversing station restricts arrivals only.  A train standing on an active reversing station will still depart under autonomous operation, just like one standing anywhere else; what autonomy will never do is send a train to one, or route a train across one on its way somewhere else.  Both matter, because a train is stopped and reversed at every reversing point it reaches - so a berth left on the through-network would turn into an unwanted shunting move mid-journey.  If you want to hold a train in place instead, deactivate the point - that keeps it from departing, at the cost of putting the station out of reach of return home as well.

This applies to reversing **stations** only.  A reversing point that is not a station - a reversing loop or headshunt - is still driven through by autonomous operation, since being driven through is exactly what it is for.  So mark a point "reversing" when trains should change direction there, and additionally mark it a station when trains should be able to park there.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.station("Ashby").setPreset(StationPreset.REVERSING_POINT);
setup.station("Shed").setPreset(StationPreset.PARKING);
setup.station("Bray").setTurning(true, false);   // may change direction, need not
setup.save();
```

# Advanced layouts and settings

TrainControl's graph model can be used to automate layouts with complex designs and tons of switches. A more advanced example can be found in [cs2_sample_layout](cs2_sample_layout/config/): the automation JSON in this format is `autonomy_legacy/autonomy.json`, beside the CS2 layout files.  (Its `autonomy` folder holds the same railway set up in v3.0.0, which is a different format.)

Since v3.0.0 most of what is described below is set in the autonomy editor on the track diagram - a station's settings by right-clicking its square, the rest in the autonomy settings; the JSON keys are what an older `autonomy.json` carries. 

*Since v3.0.0* a point may also carry `autoDestination` (`false` keeps full autonomy from choosing it - `May choose this station` in `Station Settings`), `protectingSignal` and `entrySignal` (its exit and entry guard signals: one name, or a list), and `blockedBy` (the stations that make it Unavailable While Occupied: one name, or a list).  At the top level, `pausedLocomotives` lists the names of the paused locomotives.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)), a station's guards are set by their signal's address, as you would type it in the guard window:

```java
AutonomySetup.Station ashby = setup.station("Ashby");
ashby.addExitGuard(88);                                       // MM2, unless the signals drawn with address 88 are DCC
ashby.addEntryGuard(89, Accessory.accessoryDecoderType.DCC);  // org.traincontrol.base.Accessory
boolean removed = ashby.removeExitGuard(87);                  // false if no exit guard was on 87
List<String> exits = ashby.getExitGuards();                   // as typed: "88", or "88 DCC" for a DCC one
setup.save();
```

From Jython the calls are the same, for example `setup.station("Ashby").addExitGuard(88)`.  `clearExitGuards()` and `clearEntryGuards()` empty a list.  A guard already on the list, or one that is already the station's other guard, is refused with the guard window's message.  A remove by address alone takes the one guard listed with it, whatever its protocol; with both protocols listed it reads the protocol as an add does, and `removeExitGuard(88, DCC)` names it.  A guard on a switch's address is kept, and the guard window's warning goes to the log.

## Train lengths and non-atomic routes

You can specify the train length for any locomotive (via the optional `trainLength` integer JSON key), and the maximum allowed train length for a station (via the `maxTrainLength` integer JSON key), for any entry within the `points` list. 
This will force the autonomous operation logic to account for the length of different trains.  When configured correctly, this can prevent long trains from stopping at short stations.  
A value of 0 for `maxTrainLength` is default, and disables length restrictions.  These values can also be set programmatically via the `Locomotive` and `Point` APIs.

If `atomicRoutes` is set to `false`, edges will be unlocked as the active train passes them, rather than at the end of each path.  
This may make operation more fun/fast-paced, as new routes will start earlier, at the expense of a more complex graph configuration.
To ensure that potential collisions are avoided, each edge must be configured with a length.  
Edges will only be unlocked once the cumulative traversed edge length exceeds the current train's length.  In the application, since v3.0.0, Atomic Routes stays on while any edge autonomy runs over, or any train, has no length, so an unmeasured edge cannot cause an instant unlock there.  A program driving `Layout` directly sets `atomicRoutes` itself, and with it off, a path on which no edge has a length, or a train with no length, still unlocks each edge as soon as the train has passed it; on a partly measured path an unmeasured edge counts nothing, so it is held until the measured track run since covers the train's length, or the path ends.
Note that lock edges, which should be used for any overlapping/crossing tracks, will never be unlocked early.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):  With the window open, switching atomic routes off is refused while track is unmeasured or a train has no length, as on the Autonomy tab.

```java
setup.station("Ashby").setMaxTrainLength(30);   // 0 for a train of any length
setup.setAtomicRoutes(false);
setup.save();
```

## Path selection logic

Paths are selected at random from among the possible stations reachable by any given locomotive, with the following conditions:
    - The shortest path is preferred unless it is occupied or locked
    - A path with conflicting accessory commands will never be chosen 
    - You can specify an optional integer `priority` for any station.  Stations with higher priorities will always be chosen over ones with a lower priority unless they are occupied.

*Since v3.0.0* the optional top-level `pathPreference` key chooses how a route is picked when more than one will do: `RANDOM` (the default - at random, highest-priority stations first, as above), `RANDOM_ANY_STATION`, `FEWEST_STATIONS`, `MOST_STATIONS`, `SHORTEST_LENGTH`, `LONGEST_LENGTH`, `FEWEST_POINTS`, `MOST_POINTS`, `LEAST_RECENTLY_VISITED` or `BALANCED_PRIORITY` - the Routing Logic choices in [Automation.md](Automation.md#choosing-how-trains-pick-their-route).  A value this version does not know is ignored.  In code, `Layout.setPathPreference`.

You can optionally mark any point as inactive (`"active" : false`).  Automatically chosen paths will never include inactive points.  Since v3.0.0 a path chosen by hand may not pass through or end at one either; a train standing on an inactive point can still be driven away from it.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.setPathPreference(Layout.PathPreference.BALANCED_PRIORITY);
setup.station("Ashby").setPriority(2);
setup.station("Shed").setMayChoose(false);   // never chosen by full autonomy
setup.save();
```

## Pace of operation

`minDelay` and `maxDelay` specify the minimum and maximum delay, in seconds, between locomotive activations.  
The actual value is randomly chosen in this range, and this replaces the need for manual definitions in callbacks. 

Locomotives inactive longer than `maxLocInactiveSeconds` seconds will be prioritized until they get a chance to run. Set to 0 to disable.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.setMinDelay(2);
setup.setMaxDelay(10);
setup.setDefaultLocSpeed(40);
setup.save();
```

## Functions (sounds / lighting)

TrainControl will enable/disable each locomotive's preferred functions, if any, before departure and upon arrival, respectively.  

These preferred functions are set by right-clicking on any keyboard button in the Locomotive Control tab of the UI, and are automatically saved.  Therefore, they cannot be specified in the autonomy JSON.
However, if you want to avoid turning on the functions on departure, set `turnOnFunctionsOnDeparture` to `false`; functions are turned off on arrival only while `turnOffFunctionsOnArrival` is `true`.  Left out of the JSON, the first counts as `true` and the second as `false`.  A good reason to use these settings is to keep operating sounds / lights on between paths in the case of the latter,
 or to skip running sound altogether in the case of the former.

Unless the `speed` is specified within the `loc` object, each locomotive's preferred speed will be used (as set in the TrainControl UI).  If neither is set, the program will revert to `defaultLocSpeed`.
The optional `arrivalFunc` and `departureFunc` function numbers will be toggled when the locomotive is about to reach its destination and about to depart, respectively.  All these settings can be changed
by right-clicking a station's square in the autonomy editor.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.setTurnOnFunctionsOnDeparture(true);
setup.setTurnOffFunctionsOnArrival(true);
setup.save();
```

## Timetables  (v2.1.0+)

TrainControl provides a timetable feature which can be accessed from within the autonomy tab.  This feature allows the capture and subsequent execution of a predetermined sequence of (valid) paths by specific locomotives.  Timetables are stored in the autonomy JSON file and can thus be saved for later use.

To record a timetable path, a valid graph must be loaded.  Then, press the `Capture Locomotive Commands` button and either start autonomous operation, or issue semi-autonomous locomotive commands manually.  Note that in the latter case, you should ensure that all required points are marked as active, since inactive points cannot be passed through or sent to in either mode.  Once you are finished, press the capture button again to un-toggle, and then begin execution by pressing `Execute Timetable`.  It is recommended to have locomotives end where they started.  This way, timetables can be continuously executed.  The `Graceful Stop` button can be used to safely pause timetable execution.

The time between paths will be recorded and replayed.  Timetables can also be built programmatically via `Layout.setTimetable`.

## Locomotive exclusions (v2.1.5+)

You can keep locomotives off a given point by adding them to the list within the `excludedLocs` JSON key on any `Point`.  This can also be set in the autonomy editor: open the square's `Station Settings`, then under `Advanced` set `Allowed trains` to `Blacklist` and pick the locomotives with the pencil (`Choose...`) beside it.  What it does depends on whether the point is a station:

* On a station, the excluded locomotives may not stop there.  Autonomy never chooses it for them, and since v3.0.0 neither the Auto tab nor the track diagram's right-click menu offers it to them either (until then you could still send them there yourself).  They can still pass through it on the way somewhere else, and Return Home routes them through it too.
* On a point that is not a station, the excluded locomotives may never pass it, on any path.

*Since v3.0.0* the list can name the only locomotives allowed instead: add `"excludedLocsMode": "whitelist"` beside `excludedLocs` (in the autonomy editor, set `Allowed trains` to `Whitelist` in the station's `Station Settings`).  Every locomotive the list does not name is then excluded, including one added to the locomotive database later, by the same rules as above.  Without the key - or with `"blacklist"` - the list names the locomotives excluded.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
AutonomySetup.Station ashby = setup.station("Ashby");
ashby.setAllowedTrains(WhichTrains.BLACKLIST, Arrays.asList("BR 111"));
// Only these trains may stop here when arriving from the east
ashby.setAllowedTrains(Side.E, false, WhichTrains.WHITELIST, Arrays.asList("ICE", "BR 103"));
setup.save();
```

## Ensuring network stability (v2.4.7+)

The `maxLatency` setting can be used to configure a network latency threshold (in milliseconds). 

If set above 0, whenever the measured network latency between your computer and the Central Station exceeds the threshold, the power will automatically be turned off.

The lowest allowed nonzero threshold is 100ms.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.setMaxLatency(500);   // below 100 turns the check off
setup.save();
```

## Speed adjustments (v2.4.8+)

The `speedMultiplier` setting on any `Point` will adjust the speed of the incoming locomotive by the set value.

The allowed range is above 0 up to 2.0 (1 to 200 percent in the autonomy editor), with 1.0 (no change to the speed) being the default.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.station("Ashby").setSpeedPercent(80);
setup.setPreArrivalSpeedReduction(50);   // percent, as the Autonomy tab shows it
setup.save();
```

## Displaying locomotive locations on track diagrams (v2.4.9+)

> **Superseded in v3.0.0.** Station names are now placed with **Show a Station Name Here...** in the autonomy editor; a `Point:` label that names a station the setup knows is taken over as a caption whenever the setup opens - one from an older version the first time, one typed today in the track editor the next time the setup is rebuilt - and any other stays plain text.

If you want locomotives to also show up on the track diagram (not just in the graph UI) as they move around, simply create a text label with the value `"Point:StationName"`, where StationName corresponds to the name of the point at that location.  If a locomotive is present at that point, its name will be shown in the label.

## Locomotive concurrency (v2.4.11+)

Use the `maxActiveTrains` preference to control the maximum number of trains that will run concurrently in full autonomy mode.  Set to 0 to allow unlimited trains.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.setMaxActiveTrains(3);
setup.setPrioritizeAfterMinutes(10);
setup.save();
```

## Linking routes (v2.6.1+)

If you want your autonomy configuration to require certain routes, set `activateRoutes` to true, then specify the numerical route IDs in `activateRouteIDs`.  These settings are also available in the UI autonomy options tab.  Listed routes will be activated, while others will be deactivated.  

The chosen routes are required to have a triggering S88, as otherwise they can't fire on their own.

This feature can be used for emergency stop logic, playing sound effects when locomotives reach a certain location, switching safety signals, etc.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.setActivateRoutes(true);
setup.setActivateRouteIDs(Arrays.asList(4, 7));
setup.save();
```

## Returning locomotives home (v2.8.0+)

The `Return Home` button in the autonomy tab sends every locomotive back to the station it belongs at - by default the one it started on.  The same command is available by right-clicking a station on the track diagram.

Unless you say otherwise, a locomotive's home is simply the station it occupied when the layout was loaded.  Locomotives placed afterwards claim the station they are placed on, provided no other locomotive has claimed it already - each station can be the home of only one locomotive, since two locomotives wanting the same station could never both get there.  A locomotive without a home is never asked to move.  In the locomotive list, `*` marks a locomotive standing at its timetable starting point.  A locomotive standing on a station it has been *assigned* to - see below - shows a small house beside its location; a home that was merely derived from where a locomotive started is not marked, since that would be every locomotive on an untouched layout.

You can also say which locomotive belongs at a station, rather than letting it be decided by where trains happened to start.  In the autonomy editor, open a station's `Station Settings` and pick its `Home locomotive` (Control+H over the station opens it).  (Up to v2.8.2 this was on the Autonomy tab's graph.)  `(none)` at the top of the list is how a station gives up its locomotive.  Every station has the setting, so there is always somewhere to make the first assignment.

**Clear All Home Locomotives**, on the autonomy editor's Bulk Tools menu, clears every assignment at once and asks first.  A single station's assignment is cleared by picking `(none)` in its `Home locomotive`, and `Layout.clearHomeLocomotives` does the same thing programmatically.

An assigned station is that locomotive's home whether or not it is standing there, and whether or not it is on the layout at all - an assignment for a locomotive you have not placed is simply ignored until you place it.  Each locomotive belongs at one station only, so assigning it somewhere new releases it from wherever it was assigned before.  Everything you do not assign still falls back to the rule above.

Assignments are saved with the autonomy file.  If one names a locomotive that is no longer in the database, it is reported in the log and dropped, and the rest of the layout loads normally.  Renaming a locomotive keeps its assignment; deleting one removes it.  Assignments cannot be changed while autonomy is doing anything - running, still coming to a stop, or working out a route home - because changing one alters what a run already under way is aiming for.

If you pick a locomotive the station could never hold - one longer than its length limit, or one it excludes - you are told which locomotive and station, and where to look, and asked whether to go ahead.  (*Since v3.0.0* reversibility is not one of these reasons: a non-reversible locomotive may be homed at a terminus - see Returning home under Terminus Stations above.)  The assignment is still yours to make: you may well be setting the station up afterwards.  What it avoids is finding out later from a `Return Home` that says to check the track, when the track is not the problem.

Trains must be stopped before returning them home, so press `Graceful Stop` first if autonomy is running.  The button grays out whenever the command cannot be run, and its tooltip says why: trains are still moving, every locomotive is already home, or nothing on the layout has a home to go back to.

Getting everyone home is rarely as simple as driving each locomotive to its own station, because a station holds only one locomotive at a time - a train cannot go home while another is standing there.  TrainControl works out an order that succeeds, moving trains out of each other's way and bringing them back afterwards where that is what it takes.  The moves are then run one at a time, each waiting for the one before it to arrive rather than merely to set off.

Your timetable is borrowed for the duration and put back afterwards - on success, on failure, and after a graceful stop alike.  Nothing is written to disk unless you save the autonomy file.

If no arrangement can be found, you are told so and nothing moves.  If a path turns out to be blocked once the run is under way - because the layout is no longer in the state the plan was built for - the run stops and says which locomotive was affected, so you can move it clear by hand and try again.

The same functionality is available programmatically via `Layout.triageReturnToHome` (is there anything to do?), `Layout.planReturnToHome` (what would it take?), and `Layout.loadReturnToHomeTimetable`, which loads the plan into the timetable ready for `Layout.executeTimetable`.  Assignments are read and written with `Layout.setHomeLocomotive`, `Layout.clearHomeLocomotives` and `Layout.hasHomeLocomotives`, and are stored per point as `home` in the autonomy JSON.

*Since v3.1.6, in the autonomy editor's setup* (see [Changing the editor's setup from a program](#changing-the-editors-setup-from-a-program)):

```java
setup.station("Ashby").setHome("BR 111");   // null for none
setup.save();
```
