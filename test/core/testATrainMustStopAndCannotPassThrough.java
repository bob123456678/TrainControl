package core;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.BuiltReach;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.LogTap;
import support.Reflect;
import support.Scenario;
import support.Settle;
import support.SetupDump;
import support.TrackPlan;
import static org.testng.Assert.*;

/**
 * "Trains must stop and can't pass through" (FR-111), on its own, through the real doors with simulated trains running
 * to the end.  `single-switch`: `Approach` is the through station between `WestEnd` and the switch to `MainPlatform` and
 * `BranchPlatform`, so nothing reaches the far side but through it.  Every trip here is watched by `Watched`, which
 * records each square that train ever held, reservations included.
 *
 * @author Adam
 */
public class testATrainMustStopAndCannotPassThrough
{
    private static Scenario scenario;
    private static MarklinControlStation model;
    private static AutonomySession session;

    private static Locomotive train;

    private static final List<String> LOGGED = Collections.synchronizedList(new ArrayList<String>());
    private static Handler tap;

    /** The squares of WestEnd, Approach and MainPlatform. */
    private static TileKey west;
    private static TileKey approach;
    private static TileKey main;

    private static final RouteId THE_ROAD = new RouteId(0, 0);

    private static JSONObject pristine;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = Scenario.openSimulated("single-switch");

        model = scenario.getModel();

        model.stop();

        session = scenario.getSession();

        west = scenario.tile(1, 3);
        approach = scenario.tile(3, 3);
        main = scenario.tile(7, 3);

        train = scenario.newTrain("Stop-only train", 2201);

        pristine = session.edits().snapshotSetup();

