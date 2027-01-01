package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Logger;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.model.ViewListener;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import support.ClosingTest;
import support.LayoutSandbox;
import support.LogTap;
import support.Packets;
import support.Settle;
import support.TestStation;
import support.TrackPlan;
import static org.testng.Assert.*;

/**
 * What a run writes in the log (OB-780): outside debug mode each route set off and finished, and what went wrong; in
 * debug mode every step as well.
 *
 * One railway: `mover` runs LG A to LG B, over a switch and a slow point or by hand over a point it turns at, and back;
 * `waiter` may only go from LG C to LG D, whose sensor is lit.
 */
public class testTheLogDuringARun extends ClosingTest
{
    private static final int S88 = 47640;
    private static final String AUTO = "autolayout.";

    private static MarklinControlStation model;
    private static Locomotive mover, waiter;

    private static final Logger STATION_LOG = Logger.getLogger(MarklinControlStation.class.getName());
    private static final List<String> LOGGED = Collections.synchronizedList(new ArrayList<>());
    private static final Handler TAP = LogTap.messagesInto(LOGGED);

    private Layout railway;

    @BeforeClass
    public void setUpClass() throws Exception
    {
        closing(LayoutSandbox.open());
        model = TestStation.simulatedInDebug();
        mover = model.newMM2Locomotive("LG mover", 71);
        waiter = model.newMM2Locomotive("LG waiter", 72);
        mover.setReversible(true);
        STATION_LOG.addHandler(TAP);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        STATION_LOG.removeHandler(TAP);
    }

    @BeforeMethod
    public void aRailway() throws Exception
    {
        model.debug(true);
        model.clearAutoLayout();
        railway = TrackPlan.on(model.getAutoLayout(), model, S88).stations("LG A", "LG B", "LG C", "LG D").plain("LG M", "LG R")
            .line("LG A", "LG M", "LG B", "LG A", "LG R", "LG B").rail("LG C", "LG D").simulated();

        String points = model.newSwitch(71, Accessory.accessoryDecoderType.MM2, false).getName();
        railway.getEdge("LG M", "LG B").addConfigCommand(points, Accessory.accessorySetting.TURN);
        railway.getEdge("LG B", "LG A").addConfigCommand(points, Accessory.accessorySetting.STRAIGHT);
        railway.getPoint("LG M").setSpeedMultiplier(0.5);
        railway.getPoint("LG R").setReversing(true);
        railway.getPoint("LG B").setTerminus(true);
        model.setFeedbackState(railway.getPoint("LG D").getS88(), true);

        for (Locomotive train : Arrays.asList(mover, waiter)) train.setPreferredSpeed(40);
        assertTrue(railway.moveLocomotive(mover.getName(), "LG A", false), "precondition: the mover must be placed");
        assertTrue(railway.moveLocomotive(waiter.getName(), "LG C", false), "precondition: the waiter must be placed");
        LOGGED.clear();
    }

    @AfterMethod(alwaysRun = true)
    public void theRunEnds()
    {
        railway.stopLocomotives();
        Settle.idle(railway, 30000);
        model.debug(true);
        model.setSentMessageObserver(null);
        for (String at : new String[] {Layout.CB_ROUTE_START, Layout.CB_ROUTE_PROG, Layout.CB_PRE_ARRIVAL,
            Layout.CB_ROUTE_END}) mover.setCallback(at, loc -> { });
        mover.setLinkedLocomotives(Collections.<String, Double>emptyMap());
    }

    /** A second engine in the mover's multi-unit, at this share of its speed. */
    private MarklinLocomotive secondEngine(double share) throws Exception
    {
        MarklinLocomotive second = model.newMM2Locomotive("LG second engine", 73);

        assertEquals(mover.setLinkedLocomotives(Collections.singletonMap(second.getName(), share)), 1, "precondition: no multi-unit");
        railway.setMaxDelay(0);

        return second;
    }

    @DataProvider
    public static Object[][] outsideDebugAndInIt()
    {
        return new Object[][] {{false}, {true}};
    }

