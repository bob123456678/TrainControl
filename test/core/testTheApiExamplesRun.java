package core;

import examples.BuildAGraph;
import examples.ConfigureAutonomy;
import examples.DriveALocomotive;
import examples.KnowYourStation;
import examples.ReactToEvents;
import examples.RunTrainsOnAGraph;
import examples.SimulatedStation;
import examples.SwitchesSignalsAndSensors;
import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import support.TrackPlan;

/**
 * The API examples in test/examples run, against a station that is not there (FR-138): each runs on a simulated station
 * and the line it reports is read back, so a method that still exists but behaves differently fails here.  Every
 * example takes its station as a parameter, and none connects to a real Central Station.  One station per JVM, because
 * it binds a fixed network port, so the examples share one and use names, addresses and sensors that do not meet.
 *
 * MUTATION: change a call in an example so it does something else (turn where it says straight, say), and the line it
 * reports no longer matches.
 */
public class testTheApiExamplesRun
{
    private static support.LayoutSandbox sandbox;

    private static MarklinControlStation station;

    /** The example classes, by source file. */
    private static final String[] EXAMPLES =
    {
        "KnowYourStation", "DriveALocomotive", "SwitchesSignalsAndSensors", "BuildAGraph", "RunTrainsOnAGraph",
        "ReactToEvents", "ConfigureAutonomy"
    };

    /**
     * Public methods of Layout, Edge, Locomotive and MarklinControlStation that nothing in the program calls and that
     * are kept for the people who write against the API (the list is in docs/refactoring.md, "Dead code").  Each must
     * be shown in an example, by the name of the method followed by an opening bracket.
     */
    private static final String[] KEPT_FOR_THE_API =
    {
        "hasOnlyReversingIncoming", "hasOnlyInactiveIncoming", "hasOnlyInactiveNeighbors", "hasOnlyReversingNeighbors",
        "getPointById", "getEdgeById", "getPathLength", "waitForS88Reached", "getPointsInActivePath",
        "clearConfigCommand", "clearLockEdges", "goForward", "goBackward", "getNumPaths", "getTypes", "getLastLatency",
        "getMarklinLocomotives"
    };

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // The layout preference points at a copy, because init reads it.
        sandbox = support.LayoutSandbox.open();

