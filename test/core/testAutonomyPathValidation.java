package core;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Logger;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Accessory.accessorySetting;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;
import support.Components;
import support.LayoutSandbox;
import support.LogTap;
import support.Packets;
import support.Reflect;
import support.Settle;
import support.TestStation;
import support.TrackPlan;
import support.Trips;
import static org.testng.Assert.*;

/**
 * Verifies the configureAndLockPath guard in Layout: autonomy trains must not be released until the
 * Central Station confirms the path's accessories reached their commanded state.  On a mismatch the guard
 * stops the locomotive and releases its locks (returning false so executePath does not run it); power is
 * deliberately left on so other locomotives are unaffected, and autonomy re-attempts the path organically.
 * A UI popup is only raised once failures reach PATH_VALIDATION_ALERT_THRESHOLD, and at most once per
 * Layout instance - further failures keep being logged and counted but do not re-trigger it.
 *
 * The tests run disconnected with DEBUG_SIMULATE_PACKETS = true so exec() echoes each accessory command
 * back (simulating a working CS), letting the accessories confirm.  A fault is forced by asynchronously
 * driving the configured accessories to the wrong state out of band - so validation fails and the guard
 * takes the error path.  The error path is observed via the return value and the released path locks (not
 * a shared field), since multiple locomotives validate concurrently.
 */
public class testAutonomyPathValidation
{
    private static MarklinControlStation model;

    private static final Accessory.accessoryDecoderType MM2 = Accessory.accessoryDecoderType.MM2;

    private static int locCounter = 0;

    private static LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // Before init(), not after: init() reads TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF as soon as showUI constructs
        // the real window, so a sandbox opened afterwards protects nothing: the window could write to Adam's own
        // railway (OB-111) or raise a modal prompt no test here clicks, stalling the battery.
        sandbox = LayoutSandbox.open();

        // A window, so the failure popup renders and the operator can see the error.
        model = TestStation.simulatedWithWindowInDebug();

        // The window loads its own setup in a posted turn, which would retire the first claim's railway (OB-744)
        Components.settle();

        // Not connected => exec() takes the simulated-echo branch; debug is on so that branch is active.
        model.setNetworkCommState(false);
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        // Keep the tests fast: the fault case waits out this timeout once.  The production default is much
        // larger to accommodate a slow Central Station.
        Layout.PATH_VALIDATION_MS = 100;

        // Exercise the guard explicitly (this is the production default, but be robust to other tests).
        Layout.PATH_INTEGRITY_VALIDATION = true;
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
        Layout.PATH_VALIDATION_MS = 1000;
        Layout.PATH_INTEGRITY_VALIDATION = true;