    /** Fails when a line was logged that is none of these messages. */
    private static void assertSaidOnly(String... keys)
    {
        List<String> rest = new ArrayList<>(LOGGED);
        rest.removeIf(line -> Arrays.stream(keys).anyMatch(key -> LogTap.says(line, AUTO + key)));

        assertTrue(rest.isEmpty(), rest.size() + " lines too many outside debug: " + rest);
    }

    private static long timesSaid(String key)
    {
        return new ArrayList<>(LOGGED).stream().filter(line -> LogTap.says(line, AUTO + key)).count();
    }

    /**
     * A trip sent by hand and four of autonomy's: outside debug the log has a line as each sets off and one as it ends,
     * and one as the run starts for each train.
     *
     * MUTATION: write one of the steps with `logf` in place of `logStep`, and the first half fails; let `logStep` write
     * nothing, and the second.
     */
    @Test(dataProvider = "outsideDebugAndInIt", timeOut = 120000)
    public void testARunWritesItsTripsAndInDebugItsSteps(boolean debug) throws Exception
    {
        model.debug(debug);
        int before = mover.getNumPaths();

        assertTrue(railway.journeys().executePathByHand(TrackPlan.path(railway, "LG A", "LG R", "LG B"), mover, 40,
            Layout.ALWAYS_REVERSE, -1), "precondition: not sent by hand: " + LOGGED);
        railway.runLocomotives();
        assertTrue(Settle.until(() -> mover.getNumPaths() >= before + 5, 60000), "precondition: too few trips: " + LOGGED);
        railway.stopLocomotives();
        assertTrue(Settle.idle(railway, 30000), "precondition: the run did not end");

        // One train waits longest and could now go, so the other yields to it
        model.setFeedbackState(railway.getPoint("LG D").getS88(), false);
        assertEquals(railway.checkForSlowerLoc(0, mover), waiter, "precondition: nothing to yield to");

        int trips = mover.getNumPaths() - before;
        assertEquals(timesSaid("infoExecutingPathForLocomotive"), trips, "routes said to set off: " + LOGGED);
        assertEquals(timesSaid("infoLocomotiveFinishedPath"), trips, "routes said to finish: " + LOGGED);

        if (!debug)
        {
            assertSaidOnly("infoExecutingPathForLocomotive", "infoLocomotiveFinishedPath", "infoAutonomousLocomotiveStarted");
            return;
        }

        for (String step : new String[] {"infoLocomotiveNoFreePaths", "infoLocomotiveYieldingForInactive",
            "infoLocomotiveReachedMilestone", "infoAdjustingSpeedForLocomotive", "infoPreArrivalSpeedForLocomotive",
            "infoLocomotiveStopping", "infoConfiguringAccessory", "infoLocomotiveStarted",
            "infoIntermediateReversingForLocomotive", "infoLocomotiveReachedTerminusOrFinalReversingStation"})
        {
            assertTrue(timesSaid(step) > 0, "debug mode does not say " + step + ": " + LOGGED);
        }
    }

