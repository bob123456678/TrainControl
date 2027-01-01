package core;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.RunControl;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.RunningLayoutSync;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;
import support.AccessoryCommands;
import support.ClosingTest;
import support.Components;
import support.LayoutSandbox;
import support.LogTap;
import support.Packets;
import support.Reflect;
import support.Settle;
import support.SourceOf;
import support.TcpStation;
import support.TestStation;
import support.TrackPlan;
import support.Trips;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import static support.Settle.until;

/**
 * One locomotive is dispatched onto one path at a time.  The guard is `RunControl.isAlreadyUnderway`, and this is its test.
 *
 * A locomotive joins `activeLocomotives` only after `configureAndLockPath` RETURNS (seconds), so two states count:
 * **claiming** (route locked, nothing registered yet; reached by a race) and **running** (registered and moving;
 * reachable with no race, since the diagram's right-click items do not re-check when clicked).
 *
 * The refusal is timed rather than asserted false: with the guard gone, `executePath` waits on sensors nothing here
 * sets, so a plain `assertFalse` would hang; "did not refuse promptly" is the failure.  The control is the predicate's
 * two-sidedness: false before the claim, true during it, false once released.
 *
 * MUTATION: make `isAlreadyUnderway` return false and both tests fail on the deadline; make it return true and both
 * fail on their release claims.
 *
 * @author Adam
 */
public class testATrainIsDispatchedOnce extends ClosingTest
{
    private static MarklinControlStation model;
    private static ExecutorService dispatcher;

    /** Long enough that a slow machine is not the reason, short enough not to hold the battery. */
    private static final int DEADLINE_SECONDS = 20;

    /** The program's settings, as they were before a claim changed them */
    private static boolean validationWas;
    private static long stuckMsWas;
    private static long advisoryMsWas;
    private static Object rollingMsWas;

    /** What the claim under way has made or borrowed, for `putEverythingBack` */
    private static final List<Layout> RAILWAYS = new ArrayList<>();
    private static final List<Thread> THREADS = new CopyOnWriteArrayList<>();
    private static final List<CountDownLatch> HOLDS = new ArrayList<>();
    private static final List<Handler> TAPS = new ArrayList<>();
    private static final Map<Locomotive, Runnable> TRAINS = new LinkedHashMap<>();

    @BeforeClass
    public void setUpClass() throws Exception
    {
        // THE SANDBOX FIRST, BEFORE THE MODEL, because init reads the layout preference
        // (regression.testSwitchingToACentralStationLayout).
        closing(LayoutSandbox.open());

        model = TestStation.simulated();

        validationWas = Layout.PATH_INTEGRITY_VALIDATION;
        stuckMsWas = Layout.TIMETABLE_STUCK_MS;
        advisoryMsWas = Locomotive.FEEDBACK_ADVISORY_MS;
        rollingMsWas = Reflect.get(RunControl.class, null, "ROLLING_MS");

        dispatcher = Executors.newSingleThreadExecutor(runnable ->
        {
            Thread thread = new Thread(runnable, "dispatch-under-test");

            // DAEMON, so that a dispatch this test could not stop cannot keep the JVM alive.
            thread.setDaemon(true);

            return thread;
        });
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (dispatcher != null) dispatcher.shutdownNow();
    }

    /**
     * Ends whatever a claim left: what it held is let go, a newer railway retires its journeys, every sensor reads
     * occupied until its threads have ended, and the trains, the power, the connection and the settings are as before.
     */
    @AfterMethod
    public void putEverythingBack() throws Exception
    {
        model.setSentMessageObserver(null);
        replacing(false);
        powerBackOn();
        Reflect.set(MarklinControlStation.class, model, "autoLayout", null);
        model.setFeedbackState("2909", false);

        for (CountDownLatch hold : HOLDS) hold.countDown();
        for (Layout rail : RAILWAYS) rail.stopLocomotives();

        new Layout(model).runs().makeCurrent();

        everySensorReads(true);
        for (Thread thread : THREADS) thread.join(DEADLINE_SECONDS * 1000L);
        // A timetable's and autonomy's journeys too, or one stops the next claim's train
        until(() -> Settle.noThreadIn("executePathInternal"), 10000);
        everySensorReads(false);

        for (Runnable back : TRAINS.values()) back.run();
        for (Handler tap : TAPS) Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);

        Layout.PATH_INTEGRITY_VALIDATION = validationWas;
        Layout.TIMETABLE_STUCK_MS = stuckMsWas;
        Locomotive.FEEDBACK_ADVISORY_MS = advisoryMsWas;
        Reflect.set(RunControl.class, null, "ROLLING_MS", rollingMsWas);

