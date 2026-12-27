package core;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.StandingRules;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import static org.testng.Assert.*;

/**
 * Allowed trains per arrival side and per action (FR-260), on `single-switch`, with `Approach` set up as the user's
 * St31Apost: trains may turn there; from the west (the user's north) nobody stops and every train runs through; from
 * the east only Q stops, and only MX 26 runs through, so Q must turn.  `testPointAllowed` (test/unit) tests one cell
 * alone.
 */
public class testTrainsBySide
{
    private static support.Scenario scenario;
    private static AutonomySession session;
    private static JSONObject pristine;
    private static TileKey approach, westEnd;
    private static Locomotive q, mx, plain;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = support.Scenario.openSimulated("single-switch");
        session = scenario.getSession();
        pristine = session.edits().snapshotSetup();
        approach = scenario.tile(3, 3);
        westEnd = scenario.tile(1, 3);

        Locomotive[] made = new Locomotive[3];

        String[] names = {"Sides Q", "Sides MX 26", "Sides plain"};

        for (int i = 0; i < made.length; i++) made[i] = scenario.newTrain(names[i], 3121 + i);

        q = made[0];
        mx = made[1];
        plain = made[2];
        plain.setReversible(false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    /** St31Apost, from the pristine setup. */
    private static void st31()
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));

        session.stations().setStopsAndRunsThrough(approach, true, true);
        session.stations().setPointFlag(approach, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setAutoDestination(approach, true);

        session.stations().setWhichTrains(approach, Side.W, false, WhichTrains.WHITELIST, Collections.<String>emptyList());
        session.stations().setWhichTrains(approach, Side.E, false, WhichTrains.WHITELIST, Collections.singletonList(q.getName()));
        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));
    }

    private static Layout build() throws Exception
    {
        Layout railway = scenario.build();

        assertTrue(railway.isValid(), "the setup does not build: " + Layout.getLastError());

        return railway;
    }

    private static List<Point> copies(Layout railway)
    {
        List<Point> out = new ArrayList<>();

        for (String name : session.getStationIndex().pointNamesAt(approach)) out.add(railway.getPoint(name));

        return out;
    }

    /** Approach's copy a train stands on facing this way: the plain one, or the one it turned on. */
    private static Point copy(Layout railway, String facing, boolean turned)
    {
        for (Point each : copies(railway))
        {
            if (facing.equals(each.getCopyFacing()) && turned == (each.isTerminus() || each.isReversing())) return each;
        }

        throw new AssertionError("Approach has no " + (turned ? "turning" : "plain") + " copy facing " + facing);
    }

    private static List<List<Edge>> pathsFrom(Layout railway, Locomotive loc, Point from)
    {
        for (Point each : railway.getPoints())
        {
            if (each.getCurrentLocomotive() != null) each.setLocomotive(null);
        }

        from.setLocomotive(loc);

        return railway.getPossiblePaths(loc, false);
    }

    /** Whether a trip from one station to another runs over Approach for this train. */
    private static boolean runsOver(Layout railway, Locomotive loc, String from, String to)
    {
        for (List<Edge> path : pathsFrom(railway, loc, railway.getPoint(from)))
        {
            if (path.get(path.size() - 1).getEnd() != railway.getPoint(to)) continue;

            for (Edge e : path.subList(0, path.size() - 1))
            {
                if (copies(railway).contains(e.getEnd())) return true;
            }
        }

        return false;
    }

    /** The copies of Approach a train may end a trip on, coming from a station. */
    private static List<String> endsFrom(Layout railway, Locomotive loc, String from)
    {
        List<String> out = new ArrayList<>();

        for (List<Edge> path : pathsFrom(railway, loc, railway.getPoint(from)))
        {
            Point end = path.get(path.size() - 1).getEnd();

            if (copies(railway).contains(end) && railway.isOfferableToOperator(end, loc)) out.add(end.getName());
        }

        return out;
    }

    /**
     * The user's rule, end to end: west to east every train runs over Approach and none stops there; east to west only
     * MX 26 runs over; Q coming from the east may stop only on the copy it turns on, and standing on the plain copy it
     * may not carry on west (stopping, then going on, would be running through in two steps).
     *
     * MUTATION: put back `e.getStart().excludes(loc) && !isAStationSquare(e.getStart())` in `Layout.isPathClear` and Q
     * runs east to west; drop the through cell from `Point.excludes` and Q is offered the plain copy; have
     * `Journeys.setsOffFrom` answer `standing` and Q standing on the plain copy has no route; drop the through cell's
     * test from `Journeys.turningCopyBarring` and MX 26 standing there is turned rather than let carry on west.
     */
    @Test
    public void testTheSt31RuleRunsEndToEnd() throws Exception
    {
        st31();

        Layout railway = build();

        for (Locomotive loc : Arrays.asList(q, mx, plain))
        {
            assertTrue(runsOver(railway, loc, "WestEnd", "MainPlatform"),
                loc.getName() + " cannot run west to east over Approach, which lets every train through that way");

            assertEquals(endsFrom(railway, loc, "WestEnd"), Collections.emptyList(),
                loc.getName() + " may stop at Approach coming from the west, where nobody may stop");
        }

        assertTrue(runsOver(railway, mx, "MainPlatform", "WestEnd"), "MX 26 cannot run east to west over Approach");
        assertFalse(runsOver(railway, q, "MainPlatform", "WestEnd"),
            "Q runs east to west over Approach, whose run-through list from the east names only MX 26");
        assertFalse(runsOver(railway, plain, "MainPlatform", "WestEnd"),
            "a train not on the run-through list from the east runs over Approach that way");

        assertEquals(endsFrom(railway, q, "MainPlatform"),
            Collections.singletonList(copy(railway, "E", true).getName()),
            "Q coming from the east may end its trip somewhere other than the copy it turns on");
        assertEquals(endsFrom(railway, mx, "MainPlatform"), Collections.emptyList(),
            "MX 26 may stop at Approach coming from the east, where only Q may stop");

        // Q standing on the plain copy may not carry on west, so it sets off turned, from the turning copy (D222)
        List<List<Edge>> turning = pathsFrom(railway, q, copy(railway, "W", false));

        assertFalse(turning.isEmpty(), "Q standing on the plain copy, which may turn there, has no route");

        for (List<Edge> path : turning)
        {
            assertEquals(path.get(0).getStart(), copy(railway, "E", true), "Q set off from elsewhere: " + path);
            assertNotEquals(path.get(path.size() - 1).getEnd(), railway.getPoint("WestEnd"), "Q carried on west");
        }

        assertEquals(pathsFrom(railway, plain, copy(railway, "W", false)), Collections.emptyList(),
            "a train that cannot reverse, standing on the plain copy, may carry on west or turn");
        assertTrue(pathsFrom(railway, mx, copy(railway, "W", false)).stream()
            .anyMatch(path -> path.get(path.size() - 1).getEnd() == railway.getPoint("WestEnd")),
            "MX 26 standing there may not carry on west, which it may run through");
        assertFalse(pathsFrom(railway, q, copy(railway, "E", true)).isEmpty(), "Q, turned there, may not leave east");

        Layout reloaded = Layout.fromJSON(railway.toJSON(), scenario.getModel());

        assertFalse(runsOver(reloaded, q, "MainPlatform", "WestEnd"), "an export lost the cells per side");
        assertTrue(runsOver(reloaded, mx, "MainPlatform", "WestEnd"), "an export lost the cells per side");
    }

    /**
     * A square-wide choice keeps a grid per side, setting only the cells the one list stands for: a station's Stop cells,
     * its Run through cells kept; a non-station's Run through cells, which agree then and fold the grid (FR-260).
     *
     * MUTATION: in `SetupStations.storeTrains`, set the Stop cells at a non-station too, and this fails.
     */
    @Test
    public void testASquareWideChoiceSetsTheCellsTheOneListStandsFor()
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));
        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));
        session.stations().setWhichTrains(approach, WhichTrains.WHITELIST, Collections.singletonList(q.getName()));

        assertTrue(session.stations().hasTrainsBySide(approach), "a square-wide choice dropped a station's grid");
        assertEquals(session.stations().getTrainList(approach, Side.E, true), Collections.singletonList(mx.getName()),
            "a square-wide choice changed a station's Run through cell");
        assertEquals(session.stations().getTrainList(approach, Side.W, false), Collections.singletonList(q.getName()),
            "a station's Stop cell did not take the square-wide choice");

        session.stations().setStopsAndRunsThrough(approach, false, true);
        session.stations().setWhichTrains(approach, WhichTrains.BLACKLIST, Collections.singletonList(q.getName()));

        for (Side side : Arrays.asList(Side.E, Side.W))
        {
            assertEquals(session.stations().getWhichTrains(approach, side, true), WhichTrains.BLACKLIST,
                "a non-station's Run through cell from the " + side + " did not take the square-wide choice");
        }

        assertFalse(session.stations().hasTrainsBySide(approach), "a non-station's cells agree but kept the grid");
    }

    /**
     * On a square that is no station, the run-through cells give per-direction passing: every train west to east, only
     * MX 26 east to west.  Its stop cells mean nothing; cells that agree again are the one list again.
     *
     * MUTATION: have `Journeys.barsPassing` read the one list on every point and this fails.
     */
    @Test
    public void testANonStationLetsTrainsThroughOneWayOnly() throws Exception
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));
        session.stations().setStopsAndRunsThrough(approach, false, true);
        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));
        session.stations().setWhichTrains(approach, Side.E, false, WhichTrains.WHITELIST, Collections.<String>emptyList());

        Layout railway = build();

        for (Locomotive loc : Arrays.asList(q, mx, plain))
        {
            assertTrue(runsOver(railway, loc, "WestEnd", "MainPlatform"), loc.getName() + " cannot pass west to east");
            assertEquals(runsOver(railway, loc, "MainPlatform", "WestEnd"), loc == mx,
                loc.getName() + " east to west, which only MX 26 may pass");
        }

        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.ALL, null);

        assertFalse(session.stations().hasTrainsBySide(approach), "run-through cells that agree were kept per side");
    }

    /**
     * An old setup's one list reads, routes and saves as before: a station's list bars stopping, every train still runs
     * through, and a cell set to what it already reads leaves the file byte for byte as it was.
     *
     * MUTATION: in `SetupStations.setWhichTrains` by side, always write the grid and the file changes; read a
     * station's through cells as its list and the first read fails.
     */
    @Test
    public void testAnOldSetupReadsRoutesAndSavesAsBefore() throws Exception
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));
        session.stations().setWhichTrains(approach, WhichTrains.WHITELIST, Collections.singletonList(q.getName()));
        session.save();

        byte[] before = savedSetup();

        assertEquals(session.stations().getWhichTrains(approach, Side.E, true), WhichTrains.ALL,
            "a station's one list reads as keeping trains from running through");
        assertEquals(session.stations().getTrainList(approach, Side.W, false), Collections.singletonList(q.getName()),
            "a station's one list does not read as who may stop");

        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));

        assertTrue(session.stations().hasTrainsBySide(approach), "a cell unlike the others was not kept per side");

        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.ALL, null);
        session.stations().setWhichTrains(approach, Side.E, false, WhichTrains.WHITELIST, Collections.singletonList(q.getName()));

        assertFalse(session.stations().hasTrainsBySide(approach), "cells that read as the one list were kept per side");

        session.save();

        assertEquals(new String(savedSetup(), "UTF-8"), new String(before, "UTF-8"),
            "a setup whose cells agree saved differently");

        String built = session.buildConfiguration();

        assertFalse(built.contains(Point.TRAINS_BY_SIDE) || built.contains(Point.ARRIVAL_SIDE),
            "a setup whose cells agree built with cells per side");

        Layout railway = build();

        assertTrue(runsOver(railway, mx, "MainPlatform", "WestEnd"),
            "MX 26 no longer runs through a station whose one list names only Q");
        assertEquals(endsFrom(railway, mx, "MainPlatform"), Collections.emptyList(), "MX 26 may stop there");
    }

    private static byte[] savedSetup() throws Exception
    {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        File[] files = new File(scenario.getFolder(), "config/autonomy").listFiles();

        Arrays.sort(files);

        for (File each : files)
        {
            if (each.isFile()) out.write(Files.readAllBytes(each.toPath()));
        }

        return out.toByteArray();
    }

    /**
     * Return Home keeps to the cells: Q, homed north of Approach, has no way home over it from the east, nor from its
     * plain copy, while MX 26 has.
     *
     * MUTATION: put back `!p.excludes(loc) || this.layout.isAStationSquare(p)` in `HomeStaging.canEnter` and Q is
     * planned over Approach; drop the origin's check in `HomeStaging` and Q is planned on from the plain copy.
     */
    @Test
    public void testReturnHomeKeepsToTheCells() throws Exception
    {
        for (Locomotive loc : Arrays.asList(q, mx))
        {
            st31();
            session.stations().setPointProperty(westEnd, "home", loc.getName());

            Layout railway = build();

            pathsFrom(railway, loc, railway.getPoint("MainPlatform"));

            HomeStaging.Plan plan = railway.planReturnToHome();

            assertEquals(plan.getOutcome() == HomeStaging.Outcome.READY, loc == mx,
                loc.getName() + " going home over Approach from the east: " + plan.getOutcome() + plan.getReasons());

            pathsFrom(railway, loc, copy(railway, "W", false));

            plan = railway.planReturnToHome();

            assertEquals(plan.getOutcome() == HomeStaging.Outcome.READY, loc == mx,
                loc.getName() + " going home on from the plain copy: " + plan.getOutcome() + plan.getReasons());
        }

        // Homed east, a train on the plain copy goes home by turning if it may turn, as getPossiblePaths sets off
        for (Locomotive loc : Arrays.asList(q, plain))
        {
            st31();
            session.stations().setPointProperty(scenario.tile(7, 3), "home", loc.getName());

            Layout railway = build();

            pathsFrom(railway, loc, copy(railway, "W", false));

            HomeStaging.Plan plan = railway.planReturnToHome();

            assertEquals(plan.getOutcome() == HomeStaging.Outcome.READY, loc == q,
                loc.getName() + " going home east from the plain copy: " + plan.getOutcome() + plan.getReasons());
        }
    }

    /**
     * A train standing on the plain copy that may not run through sets off by turning where it may (D222): Q's trip
     * leaves back east, turned; a train that cannot reverse stays, and why it does not move names the square.
     *
     * MUTATION: take `turnsToSetOff` out of `Journeys.executePathInternal` and Q's trip is refused, or its re-stand and Q
     * runs with the plain copy still holding it; take `whyItCannotGoOnNorTurn` out of `LayoutExplanations` and the
     * train that cannot reverse is given no reason; start `pickPath` or `explainDestinations` where the train stands
     * and they find Q no trip; drop the side from `Journeys.turningCopyBarring` and Q, barred both ways, sets off from
     * the other side's turning copy one way.
     */
    @Test(timeOut = 120000)
    public void testATrainThatMayNotGoOnSetsOffByTurning() throws Exception
    {
        st31();

        Layout railway = scenario.buildSimulated();

        pathsFrom(railway, plain, copy(railway, "W", false));

        String why = org.traincontrol.util.I18n.f("autolayout.why.startMayNotRunThroughNorTurn", "Approach");

        assertEquals(railway.explainCannotStart(plain), why, "autonomy's reason the train that cannot reverse waits");
        assertEquals(railway.explanations().explainCannotStart(plain, true), why, "the reason by hand");

        List<Edge> trip = null;

        for (List<Edge> path : pathsFrom(railway, q, copy(railway, "W", false)))
        {
            if (path.get(path.size() - 1).getEnd() == railway.getPoint("MainPlatform")) trip = path;
        }

        assertNotNull(trip, "Q on the plain copy has no trip to MainPlatform");
        assertNull(railway.explainCannotStart(q), "Q, which may turn there, was given a reason not to start");
        assertNull(railway.explainDestinations(q, true).get("MainPlatform"), "why Q may not be sent to MainPlatform");
        assertNotNull(railway.pickPath(q), "autonomy finds Q no trip from the plain copy");

        boolean forward = q.goingForward();

        // Off the plain copy once its route runs, standing on the copy it sets off from
        Point plainCopy = copy(railway, "W", false);
        Locomotive[] leftOnThePlainCopy = {q};

        q.setCallback(Layout.CB_ROUTE_START, l -> leftOnThePlainCopy[0] = plainCopy.getCurrentLocomotive());

        try
        {
            assertTrue(railway.executePath(trip, q, 30, null), "Q's trip from the plain copy was refused");
        }
        finally
        {
            q.setCallback(Layout.CB_ROUTE_START, l -> { });
        }

        assertNull(leftOnThePlainCopy[0], "Q's route ran with Q still on the plain copy");
        assertEquals(q.goingForward(), forward, "Q was not turned both where it set off and at MainPlatform's buffer");
        assertEquals(railway.getPoint("MainPlatform").getCurrentLocomotive(), q, "Q did not arrive");

        // Barred both ways, it sets off from the turning copy for the side it came in by, each way
        session.stations().setWhichTrains(approach, Side.W, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));

        Layout both = build();

        for (String facing : new String[] {"W", "E"})
        {
            List<List<Edge>> paths = pathsFrom(both, q, copy(both, facing, false));

            assertFalse(paths.isEmpty(), "Q facing " + facing + " on Approach, barred both ways, has no route");

            for (List<Edge> path : paths)
            {
                assertEquals(path.get(0).getStart(), copy(both, "W".equals(facing) ? "E" : "W", true),
                    "Q facing " + facing + " set off from elsewhere: " + path);
            }
        }

        // Nor is it told it reaches no station when only the way it may not go has none
        session.stations().setAutoDestination(westEnd, false);
        session.stations().setPointFlag(westEnd, AutonomyBuilder.MUST_REVERSE, false);

        Layout noWest = build();

        pathsFrom(noWest, q, copy(noWest, "W", false));

        assertNull(noWest.explainCannotStart(q), "Q, which sets off turned, was told it reaches no station");
    }

    /**
     * A set-off by turning refused by the lock (its end taken) or once its route is set (a stop, the power off, the
     * connection replaced) sends no turn: Q stands back on the plain copy, unturned, its tail and route with it.  A
     * trip from another station is refused as not where Q stands, Q neither turned nor moved.
     *
     * MUTATION: send `switchDirection` before `configureAndLockPath` in `Journeys.executePathInternal`, or pass
     * the `giveBackUnrun` there no `stood`, and Q is left turned or on the turning
     * copy; drop `setsOffFrom(standing, loc) != start` from `Journeys.turnsToSetOff` and the trip from MainPlatform runs.
     */
    @Test(timeOut = 120000)
    public void testARefusedSetOffSendsNoTurn() throws Exception
    {
        st31();

        Layout railway = scenario.buildSimulated();

        Point plainCopy = copy(railway, "W", false);

        List<Edge> elsewhere = pathsFrom(railway, q, railway.getPoint("MainPlatform")).get(0), trip = null;

        for (List<Edge> path : pathsFrom(railway, q, plainCopy))
        {
            if (path.get(path.size() - 1).getEnd() == railway.getPoint("MainPlatform")) trip = path;
        }

        assertNotNull(trip, "Q on the plain copy has no trip to MainPlatform");

        final List<Edge> sent = trip, along = new ArrayList<>();

        for (Edge e : railway.getEdges())
        {
            if (e.getEnd() == plainCopy && along.isEmpty()) along.add(e);
        }

        plainCopy.setArrivedFrom(plainCopy.getArrivalSide());
        plainCopy.setArrivedAlong(along);

        java.lang.reflect.Method power = support.Reflect.method(org.traincontrol.marklin.MarklinControlStation.class,
            "setPowerState", boolean.class);

        List<String> said = Collections.synchronizedList(new ArrayList<String>());

        java.util.logging.Handler tap = support.LogTap.messagesInto(said);

        java.util.logging.Logger log =
            java.util.logging.Logger.getLogger(org.traincontrol.marklin.MarklinControlStation.class.getName());

        log.addHandler(tap);

        boolean forward = q.goingForward();

        // The connection's replacements, counted by the test
        java.util.concurrent.atomic.AtomicInteger replacements = new java.util.concurrent.atomic.AtomicInteger();

        Object control = support.Reflect.get(Layout.class, railway, "control");

        support.Reflect.set(Layout.class, railway, "control", replacedBy(replacements));

        try
        {
            assertFalse(railway.executePath(elsewhere, q, 30, null), "a trip from MainPlatform ran, Q on Approach");
            assertTrue(said.contains(org.traincontrol.util.I18n.f("autolayout.errorLocomotiveNotAtPathStart",
                q.getName())), "the trip from MainPlatform was not refused as not where Q stands: " + said);
            assertEquals(q.goingForward(), forward, "a trip from MainPlatform turned Q");
            assertEquals(railway.getLocomotiveLocation(q), plainCopy, "a trip from MainPlatform moved Q");

            // Refused by the lock (MainPlatform taken), then after it: a stop, the power off, the connection replaced
            for (String why : new String[] {"autolayout.log.notSent", "autolayout.log.notSentAfterTheStop",
                "autolayout.log.notSentPowerOff", "autolayout.log.notSentReconnecting"})
            {
                railway.getPoint("MainPlatform").setLocomotive(why.endsWith("notSent") ? mx : null);

                power.invoke(scenario.getModel(), !why.contains("PowerOff"));

                Runnable meanwhile = why.contains("Stop") ? railway::stopEveryTrainWhereItIs
                    : why.contains("Reconnecting") ? replacements::incrementAndGet : () -> { };

                assertEquals(parkedThenSent(railway, meanwhile, () -> railway.executePath(sent, q, 30, null))[0],
                    Boolean.FALSE, "Q set off: " + why);
                assertTrue(said.stream().anyMatch(line -> line.startsWith(q.getName()) && support.LogTap.says(line, why)),
                    "not refused, " + why + said);
                assertEquals(q.goingForward(), forward, "a set-off refused turned Q: " + why);

                for (Point each : copies(railway))
                {
                    assertEquals(each.getCurrentLocomotive(), each == plainCopy ? q : null, "Q after " + why + each);
                }

                assertEquals(plainCopy.getArrivedFrom(), plainCopy.getArrivalSide(), "Q's tail was left, " + why);
                assertEquals(plainCopy.getArrivedAlong(), along, "Q's route in was left, " + why);
            }
        }
        finally
        {
            support.Reflect.set(Layout.class, railway, "control", control);

            power.invoke(scenario.getModel(), true);

            log.removeHandler(tap);
        }
    }

    /**
     * A set-off by turning whose switch does not confirm during the wait sends no turn: on a railway that switches
     * for real, Q stands back on the plain copy, unturned, its tail and route with it.
     *
     * MUTATION: take `standBack` out of `PathLocks.handleMisconfiguredPath` and Q is left on the turning copy, unturned.
     */
    @Test(timeOut = 120000)
    public void testASetOffWhoseSwitchDoesNotConfirmSendsNoTurn() throws Exception
    {
        st31();

        Layout railway = build();

        // A simulation's railway skips the switch check, so this one switches for real (FR-267)
        railway.setSimulate(false);

        Point plainCopy = copy(railway, "W", false);

        List<Edge> trip = null;

        for (List<Edge> path : pathsFrom(railway, q, plainCopy))
        {
            if (path.get(path.size() - 1).getEnd() == railway.getPoint("MainPlatform")) trip = path;
        }

        assertNotNull(trip, "Q on the plain copy has no trip to MainPlatform");

        List<Edge> along = new ArrayList<>();

        for (Edge e : railway.getEdges())
        {
            if (e.getEnd() == plainCopy && along.isEmpty()) along.add(e);
        }

        plainCopy.setArrivedFrom(plainCopy.getArrivalSide());
        plainCopy.setArrivedAlong(along);

        assertTrue(trip.stream().anyMatch(e -> !e.getConfigCommands().isEmpty()), "Q's trip throws no switch");

        boolean forward = q.goingForward();
        int failures = railway.getPathValidationFailureCount(), waited = Layout.PATH_VALIDATION_MS;

        support.Reflect.method(org.traincontrol.marklin.MarklinControlStation.class, "setPowerState", boolean.class)
            .invoke(scenario.getModel(), true);

        // The trip's switch never confirms here: the simulated station echoes nothing, so the wait runs out
        try
        {
            Layout.PATH_VALIDATION_MS = 100;

            assertFalse(railway.executePath(trip, q, 30, null), "Q set off with its switch unconfirmed");
        }
        finally
        {
            Layout.PATH_VALIDATION_MS = waited;
        }

        assertEquals(railway.getPathValidationFailureCount(), failures + 1, "the switch held was not what refused Q");
        assertEquals(q.goingForward(), forward, "a set-off whose switch did not confirm turned Q");

        for (Point each : copies(railway))
        {
            assertEquals(each.getCurrentLocomotive(), each == plainCopy ? q : null, "Q held by " + each.getName());
        }

        assertEquals(plainCopy.getArrivedFrom(), plainCopy.getArrivalSide(), "Q's tail was left on the turning copy");
        assertEquals(plainCopy.getArrivedAlong(), along, "Q's route in was left on the turning copy");
    }

    /**
     * A failure at the turn a train sets off by gives its route back (OB-631) and leaves Q on the copy its direction
     * asks for: on the plain copy if it had not turned, else on the turning copy, which faces the way it now drives, so
     * its next trip does not turn it again.  The same for a failure just after it set off.
     *
     * MUTATION: in `Journeys.executePath`, take out the `giveBackUnrun` of a route never under way; in
     * `executePathInternal`, drop `mine.unrunAt = start;`, or set it whether or not Q turned.
     */
    @Test(timeOut = 120000)
    public void testAFailureAtTheTurnGivesTheRouteBack() throws Exception
    {
        st31();

        Layout railway = scenario.buildSimulated();
        Point plainCopy = copy(railway, "W", false), turnedOnto = copy(railway, "E", true);

        for (Throwable failure : new Throwable[] {new IllegalStateException("deliberate"), new LinkageError("deliberate")})
        {
            for (String when : new String[] {"before the turn", "as the turn is sent", "once under way"})
            {
                String what = when + ", " + failure.getClass().getSimpleName() + ": ";
                boolean turned = !when.startsWith("before");
                List<Edge> trip = null;

                for (List<Edge> path : pathsFrom(railway, q, plainCopy))
                {
                    if (path.get(path.size() - 1).getEnd() == railway.getPoint("MainPlatform")) trip = path;
                }

                assertNotNull(trip, what + "Q on the plain copy has no trip to MainPlatform");

                plainCopy.setArrivedFrom(plainCopy.getArrivalSide());
                q.setSpeed(20);

                boolean forward = q.goingForward();

                if (when.startsWith("once")) q.setCallback(Layout.CB_ROUTE_START, l -> sneak(failure));
                else failAtTheTurn(failure, turned);

                try
                {
                    railway.executePath(trip, q, 30, null);
                    fail(what + "the failure never reached the caller");
                }
                catch (RuntimeException | Error thrown)
                {
                    assertSame(thrown, failure, what + "another failure reached the caller");
                }
                finally
                {
                    q.setCallback(Layout.CB_ROUTE_START, null);
                }

                Point stands = turned ? turnedOnto : plainCopy;

                assertEquals(q.goingForward() != forward, turned, what + "precondition: whether Q had turned");
                assertEquals(q.getSpeed(), 0, what + "Q's speed");
                assertFalse(railway.runs().isAlreadyUnderway(q), what + "Q still counts as under way");

                for (Edge e : trip) assertFalse(e.isLockHeld(q), what + e.getName() + " is still held");

                for (Point each : railway.getPoints())
                {
                    assertEquals(each.getCurrentLocomotive(), each == stands ? q : null, what + "held by Q: " + each.getName());
                }

                assertEquals(stands.getArrivedFrom(), plainCopy.getArrivalSide(), what + "Q's tail was left");
            }
        }
    }

    /** Q's next turn fails, its direction changed first if `turned`: a locomotive linked to it fails for it. */
    private static void failAtTheTurn(Throwable failure, boolean turned) throws Exception
    {
        Class<?> marklin = org.traincontrol.marklin.MarklinLocomotive.class;

        Locomotive linked = new org.traincontrol.marklin.MarklinLocomotive(null, 3140, Locomotive.decoderType.MM2, "Linked")
        {
            @Override
            public synchronized Locomotive setDirection(Locomotive.locDirection direction)
            {
                try
                {
                    support.Reflect.set(marklin, q, "linkedLocomotives", Collections.emptyMap());

                    if (turned)
                    {
                        support.Reflect.method(Locomotive.class, "_setDirection", Locomotive.locDirection.class)
                            .invoke(q, direction);
                    }
                }
                catch (ReflectiveOperationException e)
                {
                    throw new AssertionError(e);
                }

                return sneak(failure);
            }
        };

        support.Reflect.set(marklin, q, "linkedLocomotives", Collections.singletonMap(linked, 1.0));
    }

    private static Locomotive sneak(Throwable failure)
    {
        if (failure instanceof Error) throw (Error) failure;

        throw (RuntimeException) failure;
    }

    /**
     * Two hand sends of Q from the plain copy at once turn it once: the second, waiting while the first holds the
     * railway, is refused as busy and moves nothing, so Q ends as one send leaves it.  A send whose train was moved
     * while it waited is refused as not where the train stands, and moves nothing.
     *
     * MUTATION: stand Q on the turning copy before `configureAndLockPath`'s monitor in `Journeys.executePathInternal`
     * and the refused send moves Q back under the first; take the `stood` check out of `configureAndLockPath` and the
     * send of a train moved meanwhile takes it back to Approach.
     */
    @Test(timeOut = 120000)
    public void testTwoHandSendsOfOneTrainTurnItOnce() throws Exception
    {
        st31();

        Layout railway = scenario.buildSimulated();

        Point plainCopy = copy(railway, "W", false), platform = railway.getPoint("MainPlatform");

        List<Edge> trip = null;

        for (List<Edge> path : pathsFrom(railway, q, plainCopy))
        {
            if (path.get(path.size() - 1).getEnd() == platform) trip = path;
        }

        assertNotNull(trip, "Q on the plain copy has no trip to MainPlatform");

        final List<Edge> sent = trip;

        java.util.concurrent.Callable<Boolean> send =
            () -> railway.journeys().executePathByHand(new ArrayList<>(sent), q, 30, Layout.ALWAYS_REVERSE, -1);

        // One send alone, for what it leaves
        boolean before = q.goingForward();

        assertTrue(send.call(), "Q's send alone was refused");

        boolean turns = q.goingForward() != before;
        String tail = platform.getArrivedFrom();
        List<Edge> along = platform.getArrivedAlong();
        List<String> held = occupied(railway, q);

        List<String> said = Collections.synchronizedList(new ArrayList<String>());

        java.util.logging.Handler tap = support.LogTap.messagesInto(said);

        java.util.logging.Logger log =
            java.util.logging.Logger.getLogger(org.traincontrol.marklin.MarklinControlStation.class.getName());

        log.addHandler(tap);

        try
        {
            pathsFrom(railway, q, plainCopy);
            before = q.goingForward();

            List<Boolean> answers = Arrays.asList(parkedThenSent(railway, () -> { }, send, send));

            assertTrue(answers.contains(true) && answers.contains(false), "two sends of Q answered " + answers);
            assertTrue(said.contains(org.traincontrol.util.I18n.f("autolayout.errorLocomotiveBusy", q.getName())),
                "the second send was not refused as busy: " + said);

            for (Point each : railway.getPoints())
            {
                assertEquals(each.getCurrentLocomotive() == q, each == platform, "Q held by " + each.getName());
            }

            assertEquals(q.goingForward() != before, turns, "Q was not turned as one send turns it");
            assertEquals(platform.getArrivedFrom(), tail, "Q's tail is not one send's");
            assertEquals(platform.getArrivedAlong(), along, "Q's route in is not one send's");
            assertEquals(occupied(railway, q), held, "the track held is not one send's");

            // Moved by hand while its send waited for the railway
            pathsFrom(railway, q, plainCopy);
            before = q.goingForward();

            Runnable moved = () ->
            {
                plainCopy.setLocomotive(null);
                railway.getPoint("WestEnd").setLocomotive(q);
            };

            assertEquals(parkedThenSent(railway, moved, send)[0], Boolean.FALSE, "the send of a train moved meanwhile");
            assertTrue(said.contains(org.traincontrol.util.I18n.f("autolayout.errorLocomotiveNotAtPathStart",
                q.getName())), "the send of a train moved meanwhile was not refused as not where it stands: " + said);
            assertEquals(railway.getLocomotiveLocation(q), railway.getPoint("WestEnd"), "the send moved Q");
            assertEquals(q.goingForward(), before, "the send turned Q");
        }
        finally
        {
            log.removeHandler(tap);
        }
    }

    /** The edges held other than by this train standing, by name. */
    private static List<String> occupied(Layout railway, Locomotive loc)
    {
        List<String> out = new ArrayList<>();

        for (Edge e : railway.getEdges())
        {
            if (e.isOccupied(loc)) out.add(e.getName());
        }

        Collections.sort(out);

        return out;
    }

    /** The model as a railway's control, its replacement epoch the count given (FR-186). */
    private static org.traincontrol.model.ViewListener replacedBy(java.util.concurrent.atomic.AtomicInteger count)
    {
        Object model = scenario.getModel();

        return (org.traincontrol.model.ViewListener) java.lang.reflect.Proxy.newProxyInstance(
            org.traincontrol.model.ViewListener.class.getClassLoader(),
            new Class<?>[] {org.traincontrol.model.ViewListener.class}, (proxy, call, args) ->
                call.getName().equals("getReplacementEpoch") ? count.get() : call.invoke(model, args));
    }

    /**
     * Each send on a thread of its own while this thread holds the railway's monitor, until each waits for it; then
     * `meanwhile` and, once all are done, their answers.
     */
    @SafeVarargs
    private static Boolean[] parkedThenSent(Layout railway, Runnable meanwhile,
        java.util.concurrent.Callable<Boolean>... sends) throws Exception
    {
        Boolean[] answers = new Boolean[sends.length];
        Exception[] thrown = new Exception[sends.length];
        Thread[] threads = new Thread[sends.length];
        java.lang.management.ThreadMXBean bean = java.lang.management.ManagementFactory.getThreadMXBean();
        String unparked = null;

        try
        {
            synchronized (railway)
            {
                for (int i = 0; i < sends.length; i++)
                {
                    final int which = i;

                    threads[i] = new Thread(() ->
                    {
                        try
                        {
                            answers[which] = sends[which].call();
                        }
                        catch (Exception e)
                        {
                            thrown[which] = e;
                        }
                    }, "parked-send-" + i);

                    threads[i].setDaemon(true);
                    threads[i].start();
                }

                for (Thread t : threads)
                {
                    if (unparked == null && !support.Settle.until(() ->
                    {
                        java.lang.management.LockInfo lock = bean.getThreadInfo(t.getId()).getLockInfo();

                        return t.getState() == Thread.State.BLOCKED && lock != null
                            && lock.getIdentityHashCode() == System.identityHashCode(railway);
                    }, 10000)) unparked = t.getName();
                }

                if (unparked == null) meanwhile.run();
            }
        }
        finally
        {
            // No send left running after the test: one that never parked is interrupted, then each is waited for.
            for (Thread t : threads)
            {
                if (t == null) continue;

                if (unparked != null) t.interrupt();

                t.join(60000);
            }
        }

        assertNull(unparked, unparked + " never waited for the railway's monitor");

        for (int i = 0; i < sends.length; i++)
        {
            if (thrown[i] != null) throw new AssertionError("send " + i + " threw " + thrown[i], thrown[i]);
        }

        return answers;
    }

    /**
     * A square that is no station but may turn trains turns one its run-through cell from that side bars: a train
     * standing there sets off turned, even one that cannot reverse, and What's allowed here lets any train leave
     * turned.
     *
     * MUTATION: drop `!isReversing` from `Point.barsPassingBySide` and the train cannot set off; have
     * `Point.allowedToPass` answer the through cell on a turning copy and the rules say Some trains.
     */
    @Test
    public void testANonStationThatMayTurnTurnsATrainItBarsFromRunningThrough() throws Exception
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));
        session.stations().setStopsAndRunsThrough(approach, false, true);
        session.stations().setPointFlag(approach, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));
        session.stations().setWhichTrains(approach, Side.W, true, WhichTrains.WHITELIST,
            Arrays.asList(mx.getName(), plain.getName()));

        Layout railway = build();

        assertFalse(runsOver(railway, q, "MainPlatform", "WestEnd"), "Q runs through Approach from the east");

        // Standing there, even a train that cannot reverse sets off from the copy that turns every train
        List<List<Edge>> turning = pathsFrom(railway, plain, railway.getPoint("Approach (westbound)"));

        assertFalse(turning.isEmpty(), "a train standing on Approach from the east cannot turn there");

        for (List<Edge> path : turning)
        {
            assertEquals(path.get(0).getStart().getName(), "Approach (westbound, reverse)", "it set off: " + path);
        }

        // Sent out east by hand: a train that turned there leaves whatever the run-through cell from the east says
        StandingRules.Cell out = railway.explanations().standingRulesAt(session.getStationIndex().pointNamesAt(approach))
            .cells(StandingRules.Row.SENT_FROM, true).get("E");

        assertEquals(out.getAnswer(), StandingRules.Answer.YES, "sent out east: " + out.getWhy());
    }

    /**
     * What's allowed here reads each side: from the east, Some trains run through (MX 26) and Some stop (Q); from the
     * west, every train runs through and none stops.
     *
     * MUTATION: in `LayoutStandingRules.limited`, read the one list (`at.getExcludedLocs()`) again and this fails.
     */
    @Test
    public void testWhatIsAllowedHereReadsEachSide() throws Exception
    {
        st31();

        Layout railway = build();

        StandingRules rules = railway.explanations().standingRulesAt(session.getStationIndex().pointNamesAt(approach));

        for (boolean byHand : new boolean[] {true, false})
        {
            Map<String, StandingRules.Cell> through = rules.cells(StandingRules.Row.SENT_THROUGH, byHand);
            Map<String, StandingRules.Cell> here = rules.cells(StandingRules.Row.SENT_HERE, byHand);

            assertEquals(through.get("W").getAnswer(), StandingRules.Answer.YES, "from the west: " + through.get("W"));
            assertEquals(through.get("E").getAnswer(), StandingRules.Answer.SOME, "from the east: " + through.get("E"));
            assertTrue(through.get("E").getWhy().contains(mx.getName()), "the reason: " + through.get("E").getWhy());

            assertEquals(here.get("W").getAnswer(), StandingRules.Answer.NO, "from the west: " + here.get("W"));
            assertEquals(here.get("E").getAnswer(), StandingRules.Answer.SOME, "from the east: " + here.get("E"));
            assertTrue(here.get("E").getWhy().contains(q.getName()), "the reason: " + here.get("E").getWhy());
        }
    }

    /**
     * At a station that never turns trains, a train the stop cell names but the run-through cell bars may not be sent
     * there from that side: it could not leave.
     *
     * MUTATION: have `Point.allowedToStop` answer the stop cell alone and the rules say Q may be sent there.
     */
    @Test
    public void testWhatIsAllowedHereAtAStationThatNeverTurns() throws Exception
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));
        session.stations().setStopsAndRunsThrough(approach, true, true);
        session.stations().setAutoDestination(approach, true);
        session.stations().setWhichTrains(approach, Side.E, false, WhichTrains.WHITELIST, Collections.singletonList(q.getName()));
        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));

        Layout railway = build();

        assertEquals(endsFrom(railway, q, "MainPlatform"), Collections.emptyList(), "Q may stop at Approach");

        StandingRules rules = railway.explanations().standingRulesAt(session.getStationIndex().pointNamesAt(approach));

        for (boolean byHand : new boolean[] {true, false})
        {
            StandingRules.Cell here = rules.cells(StandingRules.Row.SENT_HERE, byHand).get("E");

            assertEquals(here.getAnswer(), StandingRules.Answer.NO, "Q sent there from the east: " + here);
        }
    }

    /**
     * The setup's checks name a train that may stop from a side, may not run through from it, and cannot reverse: it
     * could neither carry on nor turn.  Q, which can reverse, is not named.
     *
     * MUTATION: take `checkTrainsThatCannotTurn` out of `AutonomySession.check`, its All except arm, or its arm for a
     * square that never turns, and this fails.
     */
    @Test
    public void testTheChecksNameATrainThatCouldNeitherGoOnNorTurn() throws Exception
    {
        st31();
        session.setLocomotiveSource(scenario.getModel()::getLocByName);
        session.stations().setWhichTrains(approach, Side.E, false, WhichTrains.WHITELIST,
            Arrays.asList(q.getName(), plain.getName()));

        assertEquals(said(), Collections.singletonList(plain.getName()), "the checks said: " + said());

        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.BLACKLIST,
            Collections.singletonList(plain.getName()));

        assertEquals(said(), Collections.singletonList(plain.getName()), "a blacklist from the east: " + said());

        // Where trains never turn, every train the stop cell names and the run-through cell bars is named
        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));
        session.stations().setPointFlag(approach, AutonomyBuilder.CAN_REVERSE, false);

        assertEquals(said(), Collections.singletonList(q.getName() + ", " + plain.getName()),
            "where trains never turn: " + said());

        session.stations().setPointFlag(approach, AutonomyBuilder.CAN_REVERSE, true);

        // Not where nothing arrives from the east, nor where every train must turn, nor at a square that is no station
        int[] none = new int[3];

        session.stations().setBarredArrivals(approach, Collections.singleton(Side.E));
        none[0] = cannotTurn();
        session.stations().setBarredArrivals(approach, Collections.<Side>emptySet());
        session.stations().setPointProperty(approach, AutonomyBuilder.MUST_REVERSE, Boolean.TRUE);
        none[1] = cannotTurn();
        session.stations().setPointProperty(approach, AutonomyBuilder.MUST_REVERSE, null);
        session.stations().setStopsAndRunsThrough(approach, false, true);
        none[2] = cannotTurn();

        assertEquals(none, new int[3], "findings where trains may not arrive by the east side, where every train must"
            + " turn, and where the square is no station: " + Arrays.toString(none));
    }

    /**
     * A side trains may not arrive by stops no train, yet its run-through list still decides who passes from it, which
     * is why Station Settings grays only its stop row (FR-291): from the barred east, MX 26 runs through, Q does not.
     *
     * MUTATION: have `Journeys.barsPassing` read a copy's through cell only where it is a destination, and this fails.
     */
    @Test
    public void testABarredSidesRunThroughListStillApplies() throws Exception
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));
        session.stations().setStopsAndRunsThrough(approach, true, true);
        session.stations().setWhichTrains(approach, Side.E, false, WhichTrains.WHITELIST, Collections.singletonList(q.getName()));
        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(mx.getName()));
        session.stations().setBarredArrivals(approach, Collections.singleton(Side.E));

        Layout barred = build();

        assertTrue(runsOver(barred, mx, "MainPlatform", "WestEnd"), "MX 26 cannot pass from the barred east");
        assertFalse(runsOver(barred, q, "MainPlatform", "WestEnd"), "Q passed from the barred east against its list");
    }

    private static List<String> said()
    {
        List<String> out = new ArrayList<>();

        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            if (AutonomyChecks.TRAINS_CANNOT_TURN.equals(finding.getMessageKey()) && approach.equals(finding.getTile()))
            {
                out.add(finding.getSubject());
            }
        }

        return out;
    }

    private static int cannotTurn()
    {
        int out = 0;

        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            if (AutonomyChecks.TRAINS_CANNOT_TURN.equals(finding.getMessageKey())) out++;
        }

        return out;
    }

    /**
     * A renamed or deleted locomotive is followed into each cell, as on the one list, and one the database lacks is let
     * go of there too.
     *
     * MUTATION: in the store's rename, walk only the square (not `Point.listsIn`), take `removeListedLoc` out of
     * `Layout.locDeleted`, or its stop cell or `trainsBySide` sweep out of it, and this fails.
     */
    @Test
    public void testTheCellsFollowARenameAndADeletion() throws Exception
    {
        st31();

        Layout railway = build();

        railway.locDeleted(mx);
        railway.locDeleted(q);

        for (Point each : copies(railway))
        {
            assertFalse(each.allowedToStop().getListed().contains(mx) || each.allowedToPass() != null
                && each.allowedToPass().getListed().contains(mx), "the running layout kept a deleted train on a cell");
            assertFalse(each.allowedToStop().getListed().contains(q), "the running layout kept Q on a stop cell");
            assertFalse(each.toJSON().toString().contains("Sides "),
                "an export names a deleted train: " + each.toJSON());
        }

        session.getStore().repairs().locomotiveRenamed(mx.getName(), "Sides MX renamed");

        assertEquals(session.stations().getTrainList(approach, Side.E, true), Collections.singletonList("Sides MX renamed"),
            "a rename missed a cell");

        session.getStore().repairs().locomotiveDeleted("Sides MX renamed");

        assertEquals(session.stations().getTrainList(approach, Side.E, true), Collections.emptyList(), "a deletion missed a cell");

        assertFalse(session.trains().forgetLocomotivesNotIn("Main", Collections.singleton(mx.getName())).isEmpty(),
            "Q, named on a cell and not in the database given, was not let go of");
        assertEquals(session.stations().getTrainList(approach, Side.E, false), Collections.emptyList(), "Q is still on the cell");
    }

    /**
     * A locomotive renamed in the database is followed into the cells the running layout writes out, as a deleted one
     * is let go of there.
     *
     * MUTATION: drop the cells' sweep from `Journeys.locRenamed`, or the name check from `Point.listedLocRenamed`, and
     * this fails.
     */
    @Test
    public void testARenameReachesTheRunningLayoutsCells() throws Exception
    {
        st31();

        Layout railway = build();
        String was = mx.getName(), now = "Sides MX new";

        try
        {
            assertTrue(scenario.getModel().renameLoc(was, now), "precondition: the rename was refused");

            boolean named = false, others = false;

            for (Point each : copies(railway))
            {
                String json = String.valueOf(each.toJSON().opt(Point.TRAINS_BY_SIDE));
                assertFalse(json.contains(was), "an export's cells name the old name: " + json);
                named |= json.contains(now);
                others |= json.contains(q.getName());
            }

            assertTrue(named, "no export names the new name");
            assertTrue(others, "the rename took another train's name off its cell too");
        }
        finally
        {
            scenario.getModel().renameLoc(now, was);
        }
    }

    /**
     * Automation.md's Example 5, set up by blacklist: Changing direction May, cells per side, Q blacklisted under Run
     * through from the east and the only train on the Stop list from the east.  Q may be sent there and turns; the
     * others run over it and are never sent to stop there.
     *
     * MUTATION: have `Journeys.setsOffFrom` answer `standing` and Q standing on the plain copy has no route; drop the
     * stop cell from `Point.excludes` and MX 26 and the plain train are offered the copy; have `Journeys.barsPassing`
     * answer false and Q runs east to west.
     */
    @Test
    public void testOneTrainTurnsWhereTheOthersRunThrough() throws Exception
    {
        st31();
        session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.BLACKLIST, Collections.singletonList(q.getName()));

        Layout railway = build();
        Point turning = copy(railway, "E", true);

        assertEquals(endsFrom(railway, q, "MainPlatform"), Collections.singletonList(turning.getName()),
            "Q may not be sent to the copy it turns on, or may be sent to another");
        assertFalse(runsOver(railway, q, "MainPlatform", "WestEnd"), "Q runs east to west over a station it is barred from");

        List<List<Edge>> setOff = pathsFrom(railway, q, copy(railway, "W", false));

        assertFalse(setOff.isEmpty(), "Q standing on the plain copy has no route, so it cannot turn");

        for (List<Edge> path : setOff) assertEquals(path.get(0).getStart(), turning, "Q set off without turning: " + path);

        for (Locomotive other : Arrays.asList(mx, plain))
        {
            assertTrue(runsOver(railway, other, "MainPlatform", "WestEnd"), other.getName() + " cannot run through");
            assertTrue(runsOver(railway, other, "WestEnd", "MainPlatform"), other.getName() + " cannot run through");
            assertEquals(endsFrom(railway, other, "MainPlatform"), Collections.emptyList(), other.getName() + " sent there");
            assertEquals(endsFrom(railway, other, "WestEnd"), Collections.emptyList(), other.getName() + " sent there");
        }
    }
}