    /**
     * A timetable whose third entry is refused at each of its three tries: outside debug it is said once that the entry
     * waits, with why, and that the run stopped at it; in debug each wait is said.
     *
     * MUTATION: in `TimetableRun`, say `infoTimetableEntryNotYetExecutable` at every try, or not at all outside debug.
     */
    @Test(dataProvider = "outsideDebugAndInIt", timeOut = 120000)
    public void testATimetableSaysOnceThatAnEntryWaits(boolean debug) throws Exception
    {
        TimetablePath back = new TimetablePath(mover, TrackPlan.path(railway, "LG B", "LG A"), 0);
        TimetablePath refused = new TimetablePath(waiter, TrackPlan.path(railway, "LG C", "LG D"), 0);

        back.setSecondsToNext(100);
        railway.setTimetable(Arrays.asList(new TimetablePath(mover, TrackPlan.path(railway, "LG A", "LG M", "LG B"), 0),
            back, refused));
        railway.setTimetableSequential(true);
        model.debug(debug);

        assertFalse(railway.executeTimetable(), "precondition: the refused entry ran: " + LOGGED);

        assertEquals(timesSaid("infoTimetableEntryNotYetExecutable"), debug ? 2 : 1, "said that the entry waits: " + LOGGED);
        assertTrue(LOGGED.contains(I18n.f(AUTO + "infoTimetableEntryNotYetExecutable", refused,
            I18n.f(AUTO + "errorFeedbackNotClear", railway.getPoint("LG D").getS88()))), "not said why the entry waits: " + LOGGED);
        assertEquals(timesSaid("errorReturnToHomeEntryStuck"), 1, "said that the run stopped at the entry: " + LOGGED);

        if (!debug)
        {
            assertSaidOnly("infoExecutionStartedFromIndex", "infoExecutingPathForLocomotive",
                "infoLocomotiveFinishedPath", "infoTimetableEntryNotYetExecutable", "errorReturnToHomeEntryStuck",
                "infoTimetableExecutionFinished");
            return;
        }

        for (String step : new String[] {"infoWaitingForNextTimetableEntry", "infoWaitingForPreviousRouteToStart",
            "infoWaitingForPreviousRouteToFinish", "infoStartingTimetableRoute", "infoTimetablePathFinished"})
        {
            assertTrue(timesSaid(step) > 0, "debug mode does not say " + step + ": " + LOGGED);
        }
    }

    /** Waits until the entry was refused three times more: each refusal records its reason. */
    private static void triedAgain() throws Exception
    {
        for (int i = 0; i < 3; i++)
        {
            support.Reflect.setStatic(Layout.class, "lastError", null);
            assertTrue(Settle.until(() -> Layout.getLastError() != null, 20000), "precondition: not tried again: " + LOGGED);
        }
    }

    /**
     * An entry that waits says why once, however often it tries, again when the reason changes, and again in the next run
     * (OB-785).
     *
     * MUTATION: in `TimetableRun`, say it at each try, or only the first time; or log a timetable's refusals in
     * `RouteSearch.logRefusal`.
     */
    @Test(timeOut = 120000)
    public void testAWaitingEntrySaysItsReasonAgainWhenItChanges() throws Exception
    {
        TimetablePath waits = new TimetablePath(waiter, TrackPlan.path(railway, "LG C", "LG D"), 0);
        String sensor = railway.getPoint("LG D").getS88();
        List<String> expected = Arrays.asList(
            I18n.f(AUTO + "infoTimetableEntryNotYetExecutable", waits, I18n.f(AUTO + "errorFeedbackNotClear", sensor)),
            I18n.f(AUTO + "infoTimetableEntryNotYetExecutable", waits, I18n.f(AUTO + "errorEdgeOccupied", "LG C -> LG D")));

        railway.setTimetable(Arrays.asList(waits));
        model.debug(false);

        for (int run = 0; run < 2; run++)
        {
            LOGGED.clear();
            model.setFeedbackState(sensor, true);

            Thread timetable = new Thread(railway::executeTimetable, "timetable-under-test");
            timetable.start();
            assertTrue(Settle.until(() -> LOGGED.contains(expected.get(0)), 20000), "the first reason: " + LOGGED);
            triedAgain();

            railway.getEdge("LG C", "LG D").setOccupied();
            model.setFeedbackState(sensor, false);
            assertTrue(Settle.until(() -> LOGGED.contains(expected.get(1)), 20000), "the second reason: " + LOGGED);
            triedAgain();

            railway.stopLocomotives();
            timetable.join(20000);
            railway.getEdge("LG C", "LG D").setUnoccupied();

            List<String> refusals = new ArrayList<>(LOGGED);
            refusals.removeIf(line -> !line.contains(waiter.getName()));
            assertEquals(refusals, expected, "run " + run + ": every line about the waiting train");
        }
    }