        if (sandbox != null) sandbox.close();
    }

    /** Every claim starts with the power on, the station answering and the short deadline. */
    @BeforeMethod
    public void powerOn()
    {
        model.go();

        // The station's echo turns it on
        Settle.until(model::getPowerState, 1000);
    }

    @AfterMethod(alwaysRun = true)
    public void answerAgain()
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
        Layout.PATH_VALIDATION_MS = 100;
    }

    /** From here the station answers nothing by itself, until {@link #answerAgain} or the end of the claim. */
    private static void silence()
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
    }

    /** What the station says about these switches, and waits until it is taken as their confirmation. */
    private static void stationConfirms(boolean turned, String what, MarklinAccessory... switches)
    {
        for (MarklinAccessory one : switches) echo(one, turned);

        assertTrue(Settle.until(() -> Arrays.stream(switches).allMatch(one -> one.isConfirmedAt(turned)), 2000),
            "precondition: " + what + " must land");
    }

    /**
     * A freshly-built single-edge path (A -> B) whose edge commands two switches to TURN.
     */
    private static class TestPath
    {
        Layout layout;
        List<Edge> path;
        MarklinAccessory acc1;
        MarklinAccessory acc2;
    }

    /**
     * Builds an isolated layout.  Distinct accessory addresses per test prevent the fault test's
     * corrupted accessories from leaking into the clean tests (the accessory DB is shared).
     */
    private TestPath buildPath(int addressBase, String suffix) throws Exception
    {
        return buildPath(addressBase, suffix, model);
    }

    /**
     * Same fixture, against a caller-supplied ViewListener rather than the model directly - for
     * testUiAlertFiresAtMostOncePerLayout, which needs to count calls to showAutonomyAlert rather than
     * just read the latch afterwards.
     */
    private TestPath buildPath(int addressBase, String suffix, ViewListener control)
        throws Exception
    {
        TestPath tp = new TestPath();

        // The destination's sensor clear, so the path reads as available
        tp.layout = TrackPlan.on(new Layout(control), model, addressBase).unsensed("A" + suffix).stations("B" + suffix)
            .rail("A" + suffix, "B" + suffix).layout();

        // The test reports the sensors itself, which a simulation would otherwise do (FR-267)
        tp.layout.setSimulate(false);

        tp.path = TrackPlan.path(tp.layout, "A" + suffix, "B" + suffix);
        tp.acc1 = turnedBy(tp.path.get(0), addressBase);
        tp.acc2 = turnedBy(tp.path.get(0), addressBase + 1);

        return tp;
    }

    /** A switch at this address, which the edge commands to TURN. */
    private static MarklinAccessory turnedBy(Edge edge, int address)
    {
        MarklinAccessory turned = model.newSwitch(address, MM2, false);
        edge.addConfigCommand(turned.getName(), accessorySetting.TURN);

        return turned;
    }

    /**
     * A three-point path A -> B -> C, so that reserving it holds more than one point at once.  The
     * single-edge fixture above cannot show the reservation being torn down, because there is only
     * ever one point to hold.
     */
    private TestPath buildThreePointPath(int addressBase, String suffix) throws Exception
    {
        String a = "A" + suffix, b = "B" + suffix, c = "C" + suffix;

        TestPath tp = new TestPath();
        tp.layout = TrackPlan.on(model, addressBase).unsensed(a).stations(b, c).line(a, b, c).layout();
        tp.layout.setSimulate(false);

        tp.path = TrackPlan.path(tp.layout, a, b, c);
        tp.acc1 = turnedBy(tp.path.get(0), addressBase + 2);
        tp.acc2 = turnedBy(tp.path.get(1), addressBase + 3);

        return tp;
    }

    /**
     * With atomic routes off, the track a train has passed is given back - lock edges and all (MT-087).  Written as a
     * run: the early release happens inside executePath's progress loop and there is no other door to it.
     *
     * MUTATION this catches: putting `setLockedEdgeUnoccupied()` back at the early release leaves the
     * crossing held while the train is still going, and the assertion fails.
     */
    @Test
    public void testNonAtomicGivesBackTheLocksOfTrackThePassedTrainHasCleared() throws Exception
    {
        // The ORIGIN needs no sensor, so it is the one point here that is not a station.  FOUR edges, not two: a
        // two-edge run is over in a second and unlockPath releases everything at the end, so it could not tell "given
        // back early" from "given back at the end", which is the whole question.
        Layout layout = TrackPlan.on(model, 91).unsensed("NA_A", "NA_X").stations("NA_B", "NA_C", "NA_D", "NA_E", "NA_Y")
            .line("NA_A", "NA_B", "NA_C", "NA_D", "NA_E").rail("NA_X", "NA_Y").layout();

        layout.setAtomicRoutes(false);
        layout.setSimulate(true);
        Settle.simulate(layout);

        // The crossing this run's FIRST edge needs, and nothing else about the run touches.
        Edge crossing = layout.getEdge("NA_X", "NA_Y");
        List<Edge> path = TrackPlan.path(layout, "NA_A", "NA_B", "NA_C", "NA_D", "NA_E");
        path.get(0).addLockEdge(crossing);

        MarklinLocomotive loc = dummyLoc();
        loc.setPreferredSpeed(35);
        loc.setTrainLength(0);

        layout.getPoint("NA_A").setLocomotive(loc);

        assertFalse(crossing.isLockHeld(null), "precondition: the crossing is free before the run");

        final Thread run = new Thread(() -> layout.executePath(path, loc, 35, null));

        run.setDaemon(true);
        run.start();

        try
        {
            // The crossing has to be TAKEN first, or "it came free" says nothing.
            assertTrue(Settle.until(() -> crossing.isLockHeld(null), 10000),
                "precondition: the run never locked the crossing, so there is nothing to release");

            // ...and given back once the train is past the edge that needed it, WHILE THE RUN IS
            // STILL GOING.  That is the whole of non-atomic mode, and the only thing that separates
            // it from atomic: everything comes free at the end either way.
            final boolean[] stillRunning = {false};

            assertTrue(Settle.until(() ->
            {
                if (crossing.isLockHeld(null)) return false;

                stillRunning[0] = run.isAlive();

                return true;
            }, 30000),
                "the crossing was never released at all");

            assertTrue(stillRunning[0],
                "the crossing this train had already passed came free only when the whole run "
                + "finished.  Non-atomic mode gives the edge back the moment the tail is clear of it "
                + "and used to keep its lock edges to the end, so every throat the train had been "
                + "through blocked every route that crossed it for the rest of the run - which is "
                + "Adam's \"no movement is allowed at all\"");
        }
        finally
        {
            layout.stopLocomotives();

            run.join(10000);
        }
    }

    private MarklinLocomotive dummyLoc()
    {
        return new MarklinLocomotive(model, 1, MarklinLocomotive.decoderType.MM2, "PV Loc " + (++locCounter));
    }

    /**
     * Continuously drives both accessories to STRAIGHT (the opposite of the commanded TURN) until closed, so the path
     * never validates, no matter how many times it is re-configured.  The CONFIGURE_SLEEP gap between the
     * two config commands guarantees the pair is never both-confirmed at once.
     */
    private static final class Corrupter extends Thread implements AutoCloseable
    {
        private final TestPath tp;
        private volatile boolean closed;

        Corrupter(TestPath tp)
        {
            this.tp = tp;
            setDaemon(true);
            start();
        }

        @Override
        public void run()
        {
            while (!closed)
            {
                tp.acc1.setSwitched(false);
                tp.acc2.setSwitched(false);

                try
                {
                    Thread.sleep(2);
                }
                catch (InterruptedException ex)
                {
                    return;
                }
            }
        }

        @Override
        public void close()
        {
            closed = true;
        }
    }

    /**
     * Repeated clean configurations never spuriously trip the guard.
     */
    @Test
    public void testManyCleanConfigurationsPass() throws Exception
    {
        for (int i = 0; i < 15; i++)
        {
            TestPath tp = buildPath(100 + i * 2, "_many" + i);

            boolean result = tp.layout.configureAndLockPath(tp.path, dummyLoc());

            assertTrue(result, "Run " + i + ": configureAndLockPath should return true");
            assertTrue(model.getPowerState(), "Run " + i + ": a clean configuration must not cut power");
        }
    }

    /**
     * A misconfigured accessory takes the error path: the guard stops the locomotive and releases its
     * locks (returning false) after a single validation attempt, leaving power on for everyone else.
     */
    @Test
    public void testMisconfiguredAccessoryTriggersErrorPath() throws Exception
    {
        TestPath tp = buildPath(21, "_fault");

        MarklinLocomotive loc = dummyLoc();

        // A fresh dummyLoc() already sits at speed 0, so asserting getSpeed() == 0 would prove nothing about
        // handleMisconfiguredPath's loc.setSpeed(0).  A nonzero speed here means the closing assertion can only pass
        // if the guard stopped it.
        loc.setSpeed(30);
        assertTrue(loc.getSpeed() == 30, "precondition: the locomotive must be moving before the fault");

        boolean result;
        long start = System.currentTimeMillis();

        try (Corrupter backToStraight = new Corrupter(tp))
        {
            result = tp.layout.configureAndLockPath(tp.path, loc);
        }

        // Validation failed, so the path is not executed
        assertFalse(result, "configureAndLockPath must return false when the path cannot be confirmed");

        // On time: the path's own switches answering in the wrong state do not count as a busy station (OB-425).
        // MUTATION: in `PathLocks.validatePathActuation`, extend the deadline for every echo; this waits out the cap.
        assertTrue(System.currentTimeMillis() - start < 3000,
            "a path switched back by someone else must fail at its first deadline, not after the busy-station cap");

        // Power stays on - the guard stops the loco and releases its locks instead of cutting power, so
        // other locomotives are unaffected
        assertTrue(model.getPowerState(), "Power must stay on after a misconfigured path");

        // The locomotive is stopped and the failed path's locks are released
        assertTrue(loc.getSpeed() == 0,
            "The locomotive must be stopped - it was moving at 30 before the fault, so this can only "
                + "pass if handleMisconfiguredPath actually stopped it");
        assertFalse(tp.path.get(0).isOccupied(dummyLoc()), "The failed path's edge must be released");
    }

    /**
     * A station still answering is waited for (OB-425): a CS3 switches one accessory at a time, about a second each,
     * so a path's three switches come back one by one after another train's backlog, long after
     * PATH_VALIDATION_MS * (switches + 1).
     * MUTATION: in `PathLocks.validatePathActuation`, extend the deadline only for echoes of accessories not on the path;
     * the third switch lands after it.
     */
    @Test
    public void testABusyStationIsWaitedFor() throws Exception
    {
        TestPath tp = buildPath(140, "_busy");
        MarklinAccessory third = turnedBy(tp.path.get(0), 142);

        long[] outcome = behindABusyStation(tp, 145, 30, () -> {}, tp.acc1, tp.acc2, third);

        assertEquals(outcome[0], 1L, "A path whose switches are answered after a busy station's backlog must pass");
    }

    /**
     * A path that gave up behind a busy station (OB-425) leaves its switch command queued there, and the station still
     * carries it out later.  A path needing that switch the other way must not start on the switch's old echo, nor on
     * the late one, but only on the echo of its own command (OB-567).
     * MUTATION: in `PathLocks`, drop `forgetConfirmations(path)` from `handleMisconfiguredPath` and the `unanswered` tests
     * from `validatePathActuation`, together, as either holds path B back; path B starts at once.
     */
    @Test
    public void testALateSwitchCommandCannotThrowATurnoutUnderALaterTrain() throws Exception
    {
        // Path A throws `shared`; path B, on another track, needs it straight.
        TestPath tp = buildPath(190, "_late");
        MarklinAccessory shared = tp.acc1;
        TrackPlan.on(tp.layout, model, 192).unsensed("C_late").stations("D_late").rail("C_late", "D_late");

        Edge other = tp.layout.getEdge("C_late", "D_late");
        other.addConfigCommand(shared.getName(), accessorySetting.STRAIGHT);

        // An earlier run's echo: the station last reported `shared` straight.
        stationConfirms(false, "the old straight echo", shared);

        // Busy with another accessory past A's cap and on through B's wait, and A's own commands queued behind it
        try (BusyStation station = new BusyStation(195, 2 * Layout.PATH_VALIDATION_BUSY_MAX + 50))
        {
            assertFalse(tp.layout.configureAndLockPath(tp.path, dummyLoc()),
                "precondition: path A must give up while the station is still busy");

            boolean[] straightAtRelease = {false};
            CompletableFuture<Boolean> b = CompletableFuture.supplyAsync(() ->
            {
                boolean started = tp.layout.configureAndLockPath(Arrays.asList(other), dummyLoc());
                straightAtRelease[0] = !shared.isSwitched();
                return started;
            });

            // B's own setting takes 2 x CONFIGURE_SLEEP (300 ms); then it must still be waiting.
            assertFalse(Settle.until(b::isDone, 600),
                "Path B started on the switch's old straight echo, before the station had answered "
                + "B's own command; A's queued command then threw the turnout under B's train");

            // D63: the station executes every command it received, so A's throw arrives first, then B's own.
            stationConfirms(true, "A's late echo", shared);
            assertFalse(b.isDone(), "Path B must not start on A's late echo, which is not the position it asked for");

            echo(shared, false);

            assertTrue(b.get(5, TimeUnit.SECONDS), "Path B must start on its own command's echo");
            assertTrue(straightAtRelease[0], "The turnout must be straight when B's train is released");
        }
    }

    /**
     * A path whose own echo never comes still gives up at the cap, and its switches lose their confirmation too, even
     * one an older echo had confirmed at the position it asked for (OB-567).
     * MUTATION: drop `acc.forgetConfirmation()` in `PathLocks.handleMisconfiguredPath`; the old echo still counts.  Or
     * drop the `Math.min` with the cap in `PathLocks.validatePathActuation`; it waits as long as the station is busy.
     */
    @Test
    public void testAPathThatGivesUpLeavesItsSwitchesUnconfirmed() throws Exception
    {
        TestPath tp = buildPath(200, "_forgot");
        stationConfirms(true, "the old echo", tp.acc1);

        long[] outcome = behindABusyStation(tp, 205, 200, () -> {});

        assertEquals(outcome[0], 0L, "Switches never answered must fail the path");
        assertTrue(outcome[1] < (Layout.PATH_VALIDATION_BUSY_MAX + 15) * (long) Layout.PATH_VALIDATION_MS,
            "The wait must end at the cap, not when the station falls quiet: it took " + outcome[1] + " ms");
        assertFalse(tp.acc1.isConfirmedAt(true),
            "A switch of a path that gave up must not stay confirmed on an echo older than the command left queued");
    }

    /**
     * Only the switches of a path that gave up lose their confirmation: a path over switches it never touched still
     * starts at once on their last echo, with the station answering nothing (OB-567).
     * MUTATION: in `MarklinAccessory.setSwitched`, clear `actuationConfirmed` before every command; this path fails.
     */
    @Test
    public void testASwitchNoGivenUpPathTouchedStillPassesOnItsLastEcho() throws Exception
    {
        TestPath given = buildPath(210, "_givenUp");
        TestPath kept = buildPath(212, "_untouched");
        stationConfirms(true, "the old echoes", kept.acc1, kept.acc2);
        silence();

        assertFalse(given.layout.configureAndLockPath(given.path, dummyLoc()),
            "precondition: a path the station never answers must give up");
        assertTrue(kept.layout.configureAndLockPath(kept.path, dummyLoc()),
            "A path over switches no given-up path touched must still pass on their last echo");
    }

    /**
     * A path retried after giving up does not start on the late echoes of the commands it gave up on, only on its own
     * commands' echoes: the given-up command cannot be treated as valid (OB-567).
     * MUTATION: drop the `confirmAfterNextCommand` line in `MarklinAccessory.setSwitched`; the retry starts at once.
     */
    @Test
    public void testARetryDoesNotStartOnTheLateEchoesOfTheCommandsItGaveUpOn() throws Exception
    {
        TestPath tp = buildPath(220, "_retried");
        silence();

        assertFalse(tp.layout.configureAndLockPath(tp.path, dummyLoc()),
            "precondition: a path the station never answers must give up");

        // The station carries out the given-up commands after all, before the retry sends its own.
        stationConfirms(true, "the late echoes", tp.acc1, tp.acc2);

        // A long first deadline, so the retry is still waiting when its own echoes come.
        Layout.PATH_VALIDATION_MS = 1000;
        Future<Boolean> retry = setting(tp);

        // Its own setting takes 3 x CONFIGURE_SLEEP (450 ms); then it must still be waiting.
        assertFalse(Settle.until(retry::isDone, 750),
            "The retry must not start on the late echoes of the commands it gave up on");

        echo(tp.acc1, true);
        echo(tp.acc2, true);
        assertTrue(retry.get(5, TimeUnit.SECONDS), "The retry must start on its own echoes");
    }

    /**
     * A path given back by a stop during its wait may leave its commands queued as well: the next path needing its
     * switch in the position an older echo confirmed does not start on that echo, only on its own command's (OB-567).
     * MUTATION: drop `forgetConfirmations` from `RunControl.giveBackUnrun`; the next path starts on the old echo.
     */
    @Test
    public void testAPathGivenBackByAStopLeavesItsSwitchesUnconfirmed() throws Exception
    {
        TestPath tp = buildPath(230, "_givenBack");
        stationConfirms(true, "the old echo", tp.acc1);

        assertEndedUncounted(tp, behindABusyStation(tp, 235, 200, tp.layout::stopEveryTrainWhereItIs));

        // The next path: the same switch alone, the station answering nothing, then answering
        tp.path.get(0).clearConfigCommand(tp.acc2.getName());
        silence();
        assertFalse(tp.layout.configureAndLockPath(tp.path, dummyLoc()),
            "The next path started on the switch's old echo while the given-back command could still be queued");

        answerAgain();

        assertTrue(tp.layout.configureAndLockPath(tp.path, dummyLoc()), "The next path must start on its own echo");
    }

    /**
     * A path a stop cut short while its switches were being set (OB-805) leaves the one it commanded unconfirmed too.
     * MUTATION: drop `forgetConfirmations` from `RunControl.giveBackUnrun`; the next path starts on the old echo.
     */
    @Test
    public void testAPathAStopCutShortLeavesItsSwitchUnconfirmed() throws Exception
    {
        TestPath tp = buildThreePointPath(300, "_cutShort");
        stationConfirms(true, "the old echo", tp.acc1);

        try (BusyStation station = new BusyStation(305, 0))
        {
            // Within the first edge's CONFIGURE_SLEEP
            station.at(50, tp.layout::stopEveryTrainWhereItIs);

            assertEndedUncounted(tp, configured(tp));
        }
        assertFalse(tp.acc2.isSwitched(), "the switch past the stop was thrown");

        tp.path.get(1).clearConfigCommand(tp.acc2.getName());
        silence();
        assertFalse(tp.layout.configureAndLockPath(tp.path, dummyLoc()), "The next path started on the switch's old echo");

        answerAgain();
        assertTrue(tp.layout.configureAndLockPath(tp.path, dummyLoc()), "The next path must start on its own echo");
    }

    /**
     * A failed path names only its switches really unconfirmed, not a confirmed one it commands on two edges (OB-567).
     * MUTATION: in `PathLocks.handleMisconfiguredPath`, forget each switch inside the naming loop; the repeated switch is
     * named for having been forgotten at its first edge.
     */
    @Test
    public void testAFailedPathNamesOnlyItsUnconfirmedSwitches() throws Exception
    {
        TestPath tp = buildThreePointPath(240, "_named");
        tp.path.get(1).addConfigCommand(tp.acc1.getName(), accessorySetting.TURN);
        stationConfirms(true, "the echo", tp.acc1);

        MarklinLocomotive loc = dummyLoc();
        silence();
        List<String> said = saidWhile(() -> assertFalse(tp.layout.configureAndLockPath(tp.path, loc),
            "precondition: the path fails on its silent switch"));

        assertTrue(said.contains(I18n.f("autolayout.errorPathMisconfigured", loc.getName(),
            tp.acc2.getName() + " (turn)")), "The failure must name only the switch never confirmed: " + said);
    }

    /**
     * A switch thrown the other way, or there and back, just before a path takes it is confirmed only once the station
     * has carried out every one of those throws: not by the echo from before, by a doubled one, by one other throw of
     * someone else's, nor by the echo of an earlier throw (OB-679).
     * MUTATION: in `PathLocks.validatePathActuation`, drop `|| unanswered(accessories) > 0`; the wait ends at once.
     * And: in `MarklinAccessory.parseMessage`, count down on every echo; the doubled one lets it start.
     */
    @Test
    public void testASwitchJustThrownIsConfirmedOnlyByItsLastThrow() throws Exception
    {
        MarklinAccessory other = model.newSwitch(259, MM2, false);
        int address = 250;

        for (boolean[] thrown : new boolean[][] {{false}, {false, true}, {false, true, false}})
        {
            TestPath tp = oneSwitchTurned(address, thrown);
            Layout.PATH_VALIDATION_MS = 1000;
            Future<Boolean> path = setting(tp);

            // Someone else's throw, to where the switch already was; then what was commanded, each answered twice
            echo(tp.acc1, true);

            for (int i = 0; i < (thrown.length + 1) / 2; i++)
            {
                for (boolean position : new boolean[] {false, true})
                {
                    assertFalse(Settle.until(path::isDone, 400), "The path started with throw " + (2 * i + 1) + " of "
                        + thrown.length + " still queued at the station");
                    echo(tp.acc1, position);
                    // Another switch's in between, or the double is dropped as the CS3's second packet
                    echo(other, position);
                    echo(tp.acc1, position);
                }
            }

            assertTrue(path.get(1, TimeUnit.SECONDS), "The path must start on its own echo");
            address += 2;
        }
    }

    /**
     * An echo that never comes for a throw just before does not hold a path for good: once the station has been quiet
     * for the path's wait it starts on what the station last said, and the next path over the switch does not wait
     * again; a station still busy at the longest wait refuses it, naming the switch, and a Stop gives it back (OB-679).
     * MUTATION: in `PathLocks.validatePathActuation`, `quiet = false`; the first path fails.  Or drop
     * `forgetUnanswered`; it fails too.  Or `quiet = remaining <= 0`; the busy station's path starts.
     * And: in `MarklinAccessory.setSwitched`, set `unansweredSince` at every throw; the lost echo keeps counting.
     */
    @Test
    public void testALostEchoOfAThrowJustBeforeHoldsThePathOnlySoLong() throws Exception
    {
        TestPath tp = oneSwitchTurned(260, false);
        long start = System.currentTimeMillis();
        assertTrue(tp.layout.configureAndLockPath(tp.path, dummyLoc()), "A lost echo must not fail the path");
        assertTrue(System.currentTimeMillis() - start < 1500, "The path waited too long for a lost echo");
        assertEquals(tp.acc1.getUnanswered(), 0, "The next path must not wait for the lost echo again");

        tp.acc1.setSwitched(false);
        assertEquals(tp.acc1.getUnanswered(), 1, "precondition: a throw the station has not answered");
        Reflect.set(Accessory.class, tp.acc1, "unansweredSince",
            System.nanoTime() - 61L * 1000000000L);
        assertEquals(tp.acc1.getUnanswered(), 0, "A throw unanswered for a minute must hold no path");
        tp.acc1.setSwitched(true);
        assertEquals(tp.acc1.getUnanswered(), 0, "The throw given up on must not count again with the next command");

        // Behind a busy station, paths wanting the switch each way in turn: their throws must not renew the minute
        tp.acc1.setSwitched(false);
        Reflect.set(Accessory.class, tp.acc1, "unansweredSince",
            System.nanoTime() - 59500L * 1000000L);
        tp.acc1.setSwitched(true);
        assertEquals(tp.acc1.getUnanswered(), 2, "precondition: a lost echo, then a throw the other way");
        assertTrue(Settle.until(() -> tp.acc1.getUnanswered() == 0, 1500), "A later throw kept a lost echo counting");

        TestPath busy = oneSwitchTurned(262, false);
        List<String> said = saidWhile(() -> assertEquals(behindABusyStation(busy, 265, 200, () -> {})[0], 0L,
            "The path started though the station was still busy and may yet throw its switch the other way"));
        assertTrue(said.toString().contains(busy.acc1.getName() + " (turn)"), "The failure must name the switch: " + said);

        TestPath stopped = oneSwitchTurned(267, false);
        assertEndedUncounted(stopped, behindABusyStation(stopped, 269, 200, stopped.layout::stopEveryTrainWhereItIs));
    }

    /**
     * The echo of an earlier throw shows the station is still at work, so a path whose own answer comes after its first
     * deadline is not refused (OB-679).
     * MUTATION: in `PathLocks.validatePathActuation`, drop `|| left < fewest`; the path is refused.
     */
    @Test
    public void testAnEarlierThrowsEchoExtendsTheWait() throws Exception
    {
        TestPath tp = oneSwitchTurned(272, false);
        Layout.PATH_VALIDATION_MS = 500;
        Future<Boolean> path = setting(tp);

        // Two waits past the first deadline, 1 s after the switches are set, and within 1 s of the echo
        assertFalse(Settle.until(path::isDone, 800), "The path started on the echo from before");
        echo(tp.acc1, false);
        assertFalse(Settle.until(path::isDone, 700), "The path was refused while its own command was next");
        echo(tp.acc1, true);
        assertTrue(path.get(1, TimeUnit.SECONDS), "The path must start on its own echo");
    }

    private Future<Boolean> setting(TestPath tp)
    {
        return CompletableFuture.supplyAsync(() -> tp.layout.configureAndLockPath(tp.path, dummyLoc()));
    }

    /** What the log said while `step` ran. */
    private static List<String> saidWhile(Components.Action step) throws Exception
    {
        List<String> said = Collections.synchronizedList(new ArrayList<>());
        Handler tap = LogTap.messagesInto(said);
        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);

        try
        {
            step.run();
        }
        finally
        {
            Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);
        }

        return said;
    }

    /** A path over one switch, confirmed turned as the path wants it and then `thrown`, the station answering nothing. */
    private TestPath oneSwitchTurned(int address, boolean... thrown) throws Exception
    {
        answerAgain();

        TestPath tp = buildPath(address, "_thrown" + address);
        tp.path.get(0).clearConfigCommand(tp.acc2.getName());
        stationConfirms(true, "the old echo", tp.acc1);
        silence();

        for (boolean position : thrown) tp.acc1.setSwitched(position);

        return tp;
    }

    private static void echo(MarklinAccessory accessory, boolean switched)
    {
        model.receiveMessage(Packets.accessoryEcho(accessory, switched));
    }

    /**
     * A Stop at the station ends the wait at once, rather than after the station's backlog, and the train goes back
     * unrun without counting against the accessories.
     * MUTATION: in `PathLocks.validatePathActuation`, take `owner.control.getPowerEpoch() != power` out of the loop's test;
     * the wait runs on.  Or call `handleMisconfiguredPath` whatever ended the wait; the failure is counted.
     */
    @Test
    public void testAStopEndsTheWait() throws Exception
    {
        TestPath tp = buildPath(160, "_stopped");

        assertEndedUncounted(tp, behindABusyStation(tp, 165, 200, () -> model.receiveMessage(Packets.powerStop())));
    }

    /**
     * And so does stopping every train where it is, as a reload or an Unload does.
     * MUTATION: in `PathLocks.validatePathActuation`, take `owner.stopsOrdered.get() != stops` out of the loop's test.
     */
    @Test
    public void testStoppingEveryTrainEndsTheWait() throws Exception
    {
        TestPath tp = buildPath(170, "_halted");

        assertEndedUncounted(tp, behindABusyStation(tp, 175, 200, tp.layout::stopEveryTrainWhereItIs));
    }

    /**
     * A power cut while the switches are still being set (CONFIGURE_SLEEP an edge) is a power cut too: the switches
     * never confirm, and the train goes back unrun without counting against the accessories.
     * MUTATION: in `Layout.configureAndLockPath`, read `stops` and `power` after the lock loop instead of beside
     * `replacements`; the wait runs to its deadline and the failure is counted.
     */
    @Test
    public void testAPowerCutWhileTheSwitchesAreSetEndsTheWait() throws Exception
    {
        TestPath tp = buildThreePointPath(180, "_cutWhileSet");

        try (BusyStation station = new BusyStation(185, 0))
        {
            // Within the first edge's CONFIGURE_SLEEP, as the path has two
            station.at(50, () -> model.receiveMessage(Packets.powerStop()));

            assertEndedUncounted(tp, configured(tp));
        }
    }

    private static void assertEndedUncounted(TestPath tp, long[] outcome)
    {
        assertEquals(outcome[0], 0L, "A path still waiting when the trains are stopped must not be released");
        assertTrue(outcome[1] < 3000, "The stop must end the wait at once: it took " + outcome[1] + " ms");
        assertEquals(tp.layout.getPathValidationFailureCount(), 0,
            "A stop is not a misconfigured path, so it must not count toward the accessories warning");
    }

    /**
     * Configures the path while a "station" answers switch `other` every 50 ms, `busy` times, runs `halfway` after
     * the tenth, and then answers `answered` 95 ms apart, a CS3's pace at PATH_VALIDATION_MS 100.  The path's own
     * commands go unanswered until then.
     *
     * @return {1 if the path passed, else 0; how long configureAndLockPath took in ms}
     */
    private long[] behindABusyStation(TestPath tp, int other, int busy, Runnable halfway, MarklinAccessory... answered)
        throws Exception
    {
        try (BusyStation station = new BusyStation(other, busy))
        {
            station.at(10 * 50L + 25, halfway);

            for (int i = 0; i < answered.length; i++)
            {
                MarklinAccessory a = answered[i];
                station.at(busy * 50L + i * 95L, () -> echo(a, true));
            }

            return configured(tp);
        }
    }

    /** {1 if the path passed, else 0; how long configureAndLockPath took in ms}. */
    private long[] configured(TestPath tp)
    {
        long start = System.currentTimeMillis();
        boolean passed = tp.layout.configureAndLockPath(tp.path, dummyLoc());

        return new long[] {passed ? 1 : 0, System.currentTimeMillis() - start};
    }

    /** A station that answers only what it is told to and when, on a thread of its own, until closed. */
    private static final class BusyStation implements AutoCloseable
    {
        private final ScheduledExecutorService answers = Executors.newSingleThreadScheduledExecutor();

        /** Answers the switch at address `other`, there and back, every 50 ms and this many times. */
        BusyStation(int other, int times)
        {
            MarklinAccessory busyOne = model.newSwitch(other, MM2, false);
            silence();

            for (int i = 0; i < times; i++)
            {
                boolean switched = i % 2 == 0;
                at(i * 50L, () -> echo(busyOne, switched));
            }
        }

        void at(long ms, Runnable said)
        {
            answers.schedule(said, ms, TimeUnit.MILLISECONDS);
        }

        @Override
        public void close() throws InterruptedException
        {
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
            answers.shutdownNow();
            answers.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    /**
     * In pure simulation mode there is no real actuation to confirm, so the guard is bypassed entirely -
     * even a deliberately misconfigured accessory must not cut power.
     */
    @Test
    public void testSimulateModeBypassesValidation() throws Exception
    {
        TestPath tp = buildPath(31, "_sim");
        tp.layout.setSimulate(true);

        boolean result;
        try (Corrupter backToStraight = new Corrupter(tp))
        {
            result = tp.layout.configureAndLockPath(tp.path, dummyLoc());
        }

        assertTrue(result);
        assertTrue(model.getPowerState(), "Simulation mode must bypass the guard (power stays on)");
    }

    /**
     * The UI popup is suppressed until the failure count reaches PATH_VALIDATION_ALERT_THRESHOLD, and then
     * fires at most ONCE per Layout instance: further failures past the threshold keep being logged and
     * counted (the count never resets), but must not re-trigger the popup - the console log is considered
     * sufficient after the first alert.
     *
     * hasShownPathValidationAlert() is a latch that is set once and never cleared, so asserting it is
     * still true after further failures cannot fail no matter how many extra popups those failures
     * raised - a mutation that moved control.showAutonomyAlert(...) OUT of the "not shown yet" guard
     * (Layout.java:2807-2812) would leave every one of those assertions green while the operator got a
     * modal dialog on every failure for the rest of the session.  So this counts the actual calls to
     * showAutonomyAlert through a proxy ViewListener, rather than only reading the latch.
     */
    @Test
    public void testUiAlertFiresAtMostOncePerLayout() throws Exception
    {
        int originalThreshold = Layout.PATH_VALIDATION_ALERT_THRESHOLD;
        Layout.PATH_VALIDATION_ALERT_THRESHOLD = 3;

        final int[] alertCalls = { 0 };

        ViewListener counting =
            (ViewListener) Proxy.newProxyInstance(
                ViewListener.class.getClassLoader(),
                new Class<?>[] { ViewListener.class },
                (proxy, method, args) ->
                {
                    if (method.getName().equals("showAutonomyAlert")) alertCalls[0]++;
                    return method.invoke(model, args);
                });

        try
        {
            TestPath tp = buildPath(41, "_thresh", counting);

            try (Corrupter backToStraight = new Corrupter(tp))
            {
                // The path is released after each failure, so it can be re-attempted on the same layout.
                // Below the threshold the count climbs but the alert must not have fired yet.
                for (int i = 1; i < Layout.PATH_VALIDATION_ALERT_THRESHOLD; i++)
                {
                    tp.layout.configureAndLockPath(tp.path, dummyLoc());
                    assertTrue(tp.layout.getPathValidationFailureCount() == i,
                        "Failure " + i + " should accumulate without alerting");
                    assertFalse(tp.layout.hasShownPathValidationAlert(),
                        "Alert must not fire before the threshold is reached (failure " + i + ")");
                    assertEquals(alertCalls[0], 0,
                        "showAutonomyAlert must not be called before the threshold is reached");
                }

                // The failure that reaches the threshold fires the one-time alert.
                tp.layout.configureAndLockPath(tp.path, dummyLoc());
                assertTrue(tp.layout.hasShownPathValidationAlert(),
                    "Alert must fire once the threshold is reached");
                assertEquals(alertCalls[0], 1,
                    "showAutonomyAlert must be called exactly once when the threshold is first reached");

                // Further failures keep accumulating (the count is never reset) but must not re-alert -
                // the latch stays true, no second popup is raised, and - unlike the latch - this can
                // actually tell the difference: it counts every call, not just whether one ever happened.
                for (int i = 0; i < 3; i++)
                {
                    tp.layout.configureAndLockPath(tp.path, dummyLoc());
                }

                assertTrue(tp.layout.getPathValidationFailureCount() == Layout.PATH_VALIDATION_ALERT_THRESHOLD + 3,
                    "The failure count must keep accumulating past the threshold");
                assertTrue(tp.layout.hasShownPathValidationAlert(),
                    "The alert latch must remain set (no reset, no repeat popups)");
                assertEquals(alertCalls[0], 1,
                    "showAutonomyAlert must still have been called only once - three more failures must "
                        + "not have raised three more popups");
            }

            // Keep the UI up briefly so the operator can actually read the single popup before the suite
            // tears it down (the alert is shown asynchronously on the EDT).
            Thread.sleep(5000);
        }
        finally
        {
            Layout.PATH_VALIDATION_ALERT_THRESHOLD = originalThreshold;
        }
    }

    private static void commandASwitchWeDoNotHave(TestPath tp)
    {
        // No accessory can be called this - the maximum logical address is 320 (MM2) and 2048 (DCC)
        String missing = "Switch 99999";
        assertNull(model.getAccessoryByName(missing), "precondition: the accessory must not exist");

        tp.path.get(0).addConfigCommand(missing, accessorySetting.TURN);
    }

    /**
     * An edge whose configuration names an accessory that is not in the database cannot be set up, so
     * the path must be refused outright rather than locked and handed to a locomotive.  Otherwise the
     * switch is never commanded and the train runs over it in whatever position it was left in.
     *
     * This is deliberately independent of Path Integrity Validation and of simulation mode: that guard
     * asks whether the Central Station confirmed an actuation, whereas here no command is sent at all.
     */
    @Test
    public void testMissingAccessoryPreventsPathFromBeingUsed() throws Exception
    {
        TestPath tp = buildPath(51, "_missing");

        commandASwitchWeDoNotHave(tp);

        MarklinLocomotive loc = dummyLoc();

        assertFalse(tp.layout.isPathClear(tp.path, loc),
            "a path naming an accessory we do not have must not be reported as clear");

        assertFalse(tp.layout.configureAndLockPath(tp.path, loc),
            "the path must not be locked, nor reported as ready to run");

        assertFalse(tp.path.get(0).isOccupied(dummyLoc()),
            "the rejected path must not be left locked");

        assertTrue(model.getPowerState(),
            "power must stay on so the other locomotives are unaffected");

        // The rest of the layout is still usable - only this path is refused.  Rejecting it during the
        // preview means inspecting a path (pickPath, getPossiblePaths, debugPath) no longer has the
        // side effect of invalidating the whole configuration.
        assertTrue(tp.layout.isValid(),
            "one unusable path must not invalidate the entire layout");
    }

    /**
     * The same case end to end: executePath must refuse to release the locomotive at all.
     */
    @Test
    public void testMissingAccessoryPreventsLocomotiveFromDeparting() throws Exception
    {
        TestPath tp = buildPath(61, "_missingrun");

        commandASwitchWeDoNotHave(tp);

        MarklinLocomotive loc = dummyLoc();
        tp.layout.getPoint("A_missingrun").setLocomotive(loc);

        assertFalse(tp.layout.executePath(tp.path, loc, 30, null),
            "the locomotive must not be released onto a path that could not be set up");

        assertTrue(loc.getSpeed() == 0, "the locomotive must never have been started");

        assertFalse(tp.path.get(0).isOccupied(dummyLoc()),
            "the rejected path must not be left locked");
    }

    /**
     * Two paths holding one crossing, and the first to finish does not free it.  `Edge.occupied` is a count, not a
     * boolean: with two edges naming a third as a lock edge (what a crossing looks like when the editor writes it), the
     * first release must not free the crossing with a train still on it.  This is the flag itself, shared by both
     * modes.
     */
    @Test
    public void testTwoPathsHoldingOneCrossingBothHaveToLetGo() throws Exception
    {
        Layout layout = TrackPlan.on(model, 80).unsensed("CT_A", "CT_B", "CT_C", "CT_D", "CT_X", "CT_Y")
            .rail("CT_A", "CT_B").rail("CT_C", "CT_D").rail("CT_X", "CT_Y").layout();

        // The crossing, which is on neither path and protected by both
        Edge crossing = layout.getEdge("CT_X", "CT_Y");
        Edge first = layout.getEdge("CT_A", "CT_B");
        Edge second = layout.getEdge("CT_C", "CT_D");

        first.addLockEdge(crossing);
        second.addLockEdge(crossing);

        MarklinLocomotive asking = dummyLoc();

        first.setOccupied();
        second.setOccupied();

        assertTrue(crossing.isLockHeld(asking), "precondition: two locks make a crossing held");

        first.setUnoccupied();

        assertTrue(crossing.isLockHeld(asking),
            "one of the two paths across this crossing finished and the crossing went free, with the "
            + "other train still holding it.  A boolean cannot count claims: the second lock wrote the "
            + "same true as the first, and the first release wrote false for both (RC-A9)");

        second.setUnoccupied();

        assertFalse(crossing.isLockHeld(asking),
            "both paths let go and the crossing is still held, so a count is being raised more often "
            + "than it is lowered and this track is blocked for the rest of the session");
    }

    /**
     * A path does not give up an edge twice, because the second time it may not be its own: with atomicRoutes off,
     * executePath releases each edge once the tail has passed (keeping its lock edges) and unlockPath releases
     * everything again at the end.  A locks an edge, releases it early, B locks a DIFFERENT edge naming A's edge as a
     * lock edge, then A's unlockPath must not touch it.  B's edge naming A's and not the reverse is what
     * GraphEdgeEdit writes.
     */
    @Test
    public void testAPathDoesNotReleaseAnEdgeItHasAlreadyReleased() throws Exception
    {
        Layout layout = TrackPlan.on(model, 83).unsensed("DR_A", "DR_M1", "DR_M2").stations("DR_B")
            .rail("DR_A", "DR_B").rail("DR_M1", "DR_M2").layout();
        layout.setAtomicRoutes(false);

        // A's path.  It names nothing, which is what lets a second train reach it at all.
        Edge shared = layout.getEdge("DR_A", "DR_B");
        // B's path, which protects A's edge while B is crossing
        Edge protector = layout.getEdge("DR_M1", "DR_M2");
        protector.addLockEdge(shared);

        MarklinLocomotive first = dummyLoc();
        MarklinLocomotive second = dummyLoc();
        MarklinLocomotive third = dummyLoc();

        layout.getPoint("DR_A").setLocomotive(first);

        List<Edge> path = Arrays.asList(shared);

        assertTrue(layout.configureAndLockPath(path, first), "precondition: the path locks cleanly");

        // What executePath does once the tail has provably passed: release the edge, and record that
        // it has been released.  Both halves, because unlockPath reads the record.
        Trips.cleared(layout, first).add(shared);

        // AND THE RECORD OF WHAT WAS GIVEN BACK, which is the one `unlockPath` reads: the cleared set is
        // kept in atomic mode too, where nothing in it has been released, so it cannot say what a run still holds.
        // `executePath` writes both on an early release; this writes both.
        Trips.releasedEarly(layout, first).add(shared);

        shared.setLockedEdgeUnoccupied();

        assertFalse(shared.isLockHeld(third),
            "precondition: the early release lets the edge go");

        // And by now a second train has locked something that protects it
        protector.setOccupied();

        assertTrue(shared.isLockHeld(third),
            "precondition: the second train's lock protects the edge the first has left");

        layout.unlockPath(path, first);

        assertTrue(shared.isLockHeld(third),
            "the first train's path released this edge a SECOND time when it finished, and by then the "
            + "claim standing on it belonged to the second train - so the track is now free while a "
            + "train is crossing it, and the next path over it will be allowed out (RC-A9)");

        // And the second train letting go really does free it, so this is not simply stuck
        protector.setUnoccupied();

        assertFalse(shared.isLockHeld(third),
            "the second train let go and the edge is still held, so something is raising the count "
            + "more often than it lowers it and this track is blocked for the rest of the session");
    }

    /**
     * A path over points A, B and C of this prefix, and a crossing off it from X to Y that is locked whenever the
     * first edge is; atomic routes are off.
     */
    private static Layout pastACrossing(String prefix) throws Exception
    {
        String a = prefix + "_A", b = prefix + "_B", c = prefix + "_C", x = prefix + "_X", y = prefix + "_Y";

        Layout layout = TrackPlan.on(model, 81).unsensed(a, b, x).stations(c, y).line(a, b, c).rail(x, y).layout();
        layout.setAtomicRoutes(false);
        layout.getEdge(a, b).addLockEdge(layout.getEdge(x, y));

        return layout;
    }

    /**
     * With atomic routes disabled, unlockPath must release a skipped edge's LOCK edges.
     *
     * executePath's early unlock frees each edge as the train clears it, using
     * setLockedEdgeUnoccupied - which deliberately leaves the edge's lock edges held until the path
     * completes, since a crossing may still be in use.  unlockPath is what finally releases them.  But
     * if another locomotive has claimed the edge's end point in the meantime, unlockPath skips the edge
     * to avoid clearing that locomotive's lock - and used to skip the lock edges along with it, leaving
     * the crossing marked occupied for the rest of the session and blocking every path through it.
     */
    @Test
    public void testUnlockPathReleasesLockEdgesOfASkippedEdge() throws Exception
    {
        Layout layout = pastACrossing("LE");
        Edge crossing = layout.getEdge("LE_X", "LE_Y");
        List<Edge> path = TrackPlan.path(layout, "LE_A", "LE_B", "LE_C");

        MarklinLocomotive loc = dummyLoc();
        MarklinLocomotive intruder = dummyLoc();

        layout.getPoint("LE_A").setLocomotive(loc);

        assertTrue(layout.configureAndLockPath(path, loc), "precondition: the path locks cleanly");
        assertTrue(crossing.isOccupied(dummyLoc()), "precondition: the crossing is locked with the path");

        // What executePath's early unlock does once the train has cleared the first edge: release the
        // edge but deliberately not its lock edges
        path.get(0).setLockedEdgeUnoccupied();

        // ...and by then another locomotive has taken the point the train has just left
        layout.getPoint("LE_B").setLocomotive(intruder);

        layout.unlockPath(path, loc);

        assertFalse(crossing.isOccupied(dummyLoc()),
            "the crossing must be released even though its edge was skipped");
    }

    /**
     * Two different locomotives cannot end up on one square, however they are put there: "one square, one
     * locomotive", the invariant hand placement can break (setLocomotive's sweep enforces "one locomotive, one
     * place").  Placing by hand displaces deliberately, but the OTHER copy of an occupied platform left both trains
     * on one piece of track.
     */
    @Test
    public void testHandPlacingOnAnOccupiedSquareDisplacesWhoeverIsThere() throws Exception
    {
        // One platform, emitted as two copies - which is what an arrival-side split produces
        Layout layout = TrackPlan.on(model, 85).square("main:4,4", "BLK_east", "BLK_west").layout();

        // Through moveLocomotive, because that is the hand-placement door and the rule lives there.
        // Real locomotives, since it resolves them by name against the control station.
        String first = model.getLocList().get(0);
        String second = model.getLocList().get(1);

        assertTrue(layout.moveLocomotive(first, "BLK_east", false),
            "precondition: the first train can be placed");

        assertEquals(layout.getPoint("BLK_east").getCurrentLocomotive(),
            model.getLocByName(first), "precondition: it is standing on one copy");

        // and now somebody puts another train on the other copy of the same platform
        assertTrue(layout.moveLocomotive(second, "BLK_west", false),
            "the placement itself must still take effect");

        assertEquals(layout.getPoint("BLK_west").getCurrentLocomotive(),
            model.getLocByName(second));

        assertNull(layout.getPoint("BLK_east").getCurrentLocomotive(),
            "two trains were left standing on one square");
    }

    /**
     * A lock edge refuses a route when another route HOLDS it, and not merely because a train is parked at the point
     * it leads to.  One test on purpose: dropping the parked-train refusal is only safe because the held-lock refusal
     * exists.  The parked train cannot be on the protected track (reduction cuts an edge at every sensor); counted as
     * an obstruction, a train next to a junction was a permanent roadblock.
     */
    @Test
    public void testALockEdgeRefusesAHeldRouteButNotAParkedTrain() throws Exception
    {
        Layout layout = pastACrossing("LK");
        Edge crossing = layout.getEdge("LK_X", "LK_Y");
        List<Edge> path = TrackPlan.path(layout, "LK_A", "LK_B", "LK_C");

        MarklinLocomotive loc = dummyLoc();
        MarklinLocomotive parked = dummyLoc();

        layout.getPoint("LK_A").setLocomotive(loc);

        assertTrue(layout.isPathClear(path, loc), "precondition: the path is clear with nothing about");

        // A train standing at the far end of the crossing.  It is not on the crossing.
        layout.getPoint("LK_Y").setLocomotive(parked);

        assertTrue(layout.isPathClear(path, loc),
            "a train parked at the point a lock edge leads to is not on the track the lock protects");

        // ...but a route that has actually taken that track is.
        crossing.setOccupied();

        assertFalse(layout.isPathClear(path, loc),
            "a lock edge held by another route must refuse this one");

        crossing.setUnoccupied();

        assertTrue(layout.isPathClear(path, loc), "and is offered again once that route releases it");
    }

    /**
     * Control: the identical path runs normally once the accessory exists, confirming the tests above
     * fail for the missing accessory and not for anything else in the setup.
     */
    @Test
    public void testPathRunsOnceTheAccessoryExists() throws Exception
    {
        TestPath tp = buildPath(71, "_present");

        turnedBy(tp.path.get(0), 75);

        MarklinLocomotive loc = dummyLoc();

        assertTrue(tp.layout.isPathClear(tp.path, loc),
            "control: with every accessory present the path is clear");

        assertTrue(tp.layout.configureAndLockPath(tp.path, loc),
            "control: with every accessory present the path locks and is ready");
    }
    /**
     * A path that fails to configure leaves the train at its start, not on no point at all.
     * handleMisconfiguredPath releases the locks and promises to leave the train "at its start point (it never
     * departed)"; the start had already been swept off during locking, so releasing the end points left the train
     * nowhere - invisible to pickPath, and out of autonomy until a reload.
     */
    @Test
    public void testAFailedConfigurationLeavesTheTrainAtItsStart() throws Exception
    {
        TestPath tp = buildThreePointPath(60, "_strand");

        MarklinLocomotive loc = dummyLoc();

        tp.layout.getPoint("A_strand").setLocomotive(loc);

        try (Corrupter backToStraight = new Corrupter(tp))
        {
            boolean result = tp.layout.configureAndLockPath(tp.path, loc);
            assertFalse(result, "a path whose accessories never confirm must not lock");
        }

        assertEquals(tp.layout.getPoint("A_strand").getCurrentLocomotive(), loc,
            "the train was stranded on no point and has dropped out of autonomy");

        assertNull(tp.layout.getPoint("B_strand").getCurrentLocomotive(),
            "a released path must not leave the train reserving track it never reached");

        assertNull(tp.layout.getPoint("C_strand").getCurrentLocomotive());
    }

}
