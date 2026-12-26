package core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Journeys;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.RunControl;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinFeedback;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;

/**
 * A dispatch that fails says the right thing about restarting (MT-327, MT-328): a hand dispatch with autonomy stopped
 * and a run each get their own sentence.
 *
 * The trap: `stopLocomotives()` clears `running` and the handler calls it before it logs, so `wasRunning` has to be
 * captured first.
 *
 * MUTATION: move the `final boolean wasRunning = this.running;` below `stopLocomotives()` and the running case fails
 * while the hand-dispatch case stays green.
 *
 * @author Adam
 */
public class testAFailedDispatchSaysWhichKindItWas
{
    private static MarklinControlStation model;

    /**
     * A copy of a fixture, so `init` does not load whatever railway this machine happens to have: nothing here reads
     * the diagram, but `init` points at the layout preference regardless.
     * `regression.testSwitchingToACentralStationLayout` ratchets the number of classes that skip this.
     */
    private static support.LayoutSandbox sandbox;

    /** Everything the model logged while a claim was running */
    private static final List<String> LOGGED = Collections.synchronizedList(new ArrayList<String>());

    private static java.util.logging.Handler tap;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("single-switch"));

        model = support.TestStation.simulatedInDebug();

        // THE LOG, READ AT ITS OWN LOGGER: `MarklinControlStation.log(String)` ends in `log.info(message)`, so no hook
        // is added to the program for the sake of the test.
        tap = support.LogTap.messagesInto(LOGGED);

        java.util.logging.Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (tap != null)
            {
                java.util.logging.Logger.getLogger(MarklinControlStation.class.getName())
                    .removeHandler(tap);
            }
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    /**
     * MT-327: with autonomy NOT running, the message says there is nothing to restart.
     */
    @Test
    public void testAHandDispatchIsNotToldToPressStart() throws Exception
    {
        Locomotive loc = failADispatch("HD_FROM", 1440, "HD_TO", 1441, false);

        String handDispatch = I18n.f("autolayout.errorHandDispatchFailed", loc.getName());
        String autonomyStopped = I18n.f("autolayout.errorRunStoppedByFailure", loc.getName());

        assertTrue(LOGGED.contains(handDispatch),
            "a hand dispatch failed with autonomy stopped and the log did not say so. Expected: \""
            + handDispatch + "\". What was logged: " + tail());

        assertFalse(LOGGED.contains(autonomyStopped),
            "a hand dispatch failed with autonomy stopped and the log said autonomy had stopped"
            + " ITSELF and could be started again - which sends the operator to press Start over"
            + " something that was never running");
    }

    /**
     * MT-328: with autonomy running, the old sentence is the right one and is still said: a message that always says
     * "nothing to restart" would pass the claim above.
     */
    @Test(dependsOnMethods = "testAHandDispatchIsNotToldToPressStart")
    public void testARunThatStopsItselfStillSaysToStartItAgain() throws Exception
    {
        Locomotive loc = failADispatch("RUN_FROM", 1442, "RUN_TO", 1443, true);

        String handDispatch = I18n.f("autolayout.errorHandDispatchFailed", loc.getName());
        String autonomyStopped = I18n.f("autolayout.errorRunStoppedByFailure", loc.getName());

        assertTrue(LOGGED.contains(autonomyStopped),
            "a path failed while autonomy WAS running and the log did not say the run had stopped"
            + " itself. Expected: \"" + autonomyStopped + "\". What was logged: " + tail()
            + ". If this says the hand-dispatch sentence instead, `wasRunning` is being read after"
            + " stopLocomotives() has already cleared it");

        assertFalse(LOGGED.contains(handDispatch),
            "a run that stopped itself was described as a hand dispatch with nothing to restart");
    }

    /**
     * A run whose railway is made invalid can dispatch nothing, so it ends, saying why once, rather than choosing and
     * being refused for good (with a Minimum Delay of 0, in a tight loop).
     *
     * MUTATION: in `Layout.runLocomotive`, take out the invalid-or-retired check at the top of the loop.  And: in
     * `RunControl.endTheRun`, take out the `if (!owner.running) return;` (two lines then, timing allowing).
     */
    @Test
    public void testARunOnARailwayMadeInvalidEndsAndSaysWhy() throws Exception
    {
        Layout layout = aRunGoingNowhere("IV", 1444);

        try
        {
            layout.invalidate("deliberately invalid");

            String why = I18n.t("autolayout.infoRunEndedInvalid");

            assertTrue(support.Settle.until(() -> !layout.isRunning(), 5000), "a run on a railway made invalid did not"
                + " end, so it goes on choosing and being refused until the operator stops it: " + tail());
            assertTrue(support.Settle.until(() -> LOGGED.contains(why), 2000), "the run ended without saying why: "
                + tail());
            assertTrue(Collections.frequency(LOGGED, why) == 1, "the end was said more than once: " + tail());
        }
        finally
        {
            layout.stopLocomotives();
        }
    }

    /**
     * The same for a railway retired under its run (a configuration loaded without stopping it), with its own reason.
     *
     * MUTATION: in `Layout.runLocomotive`, pass the invalid reason for both cases.
     */
    @Test
    public void testARunOnARetiredRailwayEndsAndSaysWhy() throws Exception
    {
        Layout layout = aRunGoingNowhere("RT", 1448);

        try
        {
            RunControl.retireEveryLayout();

            assertTrue(support.Settle.until(() -> !layout.isRunning(), 5000), "a run on a retired railway did not end: "
                + tail());
            assertTrue(support.Settle.until(() -> LOGGED.contains(I18n.t("autolayout.infoRunEndedRetired")), 2000),
                "the run on a retired railway did not say why it ended: " + tail());
        }
        finally
        {
            layout.stopLocomotives();
        }
    }

    /**
     * A run over a run is refused in the railway itself: a second Start, or a timetable, starts no second thread per
     * train and says to wait.
     *
     * MUTATION: in `RunControl.claimTheRun`, take out the `return 0`.
     */
    @Test
    public void testARunOverARunIsRefused() throws Exception
    {
        Layout layout = aRunGoingNowhere("RR", 1452);

        try
        {
            String started = I18n.f("autolayout.infoAutonomousLocomotiveStarted",
                layout.getLocomotivesToRun().iterator().next().getName());
            String refused = I18n.t("autolayout.ui.infoWaitForActiveLocomotivesToStop");

            LOGGED.clear();
            layout.runLocomotives();

            assertFalse(LOGGED.contains(started), "a second Start started the train again over the run: " + tail());
            assertTrue(LOGGED.contains(refused), "a second Start was not told to wait: " + tail());
            assertFalse(layout.executeTimetable(), "a timetable started over the run");
        }
        finally
        {
            layout.stopLocomotives();
        }
    }

    /**
     * A run claimed and then stopped, before its thread gets going, starts nothing: Graceful Stop is offered from the
     * claim on, and a stop pressed then counts, for full autonomy and for a timetable alike.
     *
     * MUTATION: in `RunControl.takeTheClaim`, take out `owner.running && `.  And: in
     * `TimetableRun.executeTimetableInternal`, take out the `stopLocomotives()` for no entry.
     */
    @Test
    public void testAStopAfterTheClaimStartsNothing() throws Exception
    {
        Layout layout = aRailwayGoingNowhere("SC", 1456);
        Locomotive train = layout.getLocomotivesToRun().iterator().next();
        List<Edge> path = new ArrayList<>(Collections.singletonList(layout.createEdge("SC0", "SC1")));

        layout.setTimetable(new ArrayList<>(Collections.singletonList(new TimetablePath(train, path, 0))));

        int claim = layout.runs().claimTheRun(false);
        assertTrue(claim > 0, "precondition: the railway could not be claimed");
        layout.stopLocomotives();
        layout.runLocomotives(claim);

        assertFalse(LOGGED.contains(I18n.f("autolayout.infoAutonomousLocomotiveStarted", train.getName())),
            "a run stopped after its claim started its trains: " + tail());

        claim = layout.runs().claimTheRun(false);
        assertTrue(claim > 0, "precondition: the railway could not be claimed again");
        layout.stopLocomotives();
        layout.executeTimetable(layout.runs().stopsOrdered(), layout.runs().gracefulStops(), claim);

        assertFalse(LOGGED.contains(I18n.f("autolayout.infoExecutionStartedFromIndex", 1)),
            "a timetable stopped after its claim started: " + tail());
        assertFalse(layout.isRunning(), "a run stopped after its claim is still running");

        // And a timetable with no entry gives its claim back, as no entry's thread would
        layout.setTimetable(new ArrayList<>());
        layout.executeTimetable();

        assertFalse(layout.isRunning(), "a timetable with no entry kept the railway claimed");
    }

    /**
     * A claim's number runs one run: once taken up, the same number starts nothing more (OB-576).
     *
     * MUTATION: in `RunControl.takeTheClaim`, take out `if (now && claim != 0) owner.claims++;`.
     */
    @Test
    public void testAClaimIsTakenUpOnce() throws Exception
    {
        Layout layout = aRailwayGoingNowhere("TO", 1466);
        String started = I18n.f("autolayout.infoAutonomousLocomotiveStarted",
            layout.getLocomotivesToRun().iterator().next().getName());

        try
        {
            int claim = layout.runs().claimTheRun(false);
            layout.runLocomotives(claim);
            assertTrue(LOGGED.contains(started), "precondition: the claimed run started nothing: " + tail());

            LOGGED.clear();
            layout.runLocomotives(claim);
            assertFalse(LOGGED.contains(started), "one claim started its trains twice: " + tail());
        }
        finally
        {
            layout.stopLocomotives();
        }
    }

    /**
     * No run starts while Return Home plans: its claim holds the railway from the press, so a Start, or a timetable
     * with no door, that passed the window's busy check meanwhile is refused.
     *
     * MUTATION: in `RunControl.claimTheRun`, take out `|| owner.stagingInProgress && !staging`.
     */
    @Test
    public void testNoRunStartsWhileReturnHomePlans() throws Exception
    {
        Layout layout = aRailwayGoingNowhere("RP", 1460);

        try
        {
            assertTrue(layout.runs().claimTheRun(true) != 0, "precondition: Return Home could not claim the railway");
            assertFalse(layout.runs().claimTheRun(false) != 0, "Start claimed the railway while Return Home planned");
            layout.runLocomotives();
            assertFalse(layout.isAutoRunning(), "a run started while Return Home planned: " + tail());
        }
        finally
        {
            layout.stopLocomotives();
            layout.setStagingInProgress(false);
        }
    }

    /**
     * A run whose route list throws gives its claim back, for full autonomy and a timetable alike: the railway is not
     * left claimed with nothing running, which only Graceful Stop would clear.
     *
     * MUTATION: in `RunControl.takeTheClaim`, take out the finally's `stopLocomotives()`.
     */
    @Test
    public void testARunWhoseRoutesThrowGivesItsClaimBack() throws Exception
    {
        Layout layout = aRailwayGoingNowhere("RW", 1462);

        support.Reflect.set(Layout.class, layout, "control", java.lang.reflect.Proxy.newProxyInstance(
            ViewListener.class.getClassLoader(), new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
            {
                if ("applyAutonomyRouteActivations".equals(method.getName())) throw new IllegalStateException("routes");
                return method.invoke(model, args);
            }));

        for (boolean timetable : new boolean[] {false, true})
        {
            try
            {
                if (timetable) layout.executeTimetable(); else layout.runLocomotives();
                fail("precondition: the route list did not throw");
            }
            catch (IllegalStateException expected)
            {
                assertFalse(layout.isRunning(), "a run whose route list threw kept the railway claim (timetable: "
                    + timetable + ")");
            }
        }
    }

    /**
     * A run started with two trains on a railway of two points each and no edges, so each train looks for a path and
     * finds none, with no delays; `name` prefixes the points, from feedback `sensor`.
     */
    private static Layout aRunGoingNowhere(String name, int sensor) throws Exception
    {
        Layout layout = aRailwayGoingNowhere(name, sensor);

        layout.runLocomotives();

        assertTrue(layout.isAutoRunning(), "precondition: the run did not start: " + tail());

        return layout;
    }

    /** That railway, its trains set to run and not started. */
    private static Layout aRailwayGoingNowhere(String name, int sensor) throws Exception
    {
        LOGGED.clear();

        Layout layout = new Layout(model);
        List<Locomotive> trains = new ArrayList<>();

        layout.setMinDelay(0);
        layout.setMaxDelay(0);

        for (int i = 0; i < 2; i++)
        {
            MarklinFeedback at = model.newFeedback(sensor + i, null);

            model.setFeedbackState(at.getName(), true);
            layout.createPoint(name + i, true, at.getName());

            trains.add(model.getLocByName(model.getLocList().get(i)));
            layout.getPoint(name + i).setLocomotive(trains.get(i));
        }

        layout.setLocomotivesToRun(trains);

        return layout;
    }

    /**
     * Builds a two-point railway, makes the dispatch throw part way, and returns the locomotive.
     */
    private static Locomotive failADispatch(String fromName, int fromSensor, String toName,
        int toSensor, boolean running) throws Exception
    {
        LOGGED.clear();

        Layout layout = new Layout(model);

        MarklinFeedback from = model.newFeedback(fromSensor, null);
        MarklinFeedback to = model.newFeedback(toSensor, null);

        model.setFeedbackState(from.getName(), true);
        model.setFeedbackState(to.getName(), false);

        layout.createPoint(fromName, true, from.getName());
        layout.createPoint(toName, true, to.getName());
        layout.createEdge(fromName, toName);

        Locomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.getPoint(fromName).setLocomotive(loc);

        List<Edge> path = new ArrayList<>();

        path.add(layout.getEdge(fromName, toName));

        assertNotNull(path.get(0), "the fixture produced no edge, so nothing below is exercised");

        // The throw, after the path has been locked - as in `testAFailedPathStopsTheRunAndGivesTheTrackBack`.
        loc.setCallback(Layout.CB_ROUTE_START, l ->
        {
            throw new RuntimeException("deliberate mid-path failure");
        });

        if (running) layout.runLocomotives();

        try
        {
            layout.executePath(path, loc, 20, null);

            fail("executePath swallowed the failure, so the handler that writes the message never ran");
        }
        catch (RuntimeException expected)
        {
            // Not swallowed - executeTimetable's retry loop depends on that.
        }
        finally
        {
            loc.setCallback(Layout.CB_ROUTE_START, null);
        }

        return loc;
    }

    /** What goes wrong after the Error: nothing, or every log line, accessory and signal with either kind. */
    private static final Runnable[] AFTERWARDS =
    {
        () -> { },
        () -> { throw new IllegalStateException("deliberate, afterwards"); },
        () -> { throw new LinkageError("deliberate, afterwards"); }
    };

    /**
     * A Java Error part way through a trip is cleaned up after as an exception is, though the log and the signals fail
     * from then on too (OB-630): otherwise the train drives on, its track held, with nothing watching it.
     *
     * MUTATION: in `Journeys.executePath`, catch `RuntimeException` alone.  Or: take the first of its two guards off.
     * Or: in `PathLocks.refreshOneSignal`, catch `Exception` alone.
     */
    @Test
    public void testAnErrorPartWayStopsTheTrainAndGivesTheTrackBack() throws Exception
    {
        for (int i = 0; i < AFTERWARDS.length; i++)
        {
            failWithAnError("autolayout.infoPreArrivalSpeedForLocomotive", 1470 + 2 * i, AFTERWARDS[i], false);
        }
    }

    /**
     * The same for an Error while the route is being locked, its first switch about to be thrown.
     *
     * MUTATION: in `PathLocks.configureAndLockPath`, catch `RuntimeException` alone at the end of the lock loop.  Or:
     * take the guard off the release after it.  Or: in `handleMisconfiguredPath`, catch `RuntimeException` alone.
     */
    @Test
    public void testAnErrorWhileTheRouteIsLockedStopsTheTrainAndGivesTheTrackBack() throws Exception
    {
        for (int i = 0; i < AFTERWARDS.length; i++)
        {
            failWithAnError("autolayout.infoConfiguringAccessory", 1476 + 2 * i, AFTERWARDS[i], false);
        }
    }

    /**
     * A train that cannot be told to stop after either Error still gives its track back, and the first Error is the one
     * that reaches the caller.
     *
     * MUTATION: in `Journeys.executePath`, catch `RuntimeException` alone around `setSpeed(0)`.  Or: in
     * `PathLocks.handleMisconfiguredPath`, take `setSpeed(0)` out of its try.
     */
    @Test
    public void testAStopThatFailsTooStillGivesTheTrackBack() throws Exception
    {
        for (int i = 1; i < AFTERWARDS.length; i++)
        {
            failWithAnError("autolayout.infoPreArrivalSpeedForLocomotive", 1480 + 2 * i, AFTERWARDS[i], true);
            failWithAnError("autolayout.infoConfiguringAccessory", 1484 + 2 * i, AFTERWARDS[i], true);
        }
    }

    /**
     * A failure in the wait for the switches, once the whole route is locked, gives the track back like any other
     * (OB-631): held on, it would be shut to every train until a reload.  So does one in asking whether to wait at all.
     *
     * MUTATION: in `PathLocks.configureAndLockPath`, catch `Error` alone, or `RuntimeException` alone, around
     * `validatePathActuation`.  Or: ask `owner.isSimulate()` before that try.
     */
    @Test
    public void testAFailureInTheWaitForTheSwitchesGivesTheTrackBack() throws Exception
    {
        failOnALockedRoute("getAccessoryByName in validatePathActuation", 1500);
        failOnALockedRoute("isSimulation in configureAndLockPath", 1570);
    }

    /**
     * And one after the wait, as the train is about to set off: here, as the track power is read.
     *
     * MUTATION: in `Journeys.executePath`, take out the `giveBackUnrun` of a route never under way.
     */
    @Test
    public void testAFailureBeforeATrainSetsOffGivesTheTrackBack() throws Exception
    {
        failOnALockedRoute("getPowerState in executePathInternal", 1512);
    }

    /** Either kind of failure there, with each of AFTERWARDS. */
    private static void failOnALockedRoute(String where, int sensor) throws Exception
    {
        for (int i = 0; i < AFTERWARDS.length; i++)
        {
            failWith(new IllegalStateException("deliberate"), where, sensor + 4 * i, AFTERWARDS[i], false);
            failWith(new NoClassDefFoundError("deliberate"), where, sensor + 4 * i + 2, AFTERWARDS[i], false);
        }
    }

    /**
     * A second dispatch of a train that fails before it locks anything leaves the first one its claim, its track and
     * its speed, whether the first is locking its route or under way, and the first arrives (OB-631).
     *
     * MUTATION: in `Journeys.isOnAnotherTrip`, always no.
     */
    @Test
    public void testASecondDispatchThatFailsLeavesTheFirstItsTrack() throws Exception
    {
        Throwable[] kinds = {new IllegalStateException("deliberate"), new NoClassDefFoundError("deliberate")};

        for (int i = 0; i < 4; i++)
        {
            boolean locking = i < 2;
            Throwable failure = kinds[i % 2];
            String what = (locking ? "locking, " : "under way, ") + failure.getClass().getSimpleName() + ": ";
            Two two = new Two("S2", 1530 + 3 * i);
            int[] sends = {0};

            Runnable second = () ->
            {
                if (sends[0]++ > 0) return;

                try
                {
                    two.layout.executePath(two.path, two.train, 40, null);
                    fail(what + "precondition: the second dispatch did not fail");
                }
                catch (RuntimeException | Error thrown)
                {
                    assertSame(thrown, failure, what + "another failure reached the second dispatch's caller");
                }

                assertTrue(two.layout.runs().isAlreadyUnderway(two.train), what + "the first dispatch lost its train");
                assertTrue(two.edge.isLockHeld(two.train), what + "the first dispatch lost its track");
                assertEquals(two.train.getSpeed(), 30, what + "the first dispatch's train was given another speed");
            };

            two.hook((said, on) ->
            {
                if (locking && "autolayout.infoConfiguringAccessory".equals(said)) second.run();
                if ("autolayout.errorLocomotiveBusy".equals(said)) throw failure;
            });

            two.train.setSpeed(30);
            if (!locking) two.train.setCallback(Layout.CB_ROUTE_START, l -> second.run());

            assertTrue(two.layout.executePath(two.path, two.train, 40, null), what + "the first dispatch was refused");
            assertTrue(sends[0] > 0, what + "precondition: there was no second dispatch");
            assertSame(two.layout.getPoint("S2_TO").getCurrentLocomotive(), two.train, what + "the first did not arrive");
            assertFalse(two.edge.isLockHeld(two.train), what + "the first did not give its track back");
        }
    }

    /**
     * A route already given back is not given back again by a failure after it, which would free the track another train
     * has taken since (OB-631): one that failed while locking, one whose switch did not confirm, and one a stop overtook.
     *
     * MUTATION: in `Journeys.executePathInternal`, set `mine.unrunAt` before `configureAndLockPath`; or drop
     * `mine.unrunAt = null;` before `giveBackUnrun`.
     */
    @Test
    public void testATrackGivenBackIsNotTakenFromTheNextTrain() throws Exception
    {
        String locking = "autolayout.infoConfiguringAccessory", unconfirmed = "autolayout.errorPathMisconfigured",
            stopped = "autolayout.log.notSentAfterTheStop";
        String[][] failsThenGivesBack = {{locking, unconfirmed}, {unconfirmed, unconfirmed}, {stopped, stopped}};
        int waited = Layout.PATH_VALIDATION_MS;

        try
        {
            Layout.PATH_VALIDATION_MS = 100;

            for (int i = 0; i < failsThenGivesBack.length; i++)
            {
                String fails = failsThenGivesBack[i][0], givesBack = failsThenGivesBack[i][1], what = fails + ": ";
                Two two = new Two("GB", 1550 + 3 * i);
                RuntimeException failure = new IllegalStateException("deliberate");
                Boolean[] tookIt = {null};

                two.layout.setSimulate(!fails.equals(unconfirmed));
                two.hook((said, on) ->
                {
                    // Not from the other train's own locking
                    if (tookIt[0] != null || on != two.train) return;
                    if (fails.equals(stopped) && locking.equals(said)) two.layout.stopEveryTrainWhereItIs();

                    if (givesBack.equals(said))
                    {
                        tookIt[0] = false;
                        tookIt[0] = two.layout.configureAndLockPath(Collections.singletonList(two.otherEdge), two.other);
                    }
                    if (fails.equals(said)) throw failure;
                });

                try
                {
                    two.layout.executePath(two.path, two.train, 40, null);
                    fail(what + "the failure never reached the caller");
                }
                catch (IllegalStateException thrown)
                {
                    assertSame(thrown, failure, what + "another failure reached the caller");
                }

                assertEquals(tookIt[0], Boolean.TRUE, what + "precondition: whether the other train took the track "
                    + tail());
                assertTrue(two.otherEdge.isLockHeld(two.other), what + "the other train's track was freed under it");
                assertTrue(two.layout.runs().isAlreadyUnderway(two.other), what + "the other train lost its claim");
                assertSame(two.layout.getPoint("GB_TO").getCurrentLocomotive(), two.other, what + "it lost its destination");
                assertSame(two.layout.getPoint("GB_FROM").getCurrentLocomotive(), two.train, what + "the train moved");
                assertFalse(two.layout.runs().isAlreadyUnderway(two.train), what + "the train still counts as under way");
            }
        }
        finally
        {
            Layout.PATH_VALIDATION_MS = waited;
        }
    }

    /**
     * A failure once a trip has ended leaves the train's next trip, begun meanwhile, its claim, track and speed, and does
     * not say the train was stopped (OB-631).
     *
     * MUTATION: in `Journeys.isOnAnotherTrip`, always no.  Or: in `executePath`, the sentence whatever trip the train is on.
     */
    @Test
    public void testAFailureAfterATripLeavesTheNextOneItsTrack() throws Exception
    {
        Two two = new Two("AT", 1565);
        RuntimeException failure = new IllegalStateException("deliberate");
        MarklinFeedback next = model.newFeedback(1568, null);

        model.setFeedbackState(next.getName(), false);
        two.layout.createPoint("AT_NEXT", true, next.getName());

        Edge onward = two.layout.createEdge("AT_TO", "AT_NEXT");
        Boolean[] claimed = {null}, told = {false};

        two.hook((said, on) ->
        {
            if (said.equals("autolayout.errorHandDispatchFailed")) told[0] = true;
            if (!"autolayout.infoLocomotiveFinishedPath".equals(said)) return;

            claimed[0] = two.layout.configureAndLockPath(Collections.singletonList(onward), two.train);
            two.train.setSpeed(30);
            throw failure;
        });

        two.failsWith(two.path, failure);

        assertEquals(claimed[0], Boolean.TRUE, "precondition: whether the next trip claimed its route " + tail());
        assertTrue(two.layout.runs().isAlreadyUnderway(two.train), "the next trip lost its claim");
        assertTrue(onward.isLockHeld(two.train), "the next trip lost its track");
        assertEquals(two.train.getSpeed(), 30, "the next trip's train was given another speed");
        assertFalse(told[0], "the log says the train was stopped");
    }

    /**
     * A failure once a trip has ended gives nothing back again: the track beside its own, which another train took
     * meanwhile, stays that train's (OB-633).
     *
     * MUTATION: in `Layout.unlockPath`, record nothing as given back at its end.
     */
    @Test
    public void testAFailureAfterATripLeavesAnotherTrainItsTrack() throws Exception
    {
        Two two = new Two("AO", 1860);
        RuntimeException failure = new IllegalStateException("deliberate");
        Boolean[] claimed = {null};

        support.Settle.simulate(two.layout);
        two.hook((said, on) ->
        {
            if (!"autolayout.infoLocomotiveFinishedPath".equals(said)) return;

            two.edge.getEnd().setLocomotive(null);
            support.Settle.until(() -> !model.getFeedbackState(two.edge.getEnd().getS88()), 10000);
            claimed[0] = two.layout.configureAndLockPath(Collections.singletonList(two.otherEdge), two.other);
            throw failure;
        });

        two.failsWith(two.path, failure);

        assertEquals(claimed[0], Boolean.TRUE, "precondition: whether the other train claimed its route " + tail());
        assertTrue(two.otherEdge.isLockHeld(two.other), "the other train's track was given back under it");
    }

    /**
     * Until a failed trip is cleaned up its train is under way: a second dispatch then, here from the station the trip
     * was to reach, is refused, and the train stands where it was last seen with its home, ready to go again (OB-632).
     *
     * MUTATION: in `Journeys.executePath`, `this.endTrip(loc, mine);` before `owner.stopLocomotives();`.
     */
    @Test
    public void testASecondDispatchDuringAFailuresCleanupIsRefused() throws Exception
    {
        Two two = new Two("DC", 1570);
        RuntimeException failure = new IllegalStateException("deliberate");
        List<Edge> onward = Collections.singletonList(two.onward("DC_NEXT", 1573));
        Boolean[] went = {null}, listed = {null};
        Thread second = new Thread(() -> went[0] = two.layout.executePath(onward, two.train, 40, null), "second-dispatch");

        two.layout.rebuildHomeStations();
        assertSame(two.layout.getHomeStations().get(two.train), two.edge.getStart(), "precondition: the train's home");

        second.setDaemon(true);
        two.train.setCallback(Layout.CB_ROUTE_START, l ->
        {
            if (Thread.currentThread() != second) throw failure;
        });
        two.hook((said, on) ->
        {
            if (!"autolayout.errorHandDispatchFailed".equals(said)) return;

            listed[0] = two.layout.getActiveLocomotives().containsKey(two.train);
            second.start();
            second.join(20000);
        });

        two.failsWith(two.path, failure);

        assertEquals(went[0], Boolean.FALSE, "a train whose failed trip was still being cleaned up was sent again, from a"
            + " station it never reached " + tail());
        assertEquals(listed[0], Boolean.TRUE, "the train was off the list of trains under way before its track was back");
        assertSame(two.edge.getStart().getCurrentLocomotive(), two.train, "the train is not where it was last seen");
        assertSame(two.layout.getHomeStations().get(two.train), two.edge.getStart(), "the train lost its home");
        assertFalse(two.layout.runs().isAlreadyUnderway(two.train), "the train still counts as under way");

        two.train.setCallback(Layout.CB_ROUTE_START, l -> { });
        assertTrue(two.layout.executePath(two.path, two.train, 40, null), "the train could not go again " + tail());
        assertSame(two.edge.getEnd().getCurrentLocomotive(), two.train, "and did not arrive");
    }

    /**
     * The way a timetable reaches it: run in parallel, the train's second entry tries as its first one's trip fails.  It is
     * refused, the run ends as unfinished, and the train and both entries are still there.
     *
     * MUTATION: as above.
     */
    @Test(timeOut = 120000)
    public void testATimetablesNextEntryIsRefusedWhileTheTrainsTripFails() throws Exception
    {
        Two two = new Two("TT", 1613);
        CountDownLatch trying = new CountDownLatch(1), cleaning = new CountDownLatch(1), busy = new CountDownLatch(1);
        List<Edge> onward = new ArrayList<Edge>(Collections.singletonList(two.onward("TT_NEXT", 1616)))
        {
            // The first thing asked of an entry's path in an attempt
            @Override
            public boolean isEmpty()
            {
                if (calledFrom("pathFromWhereItStands"))
                {
                    trying.countDown();
                    await(cleaning);
                }

                return super.isEmpty();
            }
        };
        int[] sent = {0};

        two.layout.setMinDelay(0);
        two.layout.setMaxDelay(0);
        two.train.setPreferredSpeed(40);
        two.train.setCallback(Layout.CB_ROUTE_START, l ->
        {
            if (sent[0]++ > 0) return;

            await(trying);
            throw new IllegalStateException("deliberate");
        });
        two.hook((said, on) ->
        {
            if ("autolayout.errorLocomotiveBusy".equals(said)) busy.countDown();
            if (!"autolayout.errorRunStoppedByFailure".equals(said)) return;

            assertEquals(trying.getCount(), 0, "precondition: the second entry never tried");
            cleaning.countDown();
            support.Settle.until(() -> busy.getCount() == 0 || support.Trips.isClaimed(two.layout, two.train), 10000);
        });
        two.layout.setTimetable(new ArrayList<>(java.util.Arrays.asList(new TimetablePath(two.train, two.path, 0),
            new TimetablePath(two.train, onward, 0))));

        assertFalse(two.layout.executeTimetable(), "a run whose trip failed ended as finished " + tail());

        assertEquals(cleaning.getCount(), 0, "precondition: the first entry's trip never failed " + tail());
        assertEquals(busy.getCount(), 0, "the second entry was not refused " + tail());
        assertEquals(sent[0], 1, "the second entry set off from a station the train never reached");
        assertFalse(two.layout.isRunning(), "the railway still counts as running");
        assertSame(two.edge.getStart().getCurrentLocomotive(), two.train, "the train is not where it was last seen");
        assertEquals(two.layout.getTimetable().size(), 2, "the train's entries left the timetable");
    }

    /**
     * A failed trip ends though giving its track back fails too, and that failure is the one its caller gets: otherwise
     * the train would read as under way until a reload.  Nor does it wait for a sensor any more.
     *
     * MUTATION: in `Journeys.executePath`, end the trip after the unlock without the `finally`.  Or: in `Journeys.endTrip`,
     * take out `updatePendingS88`.
     */
    @Test
    public void testAFailedTripEndsThoughItsTrackCannotBeGivenBack() throws Exception
    {
        Two two = new Two("UT", 1610);
        RuntimeException unlocking = new IllegalStateException("deliberate, in the unlock");
        List<Edge> path = new ArrayList<Edge>(two.path)
        {
            @Override
            public Edge get(int index)
            {
                if (calledFrom("unlockPath")) throw unlocking;

                return super.get(index);
            }
        };
        @SuppressWarnings("unchecked")
        java.util.Map<Locomotive, String> awaited =
            (java.util.Map<Locomotive, String>) support.Reflect.get(Layout.class, two.layout, "locomotivePendingS88");

        two.train.setCallback(Layout.CB_ROUTE_START, l ->
        {
            two.train.setSpeed(30);
            awaited.put(two.train, "1612");
            throw new IllegalStateException("deliberate");
        });

        two.failsWith(path, unlocking);

        assertFalse(two.layout.runs().isAlreadyUnderway(two.train), "the train still counts as under way");
        assertFalse(two.layout.isRunning(), "the railway still counts as running");
        assertEquals(two.train.getSpeed(), 0, "the train was not stopped");
        assertFalse(awaited.containsKey(two.train), "the train still waits for a sensor");
    }

    /**
     * A train that fails beyond a station on its way is stood there with the station's signal red: until its trip ends it
     * was only passing, which the signal does not show (OB-315).
     *
     * MUTATION: in `Journeys.endTrip`, take out the loop over the route.
     */
    @Test
    public void testAFailedTrainsStationIsProtected() throws Exception
    {
        Two two = new Two("SG", 1606);
        Accessory signal = model.newSwitch(193, Accessory.accessoryDecoderType.MM2, false);
        List<Edge> path = java.util.Arrays.asList(two.edge, two.onward("SG_NEXT", 1609));

        signal.setSwitched(false);
        two.edge.getEnd().setProtectingSignals(Collections.singletonList(signal.getName()));

        assertEquals(two.redAsItFails(path, signal, "autolayout.infoPreArrivalSpeedForLocomotive"), Boolean.FALSE,
            "precondition: whether the signal was red over a train passing through");
        assertSame(two.edge.getEnd().getCurrentLocomotive(), two.train, "precondition: the train is not where it was seen");
        assertTrue(signal.isRed(), "a train stands at the station and its signal is not red");
    }

    /**
     * A signal that a failed route held green, and that also protects a platform where another train stands, is red once
     * the trip has ended, though the failed train never reached the station it shares it with (OB-340).
     *
     * MUTATION: as above.
     */
    @Test
    public void testAFailedRoutesSharedSignalProtectsTheOtherTrain() throws Exception
    {
        Two two = new Two("SS", 1617);
        Accessory signal = model.newSwitch(194, Accessory.accessoryDecoderType.MM2, false);
        List<Edge> path = java.util.Arrays.asList(two.edge, two.onward("SS_NEXT", 1620));

        path.get(1).addConfigCommand(signal.getName(), Accessory.accessorySetting.GREEN);
        two.edge.getEnd().setProtectingSignals(Collections.singletonList(signal.getName()));
        two.otherEdge.getStart().setProtectingSignals(Collections.singletonList(signal.getName()));
        signal.setState(Accessory.accessorySetting.RED);

        assertEquals(two.redAsItFails(path, signal, "autolayout.infoLocomotiveStarted"), Boolean.FALSE,
            "precondition: whether the signal was red under the route that sets it");
        assertSame(two.otherEdge.getStart().getCurrentLocomotive(), two.other, "precondition: the other train has gone");
        assertTrue(signal.isRed(), "another train stands at a platform whose signal was left green");
    }

    /**
     * A dispatch sent as the train's trip ends, once that trip is off the list of trains under way, keeps its own claim
     * (FR-344): without it, the train is taken for a deleted one at its hand-over.  It waits until the end is done, an
     * arrival's or a failure's (OB-666, OB-778).
     *
     * MUTATION: in `Journeys.endTrip`, `owner.trips.remove(loc);`.  Or: in `executePath`, end a failed trip before its
     * track is given back.
     */
    @Test
    public void testADispatchAcceptedAsATripEndsKeepsItsClaim() throws Exception
    {
        aDispatchAsATripEnds(false, 1590);
        aDispatchAsATripEnds(true, 1594);
    }

    /** Sends the train again, on another thread, the moment its trip is off that list by an arrival or a failure. */
    private static void aDispatchAsATripEnds(boolean fails, int sensor) throws Exception
    {
        String what = fails ? "a failure: " : "an arrival: ";
        Two two = new Two("NX", sensor);
        RuntimeException failure = new IllegalStateException("deliberate");
        List<Edge> next = fails ? two.path : Collections.singletonList(two.onward("NX_NEXT", sensor + 3));
        Boolean[] waits = {null}, went = {null};
        Thread second = new Thread(() -> went[0] = two.layout.executePath(next, two.train, 40, null), "next-dispatch");

        second.setDaemon(true);
        two.underWay().removed = () ->
        {
            if (second.getState() != Thread.State.NEW) return;

            second.start();
            waits[0] = support.Settle.until(() -> second.getState() == Thread.State.BLOCKED, 10000);
        };
        two.train.setCallback(Layout.CB_ROUTE_START, l ->
        {
            if (fails && Thread.currentThread() != second) throw failure;
        });

        try
        {
            two.layout.executePath(two.path, two.train, 40, null);
            assertFalse(fails, what + "it never reached the caller");
        }
        catch (IllegalStateException thrown)
        {
            assertSame(thrown, failure, what + "another failure reached the caller");
        }

        second.join(20000);
        assertEquals(waits[0], Boolean.TRUE, what + "precondition: whether the next dispatch waits for the trip's end "
            + tail());
        assertEquals(went[0], Boolean.TRUE, what + "the next dispatch's answer");
        assertEquals(two.on(two.train), Collections.singletonList(next.get(0).getEnd().getName()),
            what + "where the train, sent again as its trip ended, is");
    }

    /**
     * A train a program deletes at its hand-over, once the deletion has looked for it among the trains under way, never
     * sets off: its trip went first, so the hand-over finds none (FR-344).
     *
     * MUTATION: in `Layout.locDeleted`, take the train off `activeLocomotives` before `trips`.
     */
    @Test
    public void testATrainDeletedAtItsHandOverNeverSetsOff() throws Exception
    {
        Two two = new Two("HO", 1600);
        CountDownLatch looked = new CountDownLatch(1), givenUp = new CountDownLatch(1), setOff = new CountDownLatch(1);
        Thread program = new Thread(() -> two.layout.locDeleted(two.train), "program");
        UnderWay underWay = two.underWay();
        Boolean[] handedOver = {null};

        program.setDaemon(true);
        two.train.setCallback(Layout.CB_ROUTE_START, l -> setOff.countDown());
        underWay.adding = () ->
        {
            program.start();
            await(looked);
        };
        underWay.removed = () ->
        {
            if (Thread.currentThread() != program)
            {
                givenUp.countDown();
                return;
            }

            looked.countDown();

            // Taken off again as its trip is gone, or sent off
            handedOver[0] = support.Settle.until(() -> givenUp.getCount() == 0 || setOff.getCount() == 0, 10000);
        };

        two.layout.executePath(two.path, two.train, 40, null);
        program.join(20000);

        assertEquals(handedOver[0], Boolean.TRUE, "precondition: whether the train was handed over inside its deletion");
        assertEquals(setOff.getCount(), 1, "a train deleted at its hand-over set off");
        assertFalse(two.layout.runs().isAlreadyUnderway(two.train), "the deleted train still counts as under way");
        assertFalse(two.edge.isLockHeld(two.train), "its track is still held");
        assertNull(two.layout.getLocomotiveLocation(two.train), "it still stands on the railway");
    }

    /** Each way a trip gives its track back, and its first sensor. */
    @DataProvider
    public static Object[][] waysToGiveTrackBack()
    {
        return new Object[][] {{"arrives", 2420}, {"fails on its way", 2424}, {"fails before it sets off", 2428},
            {"is deleted at its hand-over", 2432}};
    }

    /**
     * However a trip ends, its thread never holds the lock every running train needs at its sensors together with the
     * railway's, which a dispatch holds for seconds; nor does the railway call a listener inside its own (OB-778).  The
     * trip ends inside the railway's.
     *
     * MUTATION: in `Journeys`, one at a time, the arrival's `synchronized (owner)`, the failed trip's in `executePath`, or the
     * deleted train's at the hand-over, inside a `synchronized (owner.activeLocomotives)`; or without it.
     */
    @Test(dataProvider = "waysToGiveTrackBack")
    public void testNoTripHoldsTheTrainsLockAndTheRailways(String how, int sensor) throws Exception
    {
        Two two = new Two("BL", sensor);
        UnderWay underWay = two.underWay();
        java.util.Set<String> held = Collections.synchronizedSet(new java.util.TreeSet<String>());
        Runnable look = () ->
        {
            boolean trains = Thread.holdsLock(underWay), railway = Thread.holdsLock(two.layout);

            if (trains || railway) held.add(trains && railway ? "both" : trains ? "the trains' lock" : "the railway's lock");
        };
        two.watchTrips(look, () ->
        {
            if (!Thread.holdsLock(two.layout)) held.add("a trip ended outside the railway's lock");
        });
        underWay.removing = look;
        underWay.adding = () ->
        {
            look.run();
            if (!how.equals("is deleted at its hand-over")) return;

            Thread program = new Thread(() -> two.layout.locDeleted(two.train), "program");

            program.setDaemon(true);
            program.start();
            support.Settle.until(() -> !program.isAlive(), 10000);
        };
        two.layout.setCallback("OB-778", (edges, l, started) ->
        {
            look.run();
            if (Thread.holdsLock(two.layout)) held.add("the railway's lock, calling a listener");

            return null;
        });
        two.hook((said, on) ->
        {
            if (how.equals("fails before it sets off") && said.equals(HAND_OVER) && two.edge.isLockHeld(null)
                || how.equals("fails on its way") && said.equals(ON_ITS_WAY)) throw new IllegalStateException("deliberate");
        });

        try
        {
            assertTrue(two.layout.executePath(two.path, two.train, 40, null), how + ": the train was not sent " + tail());
            assertFalse(how.startsWith("fails"), how + ": the failure never reached the caller");
        }
        catch (IllegalStateException thrown)
        {
            assertEquals(thrown.getMessage(), "deliberate", how + ": another failure reached the caller");
        }

        assertFalse(held.contains("both"), how + ": the train's thread held both locks, so every running train would wait with "
            + "it at its next sensor while a route is being set");
        assertFalse(held.contains("the railway's lock, calling a listener"), how + ": a listener that waits for a thread asking "
            + "the railway something would deadlock with it");
        assertFalse(held.contains("a trip ended outside the railway's lock"), how + ": another dispatch of the train could claim"
            + " its route halfway through the end, and lose it");
        assertFalse(two.edge.isLockHeld(null), how + ": its track is still held");
        assertEquals(held.contains("the trains' lock"), !how.equals("fails before it sets off"), how + ": precondition: whether "
            + "the trains' lock was seen held");
        assertTrue(held.contains("the railway's lock"), how + ": precondition: the railway's lock was never seen held");
    }

    /**
     * A trip that fails while a program is deleting its train, its trip gone and the train still among those under way,
     * stops the train: no other dispatch has it.
     *
     * MUTATION: in `Journeys.isOnAnotherTrip`, `owner.trips.get(loc) != mine`.
     */
    @Test
    public void testATripThatFailsAsItsTrainIsDeletedStopsIt() throws Exception
    {
        Two two = new Two("DL", 1603);
        RuntimeException failure = new IllegalStateException("deliberate");
        CountDownLatch half = new CountDownLatch(1), failed = new CountDownLatch(1);
        Thread program = new Thread(() -> two.layout.locDeleted(two.train), "program");

        program.setDaemon(true);
        two.underWay().removing = () ->
        {
            if (Thread.currentThread() != program) return;

            half.countDown();
            support.Settle.until(() -> failed.getCount() == 0 || two.train.getSpeed() == 0, 10000);
        };
        two.train.setCallback(Layout.CB_ROUTE_START, l ->
        {
            two.train.setSpeed(30);
            program.start();
            await(half);
            assertTrue(two.layout.runs().isAlreadyUnderway(two.train), "precondition: the train is no longer under way");
            throw failure;
        });

        try
        {
            two.layout.executePath(two.path, two.train, 40, null);
            fail("the failure never reached the caller");
        }
        catch (IllegalStateException thrown)
        {
            assertSame(thrown, failure, "another failure reached the caller");
            assertEquals(half.getCount(), 0, "precondition: the deletion never began");
            assertEquals(two.train.getSpeed(), 0, "the train drives on, though its trip failed");
        }
        finally
        {
            failed.countDown();
            program.join(20000);
        }
    }

    /**
     * A signal a route sets green, which protects a station the route passes and a platform where another train stands, is
     * red over that train once the trip has ended (OB-662): after an ordinary trip, also where the tail gave the station
     * back on the way; after a route whose switches do not confirm; and after a Stop before the train sets off.
     *
     * MUTATION: in `Journeys.endTrip`, take out the loop over the route.
     */
    @Test(dataProvider = "howATripEnds")
    public void testASharedSignalIsRedAgainHoweverATripEnds(String how, int sensor) throws Exception
    {
        int waited = Layout.PATH_VALIDATION_MS;

        try
        {
            Layout.PATH_VALIDATION_MS = 100;

            Two two = new Two("PS", sensor);
            List<Edge> way = two.way(sensor + 3, 3);
            Accessory signal = model.newSwitch(195, Accessory.accessoryDecoderType.MM2, false);
            boolean arrives = how.startsWith("arrives");
            Boolean[] stopped = {false}, givenBack = {false};

            two.layout.setAtomicRoutes(!how.contains("given back"));
            two.layout.setSimulate(!how.equals("unconfirmed"));
            way.get(2).addConfigCommand(signal.getName(), Accessory.accessorySetting.GREEN);
            two.edge.getEnd().setProtectingSignals(Collections.singletonList(signal.getName()));
            two.otherEdge.getStart().setProtectingSignals(Collections.singletonList(signal.getName()));
            signal.setState(Accessory.accessorySetting.RED);
            two.hook((said, on) ->
            {
                if (said.equals("autolayout.infoPreArrivalSpeedForLocomotive"))
                {
                    givenBack[0] = two.layout.releasedBehind(two.train).contains(way.get(1));
                }

                if (stopped[0] || !how.equals("stopped") || !said.equals("autolayout.infoConfiguringAccessory")) return;

                stopped[0] = true;
                two.layout.stopEveryTrainWhereItIs();
            });

            assertEquals(two.layout.executePath(way, two.train, 40, null), arrives, how + ": the dispatch " + tail());
            assertEquals(givenBack[0].booleanValue(), how.contains("given back"), how + ": precondition: whether the"
                + " station was given back on the way");
            assertEquals(two.on(two.train), Collections.singletonList(arrives ? way.get(3).getEnd().getName()
                : two.edge.getStart().getName()), how + ": precondition: where the train is");
            assertEquals(two.on(two.other), Collections.singletonList(two.otherEdge.getStart().getName()), how
                + ": precondition: where the other train is");
            assertTrue(signal.isRed(), how + ": another train stands at a platform whose signal was left green");
        }
        finally
        {
            Layout.PATH_VALIDATION_MS = waited;
        }
    }

    /**
     * A signal a route sets green is red again at the trip's end over a train at a platform that is not on the route
     * (OB-662), and that is the only command the end sends the route's accessories: none to a turnout, to a signal
     * already red, or to a green one over an empty platform.
     *
     * MUTATION: in `Journeys.endTrip`, take out `refreshSignals`, or pass it false.  Or: in `PathLocks.refreshOneSignal`,
     * drop `acc.isRed()` beside `onlyToRed`.
     */
    @Test
    public void testASignalARouteSetsIsRedAgainOverAPlatformElsewhere() throws Exception
    {
        Two two = new Two("PE", 1900);
        List<Edge> way = two.way(1903, 1);
        Accessory green = model.newSwitch(197, Accessory.accessoryDecoderType.MM2, false),
            red = model.newSwitch(198, Accessory.accessoryDecoderType.MM2, false),
            empty = model.newSwitch(199, Accessory.accessoryDecoderType.MM2, false);
        List<String> sent = Collections.synchronizedList(new ArrayList<>());

        way.get(1).addConfigCommand(green.getName(), Accessory.accessorySetting.GREEN);
        way.get(1).addConfigCommand(red.getName(), Accessory.accessorySetting.RED);
        way.get(1).addConfigCommand(empty.getName(), Accessory.accessorySetting.GREEN);
        two.otherEdge.getStart().setProtectingSignals(java.util.Arrays.asList(green.getName(), red.getName()));
        two.elsewhere(1905).getStart().setProtectingSignals(Collections.singletonList(empty.getName()));
        two.train.setCallback(Layout.CB_ROUTE_END, l ->
        {
            sent.add("green over the train: " + green.isGreen());
            model.setSentMessageObserver(m ->
            {
                if (m.isAccessoryCommand()) sent.add(m.toString());
            });
        });

        try
        {
            assertTrue(two.layout.executePath(way, two.train, 40, null), "the train did not go " + tail());
        }
        finally
        {
            model.setSentMessageObserver(null);
        }

        assertEquals(sent.get(0), "green over the train: true", "precondition: the route's signal before the end");
        assertTrue(green.isRed(), "a train stands at a platform whose signal the route left green");
        assertTrue(red.isRed() && empty.isGreen(), "another signal the route set was changed");
        assertEquals(sent.size(), 2, "the commands the end of the trip sent: " + sent);
    }

    /**
     * The exit guard of the station a trip left, shared with a platform where another train stands, is red over that train
     * at the trip's end, though a program took the train off its start while its route held the guard green (OB-340).
     * With Atomic Routes off: on, the unlock asks the start's guards itself.
     *
     * MUTATION: in `Journeys.endTrip`, take out `refreshProtectingSignal(on.getStart(), true)`.
     */
    @Test
    public void testTheStartsSharedGuardIsRedAgainAtTheEnd() throws Exception
    {
        Two two = new Two("SG", 1910);
        Accessory guard = model.newSwitch(200, Accessory.accessoryDecoderType.MM2, false);
        Boolean[] green = {null};

        for (Edge out : new Edge[] {two.edge, two.otherEdge})
        {
            out.getStart().setProtectingSignals(Collections.singletonList(guard.getName()));
        }

        two.layout.setAtomicRoutes(false);
        two.hook((said, on) ->
        {
            if (!said.equals("autolayout.infoPreArrivalSpeedForLocomotive") || green[0] != null) return;

            two.edge.getStart().setLocomotive(null);
            green[0] = guard.isGreen();
        });

        assertTrue(two.layout.executePath(two.way(1913, 0), two.train, 40, null), "the train did not go " + tail());
        assertEquals(green[0], Boolean.TRUE, "precondition: whether the route held the guard green");
        assertTrue(guard.isRed(), "a train stands at a platform whose signal was left green");
    }

    /** Each end of a trip, and its first sensor. */
    @DataProvider
    public static Object[][] howATripEnds()
    {
        return new Object[][] {{"arrives", 1630}, {"arrives, track given back on the way", 1640}, {"unconfirmed", 1650},
            {"stopped", 1660}};
    }

    /**
     * The end of a trip turns no signal green (OB-662): one that protects a station given back on the way and guards the
     * entry of the destination stays as the arrival set it.
     *
     * MUTATION: in `Journeys.endTrip`, `refreshProtectingSignal(on.getStart(), false)` and `(on.getEnd(), false)`.
     */
    @Test
    public void testATripsEndTurnsNoSignalGreen() throws Exception
    {
        Two two = new Two("EG", 1670);
        List<Edge> way = two.way(1673, 3);
        Accessory signal = model.newSwitch(196, Accessory.accessoryDecoderType.MM2, false);
        Boolean[] redBefore = {null};

        two.layout.setAtomicRoutes(false);
        two.edge.getEnd().setProtectingSignals(Collections.singletonList(signal.getName()));
        way.get(3).getEnd().setEntrySignals(Collections.singletonList(signal.getName()));
        two.hook((said, on) ->
        {
            if (said.equals("autolayout.infoPreArrivalSpeedForLocomotive")) redBefore[0] = signal.isRed();
        });

        assertTrue(two.layout.executePath(way, two.train, 40, null), "the train did not go " + tail());
        assertEquals(redBefore[0], Boolean.FALSE, "precondition: whether the signal was red before the arrival");
        assertTrue(signal.isRed(), "the end of the trip turned the destination's entry signal green again");
    }

    /**
     * A train a program deletes on its way gives each piece of its track back once, and none of another train's (OB-633):
     * not the track another train has since claimed, whether the deletion came before or after the tail gave it back, nor
     * the point where the deleted train set off, where another now stands.  The other train is sent with Atomic Routes off.
     *
     * MUTATION: in `Journeys.executePathInternal`, at the arrival, `unlockPath(path, loc)`.  Or: record in
     * `releasedEarly` through `owner.trips.get(loc)`.  Or: clear the start of an edge given back without asking whose
     * trip it is.  Or: in `Layout.unlockPath`, `here` always true.
     */
    @Test(dataProvider = "deletedOnItsWay")
    public void testATrainDeletedOnItsWayGivesBackOnlyItsOwnTrack(boolean atomic, String when, int sensor) throws Exception
    {
        String what = "atomic " + atomic + ", " + when + ": ";
        Two two = new Two("DW", sensor);
        List<Edge> way = two.way(sensor + 3, 2);
        Locomotive third = new MarklinLocomotive(model, 79, MarklinLocomotive.decoderType.MM2, "DW third " + sensor);
        Boolean[] deleted = {false}, claimed = {null};

        two.layout.setAtomicRoutes(atomic);
        two.hook((said, on) ->
        {
            if (!deleted[0] && said.equals(when))
            {
                deleted[0] = true;
                two.layout.locDeleted(two.train);
                two.edge.getStart().setLocomotive(third);
            }

            if (!atomic && claimed[0] == null && said.equals("autolayout.infoPreArrivalSpeedForLocomotive"))
            {
                claimed[0] = false;
                support.Settle.until(() -> !model.getFeedbackState(two.edge.getEnd().getS88()), 10000);
                claimed[0] = two.layout.configureAndLockPath(Collections.singletonList(two.otherEdge), two.other);
            }
        });

        assertTrue(two.layout.executePath(way, two.train, 40, null), what + "the train did not go " + tail());

        assertTrue(deleted[0], what + "precondition: the train was not deleted");
        assertEquals(two.on(third), Collections.singletonList(two.edge.getStart().getName()), what + "where the third train is");
        assertEquals(two.on(two.train), Collections.emptyList(), what + "where the deleted train is");
        for (Edge e : way.subList(1, 3)) assertFalse(e.isLockHeld(null), what + "its track is still held: " + e.getName());

        if (atomic)
        {
            assertFalse(two.edge.isLockHeld(null), what + "its first track is still held");
            return;
        }

        assertEquals(claimed[0], Boolean.TRUE, what + "precondition: whether the other train took its track " + tail());
        assertTrue(two.otherEdge.isLockHeld(null), what + "the other train's track was given back under it");
        assertSame(two.edge.getEnd().getCurrentLocomotive(), two.other, what + "the other train lost its destination");
    }

    /** With Atomic Routes on or off, the line at which the train is deleted, and the first sensor. */
    @DataProvider
    public static Object[][] deletedOnItsWay()
    {
        return new Object[][] {{true, "autolayout.infoLocomotiveReachedMilestone", 1680},
            {false, "autolayout.infoLocomotiveReachedMilestone", 1690},
            {false, "autolayout.infoPreArrivalSpeedForLocomotive", 1700}};
    }

    /** Every pair of answers, and a sensor of its own for each: 0, 10, 20 or 30. */
    @DataProvider
    public static Object[][] everyPair()
    {
        return new Object[][] {{true, true, 0}, {true, false, 10}, {false, true, 20}, {false, false, 30}};
    }

    /**
     * A trip that fails, or that a stop ends, after a program deleted its train gives its track back (OB-633).
     *
     * MUTATION: in `Journeys.executePath`, unlock a failed route only while `owner.trips.get(loc) == mine`.
     */
    @Test(dataProvider = "everyPair")
    public void testATrainDeletedOnItsWayFreesItsTrackWhenItsTripFails(boolean atomic, boolean fails, int sensor) throws Exception
    {
        String what = "atomic " + atomic + ", " + (fails ? "fails: " : "ended: ");
        Two two = new Two("DF", 1710 + sensor);
        List<Edge> way = two.way(1713 + sensor, 2);
        RuntimeException failure = new IllegalStateException("deliberate");

        two.layout.setAtomicRoutes(atomic);
        two.hook((said, on) ->
        {
            if (!said.equals("autolayout.infoPreArrivalSpeedForLocomotive")) return;

            two.layout.locDeleted(two.train);
            if (fails) throw failure;

            // Not through setSimulate, which refuses while a train runs: the sensor must not answer
            support.Reflect.set(Layout.class, two.layout, "simulate", false);
            two.layout.stopEveryTrainWhereItIs();
            two.layout.runs().endTheStoppedJourneys();
        });

        try
        {
            two.layout.executePath(way, two.train, 40, null);
            assertFalse(fails, what + "the failure never reached the caller");
        }
        catch (IllegalStateException thrown)
        {
            assertSame(thrown, failure, what + "another failure reached the caller");
        }

        for (Edge e : way) assertFalse(e.isLockHeld(null), what + "its track is still held: " + e.getName());
        assertFalse(two.otherEdge.isLockHeld(null), what + "the track beside it is still held");
        assertEquals(two.on(two.train), Collections.emptyList(), what + "where the deleted train is");
    }

    /**
     * A train a program deletes while its failed trip is cleaned up is not stood back on the railway, and one the program
     * then put elsewhere stays there (OB-633).
     *
     * MUTATION: in `Journeys.executePath`, stand a failed trip's train back whosever trip `owner.trips` holds for it.
     */
    @Test(dataProvider = "everyPair")
    public void testATrainDeletedInItsFailuresCleanupIsNotStoodBack(boolean atomic, boolean putElsewhere, int sensor) throws Exception
    {
        String what = "atomic " + atomic + ", put elsewhere " + putElsewhere + ": ";
        Two two = new Two("DE", 1750 + sensor);
        List<Edge> way = two.way(1753 + sensor, 2);
        Edge elsewhere = two.elsewhere(1755 + sensor);

        two.layout.setAtomicRoutes(atomic);
        two.hook((said, on) ->
        {
            if (said.equals("autolayout.infoPreArrivalSpeedForLocomotive")) throw new IllegalStateException("deliberate");
            if (!said.equals("autolayout.errorHandDispatchFailed")) return;

            two.layout.locDeleted(two.train);
            if (putElsewhere) elsewhere.getStart().setLocomotive(two.train);
        });

        try
        {
            two.layout.executePath(way, two.train, 40, null);
            fail(what + "the failure never reached the caller");
        }
        catch (IllegalStateException thrown)
        {
            assertEquals(thrown.getMessage(), "deliberate", what + "another failure reached the caller");
        }

        assertEquals(two.on(two.train), putElsewhere ? Collections.singletonList("ELSEWHERE0")
            : Collections.<String>emptyList(), what + "where the train is");
        for (Edge e : way) assertFalse(e.isLockHeld(null), what + "its track is still held: " + e.getName());
    }

    /**
     * A train a program deletes, puts elsewhere and sends again keeps its new trip whatever its first one still does
     * (OB-633): fail on its way, in its cleanup or before it sets off, find its switches not confirmed, be stopped before
     * it sets off, or reach its hand-over, the new trip locking its route or already under way.
     *
     * MUTATION: in `Layout.unlockPath`, drop a claimed trip whosever it is.  Or: in `Journeys.standBack`, `here` where
     * `claimedPaths()` holds the train.  Or: at the hand-over, `locDeleted` in place of what is undone there, or `others`
     * not put back.  Or: in `executePath`, give back nothing where another trip holds the train.  Or: in
     * `Journeys.stop`, stop it whatever trip it is on.
     */
    @Test(dataProvider = "sentAgain")
    public void testATrainDeletedAndSentAgainKeepsItsNewTrip(String at, String then, int sensor) throws Exception
    {
        int waited = Layout.PATH_VALIDATION_MS;

        try
        {
            Layout.PATH_VALIDATION_MS = 100;

            String what = at + " " + then + ": ";
            Two two = new Two("SA", sensor);
            List<Edge> way = two.way(sensor + 3, 2), again = Collections.singletonList(two.elsewhere(sensor + 5));
            Boolean[] claimed = {null};

            two.layout.setSimulate(!at.equals(UNCONFIRMED));
            two.hook((said, on) ->
            {
                if (claimed[0] == null && said.equals(at) && two.edge.isLockHeld(null)
                    && (!said.equals(UNCONFIRMED) || calledFrom("validatePathActuation")))
                {
                    claimed[0] = false;
                    two.layout.locDeleted(two.train);
                    again.get(0).getStart().setLocomotive(two.train);
                    claimed[0] = two.layout.configureAndLockPath(again, two.train);

                    if (then.equals("stopped")) two.layout.stopEveryTrainWhereItIs();
                    if (then.equals("under way"))
                    {
                        support.Trips.setOff(two.layout, two.train, new ArrayList<>());
                        two.layout.getActiveLocomotives().put(two.train, again);
                    }
                    two.train.setSpeed(30);
                    if (then.equals("fails")) throw new IllegalStateException("deliberate");
                }

                if (said.equals(ON_ITS_WAY)) throw new IllegalStateException("deliberate");
            });

            try
            {
                assertEquals(two.layout.executePath(way, two.train, 40, null), at.equals(HAND_OVER) && !then.equals("fails"), what
                    + "the first dispatch's answer " + tail());
                assertFalse(at.startsWith("autolayout") || then.equals("fails"), what + "the failure never reached the caller");
            }
            catch (IllegalStateException thrown)
            {
                assertEquals(thrown.getMessage(), "deliberate", what + "another failure reached the caller");
            }

            assertEquals(claimed[0], Boolean.TRUE, what + "precondition: whether the train was sent again " + tail());
            assertTrue(support.Trips.all(two.layout).containsKey(two.train), what + "the new trip lost its claim");
            assertSame(two.layout.getActiveLocomotives().get(two.train), then.equals("under way") ? again : null, what
                + "the route it is under way on");
            assertTrue(again.get(0).isLockHeld(null), what + "the new trip lost its track");
            assertEquals(two.on(two.train), java.util.Arrays.asList("ELSEWHERE0", "ELSEWHERE1"), what
                + "the points the train holds");
            for (Edge e : way) assertFalse(e.isLockHeld(null), what + "its first track is still held: " + e.getName());
            assertEquals(two.train.getSpeed(), 30, what + "the new trip's train has another speed");
        }
        finally
        {
            Layout.PATH_VALIDATION_MS = waited;
        }
    }

    private static final String UNCONFIRMED = "getAccessoryByName", HAND_OVER = "getPowerState",
        ON_ITS_WAY = "autolayout.infoPreArrivalSpeedForLocomotive";

    /** Where the first trip is as the program does so, what follows, and the first sensor. */
    @DataProvider
    public static Object[][] sentAgain()
    {
        return new Object[][] {{ON_ITS_WAY, "", 1790}, {"autolayout.errorHandDispatchFailed", "", 1800},
            {UNCONFIRMED, "", 1810}, {UNCONFIRMED, "stopped", 1820}, {HAND_OVER, "", 1830}, {HAND_OVER, "under way", 1840},
            {HAND_OVER, "fails", 1870}};
    }

    /**
     * A train that is not turned on a turning copy of its destination is moved to the copy it faces, but not one a program
     * deleted on the way (OB-633).
     *
     * MUTATION: in `Journeys.executePathInternal`, restand it whatever `wasIts` says.
     */
    @Test
    public void testATrainDeletedOnItsWayIsNotPutOnAnotherCopyOfItsDestination() throws Exception
    {
        for (boolean delete : new boolean[] {false, true})
        {
            Two two = aMayTurnSquare("CP", delete ? 1854 : 1850);

            two.hook((said, on) ->
            {
                if (delete && said.equals("autolayout.infoPreArrivalSpeedForLocomotive")) two.layout.locDeleted(two.train);
            });

            assertTrue(two.layout.journeys().executePath(two.path, two.train, 40, null, answering(false)),
                "the train did not go " + tail());

            assertEquals(two.on(two.train), delete ? Collections.<String>emptyList() : Collections.singletonList("CP_PLAIN"),
                "where the train is, deleted " + delete);
        }
    }

    /**
     * A train whose route passes its destination, a turning copy, on the way and is not turned at its end stands on the
     * copy it faces, not nowhere: giving the route back clears the turning copy.
     *
     * MUTATION: in `Journeys.executePathInternal`, restand it only while it is at `arrived`.
     */
    @Test(dataProvider = "yesAndNo")
    public void testARouteThroughItsOwnDestinationLeavesItsTrainThere(boolean atomic, int sensor) throws Exception
    {
        Two two = aMayTurnSquare("LP", 1880 + sensor);
        List<Edge> way = two.way(1884 + sensor, 1);

        two.layout.setAtomicRoutes(atomic);
        two.layout.createEdge("LP_TO_ON", "LP_PLAIN");
        way.add(two.layout.createEdge("LP_TO_ON", "LP_TO"));

        assertTrue(two.layout.journeys().executePath(way, two.train, 40, null, answering(false)), "the train did not go "
            + tail());
        assertEquals(two.on(two.train), Collections.singletonList("LP_PLAIN"), "atomic " + atomic + ": where the train is");
    }

    /**
     * A route that comes back to a station it passes, to end there, to end on another copy of its square, to go on or to
     * drive its first lap again, keeps that station from every other train until it has passed it for the last time, and
     * leaves its train at its end with the road it came by, on no other point, and no track held (OB-651).
     *
     * MUTATION: in `Journeys.executePathInternal`, give the point back early though the route comes back to it; in
     * `Layout.unlockPath`, leave out `endsAt` from either mode, or ask `givenBackEarly.contains(e)` for `remove`.
     */
    @Test(dataProvider = "routesThatComeBack")
    public void testARouteThatComesBackToAStationKeepsItTillItsLastPass(boolean atomic, int edge, int train, String ends,
        int sensor) throws Exception
    {
        Two two = new Two("LO", sensor);
        List<Edge> way = two.way(sensor + 3, 3);
        boolean lap = ends.equals("lap");
        String last = way.get(3).getEnd().getName(), end = ends.equals("there") ? "LO_TO" : lap ? "LO_TO_ON" : "LO_END";

        if (!ends.equals("there") && !lap) two.layout.createPoint(end, true, model.newFeedback(sensor + 6, null).getName());
        if (ends.equals("copy")) for (String copy : new String[] {"LO_TO", end}) two.layout.getPoint(copy).setBlock("LO square");
        way.add(two.layout.createEdge(last, ends.equals("copy") ? end : "LO_TO"));
        if (ends.equals("beyond")) way.add(two.layout.createEdge("LO_TO", end));
        if (lap) way.add(way.get(1));
        for (Edge e : way) e.setLength(edge);

        two.train.setTrainLength(train);
        two.layout.setAtomicRoutes(atomic);

        // Asked of the station alone, its sensor clear, after each point up to the last before it comes back
        List<Boolean> open = Collections.synchronizedList(new ArrayList<>());
        java.util.function.Consumer<Locomotive> ask = loc ->
        {
            if (open.size() == 4) return;
            model.setFeedbackState(Integer.toString(sensor + 2), false);
            open.add(two.otherEdge.getEnd().getBlockLocomotive() != two.train
                || two.layout.isPathClear(Collections.singletonList(two.otherEdge), two.other));
        };
        two.train.setCallback(Layout.CB_ROUTE_PROG, ask);

        assertTrue(two.layout.executePath(way, two.train, 40, null), "the train did not go " + tail());

        assertEquals(open, Collections.nCopies(4, false), "the station was open to another train on the way");
        assertEquals(two.on(two.train), Collections.singletonList(end), "where the train is");
        assertEquals(two.layout.getPoint(end).getArrivedAlong(), way, "the road it came by");
        for (Edge e : way) assertFalse(e.isLockHeld(null), "still held: " + e.getName());
    }

    /** Atomic routes, each square's length, the train's (0: none), where the route ends, and its first sensor. */
    @org.testng.annotations.DataProvider
    public static Object[][] routesThatComeBack()
    {
        return new Object[][] {{true, 0, 0, "there", 2200}, {false, 0, 0, "there", 2210}, {true, 100, 50, "there", 2220},
            {false, 100, 50, "there", 2230}, {false, 100, 150, "there", 2240}, {false, 100, 250, "there", 2250},
            {false, 100, 50, "copy", 2260}, {true, 100, 50, "beyond", 2270}, {false, 100, 50, "beyond", 2280},
            {true, 100, 50, "lap", 2320}, {false, 100, 50, "lap", 2330}};
    }

    /**
     * A train that has passed a piece of track it will drive again still holds the track's switch and its sensor, and the
     * window is not told the track was given back (OB-651).
     *
     * MUTATION: ask `contains` for `isDoneWith` in `PathLocks.getActiveAccSettings`, `RunControl.whoseJourneyAwaits` or
     * `Layout.releasedBehind`, and this fails.
     */
    @Test(dataProvider = "yesAndNo")
    public void testTrackToBeDrivenAgainIsHeldForItsSecondPass(boolean atomic, int sensor) throws Exception
    {
        Two two = new Two("LT", 2360 + 2 * sensor);
        List<Edge> way = two.way(2363 + 2 * sensor, 2);
        Edge again = way.get(1);
        String onIt = again.getEnd().getS88();
        java.util.Set<String> held = new java.util.TreeSet<>();

        Collections.addAll(way, two.layout.createEdge(way.get(2).getEnd().getName(), "LT_TO"), again);
        again.addConfigCommand(model.newSwitch(196, Accessory.accessoryDecoderType.MM2, false).getName(),
            Accessory.accessorySetting.TURN);
        two.layout.setAtomicRoutes(atomic);

        // Another station on the sensor the track ends at
        two.layout.createPoint("LT_TWIN", true, onIt);
        Edge twin = two.layout.createEdge("LT_OTHER", "LT_TWIN");

        // Its length is not known, so its tail has passed the track once the next point is reached
        two.train.setCallback(Layout.CB_ROUTE_PROG, loc ->
        {
            if (!support.Trips.cleared(two.layout, loc).contains(again)) return;

            model.setFeedbackState(onIt, false);
            held.add("switch " + two.layout.getActiveAccs().contains(model.getAccessoryByName("Switch 196"))
                + ", track " + !two.layout.releasedBehind(loc).contains(again)
                + ", sensor " + !two.layout.isPathClear(Collections.singletonList(twin), two.other));
        });

        assertTrue(two.layout.executePath(way, two.train, 40, null), "the train did not go " + tail());
        assertEquals(held, Collections.singleton("switch true, track true, sensor true"), "held for its second pass");
    }

    /**
     * A train whose trip fails as it passes its own destination on the way, or as it is back at a point it passed or set
     * off from, stands there with the road it had driven (OB-651).
     *
     * MUTATION: in `Journeys.executePath`'s catch, record it only on a point given back.  In
     * `StandingTrains.whatItHasDriven`, take `indexOf` for `lastIndexOf`.
     */
    @Test(dataProvider = "routesThatFail")
    public void testATripFailingWhereItComesBackKeepsItsRoad(boolean atomic, String at, int driven, int sensor)
        throws Exception
    {
        Two two = new Two("LF", sensor);
        List<Edge> way = two.way(sensor + 3, 1);
        RuntimeException failure = new IllegalStateException("deliberate");
        int[] reached = {0};

        two.layout.setAtomicRoutes(atomic);
        two.path.get(0).getStart().setArrivedAlong(Collections.singletonList(two.otherEdge));
        way.add(two.layout.createEdge("LF_TO_ON", at));
        if (driven > 1)
        {
            two.layout.createPoint("LF_END", true, model.newFeedback(sensor + 4, null).getName());
            model.setFeedbackState(two.edge.getStart().getS88(), false);
            way.add(two.layout.createEdge(at, "LF_END"));
        }
        two.hook((said, on) ->
        {
            if (said.equals("autolayout.infoLocomotiveReachedMilestone") && ++reached[0] == driven) throw failure;
        });
        two.failsWith(way, failure);

        assertEquals(two.on(two.train), Collections.singletonList(at), "where the train is");
        assertEquals(two.layout.getPoint(at).getArrivedAlong(), way.subList(0, driven), "the road it had driven");
    }

    /**
     * A train that turned at a point on its way and fails as it is back there, before it is turned again, is recorded as
     * turned at none (OB-726).
     *
     * MUTATION: in `Journeys.executePath`'s catch, count a turn at an earlier milestone (`mine.milestonesAtTurn > 0`).
     */
    @Test
    public void testATripFailingWhereItTurnedOnItsLastPassIsNotToldAsTurned() throws Exception
    {
        Two two = new Two("LV", 2400);
        List<Edge> way = two.way(2403, 1);
        RuntimeException failure = new IllegalStateException("deliberate");
        int[] turns = {0};

        two.layout.getPoint("LV_TO").setReversing(true);
        two.layout.createPoint("LV_END", true, model.newFeedback(2404, null).getName());
        Collections.addAll(way, two.layout.createEdge("LV_TO_ON", "LV_TO"), two.layout.createEdge("LV_TO", "LV_END"));
        two.hook((said, on) ->
        {
            if (said.equals("autolayout.infoIntermediateReversingForLocomotive") && ++turns[0] == 2) throw failure;
        });
        two.failsWith(way, failure);

        assertEquals(two.on(two.train), Collections.singletonList("LV_TO"), "where the train is");
        assertNull(two.layout.journeys().turnedOnArrivalAt(two.train.getName()), "where the window is told it was turned");
    }

    /**
     * A train under way that has passed a station twice, where another has since stopped, is kept on the first station
     * after its second pass, not on one after its first that it comes to later (OB-726).
     *
     * MUTATION: in `StandingTrains.stationsAheadItHolds`, take `indexOf` for `lastIndexOf`, or 0 for `at`.
     */
    @Test
    public void testATrainPastAStationTwiceIsKeptOnTheNextStationOfItsWay() throws Exception
    {
        Two two = new Two("LK", 2410);
        String[] points = {"LK_TO", "LK_X", "LK_Y", "LK_TO", "LK_M", "LK_N", "LK_Y", "LK_X", "LK_END"};
        List<Edge> way = new ArrayList<>(Collections.singletonList(two.otherEdge));
        Object[] kept = {null, null};
        int sensor = 2413;

        support.Settle.simulate(two.layout);
        two.layout.setAtomicRoutes(false);
        for (String station : new String[] {"LK_X", "LK_Y", "LK_END"})
        {
            two.layout.createPoint(station, true, model.newFeedback(sensor++, null).getName());
        }
        for (String point : new String[] {"LK_M", "LK_N"})
        {
            two.layout.createPoint(point, false, model.newFeedback(sensor++, null).getName());
        }
        for (int i = 1; i < points.length; i++) way.add(two.layout.createEdge(points[i - 1], points[i]));

        // At LK_N the station is free again
        two.other.setCallback(Layout.CB_ROUTE_PROG, loc ->
        {
            if (two.layout.getReachedMilestones(loc).size() != 7) return;
            model.setFeedbackState(two.edge.getEnd().getS88(), false);
            kept[0] = two.layout.executePath(two.path, two.train, 40, null);
            kept[1] = two.layout.getLastPointsReached().get(loc).getName();
        });

        assertTrue(two.layout.executePath(way, two.other, 40, null), "the train did not go " + tail());
        assertEquals(kept[0], true, "precondition: whether the other train stopped at the station " + tail());
        assertEquals(kept[1], "LK_Y", "where the train on its way is kept");
    }

    /** Atomic routes, the point the route comes back to, the edges driven when it fails there, and its first sensor. */
    @org.testng.annotations.DataProvider
    public static Object[][] routesThatFail()
    {
        return new Object[][] {{true, "LF_TO", 1, 2300}, {false, "LF_TO", 1, 2305}, {true, "LF_TO", 3, 2380},
            {false, "LF_TO", 3, 2385}, {true, "LF_FROM", 3, 2390}, {false, "LF_FROM", 3, 2395}};
    }

    /**
     * A train a program deletes on its way, puts on its destination and sends on from there keeps its new trip's points
     * when the first trip arrives, turned there or not (OB-633).
     *
     * MUTATION: in `Journeys.executePathInternal`, on either kind of copy, restand it whatever `wasIts` says.  Or: at the
     * arrival, `loc.setSpeed(0)`.
     */
    @Test(dataProvider = "yesAndNo")
    public void testATrainSentOnFromItsDestinationIsNotMovedByItsFirstTrip(boolean turned, int sensor) throws Exception
    {
        Two two = aMayTurnSquare("SO", 1890 + sensor);
        List<Edge> on = Collections.singletonList(two.onward("SO_NEXT", 1894 + sensor));
        Boolean[] claimed = {null};
        boolean forward = two.train.goingForward();

        two.train.setReversible(true);
        two.hook((said, at) ->
        {
            if (claimed[0] != null || !said.equals(ON_ITS_WAY)) return;

            claimed[0] = false;
            two.layout.locDeleted(two.train);
            two.edge.getEnd().setLocomotive(two.train).setArrivedFrom("S");
            claimed[0] = two.layout.configureAndLockPath(on, two.train);
            two.train.setSpeed(30);
        });

        assertTrue(two.layout.journeys().executePath(two.path, two.train, 40, null, answering(turned)), "the train did not go "
            + tail());
        assertEquals(claimed[0], Boolean.TRUE, "precondition: whether the train was sent on " + tail());
        assertEquals(two.train.goingForward() != forward, turned, "precondition: whether it was turned");
        assertEquals(two.on(two.train), java.util.Arrays.asList("SO_NEXT", "SO_TO"), "turned " + turned
            + ": the points its new trip holds");
        assertEquals(two.train.getSpeed(), 30, "turned " + turned + ": the new trip's train has another speed");
    }

    /**
     * Nothing comes between a trip's end and its train's move to the copy it faces: another thread that sends it on just
     * then is refused, as it stands there no longer, and one that deletes it leaves it nowhere (OB-666).
     *
     * MUTATION: in `Journeys.executePathInternal`, take the arrival's end out of `synchronized (owner)`.  Or, for the
     * train sent on: in `PathLocks.configureAndLockPath`, take out the question whether it is still on `stood`.
     */
    @Test(dataProvider = "yesAndNo")
    public void testNothingComesBetweenATripsEndAndItsTrainsMove(boolean sentOn, int sensor) throws Exception
    {
        Two two = aMayTurnSquare("BT", 1900 + sensor);
        List<Edge> on = Collections.singletonList(two.onward("BT_NEXT", 1904 + sensor));
        Boolean[] went = {false};
        Thread program = new Thread(() ->
        {
            if (sentOn) went[0] = two.layout.executePath(on, two.train, 40, null);
            else two.layout.locDeleted(two.train);
        }, "program");

        program.setDaemon(true);
        two.hook((said, at) ->
        {
            // As the end asks for its signals, the trip gone
            if (program.getState() != Thread.State.NEW || !said.equals("getAccessoryByName") || !calledFrom("endTrip")) return;

            program.start();
            support.Settle.until(() -> program.getState() == Thread.State.BLOCKED || !program.isAlive()
                || support.Trips.isClaimed(two.layout, two.train), 10000);
        });

        assertTrue(two.layout.journeys().executePath(two.path, two.train, 40, null, answering(false)), "the train did not go "
            + tail());
        program.join(20000);
        assertEquals(program.getState(), Thread.State.TERMINATED, "precondition: whether the program was run, and is done");
        assertEquals(two.on(two.train), sentOn ? Collections.singletonList("BT_PLAIN") : Collections.<String>emptyList(),
            "sent on " + sentOn + ": where the train is " + tail());
        assertFalse(went[0], "a train was sent from a copy it no longer stood on");
        assertFalse(on.get(0).isLockHeld(null), "track is still held");
    }

    /**
     * A train a program deletes as it is dispatched, before its route is locked, is not sent, and another that stands where
     * it stood stays there (OB-666).
     *
     * MUTATION: in `PathLocks.configureAndLockPath`, take out the question whether the train is still on `stood`.
     */
    @Test
    public void testATrainDeletedBeforeItsRouteIsLockedIsNotSent() throws Exception
    {
        Two two = new Two("BL", 1910);
        boolean[] deleted = {false};

        two.hook((said, on) ->
        {
            if (deleted[0] || !said.equals("isReplacingConnection")) return;

            deleted[0] = true;
            two.layout.locDeleted(two.train);
            two.edge.getStart().setLocomotive(two.other);
        });

        assertFalse(two.layout.executePath(two.path, two.train, 40, null), "a deleted train was sent " + tail());
        assertTrue(deleted[0], "precondition: whether the train was deleted");
        assertEquals(two.on(two.train), Collections.emptyList(), "where the deleted train is");
        assertEquals(two.on(two.other), Collections.singletonList("BL_FROM"), "where the other train is");
    }

    /**
     * An arrival writes no other train's tail: the side and road by which one came that stands by then where this one set
     * off, its tail gone with Atomic Routes off or a program having deleted it, or at its destination (OB-666).
     *
     * MUTATION: in `Journeys.executePathInternal`, at the arrival, write the tails whosever trip it is.  Or: clear the
     * start's whoever stands there.
     */
    @Test(dataProvider = "yesAndNo")
    public void testAnArrivalLeavesAnotherTrainsTail(boolean deleted, int sensor) throws Exception
    {
        Two two = new Two("OT", 1920 + sensor);
        List<Edge> way = two.way(1923 + sensor, 2), road = Collections.singletonList(two.otherEdge);
        List<org.traincontrol.automation.Point> taken = new ArrayList<>(Collections.singletonList(two.edge.getStart()));
        List<Locomotive> others = java.util.Arrays.asList(two.other,
            new MarklinLocomotive(model, 79, MarklinLocomotive.decoderType.MM2, "OT third " + sensor));
        Boolean[] free = {null};

        if (deleted) taken.add(way.get(2).getEnd());
        two.layout.setAtomicRoutes(deleted);
        two.hook((said, on) ->
        {
            if (free[0] != null || !said.equals(ON_ITS_WAY)) return;

            if (deleted) two.layout.locDeleted(two.train);
            free[0] = two.edge.getStart().getCurrentLocomotive() == null;

            for (int i = 0; i < taken.size(); i++)
            {
                taken.get(i).setLocomotive(others.get(i)).setArrivedAlong(road);
                taken.get(i).setArrivedFrom("W");
            }
        });

        assertTrue(two.layout.executePath(way, two.train, 40, null), "the train did not go " + tail());
        assertEquals(free[0], Boolean.TRUE, "precondition: whether the start was free again");

        for (org.traincontrol.automation.Point at : taken)
        {
            assertEquals(at.getArrivedFrom(), "W", "deleted " + deleted + ": the side the train at " + at.getName() + " came in by");
            assertEquals(at.getArrivedAlong(), road, "deleted " + deleted + ": the road the train at " + at.getName() + " came by");
        }
    }

    /** Both answers, and a sensor of its own for each: 0 or 5. */
    @DataProvider
    public static Object[][] yesAndNo()
    {
        return new Object[][] {{true, 0}, {false, 5}};
    }

    /** Two trains whose shared station is the turning copy of a may-turn square, `name`_PLAIN the copy facing on. */
    private static Two aMayTurnSquare(String name, int sensor) throws Exception
    {
        Two two = new Two(name, sensor);

        support.Settle.simulate(two.layout);
        two.edge.setEntrySide("S");
        two.edge.getEnd().setReversing(true).setBlock("square").setCopyFacing("N");
        two.layout.createPoint(name + "_PLAIN", true, model.newFeedback(sensor + 3, null).getName()).setBlock("square")
            .setCopyFacing("S");
        two.layout.createEdge(two.edge.getStart().getName(), name + "_PLAIN");

        return two;
    }

    /** Answers every question whether to turn a train the same way. */
    private static Layout.ReversalPolicy answering(boolean turn)
    {
        return new Layout.ReversalPolicy()
        {
            @Override
            public boolean shouldReverse(Locomotive loc, org.traincontrol.automation.Point at)
            {
                return turn;
            }
        };
    }

    /** Waits for the latch, ten seconds at most. */
    private static void await(CountDownLatch latch)
    {
        support.Settle.until(() -> latch.getCount() == 0, 10000);
    }

    /** What a claim does at a log line, given its key, or at any other call, given its name, and the train being dispatched by this thread's innermost lock. */
    private interface AtALogLine
    {
        void said(String key, Locomotive on) throws Throwable;
    }

    /** The trains under way, with what is done before one is added or removed, and once one is removed. */
    private static final class UnderWay extends java.util.concurrent.ConcurrentHashMap<Locomotive, List<Edge>>
    {
        private static final long serialVersionUID = 1L;

        volatile Runnable adding = () -> { }, removing = () -> { }, removed = () -> { };

        @Override
        public List<Edge> put(Locomotive train, List<Edge> path)
        {
            adding.run();

            return super.put(train, path);
        }

        @Override
        public List<Edge> remove(Object train)
        {
            removing.run();

            List<Edge> path = super.remove(train);

            removed.run();

            return path;
        }
    }

    /** Two trains whose one-edge routes, over a switch, end at the same station and shut each other out. */
    private static final class Two
    {
        final Layout layout = new Layout(model);
        final Locomotive train, other;
        final Edge edge, otherEdge;
        final List<Edge> path;

        Two(String name, int sensor) throws Exception
        {
            train = new MarklinLocomotive(model, 77, MarklinLocomotive.decoderType.MM2, name + " " + sensor);
            other = new MarklinLocomotive(model, 78, MarklinLocomotive.decoderType.MM2, name + " other " + sensor);

            String[] points = {name + "_FROM", name + "_OTHER", name + "_TO"};

            for (int i = 0; i < points.length; i++)
            {
                MarklinFeedback at = model.newFeedback(sensor + i, null);

                model.setFeedbackState(at.getName(), i < 2);
                layout.createPoint(points[i], true, at.getName());
            }

            edge = layout.createEdge(points[0], points[2]);
            otherEdge = layout.createEdge(points[1], points[2]);
            edge.addLockEdge(otherEdge);
            otherEdge.addLockEdge(edge);
            edge.addConfigCommand(model.newSwitch(191, Accessory.accessoryDecoderType.MM2, false).getName(),
                Accessory.accessorySetting.TURN);
            layout.setSimulate(true);
            layout.getPoint(points[0]).setLocomotive(train);
            layout.getPoint(points[1]).setLocomotive(other);
            path = Collections.singletonList(edge);
        }

        /** An edge on from the station they share to a new one. */
        Edge onward(String to, int sensor) throws Exception
        {
            MarklinFeedback at = model.newFeedback(sensor, null);

            model.setFeedbackState(at.getName(), false);
            layout.createPoint(to, true, at.getName());

            return layout.createEdge(edge.getEnd().getName(), to);
        }

        /** The way through the station they share and over `more` new points beyond it, with no pauses. */
        List<Edge> way(int sensor, int more) throws Exception
        {
            List<Edge> way = new ArrayList<>(path);

            support.Settle.simulate(layout);

            for (int i = 0; i < more; i++)
            {
                String from = way.get(way.size() - 1).getEnd().getName();

                layout.createPoint(from + "_ON", true, model.newFeedback(sensor + i, null).getName());
                model.setFeedbackState(Integer.toString(sensor + i), false);
                way.add(layout.createEdge(from, from + "_ON"));
            }

            return way;
        }

        /** Two stations of their own, for a train a program puts elsewhere. */
        Edge elsewhere(int sensor) throws Exception
        {
            for (int i = 0; i < 2; i++)
            {
                layout.createPoint("ELSEWHERE" + i, true, model.newFeedback(sensor + i, null).getName());
                model.setFeedbackState(Integer.toString(sensor + i), false);
            }

            return layout.createEdge("ELSEWHERE0", "ELSEWHERE1");
        }

        /** The names of the points the train is on. */
        List<String> on(Locomotive which)
        {
            List<String> on = new ArrayList<>();

            for (org.traincontrol.automation.Point p : layout.getPoints()) if (p.getCurrentLocomotive() == which) on.add(p.getName());

            Collections.sort(on);

            return on;
        }

        /** The railway's list of trains under way, from now on one that can be hooked. */
        UnderWay underWay() throws Exception
        {
            UnderWay hooked = new UnderWay();

            support.Reflect.set(Layout.class, layout, "activeLocomotives", hooked);

            return hooked;
        }

        /** Runs `look` whenever the railway's trips are read or changed, from now on, and `ending` as one is taken off. */
        void watchTrips(Runnable look, Runnable ending) throws Exception
        {
            support.Reflect.set(Layout.class, layout, "trips",
                new java.util.concurrent.ConcurrentHashMap<Locomotive, Object>(support.Trips.all(layout))
            {
                private static final long serialVersionUID = 1L;

                @Override
                public Object get(Object train)
                {
                    look.run();

                    return super.get(train);
                }

                @Override
                public boolean remove(Object train, Object trip)
                {
                    look.run();
                    ending.run();

                    return super.remove(train, trip);
                }
            });
        }

        /** Sends the train over this route, fails it as this is logged, and answers whether the signal was red then. */
        Boolean redAsItFails(List<Edge> route, Accessory signal, String when) throws Exception
        {
            RuntimeException failure = new IllegalStateException("deliberate");
            Boolean[] red = {null};

            hook((said, on) ->
            {
                if (!when.equals(said)) return;

                red[0] = signal.isRed();
                throw failure;
            });
            failsWith(route, failure);

            return red[0];
        }

        /** Sends the train over this route, which must end in this failure. */
        void failsWith(List<Edge> route, Throwable failure)
        {
            try
            {
                layout.executePath(route, train, 40, null);
                fail("the failure never reached the caller");
            }
            catch (IllegalStateException thrown)
            {
                assertSame(thrown, failure, "another failure reached the caller");
            }
        }

        /** Runs this before each line the railway logs by key, and each other call it makes. */
        void hook(AtALogLine hook) throws Exception
        {
            support.Reflect.set(Layout.class, layout, "control", java.lang.reflect.Proxy.newProxyInstance(
                ViewListener.class.getClassLoader(), new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
                {
                    hook.said(!"logf".equals(method.getName()) ? method.getName()
                        : (String) (args[0] instanceof String ? args[0] : args[1]), otherEdge.isRunOver(other) ? other : train);

                    return method.invoke(model, args);
                }));
        }
    }

    private static void failWithAnError(String key, int sensor, Runnable afterwards, boolean stopFailsToo)
        throws Exception
    {
        failWith(new NoClassDefFoundError("deliberate"), key, sensor, afterwards, stopFailsToo);
    }

    /**
     * Sends a moving train over one switch, `first` thrown where `key` is logged, or at "method in frame" once the route
     * is locked, and `afterwards` run at every log line and accessory asked for from then on, and at every speed if
     * `stopFailsToo`.  Asserts that very failure comes back, with the train stopped where it set off, no longer under
     * way, and the track free.
     */
    private static void failWith(Throwable first, String key, int sensor, Runnable afterwards, boolean stopFailsToo)
        throws Exception
    {
        Layout layout = new Layout(model);
        int[] speedThen = {-1};
        String what = key + ", sensor " + sensor + ": ";

        Locomotive train = new MarklinLocomotive(model, 79, MarklinLocomotive.decoderType.MM2, "OB630 " + sensor)
        {
            @Override
            public synchronized Locomotive setSpeed(int speed)
            {
                if (stopFailsToo && speedThen[0] >= 0) afterwards.run();
                return super.setSpeed(speed);
            }
        };

        MarklinFeedback from = model.newFeedback(sensor, null);
        MarklinFeedback to = model.newFeedback(sensor + 1, null);
        String signal = model.newSwitch(192, Accessory.accessoryDecoderType.MM2, false).getName();

        model.setFeedbackState(from.getName(), true);
        model.setFeedbackState(to.getName(), false);
        layout.createPoint("E_FROM", true, from.getName()).setProtectingSignals(Collections.singletonList(signal));
        layout.createPoint("E_TO", true, to.getName()).setProtectingSignals(Collections.singletonList(signal));

        Edge edge = layout.createEdge("E_FROM", "E_TO");

        edge.addConfigCommand(model.newSwitch(191, Accessory.accessoryDecoderType.MM2, false).getName(),
            Accessory.accessorySetting.TURN);
        if (!key.startsWith("isSimulation")) layout.setSimulate(!key.contains("validatePathActuation"));
        layout.getPoint("E_FROM").setLocomotive(train);
        train.setSpeed(30);

        support.Reflect.set(Layout.class, layout, "control", java.lang.reflect.Proxy.newProxyInstance(
            ViewListener.class.getClassLoader(), new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
            {
                if (speedThen[0] >= 0 && method.getName().matches("log|logf|getAccessoryByName")) afterwards.run();

                if (speedThen[0] < 0 && ("logf".equals(method.getName()) && key.equals(args[0])
                    || key.startsWith(method.getName() + " in ") && edge.isLockHeld(train)
                        && calledFrom(key.substring(key.lastIndexOf(' ') + 1))))
                {
                    speedThen[0] = train.getSpeed();
                    throw first;
                }

                return method.invoke(model, args);
            }));

        try
        {
            layout.executePath(new ArrayList<>(Collections.singletonList(edge)), train, 40, null);
            fail(what + "the failure never reached the caller");
        }
        catch (RuntimeException | Error thrown)
        {
            assertSame(thrown, first, what + "another failure reached the caller");
        }

        assertTrue(speedThen[0] > 0, what + "precondition: the train was not moving when it failed");
        assertEquals(train.getSpeed(), stopFailsToo ? speedThen[0] : 0, what + "the speed after the failure");
        assertFalse(layout.runs().isAlreadyUnderway(train), what + "the train still counts as under way");
        assertFalse(layout.isRunning(), what + "the railway still counts as running");
        assertFalse(edge.isLockHeld(train), what + "the track is still held");
        assertSame(layout.getPoint("E_FROM").getCurrentLocomotive(), train, what + "the train is not where it set off");
        assertNull(layout.getPoint("E_TO").getCurrentLocomotive(), what + "the destination is still reserved");
    }

    /** Whether this thread is inside a method of that name. */
    private static boolean calledFrom(String method)
    {
        for (StackTraceElement frame : Thread.currentThread().getStackTrace())
        {
            if (frame.getMethodName().equals(method)) return true;
        }

        return false;
    }

    /** The last few lines, for a failure message somebody can act on */
    private static List<String> tail()
    {
        synchronized (LOGGED)
        {
            return new ArrayList<>(LOGGED.subList(Math.max(0, LOGGED.size() - 6), LOGGED.size()));
        }
    }

    /**
     * A dispatch with no path, or with no train, is refused and says which (FR-298): nothing is sent and the log names
     * the missing thing.
     *
     * MUTATION: in `Journeys.executePathInternal`, drop the `path.isEmpty()` or the `loc == null` return (one at a time)
     * and this fails.
     */
    @Test
    public void testADispatchWithNoPathOrNoTrainIsRefused() throws Exception
    {
        LOGGED.clear();

        Layout layout = new Layout(model);
        Locomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.createPoint("REFUSE_FROM", false, null);
        layout.createPoint("REFUSE_TO", false, null);
        layout.createEdge("REFUSE_FROM", "REFUSE_TO");

        assertFalse(layout.executePath(new ArrayList<Edge>(), loc, 20, null), "an empty path was dispatched");
        assertTrue(LOGGED.contains(I18n.f("autolayout.errorPathEmpty")), "no word that the path was empty: " + tail());

        LOGGED.clear();

        List<Edge> path = new ArrayList<>();

        path.add(layout.getEdge("REFUSE_FROM", "REFUSE_TO"));

        assertFalse(layout.executePath(path, null, 20, null), "a path with no train was dispatched");
        assertTrue(LOGGED.contains(I18n.f("autolayout.errorLocomotiveIsNull")), "no word that there was no train: " + tail());
    }

    /**
     * A train that did not turn on a may-turn square and has no plain copy to stand on is told so, since it will have
     * to turn round to leave; on a square that turns every train there is nothing to say, the turn was no choice.
     *
     * MUTATION: in `Journeys.standOnTheCopyItDidNotTurnOn`, drop the `!` of `!mustTurnAt(arrived)` and this fails.
     */
    @Test
    public void testATrainWithNoCopyToStandOnIsToldOnlyWhereTurningWasAChoice() throws Exception
    {
        LOGGED.clear();

        Layout layout = new Layout(model);
        Locomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.createPoint("STAND_FROM", true, model.newFeedback(1461, null).getName());
        layout.createPoint("STAND_MAY", true, model.newFeedback(1462, null).getName());
        layout.createPoint("STAND_PLAIN", true, model.newFeedback(1463, null).getName());
        layout.createPoint("STAND_END", true, model.newFeedback(1464, null).getName());
        layout.createEdge("STAND_FROM", "STAND_MAY");
        layout.createEdge("STAND_FROM", "STAND_END");
        layout.getPoint("STAND_MAY").setReversing(true).setBlock("may-square");
        layout.getPoint("STAND_PLAIN").setBlock("may-square");
        layout.getPoint("STAND_END").setTerminus(true);

        java.lang.reflect.Method stand = support.Reflect.method(Journeys.class, "standOnTheCopyItDidNotTurnOn",
            org.traincontrol.automation.Point.class, Locomotive.class, List.class);

        stand.invoke(layout.journeys(), layout.getPoint("STAND_END"), loc, Collections.singletonList(layout.getEdge("STAND_FROM", "STAND_END")));

        assertFalse(LOGGED.contains(I18n.f("autolayout.log.noPlainCopyToStandOn", "STAND_END")),
            "a real terminus, where turning is no choice, said something: " + tail());

        stand.invoke(layout.journeys(), layout.getPoint("STAND_MAY"), loc, Collections.singletonList(layout.getEdge("STAND_FROM", "STAND_MAY")));

        assertTrue(LOGGED.contains(I18n.f("autolayout.log.noPlainCopyToStandOn", "STAND_MAY")),
            "a may-turn square with no plain copy to reach said nothing: " + tail());
    }
}