    /**
     * An entry whose switch does not confirm says so once, as an error; one stopped while its route is set says that
     * alone, as a warning, and not that it waits (OB-785).
     *
     * MUTATION: in `TimetableRun`, say the entry waits at `Level.INFO`, or also once `running` is false.
     */
    @Test(dataProvider = "stoppedOrNot", timeOut = 120000)
    public void testARefusedEntryIsMarkedAsItsRefusalIs(boolean stopped) throws Exception
    {
        String points = model.newSwitch(72, Accessory.accessoryDecoderType.MM2, false).getName();
        TimetablePath entry = new TimetablePath(waiter, TrackPlan.path(railway, "LG C", "LG D"), 0);
        railway.getEdge("LG C", "LG D").addConfigCommand(points, Accessory.accessorySetting.TURN);
        model.setFeedbackState(railway.getPoint("LG D").getS88(), false);
        // So the switch goes unconfirmed
        railway.setSimulate(false);
        railway.setTimetable(Arrays.asList(entry));
        railway.setTimetableSequential(true);
        model.debug(false);

        List<String> marked = linesWithTheirLevels(line -> { });
        int waited = Layout.PATH_VALIDATION_MS;
        try
        {
            Layout.PATH_VALIDATION_MS = stopped ? 20000 : 100;

            Thread timetable = new Thread(railway::executeTimetable, "timetable-under-test");
            timetable.start();
            if (stopped)
            {
                assertTrue(Settle.until(() -> railway.runs().isAlreadyUnderway(waiter), 20000), "precondition: no route set");
                railway.stopEveryTrainWhereItIs();
            }
            timetable.join(60000);
        }
        finally
        {
            Layout.PATH_VALIDATION_MS = waited;
        }

        marked.removeIf(line -> !line.contains(waiter.getName()));
        assertEquals(marked, stopped
            ? Arrays.asList("WARNING " + I18n.f(AUTO + "log.notSentAfterTheStop", waiter.getName()))
            : Arrays.asList("SEVERE " + I18n.f(AUTO + "infoTimetableEntryNotYetExecutable", entry,
                I18n.f(AUTO + "errorPathMisconfigured", waiter.getName(), points + " (turn)")),
                "SEVERE " + I18n.f(AUTO + "errorReturnToHomeEntryStuck", entry)));
    }

    /** The points a trip passes (at LG R it turns), what happens at each, and whether its last leg's speed is sent. */
    @DataProvider
    public static Object[][] turnsOnATrip()
    {
        Consumer<Locomotive> nothing = loc -> { }, turned = Locomotive::switchDirection;
        Consumer<Locomotive> drivenOn = turned.andThen(loc -> loc.setSpeed(25));

        return new Object[][] {{"nothing", "LG M", Arrays.asList(nothing), true},
            {"turned", "LG M", Arrays.asList(turned), false},
            {"turned twice", "LG M", Arrays.asList(turned.andThen(turned)), true},
            {"turned and driven on by hand", "LG M", Arrays.asList(drivenOn), true},
            {"turned by the trip itself", "LG R", Arrays.asList(nothing), true},
            {"turned again after the trip's own turn", "LG R", Arrays.asList(turned), false},
            {"turned before the trip's own turn", "LG M,LG R", Arrays.asList(turned, nothing), false},
            {"driven on by hand before the trip's own turn", "LG M,LG R", Arrays.asList(drivenOn, nothing), true},
            {"driven on by hand, and turned after the trip's own turn", "LG M,LG R", Arrays.asList(drivenOn, turned), false}};
    }

    /**
     * A train that a route or a person turns on its trip stands, as the station stops it, and its multi-unit with it:
     * the trip sends it no further speed, or it would drive back onto track it has given up (OB-863).  Driven on by
     * hand, it is the trip's again, which slows it down before its stop.
     *
     * MUTATION: leave out the question about `trip.forward` in `RunControl.drive`, or `sees` there; or leave
     * `mine.forward` as it was at the trip's own turn in `Journeys`.
     */
    @Test(dataProvider = "turnsOnATrip", timeOut = 120000)
    public void testATrainTurnedOnItsTripIsNotSentOn(String what, String by, List<Consumer<Locomotive>> there, boolean sentOn)
        throws Exception
    {
        MarklinLocomotive second = secondEngine(1.0);
        List<Integer> speeds = Collections.synchronizedList(new ArrayList<>());
        java.util.Iterator<Consumer<Locomotive>> next = there.iterator();

        railway.createEdge("LG M", "LG R");
        mover.setCallback(Layout.CB_ROUTE_PROG, loc -> next.next().accept(loc));
        mover.setCallback(Layout.CB_PRE_ARRIVAL, loc -> speeds.addAll(Arrays.asList(loc.getSpeed(), second.getSpeed())));

        assertTrue(railway.journeys().executePathByHand(TrackPlan.path(railway, ("LG A," + by + ",LG B").split(",")), mover, 40,
            Layout.ALWAYS_REVERSE, -1), "precondition: the train was not sent: " + LOGGED);

        int last = sentOn ? (int) Math.ceil(40 * Math.min(railway.getPreArrivalSpeedReduction(), 1)) : 0;
        assertEquals(speeds, Arrays.asList(last, last), "speeds on the last leg");
        assertFalse(next.hasNext(), "points the trip did not pass");
    }