        station = support.TestStationAddress.withNoStation(() -> SimulatedStation.open());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (sandbox != null) sandbox.close();
    }

    /** Whether a report has a line that says exactly this, with a message that prints the report. */
    private static void assertSays(List<String> found, String line)
    {
        assertTrue(found.contains(line), "the example did not report \"" + line + "\"; it reported:\n"
            + String.join("\n", found));
    }

    /** Each of the lines is in the report, in the order given. */
    private static void assertSaysEach(List<String> found, String... lines)
    {
        for (String line : lines) assertSays(found, line);
    }

    /** Whether a report has a line that begins like this. */
    private static void assertHasLine(List<String> found, String start)
    {
        for (String line : found)
        {
            if (line.startsWith(start)) return;
        }

        fail("the example reported no line beginning \"" + start + "\"; it reported:\n"
            + String.join("\n", found));
    }

    /** The station tells what it holds, and a power switch it is asked to make is confirmed by the answer. */
    @Test
    public void testKnowYourStation() throws Exception
    {
        station.newMM2Locomotive("Known locomotive", 63);

        List<String> found = KnowYourStation.run(station);

        assertSaysEach(found,
            "This station is a simulation",
            "Locomotive Known locomotive: address 63, MM2, 5 functions",
            "Power off, confirmed by the station: true (now false)",
            "Power on, confirmed by the station: true (now true)");

        assertTrue(station.getLastLatency() >= 0, "a latency is a number of milliseconds, never negative");

        station.deleteLoc("Known locomotive");
    }

    /**
     * Every direction, speed and function the example sets reads back as set, and it leaves the locomotive standing.
     */
    @Test
    public void testDriveALocomotive() throws Exception
    {
        List<String> found = DriveALocomotive.run(station);

        assertSaysEach(found,
            "after goBackward: going backward true, going forward false",
            "after goForward: going backward false, going forward true",
            "after turning around twice: going forward true",
            "after setSpeed(40): speed 40",
            "after stop: speed 0",
            "light true, F1 false, F2 true of 5 functions",
            "function 5 exists: false",
            "after a pulse on F3: false",
            "after lightsOff: light false",
            "after functionsOff: F2 false",
            "after applying the preferred setup: F2 true, speed 30");

        assertHasLine(found, "journeys run: 0, total run time: ");

        MarklinLocomotive loco = station.getLocByName(DriveALocomotive.NAME);

        assertEquals(loco.getSpeed(), 0, "the example leaves the locomotive standing");

        assertFalse(loco.getF(2), "and with its functions off");
    }

    /**
     * Switches and signals take the setting they are given, the sensor is read as set, and the stored route throws what
     * it holds and is gone again at the end.
     */
    @Test(timeOut = 120000)
    public void testSwitchesSignalsAndSensors() throws Exception
    {
        boolean thereBefore = station.getAccessoryByAddressIfPresent(299, org.traincontrol.base.Accessory.accessoryDecoderType.MM2) != null;

        List<String> found = SwitchesSignalsAndSensors.run(station);

        assertSaysEach(found,
            "after turn: turned true, straight false",
            "after straight: turned false, straight true",
            "after doSwitch: turned true",
            "after red: red true, green false",
            "after green: red false, green true",
            "switch 5 turned: false",
            "switch 5 found by address: Switch 5");

        assertHasLine(found, "switch 299 exists: " + thereBefore + ", its state ");

        assertSaysEach(found,
            "sensor 900 known: true",
            "sensor 900 occupied: true",
            "sensor 900 occupied now: false",
            "routes: true",
            "after the route: switch 5 turned true, signal 6 red true",
            "route still stored after deleteRoute: false");

        assertEquals(station.getAccessoryByAddressIfPresent(299, org.traincontrol.base.Accessory.accessoryDecoderType.MM2) != null,
            thereBefore, "asking about an accessory that is not there must not make it up");
    }

    /**
     * The graph answers what it was built to answer, a changed setting or lock is gone, and a saved graph loads again
     * the same.
     */
    @Test
    public void testBuildAGraph() throws Exception
    {
        List<String> found = BuildAGraph.run(station);

        assertSays(found, "points: 4, edges: 5");

        assertSays(found, "point by id: Station 1");

        assertHasLine(found, "edge by name: Station 1");

        assertHasLine(found, "edge by id: Station 1");

        assertSaysEach(found,
            "edge to an unknown point: null",
            "leaving Pre Arrival: 2, arriving at Pre Arrival: 1",
            "every way into Pre Arrival is from a reversing point: false",
            "after making Main Track reversing: true, and every neighbor of Station 1 reversing: true",
            "every way into Pre Arrival is from an inactive point: false",
            "after switching Main Track off: true, and every neighbor of Station 1 inactive: true");

        assertHasLine(found, "shortest way: [Station 1 -> ");

        assertSaysEach(found,
            "its length: 260",
            "settings on Pre Arrival to Station 1: 2",
            "after clearing Signal 1: 1",
            "locks held by the way out of Station 1: 1",
            "after removing one: 0",
            "after clearing them all: 0",
            "reloaded: valid true, points 4, edges 5",
            "locks on the way out of Station 1 after reloading: 1");
    }

    /**
     * The autonomy setup takes a station's settings and two global ones, refuses a negative length with the editor's
     * message, and a setup read again after the save has them; then a rename, a page, the bulk tools and
     * the configuration steps (FR-327).
     *
     * MUTATION: in `AutonomySetup.save`, skip `session.save()` and the setup read again has the old values.
     */
    @Test
    public void testConfigureAutonomy() throws Exception
    {
        List<String> found = ConfigureAutonomy.run(station);

        assertHasLine(found, "stations: ");

        assertSaysEach(found,
            "refused: " + org.traincontrol.util.I18n.t("autosetup.ui.errorMaxTrainLengthNegative"),
            "BottomMainC: TERMINUS, max length 30, speed 80%",
            "default speed 40, prioritize after 5 minutes",
            "renamed: Bottom Main B, caption shown: true",
            "first page in use: false",
            "maximum lengths cleared: 1, BottomMainC now 0",
            "captions removed: 1, shown again: true",
            "opened both ways: 41, homes cleared: 0, homes from placed trains: 4, lengths cleared: 6",
            "links: 4, To the bottom pairs with 2 - Bottom 10,9",
            "one-way squares: 7, BottomMainC departs [W]",
            "lengths given: 62, steps left: 0",
            "paused: [Example train]",
            "in use: Sunday, exported: true",
            "new, in use: Blank, trains on it: 0",
            "imported, in use: Monday, trains taken off: 4",
            "configurations: [Main], in use: Main");
    }

    /**
     * A train set off by the layout is seen leaving, passing its sensor and arriving, and stands at its destination.
     */
    @Test(timeOut = 120000)
    public void testRunTrainsOnAGraph() throws Exception
    {
        List<String> found = RunTrainsOnAGraph.run(station);

        assertSaysEach(found,
            "running: true",
            "set off from Platform A for Platform B, over [Crossing, Platform A, Platform B]",
            "passed sensor 922, sensors reached so far: [Crossing, Platform A], "
            + "last point reached: Platform A",
            "moved on from sensor 922",
            "arrived at Platform B, points reached: [Crossing, Platform A, Platform B]",
            "the train arrived: true",
            "still running after stop: false",
            "the train stands at: Platform B",
            "journeys run by the train: 1",
            "the layout's callback heard of changes: true",
            "timetable: Example train from Platform A to Platform B",
            "delay 5 s, first not yet run: 0",
            "entry deleted: true, entries left: 0",
            "entries after Clear: 0");
    }

    /**
     * A sensor makes a thread of the example's own act, a sensor starts the stored route, and the commands are counted.
     */
    @Test(timeOut = 120000)
    public void testReactToEvents() throws Exception
    {
        List<String> found = ReactToEvents.run(station);

        assertSaysEach(found,
            "sensor 930 known: true",
            "a train passed sensor 930, switch 7 turned",
            "a train came back to sensor 930, switch 7 straight again",
            "the sensor went clear and occupied once more",
            "switch 8 turned by the route: true",
            "commands sent while this ran: true");

        assertNull(station.getRoute(ReactToEvents.ROUTE), "the example removes the route it stored");

        assertTrue(station.getAccessoryByName("Switch 7").isStraight(),
            "switch 7 was turned and then set straight again");
    }

    /**
     * `FullAutonomyExample` (in src/, with AutomationAPI.md) sets a train off by itself: one of its two trains leaves,
     * no faster than its preferred speed, under its station's signal set green, and the other waits for the shared
     * track.  Its code is called by reflection, as its only public door is a `main` that opens a real station; the run
     * has no handle, so retiring every Layout ends it.  Missing trains, accessories and sensors are made, and the
     * preferred speeds it writes are put back.
     *
     * MUTATION: in `Layout.runLocomotives`, drop `this.running = true;`, and no train sets off.
     */
    @Test(timeOut = 120000)
    public void testTheFullAutonomyExampleSetsATrainOff() throws Exception
    {
        final String[] trains = {"SNCF 422365", "140 024-1 DB AG"};
        final int[] speeds = {30, 50};
        final String[] signals = {"Signal 1", "Signal 2"};

        java.util.Map<String, Integer> preferredWas = new java.util.HashMap<>();
        java.util.List<String> made = new java.util.ArrayList<>();

        for (int i = 0; i < trains.length; i++)
        {
            if (station.getLocByName(trains[i]) == null)
            {
                station.newMM2Locomotive(trains[i], 70 + i);
                made.add(trains[i]);
            }

            preferredWas.put(trains[i], station.getLocByName(trains[i]).getPreferredSpeed());
        }

        for (int address : new int[] {1, 2})
        {
            if (station.getAccessoryByName("Signal " + address) == null)
            {
                station.newSignal(address, org.traincontrol.base.Accessory.accessoryDecoderType.MM2, false);
            }

            if (!station.isFeedbackSet(Integer.toString(address))) station.newFeedback(address, null);

            station.setFeedbackState(Integer.toString(address), false);
        }

        if (station.getAccessoryByName("Switch 10") == null)
        {
            station.newSwitch(10, org.traincontrol.base.Accessory.accessoryDecoderType.MM2, false);
        }

        if (!station.isFeedbackSet("3")) station.newFeedback(3, null);

        station.setFeedbackState("3", false);

        station.go();

        assertTrue(station.waitForPowerState(true, 10000), "precondition: the power did not come on");

        try
        {
            Method code = Class.forName("org.traincontrol.examples.FullAutonomyExample")
                .getDeclaredMethod("execCode", MarklinControlStation.class);

            code.setAccessible(true);
            code.invoke(null, station);

            int moving = -1;

            for (int waited = 0; waited < 30000 && moving < 0; waited += 100)
            {
                for (int i = 0; i < trains.length; i++)
                {
                    if (station.getLocByName(trains[i]).getSpeed() > 0) moving = i;
                }

                if (moving < 0) Thread.sleep(100);
            }

            assertTrue(moving >= 0, "neither of the example's trains set off within 30 seconds");

            for (int i = 0; i < trains.length; i++)
            {
                assertEquals(station.getLocByName(trains[i]).getPreferredSpeed(), speeds[i], trains[i]
                    + " was not given the preferred speed the example says");
            }

            // At most that speed: it is slowed for the arrival once past the shared track
            assertTrue(station.getLocByName(trains[moving]).getSpeed() <= speeds[moving], trains[moving]
                + " runs faster than the preferred speed the example gives it: "
                + station.getLocByName(trains[moving]).getSpeed());

            assertTrue(station.getAccessoryByName(signals[moving]).isGreen(), trains[moving] + " set off with "
                + signals[moving] + " not green");

            assertEquals(station.getLocByName(trains[1 - moving]).getSpeed(), 0, trains[1 - moving] + " set off too,"
                + " over the track the two trains share");
        }
        finally
        {
            org.traincontrol.automation.RunControl.retireEveryLayout();

            for (String train : trains)
            {
                station.getLocByName(train).setSpeed(0);
                station.getLocByName(train).setPreferredSpeed(preferredWas.get(train));
            }

            for (String train : made) station.deleteLoc(train);
        }
    }

    /**
     * The sample's shape for one train, simulating itself: "API A", then "API way", then "API B".
     */
    private static Layout oneWay(Layout layout, Locomotive train) throws Exception
    {
        TrackPlan plan = TrackPlan.on(layout, station, 47800).stations("API A").plain("API way").stations("API B")
            .rail("API A", "API way").rail("API way", "API B");

        layout.getPoint("API A").setLocomotive(train);

        return plan.simulated();
    }

    /**
     * A callback set to null is taken off, as AutomationAPI.md says: the train makes its whole trip without it (OB-796).
     *
     * MUTATION: in `Locomotive.setCallback`, put whatever is given, and the trip breaks off where the callback was due.
     */
    @Test(timeOut = 60000)
    public void testACallbackSetToNullIsTakenOff() throws Exception
    {
        Locomotive train = station.newMM2Locomotive("Callback train", 64);
        List<String> heard = Collections.synchronizedList(new ArrayList<>());

        try
        {
            Layout layout = oneWay(new Layout(station), train);

            for (String name : new String[] {Layout.CB_ROUTE_START, Layout.CB_ROUTE_PROG, Layout.CB_PRE_ARRIVAL, Layout.CB_ROUTE_END})
            {
                train.setCallback(name, loc -> heard.add(name));
                train.setCallback(name, null);
            }

            assertTrue(layout.executePath(TrackPlan.path(layout, "API A", "API way", "API B"), train, 40, null),
                "the train did not make its trip");
            assertEquals(layout.getLocomotiveLocation(train), layout.getPoint("API B"), "the train did not arrive");
            assertEquals(heard, Collections.emptyList(), "a callback taken off was still called");
        }
        finally
        {
            station.deleteLoc(train.getName());
        }
    }

    /** Whether the train's preset function, F2, was on along the way of a trip from "API A" to "API B". */
    private static boolean presetOnTheWay(Layout layout, Locomotive train) throws Exception
    {
        AtomicBoolean on = new AtomicBoolean();

        train.setCallback(Layout.CB_ROUTE_PROG, loc -> on.set(loc.getF(2)));
        layout.moveLocomotive(train.getName(), "API A", false);

        assertTrue(layout.executePath(TrackPlan.path(layout, "API A", "API way", "API B"), train, 40, null),
            "precondition: the train did not make its trip");

        return on.get();
    }

    /**
     * On a railway in code, the callbacks of `applyDefaultLocCallbacks` switch the functions preset in the window by
     * that railway's own two settings, also where the station holds another railway, which building this one ended
     * (OB-796).
     *
     * MUTATION: in `Layout.applyDefaultLocCallbacks`, ask only the station's `getAutoLayoutIfLoaded()`, and it fails.
     */
    @Test(dataProvider = "yesAndNo", timeOut = 60000)
    public void testTheDefaultCallbacksSwitchThePresetFunctions(boolean anotherLoaded) throws Exception
    {
        Locomotive train = station.newMM2Locomotive("Preset train", 64);

        train.setPreferredFunctions(new boolean[] {false, false, true, false, false});
        station.clearAutoLayout();

        if (anotherLoaded) station.getAutoLayout().setTurnOnFunctionsOnDeparture(false);

        try
        {
            Layout layout = oneWay(new Layout(station), train);

            layout.applyDefaultLocCallbacks(train);

            assertTrue(presetOnTheWay(layout, train), "the preset function stayed off");
            assertTrue(train.getF(2), "the preset function went off on arrival, which this railway does not ask for");

            layout.setTurnOffFunctionsOnArrival(true);

            assertTrue(presetOnTheWay(layout, train), "the preset function was off on the second trip");
            assertFalse(train.getF(2), "the preset function stayed on after the arrival");

            layout.setTurnOnFunctionsOnDeparture(false);

            assertFalse(presetOnTheWay(layout, train), "the preset function came on, though this railway leaves it off");
        }
        finally
        {
            station.clearAutoLayout();
            station.deleteLoc(train.getName());
        }
    }

    @DataProvider
    public static Object[][] yesAndNo()
    {
        return new Object[][] {{false}, {true}};
    }

    /**
     * A train whose callbacks an earlier railway set runs by the settings of the one loaded now, as in the window after
     * its railway is built again.
     *
     * MUTATION: in `Layout.applyDefaultLocCallbacks`, ask the railway that set them whether or not it has ended, and it fails.
     */
    @Test(timeOut = 60000)
    public void testTheDefaultCallbacksFollowTheRailwayLoadedSince() throws Exception
    {
        Locomotive train = station.newMM2Locomotive("Preset train", 64);

        train.setPreferredFunctions(new boolean[] {false, false, true, false, false});
        station.clearAutoLayout();

        try
        {
            new Layout(station).applyDefaultLocCallbacks(train);

            Layout loaded = oneWay(station.getAutoLayout(), train);

            loaded.setTurnOnFunctionsOnDeparture(false);

            assertFalse(presetOnTheWay(loaded, train), "the train went by the settings of a railway that has ended");
        }
        finally
        {
            station.clearAutoLayout();
            station.deleteLoc(train.getName());
        }
    }

    /**
     * Each example takes its station as a parameter, has a main to run by itself, and none opens a real station: the
     * only init in the folder is the simulation.
     */
    @Test
    public void testNoExampleReachesForARealStation() throws Exception
    {
        for (String name : EXAMPLES)
        {
            Class<?> example = Class.forName("examples." + name);

            Method run = null;

            for (Method each : example.getDeclaredMethods())
            {
                if (each.getName().equals("run")) run = each;
            }

            assertNotNull(run, name + " has no run method");

            assertTrue(Modifier.isPublic(run.getModifiers()) && Modifier.isStatic(run.getModifiers()),
                name + ".run must be public and static, so a program can call it with its own station");

            assertEquals(Arrays.asList(run.getParameterTypes()), Arrays.<Class<?>>asList(MarklinControlStation.class),
                name + ".run takes the station and nothing else");

            example.getDeclaredMethod("main", String[].class);
        }

        int inits = 0;

        for (File source : sources())
        {
            String code = code(source);

            Matcher matcher = Pattern.compile("\\binit\\s*\\(([^)]*)\\)").matcher(code);

            while (matcher.find())
            {
                inits++;

                assertEquals(source.getName(), "SimulatedStation.java",
                    source.getName() + " opens a station itself; only SimulatedStation may, and it simulates");

                assertTrue(matcher.group(1).replace(" ", "").startsWith("null,true,"),
                    "the station SimulatedStation opens must be a simulation: init(" + matcher.group(1) + ")");
            }
        }

        assertEquals(inits, 1, "exactly one init in the examples, the simulated one");
    }

    /**
     * The methods kept for the people who use the API are shown in the examples, so the promise made when they were
     * kept (FR-138) cannot lapse when an example is edited.
     */
    @Test
    public void testEveryKeptMethodIsShown() throws Exception
    {
        StringBuilder all = new StringBuilder();

        for (File source : sources()) all.append(code(source)).append('\n');

        for (String method : KEPT_FOR_THE_API)
        {
            assertTrue(Pattern.compile("\\." + method + "\\s*\\(").matcher(all).find(),
                "no example calls " + method + "; it is kept for API users and must be shown (FR-138)");
        }
    }

    /** The example sources. */
    private static File[] sources()
    {
        File[] files = new File("test/examples").listFiles((dir, name) -> name.endsWith(".java"));

        assertNotNull(files, "the examples folder is not where this expects it");

        assertEquals(files.length, EXAMPLES.length + 1, "an example is not listed in this test, or one is missing");

        return files;
    }

    /** A Java file's code, without comments and text in quotes. */
    private static String code(File source) throws Exception
    {
        String text = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);

        return text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ").replaceAll("\"(\\\\.|[^\"\\\\])*\"", "\"\"");
    }
}