        HOLDS.clear();
        RAILWAYS.clear();
        THREADS.clear();
        TRAINS.clear();
        TAPS.clear();
    }

    private static void everySensorReads(boolean occupied)
    {
        for (Layout rail : RAILWAYS)
        {
            for (Point point : rail.getPoints()) if (point.hasS88()) model.setFeedbackState(point.getS88(), occupied);
        }
    }

    /** One of the station's locomotives by its place in the list, stopped, and given back as it was when the claim ends. */
    private static Locomotive train(int place)
    {
        Locomotive train = model.getLocByName(model.getLocList().get(place));

        if (!TRAINS.containsKey(train))
        {
            int preferred = train.getPreferredSpeed();
            Integer length = train.getTrainLength();
            boolean reversible = train.isReversible();

            TRAINS.put(train, () ->
            {
                train.setSpeed(0);
                train.setPreferredSpeed(preferred);
                train.setTrainLength(length);
                train.setReversible(reversible);
            });

            train.setSpeed(0);
        }

        return train;
    }

    /** The plan's railway, made current; the claim reports the sensors, which a simulation would otherwise do (FR-267). */
    private static Layout railway(TrackPlan plan) throws Exception
    {
        Layout rail = plan.layout();
        rail.setSimulate(false);
        rail.runs().makeCurrent();
        RAILWAYS.add(rail);

        return rail;
    }

    /** One line through the points named, on sensors from `first`, its two ends stations. */
    private static Layout aLine(int first, String... names) throws Exception
    {
        return aLine(model, first, names);
    }

    /** The same, on a control of the test's own. */
    private static Layout aLine(ViewListener control, int first, String... names) throws Exception
    {
        int last = names.length - 1;

        return railway(TrackPlan.on(new Layout(control), model, first).stations(names[0])
            .plain(Arrays.copyOfRange(names, 1, last)).stations(names[last]).line(names));
    }

    /** Has the sensor of one of the railway's points read occupied or clear. */
    private static void sensor(Layout rail, String point, boolean occupied)
    {
        model.setFeedbackState(rail.getPoint(point).getS88(), occupied);
    }

    /** Does this on a thread of its own. */
    private static Thread started(String name, Components.Action work)
    {
        Thread thread = new Thread(() ->
        {
            try
            {
                work.run();
            }
            catch (Exception e)
            {
                throw new RuntimeException(e);
            }
        }, name);

        thread.setDaemon(true);
        thread.start();
        THREADS.add(thread);

        return thread;
    }

    /** Sends a train along these points on its own thread, as a door does. */
    private static Thread sendOn(Layout rail, Locomotive train, String... points)
    {
        return started("claim-journey-" + train.getName(),
            () -> rail.executePath(TrackPlan.path(rail, points), train, 30, null));
    }

    /** Given its speed, on a journey that is counted. */
    private static boolean isUnderWay(Layout rail, Locomotive train)
    {
        return train.getSpeed() > 0 && rail.getActiveLocomotives().containsKey(train);
    }

    /** Given its speed, or still claiming its route. */
    private static boolean isSetGoing(Layout rail, Locomotive train)
    {
        return train.getSpeed() > 0 || rail.runs().isAlreadyUnderway(train);
    }

    private static boolean hasReached(Layout rail, Locomotive train, String point)
    {
        return rail.getReachedMilestones(train) != null
            && rail.getReachedMilestones(train).contains(rail.getPoint(point));
    }

    /** What the model says from here to the end of the claim. */
    private static List<String> tapped()
    {
        List<String> said = Collections.synchronizedList(new ArrayList<>());
        tap(LogTap.messagesInto(said));

        return said;
    }

    private static void tap(Handler tap)
    {
        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);
        TAPS.add(tap);
    }

    /** A latch for something to wait on, let go at the end of the claim at the latest. */
    private static CountDownLatch aHold()
    {
        CountDownLatch hold = new CountDownLatch(1);
        HOLDS.add(hold);

        return hold;
    }

    /** A timetable of one entry: the train along these two points. */
    private static TimetablePath timetable(Layout rail, Locomotive train, String... points)
    {
        TimetablePath entry = new TimetablePath(train, TrackPlan.path(rail, points), 0);
        rail.setTimetable(Arrays.asList(entry));

        return entry;
    }

    /** What the model reads the track power as, without the change being counted. */
    private static void thePowerReads(boolean on) throws Exception
    {
        Reflect.set(MarklinControlStation.class, model, "powerState", on);
    }

    /** Takes in the Central Station's GO or STOP. */
    private static void thePowerGoes(boolean on)
    {
        Reflect.call(MarklinControlStation.class, model, "setPowerState", on);
    }

    /** The count of the power's cuts and returns, odd while it is off. */
    private static AtomicInteger powerEpoch() throws Exception
    {
        return (AtomicInteger) Reflect.get(MarklinControlStation.class, model, "powerEpoch");
    }

    private static void powerBackOn() throws Exception
    {
        thePowerReads(true);
        if (powerEpoch().get() % 2 == 1) powerEpoch().incrementAndGet();
    }

    /**
     * A reader that finds a train's route finds the run's own reversal answer with it: `copyItWillStandOn` reads both
     * from the trip at once, so a trip that ends just after it was read does not leave the route without its answer.
     *
     * MUTATION: read the answer from `trips` a second time, after the path, and this fails.
     */
    @Test
    public void testTheRouteIsNeverSeenWithoutItsAnswer() throws Exception
    {
        final Layout layout = oneEdge();
        final Locomotive train = aTrainAtTheStart(layout);
        final boolean[] asked = {false};

        final Layout.ReversalPolicy thisRuns = new Layout.ReversalPolicy()
        {
            @Override
            public boolean shouldReverse(Locomotive t, Point at)
            {
                asked[0] = true;

                return false;
            }

            @Override
            public boolean asksAbout(Point at)
            {
                return true;
            }
        };

        // THE TRIPS, one of which ends the moment it has been read
        Reflect.set(Layout.class, layout, "trips", new ConcurrentHashMap<Locomotive, Object>()
        {
            @Override
            public Object get(Object key)
            {
                return super.remove(key);
            }
        });

        Trips.claim(layout, train, theRoute(layout), thisRuns);

        // One that cannot turn is not asked about
        train.setReversible(true);

        assertEquals(layout.standingTrains().copyItWillStandOn(train), layout.getPoint("DSP_b"), "precondition: the"
            + " train's route was not read");

        assertTrue(asked[0], "a train's route was read without the reversal answer it was sent with, so its label would"
            + " face as if nobody had been asked (RSA31-C1)");
    }

    /**
     * A locomotive that has locked its route is not dispatched again while it is locking, and has reached nothing yet.
     *
     * MUTATION: fill `Trip.milestones` at the claim, in `PathLocks.configureAndLockPath`, and this fails.
     */
    @Test
    public void testALocomotiveStillClaimingItsRouteIsNotSentOutAgain() throws Exception
    {
        Layout layout = oneEdge();

        Locomotive train = aTrainAtTheStart(layout);

        assertFalse(layout.runs().isAlreadyUnderway(train),
            "the locomotive counted as under way before anything dispatched it, so a refusal below "
            + "would prove nothing");

        assertTrue(layout.configureAndLockPath(theRoute(layout), train),
            "the route would not lock, so the state this test is about was never reached");

        assertTrue(layout.runs().isAlreadyUnderway(train),
            "a locomotive that has locked a route and not yet set off is not counted as under "
            + "way. It joins activeLocomotives only after configureAndLockPath returns, and that "
            + "is seconds of throwing accessories - the whole window a second dispatch fits in");
        assertEquals(layout.getReachedMilestones(train), null, "a train still locking its route has reached a milestone");
        assertRefusedPromptly(layout, train,
            "a locomotive already claiming a route was dispatched onto it a second time. Two "
            + "threads then drive one physical train, and each one's completion unlocks points "
            + "the other is still relying on (REG9-A2)");

        layout.unlockPath(theRoute(layout), train);

        assertFalse(layout.runs().isAlreadyUnderway(train),
            "the claim outlived the path it was for. A predicate stuck at true refuses every dispatch "
            + "the railway asks for afterwards, which is worse than the defect it guards");
    }

    /**
     * The lock itself refuses a locomotive already claiming a route, where a race has let a second dispatch past the
     * check outside it: the lock asks again, in the monitor where the claim is taken.
     *
     * MUTATION: take the check out of `configureAndLockPath` and this fails.
     */
    @Test
    public void testTheLockRefusesALocomotiveAlreadyClaimingARoute() throws Exception
    {
        Layout layout = oneEdge();

        // A SECOND WAY OUT OF THE SAME SQUARE, sharing no track with the first.
        layout.createPoint("DSP_c", true, model.newFeedback(196, null).getName());
        layout.createEdge("DSP_a", "DSP_c");

        Locomotive train = aTrainAtTheStart(layout);

        List<Edge> other = TrackPlan.path(layout, "DSP_a", "DSP_c");

        assertTrue(layout.configureAndLockPath(theRoute(layout), train),
            "the first route would not lock, so the state this test is about was never reached");

        // THE SECOND DISPATCH, arrived at the lock as a race delivers it: past the outer check.
        assertFalse(layout.configureAndLockPath(other, train), "a locomotive already claiming one route locked a second one,"
            + " sharing no track with the"
            + " first - two threads would drive one train.  The outer check had been passed in the window the claim"
            + " is taken in, and the lock did not ask again (AUT-C1)");
    }

    /**
     * A registered running train is not dispatched again either: the sequential case, which needs no race, since the
     * menus that dispatch do not re-ask when clicked.
     */
    @Test
    public void testARunningLocomotiveIsNotSentOutAgain() throws Exception
    {
        Layout layout = oneEdge();

        Locomotive train = aTrainAtTheStart(layout);

        List<Edge> route = theRoute(layout);

        // Registered directly, as a running train looks from here: `executePath` does this itself once the path is
        // locked, and reaching that for real means running a train this fixture cannot finish.
        layout.getActiveLocomotives().put(train, route);

        assertTrue(layout.runs().isAlreadyUnderway(train),
            "a registered, running locomotive is not counted as under way");
        assertRefusedPromptly(layout, train,
            "a locomotive already running was dispatched onto a second path. The diagram's "
            + "right-click items do not re-check when they are clicked, so a menu opened while "
            + "the train was idle and clicked after it set off reaches this with one gesture "
            + "(REG9V-B2)");

        layout.getActiveLocomotives().remove(train);

        assertFalse(layout.runs().isAlreadyUnderway(train),
            "the locomotive still counts as under way after it stopped running");
    }

    /**
     * A duplicate dispatch refused inside the lock leaves the winner's claim alone, on the same route too: a refused
     * dispatch must not end the trip by its train or its path, or a double dispatch of ONE route would leave the train
     * on no trip.  Two threads dispatch while this thread holds the layout's monitor and the
     * run list's until both are parked.
     *
     * MUTATION: `owner.trips.remove(loc)` where `Journeys.executePathInternal` is refused its lock, and this fails.
     */
    @Test
    public void testARefusedDuplicateLeavesTheWinnersClaim() throws Exception
    {
        Layout layout = oneEdge();

        Locomotive train = aTrainAtTheStart(layout);

        final Boolean[] answered = new Boolean[2];
        final Thread[] dispatch = new Thread[2];

        synchronized (layout.getActiveLocomotives())
        {
            synchronized (layout)
            {
                for (int i = 0; i < 2; i++)
                {
                    final int which = i;
                    dispatch[i] = started("duplicate-dispatch-" + i,
                        () -> answered[which] = layout.executePath(theRoute(layout), train, 30, null));
                }

                // BOTH PAST THE OUTER CHECK, parked on the lock's monitor, which this thread holds.
                waitUntil(() -> dispatch[0].getState() == Thread.State.BLOCKED
                    && dispatch[1].getState() == Thread.State.BLOCKED, "both dispatches to reach the lock");
            }

            // ONE REFUSED INSIDE THE LOCK, the other claimed and waiting on the run list, which this thread holds.
            waitUntil(() -> !dispatch[0].isAlive() || !dispatch[1].isAlive(), "one dispatch to be refused");

            int loser = dispatch[0].isAlive() ? 1 : 0;
            assertEquals(answered[loser], Boolean.FALSE, "precondition: the duplicate was not refused - it answered "
                + answered[loser]);
            assertTrue(Trips.isClaimed(layout, train), "a duplicate dispatch of the same route was refused inside the lock,"
                + " and its clean-up removed the winner's claim while the winner was still locking - the train is"
                + " in neither map, so a third dispatch could pass and the cap undercounts (AUT2-C1, TDY2-C6)");
        }
    }

    /**
     * A train under way is last known where it set off, or at the last station on its path whose sensor it has tripped,
     * not at a sensor-less point it has only passed into.  `StandingTrains.getLastPointsReached` is that choice.
     *
     * MUTATION: keep it at its last milestone whatever that is, and this fails.
     */
    @Test
    public void testATrainUnderWayIsWhereItWasLastSeen() throws Exception
    {
        final Layout layout = railway(TrackPlan.on(model, 194).stations("LS_a").unsensed("LS_j").plain("LS_m")
            .stations("LS_c", "LS_b").line("LS_a", "LS_j", "LS_m", "LS_c", "LS_b"));
        final Locomotive train = train(0);
        layout.getPoint("LS_a").setLocomotive(train);
        sendOn(layout, train, "LS_a", "LS_j", "LS_m", "LS_c", "LS_b");

        // PAST LS_j, which has no sensor, and waiting on LS_m's
        waitUntil(() -> hasReached(layout, train, "LS_j"), "the train to pass LS_j");
        assertEquals(layout.standingTrains().getLastPointsReached().get(train), layout.getPoint("LS_a"), "a train that has only passed"
            + " into LS_j, which has no sensor, is last known there rather than at LS_a, where it set off (RLV7-C1)");

        // AND PAST LS_m, whose sensor it trips but which is no station
        sensor(layout, "LS_m", true);
        waitUntil(() -> hasReached(layout, train, "LS_m"), "the train to trip LS_m's sensor");
        assertEquals(layout.standingTrains().getLastPointsReached().get(train), layout.getPoint("LS_a"), "a train past LS_m, a sensor"
            + " that is no station, is last known there - nothing could put it back on it (RLV7-C1)");

        // AND AT LS_c, a station whose sensor it trips: last known there
        sensor(layout, "LS_c", true);
        waitUntil(() -> hasReached(layout, train, "LS_c"), "the train to trip LS_c's sensor");
        assertEquals(layout.standingTrains().getLastPointsReached().get(train), layout.getPoint("LS_c"), "a train that has tripped the"
            + " sensor of LS_c, a station on its way, is not last known there (RLV7-C1)");
    }

    /**
     * A railway loaded into an empty model is the current one, even when something asked the model for its railway
     * while the load was being parsed (which builds a newer railway and would retire the loaded one).
     *
     * MUTATION: assign the parsed railway without making it the current one, and this fails.
     */
    @Test
    public void testARailwayLoadedIsCurrentThoughOneWasBuiltDuringItsParse() throws Exception
    {
        Layout built = oneEdge();

        built.setDefaultLocSpeed(30);

        final String json = built.toJSON();

        model.clearAutoLayout();
        MarklinControlStation.whileParsingForTest = () -> model.getAutoLayout();

        try
        {
            model.parseAuto(json);
        }
        finally
        {
            MarklinControlStation.whileParsingForTest = null;
        }

        Layout loaded = model.getAutoLayout();

        assertEquals(loaded.getPoints().size(), 2, "precondition: the model holds something other than the railway"
            + " loaded");

        assertTrue(loaded.isCurrentLayout(), "a railway loaded while a lookup built one during its parse is retired from"
            + " the start, so no train it sends gets under way (RLV8-C3)");

        model.clearAutoLayout();
    }

    /**
     * A train under way whose last station a release has cleared, atomic routes off, is read there, and written there
     * by a fold, though another train's path now runs through it; a train only passing through stands elsewhere.
     * Built by hand, as a run would leave it.
     *
     * MUTATION: skip wherever the point has an occupant, write each point's occupant, or write a point's side for
     * whichever train the fold writes there, and this fails.
     */
    @Test
    public void testATrainIsReadWhereItWasLastSeenThoughAnotherPassesThere() throws Exception
    {
        Layout layout = TrackPlan.on(model, 194).stations("RC_a", "RC_x", "RC_b", "RC_c", "RC_d").line("RC_a", "RC_x", "RC_b")
            .line("RC_c", "RC_x", "RC_d").layout();

        layout.setDefaultLocSpeed(30);

        Locomotive first = train(0);
        Locomotive second = train(1);

        // RESERVED, as locking a path records a train on every point of it - `setLocomotive` would take it off the others
        // FIRST: set off from RC_a, tripped RC_x, and the release behind it has cleared RC_a and RC_x; it holds RC_b
        reserve(layout, first, "RC_b");

        // SECOND: standing at RC_c, its path locked through RC_x to RC_d
        reserve(layout, second, "RC_c", "RC_x", "RC_d");

        assertEquals(layout.getPoint("RC_x").getCurrentLocomotive(), second, "precondition: RC_x does not record the"
            + " second train, whose path runs through it");

        // A SIDE RECORDED FOR ITS OCCUPANT
        layout.getPoint("RC_x").setArrivedFrom("N");

        setOff(layout, first, TrackPlan.path(layout, "RC_a", "RC_x", "RC_b"), "RC_a", "RC_x");

        setOff(layout, second, TrackPlan.path(layout, "RC_c", "RC_x", "RC_d"), "RC_c");

        assertEquals(layout.standingTrains().getLastPointsReached().get(first), layout.getPoint("RC_x"), "precondition: the first"
            + " train is not last known at RC_x, the station whose sensor it tripped");

        assertEquals(new Whereabouts(layout).carried(first), "RC_x", "the first train, last seen at RC_x, is not read there"
            + " because the second train's path runs through it - the carry leaves it where it set off (RLV8-C4)");

        Map<Locomotive, Point> keptAt = layout.standingTrains().getLastPointsReached();
        Map<String, String> standing = standingAfterAFold(layout, keptAt);

        assertEquals(standing.get("RC_x"), first.getName(), "a fold writes the train passing through RC_x there, not"
            + " the one last seen there (RLV8-C4): " + standing);

        for (JSONObject p : foldedPoints(layout, keptAt))
        {
            if (!"RC_x".equals(p.getString("name"))) continue;

            assertFalse(p.has("arrivedFrom"), "a fold writes the side RC_x records for the train passing through"
                + " it as the side of the train kept there (RLV9-C7): " + p);
        }

        assertEquals(standing.get("RC_c"), second.getName(), "a fold does not write the second train where it set"
            + " off: " + standing);

        assertEquals(Collections.frequency(standing.values(), first.getName()), 1, "a fold writes the"
            + " first train on other than one point: " + standing);

        assertEquals(Collections.frequency(standing.values(), second.getName()), 1, "a fold writes the"
            + " second train on other than one point: " + standing);
    }

    /**
     * A train under way whose last station another train has since stopped on, atomic routes off, is kept on the first
     * station ahead on its path that it still holds, read there by the carry and written there by a fold.
     *
     * MUTATION: keep it on the point another stands on, or write a kept train the railway does not show, and this
     * fails.
     */
    @Test
    public void testATrainWhoseLastStationAnotherHasStoppedOnIsKeptOnTheStationAheadItHolds() throws Exception
    {
        Layout layout = TrackPlan.on(model, 194).stations("RK_a", "RK_x", "RK_b", "RK_e").line("RK_a", "RK_x", "RK_b").layout();

        layout.setDefaultLocSpeed(30);

        Locomotive first = train(0);
        Locomotive second = train(1);
        Locomotive third = train(2);

        // FIRST: set off from RK_a, no sensor tripped yet; the release behind it has cleared RK_a, and it holds RK_x and
        // RK_b ahead
        reserve(layout, first, "RK_x", "RK_b");

        // SECOND: has since stopped on RK_a, as an arrival stands it there
        layout.getPoint("RK_a").setLocomotive(second);

        setOff(layout, first, TrackPlan.path(layout, "RK_a", "RK_x", "RK_b"), "RK_a");

        assertEquals(layout.standingTrains().getLastPointsReached().get(first), layout.getPoint("RK_x"), "the first train, last seen"
            + " where it set off - where the second has since stopped - is not kept on RK_x, the first station ahead"
            + " it holds (RLV9-C4)");

        Whereabouts seen = new Whereabouts(layout);
        assertEquals(seen.carried(first), "RK_x", "the carry"
            + " reads the first train on no point, or not on RK_x (RLV9-C4)");
        assertEquals(seen.carried(second), "RK_a", "the carry"
            + " does not read the second train where it stands");

        // A TRAIN THE RAILWAY SHOWS NOWHERE, kept at an empty station
        Map<Locomotive, Point> keptAt = new HashMap<>(layout.standingTrains().getLastPointsReached());
        keptAt.put(third, layout.getPoint("RK_e"));
        Map<String, String> standing = standingAfterAFold(layout, keptAt);

        assertEquals(standing.get("RK_x"), first.getName(), "a fold does not write the first train on RK_x, the"
            + " station ahead it holds (RLV9-C4): " + standing);

        assertEquals(Collections.frequency(standing.values(), first.getName()), 1, "a fold writes the"
            + " first train on other than one point (RLV9-C4): " + standing);

        assertEquals(standing.get("RK_a"), second.getName(), "a fold does not write the second train where it"
            + " stands: " + standing);

        assertFalse(standing.containsKey("RK_e"), "a fold writes a train the railway shows nowhere, because it was"
            + " kept there (RLV9-C7): " + standing);
    }

    /**
     * The station ahead a train is kept on is not one another train under way is kept at, whichever the map yields
     * first; and it is a station, not the first point it holds.  A set off from TA along TA-TJ-TS-TB, B has stopped on
     * TA; C set off from TS, released behind it and locked through for A.  Run over every ordered pair of seven
     * locomotives so both map orders come up.
     *
     * MUTATION: decide against the map as it is rewritten, keep a train on a station another is kept at, or on the
     * first point ahead it holds, and this fails.
     */
    @Test
    public void testTheStationAheadIsNotAnotherTrainsKeptPoint() throws Exception
    {
        List<String> wrong = new ArrayList<>();
        List<List<Locomotive>> orders = orders(7, 2);

        for (List<Locomotive> order : orders)
        {
            Locomotive a = order.get(0);
            Locomotive c = order.get(1);
            Locomotive b = aTrainBut(a, c);

            Layout layout = TrackPlan.on(model, 194).stations("TA").unsensed("TJ").stations("TS", "TB", "TC")
                .line("TA", "TJ", "TS", "TB").line("TS", "TC").layout();
            reserve(layout, c, "TC");
            reserve(layout, a, "TJ", "TS", "TB");
            layout.getPoint("TA").setLocomotive(b);
            setOff(layout, a, TrackPlan.path(layout, "TA", "TJ", "TS", "TB"), "TA");
            setOff(layout, c, TrackPlan.path(layout, "TS", "TC"), "TS");

            Whereabouts seen = new Whereabouts(layout);
            String said = seen.ofTheThree(a, b, c);
            if (!said.equals("A@TB C@TS | carry A@TB C@TS | fold A@TB B@TA C@TS")) wrong.add(a.getName() + "/" + c.getName() + ": " + said);
        }

        assertTrue(orders.size() >= 6, "precondition: fewer than three locomotives to pair");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + orders.size() + " orders keep A on TS, where C is kept, or on TJ,"
            + " which is no station, or read or write one of them on no point (RLV10-C2, RLV10-C5): " + wrong);
    }

    /**
     * A train bound for the station another train was last seen at takes it, and the other is kept on the station
     * ahead it holds; the rule must not pass over another's kept point where that is the only station the first train
     * holds, its destination.  A set off from TA along TA-TJ-TS, B stopped on TA; C set off from TS, released behind.
     *
     * MUTATION: pass over another's kept point with no way to move that one on, and this fails.
     */
    @Test
    public void testATrainBoundForAnothersKeptStationTakesItAndTheOtherGoesOn() throws Exception
    {
        List<String> wrong = new ArrayList<>();
        List<List<Locomotive>> orders = orders(7, 2);

        for (List<Locomotive> order : orders)
        {
            Locomotive a = order.get(0);
            Locomotive c = order.get(1);
            Locomotive b = aTrainBut(a, c);

            Layout layout = TrackPlan.on(model, 194).stations("TA").unsensed("TJ").stations("TS", "TC")
                .line("TA", "TJ", "TS", "TC").layout();
            reserve(layout, c, "TC");
            reserve(layout, a, "TJ", "TS");
            layout.getPoint("TA").setLocomotive(b);
            setOff(layout, a, TrackPlan.path(layout, "TA", "TJ", "TS"), "TA");
            setOff(layout, c, TrackPlan.path(layout, "TS", "TC"), "TS");

            String said = new Whereabouts(layout).ofTheThree(a, b, c);
            if (!said.equals("A@TS C@TC | carry A@TS C@TC | fold A@TS B@TA C@TC")) wrong.add(a.getName() + "/" + c.getName() + ": " + said);
        }

        assertTrue(orders.size() >= 6, "precondition: fewer than three locomotives to pair");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + orders.size() + " orders"
            + " do not keep A on TS, its destination, and"
            + " C on TC ahead of it - one of them is kept, read or written nowhere (RLV11-C1): " + wrong);
    }

    /**
     * Two trains under way last seen at one station that neither holds and nobody stands on are both kept, on different
     * points, and the carry and a fold keep the same ones.
     *
     * MUTATION: leave two trains kept at one point, and this fails.
     */
    @Test
    public void testTwoTrainsLastSeenAtOneStationAreBothKept() throws Exception
    {
        List<String> wrong = new ArrayList<>();
        List<List<Locomotive>> orders = orders(7, 2);

        for (List<Locomotive> order : orders)
        {
            Locomotive k1 = order.get(0);
            Locomotive k2 = order.get(1);

            Layout layout = TrackPlan.on(model, 194).stations("KP").unsensed("KJ1", "KJ2").stations("KS1", "KS2")
                .line("KP", "KJ1", "KS1").line("KP", "KJ2", "KS2").layout();
            reserve(layout, k1, "KJ1", "KS1");
            reserve(layout, k2, "KJ2", "KS2");
            setOff(layout, k1, TrackPlan.path(layout, "KP", "KJ1", "KS1"), "KP");
            setOff(layout, k2, TrackPlan.path(layout, "KP", "KJ2", "KS2"), "KP");

            Whereabouts seen = new Whereabouts(layout);
            boolean apart = !seen.kept(k1).equals(seen.kept(k2));
            boolean eachOwn = Arrays.asList("KP", "KS1").contains(seen.kept(k1)) && Arrays.asList("KP", "KS2").contains(seen.kept(k2));

            if (!apart || !eachOwn || !seen.agreeOn(k1) || !seen.agreeOn(k2)) wrong.add(seen.of(k1) + ", " + seen.of(k2));
        }

        assertTrue(orders.size() >= 6, "precondition: fewer than two locomotives to pair");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + orders.size() + " orders keep two trains last seen at KP on one"
            + " point, or read and write them differently (RLV11-C2): " + wrong);
    }

    /**
     * A chain of trains under way is moved on along it: A can take P2 only if B goes on to P3, and B only if C goes on
     * to P4; moving a train on one step only would leave A on Z's station and the fold would write it nowhere.
     *
     * MUTATION: move a train on one step only, and this fails.
     */
    @Test
    public void testAChainOfTrainsUnderWayIsMovedOnAlongIt() throws Exception
    {
        List<String> wrong = new ArrayList<>();
        List<List<Locomotive>> orders = orders(5, 4);

        for (List<Locomotive> order : orders)
        {
            Locomotive a = order.get(0);
            Locomotive b = order.get(1);
            Locomotive c = order.get(2);
            Locomotive z = order.get(3);

            Layout layout = TrackPlan.on(model, 194).stations("CP1", "CP2", "CP3", "CP4").unsensed("CJ1", "CJ2", "CJ3")
                .line("CP1", "CJ1", "CP2", "CJ2", "CP3", "CJ3", "CP4").layout();
            reserve(layout, a, "CJ1", "CP2");
            reserve(layout, b, "CJ2", "CP3");
            reserve(layout, c, "CJ3", "CP4");
            layout.getPoint("CP1").setLocomotive(z);
            setOff(layout, a, TrackPlan.path(layout, "CP1", "CJ1", "CP2"), "CP1");
            setOff(layout, b, TrackPlan.path(layout, "CP2", "CJ2", "CP3"), "CP2");
            setOff(layout, c, TrackPlan.path(layout, "CP3", "CJ3", "CP4"), "CP3");

            Whereabouts seen = new Whereabouts(layout);
            boolean movedOn = seen.kept(a).equals("CP2") && seen.kept(b).equals("CP3") && seen.kept(c).equals("CP4");
            boolean standing = seen.carried(z).equals("CP1") && seen.folded(z).equals("CP1");

            if (!movedOn || !standing || !seen.agreeOn(a) || !seen.agreeOn(b) || !seen.agreeOn(c))
            {
                wrong.add(seen.of(a) + ", " + seen.of(b) + ", " + seen.of(c) + ", " + seen.of(z));
            }
        }

        assertTrue(orders.size() >= 24, "precondition: fewer than four locomotives to order");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + orders.size() + " orders do not move the chain on - A left on Z's"
            + " station is kept, read and written nowhere (RLV12-C1): " + wrong);
    }

    /**
     * A train under way is not kept on a square a standing train stands on, whichever copy either is on (SE and SW are
     * two copies of one square): the fold would write two trains on one square.
     *
     * MUTATION: keep trains apart by point rather than by square, and this fails.
     */
    @Test
    public void testATrainUnderWayIsNotKeptOnTheSquareAStandingTrainStandsOn() throws Exception
    {
        List<String> wrong = new ArrayList<>();
        List<List<Locomotive>> orders = orders(7, 2);

        for (List<Locomotive> order : orders)
        {
            Locomotive a = order.get(0);
            Locomotive z = order.get(1);

            Layout layout = aSplitSquare().layout();
            reserve(layout, a, "SJ", "ST");
            layout.getPoint("SW").setLocomotive(z);
            setOff(layout, a, TrackPlan.path(layout, "SE", "SJ", "ST"), "SE");

            Whereabouts seen = new Whereabouts(layout);

            // THE CARRY onto a railway rebuilt with the same squares
            Layout built = seen.carriedOnto(aSplitSquare().layout());
            boolean carried = "ST".equals(nameOf(built.getLocomotiveLocation(a))) && "SW".equals(nameOf(built.getLocomotiveLocation(z)));
            boolean standing = seen.carried(z).equals("SW") && seen.folded(z).equals("SW");

            if (!seen.kept(a).equals("ST") || !seen.agreeOn(a) || !standing || !carried)
            {
                wrong.add(seen.of(a) + ", " + seen.of(z) + "; after the carry " + nameOf(built.getLocomotiveLocation(a)) + "/"
                    + nameOf(built.getLocomotiveLocation(z)));
            }
        }

        assertTrue(orders.size() >= 6, "precondition: fewer than two locomotives to pair");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + orders.size() + " orders keep A on the square Z stands on, and a fold"
            + " or the carry then loses one of them (RLV12-C2): " + wrong);
    }

    /**
     * Two trains under way last seen at the two copies of one square are not both kept there: one keeps its copy and
     * the other the station ahead it holds.
     *
     * MUTATION: keep trains apart by point rather than by square, and this fails.
     */
    @Test
    public void testTwoTrainsUnderWayAreNotKeptOnOneSquare() throws Exception
    {
        List<String> wrong = new ArrayList<>();
        List<List<Locomotive>> orders = orders(7, 2);

        for (List<Locomotive> order : orders)
        {
            Locomotive a = order.get(0);
            Locomotive b = order.get(1);

            Layout layout = aSplitSquareWithTwoWaysOut();
            reserve(layout, a, "SJ", "ST");
            reserve(layout, b, "SK", "SU");
            setOff(layout, a, TrackPlan.path(layout, "SE", "SJ", "ST"), "SE");
            setOff(layout, b, TrackPlan.path(layout, "SW", "SK", "SU"), "SW");

            Whereabouts seen = new Whereabouts(layout);
            Layout built = seen.carriedOnto(aSplitSquareWithTwoWaysOut());

            boolean eachOwn = Arrays.asList("SE", "ST").contains(seen.kept(a)) && Arrays.asList("SW", "SU").contains(seen.kept(b));
            boolean apart = eachOwn && !layout.getPoint(seen.kept(a)).isSamePlaceAs(layout.getPoint(seen.kept(b)));
            boolean carried = seen.kept(a).equals(nameOf(built.getLocomotiveLocation(a)))
                && seen.kept(b).equals(nameOf(built.getLocomotiveLocation(b)));

            if (!apart || !seen.agreeOn(a) || !seen.agreeOn(b) || !carried)
            {
                wrong.add(seen.of(a) + ", " + seen.of(b) + "; after the carry " + nameOf(built.getLocomotiveLocation(a)) + "/"
                    + nameOf(built.getLocomotiveLocation(b)));
            }
        }

        assertTrue(orders.size() >= 6, "precondition: fewer than two locomotives to pair");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + orders.size() + " orders keep two trains on the two copies of one"
            + " square, and a fold or the carry then loses one of them (RLV12-C2): " + wrong);
    }

    /**
     * Of two trains last seen at one station, the one the station still records keeps it, in every order of their
     * names: a rule by name alone passes a claim where no point records the train kept there.
     *
     * MUTATION: prefer by name alone, and this fails.
     */
    @Test
    public void testTheTrainItsStationStillRecordsKeepsIt() throws Exception
    {
        List<String> wrong = new ArrayList<>();
        List<List<Locomotive>> orders = orders(7, 2);

        for (List<Locomotive> order : orders)
        {
            Locomotive x = order.get(0);
            Locomotive y = order.get(1);

            Layout layout = TrackPlan.on(model, 194).stations("OX", "OP", "OT", "OU").unsensed("OJ", "OK")
                .line("OX", "OP", "OJ", "OT").line("OP", "OK", "OU").layout();
            reserve(layout, x, "OP", "OJ", "OT");
            reserve(layout, y, "OK", "OU");
            setOff(layout, x, TrackPlan.path(layout, "OX", "OP", "OJ", "OT"), "OX", "OP");
            setOff(layout, y, TrackPlan.path(layout, "OP", "OK", "OU"), "OP");

            Whereabouts seen = new Whereabouts(layout);
            if (!seen.kept(x).equals("OP") || !seen.kept(y).equals("OU")) wrong.add(seen.of(x) + ", " + seen.of(y));
        }

        assertTrue(orders.size() >= 6, "precondition: fewer than two locomotives to pair");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + orders.size() + " orders do not keep X, which OP still records, at OP"
            + " and Y on the station ahead it holds (RLV12-C7): " + wrong);
    }

    /** SE and SW, two copies of one square; SE leads on to ST through SJ, and SW is reached from SX. */
    private static TrackPlan aSplitSquare() throws Exception
    {
        return TrackPlan.on(model, 194).square("S", "SE", "SW").unsensed("SJ", "SX").stations("ST").line("SE", "SJ", "ST")
            .rail("SX", "SW");
    }

    /** The same, with SW leading on to SU through SK. */
    private static Layout aSplitSquareWithTwoWaysOut() throws Exception
    {
        return aSplitSquare().unsensed("SK").stations("SU").line("SW", "SK", "SU").layout();
    }

    /** Every order of this many of the station's first locomotives. */
    private static List<List<Locomotive>> orders(int of, int size)
    {
        List<List<Locomotive>> orders = Collections.singletonList(Collections.emptyList());

        for (int length = 0; length < size; length++)
        {
            List<List<Locomotive>> longer = new ArrayList<>();

            for (List<Locomotive> order : orders)
            {
                for (int place = 0; place < Math.min(of, model.getLocList().size()); place++)
                {
                    if (order.contains(train(place))) continue;

                    List<Locomotive> next = new ArrayList<>(order);
                    next.add(train(place));
                    longer.add(next);
                }
            }

            orders = longer;
        }

        return orders;
    }

    /** The first of the station's locomotives that is neither of these. */
    private static Locomotive aTrainBut(Locomotive one, Locomotive other)
    {
        int place = 0;
        while (train(place) == one || train(place) == other) place++;

        return train(place);
    }

    /** The points as a fold writes them, with the trains kept where this says. */
    private static List<JSONObject> foldedPoints(Layout layout, Map<Locomotive, Point> keptAt) throws Exception
    {
        List<JSONObject> points = new ArrayList<>();
        for (Object point : new JSONObject(layout.toJSON(keptAt)).getJSONArray("points")) points.add((JSONObject) point);

        return points;
    }

    /** Each point a fold writes a train on, against the train. */
    private static Map<String, String> standingAfterAFold(Layout layout, Map<Locomotive, Point> keptAt) throws Exception
    {
        Map<String, String> standing = new HashMap<>();

        for (JSONObject point : foldedPoints(layout, keptAt))
        {
            if (point.has("loc")) standing.put(point.getString("name"), point.getJSONObject("loc").getString("name"));
        }

        return standing;
    }

    /** Where a railway's trains are: kept while under way, read by the carry, and written by a fold. */
    private static final class Whereabouts
    {
        private final Map<Locomotive, Point> kept;
        private final Map<String, String[]> read;
        private final Map<String, String> written;

        Whereabouts(Layout layout) throws Exception
        {
            kept = layout.standingTrains().getLastPointsReached();
            read = TrainControlUI.whereTheTrainsAre(layout);
            written = standingAfterAFold(layout, kept);
        }

        String kept(Locomotive train)
        {
            return nameOf(kept.get(train));
        }

        String carried(Locomotive train)
        {
            return read.get(train.getName()) == null ? "null" : read.get(train.getName())[0];
        }

        /** The one point a fold writes the train on; several, or none, read as no point's name. */
        String folded(Locomotive train)
        {
            return written.entrySet().stream().filter(point -> point.getValue().equals(train.getName()))
                .map(Map.Entry::getKey).sorted().collect(Collectors.joining("+"));
        }

        /** The three ways of asking agree on where the train is. */
        boolean agreeOn(Locomotive train)
        {
            return kept(train).equals(carried(train)) && kept(train).equals(folded(train));
        }

        String of(Locomotive train)
        {
            return train.getName() + ": kept " + kept(train) + ", carry " + carried(train) + ", fold " + folded(train);
        }

        /** A and C under way and B standing, as one line. */
        String ofTheThree(Locomotive a, Locomotive b, Locomotive c)
        {
            return "A@" + kept(a) + " C@" + kept(c) + " | carry A@" + carried(a) + " C@" + carried(c) + " | fold A@" + folded(a)
                + " B@" + folded(b) + " C@" + folded(c);
        }

        /** Another railway of the same squares, with the trains put where the carry read them. */
        Layout carriedOnto(Layout built) throws Exception
        {
            RunningLayoutSync.putTheTrainsBack(built, read, line -> { }, null);

            return built;
        }
    }

    /** Records the train on each of the points, as locking a path does. */
    private static void reserve(Layout layout, Locomotive loc, String... points) throws Exception
    {
        for (String point : points) Reflect.call(Point.class, layout.getPoint(point), "reserve", loc);
    }

    /** Sets the train off as a dispatch records it: its path, and the points it has reached. */
    private static void setOff(Layout layout, Locomotive loc, List<Edge> path, String... reached) throws Exception
    {
        layout.getActiveLocomotives().put(loc, path);

        List<Point> points = new CopyOnWriteArrayList<>();

        for (String name : reached) points.add(layout.getPoint(name));

        Trips.claim(layout, loc, path, null);
        Trips.setOff(layout, loc, points);
    }

    /** A point's name, or null. */
    private static String nameOf(Point point)
    {
        return point == null ? "null" : point.getName();
    }

    private static void waitUntil(BooleanSupplier condition, String what)
    {
        if (!until(condition, DEADLINE_SECONDS * 1000L))
        {
            throw new AssertionError("gave up waiting for " + what + " after " + DEADLINE_SECONDS + " seconds");
        }
    }

    /**
     * Asserts that a dispatch is refused, and refused quickly: a missing guard lets the dispatch wait on sensors
     * nothing here sets, so the deadline IS the assertion.
     *
     * @param layout the railway
     * @param train the locomotive that is already under way
     * @param why what a failure means
     */
    private static void assertRefusedPromptly(Layout layout, Locomotive train, String why)
        throws Exception
    {
        Future<Boolean> answer = dispatcher.submit((Callable<Boolean>) () ->
            layout.executePath(theRoute(layout), train, 30, null));

        try
        {
            assertFalse(answer.get(DEADLINE_SECONDS, TimeUnit.SECONDS), why);
        }
        catch (TimeoutException neverAnswered)
        {
            answer.cancel(true);

            throw new AssertionError(why + " - and it did not refuse at all: the call was still "
                + "running after " + DEADLINE_SECONDS + " seconds, which is what a dispatch that got "
                + "past the guard looks like, waiting on a sensor this fixture never sets");
        }
    }

    /** Two points and the edge between them. */
    private static Layout oneEdge() throws Exception
    {
        return railway(TrackPlan.on(model, 194).stations("DSP_a", "DSP_b").rail("DSP_a", "DSP_b"));
    }

    /** A locomotive standing on the start of the route, which `executePath` requires. */
    private static Locomotive aTrainAtTheStart(Layout layout) throws Exception
    {
        Locomotive train = train(0);

        layout.getPoint("DSP_a").setLocomotive(train);

        return train;
    }

    private static List<Edge> theRoute(Layout layout)
    {
        return TrackPlan.path(layout, "DSP_a", "DSP_b");
    }

    /**
     * A tail answered while Return Home is planning is not written: `isRunning` reads false then, so
     * `whereTheAnswerGoes` must ask whether autonomy is busy, which counts the planning.
     *
     * MUTATION: let `whereTheAnswerGoes` answer while a staging flow owns the railway, and this fails.
     */
    @Test
    public void testATailAnsweredWhileReturnHomePlansIsNotWritten() throws Exception
    {
        Layout layout = railway(TrackPlan.on(model, 194).stations("TQ"));

        Point at = layout.getPoint("TQ");

        Locomotive train = train(0);

        at.setLocomotive(train);

        assertEquals(TailCrossedPrompt.whereTheAnswerGoes(layout, at, train, at.getArrivedFrom(),
            at.getArrivedAlong(), true), at, "precondition: at rest, the answer does not go to the square it was asked"
            + " about");

        layout.setStagingInProgress(true);

        assertEquals(TailCrossedPrompt.whereTheAnswerGoes(layout, at, train, at.getArrivedFrom(),
            at.getArrivedAlong(), true), null, "a tail answered while Return Home plans - nothing running yet - was"
            + " written into the setup and onto the railway (RLV13-C3)");
    }

    /**
     * A retired railway's journey ends with its railway: a retirement wakes every wait, and a journey whose railway
     * has gone ends there rather than stopping a locomotive the next railway is driving.
     *
     * MUTATION: let a retirement wake nothing, or let the wait go on past its railway, and this fails.
     */
    @Test
    public void testARetiredRailwaysJourneyEndsWithItsRailway() throws Exception
    {
        final Locomotive x = train(0);

        // THE OLD RAILWAY: GA -> GB -> GC, and GA -> GD
        final Layout old = aForkedRailway();

        old.getPoint("GA").setLocomotive(x);

        final Thread before = sendOn(old, x, "GA", "GB", "GC");

        assertTrue(until(() -> x.getSpeed() == 30 && old.getActiveLocomotives().containsKey(x), 10000),
            "precondition: the train was not sent on the old railway");

        // THE YES, as the reload's door answers it, and then the next railway
        old.stopLocomotives();

        for (Locomotive active : old.getActiveLocomotives().keySet()) active.setSpeed(0);

        final Layout fresh = aForkedRailway();

        fresh.getPoint("GA").setLocomotive(x);

        assertFalse(old.isCurrentLayout(), "precondition: the old railway was not retired");

        // THE OLD JOURNEY ENDS WITH ITS RAILWAY, with no sensor occupied

        // Two seconds, under the wait's five-second poll: it is the retirement that must end it, not the clock
        assertTrue(until(() -> !before.isAlive(), 2000), "the retired railway's journey is still waiting on "
            + old.getPoint("GB").getS88() + ", a sensor its stopped train will not reach, and when anything occupies it the"
            + " thread will stop its locomotive - whichever railway is driving it then (RSA-B1)");

        // THE NEXT RAILWAY SENDS THE SAME TRAIN ELSEWHERE, and another train then crosses the old journey's sensor
        sendOn(fresh, x, "GA", "GD");

        assertTrue(until(() -> isUnderWay(fresh, x), 10000),
            "precondition: the next railway did not send the train");

        sensor(old, "GB", true);

        Thread.sleep(1500);

        // NOT STOPPED, which is what the old journey's sensor would do to it.  Not "the speed it was read at": the
        // next railway's one-edge journey drops to its own pre-arrival speed a moment after it sets off.
        assertTrue(x.getSpeed() > 0, "a sensor the retired railway's journey had waited on stopped a train the next"
            + " railway is driving (RSA-B1)");
    }

    /**
     * The reload's Yes stops a train still claiming its route: a claim that completes after the Yes is given back
     * unrun, and the train stands where it was.
     *
     * MUTATION: let a claim completed after the Yes go on to run, and this fails.
     */
    @Test
    public void testTheYesStopsATrainStillClaimingItsRoute() throws Exception
    {
        final Locomotive y = train(1);

        final Layout rail = aLine(1811, "HA", "HB", "HC", "HD", "HE");

        final List<String> logged = tapped();

        rail.getPoint("HA").setLocomotive(y);

        // THE RAILWAY'S MONITOR HELD, so the dispatch waits to claim its route - as it does behind a slow switch
        synchronized (rail)
        {
            final Thread claiming = sendOn(rail, y, "HA", "HB", "HC", "HD", "HE");

            assertTrue(until(() -> claiming.getState() == Thread.State.BLOCKED, 5000),
                "precondition: the dispatch did not reach its claim");

            // THE YES
            rail.stopEveryTrainWhereItIs();
        }

        assertFalse(until(() -> y.getSpeed() > 0, 2000), "a train still claiming its route when the operator"
            + " answered Yes set off once the claim came through (RSA-C1, GS-C1)");

        assertFalse(rail.getActiveLocomotives().containsKey(y), "a claim completed after the Yes was kept as a"
            + " journey, holding its route with its train stopped at the start (RSA-C1)");

        assertEquals(rail.getPoint("HA").getCurrentLocomotive(), y, "the train given back is not standing where it"
            + " was (RSA-C1)");

        // AND SAYS SO: a hand send answers the false with "check log"
        assertTrue(logged.contains(I18n.f("autolayout.log.notSentAfterTheStop", y.getName())),
            "a claim given back after the operator's Yes said nothing in the log (RSA2-C8): " + logged);
    }

    /**
     * The reload's Yes stops a train whose journey has just been counted and not yet set off: the departure's speed is
     * asked of the Yes as every other speed is.
     *
     * MUTATION: let the departure write its speed whatever the Yes said, and this fails.
     */
    @Test
    public void testTheYesStopsATrainAtItsDeparture() throws Exception
    {
        final Locomotive w = train(4);

        final Layout rail = aLine(1841, "LA", "LB", "LC");

        final Consumer<Locomotive> startWas = w.hasCallback(Layout.CB_ROUTE_START)
            ? w.getCallback(Layout.CB_ROUTE_START) : l -> { };

        try
        {
            rail.getPoint("LA").setLocomotive(w);

            // THE YES, answered as the journey is counted - the route-start callback runs between that and the departure
            w.setCallback(Layout.CB_ROUTE_START, l -> rail.stopEveryTrainWhereItIs());
            sendOn(rail, w, "LA", "LB", "LC");
            assertTrue(until(() -> rail.getActiveLocomotives().containsKey(w), 5000), "precondition: the journey was not"
                + " counted");
            assertFalse(until(() -> w.getSpeed() > 0, 2000), "a train whose journey was counted when the operator"
                + " answered Yes set off after it (RSA-C1, GS-C1)");
        }
        finally
        {
            w.setCallback(Layout.CB_ROUTE_START, startWas);
        }
    }

    /**
     * The reload's Yes is not undone at the next sensor: a train the Yes stopped between two sensors must not be given
     * its speed back by its own journey (the next leg's, or the pre-arrival speed).
     *
     * MUTATION: let the next leg's speed, or the pre-arrival speed, be written whatever the Yes said, and this fails.
     */
    @Test
    public void testTheYesIsNotUndoneAtTheNextSensor() throws Exception
    {
        final Locomotive z = train(2);

        final Layout rail = aLine(1821, "IA", "IB", "IC", "ID");

        rail.getPoint("IA").setLocomotive(z);

        final Thread running = sendOn(rail, z, "IA", "IB", "IC", "ID");

        assertTrue(until(() -> z.getSpeed() == 30 && rail.getActiveLocomotives().containsKey(z), 10000),
            "precondition: the train was not sent");

        rail.stopEveryTrainWhereItIs();

        assertEquals(z.getSpeed(), 0, "precondition: the Yes did not stop the train");

        // It brakes onto the sensor ahead, before any load has retired this railway: the next leg
        sensor(rail, "IB", true);

        Thread.sleep(1200);

        assertEquals(z.getSpeed(), 0, "a train the operator's Yes had stopped was given the next leg's speed back"
            + " by its own journey at the sensor ahead (RSA-C1)");

        // And the one after it: the leg into the destination
        sensor(rail, "IB", false);
        sensor(rail, "IC", true);

        Thread.sleep(1200);

        assertEquals(z.getSpeed(), 0, "a train the operator's Yes had stopped was given the pre-arrival speed back by"
            + " its own journey (RSA-C1)");
    }

    /**
     * The reload's Yes stops a train still choosing its route: autonomy's thread asks again whether the railway still
     * runs between choosing and sending.
     *
     * MUTATION: let autonomy's thread send the route it chose without asking whether the railway still runs, and this
     * fails.
     */
    @Test
    public void testTheYesStopsATrainStillChoosingItsRoute() throws Exception
    {
        final Locomotive v = train(3);

        final Layout rail = aLine(1831, "KA", "KB");

        v.setPreferredSpeed(30);

        rail.getPoint("KA").setLocomotive(v);
        rail.setLocomotivesToRun(Arrays.asList(v));

        // THE ROUTE'S RAIL HELD, so autonomy's thread waits in the middle of choosing - where its check of the
        // route asks the rail whether it is occupied
        synchronized (rail.getEdge("KA", "KB"))
        {
            rail.runLocomotives();

            assertTrue(until(() -> aThreadIsBlockedIn("pickPath"), 5000), "precondition: autonomy's thread did"
                + " not reach its choice");

            rail.stopEveryTrainWhereItIs();
        }

        assertFalse(until(() -> isSetGoing(rail, v), 2000), "a train autonomy was"
            + " choosing a route for when the operator answered Yes was sent along it after the Yes (RSA-C1)");
    }

    /**
     * The reload's door stops the trains through the railway's own stop, the one every journey asks.
     *
     * MUTATION: let the door stop the trains itself, one speed at a time, and this fails.
     */
    @Test
    public void testTheReloadsYesIsTheRailwaysOwnStop() throws Exception
    {
        String source = SourceOf.declaration("    boolean prepareAutonomyReload()");

        String door = source.substring(0, source.indexOf("resetLayoutStationLabels();"));

        assertTrue(door.contains(".stopEveryTrainWhereItIs()"), "the reload's Yes does not stop the trains through the"
            + " railway's own stop, so a journey still claiming, choosing or reaching its next sensor goes on (RSA-C1)");
    }

    /**
     * A private int constant of the railway, read by reflection so a claim asks the rule instead of restating it.
     *
     * @param name the constant's name in Layout
     * @return its value
     */
    private static int layoutConstant(String name) throws Exception
    {
        return (int) Reflect.get(Layout.class, null, name);
    }

    /** GA -> GB -> GC, and GA -> GD. */
    private static Layout aForkedRailway() throws Exception
    {
        return railway(TrackPlan.on(model, 1801).stations("GA").plain("GB").stations("GC", "GD").line("GA", "GB", "GC")
            .rail("GA", "GD"));
    }

    /** The threads with the method named on their stack. */
    private static List<Thread> threadsIn(String method)
    {
        List<Thread> found = new ArrayList<>();

        for (Map.Entry<Thread, StackTraceElement[]> each : Thread.getAllStackTraces().entrySet())
        {
            for (StackTraceElement frame : each.getValue())
            {
                if (method.equals(frame.getMethodName())) found.add(each.getKey());
            }
        }

        return found;
    }

    /** Whether some thread is waiting for a monitor inside the method named. */
    private static boolean aThreadIsBlockedIn(String method)
    {
        return threadsIn(method).stream().anyMatch(thread -> thread.getState() == Thread.State.BLOCKED);
    }

    /**
     * A route may not end at, or pass, a sensor another train's route is still waiting on (OB-238): two places on one
     * sensor must be kept apart, or the first arrival ends both journeys.
     *
     * MUTATION: let a route wait on a sensor another train's route is waiting on, and this fails.
     */
    @Test
    public void testARouteMayNotWaitOnASensorAnotherTrainAwaits() throws Exception
    {
        final Locomotive x = train(5);
        final Locomotive y = train(6);

        // Two places on ONE sensor, s[1]: ONE and TWO, as a feedback double curve's arcs are; and PASS, on the same
        // sensor

        final Layout rail = railway(TrackPlan.on(model, 1851).stations("SXA", "ONE", "SYA")
            .onTheSensorOf("ONE", true, "TWO").onTheSensorOf("ONE", false, "PASS").stations("FAR").line("SXA", "ONE")
            .line("SYA", "TWO").line("SYA", "PASS", "FAR"));

        rail.getPoint("SXA").setLocomotive(x);
        rail.getPoint("SYA").setLocomotive(y);

        final List<Edge> toTheOtherArc = TrackPlan.path(rail, "SYA", "TWO");
        final List<Edge> pastIt = TrackPlan.path(rail, "SYA", "PASS", "FAR");

        assertTrue(rail.isPathClear(toTheOtherArc, y, false), "precondition: with nothing under way, the other arc"
            + " is not clear - so this claim cannot tell the rule from the fixture: " + Layout.getLastError());

        // X SENT TO ONE: its journey now waits on the shared sensor
        final Thread sent = sendOn(rail, x, "SXA", "ONE");

        assertTrue(until(() -> isUnderWay(rail, x), 10000),
            "precondition: the first train was not sent");

        assertFalse(rail.isPathClear(toTheOtherArc, y, false), "a second train was offered the other place on the"
            + " sensor the first train's journey is waiting on - the first arrival would end both journeys (RSA2-B1)");

        assertFalse(rail.isPathClear(pastIt, y, false), "a second train was offered a route past the sensor the first"
            + " train's journey is waiting on (RSA2-B1)");

        // It arrives: its journey waits on nothing now, and the sensor clears behind it
        sensor(rail, "ONE", true);

        sent.join(10000);

        sensor(rail, "ONE", false);

        assertTrue(rail.isPathClear(toTheOtherArc, y, false), "the other arc stays refused once the first train has"
            + " arrived and its journey waits on nothing: " + Layout.getLastError());
    }

    /**
     * The reload's Yes ends a Return Home that was still planning: the timetable runs with the stops counted when
     * Return Home was pressed, and a stop ordered since starts nothing.
     *
     * MUTATION: let a timetable start after a stop ordered since it was chosen, and this fails.
     */
    @Test
    public void testTheYesEndsAReturnHomeStillPlanning() throws Exception
    {
        final Locomotive r = train(7);

        final Layout rail = aLine(1861, "RHA", "RHB");

        final boolean[] completed = new boolean[1];

        // A SPEED IT MAY RUN AT, so a leg refused after the Yes is tried again rather than given up as a train that
        // cannot run, which would end the run and hide the question asked here
        r.setPreferredSpeed(30);

        rail.getPoint("RHA").setLocomotive(r);

        timetable(rail, r, "RHA", "RHB");

        // THE PRESS: the stops counted then
        final int atThePress = rail.runs().stopsOrdered();

        // THE YES, while it plans
        rail.stopEveryTrainWhereItIs();

        // AND THE PLAN RUN AFTER IT, as the worker runs it when the load is refused
        final Thread timetable = started("return-home-after-the-yes", () -> completed[0] = rail.executeTimetable(atThePress, 0));

        assertTrue(until(() -> !timetable.isAlive(), 5000), "the timetable Return Home planned did not end after the"
            + " operator's Yes: it keeps trying to send trains (RSA2-C1)");

        assertTrue(completed[0], "the timetable after the Yes reported a move abandoned, where it should have started"
            + " nothing (RSA2-C1)");

        assertFalse(isSetGoing(rail, r), "Return Home sent a train after the operator's Yes"
            + " (RSA2-C1)");
    }

    /**
     * A journey chosen before the Yes is not sent after it: a journey carries the stops counted where it was chosen,
     * and one chosen before a stop sends nothing and says so in the log.
     *
     * MUTATION: let a journey chosen before a stop claim its route, or send it without a word, and this fails.
     */
    @Test
    public void testAJourneyChosenBeforeTheYesIsNotSent() throws Exception
    {
        final Locomotive q = train(8);

        final Layout rail = aLine(1871, "CHA", "CHB");

        final List<String> logged = tapped();

        rail.getPoint("CHA").setLocomotive(q);

        // A SWITCH ON ITS WAY, which claiming the route throws: a journey turned back at the start never throws it,
        // where one given back after its claim already has
        final MarklinAccessory onTheWay = model.newSwitch(283,
            Accessory.accessoryDecoderType.MM2, false);

        onTheWay.setSwitched(false);

        rail.getEdge("CHA", "CHB").addConfigCommand(onTheWay.getName(), Accessory.accessorySetting.TURN);

        // CHOSEN: the stops counted where the journey was chosen
        final int chosen = rail.runs().stopsOrdered();

        // THE YES
        rail.stopEveryTrainWhereItIs();

        // SENT, carrying the count it was chosen with, on a thread of its own as a door sends it, so a journey that
        // does set off waits on its sensor there
        final Object[] sent = new Object[1];
        final Thread sending = started("chosen-before-the-yes", () -> sent[0] = rail.journeys()
            .executePath(TrackPlan.path(rail, "CHA", "CHB"), q, 30, null, Layout.ALWAYS_REVERSE, chosen));

        assertTrue(until(() -> !sending.isAlive(), 5000), "a journey chosen before the operator's Yes was sent"
            + " after it, and is under way (RSA2-C2)");

        assertEquals(sent[0], Boolean.FALSE, "a journey chosen before the operator's Yes was sent after it"
            + " (RSA2-C2)");

        assertFalse(isSetGoing(rail, q), "a journey chosen before the operator's Yes"
            + " claimed its route or set off after it (RSA2-C2)");

        // NOTHING CLAIMED AT ALL
        assertFalse(onTheWay.isSwitched(), "a journey chosen before the operator's Yes claimed its route, throwing its"
            + " switch, before it was turned back (RSA2-C2)");

        assertTrue(logged.contains(I18n.f("autolayout.log.notSentAfterTheStop", q.getName())),
            "a journey the Yes overtook was not sent and the log does not say why - a hand send then says \"check"
            + " log\" over a log with no line (RSA2-C8): " + logged);
    }

    /**
     * A turn's wait for its resumed speed gives up on a stop or a retirement: a Yes landing between resuming and
     * waiting must not leave the wait untimed and woken by nothing.
     *
     * MUTATION: let the wait ignore what it is told to give up on, or let a retirement not wake it, and this fails.
     */
    @Test
    public void testATurnsResumeWaitGivesUpWhenItIsTold() throws Exception
    {
        final Locomotive t = train(9);

        final AtomicBoolean gone = new AtomicBoolean(false);

        final Thread waiting = started("resume-wait", () -> t.waitForSpeedAtOrAbove(50, gone::get));

        Thread.sleep(300);
        assertTrue(waiting.isAlive(), "precondition: the wait ended before the train reached the speed or was told");

        // TOLD TO GIVE UP, and a retirement wakes it - with no speed written
        gone.set(true);
        Locomotive.wakeEveryWait();

        assertTrue(until(() -> !waiting.isAlive(), 1000), "a turn's wait for its resumed speed went on after it was"
            + " told to give up and woken, waiting for a speed only the next driver would give (RSA2-C2)");
    }

    /**
     * Each retirement wakes the journeys waiting on its railway, once their waits have gone untimed (after five
     * minutes only a wake ends one).  Each door is claimed alone, with the advisory lowered so the wait is untimed.
     *
     * MUTATION: take the wake out of Unload's retirement, a load made current, or a railway built, and this fails.
     */
    @Test
    public void testEachRetirementWakesAnUntimedWait() throws Exception
    {
        assertTrue(anUntimedJourneyEndsWhen("Unload's retirement", 1881, null, () -> RunControl.retireEveryLayout()),
            "Unload's retirement left a journey waiting on a sensor its stopped train will not reach (RSA2-C4, RSA-B1)");

        final Layout[] waitingToBeLoaded = new Layout[1];

        assertTrue(anUntimedJourneyEndsWhen("a load made current", 1883, () -> waitingToBeLoaded[0] = new Layout(model),
            () -> waitingToBeLoaded[0].runs().makeCurrent()),
            "a load made current left the retired railway's journey waiting (RSA2-C4, RSA-B1)");

        assertTrue(anUntimedJourneyEndsWhen("a railway built", 1885, null, () -> new Layout(model)), "a railway built left the retired railway's journey waiting (RSA2-C4, RSA-B1)");
    }

    /**
     * A journey sent on a railway of its own, its wait untimed at once, and then one retirement: does it end within two
     * seconds?
     */
    private static boolean anUntimedJourneyEndsWhen(String door, int firstSensor, Components.Action before,
        Components.Action retire) throws Exception
    {
        final Locomotive w = train(10);

        // UNTIMED AT ONCE, as every real wait is after five minutes
        Locomotive.FEEDBACK_ADVISORY_MS = 50;

        if (before != null) before.run();

        final Layout rail = aLine(firstSensor, "UWA" + firstSensor, "UWB" + firstSensor);

        rail.getPoint("UWA" + firstSensor).setLocomotive(w);

        final Thread journey = sendOn(rail, w, "UWA" + firstSensor, "UWB" + firstSensor);

        assertTrue(until(() -> isUnderWay(rail, w), 10000),
            "precondition (" + door + "): the train was not sent");

        // Past its advisory: the wait is untimed now
        Thread.sleep(600);

        retire.run();

        assertFalse(rail.isCurrentLayout(), "precondition (" + door + "): the railway was not retired");

        return until(() -> !journey.isAlive(), 2000);
    }

    /**
     * Autonomy chooses and sends nothing while the track power is off, and sends once it is back (OB-251).  The power
     * is set as the Central Station's STOP and GO echoes leave it; not Instant Stop, which halts the trains and leaves
     * the power on.
     *
     * MUTATION: take the wait out of autonomy's loop (`waitWhileThePowerIsOff` in `runLocomotive`), and this fails.
     */
    @Test
    public void testAutonomySendsNothingWhileThePowerIsOff() throws Exception
    {
        final Locomotive v = train(3);

        final Layout rail = aLine(2031, "PWA", "PWB");

        final List<String> said = tapped();

        v.setPreferredSpeed(30);

        rail.getPoint("PWA").setLocomotive(v);
        rail.setLocomotivesToRun(Arrays.asList(v));

        // THE POWER OFF, as the Central Station's STOP echo leaves it
        thePowerReads(false);

        rail.runLocomotives();

        assertTrue(rail.isAutoRunning(), "precondition: autonomy did not start, so nothing here is asked");

        assertFalse(until(() -> isSetGoing(rail, v), 2000), "autonomy chose a journey and"
            + " sent its train with the track power off - its route's switches commanded on a railway with no power to"
            + " move them, and the train set going the moment the power came back (GST-B1)");

        assertTrue(rail.isAutoRunning(), "autonomy stopped because the power was off - it is to wait, not stop");

        assertTrue(said.contains(I18n.t("autolayout.infoWaitingForTrackPower")), "autonomy waits for the power without saying so in the"
            + " log, so a run that has gone quiet reads as stuck: " + said);

        // AND ON AGAIN, as the GO echo leaves it: the run goes on
        thePowerReads(true);

        assertTrue(until(() -> isSetGoing(rail, v), 5000), "the power came back on and"
            + " autonomy still sent nothing - it is to wait while the power is off, and go on once it is back");
    }

    /**
     * Nor does a timetable start an entry while the track power is off (Execute Timetable, and Return Home, whose plan
     * runs as one), and it starts it once the power is back.
     *
     * MUTATION: take the wait out of the timetable's own loop (`waitWhileThePowerIsOff` in `executeTimetableInternal`),
     * and this fails.
     */
    @Test
    public void testATimetableStartsNothingWhileThePowerIsOff() throws Exception
    {
        final Locomotive t = train(17);

        final Layout rail = aLine(2041, "PTA", "PTB");

        t.setPreferredSpeed(30);

        rail.getPoint("PTA").setLocomotive(t);

        final TimetablePath entry = timetable(rail, t, "PTA", "PTB");

        // THE POWER OFF, as the Central Station's STOP echo leaves it
        thePowerReads(false);

        started("a timetable run with the power off", () -> rail.executeTimetable());

        assertTrue(until(() -> rail.isAutoRunning(), 5000), "precondition: the timetable did not start");

        assertFalse(until(() -> isSetGoing(rail, t) || entry.getExecutionTime() != 0,
            2000), "a timetable started its entry with the track power off - its route's switches commanded on a"
            + " railway with no power to move them (GST-B1)");

        assertTrue(rail.isAutoRunning(), "the timetable stopped because the power was off - it is to wait, not stop");

        // AND ON AGAIN: the entry starts
        thePowerReads(true);

        assertTrue(until(() -> isSetGoing(rail, t), 5000), "the power came back on and the"
            + " timetable still started nothing - it is to wait while the power is off, and go on once it is back");
    }

    /** Sets whether the model's proxy is replacing a lost TCP connection, as its listener does (FR-186). */
    private static void replacing(boolean on) throws Exception
    {
        Object proxy = Reflect.get(MarklinControlStation.class, model, "NetworkInterface");

        Reflect.set(proxy.getClass(), proxy, "replacing", on);
    }

    private interface WhileReplacing
    {
        void run(Layout rail, Locomotive train, List<String> said) throws Exception;
    }

    /**
     * Runs a claim with a train standing at the start of a line of two points, the log tapped and the connection being
     * replaced.
     */
    private static void whileReplacing(int firstSensor, int loco, String from, String to, WhileReplacing claim)
        throws Exception
    {
        whileReplacing(firstSensor, loco, from, to, model, claim);
    }

    /** The same, the line built on a control of the test's own. */
    private static void whileReplacing(int firstSensor, int loco, String from, String to,
        ViewListener control, WhileReplacing claim) throws Exception
    {
        final Locomotive train = train(loco);
        final Layout rail = aLine(control, firstSensor, from, to);
        final List<String> said = tapped();
        train.setPreferredSpeed(30);
        rail.getPoint(from).setLocomotive(train);
        replacing(true);

        claim.run(rail, train, said);
    }

    /**
     * A run started while the connection is being replaced sets no train going and says once that new routes are
     * held; once the connection is back it starts its train and says so.
     */
    private static void heldUntilReconnected(Layout rail, Locomotive train, List<String> said, Components.Action start,
        String run) throws Exception
    {
        String held = I18n.t("autolayout.infoRoutesHeld");

        start.run();

        assertTrue(until(() -> rail.isAutoRunning(), 5000), "precondition: the " + run + " did not start");
        assertFalse(until(() -> isSetGoing(rail, train), 2000), "the " + run
            + " set a train going while the connection to the station was being replaced (FR-186)");
        assertTrue(rail.isAutoRunning(), "the " + run + " stopped for the lost connection: it is to hold new routes,"
            + " not stop");
        assertEquals(Collections.frequency(new ArrayList<>(said), held), 1, "the " + run + " did not say once"
            + " that new routes are held: " + said);

        replacing(false);

        assertTrue(until(() -> isSetGoing(rail, train), 5000), "the connection came back"
            + " and the " + run + " still started nothing");
        assertTrue(until(() -> said.contains(I18n.t("autolayout.infoRoutesResumed")), 2000),
            "the " + run + " did not say that new routes start again: " + said);
    }

    /** The model as a layout's control, but answering `replacing` when asked whether the connection is replaced. */
    private static ViewListener answering(BooleanSupplier replacing)
    {
        return (ViewListener) Proxy.newProxyInstance(
            ViewListener.class.getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
                method.getName().equals("isReplacingConnection") ? replacing.getAsBoolean() : method.invoke(model, args));
    }

    /** Asserts a hand send is refused at once, says why, and sets nothing going; `what` names the send. */
    private static void refusedForTheConnection(Layout rail, Locomotive train, String from, String to, List<String> said,
        String what) throws Exception
    {
        refusedForTheConnection(rail, train, TrackPlan.path(rail, from, to), said, what);
    }

    /** The same, along a path. */
    private static void refusedForTheConnection(Layout rail, Locomotive train, List<Edge> path, List<String> said,
        String what) throws Exception
    {
        Future<Boolean> sent = dispatcher.submit(() -> rail.journeys().executePathByHand(path, train, 30, null, -1));
        Boolean answer;

        try
        {
            answer = sent.get(5, TimeUnit.SECONDS);
        }
        catch (TimeoutException tookTheRoute)
        {
            answer = null;
        }

        assertEquals(answer, Boolean.FALSE, what + " went ahead (FR-186)");
        assertTrue(said.contains(I18n.f("autolayout.log.notSentReconnecting", train.getName())),
            what + " did not say why it was refused: " + said);
        assertFalse(rail.runs().isAlreadyUnderway(train) || train.getSpeed() > 0, what + " took its route or set its train"
            + " going");
    }

    /**
     * Autonomy starts no route while the lost connection to the station is replaced, and starts once it is back.
     *
     * MUTATION: take `isReplacingConnection()` out of `waitWhileThePowerIsOff`'s loop condition, and this fails.
     */
    @Test
    public void testAutonomyStartsNoRouteWhileTheConnectionIsReplaced() throws Exception
    {
        whileReplacing(2081, 5, "DRA", "DRB", (rail, v, said) ->
        {
            rail.setLocomotivesToRun(Arrays.asList(v));
            heldUntilReconnected(rail, v, said, rail::runLocomotives, "autonomy run");
        });
    }

    /**
     * Nor does a timetable (Execute Timetable, and Return Home, whose plan runs as one) start its entry then.
     *
     * MUTATION: take `isReplacingConnection()` out of `waitWhileThePowerIsOff`'s loop condition, and this fails.
     */
    @Test
    public void testATimetableStartsNothingWhileTheConnectionIsReplaced() throws Exception
    {
        whileReplacing(2091, 16, "DTA", "DTB", (rail, t, said) ->
        {
            timetable(rail, t, "DTA", "DTB");

            heldUntilReconnected(rail, t, said,
                () -> started("a timetable run while the connection is replaced", rail::executeTimetable), "timetable");
        });
    }

    /**
     * A hand send while the lost connection to the station is replaced is refused at once, says why in the log, and
     * takes no track (FR-186).
     *
     * MUTATION: take the `isReplacingConnection()` refusal out of `executePathInternal`, and this fails.
     */
    @Test
    public void testAHandSendIsRefusedWhileTheConnectionIsReplaced() throws Exception
    {
        whileReplacing(2101, 7, "DHA", "DHB", (rail, h, said) ->
            refusedForTheConnection(rail, h, "DHA", "DHB", said, "a hand send while the connection was being replaced"));
    }

    /** Starts Return Home's plan of one leg, `from` to `to`, on a thread of its own named `thread`. */
    private static void startReturnHome(Layout rail, Locomotive t, String from, String to, String thread)
    {
        timetable(rail, t, from, to);
        rail.setTimetableSequential(true);

        started(thread, rail::executeTimetable);

        // The claims read a stopped run as given up, so the run must be under way first
        assertTrue(until(rail::isAutoRunning, 5000), "precondition: " + thread + " did not start");
    }

    /**
     * Return Home spends no attempt on a send refused while the connection is being replaced: with the connection lost
     * each time after the wait and before the send, the run goes on past its attempts, and starts its entry once the
     * connection is back (FR-186).
     *
     * MUTATION: take `isReplacingConnection()` out of the timetable's `cut`, and this fails.
     */
    @Test
    public void testReturnHomeSpendsNoAttemptOnAHeldSend() throws Exception
    {
        final int attempts = layoutConstant("STAGING_MAX_ATTEMPTS");
        final boolean[] lost = {true};

        // The wait sees the connection; the send, and the count after it, see it being replaced
        whileReplacing(2111, 9, "DSA", "DSB", answering(() -> lost[0] && !calledFrom("waitWhileThePowerIsOff")),
            (rail, t, said) ->
        {
            final String refused = I18n.f("autolayout.log.notSentReconnecting", t.getName());

            startReturnHome(rail, t, "DSA", "DSB", "Return Home while the connection is replaced");

            assertTrue(until(() -> Collections.frequency(new ArrayList<>(said), refused) > attempts, 20000),
                "Return Home gave up on sends refused while the connection was being replaced: " + said);
            assertTrue(rail.isAutoRunning(), "Return Home stopped while the connection was being replaced");

            lost[0] = false;

            assertTrue(until(() -> isSetGoing(rail, t), 10000), "the connection came back and"
                + " Return Home still started nothing");
        });
    }

    /**
     * Nor is a send whose connection begins to be replaced while its route is set: it is given back, no speed sent and
     * its track released, and the train goes once the connection is back (FR-186).
     *
     * MUTATION: take the `isReplacingConnection()` check after `configureAndLockPath` out of `executePathInternal`.
     */
    @Test
    public void testASendWhoseConnectionIsLostWhileItsRouteIsSetIsGivenBack() throws Exception
    {
        final AtomicInteger asked = new AtomicInteger();
        final boolean[] lost = {true};

        // Lost after the gate: the first question is answered no, every later one yes
        whileReplacing(2121, 10, "DLA", "DLB", answering(() -> lost[0] && asked.incrementAndGet() > 1),
            (rail, l, said) ->
        {
            refusedForTheConnection(rail, l, "DLA", "DLB", said, "a send whose connection began to be replaced while"
                + " its route was set");

            lost[0] = false;
            sendOn(rail, l, "DLA", "DLB");

            assertTrue(until(() -> isSetGoing(rail, l), 5000), "the connection came back and"
                + " the train could not be sent: its route was not given back");
        });
    }

    /**
     * The model as a layout's control, with the connection replaced and back inside the method named: asked there, it
     * is being replaced, and each call from there counts in `replacements`, the count the control reports.
     */
    private static ViewListener replacedWhile(String method,
        AtomicInteger replacements)
    {
        return (ViewListener) Proxy.newProxyInstance(
            ViewListener.class.getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, call, args) ->
        {
            boolean inside = calledFrom(method);

            if (inside) replacements.incrementAndGet();

            if (call.getName().equals("isReplacingConnection")) return inside;

            return call.getName().equals("getReplacementEpoch") ? replacements.get() : call.invoke(model, args);
        });
    }

    /**
     * Nor is a send whose connection is replaced and back while its route is set, though the connection is live by the
     * check after the lock: a switch frame written into the lost connection is not sent again (FR-186), so the train
     * would set off over a switch the station never threw.  Path Integrity Validation off; five edges, a switch on each.
     *
     * MUTATION: after `configureAndLockPath`, ask only `isReplacingConnection()`, not the replacements counted since
     * the dispatch, and this fails.
     */
    @Test
    public void testASendWhoseConnectionIsReplacedAndBackWhileItsRouteIsSetIsGivenBack() throws Exception
    {
        final Locomotive train = train(11);
        final String[] names = {"DBA", "DB1", "DB2", "DB3", "DB4", "DBB"};
        final AtomicInteger replacements = new AtomicInteger();
        final Layout rail = aLine(replacedWhile("configureEdge", replacements), 2131, names);
        final List<Edge> path = TrackPlan.path(rail, names);
        final List<String> said = tapped();

        aSwitchOnEach(path, 301);

        Layout.PATH_INTEGRITY_VALIDATION = false;
        rail.getPoint("DBA").setLocomotive(train);

        refusedForTheConnection(rail, train, path, said, "a send over switches set while the connection to the"
            + " station was replaced");

        assertTrue(replacements.get() > 0, "precondition: the route's switches were not set");
    }

    /**
     * A send whose connection is replaced while its switches are awaited is given back as one refused for the
     * connection, not reported as misconfigured accessories nor counted toward that alert.  A simulated station sends
     * no echo, so the wait fails.
     *
     * MUTATION: take the replacement test out of `configureAndLockPath`'s failure branch, and this fails.
     */
    @Test
    public void testASendWhoseConnectionIsReplacedWhileItsSwitchesAreAwaitedIsNotMisconfigured() throws Exception
    {
        final AtomicInteger replacements = new AtomicInteger();

        whileReplacing(2141, 12, "DVA", "DVB", replacedWhile("validatePathActuation", replacements), (rail, v, said) ->
        {
            aSwitchOnEach(TrackPlan.path(rail, "DVA", "DVB"), 311);

            refusedForTheConnection(rail, v, "DVA", "DVB", said, "a send whose connection was replaced while its switches"
                + " were awaited");

            assertTrue(replacements.get() > 0, "precondition: the switches were not awaited");
            assertEquals(rail.getPathValidationFailureCount(), 0, "a send given back for the connection counted toward"
                + " the misconfigured-accessories alert: " + said);
        });
    }

    /**
     * Return Home spends no attempt on a send given back because the connection was replaced while its switches were
     * awaited, though the replacement is over by the time the attempt is counted.
     *
     * MUTATION: in the timetable's `cut`, drop the replacements counted since the attempt began, and this fails.
     */
    @Test
    public void testReturnHomeSpendsNoAttemptOnASendReplacedWhileItsSwitchesWereAwaited() throws Exception
    {
        final int attempts = layoutConstant("STAGING_MAX_ATTEMPTS");

        whileReplacing(2151, 13, "DWA", "DWB", replacedWhile("validatePathActuation",
            new AtomicInteger()), (rail, t, said) ->
        {
            final String refused = I18n.f("autolayout.log.notSentReconnecting", t.getName());

            aSwitchOnEach(TrackPlan.path(rail, "DWA", "DWB"), 313);

            startReturnHome(rail, t, "DWA", "DWB", "Return Home while its switches are awaited");

            assertTrue(until(() -> Collections.frequency(new ArrayList<>(said), refused) > attempts
                || !rail.isAutoRunning(), 30000), "Return Home neither gave up nor went on: " + said);
            assertTrue(rail.isAutoRunning(), "Return Home gave up on sends given back for the replaced connection: "
                + said);
        });
    }

    /**
     * A run stopped while new routes are held leaves nothing held: the next run, the connection back, does not say the
     * connection is back.
     *
     * MUTATION: in `waitWhileThePowerIsOff`, leave `routesHeld` set when the run has stopped, and this fails.
     */
    @Test
    public void testARunStoppedWhileRoutesAreHeldLeavesNothingHeld() throws Exception
    {
        whileReplacing(2161, 14, "DXA", "DXB", (rail, x, said) ->
        {
            rail.setLocomotivesToRun(Arrays.asList(x));
            rail.runLocomotives();

            assertTrue(until(() -> said.contains(I18n.t("autolayout.infoRoutesHeld")), 5000),
                "precondition: the run held no routes: " + said);

            rail.stopLocomotives();

            assertTrue(until(() -> !rail.isRunning(), 5000), "precondition: the run did not stop");

            replacing(false);
            said.clear();
            rail.runLocomotives();

            assertTrue(until(() -> isSetGoing(rail, x), 5000),
                "precondition: the next run started nothing");
            assertFalse(said.contains(I18n.t("autolayout.infoRoutesResumed")), "the next run said"
                + " the connection is back, though it held no route: " + said);
        });
    }

    /**
     * Nor is a journey set going when the track power goes off while its route is being set: the train is given no
     * speed and the journey is not under way.  Path Integrity Validation off; eight edges, a switch on each.
     *
     * MUTATION: drop the power's second question, after the route is set, and this fails.
     */
    @Test
    public void testAJourneyIsNotSetGoingIfThePowerWentOffWhileItsRouteWasSet() throws Exception
    {
        final Locomotive v = train(18);
        final Layout rail = aLineOfSwitches(2061, 241, "PR", v);
        final Thread journey = sentAndMeanwhile(rail, v, "PR", () -> thePowerReads(false));

        assertFalse(v.getSpeed() > 0, "a journey whose route was being set when the power went"
            + " off gave its train its speed during the cut, to take effect the moment the power came back (RSA61-C1)");

        assertTrue(until(() -> !journey.isAlive(), 3000) && !rail.getActiveLocomotives().containsKey(v), "a journey"
            + " whose route was being set when the power went off is still under way, waiting to set off when the"
            + " power comes back (RSA61-C1)");
    }

    /**
     * Nor when the power goes off and on again while its route is being set: the cuts are counted as the Central
     * Station reports them, and a journey compares the count at dispatch with the count once its route is set.  Power
     * back on 300 ms after it went: no speed, not under way, and the log says why.
     *
     * MUTATION: ask only whether the power is on now, and this fails.
     */
    @Test
    public void testAJourneyIsNotSetGoingIfThePowerWentOffAndOnWhileItsRouteWasSet() throws Exception
    {
        final Locomotive v = train(18);
        final Layout rail = aLineOfSwitches(2081, 251, "PQ", v);
        final List<String> said = tapped();

        // The power off, and on again before the route is set
        final Thread journey = sentAndMeanwhile(rail, v, "PQ", () ->
        {
            thePowerGoes(false);
            Thread.sleep(300);
            thePowerGoes(true);
        });

        assertFalse(v.getSpeed() > 0, "a journey whose route was being set when the power went off"
            + " and came back gave its train its speed over the switches commanded with no power to move them"
            + " (RSA62-C2)");

        assertTrue(until(() -> !journey.isAlive(), 3000) && !rail.getActiveLocomotives().containsKey(v), "a journey"
            + " whose route was being set when the power went off and came back is still under way (RSA62-C2)");

        String why = I18n.f("autolayout.log.notSentPowerOff", v.getName());

        assertTrue(said.contains(why), "the log does not say the journey was given back for the power - expected \""
            + why + "\" in " + said);
    }

    /**
     * Nor when the power's frame was heard while the route was set and is worked off only after the last switch: the
     * sensors' thread, which has it, is behind here (FR-373).
     *
     * MUTATION: in `Journeys.executePathInternal`, leave out `awaitSensorsApplied`, and this fails.
     */
    @Test
    public void testACutHeardWhileTheRouteWasSetIsReadBeforeTheTrainGoes() throws Exception
    {
        final Locomotive v = train(18);
        final Layout rail = aLineOfSwitches(2101, 261, "PS", v);
        final CountDownLatch hold = aHold();
        final Thread journey = sendOn(rail, v, ninePoints("PS"));

        assertTrue(until(() -> rail.runs().isAlreadyUnderway(v), 9000), "precondition: the journey never began");
        ((ExecutorService) Reflect.get(MarklinControlStation.class, model, "feedbackMessageProcessor")).submit(() ->
            hold.await(20, TimeUnit.SECONDS));
        model.receiveMessage(Packets.powerStop());

        assertFalse(until(() -> v.getSpeed() > 0, 4000), "the train was given its speed after the cut was heard");
        assertTrue(model.getPowerState() && journey.isAlive(), "precondition: the cut was worked off, or the journey over");

        hold.countDown();
        assertTrue(until(() -> !journey.isAlive(), 5000) && v.getSpeed() == 0, "the journey was not given back for the cut");
    }

    /**
     * A Return Home leg whose route setting the power cuts three times is still run once the power stays on: a
     * give-back for the power must not count as a refused attempt, or three end Return Home with "the path stayed
     * blocked".
     *
     * MUTATION: count an attempt the power cut as a refusal again, and this fails.
     */
    @Test
    public void testPowerCutsDoNotEndAReturnHomeLeg() throws Exception
    {
        final Locomotive t = train(17);

        final Layout rail = aLineOfSwitches(2091, 261, "PN", t);

        final List<String> said = tapped();

        // EACH ATTEMPT'S ROUTE CUT 300 MS IN, FOR THREE SECONDS: an attempt starts with the first switch command after
        // a quiet second and a half (its switches a CONFIGURE_SLEEP apart, the attempts two seconds apart)
        final AtomicInteger attempts = new AtomicInteger();
        final long[] lastSwitch = {0};

        // The railway's own retry pause and attempt limit, asked rather than restated: a quiet gap three quarters of the
        // pause is longer than the switches of one attempt and shorter than the pause between two.
        final long quiet = layoutConstant("STAGING_RETRY_PAUSE") * 3 / 4;
        final int maxAttempts = layoutConstant("STAGING_MAX_ATTEMPTS");

        model.setSentMessageObserver(m ->
        {
            if (m == null || !m.isAccessoryCommand() || m.getResponse()) return;

            long now = System.currentTimeMillis();

            boolean starts = now - lastSwitch[0] > quiet;

            lastSwitch[0] = now;

            if (starts && attempts.incrementAndGet() <= maxAttempts)
            {
                started("a power cut", () ->
                {
                    Thread.sleep(300);
                    thePowerGoes(false);
                    Thread.sleep(3000);
                    thePowerGoes(true);
                });
            }
        });

        t.setPreferredSpeed(30);
        final TimetablePath entry = timetable(rail, t, ninePoints("PN"));

        // ONE TRAIN AT A TIME, as Return Home's plan runs
        rail.setTimetableSequential(true);

        started("a sequential timetable run", () -> rail.executeTimetable());

        assertTrue(until(() -> attempts.get() >= maxAttempts, 20000), "precondition: the leg was not tried "
            + maxAttempts + " times - "
            + attempts.get() + " attempts seen");

        // RUNNING - given its speed, or counted among the trains running - and not merely claiming its route, which
        // `isAlreadyUnderway` counts too
        assertTrue(until(() -> t.getSpeed() > 0 || rail.getActiveLocomotives().containsKey(t), 20000), "a Return Home"
            + " leg whose route"
            + " setting the power cut three times was given up, not run once the power stayed on (RSA62-C3): " + said);

        String stuck = I18n.f("autolayout.errorReturnToHomeEntryStuck", entry.toString());

        assertFalse(said.contains(stuck), "Return Home said the path stayed blocked, for the power's cuts (RSA62-C3)");
    }

    /**
     * The power's state and its cuts are one number, read once: it changes at every cut and every return, and is odd
     * while the power is off.
     *
     * MUTATION: let a second STOP while the power is off move it, or leave it even while off, and this fails.
     */
    @Test
    public void testThePowersEpochIsOddWhileThePowerIsOff() throws Exception
    {
        thePowerGoes(true);
        int on = model.getPowerEpoch();
        assertEquals(on % 2, 0, "the power's epoch is odd while the power is on");

        thePowerGoes(false);
        int off = model.getPowerEpoch();
        assertEquals(off % 2, 1, "the power's epoch is even while the power is off");

        thePowerGoes(false);
        assertEquals(model.getPowerEpoch(), off, "a second STOP while the power is off moved the epoch");

        thePowerGoes(true);
        int back = model.getPowerEpoch();
        assertTrue(back % 2 == 0 && back != on, "the power back on did not move the epoch to a new even number: " + on
            + " then " + back);
    }

    /**
     * A journey dispatched in the instant the power went off (its epoch already odd, the state not yet written) is
     * given back once its route is set, though the power is back by then; forced by setting the epoch alone.
     *
     * MUTATION: ask only whether the power is on now, not whether its epoch moved since dispatch, and this fails.
     */
    @Test
    public void testAJourneyDispatchedAsThePowerWentOffIsGivenBack() throws Exception
    {
        final Locomotive v = train(18);
        final Layout rail = aLineOfSwitches(2101, 271, "PE", v);
        final AtomicInteger epoch = powerEpoch();
        powerBackOn();

        // THE INSTANT A STOP IS TAKEN IN: the epoch odd, the state not yet written
        epoch.incrementAndGet();

        // AND THE GO, while the route is still being set
        final Thread journey = sentAndMeanwhile(rail, v, "PE", epoch::incrementAndGet);

        assertFalse(v.getSpeed() > 0, "a journey dispatched in the instant the power went off was"
            + " given its speed over the route set while it was off (RSA63-C1)");

        assertTrue(until(() -> !journey.isAlive(), 3000) && !rail.getActiveLocomotives().containsKey(v), "a journey"
            + " dispatched in the instant the power went off is still under way (RSA63-C1)");
    }

    /** Every door that sends a train, and the command during which the stop falls. */
    @DataProvider
    public static Object[][] doorsAndStops()
    {
        List<Object[]> rows = new ArrayList<>();

        for (int during : new int[] {1, 2, 4, 7, 8}) rows.add(new Object[] {"a send by hand", during});
        for (String door : Arrays.asList("full autonomy", "the timetable", "Return Home")) rows.add(new Object[] {door, 4});

        return rows.toArray(new Object[0][]);
    }

    /**
     * A stop ends the setting of switches (OB-805): only the command on its way goes out, the track goes back, the signals
     * of occupied platforms are red again, a train under way keeps its route, and the next train sent over the same
     * switches sets every one itself.
     *
     * MUTATION: in `PathLocks`, drop any of the four stop checks after the claim (in `configureEdge`: 4; before a guard: 2;
     * before the delay: 1; the one that gives the route back: 8), or give back `mine.path` instead of the track taken.
     */
    @Test(dataProvider = "doorsAndStops")
    public void testAStopEndsTheSettingOfSwitches(String door, int during) throws Exception
    {
        final StoppedYard yard = new StoppedYard();
        final Layout rail = yard.rail;
        final List<String> order = yard.order(true);
        // A run starts only on a railway at rest
        final boolean byHand = door.equals("a send by hand");

        if (byHand) sendOn(rail, yard.running, "WX", "WY");
        assertTrue(!byHand || until(() -> isUnderWay(rail, yard.running), 5000), "precondition: no train under way");

        yard.listen(during);
        TimetablePath entry = null;

        if (byHand) sendOn(rail, yard.first, "WA", "W1", "W2", "W3", "WE");
        else if (door.equals("full autonomy"))
        {
            yard.first.setPreferredSpeed(30);
            rail.setLocomotivesToRun(Arrays.asList(yard.first));
            rail.runLocomotives();
        }
        else
        {
            yard.first.setPreferredSpeed(30);
            entry = timetable(rail, yard.first, "WA", "W1", "W2", "W3", "WE");
            rail.setTimetableSequential(door.equals("Return Home"));
            started("a timetable run", rail::executeTimetable);
        }

        assertTrue(until(() -> yard.sent.size() >= during, 10000), "precondition: the route's switches were not set");

        final boolean[] tookMore = {false};
        assertTrue(until(() ->
        {
            // The last piece of track, which only a stop during its own switch finds taken
            tookMore[0] |= during < 8 && rail.getEdge("W3", "WE").isLockHeld(null);
            return !rail.runs().isAlreadyUnderway(yard.first) && !rail.isAutoRunning();
        }, 5000), "the stopped train still claims its route");

        // The station's own signals go to red whether or not the route had turned them green
        List<String> expected = new ArrayList<>(order.subList(0, during));
        expected.addAll(Arrays.asList(to(yard.guard, 0), to(yard.secondGuard, 0)));
        if (during > 6) expected.add(to(yard.platform, 0));

        // The give-back's reds are its last commands, sent before the trip reads ended or just after
        until(() -> yard.sent.size() >= expected.size(), 1000);
        assertEquals(new ArrayList<>(yard.sent), expected, "the commands of the route, up to the stop, then its signals back");
        assertFalse(tookMore[0], "track past the stop was taken");

        for (String[] rails : new String[][] {{"WA", "W1"}, {"W1", "W2"}, {"W2", "W3"}, {"W3", "WE"}})
        {
            assertFalse(rail.getEdge(rails[0], rails[1]).isLockHeld(null), rails[0] + " to " + rails[1] + " is still held");
        }
        for (String point : new String[] {"W1", "W2", "W3", "WE"}) assertFalse(rail.getPoint(point).isOccupied(), point);

        assertEquals(rail.getPoint("WA").getCurrentLocomotive(), yard.first, "the train is not standing where it was");
        assertEquals(yard.first.getSpeed(), 0, "the stopped train was given a speed");
        if (entry != null) assertFalse(entry.isExecuted(), "the entry reads as run");

        assertEquals(rail.getActiveLocomotives().containsKey(yard.running), byHand, "the train under way lost its trip");
        assertEquals(rail.getEdge("WX", "WY").isLockHeld(null), byHand, "the train under way lost its route");
        assertEquals(rail.getEdge("WC", "WD").isLockHeld(null), byHand, "the crossing it holds was freed");

        yard.listen(0);
        sendOn(rail, yard.second, "WB", "W1", "W2", "W3", "WE");
        assertTrue(until(() -> yard.second.getSpeed() > 0, 10000), "the next train over the same switches was not sent");
        assertEquals(new ArrayList<>(yard.sent), yard.order(false), "the next train's switches");
    }

    /**
     * A train waiting for another one's switches when the stop falls sets nothing at all, not even its station's own signal,
     * and a load waiting for the railway gets it at once, with the first route given back.
     *
     * MUTATION: in `PathLocks.configureAndLockPath`, drop the stop check before `isPathClear`.
     */
    @Test
    public void testAStopLeavesATrainWaitingForTheSwitchesUntouched() throws Exception
    {
        final StoppedYard yard = new StoppedYard();
        final Layout rail = yard.rail;
        final List<String> said = tapped();

        yard.listen(0);
        final Thread first = sendOn(rail, yard.first, "WA", "W1", "W2", "W3", "WE");
        assertTrue(until(() -> !yard.sent.isEmpty(), 5000), "precondition: the first route was not being set");

        final Thread second = sendOn(rail, yard.second, "WB", "W1", "W2", "W3", "WE");
        assertTrue(until(() -> second.getState() == Thread.State.BLOCKED, 5000), "precondition: the second train did not wait");

        rail.stopEveryTrainWhereItIs();
        final int before = yard.sent.size();

        synchronized (rail)
        {
            assertFalse(rail.runs().isAlreadyUnderway(yard.first), "a load found the route still claimed");
            assertTrue(yard.guard.isRed(), "a load found the station's signal green");
        }

        first.join(5000);
        second.join(5000);

        List<String> after = new ArrayList<>(yard.sent.subList(before, yard.sent.size()));
        after.removeAll(Arrays.asList(to(yard.guard, 0), to(yard.secondGuard, 0)));

        assertTrue(after.isEmpty(), "commands after the stop: " + after);
        assertEquals(rail.getPoint("WB").getCurrentLocomotive(), yard.second, "the waiting train is not where it was");

        for (Locomotive train : new Locomotive[] {yard.first, yard.second})
        {
            assertFalse(isSetGoing(rail, train), train + " was set going after the stop");
            assertEquals(Collections.frequency(said, I18n.f("autolayout.log.notSentAfterTheStop", train.getName())), 1, said.toString());
        }
    }

    /**
     * A stop between a send's first look at the stops and its claim sets nothing either.
     *
     * MUTATION: have `PathLocks.configureAndLockPath` count the stops itself instead of taking the dispatch's count.
     */
    @Test
    public void testAStopJustBeforeTheClaimSetsNoSwitch() throws Exception
    {
        final Locomotive train = train(5);
        final Layout[] of = new Layout[1];
        final Layout rail = aLine(answering(() ->
        {
            if (of[0] != null && calledFrom("executePathInternal")) of[0].stopEveryTrainWhereItIs();
            return false;
        }), 2131, "WLA", "WLB");
        final List<String> sent = commandsInto(new CopyOnWriteArrayList<>(), () -> { });

        aSwitchOnEach(TrackPlan.path(rail, "WLA", "WLB"), 247);
        Layout.PATH_INTEGRITY_VALIDATION = false;
        rail.getPoint("WLA").setLocomotive(train);
        of[0] = rail;

        final Thread journey = sendOn(rail, train, "WLA", "WLB");
        assertTrue(until(() -> !journey.isAlive(), 5000), "the train was sent after the stop");
        assertTrue(rail.runs().stopsOrdered() > 0, "precondition: no stop fell");
        assertTrue(sent.isEmpty(), "commands after the stop: " + sent);
    }

    /**
     * Stop Gracefully does not end the setting of switches: the train makes this trip, its route set in full.
     *
     * MUTATION: in `PathLocks.configureEdge`, ask `owner.gracefulStops` with the stops.
     */
    @Test
    public void testAGracefulStopLetsTheRouteBeSet() throws Exception
    {
        final StoppedYard yard = new StoppedYard();

        commandsInto(yard.sent, () ->
        {
            if (yard.sent.size() == 4) yard.rail.runs().stopGracefully();
        });
        sendOn(yard.rail, yard.first, "WA", "W1", "W2", "W3", "WE");

        assertTrue(until(() -> yard.first.getSpeed() > 0, 10000), "a train whose route was being set was not sent");
        assertEquals(new ArrayList<>(yard.sent), yard.order(true), "the route's commands");
    }

    /**
     * The power going off, as Emergency Stop cuts it, does not end the setting: the rest of the route is still set and
     * the train is not sent.  Adam's choice (D583).
     *
     * MUTATION: in `PathLocks.configureEdge`, end the setting while the power is off as well, and this fails.
     */
    @Test
    public void testPowerOffLetsTheRouteBeSetAndSendsNoTrain() throws Exception
    {
        final StoppedYard yard = new StoppedYard();
        final List<String> expected = yard.order(true);

        // Then the give-back's own reds
        for (MarklinAccessory red : new MarklinAccessory[] {yard.guard, yard.secondGuard, yard.platform}) expected.add(to(red, 0));

        commandsInto(yard.sent, () ->
        {
            if (yard.sent.size() == 4) thePowerGoes(false);
        });

        try
        {
            sendOn(yard.rail, yard.first, "WA", "W1", "W2", "W3", "WE");

            assertTrue(until(() -> yard.sent.size() >= expected.size(), 10000), "the rest of the route was not set: " + yard.sent);
            assertTrue(until(() -> !yard.rail.runs().isAlreadyUnderway(yard.first), 5000), "the train still claims its route");
            assertEquals(new ArrayList<>(yard.sent), expected, "the route's commands");
            assertEquals(yard.first.getSpeed(), 0, "the train was sent with the power off");
        }
        finally
        {
            thePowerGoes(true);
        }
    }

    /**
     * A door that replaces the railway goes on at once when a stop ends the check of a route's switches, its station's
     * signals red by then, and does not wait for the train under way (OB-849).  The station answers nothing.
     *
     * MUTATION: in `RunControl.awaitTheGiveBack`, take out `notifyAll`, or `trip.claimed &&`, and this fails.
     */
    @Test
    public void testADoorGoesOnOnceTheRouteCheckedIsGivenBack() throws Exception
    {
        final StoppedYard yard = new StoppedYard();
        sendOn(yard.rail, yard.running, "WX", "WY");
        assertTrue(until(() -> isUnderWay(yard.rail, yard.running), 5000), "precondition: no train is under way");

        Layout.PATH_INTEGRITY_VALIDATION = true;
        final Thread journey = sendOn(yard.rail, yard.first, "WA", "W1", "W2", "W3", "WE");
        assertTrue(until(() -> Trips.isBeingChecked(journey), 10000), "precondition: the switches are not checked");
        assertFalse(yard.guard.isRed(), "precondition: the station's signal is not green");

        // The check has just looked, so it looks again by itself in a quarter of a second
        synchronized (Accessory.actuationConfirmedMonitor) { Accessory.actuationConfirmedMonitor.notifyAll(); }
        assertTrue(until(() -> Trips.isBeingChecked(journey), 5000), "precondition: the check has ended");

        final long yes = System.currentTimeMillis();
        yard.rail.stopEveryTrainWhereItIs();
        yard.rail.runs().awaitTheGiveBack();
        final long waited = System.currentTimeMillis() - yes;

        assertTrue(yard.guard.isRed() && yard.secondGuard.isRed(), "the door went on with the station's signal green");
        assertFalse(yard.rail.runs().isAlreadyUnderway(yard.first), "the door went on with the route still claimed");
        assertTrue(waited < 150, "the door waited " + waited + " ms");
        assertTrue(yard.rail.getActiveLocomotives().containsKey(yard.running), "the train under way lost its trip");
    }

    @DataProvider
    public Object[][] beforeATurnedDeparture()
    {
        return new Object[][] {{"set"}, {"checked"}};
    }

    /**
     * A train that sets off turned, from the turning copy of its square, is back on the copy it stood on, unturned, when a
     * stop falls while its switch is being set or checked (OB-805).
     *
     * MUTATION: in `PathLocks.configureAndLockPath`, hand `giveBackUnrun` null for `stood`, in either call.
     */
    @Test(dataProvider = "beforeATurnedDeparture")
    public void testAStoppedTrainThatSetsOffTurnedGoesBackToItsOwnCopy(String moment) throws Exception
    {
        final Locomotive train = train(5);
        final Layout rail = whereItSetsOffTurned(train);
        final Point plain = rail.getPoint("YA"), turning = rail.getPoint("YT");

        final boolean forward = train.goingForward(), checked = moment.equals("checked");
        final List<String> onTheTurningCopy = new CopyOnWriteArrayList<>();
        Layout.PATH_INTEGRITY_VALIDATION = checked;
        commandsInto(new CopyOnWriteArrayList<>(), () ->
        {
            if (train.equals(turning.getCurrentLocomotive())) onTheTurningCopy.add(moment);
            if (!checked) rail.stopEveryTrainWhereItIs();
        });

        final Thread journey = sendOn(rail, train, "YT", "YB");
        if (checked)
        {
            assertTrue(until(() -> Trips.isBeingChecked(journey), 5000), "precondition: the switch is not checked");
            rail.stopEveryTrainWhereItIs();
        }

        assertTrue(until(() -> !journey.isAlive(), 5000), "the send did not end");
        assertFalse(onTheTurningCopy.isEmpty(), "precondition: it did not set off from the turning copy");
        assertEquals(plain.getCurrentLocomotive(), train, "the train is not on the copy it stood on");
        assertEquals(turning.getCurrentLocomotive(), null, "the turning copy");
        assertEquals(plain.getArrivedFrom(), "W", "the side it came in by");
        assertEquals(train.goingForward(), forward, "its direction");
    }

    /** The train stands on YA, and leaves for YB, over a switch, from YT, the turning copy of the same square. */
    private static Layout whereItSetsOffTurned(Locomotive train) throws Exception
    {
        final Layout rail = railway(TrackPlan.on(model, 2181).stations("YA", "YT", "YB").line("YT", "YB"));
        final Point plain = rail.getPoint("YA"), turning = rail.getPoint("YT");
        final Point.Allowed any = new Point.Allowed(Collections.emptySet(), false);

        plain.setBlock("Y");
        turning.setBlock("Y");
        turning.setReversing(true);
        plain.setCellsBySide(new JSONObject(), "W", any, new Point.Allowed(Collections.singleton(train), false));
        turning.setCellsBySide(new JSONObject(), "W", any, any);
        aSwitchOnEach(TrackPlan.path(rail, "YT", "YB"), 256);
        plain.setLocomotive(train);
        plain.setArrivedFrom("W");
        return rail;
    }

    /**
     * A train turned and pausing before it sets off keeps its route at a program's stop, and gives it back at once, its
     * exit signal red, when a door replaces the railway (OB-849).
     *
     * MUTATION: in `RunControl.awaitTheGiveBack`, leave out `replaced = true`, or in `Journeys` the return after the pause,
     * and this fails; have the pause end at any stop instead, and its first half does.
     */
    @Test(timeOut = 60000)
    public void testATrainPausingBeforeItSetsOffTurnedGivesItsRouteBackToADoor() throws Exception
    {
        final Locomotive train = train(5);
        final Layout rail = whereItSetsOffTurned(train);
        final MarklinAccessory guard = model.newSignal(291, Accessory.accessoryDecoderType.MM2, false);

        for (String copy : new String[] {"YA", "YT"}) rail.getPoint(copy).setProtectingSignals(Arrays.asList(guard.getName()));
        rail.setMaxDelay(30);
        rail.setMinDelay(30);
        Layout.PATH_INTEGRITY_VALIDATION = false;

        final boolean forward = train.goingForward();
        final Thread journey = sendOn(rail, train, "YT", "YB");
        assertTrue(until(() -> threadsIn("pauseUnlessReplaced").contains(journey), 10000), "precondition: it does not pause");
        assertFalse(train.goingForward() == forward, "precondition: it was not turned");
        assertFalse(guard.isRed(), "precondition: its exit signal is not green");

        rail.stopEveryTrainWhereItIs();
        // An answer of the station wakes the pause
        synchronized (Accessory.actuationConfirmedMonitor) { Accessory.actuationConfirmedMonitor.notifyAll(); }
        journey.join(500);
        assertTrue(journey.isAlive() && rail.runs().isAlreadyUnderway(train), "a stop alone took the route");

        rail.runs().awaitTheGiveBack();
        assertTrue(guard.isRed(), "the door went on with the exit signal green");
        assertFalse(rail.runs().isAlreadyUnderway(train), "the door went on with the route still claimed");
        assertEquals(rail.getPoint("YT").getCurrentLocomotive(), train, "where it stands, facing the way it now drives");

        journey.join(5000);
        assertFalse(journey.isAlive(), "the send did not end");
        assertEquals(train.getSpeed(), 0, "the train was sent");
    }

    /**
     * WA, with two exit guards, and WB, with one, meet at W1 for W2, W3 and WE; a train stands at WQ, whose signal the route
     * turns green; WX to WY is a road of its own, which holds the same crossing as W3 to WE.
     */
    private static final class StoppedYard
    {
        final Locomotive first = train(5), second = train(6), running = train(7);
        final List<String> sent = new CopyOnWriteArrayList<>();
        final Layout rail = railway(TrackPlan.on(model, 2151).stations("WA", "WB", "WQ").plain("W1", "W2", "W3")
            .stations("WE", "WX", "WY").unsensed("WC", "WD").line("WA", "W1", "W2", "W3", "WE").rail("WB", "W1")
            .rail("WX", "WY").rail("WC", "WD"));

        final MarklinAccessory guard = signal(291), secondGuard = signal(292), otherGuard = signal(293), entry = signal(294),
            platform = signal(295);
        final MarklinAccessory outOfA = points(241), released = points(242), thrown = points(243), intoE = points(244),
            outOfB = points(245), runningOver = points(246);

        StoppedYard() throws Exception
        {
            Layout.PATH_INTEGRITY_VALIDATION = false;

            sets("WA", "W1", outOfA, Accessory.accessorySetting.TURN);
            sets("WB", "W1", outOfB, Accessory.accessorySetting.TURN);
            sets("W1", "W2", released, Accessory.accessorySetting.STRAIGHT);
            sets("W1", "W2", thrown, Accessory.accessorySetting.TURN);
            sets("W2", "W3", entry, Accessory.accessorySetting.GREEN);
            sets("W2", "W3", platform, Accessory.accessorySetting.GREEN);
            sets("W3", "WE", intoE, Accessory.accessorySetting.TURN);
            sets("WX", "WY", runningOver, Accessory.accessorySetting.TURN);

            rail.getEdge("W3", "WE").addLockEdge(rail.getEdge("WC", "WD"));
            rail.getEdge("WX", "WY").addLockEdge(rail.getEdge("WC", "WD"));

            rail.getPoint("WA").setProtectingSignals(Arrays.asList(guard.getName(), secondGuard.getName()));
            rail.getPoint("WB").setProtectingSignals(Arrays.asList(otherGuard.getName()));
            rail.getPoint("WQ").setProtectingSignals(Arrays.asList(platform.getName()));
            rail.getPoint("WE").setEntrySignals(Arrays.asList(entry.getName()));

            rail.getPoint("WA").setLocomotive(first);
            rail.getPoint("WB").setLocomotive(second);
            rail.getPoint("WQ").setLocomotive(train(8));
            rail.getPoint("WX").setLocomotive(running);

            for (MarklinAccessory red : new MarklinAccessory[] {guard, secondGuard, entry, platform}) red.setSwitched(true);
            otherGuard.setSwitched(false);
        }

        private static MarklinAccessory signal(int address)
        {
            return model.newSignal(address, Accessory.accessoryDecoderType.MM2, false);
        }

        private static MarklinAccessory points(int address)
        {
            return model.newSwitch(address, Accessory.accessoryDecoderType.MM2, false);
        }

        private void sets(String from, String to, MarklinAccessory what, Accessory.accessorySetting how)
        {
            rail.getEdge(from, to).addConfigCommand(what.getName(), how);
        }

        /** Hears the accessory commands from here on, the trains being stopped during the one counted `during`. */
        void listen(int during)
        {
            sent.clear();
            commandsInto(sent, () ->
            {
                if (sent.size() == during) rail.stopEveryTrainWhereItIs();
            });
        }

        /** What a whole route sets, from WA or from WB. */
        List<String> order(boolean fromA)
        {
            List<String> all = new ArrayList<>(fromA ? Arrays.asList(to(outOfA, 0), to(guard, 1), to(secondGuard, 1))
                : Arrays.asList(to(outOfB, 0), to(otherGuard, 1)));
            all.addAll(Arrays.asList(to(released, 1), to(thrown, 0), to(entry, 1), to(platform, 1), to(intoE, 0)));

            return all;
        }
    }

    /** The accessory's command to this position, as `AccessoryCommands.spelled` has it: 0 turned or red. */
    private static String to(MarklinAccessory accessory, int position)
    {
        return accessory.getUID() + " " + position;
    }

    /** Adds every accessory command sent from here to the end of the claim, doing this as each goes out. */
    private static List<String> commandsInto(List<String> sent, Runnable during)
    {
        model.setSentMessageObserver(m ->
        {
            String command = AccessoryCommands.spelled(m);
            if (command == null) return;

            sent.add(command);
            during.run();
        });

        return sent;
    }

    /** The names of nine points in a line. */
    private static String[] ninePoints(String prefix)
    {
        String[] names = new String[9];
        names[0] = prefix + "A";
        names[8] = prefix + "B";
        for (int i = 1; i < 8; i++) names[i] = prefix + i;

        return names;
    }

    /**
     * A line of eight legs with a switch on each and the train at its start, Path Integrity Validation off: setting the
     * route takes a CONFIGURE_SLEEP for every switch.
     */
    private static Layout aLineOfSwitches(int firstSensor, int firstSwitch, String prefix, Locomotive train) throws Exception
    {
        String[] names = ninePoints(prefix);
        Layout rail = aLine(firstSensor, names);
        aSwitchOnEach(TrackPlan.path(rail, names), firstSwitch);
        rail.getPoint(names[0]).setLocomotive(train);
        Layout.PATH_INTEGRITY_VALIDATION = false;

        return rail;
    }

    /**
     * Sends the train along the line and does this while its route is being set.  Returns the journey's thread once the
     * train has its speed or the journey has ended, as only that thread gives it one (FR-136), or after nine seconds.
     */
    private static Thread sentAndMeanwhile(Layout rail, Locomotive train, String prefix, Components.Action during)
        throws Exception
    {
        Thread journey = sendOn(rail, train, ninePoints(prefix));
        assertTrue(until(() -> rail.runs().isAlreadyUnderway(train), 9000), "precondition: the journey never began");
        during.run();

        until(() -> train.getSpeed() > 0 || !journey.isAlive(), 9000);

        return journey;
    }

    /** A new switch for each edge of the path, at consecutive addresses from `first`, thrown by the edge's commands. */
    private static void aSwitchOnEach(List<Edge> path, int first)
    {
        for (int i = 0; i < path.size(); i++)
        {
            MarklinAccessory turnout =
                model.newSwitch(first + i, Accessory.accessoryDecoderType.MM2, false);

            path.get(i).addConfigCommand(turnout.getName(), Accessory.accessorySetting.TURN);
        }
    }

    /**
     * A sensor another train's journey has passed is free again for other routes once the rail to it is given back
     * (Adam: *"that is OK as long as non-atomic rules are respected (it should be allowed once unlocked)"*).  See
     * `testASensorIsHeldUntilTheRailToItIsGivenBack`.
     *
     * MUTATION: let a journey count a sensor it has passed as one it still waits on, and this fails.
     */
    @Test
    public void testASensorAJourneyHasPassedIsFreeAgain() throws Exception
    {
        aSensorPassed(false);
    }

    /**
     * With atomic routes that is at the arrival, though its tail has long cleared the rail.
     *
     * MUTATION: ask `trip.cleared` in `RunControl.whoseJourneyAwaits`, and this fails.
     */
    @Test
    public void testAnAtomicJourneyKeepsASensorItHasPassed() throws Exception
    {
        aSensorPassed(true);
    }

    private static void aSensorPassed(boolean atomic) throws Exception
    {
        final Locomotive x = train(11);
        final Locomotive y = train(12);

        // X runs PXA -> PXM -> PXN -> PXB, past PXM on the shared sensor s[1]; Y's road ends at PYP, a different place
        // on the same sensor

        // The test reports the sensors itself: a simulation's own pulses would clear them under it (OB-554)

        final Layout rail = twoRoadsToOneSensor(1891, atomic, x, y);

        final List<Edge> toTheSharedSensor = TrackPlan.path(rail, "PYA", "PYP");

        sendOn(rail, x, "PXA", "PXM", "PXN", "PXB");

        assertTrue(until(() -> isUnderWay(rail, x), 10000),
            "precondition: the first train was not sent");

        assertFalse(rail.isPathClear(toTheSharedSensor, y, false), "precondition: the sensor ahead of the first"
            + " train is not refused to the second, so this claim cannot tell");

        // ITS HEAD PASSES THE SHARED SENSOR
        sensor(rail, "PXM", true);

        assertTrue(until(() -> hasReached(rail, x, "PXM"), 5000),
            "precondition: the first train's journey did not record passing the shared sensor");

        sensor(rail, "PXM", false);

        // The journey is waiting on the next sensor (OB-554): one already on when its wait begins proves nothing
        // of where the head is, so a train sent before then gives no rail back
        final Map<?, ?> pending = (Map<?, ?>) Reflect.get(Layout.class, rail, "locomotivePendingS88");

        assertTrue(until(() -> rail.getPoint("PXN").getS88().equals(pending.get(x)), 5000), "precondition: the first train's"
            + " journey is not waiting on the next sensor");

        // AND ONE SENSOR ON, where the rail to the shared sensor is given back
        sensor(rail, "PXN", true);

        assertTrue(until(() -> atomic ? Trips.cleared(rail, x).contains(rail.getEdge("PXA", "PXM"))
            : !rail.getEdge("PXA", "PXM").isRunOver(x), 5000), "precondition: the rail to the"
            + " shared sensor was not given back one sensor on");

        sensor(rail, "PXN", false);

        if (atomic)
        {
            assertFalse(rail.isPathClear(toTheSharedSensor, y, false), "its route still held, its sensor is free");

            sensor(rail, "PXB", true);
        }

        // THE RELEASE RECORDED a moment after the rail reads free: until then the sensor is refused, the safe way
        until(() -> rail.isPathClear(toTheSharedSensor, y, false), 5000);

        assertTrue(rail.isPathClear(toTheSharedSensor, y, false), "a sensor the first train has already passed is"
            + " still refused to another route, though its journey waits on it no more: " + Layout.getLastError());
    }

    /**
     * X stands at PXA, whose road runs PXA -> PXM -> PXN -> PXB, and Y at PYA, whose road ends at PYP, a second place on
     * PXM's sensor.
     */
    private static Layout twoRoadsToOneSensor(int firstSensor, boolean atomic, Locomotive x, Locomotive y) throws Exception
    {
        Layout rail = railway(TrackPlan.on(model, firstSensor).stations("PXA").plain("PXM", "PXN").stations("PXB", "PYA")
            .onTheSensorOf("PXM", true, "PYP").line("PXA", "PXM", "PXN", "PXB").line("PYA", "PYP"));
        rail.setAtomicRoutes(atomic);
        rail.getPoint("PXA").setLocomotive(x);
        rail.getPoint("PYA").setLocomotive(y);

        return rail;
    }

    /**
     * The sensor rule sees a train handing over from claim to journey: the rule must read the claims first and the
     * journeys second, or a check straddling the hand-over would see the train in neither.  Held exactly: X at the
     * first statement of its hand-over.
     *
     * MUTATION: read the journeys before the claims again, and this fails.  Or: in `Journeys.executePathInternal`, fill
     * `mine.milestones` after `activeLocomotives.put`.
     */
    @Test
    public void testTheSensorRuleSeesATrainHandingOver() throws Exception
    {
        Object answer = acrossAHandOver(1901, "whoseJourneyAwaits", (rail, x, y) ->
            rail.isPathClear(TrackPlan.path(rail, "PYA", "PYP"), y, false));

        assertEquals(answer, Boolean.FALSE, "a route to the other place on a sensor is admitted by a check made across"
            + " the first train's hand-over from claim to journey (RSA3-C1): " + Layout.getLastError());
    }

    /**
     * A train handing over from claim to journey is under way throughout: asked across the hand-over, it is still one a
     * second dispatch must refuse.
     *
     * MUTATION: ask the journeys before the claims again, and this fails.
     */
    @Test
    public void testATrainHandingOverIsStillUnderWay() throws Exception
    {
        Object answer = acrossAHandOver(1911, "isAlreadyUnderway", (rail, x, y) -> rail.runs().isAlreadyUnderway(x));

        assertEquals(answer, Boolean.TRUE, "a train handing over from claim to journey reads as not under way, so a"
            + " second dispatch of it would be let through (RSA3-C1)");
    }

    /**
     * A train handing over from claim to journey is counted, for the cap on trains out.
     *
     * MUTATION: count the journeys before the claims again, and this fails.
     */
    @Test
    public void testATrainHandingOverIsCounted() throws Exception
    {
        Object answer = acrossAHandOver(1921, "trainsUnderway",
            (rail, x, y) -> Reflect.call(RunControl.class, rail.runs(), "trainsUnderway"));

        assertEquals(answer, 1, "a train handing over from claim to journey is not counted among the trains out"
            + " (RSA3-C1)");
    }

    /**
     * A route may not wait on a sensor another train is still CLAIMING a route to: the claim half of the sensor rule.
     * A simulation's claim has no length, so it is held at its end: the first train locked, not yet a journey.
     *
     * MUTATION: leave the claims out of the sensor rule, and this fails.
     */
    @Test
    public void testARouteMayNotWaitOnASensorAClaimAwaits() throws Exception
    {
        Object answer = acrossAHandOver(1931, null, (rail, x, y) ->
            rail.isPathClear(TrackPlan.path(rail, "PYA", "PYP"), y, false));

        assertEquals(answer, Boolean.FALSE, "a route to the other place on a sensor is admitted while the first train is"
            + " still claiming its route there (RSA3-C2): " + Layout.getLastError());
    }

    /** A question asked of a railway while one train is held at its hand-over from claim to journey. */
    private interface AskedAcross
    {
        Object ask(Layout rail, Locomotive x, Locomotive y) throws Exception;
    }

    /**
     * X claims PXA -> PXM and is held at the first statement of its hand-over; Y stands at PYA, whose road ends at PYP,
     * a second place on PXM's sensor.  The question is asked on this thread, and where a method is named the hand-over
     * is let run the moment that method has read the claims or the journeys.
     *
     * @return the answer
     */
    private static Object acrossAHandOver(int firstSensor, String inside, AskedAcross question) throws Exception
    {
        final Locomotive x = train(13);
        final Locomotive y = train(14);

        final HandOver held = new HandOver(x, inside);

        final Layout rail = railway(TrackPlan.on(model, firstSensor).stations("PXA", "PXM", "PYA")
            .onTheSensorOf("PXM", true, "PYP").line("PXA", "PXM").line("PYA", "PYP"));

        held.watch(rail);

        rail.getPoint("PXA").setLocomotive(x);
        rail.getPoint("PYA").setLocomotive(y);

        final Thread sent = sendOn(rail, x, "PXA", "PXM");

        held.awaitTheHandOver(sent);

        Object answer = held.asked(() -> question.ask(rail, x, y));

        held.finish();

        return answer;
    }

    /**
     * A railway's journeys, whose monitor is held so that one train's hand-over from claim to journey waits at its first
     * statement.  The first read inside the method named, of them or of the claims, answers as before the hand-over, which
     * finishes before the reader goes on: one that asks for the claim only then finds the train in neither.
     */
    private static final class HandOver extends ConcurrentHashMap<Locomotive, List<Edge>>
    {
        private static final long serialVersionUID = 1L;

        final Locomotive holding;
        final String inside;

        Layout rail;
        volatile Thread checker;
        volatile boolean fired;
        volatile boolean claimedAtThePut;
        volatile boolean milestonesAtThePut;

        final CountDownLatch letGo = aHold();

        HandOver(Locomotive holding, String inside)
        {
            this.holding = holding;
            this.inside = inside;
        }

        void watch(Layout railway) throws Exception
        {
            this.rail = railway;

            Reflect.set(Layout.class, railway, "activeLocomotives", this);
            Reflect.set(Layout.class, railway, "trips", new ConcurrentHashMap<Locomotive, Object>(Trips.all(railway))
            {
                private static final long serialVersionUID = 1L;

                @Override
                public Object get(Object key)
                {
                    Object trip = super.get(key);
                    wasRead();

                    return trip;
                }

                @Override
                public void forEach(BiConsumer<? super Locomotive, ? super Object> action)
                {
                    super.forEach(action);
                    wasRead();
                }
            });
            holdTheMonitorOf(this, letGo, 30, "hand-over-held", "precondition: the journeys' monitor was not taken");
        }

        void awaitTheHandOver(Thread sent)
        {
            assertTrue(until(() -> sent.getState() == Thread.State.BLOCKED && Trips.isClaimed(rail, holding)
                && "executePathInternal".equals(sent.getStackTrace()[0].getMethodName()), 10000), "precondition: the train"
                + " never reached its hand-over from claim to journey");
        }

        /** The question's answer, asked on this thread; fails when the method named read neither claims nor journeys. */
        <T> T asked(Callable<T> question) throws Exception
        {
            checker = Thread.currentThread();

            try
            {
                T answer = question.call();
                assertTrue(inside == null || fired, "precondition: " + inside + " read neither claims nor journeys, so no race"
                    + " was run");

                return answer;
            }
            finally
            {
                checker = null;
            }
        }

        /** Lets the hand-over finish, which must have written the journey while the claim still stood, its milestones first. */
        void finish()
        {
            letGo.countDown();

            assertTrue(until(() -> !Trips.isClaimed(rail, holding), 10000), "the hand-over never finished");
            assertTrue(claimedAtThePut, "the claim was dropped before the journey was written, so a reader between the two"
                + " finds the train in neither");
            assertTrue(milestonesAtThePut, "the journey was written before its milestones, so a reader between the two finds"
                + " a train under way that has reached nothing, not even its start");
        }

        @Override
        public List<Edge> put(Locomotive key, List<Edge> value)
        {
            if (key == holding)
            {
                claimedAtThePut = Trips.isClaimed(rail, key);
                milestonesAtThePut = rail.getReachedMilestones(key) != null;
            }

            return super.put(key, value);
        }

        /** Lets the hand-over finish if the read just made is the one it waits for. */
        private void wasRead()
        {
            if (inside != null && !fired && Thread.currentThread() == checker && calledFrom(inside))
            {
                fired = true;

                finish();
            }
        }

        /** The journeys as they are now. */
        private ConcurrentHashMap<Locomotive, List<Edge>> asRead()
        {
            ConcurrentHashMap<Locomotive, List<Edge>> read = new ConcurrentHashMap<>();

            super.forEach(read::put);
            wasRead();

            return read;
        }

        @Override
        public boolean containsKey(Object key)
        {
            return asRead().containsKey(key);
        }

        /** A copy made by a map's constructor asks the size first, and reads no entry of an empty map. */
        @Override
        public int size()
        {
            return asRead().size();
        }

        /** Counts for the train held, and no other. */
        @Override
        public List<Edge> get(Object key)
        {
            return key == holding ? asRead().get(key) : super.get(key);
        }

        @Override
        public Set<Map.Entry<Locomotive, List<Edge>>> entrySet()
        {
            return asRead().entrySet();
        }

        @Override
        public ConcurrentHashMap.KeySetView<Locomotive, List<Edge>> keySet()
        {
            return asRead().keySet();
        }
    }

    private static boolean calledFrom(String method)
    {
        for (StackTraceElement frame : Thread.currentThread().getStackTrace())
        {
            if (method.equals(frame.getMethodName())) return true;
        }

        return false;
    }

    /** Holds the monitor on a thread of its own, from now until `release` or the seconds pass. */
    private static void holdTheMonitorOf(Object monitor, CountDownLatch release, int seconds, String name, String otherwise)
        throws Exception
    {
        CountDownLatch held = new CountDownLatch(1);

        started(name, () ->
        {
            synchronized (monitor)
            {
                held.countDown();
                Settle.await(release, seconds, TimeUnit.SECONDS);
            }
        });

        assertTrue(held.await(5, TimeUnit.SECONDS), otherwise);
    }

    /**
     * A sensor is held for the train whose route runs to it until the rail to it is given back, not just until its
     * head has reached it (Adam: *"it should be allowed once unlocked"*): a gap between two axles reads clear.
     *
     * MUTATION: free the sensor when the head reaches it, and this fails.
     */
    @Test
    public void testASensorIsHeldUntilTheRailToItIsGivenBack() throws Exception
    {
        final Locomotive x = train(15);
        final Locomotive y = train(16);

        // As above (OB-554)

        // X runs PXA -> PXM -> PXN -> PXB; PYP, where Y's road ends, is a second place on PXM's sensor
        final Layout rail = twoRoadsToOneSensor(1941, false, x, y);

        final List<Edge> toTheSharedSensor = TrackPlan.path(rail, "PYA", "PYP");
        final Edge railToIt = rail.getEdge("PXA", "PXM");

        sendOn(rail, x, "PXA", "PXM", "PXN", "PXB");

        assertTrue(until(() -> isUnderWay(rail, x), 10000),
            "precondition: the first train was not sent");

        // ITS HEAD REACHES THE SHARED SENSOR, and a gap between two axles reads clear
        sensor(rail, "PXM", true);

        assertTrue(until(() -> hasReached(rail, x, "PXM"), 5000),
            "precondition: the first train's journey did not record reaching the shared sensor");

        sensor(rail, "PXM", false);

        assertTrue(railToIt.isRunOver(x), "precondition: the rail to the shared sensor was given back at the head, so"
            + " the claim below cannot tell");

        assertFalse(rail.isPathClear(toTheSharedSensor, y, false), "a sensor whose rail is still held for the first"
            + " train is admitted to a second the moment it reads clear (RSA3-C3) - Adam: \"it should be allowed once"
            + " unlocked\"");
    }

    /**
     * The Yes takes no lock an arriving journey holds: on the event thread it may not wait for another train to finish
     * throwing its switches, nor on the lock the running trains share.
     *
     * MUTATION: take the journeys' lock in the Yes again, and this fails.
     */
    @Test
    public void testTheYesWaitsForNoLockAnArrivalHolds() throws Exception
    {
        final Layout rail = new Layout(model);
        holdTheMonitorOf(rail.getActiveLocomotives(), aHold(), 20, "an arrival holding the journeys' lock",
            "precondition: the journeys' lock was not taken");

        final int before = rail.runs().stopsOrdered();

        Thread yes = started("the Yes", () -> rail.stopEveryTrainWhereItIs());

        yes.join(3000);

        assertFalse(yes.isAlive(), "the Yes waited for the lock an arrival holds - on the event thread, the window is"
            + " frozen and every train runs on for as long as another train throws its switches (RSA3-C4)");

        assertEquals(rail.runs().stopsOrdered(), before + 1, "the Yes did not count its stop");
    }

    /**
     * A timetable the stop count refuses at its start leaves nothing running: it sets `running` before it asks the
     * count, so a Yes between the two is seen either way, and clears it where the count has moved.
     *
     * MUTATION: return without clearing it, and this fails.
     */
    @Test
    public void testATimetableTheCountRefusesLeavesNothingRunning() throws Exception
    {
        final Locomotive t = train(17);

        final Layout rail = aLine(1961, "TA", "TB");

        rail.getPoint("TA").setLocomotive(t);

        timetable(rail, t, "TA", "TB");

        // CHOSEN, THEN THE YES, THEN THE START
        final int chosen = rail.runs().stopsOrdered();

        rail.stopEveryTrainWhereItIs();

        assertTrue(rail.executeTimetable(chosen, 0), "precondition: the refused start did not answer as having"
            + " started nothing");

        assertFalse(rail.isAutoRunning(), "a timetable the stop count refused left the railway running (RSA3-C4)");
        assertFalse(rail.isRunning(), "a timetable the stop count refused left the railway busy (RSA3-C4)");
    }

    /**
     * A timetable entry is running until it has left: after a stop, as it finishes, the railway is not yet idle, so no
     * door can start the next run while it is still there.
     *
     * MUTATION: count an entry not at all, and this fails.
     */
    @Test
    public void testAnEntryIsRunningUntilItHasLeft() throws Exception
    {
        final Locomotive t = train(17);
        final Locomotive w = train(18);

        final String finished = I18n.t("autolayout.infoTimetablePathFinished");

        final CountDownLatch atItsEnd = new CountDownLatch(1);
        final CountDownLatch release = aHold();
        tap(new Handler()
        {
            @Override
            public void publish(LogRecord record)
            {
                if (record == null || record.getMessage() == null || !record.getMessage().contains(finished)) return;

                atItsEnd.countDown();

                Settle.await(release, 10, TimeUnit.SECONDS);
            }

            @Override
            public void flush() { }

            @Override
            public void close() { }
        });

        t.setPreferredSpeed(30);

        final Layout rail = aTimetableWhoseEntryIsRefused(1971, t, w);
        started("a timetable run", rail::executeTimetable);

        Thread.sleep(600);

        rail.stopEveryTrainWhereItIs();

        assertTrue(atItsEnd.await(5, TimeUnit.SECONDS), "precondition: the entry did not reach its end after the Yes");

        assertTrue(rail.isRunning(), "a timetable entry still there after the Yes is not counted as running, so the"
            + " next run could begin while it is (RSA3-C5)");
    }

    /** One entry, TA to TB, which refuses as TB holds another train; three seconds between its tries. */
    private static Layout aTimetableWhoseEntryIsRefused(int firstSensor, Locomotive train, Locomotive inTheWay) throws Exception
    {
        Layout rail = aLine(firstSensor, "TA", "TB");
        // the most first, as the least may not exceed it
        rail.setMaxDelay(3);
        rail.setMinDelay(3);
        rail.getPoint("TA").setLocomotive(train);
        rail.getPoint("TB").setLocomotive(inTheWay);
        timetable(rail, train, "TA", "TB");

        return rail;
    }

    /**
     * A timetable entry the Yes found refusing leaves with its run rather than waking into the next one: an entry is
     * counted while it lives, and a stop wakes it to leave.
     *
     * MUTATION: let a stop not wake a pausing entry, and the call returns late; with the entry not counted either, it
     * wakes into the next run and stops it.
     */
    @Test
    public void testAnEntryTheYesFoundRefusingLeavesWithItsRun() throws Exception
    {
        final Locomotive t = train(17);
        final Locomotive w = train(18);

        final List<String> said = tapped();

        t.setPreferredSpeed(30);

        Layout.TIMETABLE_STUCK_MS = 4000;

        final Layout rail = aTimetableWhoseEntryIsRefused(1951, t, w);

        final Thread executor = started("a timetable run", () -> rail.executeTimetable());

        assertTrue(until(() -> !threadsIn("pauseUnlessStopped").isEmpty(), 5000), "precondition: no entry is pausing");

        assertTrue(rail.isAutoRunning(), "precondition: the timetable is not running");

        final List<Thread> pausing = threadsIn("pauseUnlessStopped");

        // THE YES
        final long yes = System.currentTimeMillis();

        rail.stopEveryTrainWhereItIs();

        executor.join(5000);

        assertFalse(executor.isAlive(), "precondition: the timetable's call did not return after the Yes");

        assertTrue(System.currentTimeMillis() - yes < 2000, "the timetable's call returned "
            + (System.currentTimeMillis() - yes) + " ms after the Yes: its refusing entry was not woken to leave with"
            + " it, and waited out its pause (RSA3-C5)");

        said.clear();

        // THE NEXT RUN
        rail.setLocomotivesToRun(new ArrayList<Locomotive>());
        rail.runLocomotives();

        // The entry that was pausing has left, or has gone on into this run and stopped it
        until(() -> pausing.stream().noneMatch(Thread::isAlive), 10000);

        assertTrue(rail.isAutoRunning(), "the next run was stopped by an entry of the run the Yes ended (RSA3-C5):"
            + " " + said);

        synchronized (said)
        {
            for (String line : said)
            {
                assertFalse(line.contains(t.getName()), "an entry of the run the Yes ended went on after it: " + line);
            }
        }
    }

    /**
     * The route guard's list of switches in use sees a train handing over from claim to journey: a train in neither
     * map had its route's switches missing.
     *
     * MUTATION: read the journeys before the claims in `getActiveAccs`, and this fails.
     */
    @Test
    public void testTheRouteGuardSeesATrainHandingOver() throws Exception
    {
        final Locomotive x = train(19);

        final HandOver held = new HandOver(x, "getActiveAccs");

        final Layout rail = aLine(1981, "GXA", "GXB");

        final MarklinAccessory onThePath = model.newSwitch(297,
            Accessory.accessoryDecoderType.MM2, false);

        onThePath.setSwitched(false);

        // THE CENTRAL STATION'S ECHO, which a simulated station does not send: confirmed at TURN, so the claim's
        // actuation check passes at once, as on a railway that answers
        Reflect.set(Accessory.class, onThePath, "actuationConfirmed", true);
        Reflect.set(Accessory.class, onThePath, "stateAtLastActuation", true);

        rail.getEdge("GXA", "GXB").addConfigCommand(onThePath.getName(), Accessory.accessorySetting.TURN);

        held.watch(rail);

        rail.getPoint("GXA").setLocomotive(x);

        final Thread sent = sendOn(rail, x, "GXA", "GXB");

        held.awaitTheHandOver(sent);

        Set<Accessory> active = held.asked(rail::getActiveAccs);

        assertTrue(active.contains(onThePath), "the switch on a route handing over from claim to journey is missing"
            + " from the route guard's list, so a route set by a sensor may throw it (RSA4-C3): " + active);
    }

    /**
     * The tail rule sees a train handing over from claim to journey: the track behind its start, which its body lies
     * across, stays refused to a second train's route throughout.  The walk must not find the train in neither map and
     * anchor its tail at whichever reserved Point comes first.
     *
     * MUTATION: read the journeys before the claims for the path a train holds, and this fails.
     */
    @Test
    public void testTheTailRuleSeesATrainHandingOver() throws Exception
    {
        Object answer = acrossATailedHandOver(1991, "walkStandingTrains", (rail, x, y, start) ->
            rail.isPathClear(TrackPlan.path(rail, "PU", "PV", "PW"), y, false));

        assertEquals(answer, Boolean.FALSE, "a route over the track a train handing over from claim to journey lies"
            + " across is admitted (RSA4-C3)");
    }

    /**
     * Where a train handing over from claim to journey is, for the tail overlay, is its start.
     *
     * MUTATION: read the journeys before the claims for the path a train holds, and this fails.
     */
    @Test
    public void testWhereATrainHandingOverIsIsItsStart() throws Exception
    {
        final String[] start = new String[1];

        Object answer = acrossATailedHandOver(2001, "whereTheTrainIs", (rail, x, y, from) ->
        {
            start[0] = from;

            Point at = rail.standingTrains().whereTheTrainIs(x);

            return at == null ? null : at.getName();
        });

        assertEquals(answer, start[0], "a train handing over from claim to journey is placed somewhere other than its"
            + " start (RSA4-C3)");
    }

    /** A question asked across a hand-over, of a railway where the train's tail lies behind its start. */
    private interface AskedAcrossATail
    {
        Object ask(Layout rail, Locomotive x, Locomotive y, String start) throws Exception;
    }

    /**
     * PV - PW - start - PXM - PXN in a line, every rail 100 long; X, 150 long, stands at the start come in from the
     * west, its tail over PW -> start and PV -> PW; Y stands at PU.  X is sent start -> PXM -> PXN and held at its
     * hand-over; the hand-over runs on when the named method has read either.  The start is not the first of X's
     * reserved Points in the map.
     */
    private static Object acrossATailedHandOver(int firstSensor, String inside, AskedAcrossATail question) throws Exception
    {
        final String start = aStartNotFirstInTheMap();

        final Locomotive x = train(20);
        final Locomotive y = train(21);

        final HandOver held = new HandOver(x, inside);

        x.setTrainLength(150);
        y.setTrainLength(0);

        final Layout rail = railway(TrackPlan.on(model, firstSensor).stations("PV", "PW", start).plain("PXM")
            .stations("PXN", "PU").line("PV", "PW", start, "PXM", "PXN").line("PU", "PV"));

        for (Edge e : rail.getEdges()) e.setLength(100);

        rail.getEdge("PW", start).setEntrySide("W");

        rail.getPoint(start).setLocomotive(x);
        rail.getPoint(start).setArrivedFrom("W");
        rail.getPoint("PU").setLocomotive(y);

        assertFalse(rail.isPathClear(TrackPlan.path(rail, "PU", "PV", "PW"), y, false),
            "precondition: at rest, the track X's body lies across is not refused, so the claim cannot tell");

        held.watch(rail);

        final Thread sent = sendOn(rail, x, start, "PXM", "PXN");

        held.awaitTheHandOver(sent);

        return held.asked(() -> question.ask(rail, x, y, start));
    }

    /** A name for the start with which the map of the tailed line's points puts one of those ahead before it. */
    private static String aStartNotFirstInTheMap()
    {
        for (String candidate : new String[] {"PXA", "QXA", "RXA", "SXA", "KXA", "LXA", "MXA", "NXA", "OXA", "WXA"})
        {
            List<String> order = new ArrayList<>(new HashSet<>(Arrays.asList("PV", "PW", candidate, "PXM", "PXN", "PU")));

            if (order.indexOf(candidate) > Math.min(order.indexOf("PXM"), order.indexOf("PXN"))) return candidate;
        }

        throw new AssertionError("precondition: no start name puts another reserved Point first");
    }

    /**
     * A timetable's own loop is running until it has stopped dispatching, and a stop wakes its pause: after a stop the
     * railway reads busy while the loop is inside the timetable, so no door starts a run it could join.
     *
     * MUTATION: count the loop not at all, or pause it in a sleep no stop wakes, and this fails.
     */
    @Test
    public void testATimetablesLoopIsRunningUntilItHasStopped() throws Exception
    {
        final Locomotive t = train(22);
        final Locomotive u = train(23);

        final CountDownLatch release = aHold();

        t.setPreferredSpeed(30);
        u.setPreferredSpeed(30);

        final Layout rail = railway(TrackPlan.on(model, 2011).stations("TA", "TB", "TC", "TD").line("TA", "TB")
            .line("TC", "TD"));
        rail.setMaxDelay(3);
        rail.setMinDelay(3);

        rail.getPoint("TA").setLocomotive(t);
        rail.getPoint("TC").setLocomotive(u);

        List<TimetablePath> table = Arrays.asList(new TimetablePath(t, TrackPlan.path(rail, "TA", "TB"), 0),
            new TimetablePath(u, TrackPlan.path(rail, "TC", "TD"), 0));
        // the second entry five seconds after the first sets off (the field is milliseconds)
        table.get(1).setSecondsToNext(5000);

        rail.setTimetable(table);

        final Thread executor = started("a timetable run", () -> rail.executeTimetable());

        // THE FIRST ENTRY RUNS AND ARRIVES, its sensor left occupied: the train stands there
        assertTrue(until(() -> rail.getActiveLocomotives().containsKey(t), 10000), "precondition: the first entry"
            + " was not sent");

        sensor(rail, "TB", true);

        assertTrue(until(() -> !rail.getActiveLocomotives().containsKey(t), 10000), "precondition: the first entry"
            + " did not arrive");

        Thread.sleep(500);

        assertTrue(executor.isAlive(), "precondition: the timetable's call returned before its second entry");

        // THE PAUSE'S MONITOR TAKEN, so the stop below clears `running` and the loop cannot yet leave
        holdTheMonitorOf(Reflect.get(Layout.class, rail, "entryPause"), release, 20, "holding the pause",
            "precondition: the pause's monitor was not taken");

        // A STOP, with nothing moving
        started("a graceful stop", rail::stopLocomotives);

        assertTrue(until(() -> !rail.isAutoRunning(), 5000), "precondition: the stop did not clear running");

        assertTrue(rail.isRunning(), "a timetable's loop still inside the timetable after a stop is not counted as"
            + " running, so Start can come back and begin a run the loop then joins (RSA4-C1)");

        // AND LET GO: the loop, woken by the stop, leaves at once
        final long letGo = System.currentTimeMillis();

        release.countDown();

        executor.join(5000);

        assertFalse(executor.isAlive(), "the timetable's call never returned after the stop");

        assertTrue(System.currentTimeMillis() - letGo < 1500, "the timetable's loop waited out its pause after the stop"
            + " rather than being woken by it (RSA4-C1): " + (System.currentTimeMillis() - letGo) + " ms");

        assertFalse(rail.getActiveLocomotives().containsKey(u), "the second entry was sent after the stop");
    }

    /**
     * The Yes and a timetable's start cannot straddle each other: a Yes that has cleared `running` and not yet counted
     * holds back a timetable starting, which then reads the new count and starts nothing.
     *
     * MUTATION: let the timetable set `running` and read the count with nothing held, and this fails.
     */
    @Test
    public void testTheYesAndATimetablesStartCannotStraddle() throws Exception
    {
        final Locomotive t = train(22);

        final CountDownLatch release = aHold();

        t.setPreferredSpeed(30);

        Layout.TIMETABLE_STUCK_MS = 3000;

        final Layout rail = aLine(2021, "TA", "TB");

        rail.getPoint("TA").setLocomotive(t);

        timetable(rail, t, "TA", "TB");

        // CHOSEN BEFORE THE YES
        final int chosen = rail.runs().stopsOrdered();

        holdTheMonitorOf(Reflect.get(Layout.class, rail, "entryPause"), release, 20, "holding the pause",
            "precondition: the pause's monitor was not taken");

        // THE YES: `running` cleared, then held before it counts
        final Thread yes = started("the Yes", () -> rail.stopEveryTrainWhereItIs());

        assertTrue(until(() -> yes.getState() == Thread.State.BLOCKED, 5000), "precondition: the Yes did not"
            + " block between clearing running and counting");

        assertEquals(rail.runs().stopsOrdered(), chosen, "precondition: the Yes counted before it was held");

        // THE START, meanwhile
        final Thread starting = started("a timetable start", () -> rail.executeTimetable(chosen, 0));

        Thread.sleep(500);

        // AND THE YES LET GO
        release.countDown();

        yes.join(5000);
        starting.join(8000);

        assertFalse(rail.isAutoRunning(), "a timetable started while the Yes was between clearing running and"
            + " counting is running after the Yes - its entry refused on the count until the stuck limit (RSA4-C2)");

        assertFalse(starting.isAlive(), "the timetable's call did not return: its run started after the Yes"
            + " (RSA4-C2)");
    }

    /**
     * A running train is not held up by another that has arrived while a third is given its route: at its last sensors it
     * slows down and stops as it does alone, while that route is still being set (OB-778).
     *
     * MUTATION: in `Journeys.executePathInternal`, the arrival's `synchronized (owner)` inside a
     * `synchronized (owner.activeLocomotives)`.
     */
    @Test
    public void testATrainStopsInTimeWhileAnotherArrivesAndAThirdIsGivenItsRoute() throws Exception
    {
        final Locomotive arriving = train(13), running = train(14), third = train(15);

        // Setting it takes 150 ms an edge, 6 s: ten times what the running train needs for its two sensors
        final String[] longWay = new String[41];
        for (int i = 0; i < longWay.length; i++) longWay[i] = "OC" + i;

        final Layout rail = railway(TrackPlan.on(model, 2101).stations("OA", "OB", "OR", "OT", "OC0", "OC40").plain("OS")
            .unsensed(Arrays.copyOfRange(longWay, 1, 40)).line("OA", "OB").line("OR", "OS", "OT").line(longWay));
        rail.setAtomicRoutes(false);
        rail.getPoint("OA").setLocomotive(arriving);
        rail.getPoint("OR").setLocomotive(running);
        rail.getPoint("OC0").setLocomotive(third);

        sendOn(rail, running, "OR", "OS", "OT");
        assertTrue(until(() -> isUnderWay(rail, running), 10000), "precondition: the running train was not sent");

        final Thread arrival = sendOn(rail, arriving, "OA", "OB");
        assertTrue(until(() -> isUnderWay(rail, arriving), 10000), "precondition: the arriving train was not sent");

        sendOn(rail, third, longWay);
        assertTrue(until(() -> Trips.isClaimed(rail, third), 10000), "precondition: the third train claimed no route");

        sensor(rail, "OB", true);
        assertTrue(until(() -> arriving.getSpeed() == 0 && arrival.getState() == Thread.State.BLOCKED, 5000),
            "precondition: the arrived train does not wait for the third's route to be set");

        for (boolean last : new boolean[] {false, true})
        {
            final int speed = last ? 0 : 15;

            sensor(rail, last ? "OT" : "OS", true);
            until(() -> running.getSpeed() == speed || !Trips.isClaimed(rail, third), 20000);
            assertTrue(running.getSpeed() == speed && Trips.isClaimed(rail, third), "the train did not "
                + (last ? "stop at" : "slow down for") + " its station until the third's route was set: its speed is "
                + running.getSpeed());
        }
    }

    /** What the log says once of a run ended by a sensor tripped with the power off (FR-373). */
    private static final String STOPPING = "autolayout.infoStoppingSensorPowerOff";

    /** Has the model take in this frame of the power, and waits until it reads so. */
    private static void thePowerIsHeardGoing(boolean on)
    {
        model.receiveMessage(on ? Packets.powerGo() : Packets.powerStop());
        assertTrue(until(() -> model.getPowerState() == on, 5000), "precondition: the power's frame was not taken in");
    }

    /** A line of points loaded into the model, as a setup is, with the train at its start. */
    private static Layout aLoadedLine(int first, Locomotive train, String... names) throws Exception
    {
        return loaded(aLine(first, names), train, names[0]);
    }

    private static Layout loaded(Layout rail, Locomotive train, String at) throws Exception
    {
        Reflect.set(MarklinControlStation.class, model, "autoLayout", rail);
        train.setPreferredSpeed(30);
        rail.getPoint(at).setLocomotive(train);

        return rail;
    }

    /** Starts full autonomy, a timetable or Return Home for the line's train. */
    private static void startsARun(String kind, Layout rail, Locomotive train, String... points) throws Exception
    {
        if (kind.equals("autonomy"))
        {
            rail.setLocomotivesToRun(Arrays.asList(train));
            rail.runLocomotives();
        }
        else if (kind.equals("Return Home")) startReturnHome(rail, train, points[0], points[1], kind);
        else
        {
            timetable(rail, train, points);
            started(kind, rail::executeTimetable);
        }

        assertTrue(until(rail::isAutoRunning, 5000), "precondition: " + kind + " did not start");
    }

    private static int linesSaying(List<String> said, String key)
    {
        return Collections.frequency(new ArrayList<>(said), I18n.t(key));
    }

    @DataProvider(name = "runs")
    public static Object[][] runs()
    {
        return new Object[][] {{"autonomy", true, false}, {"autonomy", false, true}, {"a timetable", false, false},
            {"Return Home", true, true}};
    }

    /**
     * A sensor tripped while the track power is off, by the station's frame or a click on the diagram, ends a run that
     * waits for the power: no train is sent once it is back, and the log says why (FR-373).
     *
     * MUTATION: take `sensorTripped` out of `MarklinFeedback.parseMessage`, or out of `setState`, and this fails.
     */
    @Test(dataProvider = "runs")
    public void testASensorTrippedWithThePowerOffEndsTheRun(String kind, boolean clicked, boolean countsLater) throws Exception
    {
        final boolean countedLater = Layout.COUNT_LATER_SENSORS;
        final Locomotive t = train(3);
        final Layout rail = aLoadedLine(2901, t, "TPA", "TPB");
        final List<String> said = tapped();

        try
        {
            Layout.COUNT_LATER_SENSORS = countsLater;
            thePowerIsHeardGoing(false);
            startsARun(kind, rail, t, "TPA", "TPB");
            assertTrue(until(() -> linesSaying(said, "autolayout.infoWaitingForTrackPower") == 1, 5000),
                "precondition: " + kind + " does not wait for the power: " + said);

            // On no route of the railway's
            if (clicked)
            {
                model.newFeedback(2909, null);
                model.setFeedbackState("2909", true);
            }
            else model.receiveMessage(Packets.s88(2909, true));

            assertTrue(until(() -> !rail.isRunning(), 5000), "a sensor was tripped with the power off, and " + kind
                + " goes on waiting to send its next train");

            thePowerIsHeardGoing(true);

            assertFalse(until(() -> isSetGoing(rail, t), 1500), "the power came back and " + kind + " sent a train");
            assertEquals(linesSaying(said, STOPPING), 1, "the log does not say once why " + kind + " ended: " + said);
        }
        finally
        {
            Layout.COUNT_LATER_SENSORS = countedLater;
        }
    }

    /**
     * A train under way then finishes its route once the power is back; the second sensor of the same cut says nothing
     * more, and nor does one tripped after a Graceful Stop (FR-373).
     *
     * MUTATION: have `RunControl.stopForATrip` call `stopEveryTrainWhereItIs`; or drop its `running` check.
     */
    @Test
    public void testATrainUnderWayFinishesItsRouteAfterASensorTrippedWithThePowerOff() throws Exception
    {
        for (boolean stoppedByHand : new boolean[] {false, true})
        {
            final Locomotive t = train(3);
            final Layout rail = aLoadedLine(stoppedByHand ? 2921 : 2911, t, "TUA", "TUB", "TUC");
            final List<String> said = tapped();

            startsARun("autonomy", rail, t, "TUA", "TUC");
            assertTrue(until(() -> isUnderWay(rail, t), 10000), "precondition: the train was not sent");
            if (stoppedByHand) rail.runs().stopGracefully();
            thePowerIsHeardGoing(false);

            for (int contact : new int[] {2908, 2909})
            {
                model.receiveMessage(Packets.s88(contact, false));
                model.receiveMessage(Packets.s88(contact, true));
            }

            assertTrue(until(() -> !rail.isAutoRunning(), 5000), "the run was not ended by the sensors");
            model.awaitSensorsApplied();
            assertTrue(isUnderWay(rail, t), "the train under way was stopped, or its route given back");

            thePowerIsHeardGoing(true);
            sensor(rail, "TUB", true);
            assertTrue(until(() -> hasReached(rail, t, "TUB"), 5000), "the train no longer counts at its sensors");
            assertTrue(isUnderWay(rail, t), "the train was stopped before its station");
            sensor(rail, "TUC", true);
            assertTrue(until(() -> !rail.isRunning(), 10000), "the run did not end with its train's route");
            assertEquals(rail.getPoint("TUC").getCurrentLocomotive(), t, "the train did not arrive at its station");
            assertEquals(linesSaying(said, STOPPING), stoppedByHand ? 0 : 1, "stopped by hand first " + stoppedByHand
                + ", and the log says of the sensors: " + said);
        }
    }

    /**
     * The next run starts as usual, waits out a power cut without a sensor, and is ended by one in another (FR-373).
     *
     * MUTATION: have `RunControl.stopForATrip` not ask the power, and this fails.
     */
    @Test
    public void testNothingIsLeftForTheNextRunOfASensorTrippedWithThePowerOff() throws Exception
    {
        final Locomotive t = train(3);
        final Layout rail = aLoadedLine(2931, t, "TNA", "TNB", "TNC");
        final List<String> said = tapped();

        for (int run = 1; run <= 2; run++)
        {
            thePowerIsHeardGoing(false);
            startsARun("autonomy", rail, t, "TNA", "TNC");
            model.receiveMessage(Packets.s88(2909, false));
            model.receiveMessage(Packets.s88(2909, true));
            assertTrue(until(() -> !rail.isRunning(), 5000), "run " + run + " was not ended by the sensor");
            assertEquals(linesSaying(said, STOPPING), run, "the log does not say it once for each run: " + said);
            thePowerIsHeardGoing(true);
        }

        // Tripped with the power on, then a cut with none
        startsARun("autonomy", rail, t, "TNA", "TNC");
        model.receiveMessage(Packets.s88(2909, false));
        model.receiveMessage(Packets.s88(2909, true));
        assertTrue(until(() -> isUnderWay(rail, t), 10000), "the next run sent no train");
        thePowerIsHeardGoing(false);
        thePowerIsHeardGoing(true);
        model.awaitSensorsApplied();
        assertTrue(rail.isAutoRunning() && linesSaying(said, STOPPING) == 2, "a run whose cuts had no sensor was ended: "
            + said);
    }

    @DataProvider(name = "sensorThenPower")
    public static Object[][] sensorThenPower()
    {
        return new Object[][] {{true}, {false}};
    }

    /**
     * What counts is the order the station said it in: a sensor heard just before the power comes back ends the run
     * before it sends a train, and one heard just after does not (FR-373).
     *
     * MUTATION: work the power's frames off on `locMessageProcessor` again, and both rows fail.
     */
    @Test(dataProvider = "sensorThenPower")
    public void testASensorAndThePowerCountInTheOrderTheStationSaidThem(boolean tripFirst) throws Exception
    {
        final Locomotive t = train(3);
        final Layout rail = aLoadedLine(tripFirst ? 2941 : 2951, t, "TOA", "TOB");
        final List<String> said = tapped();
        final CountDownLatch hold = aHold();

        model.receiveMessage(Packets.s88(2909, false));
        thePowerIsHeardGoing(false);
        startsARun("autonomy", rail, t, "TOA", "TOB");

        // The one thread is behind, the other is not
        ((ExecutorService) Reflect.get(MarklinControlStation.class, model,
            tripFirst ? "feedbackMessageProcessor" : "locMessageProcessor")).submit(() -> hold.await(20, TimeUnit.SECONDS));

        model.receiveMessage(tripFirst ? Packets.s88(2909, true) : Packets.powerGo());
        model.receiveMessage(tripFirst ? Packets.powerGo() : Packets.s88(2909, true));

        if (tripFirst) assertFalse(until(() -> isSetGoing(rail, t), 1500), "a train was sent at the power's return,"
            + " past a sensor tripped before it");
        else model.awaitSensorsApplied();

        hold.countDown();
        assertTrue(until(() -> tripFirst ? !rail.isRunning() : isSetGoing(rail, t), 5000), "sensor first " + tripFirst
            + ": the run " + (tripFirst ? "goes on" : "sent no train") + ": " + said);
        assertEquals(linesSaying(said, STOPPING), tripFirst ? 1 : 0, "sensor first " + tripFirst + ": " + said);
        assertEquals(rail.isAutoRunning(), !tripFirst, "sensor first " + tripFirst);
    }

    /**
     * An answer of the station is a state: one that turns a sensor occupied with the power off, late, in a sync or
     * while a reconnect's states are confirmed, ends no run (FR-373).  Nor does an occupied one reported again, or cleared.
     *
     * MUTATION: drop `!answer`, `!confirming` or `!was` from `MarklinFeedback.parseMessage`'s trip, or `val` from
     * `setState`'s, and this fails.
     */
    @Test
    public void testAnAnswerWithThePowerOffEndsNoRun() throws Exception
    {
        final Locomotive t = train(3);
        final Layout rail = aLoadedLine(2961, t, "TSA", "TSB");
        final List<String> said = tapped();

        thePowerIsHeardGoing(false);
        startsARun("autonomy", rail, t, "TSA", "TSB");

        for (boolean confirming : new boolean[] {false, true})
        {
            final CS2Message frame = confirming ? Packets.s88(2909, true)
                : new CS2Message(TcpStation.answer(TcpStation.LINK_S88, 2909, true));

            model.receiveMessage(Packets.s88(2909, false));
            Reflect.call(CS2Message.class, frame, "heardDuring", false, confirming);
            model.receiveMessage(frame);
            model.awaitSensorsApplied();

            assertTrue(model.getFeedbackState("2909"), "precondition: the state was not taken in");
            assertTrue(rail.isAutoRunning(), "the station's word on a sensor's state ended the run, confirming "
                + confirming + ": " + said);
        }

        // Another frame between, as the same one again at once is dropped
        model.receiveMessage(Packets.s88(2908, false));
        model.receiveMessage(Packets.s88(2909, true));
        model.awaitSensorsApplied();
        assertTrue(rail.isAutoRunning(), "an occupied sensor reported again ended the run: " + said);

        // Twice, as clearing a clear one is no trip either
        model.setFeedbackState("2909", false);
        model.setFeedbackState("2909", false);
        assertTrue(rail.isAutoRunning(), "a sensor cleared by a click ended the run: " + said);
    }

    /**
     * A simulated train goes on with the power off, and its own sensors end no run; a click on one does (FR-373).
     *
     * MUTATION: drop the `holdsLock` line from `RunControl.stopForATrip`, and this fails.
     */
    @Test
    public void testASimulationsOwnSensorsEndNoRunWithThePowerOff() throws Exception
    {
        final Locomotive t = train(3);
        final Layout rail = aLoadedLine(2971, t, "TMA", "TMB", "TMC");
        rail.setSimulate(true);
        rail.setMaxDelay(1);
        rail.setMinDelay(1);

        startsARun("autonomy", rail, t, "TMA", "TMC");
        assertTrue(until(() -> isUnderWay(rail, t), 10000), "precondition: the train was not sent");
        thePowerIsHeardGoing(false);
        assertFalse(hasReached(rail, t, "TMB"), "precondition: the train was past its first sensor before the cut");

        assertTrue(until(() -> rail.getPoint("TMC").getCurrentLocomotive() == t && t.getSpeed() == 0, 20000),
            "the simulated train did not arrive");
        assertTrue(rail.isAutoRunning(), "the simulation's own sensors ended the run");

        model.setFeedbackState(rail.getPoint("TMA").getS88(), false);
        sensor(rail, "TMA", true);
        assertFalse(rail.isAutoRunning(), "a click on a sensor with the power off did not end the run");
    }

    /** Has a train's next sensor end no run for this long after a cut. */
    private static void aTrainRollsFor(long ms) throws Exception
    {
        Reflect.set(RunControl.class, null, "ROLLING_MS", ms);
    }

    /** Has the train's journey wait for the sensor of this point, those before it reached. */
    private static void itWaitsFor(Layout rail, Locomotive train, String point) throws Exception
    {
        final Map<?, ?> pending = (Map<?, ?>) Reflect.get(Layout.class, rail, "locomotivePendingS88");
        final int place = Arrays.asList(ROLLING).indexOf(point);

        assertTrue(until(() -> isUnderWay(rail, train) && rail.getReachedMilestones(train).size() == Math.max(place, 1)
            && rail.getPoint(point).getS88().equals(pending.get(train)), 10000), "precondition: the train does not wait for "
            + point);
    }

    /** A line on which RLY is on the sensor of RLX, and a train turns at RLT. */
    private static final String[] ROLLING = {"RLA", "RLX", "RLB", "RLY", "RLT", "RLD"};

    @DataProvider(name = "rolling")
    public static Object[][] rolling()
    {
        return new Object[][] {
            // How many sensors it has reached, those tripped after the cut, whether by clicks, whether the run goes on
            {0, "RLX", false, true}, {0, "RLX", true, true}, {0, "RLX RLB", false, true}, {4, "RLD", false, true},
            // Its next axle on the one just passed; on the one before that; further along; one passed twice, long ago; its
            // second crossing; past a turn
            {1, "RLX", false, true}, {1, "RLA", false, false}, {0, "RLB", false, false}, {4, "RLX", false, false},
            {2, "RLY", false, true}, {3, "RLT RLD", false, false}};
    }

    /**
     * A train that rolls onto its next sensor just after the cut, or over two in a row, ends no run and counts there; nor
     * does its next axle on the one it was last counted at, which counts nothing.  Any other sensor ends it, and "next" is
     * what its journey waits for, not the sensor's number (FR-373).
     *
     * MUTATION: in `RunControl.isNextOfATrain`, return false; look at the first sensor alone; look past a clear one; begin
     * at the start of the path; or leave out the turn or the last one counted: each fails a row.
     */
    @Test(dataProvider = "rolling")
    public void testATrainRollingOntoItsNextSensorAfterTheCutEndsNoRun(int reached, String tripped, boolean clicked,
        boolean goesOn) throws Exception
    {
        final Locomotive t = train(3);
        final Layout rail = loaded(railway(TrackPlan.on(new Layout(model), model, 3001).stations("RLA", "RLD")
            .plain("RLX", "RLB", "RLT").onTheSensorOf("RLX", false, "RLY").line(ROLLING)), t, "RLA");
        final List<String> said = tapped();

        rail.getPoint("RLT").setReversing(true);
        aTrainRollsFor(600000);
        startsARun("a timetable", rail, t, ROLLING);

        for (int i = 1; i <= reached; i++)
        {
            itWaitsFor(rail, t, ROLLING[i]);
            sensor(rail, ROLLING[i], true);
            itWaitsFor(rail, t, ROLLING[i + 1]);
            sensor(rail, ROLLING[i], false);
        }

        itWaitsFor(rail, t, ROLLING[reached + 1]);
        thePowerIsHeardGoing(false);

        for (String point : tripped.split(" "))
        {
            if (clicked) sensor(rail, point, true);
            else model.receiveMessage(Packets.s88(Integer.parseInt(rail.getPoint(point).getS88()), true));
        }

        model.awaitSensorsApplied();
        assertEquals(linesSaying(said, STOPPING), goesOn ? 0 : 1, "the train waits for " + ROLLING[reached + 1] + ", "
            + tripped + " tripped just after the cut: " + said);
        assertEquals(rail.runs().gracefulStops(), goesOn ? 0 : 1, "the stops of the run");

        if (tripped.equals("RLX RLB")) itWaitsFor(rail, t, "RLY");
        if (reached == 1 && goesOn)
        {
            // Counted nowhere: its next sensor takes it one step on
            sensor(rail, "RLX", false);
            sensor(rail, "RLB", true);
            itWaitsFor(rail, t, "RLY");
        }
        if (tripped.equals("RLD")) assertTrue(until(() -> rail.getPoint("RLD").getCurrentLocomotive() == t
            && t.getSpeed() == 0, 10000), "the train did not arrive at its last sensor");
    }

    /** Whether the train's trip is over by the cut, and what ends the run: another sensor, or its own once it is late. */
    @DataProvider(name = "atItsStation")
    public static Object[][] atItsStation()
    {
        return new Object[][] {{false, "REA"}, {true, "REA"}, {true, "REB"}};
    }

    /**
     * Nor does the next axle of a train that has just reached its station, its trip over or not; any other sensor ends
     * the run, as does its own later on (FR-373).
     *
     * MUTATION: in `RunControl.isNextOfATrain`, leave out the arrivals; take one however long ago; or count its two
     * seconds to the press, not to the cut.
     */
    @Test(dataProvider = "atItsStation")
    public void testTheNextAxleAtItsStationEndsNoRun(boolean tripOver, String ending) throws Exception
    {
        final Locomotive t = train(3);
        final Layout rail = aLoadedLine(3041, t, "REA", "REB");
        final List<String> said = tapped();
        final CountDownLatch arrived = new CountDownLatch(1), goesOn = aHold();
        final Consumer<Locomotive> atItsEnd = t.getCallback(Layout.CB_ROUTE_END);

        t.setCallback(Layout.CB_ROUTE_END, train ->
        {
            arrived.countDown();
            Settle.await(goesOn, 20, TimeUnit.SECONDS);
        });

        try
        {
            aTrainRollsFor(600000);
            startsARun("autonomy", rail, t, "REA", "REB");
            assertTrue(until(() -> isUnderWay(rail, t), 10000), "precondition: the train was not sent");
            if (tripOver) goesOn.countDown();
            sensor(rail, "REB", true);
            assertTrue(arrived.await(10, TimeUnit.SECONDS), "precondition: the train did not arrive");
            assertTrue(until(() -> rail.runs().isAlreadyUnderway(t) != tripOver, 10000), "precondition: its trip");
            sensor(rail, "REB", false);
            thePowerIsHeardGoing(false);

            sensor(rail, "REB", true);
            assertTrue(rail.isAutoRunning(), "the next axle at its station ended the run: " + said);

            if (ending.equals("REB"))
            {
                aTrainRollsFor(2000);
                arrivedBefore(rail, 3000);
                rail.runs().stopForATrip(rail.getPoint("REB").getS88(), 1999);
                assertTrue(rail.isAutoRunning(), "arrived a second before the cut, its next axle ended the run: " + said);
                arrivedBefore(rail, 4100);
            }
            rail.runs().stopForATrip(rail.getPoint(ending).getS88(), 1999);
            assertFalse(rail.isAutoRunning(), ending + ", tripped as the train stood there, did not end the run");
        }
        finally
        {
            goesOn.countDown();
            t.setCallback(Layout.CB_ROUTE_END, atItsEnd);
        }
    }

    /** Has every arrival on this railway lie so long back. */
    @SuppressWarnings("unchecked")
    private static void arrivedBefore(Layout rail, long ms) throws Exception
    {
        ((Map<String, Long>) Reflect.get(Layout.class, rail, "lastArrival")).replaceAll((at, when) ->
            System.currentTimeMillis() - ms);
    }

    @DataProvider(name = "itsLastAndItsNext")
    public static Object[][] itsLastAndItsNext()
    {
        return new Object[][] {{"RTA"}, {"RTB"}};
    }

    /**
     * For two seconds only, and for each train under way (FR-373).
     *
     * MUTATION: in `RunControl`, make `ROLLING_MS` 1999 or 2001, or have `isNextOfATrain` look at one trip alone.
     */
    @Test(dataProvider = "itsLastAndItsNext")
    public void testEachTrainMayRollOntoItsNextSensorForTwoSeconds(String later) throws Exception
    {
        final Locomotive t = train(3), u = train(4);
        final Layout rail = loaded(railway(TrackPlan.on(new Layout(model), model, 3011).stations("RTA", "RTC", "RUA", "RUC")
            .plain("RTB", "RUB").line("RTA", "RTB", "RTC").line("RUA", "RUB", "RUC")), t, "RTA");

        loaded(rail, u, "RUA");
        rail.setLocomotivesToRun(Arrays.asList(t, u));
        rail.runLocomotives();

        for (String[] next : new String[][] {{"RTA", "RTB"}, {"RUA", "RUB"}})
        {
            final Locomotive train = rail.getPoint(next[0]).getCurrentLocomotive();
            final Map<?, ?> pending = (Map<?, ?>) Reflect.get(Layout.class, rail, "locomotivePendingS88");

            assertTrue(until(() -> rail.getPoint(next[1]).getS88().equals(pending.get(train)), 10000), "precondition: "
                + next[1] + " is not waited for");
        }

        thePowerIsHeardGoing(false);
        for (String next : new String[] {"RTA", "RTB", "RUA", "RUB"}) rail.runs().stopForATrip(rail.getPoint(next).getS88(), 1999);
        assertTrue(rail.isAutoRunning(), "a train's last or next sensor ended the run within two seconds of the cut");

        rail.runs().stopForATrip(rail.getPoint(later).getS88(), 2000);
        assertFalse(rail.isAutoRunning(), "two seconds after the cut the run goes on past a sensor tripped");
    }

    @DataProvider(name = "wordsOnThePower")
    public static Object[][] wordsOnThePower()
    {
        return new Object[][] {{Packets.overload(1), Packets.powerStop(), false}, {Packets.powerStop(), Packets.overload(1),
            false}, {Packets.powerStop(), Packets.powerGo(), true}};
    }

    /**
     * The time runs from the first word of a cut, whichever it is; a cut after the power was back has its own (FR-373).
     *
     * MUTATION: in `MarklinControlStation.setPowerState`, note the time whether or not the power was on; or only once.
     */
    @Test(dataProvider = "wordsOnThePower")
    public void testTheTimeToRollRunsFromTheFirstWordOfTheCut(CS2Message first, CS2Message then, boolean goesOn)
        throws Exception
    {
        final Locomotive t = train(3);
        final Layout rail = aLoadedLine(3021, t, "RLA", "RLX", "RLB");
        final List<String> said = tapped();

        aTrainRollsFor(600000);
        startsARun("a timetable", rail, t, "RLA", "RLX", "RLB");
        itWaitsFor(rail, t, "RLX");

        model.receiveMessage(first);
        model.awaitSensorsApplied();
        assertFalse(model.getPowerState(), "precondition: the cut was not taken in");
        // The cut, put back by more than that time
        Reflect.set(MarklinControlStation.class, model, "powerWentOffAt",
            (Long) Reflect.get(MarklinControlStation.class, model, "powerWentOffAt") - 601000L * 1000000);
        model.receiveMessage(then);
        if (goesOn) model.receiveMessage(Packets.powerStop());
        model.receiveMessage(Packets.s88(Integer.parseInt(rail.getPoint("RLX").getS88()), true));
        model.awaitSensorsApplied();

        assertEquals(linesSaying(said, STOPPING), goesOn ? 0 : 1, "the train's next sensor, tripped as " + (goesOn
            ? "the power was cut again" : "a second word on the old cut was heard") + ": " + said);
    }

    @DataProvider(name = "standing")
    public static Object[][] standing()
    {
        return new Object[][] {{"while its route is set", "RSB"}, {"before it has its speed", "RSB"}, {"at a turn", "RSC"}};
    }

    /**
     * A train that stands rolls onto nothing, so the sensor it goes to next ends the run just after a cut too (FR-373).
     *
     * MUTATION: in `RunControl.isNextOfATrain`, take a trip with nothing awaited as at its start; or leave out the turn.
     */
    @Test(dataProvider = "standing")
    public void testTheNextSensorOfATrainThatStandsEndsTheRun(String when, String next) throws Exception
    {
        final Locomotive t = train(3);
        final Layout rail = aLoadedLine(3031, t, "RSA", "RSB", "RSC");
        final List<Boolean> wentOn = new CopyOnWriteArrayList<>();
        final Consumer<Locomotive> atItsStart = t.getCallback(Layout.CB_ROUTE_START);
        final Runnable trip = () ->
        {
            if (!wentOn.isEmpty()) return;

            Reflect.call(MarklinControlStation.class, model, "setPowerState", false);
            rail.runs().stopForATrip(rail.getPoint(next).getS88(), 0);
            wentOn.add(rail.isAutoRunning());
        };

        rail.getPoint("RSB").setReversing(true);
        aSwitchOnEach(TrackPlan.path(rail, "RSA", "RSB"), 271);
        Layout.PATH_INTEGRITY_VALIDATION = false;

        try
        {
            if (when.startsWith("while")) commandsInto(new CopyOnWriteArrayList<>(), trip);
            if (when.startsWith("before")) t.setCallback(Layout.CB_ROUTE_START, train -> trip.run());
            if (when.startsWith("at")) model.setSentMessageObserver(m ->
            {
                if (hasReached(rail, t, "RSB")) trip.run();
            });

            // Not startsARun: the sensor may end the run before that has seen it
            timetable(rail, t, "RSA", "RSB", "RSC");
            started("a timetable", rail::executeTimetable);

            if (when.startsWith("at"))
            {
                assertTrue(until(() -> isUnderWay(rail, t), 10000), "precondition: the train was not sent");
                sensor(rail, "RSB", true);
            }

            assertTrue(until(() -> !wentOn.isEmpty(), 10000), "precondition: nothing was tripped " + when);
            assertFalse(wentOn.get(0), "the run goes on past a sensor tripped with the power off, its train standing " + when);
        }
        finally
        {
            t.setCallback(Layout.CB_ROUTE_START, atItsStart);
        }
    }
}