    /**
     * The same of a train turned and driven on by hand while it is on its way to the point where the trip turns it.
     *
     * MUTATION: leave out `mine.sees` before the trip's own turn in `Journeys`.
     */
    @Test(timeOut = 120000)
    public void testATrainDrivenOnByHandIsTurnedByItsTrip() throws Exception
    {
        List<Integer> speeds = Collections.synchronizedList(new ArrayList<>());

        // The last line before it waits for that point's sensor
        railway.getPoint("LG R").setSpeedMultiplier(0.5);
        linesWithTheirLevels(line ->
        {
            if (line.endsWith(I18n.f(AUTO + "infoAdjustingSpeedForLocomotive", 20, mover.getName()))) mover.switchDirection().setSpeed(25);
        });
        mover.setCallback(Layout.CB_PRE_ARRIVAL, loc -> speeds.add(loc.getSpeed()));

        assertTrue(railway.journeys().executePathByHand(TrackPlan.path(railway, "LG A", "LG R", "LG B"), mover, 40,
            Layout.ALWAYS_REVERSE, -1), "precondition: the train was not sent: " + LOGGED);

        assertTrue(speeds.size() == 1 && speeds.get(0) > 0, "speed on the last leg: " + speeds);
    }

    /** What the railway logs from now on, each line after its level; `then` is told of each as it is written. */
    private List<String> linesWithTheirLevels(Consumer<String> then) throws Exception
    {
        List<String> marked = Collections.synchronizedList(new ArrayList<>());

        support.Reflect.set(Layout.class, railway, "control", java.lang.reflect.Proxy.newProxyInstance(
            ViewListener.class.getClassLoader(), new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
            {
                if (method.getName().equals("logf"))
                {
                    boolean plain = args[0] instanceof String;
                    marked.add((plain ? I18n.levelOf((String) args[0]) : args[0]) + " "
                        + I18n.f((String) args[plain ? 0 : 1], (Object[]) args[plain ? 1 : 2]));
                    then.accept(marked.get(marked.size() - 1));
                }
                else if (method.getName().equals("log")) marked.add((args.length > 1 ? args[1] : "INFO") + " " + args[0]);

                return method.invoke(model, args);
            }));

        return marked;
    }

    @DataProvider
    public static Object[][] stoppedOrNot()
    {
        return new Object[][] {{false}, {true}};
    }

    /**
     * What a person asked for and did not get is answered outside debug too: a train sent by hand to an occupied
     * station, and a start with no train that can run.
     *
     * MUTATION: write every refusal with `logStep` in `RouteSearch.logRefusal`, or `errorNoLocomotivesCouldBeStarted`.
     */
    @Test
    public void testARefusalIsSaidOutsideDebug() throws Exception
    {
        model.debug(false);

        assertFalse(railway.journeys().executePathByHand(TrackPlan.path(railway, "LG C", "LG D"), waiter, 40,
            Layout.ALWAYS_REVERSE, -1), "precondition: the train was sent to an occupied station");
        assertEquals(Collections.frequency(LOGGED, I18n.f(AUTO + "log.notSent", waiter.getName(),
            I18n.f(AUTO + "errorFeedbackNotClear", railway.getPoint("LG D").getS88()))), 1, "a refused hand send does not"
            + " say why: " + LOGGED);

        for (Locomotive train : Arrays.asList(mover, waiter)) train.setPreferredSpeed(0);
        railway.runLocomotives();

        assertEquals(timesSaid("errorFailedToRunLocomotive"), 2, "a train that will not start is not named: " + LOGGED);
        assertEquals(timesSaid("errorNoLocomotivesCouldBeStarted"), 1, "a start with no train says nothing: " + LOGGED);
    }

