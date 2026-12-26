package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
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
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;
import support.LayoutSandbox;
import support.LogTap;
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
public class testTheLogDuringARun
{
    private static final int S88 = 47640;
    private static final String AUTO = "autolayout.";

    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static Locomotive mover, waiter;

    private static final Logger STATION_LOG = Logger.getLogger(MarklinControlStation.class.getName());
    private static final List<String> LOGGED = Collections.synchronizedList(new ArrayList<>());
    private static final Handler TAP = LogTap.messagesInto(LOGGED);

    private Layout railway;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = LayoutSandbox.open();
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
        if (sandbox != null) sandbox.close();
    }

    @BeforeMethod
    public void aRailway() throws Exception
    {
        model.debug(true);
        railway = TrackPlan.on(model, S88).stations("LG A", "LG B", "LG C", "LG D").plain("LG M", "LG R")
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

        List<String> marked = linesWithTheirLevels();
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

    /** What the railway logs from now on, each line after its level. */
    private List<String> linesWithTheirLevels() throws Exception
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
}