        tap = LogTap.messagesInto(LOGGED);

        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (tap != null) Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);

        if (scenario != null) scenario.close();
    }

    @BeforeMethod
    public void aFreshSetup() throws Exception
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));

        train.setReversible(true);

        LOGGED.clear();
    }

    /** What the application does after an edit; simulated and unpaced. */
    private static Layout build() throws Exception
    {
        Layout railway = scenario.buildSimulated();

        assertTrue(railway.isValid(), "the setup did not build: " + Layout.getLastError());

        return railway;
    }

    private static Layout stopOnly() throws Exception
    {
        session.stations().setStopsAndRunsThrough(approach, true, false);

        assertTrue(session.stations().isStopOnly(approach), "the setter did not make the station stop-only");

        return build();
    }

    private static List<Edge> theWayThrough(Layout railway)
    {
        return TrackPlan.path(railway, "WestEnd", copyArrivingFromTheWest(railway).getName(), "MainPlatform");
    }

    private static Layout trainAtWestEnd(Layout railway)
    {
        railway.getPoint("WestEnd").setLocomotive(train);

        return railway;
    }

    private static String standsAt(Layout railway)
    {
        return railway.getLocomotiveLocation(train).getName();
    }

    /** The copy of Approach a train from WestEnd arrives on, by the rail, not by a name a change could move. */
    private static Point copyArrivingFromTheWest(Layout railway)
    {
        List<Edge> leaving = railway.getNeighbors(railway.getPoint("WestEnd"));

        assertFalse(leaving.isEmpty(), "nothing leaves WestEnd");

        return leaving.get(0).getEnd();
    }

    private static String sentence(String station)
    {
        return I18n.f("autolayout.errorThroughStopOnlyStation", station);
    }

    /** Records every square a train holds while a trip runs, reservations included. */
    private static final class Watched implements AutoCloseable
    {
        private final Set<String> held = Collections.synchronizedSet(new HashSet<String>());
        private final Thread watcher;
        private volatile boolean watching = true;

        Watched(Layout railway, Locomotive loc)
        {
            watcher = new Thread(() ->
            {
                while (watching)
                {
                    for (Point p : railway.getPoints())
                    {
                        if (p.getCurrentLocomotive() == loc) held.add(p.getName());
                    }

                    try
                    {
                        Thread.sleep(1);
                    }
                    catch (InterruptedException e)
                    {
                        return;
                    }
                }
            }, "watching squares");

            watcher.setDaemon(true);
            watcher.start();
        }

        Set<String> squares()
        {
            return held;
        }

        @Override
        public void close() throws InterruptedException
        {
            watching = false;
            watcher.join();
        }
    }

    /** Waits until the railway is at rest, a minute at most. */
    private static void rests(Layout railway, String failure)
    {
        assertTrue(Settle.until(() -> !railway.isRunning(), 60000), failure);
    }

    /** Whether the train arrives, sent by hand from where it stands to this station. */
    private static boolean sentArrives(Layout railway, String end) throws Exception
    {
        return sentOver(railway, routeTo(railway, end));
    }

    /** Whether the train arrives, sent by hand over this route. */
    private static boolean sentOver(Layout railway, List<Edge> route) throws Exception
    {
        return railway.journeys().executePathByHand(route, train, 50, Layout.ALWAYS_REVERSE, -1);
    }

    private static List<Edge> routeTo(Layout railway, String end) throws Exception
    {
        Point from = railway.getLocomotiveLocation(train);

        List<Edge> path = railway.bfs(from, railway.getPoint(end), null);

        assertNotNull(path, "no route from " + from + " to " + end);

        return path;
    }

    /**
     * The fixture, with the rule off: WestEnd reaches both platforms straight through Approach.  Without this every
     * refusal below could be the track's.
     *
     * MUTATION: read an absent key as off in `Layout.parseAuto` and this fails.
     */
    @Test
    public void testAnOrdinaryStationLetsTrainsThrough() throws Exception
    {
        Layout railway = build();

        assertFalse(session.stations().isStopOnly(approach), "the fixture's station reads stop-only with nothing set");

        railway.getPoint("WestEnd").setLocomotive(train);

        assertEquals(Scenario.endsOffered(railway, train),
            Arrays.asList(copyArrivingFromTheWest(railway).getName(), "BranchPlatform", "MainPlatform").stream()
                .sorted().collect(Collectors.toList()),
            "an ordinary through station does not let trains through on this fixture");

        assertEquals(routeTo(railway, "MainPlatform").size(), 2, "the route is not WestEnd, Approach, Main");
    }

    /**
     * The path search gives no route through it and still ends one there, and leaves one from it.
     *
     * MUTATION: take the `isStopOnly` line out of `RouteSearch.bfsBySettings` and this fails.
     */
    @Test
    public void testThePathSearchFindsNoRouteThroughIt() throws Exception
    {
        Layout railway = stopOnly();

        Point west = railway.getPoint("WestEnd");
        Point main = railway.getPoint("MainPlatform");
        Point middle = copyArrivingFromTheWest(railway);

        assertNull(railway.bfs(west, main, null), "the search ran a route through a stop-only station");

        assertNotNull(railway.bfs(west, middle, null), "the search will not end a route at a stop-only station");

        assertNotNull(railway.bfs(middle, main, null), "the search will not start a route from a stop-only station");
    }

    /**
     * Every copy says so, a barred side's included, and a route written by hand is refused with the reason: `isPathClear`
     * asks of its own, as a route need not come from the search.
     *
     * MUTATION: take the rule out of `Layout.isPathClear` and this fails.
     */
    @Test
    public void testARouteThroughItIsNotClear() throws Exception
    {
        Layout railway = trainAtWestEnd(stopOnly());

        for (Point p : railway.getPoints())
        {
            assertEquals(p.isStopOnly(), p.getName().startsWith("Approach"),
                p.getName() + " is on the wrong side of the rule: every copy of the square, and nothing else");
        }

        assertFalse(railway.isPathClear(theWayThrough(railway), train, false),
            "a route through a stop-only station was reported clear");

        assertEquals(Layout.getLastError(), sentence("Approach"), "refused, but not for the reason");

        assertEquals(railway.routes().stopOnlyStationRunThrough(theWayThrough(railway)).isStopOnly(), true,
            "the rule the matrix asks does not name the station");

        assertNull(railway.routes().stopOnlyStationRunThrough(theWayThrough(railway).subList(0, 1)),
            "a route ending at the station was called running through it");

        assertNull(railway.routes().stopOnlyStationRunThrough(theWayThrough(railway).subList(1, 2)),
            "a route leaving the station was called running through it");
    }

    /**
     * A trip sent by hand along the way through is refused, says why in the log, and nothing moves or is held.
     *
     * MUTATION: take the rule out of `Layout.isPathClear`, or say `errorPathOccupied` for it in
     * `Layout.configureAndLockPath`, and this fails.
     */
    @Test
    public void testAHandSentTripIsRefusedWithItsMessage() throws Exception
    {
        Layout railway = trainAtWestEnd(stopOnly());

        try (Watched watched = new Watched(railway, train))
        {
            assertFalse(sentOver(railway, theWayThrough(railway)),
                "a hand-sent trip ran through a stop-only station");

            assertEquals(standsAt(railway), "WestEnd", "the refused train moved");

            assertTrue(Collections.singleton("WestEnd").containsAll(watched.squares()),
                "the refused trip held squares it was refused: " + watched.squares());
        }

        assertTrue(LOGGED.contains(sentence("Approach")), "the log does not say why the trip was refused: " + LOGGED);

        assertFalse(LOGGED.contains(I18n.t("autolayout.errorPathOccupied")),
            "the log calls a standing rule busy track, which sends the operator to look for a train");

        // The doors a person uses offer only the station itself
        assertEquals(Scenario.endsOffered(railway, train), Arrays.asList(copyArrivingFromTheWest(railway).getName()),
            "the right-click menu's list offers somewhere beyond a stop-only station");
    }

    /**
     * An automatic run stops at the station, then a later trip goes on, and no trip it records ever passes the station.
     *
     * MUTATION: take the rule out of both `RouteSearch.bfsBySettings` and `RouteSearch.isPathClear` and this fails.
     */
    @Test
    public void testAnAutomaticRunStopsThereAndNeverPasses() throws Exception
    {
        Layout railway = trainAtWestEnd(stopOnly());

        railway.setTimetableCapture(true);

        railway.setLocomotivesToRun(Collections.singletonList(train));

        railway.runLocomotives();

        assertTrue(Settle.until(() -> railway.getTimetable().size() >= 6, 120000),
            "the run did not make six trips: " + railway.getTimetable());

        railway.stopLocomotives();

        rests(railway, "the run did not stop");

        List<TripSeen> trips = railway.getTimetable().stream().map(TripSeen::new).collect(Collectors.toList());

        for (TripSeen trip : trips)
        {
            assertTrue(trip.throughTheStation == null, "a trip ran through the station: " + trip);
        }

        assertTrue(trips.get(0).end.startsWith("Approach"),
            "the first trip from WestEnd did not end at the station: " + trips);

        assertTrue(trips.stream().anyMatch(trip -> trip.end.equals("MainPlatform") || trip.end.equals("BranchPlatform")),
            "no later trip went on beyond the station, so the run was stuck there: " + trips);
    }

    /** One entry the run recorded, by the names of its squares. */
    private static final class TripSeen
    {
        final String end;
        final String throughTheStation;
        final String path;

        TripSeen(TimetablePath entry)
        {
            List<Edge> edges = entry.getPath();

            this.end = edges.get(edges.size() - 1).getEnd().getName();
            this.path = edges.toString();

            String through = null;

            for (int i = 0; i + 1 < edges.size(); i++)
            {
                if (edges.get(i).getEnd().getName().startsWith("Approach")) through = edges.get(i).getEnd().getName();
            }

            this.throughTheStation = through;
        }

        @Override
        public String toString()
        {
            return path;
        }
    }

    /**
     * The trip to the station holds nothing beyond it, ends there, and a later trip leaves onward in the same direction
     * with no turn around.  That is how it differs from Must, which is the control: there the same arrival turns the
     * train.
     *
     * MUTATION: make a stop-only Point a terminus in `Layout.parseAuto` and this fails.
     */
    @Test
    public void testALaterTripLeavesOnwardWithNoTurnRound() throws Exception
    {
        Layout railway = trainAtWestEnd(stopOnly());

        Locomotive.locDirection setOff = train.getDirection();

        String middle = copyArrivingFromTheWest(railway).getName();

        try (Watched watched = new Watched(railway, train))
        {
            assertTrue(sentArrives(railway, middle),
                "the trip to the station did not arrive");

            assertEquals(new TreeSet<>(watched.squares()),
                new TreeSet<>(Arrays.asList("WestEnd", middle)),
                "the first trip held a square beyond the station");
        }

        assertEquals(standsAt(railway), middle, "the train is not at the station");

        assertEquals(train.getDirection(), setOff, "arriving at a stop-only station turned the train round");

        assertEquals(Scenario.endsOffered(railway, train), Arrays.asList("BranchPlatform", "MainPlatform"),
            "a train at the station is not offered the way on");

        assertTrue(sentArrives(railway, "MainPlatform"),
            "the later trip did not arrive");

        assertEquals(standsAt(railway), "MainPlatform", "the train did not go on");

        // The control: Must turns a train at the same place, and offers no way on.
        session.stations().setStopsAndRunsThrough(approach, true, true);
        session.stations().setPointProperty(approach, AutonomyBuilder.MUST_REVERSE, Boolean.TRUE);

        Layout must = trainAtWestEnd(build());

        Locomotive.locDirection before = train.getDirection();

        Point turning = copyArrivingFromTheWest(must);

        assertTrue(turning.isTerminus(), "the control's station is not Must: " + turning);

        assertTrue(sentArrives(must, turning.getName()), "the control's trip did not arrive");

        assertNotEquals(train.getDirection(), before, "the control: Must did not turn the train");
    }

    /**
     * May depart off beyond the station leaves a train that came in there with no way on, and says so: the rule is not
     * a way round the arrows.
     *
     * MUTATION: make `AutonomySession.setDirection` do nothing and this fails.
     */
    @Test
    public void testMayDepartOffGivesNoWayOn() throws Exception
    {
        session.stations().setStopsAndRunsThrough(approach, true, false);

        Direction onlyWest = directionThatClosesTheWayOn();

        session.directions().setDirection(approach, THE_ROAD, onlyWest);

        Layout railway = trainAtWestEnd(build());

        Point middle = copyArrivingFromTheWest(railway);

        assertEquals(Scenario.endsOffered(railway, train), Arrays.asList(middle.getName()),
            "the station is not reached, or something past it is offered");

        assertTrue(sentArrives(railway, middle.getName()),
            "the trip to the station did not arrive");

        assertEquals(standsAt(railway), middle.getName(), "the train is not at the station");

        assertEquals(Scenario.endsOffered(railway, train), Collections.emptyList(),
            "May depart is off that way, and the train was offered somewhere");

        assertNotNull(railway.explainDestinations(train, true).get("MainPlatform"),
            "Why Not Moving? gives no reason for the way it may not leave");
    }

    /** The one-way setting that lets a train leave Approach westward only, found on the built railway. */
    private static Direction directionThatClosesTheWayOn() throws Exception
    {
        for (Direction candidate : Arrays.asList(Direction.TOWARD_A, Direction.TOWARD_B))
        {
            session.directions().setDirection(approach, THE_ROAD, candidate);

            if (build().getIncomingEdges(model.getAutoLayout().getPoint("MainPlatform")).isEmpty()) return candidate;
        }

        throw new AssertionError("neither direction closes the way on");
    }

    /**
     * A train that cannot change direction may be sent home to a square every train must turn at: it goes in nose first, to
     * be backed out by hand (`checkHomeNeedsReversible`), and the trip runs to its end on the railway.
     *
     * MUTATION: have `HomeStaging.canBeHome` refuse a must-turn square to a train that cannot reverse, and no plan exists.
     */
    @Test
    public void testATrainThatCannotReverseComesHomeToAMustTurnSquare() throws Exception
    {
        session.stations().setPointProperty(main, "home", train.getName());
        session.stations().setPointProperty(main, AutonomyBuilder.MUST_REVERSE, Boolean.TRUE);

        train.setReversible(false);
        Layout railway = trainAtWestEnd(build());

        HomeStaging.Plan plan = railway.loadReturnToHomeTimetable();

        assertTrue(plan.isPossible(), "no plan home to a must-turn square for a train that cannot reverse: " + plan.getOutcome());

        runsHome(railway);

        Point there = railway.getLocomotiveLocation(train);

        assertNotNull(there, "the train is nowhere after Return Home");

        assertTrue(there.getName().startsWith("MainPlatform"), "the train did not get home: " + there.getName());

        assertTrue(there.isTerminus(), "the train stands on a copy that does not turn it: " + there.getName());
    }

    private static void runsHome(Layout railway)
    {
        assertTrue(railway.executeTimetable(), "the plan was refused on the way: " + railway.whyTheTimetableStopped());

        rests(railway, "the plan did not finish");
    }

    /**
     * Return Home does run through it, to the end, and the exemption goes when the trip does: the same train sent by hand
     * through the same station afterwards is refused.
     *
     * MUTATION: take `entry.setReturnHome(true)` out of `Layout.loadReturnToHomeTimetable` and this fails, as the run
     * refuses its own plan.  MUTATION: add the rule to `HomeStaging.firstClearRoute` and this fails, as no plan exists.
     */
    @Test
    public void testReturnHomeRunsThroughIt() throws Exception
    {
        session.stations().setStopsAndRunsThrough(approach, true, false);

        session.stations().setPointProperty(main, "home", train.getName());

        Layout railway = trainAtWestEnd(build());

        HomeStaging.Plan plan = railway.loadReturnToHomeTimetable();

        assertTrue(plan.isPossible(), "no plan home through a stop-only station: " + plan.getOutcome());

        assertEquals(plan.getMoves().size(), 1, "the plan is not one trip: " + plan.getMoves());

        List<Edge> planned = plan.getMoves().get(0).getPath();

        assertNotNull(railway.routes().stopOnlyStationRunThrough(planned), "the plan does not run through the station");

        try (Watched watched = new Watched(railway, train))
        {
            runsHome(railway);

            assertTrue(watched.squares().contains(copyArrivingFromTheWest(railway).getName()),
                "the train did not pass the station: " + watched.squares());
        }

        assertEquals(standsAt(railway), "MainPlatform", "the train did not get home");

        // And only Return Home.  The train goes back to the far side by hand, stopping, and is then sent through.
        railway.getPoint("MainPlatform").setLocomotive(null);
        railway.getPoint("WestEnd").setLocomotive(train);

        assertFalse(sentOver(railway, theWayThrough(railway)),
            "the exemption outlived Return Home: a hand-sent trip then ran through the station");
    }

    /**
     * A Return Home leg dispatched while the debug audit asks its train's trips keeps its pass through the station: the
     * leg marks its train as the audit is asking (the shared set's first mark of the audit, if it makes one, waits
     * for the leg's), and the leg still runs home through it.
     *
     * MUTATION: in `Layout.getPossiblePathsGoingHome`, mark the train in `returningHome` for the question again, and
     * this fails: the leg's own mark is swallowed and it is refused at the station.
     */
    @Test
    public void testAReturnHomeLegDuringTheAuditKeepsItsPass() throws Exception
    {
        session.stations().setStopsAndRunsThrough(approach, true, false);
        session.stations().setPointProperty(main, "home", train.getName());
        Layout railway = trainAtWestEnd(build());
        assertTrue(railway.loadReturnToHomeTimetable().isPossible(), "precondition: no plan home");
        TimetablePath leg = railway.getTimetable().get(0);
        HomeStaging audit = HomeStaging.snapshot(railway);

        AtomicBoolean arrived = new AtomicBoolean();
        Interleaved marks = new Interleaved(railway, Thread.currentThread(),
            () -> arrived.set(railway.executePath(leg.getPath(), leg.getLoc(), 50, leg)));
        Reflect.set(Layout.class, railway, "returningHome", marks);

        audit.auditAgainstRuntime();
        marks.dispatch();
        marks.leg.join(60000);

        assertTrue(arrived.get(), "the leg dispatched during the audit was refused: " + LOGGED);
        assertEquals(standsAt(railway), "MainPlatform", "the train did not get home");
    }

    /** Layout's set of trains on Return Home, whose first mark from the audit's thread dispatches the leg and waits. */
    private static final class Interleaved extends AbstractSet<Locomotive>
    {
        private final Set<Locomotive> marks;
        private final Thread audit;
        private final Runnable dispatch;
        private final CountDownLatch legMarked = new CountDownLatch(1);
        volatile Thread leg;

        @SuppressWarnings("unchecked")
        Interleaved(Layout railway, Thread audit, Runnable dispatch) throws Exception
        {
            this.marks = (Set<Locomotive>) Reflect.get(Layout.class, railway, "returningHome");
            this.audit = audit;
            this.dispatch = dispatch;
        }

        /** Dispatches the leg on its own thread, once. */
        synchronized void dispatch()
        {
            if (this.leg != null) return;

            this.leg = new Thread(this.dispatch, "return home leg");
            this.leg.start();
        }

        @Override
        public boolean add(Locomotive loc)
        {
            boolean added = this.marks.add(loc);

            if (Thread.currentThread() != this.audit)
            {
                this.legMarked.countDown();
            }
            else if (this.leg == null)
            {
                dispatch();

                try
                {
                    assertTrue(this.legMarked.await(10, TimeUnit.SECONDS), "the leg never marked");
                }
                catch (InterruptedException e)
                {
                    throw new AssertionError(e);
                }
            }

            return added;
        }

        @Override
        public boolean remove(Object loc)
        {
            return this.marks.remove(loc);
        }

        @Override
        public boolean contains(Object loc)
        {
            return this.marks.contains(loc);
        }

        @Override
        public Iterator<Locomotive> iterator()
        {
            return this.marks.iterator();
        }

        @Override
        public int size()
        {
            return this.marks.size();
        }
    }

    /**
     * The parity audit compares the planner with the runtime on the trips the planner plans.  Asked about Return Home's
     * trips the two agree, and they agree on a destination past the station, so the agreement is about something; a
     * rule added to either side alone shows as a disagreement.
     *
     * MUTATION: ask the public `getPossiblePaths` in `HomeStaging.auditAgainstRuntime`, or add the rule to
     * `HomeStaging.firstClearRoute`, and this fails.
     */
    @Test
    public void testTheParityAuditAgreesAboutTheSameTrips() throws Exception
    {
        Layout railway = trainAtWestEnd(stopOnly());

        HomeStaging staging = HomeStaging.snapshot(railway);

        LOGGED.clear();

        assertEquals(staging.auditAgainstRuntime(), 0, "the audit disagrees: " + LOGGED);

        // The other door still refuses, so the audit's agreement is not the rule having gone away
        assertFalse(Scenario.endsOffered(railway, train).contains("MainPlatform"), "the rule has gone from the menu's door");

        // And the planner itself reaches the far side, so the zero is about a station past the rule
        session.stations().setPointProperty(main, "home", train.getName());

        Layout homed = trainAtWestEnd(build());

        HomeStaging.Plan plan = homed.planReturnToHome();

        assertTrue(plan.isPossible(), "the planner does not itself reach the home past the station, so the audit's zero"
            + " above says nothing about it");
    }

    /**
     * Why Not Moving? says why, in both tiers, naming the station; and a train with nothing else to choose is told it
     * can reach no station rather than left looking able to start.
     *
     * MUTATION: take the stop-only sentence out of `LayoutExplanations.firstClearOrWhyNot`, or the `isStopOnly` test out of
     * `StandingTrains.canReachAnyDestination`, and this fails.
     */
    @Test
    public void testWhyNotMovingSaysWhy() throws Exception
    {
        Layout railway = trainAtWestEnd(stopOnly());

        String middle = copyArrivingFromTheWest(railway).getName();

        for (boolean byHand : new boolean[] {false, true})
        {
            Map<String, String> reasons = railway.explainDestinations(train, byHand);

            assertEquals(reasons.get("MainPlatform"), sentence("Approach"), "byHand=" + byHand + ": " + reasons);

            assertEquals(reasons.get("BranchPlatform"), sentence("Approach"), "byHand=" + byHand + ": " + reasons);

            assertNull(reasons.get(middle), "the station itself was given a reason, byHand=" + byHand + ": " + reasons);
        }

        assertNull(railway.explainCannotStart(train), "a train with a station to go to was told it cannot start");

        // The station not chosen by autonomy: nothing else to choose from here, and the walk stops at it
        session.stations().setAutoDestination(approach, false);

        Layout berth = trainAtWestEnd(build());

        assertNotNull(berth.explainCannotStart(train),
            "a train whose only stations lie past a berth it may not pass was told nothing stops it starting");

        // The control: the same berth, no rule, and the train can start.
        session.stations().setStopsAndRunsThrough(approach, true, true);

        Layout open = trainAtWestEnd(build());

        assertNull(open.explainCannotStart(train), "the control: the berth alone stops a train starting");
    }

    /**
     * The timetable: entries ending at the station and leaving it run to the end.  An entry recorded through the station
     * before it became stop-only stops the run at once and says why, with the train where it was and the entry kept.
     *
     * MUTATION: take the rule out of `TimetableRun.whyEntryCannotRun` and this fails: the run then spins until its stuck timer
     * and says the track is busy.
     */
    @Test
    public void testTheTimetableKeepsTheRule() throws Exception
    {
        Layout plain = build();

        String middle = copyArrivingFromTheWest(plain).getName();

        // Two legs, as a recording that stopped would keep them
        session.stations().setStopsAndRunsThrough(approach, true, false);

        session.fold().setGlobal("timetable", timetableOf(
            new String[][] {{"WestEnd", middle}},
            new String[][] {{middle, "MainPlatform"}}));

        Layout railway = trainAtWestEnd(build());

        assertEquals(railway.getTimetable().size(), 2, "the timetable did not load");

        try (Watched watched = new Watched(railway, train))
        {
            assertTrue(railway.executeTimetable(), "the good timetable stopped: " + railway.whyTheTimetableStopped());

            rests(railway, "the good timetable did not finish");
        }

        assertEquals(standsAt(railway), "MainPlatform", "the good timetable did not get there");

        // One recorded straight through
        session.fold().setGlobal("timetable", timetableOf(new String[][] {{"WestEnd", middle}, {middle, "MainPlatform"}}));

        Layout stale = trainAtWestEnd(build());

        assertEquals(stale.getTimetable().size(), 1, "the old entry did not load");

        long started = System.currentTimeMillis();

        try (Watched watched = new Watched(stale, train))
        {
            assertFalse(stale.executeTimetable(), "the run with an entry through the station reported success");

            rests(stale, "the run did not stop");

            assertTrue(Collections.singleton("WestEnd").containsAll(watched.squares()),
                "the refused entry held squares: " + watched.squares());
        }

        assertEquals(stale.whyTheTimetableStopped(), sentence("Approach"), "the run does not say why it stopped");

        assertTrue(System.currentTimeMillis() - started < 20000, "the run waited for a rule that will not change");

        assertEquals(standsAt(stale), "WestEnd", "the train moved");

        assertEquals(stale.getTimetable().size(), 1, "the entry was dropped");
    }

    private static JSONArray timetableOf(String[][]... entries)
    {
        JSONArray table = new JSONArray();

        for (String[][] legs : entries)
        {
            JSONArray path = new JSONArray();

            for (String[] leg : legs) path.put(new JSONObject().put("start", leg[0]).put("end", leg[1]));

            table.put(new JSONObject().put("loc", train.getName()).put("executionTime", 0L).put("secondsToNext", 0L)
                .put("path", path));
        }

        return table;
    }

    /**
     * Saved and reopened it stays stop-only, through every way a setup travels: the file, the railway's own file and a
     * capture from it, an undo, a square moved, an export and import.  Stored only when off, so putting it back leaves
     * no key.
     *
     * MUTATION: drop the key from `Point.toJSON`, or the read from `Layout.parseAuto`, and this fails.
     */
    @Test
    public void testItStaysStopOnlySavedAndReopened() throws Exception
    {
        session.stations().setStopsAndRunsThrough(approach, true, false);

        session.save();

        AutonomySession reopened = new AutonomySession(scenario.getFolder());

        reopened.open(scenario.getPages());

        assertTrue(reopened.stations().isStopOnly(approach), "the setting did not survive a save and a reopen");

        model.parseAuto(reopened.buildConfiguration());

        Layout railway = model.getAutoLayout();

        assertTrue(copyArrivingFromTheWest(railway).isStopOnly(), "the reopened setup did not build stop-only");

        // The railway's own file reads back the same
        String file = railway.toJSON();

        model.parseAuto(file);

        assertTrue(copyArrivingFromTheWest(model.getAutoLayout()).isStopOnly(), "the railway's own file lost it");

        // The exit's capture from the railway leaves the choice alone
        reopened.fold().captureFromLayout(file);

        assertTrue(reopened.stations().isStopOnly(approach), "a capture from the running railway lost it");

        // An undo of the page puts back what was there
        Map<String, Object> snapshot = reopened.getStore().snapshotPage(approach.getPage());

        reopened.stations().setStopsAndRunsThrough(approach, true, true);

        assertFalse(reopened.stations().isStopOnly(approach), "precondition: the station is still stop-only");

        assertFalse(reopened.getStore().getConfiguration(reopened.getStore().getActiveConfiguration())
            .getJSONObject("points").optJSONObject(approach.toString()).has(Point.RUN_THROUGH),
            "putting it back left a key: it is stored only when off");

        reopened.getStore().restorePage(approach.getPage(), snapshot);

        assertTrue(reopened.stations().isStopOnly(approach), "an undo did not put it back");

        // A square moved takes it along
        TileKey moved = scenario.tile(3, 5);

        assertTrue(reopened.moveTile(approach, moved), "the square did not move");

        assertEquals(reopened.stations().getPointProperty(moved, Point.RUN_THROUGH), Boolean.FALSE, "the setting stayed behind");

        assertTrue(reopened.moveTile(moved, approach), "the square did not move back");

        // An export carries it
        JSONObject bundle = reopened.getStore().bundles().exportBundle(reopened.getStore().getActiveConfiguration());

        assertEquals(reopened.imports().importBundle("Imported", bundle) >= 0, true, "the import failed");

        assertEquals(reopened.getStore().getConfiguration("Imported").getJSONObject("points")
            .getJSONObject(approach.toString()).opt(Point.RUN_THROUGH), Boolean.FALSE, "the import lost it");
    }

    /**
     * It means a station: a square that is no station lets trains through whatever it remembers, and out of service
     * reads as both boxes off, as an old out-of-service square does.
     *
     * MUTATION: drop the `isStation` test beside `RUN_THROUGH` in `AutonomyBuilder` and this fails.
     */
    @Test
    public void testItMeansAStation() throws Exception
    {
        session.stations().setPointProperty(approach, Point.RUN_THROUGH, Boolean.FALSE);

        session.stations().setStation(approach, false);

        assertFalse(session.stations().isStopOnly(approach), "a square that is no station reads stop-only");

        Layout railway = trainAtWestEnd(build());

        assertTrue(Scenario.endsOffered(railway, train).contains("MainPlatform"),
            "a square that is no station stopped trains passing");

        // Both off: Nothing Can Pass, what the square is left alone
        session.stations().setStation(approach, true);
        session.stations().setStopsAndRunsThrough(approach, false, false);

        assertFalse(session.stations().isStopOnly(approach), "a square out of service reads stop-only");

        assertEquals(session.stations().getPointProperty(approach, "active"), Boolean.FALSE, "both off is not Nothing Can Pass");

        assertTrue(session.getStore().isStation(approach), "both off changed what the square is");

        Layout shut = trainAtWestEnd(build());

        assertEquals(Scenario.endsOffered(shut, train), Collections.emptyList(), "a train was offered somewhere past a shut square");

        // Only Running through: a pass-through
        session.stations().setStopsAndRunsThrough(approach, false, true);

        assertFalse(session.getStore().isStation(approach), "only Running through left a station");

        assertNull(session.stations().getPointProperty(approach, "active"), "only Running through left the square shut");

        // Both on: a station again, as an old one is, with no key at all
        session.stations().setStopsAndRunsThrough(approach, true, true);

        assertTrue(session.getStore().isStation(approach), "both on is not a station");

        assertNull(session.stations().getPointProperty(approach, Point.RUN_THROUGH), "both on left a key");
    }

    /**
     * A train standing there when the setting changes stays where it stands, on the same copy, facing the same way, and
     * leaves onward; a train on the far side is refused the way past it.
     *
     * MUTATION: have `AutonomyBuilder` leave the locomotive off a stop-only square and this fails.
     */
    @Test
    public void testATrainStandingThereWhenItChanges() throws Exception
    {
        Layout before = build();

        String middle = copyArrivingFromTheWest(before).getName();

        before.getPoint(middle).setLocomotive(train);

        session.fold().captureFromLayout(before.toJSON());

        session.stations().setStopsAndRunsThrough(approach, true, false);

        Layout railway = build();

        assertEquals(standsAt(railway), middle,
            "the rebuild moved the train that was standing there");

        assertEquals(Scenario.endsOffered(railway, train), Arrays.asList("BranchPlatform", "MainPlatform"),
            "the train standing at the station may not leave onward");

        assertTrue(sentArrives(railway, "MainPlatform"),
            "the train standing there did not get away");

        assertEquals(standsAt(railway), "MainPlatform", "the train did not go on");
    }

    /**
     * A side trains may not arrive by keeps its copy, which is no destination, and it may not be run through either: from
     * there the train can neither stop nor pass, and says so.  The control: barred with the rule off, trains pass.
     *
     * MUTATION: emit `RUN_THROUGH` only on a copy where `stops` is true in `AutonomyBuilder` and this fails.
     */
    @Test
    public void testABarredSideCannotBeRunThroughEither() throws Exception
    {
        session.stations().setBarredArrivals(approach, EnumSet.of(Side.W));

        Layout barred = trainAtWestEnd(build());

        assertFalse(copyArrivingFromTheWest(barred).isDestination(), "the fixture's barred copy still stops trains");

        assertTrue(Scenario.endsOffered(barred, train).contains("MainPlatform"), "the control: a barred side stops trains passing");

        session.stations().setPointProperty(approach, Point.RUN_THROUGH, Boolean.FALSE);

        Layout railway = trainAtWestEnd(build());

        assertTrue(copyArrivingFromTheWest(railway).isStopOnly(), "a barred side's copy does not carry the rule");

        assertEquals(Scenario.endsOffered(railway, train), Collections.emptyList(), "a train passed by the barred side");

        assertEquals(railway.explainDestinations(train, true).get("MainPlatform"), sentence("Approach"),
            "Why Not Moving? does not say why");
    }

    /**
     * On a square trains may also turn at, every copy carries the rule: nothing passes, and turning stays a choice.
     *
     * MUTATION: emit `RUN_THROUGH` on one copy only in `AutonomyBuilder` and this fails.
     */
    @Test
    public void testAMayTurnSquareIsStopOnlyOnEveryCopy() throws Exception
    {
        session.stations().setPointFlag(approach, AutonomyBuilder.CAN_REVERSE, true);

        session.stations().setStopsAndRunsThrough(approach, true, false);

        Layout railway = build();

        List<Point> copies = railway.getPoints().stream().filter(p -> p.getName().startsWith("Approach"))
            .collect(Collectors.toList());

        for (Point p : copies) assertTrue(p.isStopOnly(), p.getName() + " does not carry the rule");

        assertTrue(copies.size() > 2, "the may-turn square did not split, so this says nothing: " + copies.size());

        railway.getPoint("WestEnd").setLocomotive(train);

        assertFalse(Scenario.endsOffered(railway, train).contains("MainPlatform"), "a train passed a may-turn stop-only station");
    }

    /**
     * The fixture older builds are tried on is what this build really writes for these choices, so it cannot go stale
     * ("saved-by-3-1-0", `core.testASetupFromANewerBuildOpens`).
     *
     * MUTATION: rename `Point.RUN_THROUGH` or `AutonomyBuilder.REMEMBERED_LOCS` and this fails.
     */
    @Test
    public void testTheFixtureForOlderBuildsIsWhatThisBuildSaves() throws Exception
    {
        session.stations().setStopsAndRunsThrough(approach, true, false);

        session.stations().setTrainList(main, Collections.singletonList("Saved list train"));

        session.save();

        JSONObject written = configurationIn(scenario.getFolder());
        JSONObject fixture = configurationIn(Scenario.folderFor("saved-by-3-1-0"));

        assertEquals(SetupDump.canonical(written.getJSONObject("points")),
            SetupDump.canonical(fixture.getJSONObject("points")),
            "this build no longer writes what the older build was tried on");
    }

    private static JSONObject configurationIn(File railway) throws Exception
    {
        return new JSONObject(new String(Files.readAllBytes(
            new File(railway, "config/autonomy/configuration-Main.json").toPath()), StandardCharsets.UTF_8));
    }

    private static Map<TileKey, Set<TileKey>> reach()
    {
        return BuiltReach.of(new JSONObject(session.buildConfiguration()),
            session.builder(null).tilesByName()).bySquare();
    }

    /**
     * The editor's reach reads the build: a station is reached and nothing past it, so a check does not say a train can
     * be sent somewhere it can't.
     *
     * MUTATION: expand past a stop-only copy in `BuiltReach.stationsReachedFrom` and this fails.
     */
    @Test
    public void testTheEditorsReachStopsThere() throws Exception
    {
        assertTrue(reach().get(west).contains(main),
            "the control: the fixture's WestEnd does not reach MainPlatform with the rule off");

        session.stations().setStopsAndRunsThrough(approach, true, false);

        Set<TileKey> reached = reach().get(west);

        assertTrue(reached.contains(approach), "the station itself is no longer reached");

        assertFalse(reached.contains(main), "the editor says a train can be sent past a stop-only station");
    }
}