    private static String line(String key, Object... args)
    {
        return I18n.f(key, args);
    }

    /** What the log has after the station's words, once they are read: `marker`, on no trip, is told a new speed last. */
    private static List<String> loggedOf(MarklinLocomotive marker, List<CS2Message> words)
    {
        final int speed = marker.getSpeed() + 1;

        LOGGED.clear();
        for (CS2Message word : words) model.receiveMessage(word);
        model.receiveMessage(Packets.speedEcho(marker, speed * 10));
        assertTrue(Settle.until(() -> LOGGED.contains(line("loc.settingSpeed", marker.getName(), speed)), 5000),
            "a train on no trip: the station's word is not logged, or waits for a lock a trip holds: " + LOGGED);

        return new ArrayList<>(LOGGED);
    }

    /** Adds the station's words for these trains and switches, as the program has them or all changed, and their lines. */
    private static void tell(List<?> devices, boolean changed, List<CS2Message> words, List<String> lines)
    {
        for (Object device : devices)
        {
            if (device instanceof MarklinAccessory)
            {
                MarklinAccessory accessory = (MarklinAccessory) device;
                boolean red = accessory.isSwitched() != changed;

                words.add(Packets.accessoryEcho(accessory, red));
                lines.add(line("acc.setting", accessory.getName(), Accessory.switchedToAccessorySetting(red,
                    accessory.getType()).toString().toLowerCase(java.util.Locale.ROOT)));
                continue;
            }

            MarklinLocomotive train = (MarklinLocomotive) device;
            boolean on = train.getF(2) != changed, forward = train.goingForward() != changed;
            int speed = changed ? 35 : train.getSpeed();

            words.addAll(Arrays.asList(Packets.functionEcho(train, 2, on), Packets.directionEcho(train, forward),
                Packets.speedEcho(train, speed * 10)));
            lines.addAll(Arrays.asList(line("loc.settingFunction", train.getName(), 2, on ? "1" : "0"),
                line("loc.settingDirection", train.getName(), I18n.t(forward ? "loc.forwardShort" : "loc.backwardShort")),
                line("loc.settingSpeed", train.getName(), speed)));
        }
    }

    /**
     * The station repeats how all of these are, changes them all, and back, and stops the train twice.
     *
     * @param hidden whether what changes nothing about `trip` stays out of the log
     */
    private static void theStationSpeaks(String when, boolean hidden, List<?> trip, List<?> elsewhere)
    {
        final MarklinLocomotive train = (MarklinLocomotive) trip.get(0), marker = (MarklinLocomotive) elsewhere.get(0);
        final List<CS2Message> words = new ArrayList<>();
        final List<String> lines = new ArrayList<>();

        tell(elsewhere, false, words, lines);
        final List<String> expected = new ArrayList<>(lines);
        tell(trip, false, words, lines);
        List<String> logged = loggedOf(marker, words);
        logged.retainAll(lines);
        assertEquals(logged, hidden ? expected : lines, when + ", logged of what changed nothing");

        for (String way : new String[] {" changed", " changed back"})
        {
            words.clear();
            lines.clear();
            tell(trip, true, words, lines);
            logged = loggedOf(marker, words);
            logged.retainAll(lines);
            assertEquals(logged, lines, when + ", logged of what the station" + way);
        }

        for (boolean moving : new boolean[] {true, false})
        {
            logged = loggedOf(marker, Collections.singletonList(Packets.trainStop(train.getIntUID(), true)));
            assertEquals(logged.contains(line("loc.settingSpeed", train.getName(), 0)), moving || !hidden,
                when + ", logged of a stop, the train moving: " + moving);
        }
    }

    /**
     * What the station says about a trip, while its route is being set and on the way (OB-780): outside debug mode what
     * changes nothing about its train, a locomotive in the multi-unit, or the switch and signals of its route is not
     * logged, and every change is.  Another train and switch, debug mode, and all once the trip is over: logged.
     * The railway's locks are held meanwhile, and no word waits for them.
     *
     * MUTATION: in `RunControl.isOnATrip`, leave out the multi-unit, the route's commands or any of the three signals,
     * skip the trips still `claimed`, or ask `activeLocomotives`; pass `logEcho` false or true for the change of a speed,
     * function, direction, switch or stop; in `logEcho`, leave out the debug mode, or ask in a method synchronized on
     * the railway.
     */
    @Test(dataProvider = "outsideDebugAndInIt", timeOut = 120000)
    public void testWhatTheStationSaysAboutATrip(boolean debug) throws Exception
    {
        final MarklinLocomotive train = (MarklinLocomotive) mover;
        final MarklinLocomotive second = this.secondEngine(1);
        final MarklinAccessory points = model.newSwitch(71, Accessory.accessoryDecoderType.MM2, false);
        final MarklinAccessory spare = model.newSwitch(75, Accessory.accessoryDecoderType.MM2, false);
        final MarklinAccessory leaving = model.newSignal(76, Accessory.accessoryDecoderType.MM2, false);
        final MarklinAccessory guard = model.newSignal(77, Accessory.accessoryDecoderType.MM2, false);
        final MarklinAccessory entry = model.newSignal(78, Accessory.accessoryDecoderType.MM2, false);
        final List<?> elsewhere = Arrays.asList(waiter, spare);
        final List<String> times = Collections.synchronizedList(new ArrayList<>());
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        railway.getPoint("LG A").setProtectingSignal(leaving.getName());
        railway.getPoint("LG B").setProtectingSignal(guard.getName());
        railway.getPoint("LG B").setEntrySignals(Collections.singletonList(entry.getName()));

        // The signal it leaves by is commanded as its route is set, by a thread that holds that signal and the railway
        model.setSentMessageObserver(m ->
        {
            if (m.extractUID() != leaving.getUID() || !times.isEmpty()) return;

            times.add("setting " + !railway.getActiveLocomotives().containsKey(train));
            try
            {
                theStationSpeaks("while the route is set", !debug, Arrays.asList(train, second, points, guard, entry), elsewhere);
            }
            catch (Throwable e)
            {
                failure.compareAndSet(null, e);
            }
        });
        train.setCallback(Layout.CB_ROUTE_PROG, loc ->
        {
            if (times.size() != 1) return;

            times.add("driving " + railway.getActiveLocomotives().containsKey(train));
            synchronized (railway)
            {
                synchronized (railway.getActiveLocomotives())
                {
                    try
                    {
                        theStationSpeaks("on the way", !debug, Arrays.asList(train, second, points, leaving, guard, entry), elsewhere);
                    }
                    catch (Throwable e)
                    {
                        failure.compareAndSet(null, e);
                    }
                }
            }
        });

        model.debug(debug);
        assertTrue(railway.journeys().executePathByHand(TrackPlan.path(railway, "LG A", "LG M", "LG B"), train, 40,
            Layout.ALWAYS_REVERSE, -1), "precondition: not sent by hand: " + LOGGED);
        if (failure.get() != null) throw new AssertionError("on the trip: " + failure.get().getMessage(), failure.get());
        assertEquals(times, Arrays.asList("setting true", "driving true"), "precondition: when the station spoke");

        theStationSpeaks("once the trip is over", false, Arrays.asList(train, second, points, leaving, guard, entry), elsewhere);
    }

    /**
     * A speed the station sets over each of the trip's own is logged every time, though it is the same one (OB-780).
     *
     * MUTATION: in `logEcho`, keep `lastMessage` when a line is left out; or count a speed as changed only from or to 0.
     */
    @Test(timeOut = 120000)
    public void testAStationsSpeedIsLoggedEachTimeOnATrip() throws Exception
    {
        final MarklinLocomotive train = (MarklinLocomotive) mover;
        final List<CS2Message> own = Collections.synchronizedList(new ArrayList<>());

        railway.setMaxDelay(0);
        model.debug(false);
        model.setSentMessageObserver(m ->
        {
            CS2Message answer = new CS2Message(m.getCommand(), m.getHash(), true, m.getData());

            if (m.extractUID() != train.getIntUID() || m.getCommand() != CS2Message.CMD_LOCO_VELOCITY || train.getSpeed() == 0) return;

            own.add(answer);
            train.parseMessage(answer);
            train.parseMessage(Packets.speedEcho(train, 350));
        });
        assertTrue(railway.journeys().executePathByHand(TrackPlan.path(railway, "LG A", "LG M", "LG B"), train, 40,
            Layout.ALWAYS_REVERSE, -1), "precondition: not sent by hand: " + LOGGED);

        assertTrue(own.size() >= 2, "precondition: the trip sets its speed twice: " + own);
        assertEquals(Collections.frequency(new ArrayList<>(LOGGED), line("loc.settingSpeed", train.getName(), 35)), own.size(),
            "each speed the station set: " + LOGGED);
    }

    /**
     * What a trip commands changes nothing when it comes back, as the program has set its own state before it sends
     * (OB-780): a station that answers at once, before the setter returns, leaves no line outside debug mode.
     *
     * MUTATION: in `MarklinLocomotive.setSpeed`, `setDirection` or `sendFunction`, or in `MarklinAccessory.setSwitched`,
     * send first and set the state after.
     */
    @Test(dataProvider = "outsideDebugAndInIt", timeOut = 120000)
    public void testATripsOwnCommandsComeBackUnlogged(boolean debug) throws Exception
    {
        final MarklinLocomotive train = (MarklinLocomotive) mover;
        final MarklinLocomotive second = this.secondEngine(-0.5);
        final MarklinAccessory points = model.newSwitch(71, Accessory.accessoryDecoderType.MM2, false);
        final List<String> answered = Collections.synchronizedList(new ArrayList<>());

        train.setCallback(Layout.CB_ROUTE_START, loc -> loc.setF(2, true));
        train.setCallback(Layout.CB_ROUTE_END, loc -> loc.setF(2, false));

        model.debug(debug);
        LOGGED.clear();
        model.setSentMessageObserver(m ->
        {
            CS2Message answer = new CS2Message(m.getCommand(), m.getHash(), true, m.getData());

            for (MarklinLocomotive loc : Arrays.asList(train, second))
            {
                if (loc.getIntUID() == m.extractUID()) answered.add(loc.getName() + " " + m.getCommand());
                loc.parseMessage(answer);
            }
            if (points.getUID() == m.extractUID()) answered.add(points.getName() + " " + m.getCommand());
            points.parseMessage(answer);
        });

        // There over the switch, back, and by the point it turns at
        for (String[] way : new String[][] {{"LG A", "LG M", "LG B"}, {"LG B", "LG A"}, {"LG A", "LG R", "LG B"}})
        {
            assertTrue(railway.journeys().executePathByHand(TrackPlan.path(railway, way), train, 40,
                Layout.ALWAYS_REVERSE, -1), "precondition: not sent by hand: " + LOGGED);
        }

        for (MarklinLocomotive loc : Arrays.asList(train, second))
        {
            for (int kind : new int[] {CS2Message.CMD_LOCO_VELOCITY, CS2Message.CMD_LOCO_DIRECTION, CS2Message.CMD_LOCO_FUNCTION})
            {
                assertTrue(answered.contains(loc.getName() + " " + kind), "precondition: no command " + kind + ": " + answered);
            }
        }
        assertTrue(answered.contains(points.getName() + " " + CS2Message.CMD_ACC_SWITCH), "precondition: no switch: " + answered);

        if (!debug) assertSaidOnly("infoExecutingPathForLocomotive", "infoLocomotiveFinishedPath");
        else assertTrue(LOGGED.contains(line("loc.settingSpeed", train.getName(), 40)), "debug mode has the answers: " + LOGGED);
    }
}
