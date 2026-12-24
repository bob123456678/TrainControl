package core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Accessory;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import support.DiskState;
import support.Reflect;
import support.Settle;
import support.TestStation;
import support.TrackPlan;
import support.TrackWatch;
import static org.testng.Assert.*;

/**
 * Sanity check: run the kind of autonomy file the main UI ships with, in simulate mode, for one minute and
 * confirm the path integrity validation warning never fires - while also verifying the run was real (the
 * accessories actually actuated many times and every locomotive changed stations repeatedly).
 *
 * In simulate mode the guard is bypassed (there is no real actuation to confirm), so a clean run must
 * never record a path validation failure.  PATH_VALIDATION_ALERT_THRESHOLD is raised so the failure
 * counter never resets - any single failure would therefore be caught.  DEBUG_SIMULATE_PACKETS is on so
 * the Central Station echoes are simulated, which is what advances each accessory's actuation count.
 *
 * The frozen layout (test/autonomy_sanity_forks.json) is a ring of two forks with six stations, so two trains are
 * routinely out at once, with three locomotives and 0-1s action delays so trains cycle quickly.  The switches are
 * commanded to different positions on different routes, so they toggle constantly as the trains move around.
 */
public class testAutonomySimulationSanity
{
    private static MarklinControlStation model;

    private static final Accessory.accessoryDecoderType MM2 = Accessory.accessoryDecoderType.MM2;

    private static final String[] LOCO_NAMES =
    {
        "Auto Test Loc 1", "Auto Test Loc 2", "Auto Test Loc 3"
    };

    private static final String[] ACCESSORY_NAMES =
    {
        "Switch 1", "Switch 2", "Switch 3", "Switch 4", "Signal 5", "Signal 6", "Signal 7"
    };

    // How long to run, and how sensitively to sample locomotive positions.
    private static final long RUN_MS = 120_000;
    private static final long POLL_MS = 100;

    // Minimum activity a genuine one-minute run must produce.
    // FIVE, not twenty.  This is a time-boxed simulation, so the count measures how loaded the machine is as much as
    // whether the railway did anything: it passes alone and came back 18 inside a full battery.  The mutation it exists
    // to catch (the accessory-command loop removed from configureEdge) produces NO actuations at all, so five catches
    // it as well as twenty without going red under load.
    private static final int MIN_TOTAL_ACTUATIONS = 5;
    private static final int MIN_STATION_CHANGES_PER_LOC = 3;
    private static final int MIN_POLLS_WITH_TWO_TRAINS = 20;

    // These addresses (1-7 MM2) are exactly what a real layout occupies, and
    // MarklinControlStation.newAccessory carries over whatever actuation count already sits at the
    // address - init() restores the operator's own LocDB, not a fresh one. Taken once, before the run,
    // so the assertion below can compare the DELTA rather than the raw total.
    private static Map<String, Integer> baselineActuations;

    /** What a claim made for itself, put away when it ends. */
    private final List<Layout> simulations = new ArrayList<>();
    private final List<String> locomotives = new ArrayList<>();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        model = TestStation.simulatedInDebug();

        // Not connected: the layout may enter simulate mode, and exec() takes the simulated-echo branch so
        // accessory actuations are confirmed (which is what advances getNumActuations()).
        model.setNetworkCommState(false);
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        // Guard enabled; never reset the counter so even a single failure is detectable.
        Layout.PATH_INTEGRITY_VALIDATION = true;
        Layout.PATH_VALIDATION_ALERT_THRESHOLD = Integer.MAX_VALUE;

        // parseAuto only places locomotives that already exist - create the three the file references.
        model.newMM2Locomotive(LOCO_NAMES[0], 61);
        model.newMM2Locomotive(LOCO_NAMES[1], 62);
        model.newMM2Locomotive(LOCO_NAMES[2], 63);

        // The accessories referenced by the edges must exist in the DB - parseAuto does not reliably create
        // them - so add each one the file uses (the number in the name is the address).
        for (int address = 1; address <= 4; address++) model.newSwitch(address, MM2, false);
        for (int address = 5; address <= 7; address++) model.newSignal(address, MM2, false);

        baselineActuations = new HashMap<>();

        for (String name : ACCESSORY_NAMES)
        {
            baselineActuations.put(name, model.getAccessoryByName(name).getNumActuations());
        }

        loadSanityFixture();
    }

    /** A locomotive of the claim's own. */
    private MarklinLocomotive locomotive(String name, int address)
    {
        locomotives.add(name);

        return model.newMM2Locomotive(name, address);
    }

    /** The plan's railway, simulating its trains by itself: without that a run waits for its sensors for ever. */
    private Layout simulated(TrackPlan plan) throws Exception
    {
        Layout layout = plan.layout();
        simulations.add(layout);

        Settle.simulate(layout);
        layout.setSimulate(true);

        return layout;
    }

    /** Makes the run on a thread of its own: it has to complete in this many seconds, or the claim fails in these words. */
    private static void completes(Callable<Boolean> run, int seconds, Layout layout, String refused, String wedged)
        throws Exception
    {
        FutureTask<Boolean> running = new FutureTask<>(run);
        Thread thread = new Thread(running, "a-run-with-a-limit");
        thread.setDaemon(true);
        thread.start();

        try
        {
            assertTrue(running.get(seconds, TimeUnit.SECONDS), refused);
        }
        catch (TimeoutException tooLong)
        {
            layout.stopLocomotives();
            running.cancel(true);
            fail(wedged);
        }
    }

    /**
     * Two turns in one session do not add up to a flip of anything: the record names the LAST one.  The window writes
     * the facing ABSOLUTELY, from the side the train came in by at the turn (the stored facing is stale when the drain
     * reads it; behaviour/editing-while-running.md 6a), so two turns must not cancel.  The shuttle runs: after the
     * outward leg the record names the east end, after the return the west end, never two entries for one locomotive.
     *
     * MUTATION: keeping the old toggle (removing the name on the second turn) fails the last assertion.
     */
    @Test
    public void testTwoTurnsInOneSessionCancel() throws Exception
    {
        Layout layout = simulated(TrackPlan.on(model, 47421).stations("B4 west", "B4 east")
            .rail("B4 west", "B4 east", 50).rail("B4 east", "B4 west", 50));

        // BOTH ENDS TURN, which is what a shuttle is.
        layout.getPoint("B4 west").setReversing(true);
        layout.getPoint("B4 east").setReversing(true);

        MarklinLocomotive loc = locomotive("B4 shuttle", 232);
        loc.setTrainLength(1);

        assertTrue(layout.moveLocomotive("B4 shuttle", "B4 west", false),
            "precondition: the locomotive must be placed");
        assertTrue(layout.journeys().takeReversalsOnArrival().isEmpty(),
            "precondition: nothing is owed before the shuttle runs");

        layout.runLocomotives();
        runLeg(layout, loc, "out", "B4 west", "B4 east");

        // ONE LEG, ONE TURN RECORDED, AT THE END IT REACHED.  Read WITHOUT draining, or the second
        // leg starts from a clean slate and the assertion below is about nothing ever having been
        // recorded rather than about the second turn replacing the first.
        assertEquals(owed(layout).get(loc.getName()), "B4 east",
            "after the outward leg the graph is owed the turn at the east end, and it is not. The"
            + " rest of this test cannot tell a record that follows the train from one that was"
            + " never made");

        runLeg(layout, loc, "back", "B4 east", "B4 west");

        Map<String, String> after = layout.journeys().takeReversalsOnArrival();

        assertEquals(after.get(loc.getName()), "B4 west",
            "the shuttle turned at both ends and the graph is owed nothing, or is owed the end it"
            + " left. The record names WHERE a train turned so the window can write the facing"
            + " absolutely - the side it came in by, at the square it is standing on - and a"
            + " record that cancels leaves the train at the far end with nothing said about it"
            + " (REV9-A1, replacing the parity of VAL9-A1)");
        assertEquals(after.size(), 1,
            "one locomotive has two turns owed at once, so one of them names a square it has"
            + " already left: " + after);
    }

    /**
     * What the graph is owed, without draining it: the names owed a facing, against the Point each turned at.  By
     * reflection, as the only public reader is the drain, which would destroy the state the next leg checks.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, String> owed(Layout layout) throws Exception
    {
        return new LinkedHashMap<>((Map<String, String>) Reflect.get(Layout.class, layout, "reversedOnArrival"));
    }

    private static void runLeg(Layout layout, MarklinLocomotive loc, String which, String from, String to)
        throws Exception
    {
        List<Edge> path = TrackPlan.path(layout, from, to);

        assertTrue(layout.isPathClear(path, loc, true),
            "the " + which + " leg is refused before it starts");

        completes(() -> layout.executePath(path, loc, 30, null), 20, layout,
            "the " + which + " leg reported failure rather than completing",
            "the " + which + " leg never arrived, so its reversal never happened");
    }

    /**
     * A train stopped to turn on its way is where it turns, not at the sensor before (OB-317): the railway says so
     * while the train turns, so the diagram is redrawn then.
     *
     * MUTATION: record the turning point only after the turn again, or tell nothing at the turn's stop, and this fails.
     */
    @Test
    public void testATrainTurningOnItsWayIsWhereItTurns() throws Exception
    {
        // A RANGE NO OTHER CLASS USES: shared numbers have failed runs before (see testBothProtectingSignalsAreThrown)
        final Layout layout = simulated(TrackPlan.on(model, 47511).stations("C4 A", "C4 B").plain("C4 M", "C4 R")
            .line("C4 A", "C4 M", "C4 R", "C4 B"));

        // A second for the turn, so it is long enough to be seen
        layout.setMaxDelay(1);
        layout.setMinDelay(1);
        layout.getPoint("C4 R").setReversing(true);

        final MarklinLocomotive loc = locomotive("C4 turner", 232);
        loc.setReversible(true);

        final Set<String> placed = Collections.synchronizedSet(new LinkedHashSet<String>());
        final boolean[] sampling = {true};
        // WHAT THE RAILWAY TELLS WHILE THE TRAIN TURNS
        final boolean[] toldWhileTurning = {false};
        Thread sampler = null;

        try
        {
            // AND THE RAILWAY SAYS SO WHILE IT TURNS: the track diagram is redrawn only when the railway's
            // callbacks fire, and none fired between the point's record and the end of the step - so a train turning
            // alone was drawn at the sensor before, running, for the whole of its turn
            layout.setCallback("RSA31-C2", (edges, train, flag) ->
            {
                Point at = layout.standingTrains().whereTheTrainIs(loc);

                if (loc.equals(train) && loc.getSpeed() == 0 && at != null && "C4 R".equals(at.getName()))
                {
                    toldWhileTurning[0] = true;
                }

                return null;
            });

            assertTrue(layout.moveLocomotive("C4 turner", "C4 A", false), "precondition: the locomotive must be placed");

            sampler = new Thread(() ->
            {
                while (sampling[0])
                {
                    Point at = layout.standingTrains().whereTheTrainIs(loc);

                    if (loc.getSpeed() == 0 && layout.getActiveLocomotives().containsKey(loc) && at != null
                        && !"C4 A".equals(at.getName()) && !"C4 B".equals(at.getName()))
                    {
                        placed.add(at.getName());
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
            }, "RSA30-C4 sampler");

            sampler.setDaemon(true);
            sampler.start();

            completes(() -> layout.journeys().executePath(TrackPlan.path(layout, "C4 A", "C4 M", "C4 R", "C4 B"), loc, 30,
                null, Layout.ALWAYS_REVERSE), 30, layout,
                "precondition: the run reported failure rather than completing",
                "precondition: the run never reached its destination");
        }
        finally
        {
            sampling[0] = false;
            if (sampler != null) sampler.join(1000);
        }

        assertFalse(placed.isEmpty(), "precondition: the train never stood still on its way, so it never turned");

        assertEquals(placed, Collections.singleton("C4 R"), "standing to turn at C4 R, the train was placed at "
            + placed + " (RSA30-C4)");

        assertTrue(toldWhileTurning[0], "while the train stood at C4 R to turn, the railway told nothing that redraws the"
            + " track diagram, so it was drawn at the sensor before, running, for the whole turn (RSA31-C2)");
    }

    /**
     * A turn the railway makes at the destination is recorded there.  Its echo lands inside the run's own pause while
     * `isRunning()` is still true, so the window takes the baseline-only branch and the idle reconcile LEVELS the
     * baseline rather than following it; the setup would go on saying the train had not reversed.  Lives here because
     * it needs a run that ARRIVES (`DEBUG_SIMULATE_PACKETS` and a watchdog).  The drain is asserted too: a record read
     * without clearing is re-applied on every refresh.
     *
     * MUTATION: removing the `reversedOnArrival.put` at the arrival fails the first assertion; making
     * `takeReversalsOnArrival` a plain getter fails the last.
     */
    @Test
    public void testATurnAtTheDestinationIsRecordedThere() throws Exception
    {
        // MEASURED, and generously.  A reversing destination brings the track-room rule with it,
        // and an unmeasured fixture is refused by it before the run starts - which would report
        // "the arrival never happened" for a reason that has nothing to do with what is on test.
        Layout layout = simulated(TrackPlan.on(model, 47411).stations("B4 start", "B4 end").rail("B4 start", "B4 end", 50));

        // A REVERSING point rather than a terminus: both turn an arriving train without asking, but a terminus
        // brings the track-room rule with it, and an unmeasured two-point fixture is refused by it before the run
        // starts.  The block under test is the same either way.
        layout.getPoint("B4 end").setReversing(true);

        MarklinLocomotive loc = locomotive("B4 turner", 231);
        loc.setTrainLength(1);

        assertTrue(layout.moveLocomotive("B4 turner", "B4 start", false),
            "precondition: the locomotive must be placed");
        assertTrue(layout.journeys().takeReversalsOnArrival().isEmpty(),
            "precondition: nothing has been reversed yet, or the assertion below cannot tell this"
            + " run's reversal from an older one");

        // Separated from the run below so a refusal is not reported as a failed journey - two very
        // different faults with one symptom.
        List<Edge> path = TrackPlan.path(layout, "B4 start", "B4 end");
        assertTrue(layout.isPathClear(path, loc, true),
            "the path is refused before it starts, so the run below could never arrive");

        layout.runLocomotives();

        completes(() -> layout.executePath(path, loc, 30, null), 20, layout,
            "the path reported failure rather than completing, so the arrival never happened",
            "the run never reached its destination, so this test never exercised the arrival");

        Map<String, String> turned = layout.journeys().takeReversalsOnArrival();

        assertEquals(turned.get(loc.getName()), "B4 end",
            "the railway turned the train round at its destination and recorded nothing, or"
            + " recorded it against the wrong square. Neither of the two paths that follow a"
            + " direction change can see this one - the echo arrives while the run is still going,"
            + " and the idle reconcile then levels the baseline - so the graph never learns it"
            + " (IND9-B4). The SQUARE is part of the record because the window writes the facing"
            + " absolutely from the side the train came in by there (REV9-A1)");
        assertTrue(layout.journeys().takeReversalsOnArrival().isEmpty(),
            "the record was not drained, so the same reversal is written to the graph again on"
            + " every refresh, flipping the facing back and forth instead of recording it once");

        // AND A DRAIN THAT WAS NOT WRITTEN CAN BE PUT BACK.  Draining happens before the caller has written
        // anything, and the caller can fail (no setup to write to, a store that throws on the second of three
        // names); those turns would be gone, the opposite of what a record "recorded here, where it is certain" is
        // for.
        layout.journeys().restoreReversalsOnArrival(turned);
        assertTrue(layout.journeys().takeReversalsOnArrival().containsKey(loc.getName()),
            "a drained reversal that was never written to the graph cannot be put back, so every"
            + " way of failing to write one - no session, a throwing flip - loses the turn the"
            + " railway actually made (RGD-C7)");

        // Idempotent about NULL, because the caller passes whatever its loop did not reach.
        layout.journeys().restoreReversalsOnArrival(null);
        assertTrue(layout.journeys().takeReversalsOnArrival().isEmpty(),
            "restoring nothing put something back, so the reconcile's finally block would"
            + " resurrect a turn it had just written and flip the facing a second time");
    }
    /**
     * (Re)loads the frozen autonomy file from the test folder as the model's auto layout.
     *
     * Called after EVERY test method, not just at class setup, because Layout's version counter is
     * static: every construction retires all earlier instances, and a retired Layout refuses to
     * dispatch - executePathInternal turns every picked path away at its entry fence, while
     * runLocomotive's own loop keeps spinning on the plain running flag.  So any test in this class
     * that builds its own Layout silently disarms the soak test, which then fails with "should have
     * executed at least one path" whenever TestNG happens to order it second.  Within-class order is
     * arbitrary reflection order, so that failure comes and goes between runs of an unchanged suite.
     * Reloading makes the fixture the newest - and therefore current - instance again, whatever the
     * order.
     *
     * Only tests reach that state.  A real reload goes through parseAuto, which stops the outgoing
     * layout before replacing it; retiring one that is still running takes a direct new Layout(model).
     */
    private static void loadSanityFixture() throws Exception
    {
        model.parseAuto(DiskState.text(new File("test/autonomy_sanity_forks.json")));
    }

    @AfterMethod(alwaysRun = true)
    public void putAwayAndRestoreSanityFixture() throws Exception
    {
        for (Layout layout : simulations) layout.stopLocomotives();
        for (String name : locomotives) model.deleteLoc(name);

        simulations.clear();
        locomotives.clear();

        loadSanityFixture();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
        Layout.PATH_VALIDATION_ALERT_THRESHOLD = 3;

        if (model == null) return;

        if (model.hasAutoLayout()) model.getAutoLayout().stopLocomotives();

        for (String name : LOCO_NAMES) model.deleteLoc(name);
    }

    @Test
    public void testSimulatedAutonomyRaisesNoWarning() throws Exception
    {
        Layout layout = model.getAutoLayout();

        assertTrue(layout != null && layout.isValid(),
            "The autonomy file must parse into a valid layout");

        // Count each locomotive's completed routes (= station-to-station moves) via the arrival callback.
        // This is reliable, unlike sampling getLocomotiveLocation, which returns an arbitrary one of the
        // several points a locomotive occupies mid-path (and so can appear stuck while the train runs).
        Map<String, AtomicInteger> stationChanges = new HashMap<>();

        for (String name : LOCO_NAMES)
        {
            stationChanges.put(name, new AtomicInteger(0));
            model.getLocByName(name).setCallback(Layout.CB_ROUTE_END,
                (l) -> stationChanges.get(l.getName()).incrementAndGet());
        }

        model.go();
        layout.runLocomotives();

        boolean sawActivity = false;

        TrackWatch watch = new TrackWatch(layout);

        // Soak, confirming no warning ever fires.
        long deadline = System.currentTimeMillis() + RUN_MS;

        while (System.currentTimeMillis() < deadline)
        {
            if (!layout.getActiveLocomotives().isEmpty()) sawActivity = true;

            // WHAT THIS CAN AND CANNOT CATCH.  It reads as a check on the path-integrity guard and is not one: that
            // guard compares each accessory against the state it was commanded to, and in simulate mode no accessory is
            // actuated, so `configureAndLockPath` returns before it (`Layout.java:3043-3046`) and no regression in it
            // can move this counter.  The guard is reachable only with a Central Station attached, so no automated test
            // reaches it - stated here rather than left looking covered.  What the counter DOES see is
            // `handleMisconfiguredPath` reached the other two ways: a configure that failed, or a lock that threw.
            assertTrue(layout.getPathValidationFailureCount() == 0,
                "a path was abandoned as misconfigured during the run - a configure that failed or a "
                    + "lock that threw, since the actuation guard itself is skipped in simulate "
                    + "(failures="
                    + layout.getPathValidationFailureCount() + ")");

            // No two trains on one track (support.TrackWatch).  MUTATION: cap trains out at one in Layout.isPathClear
            // (`trainsUnderway() >= 1`) and the floor after the loop fails.
            watch.poll();

            Thread.sleep(POLL_MS);
        }

        layout.stopLocomotives();

        // Let any in-flight paths finish so the actuation counters settle and the run threads exit before
        // teardown removes the locomotives.
        Settle.until(() -> layout.getActiveLocomotives().isEmpty(), 5000);

        watch.requireOverlap(MIN_POLLS_WITH_TWO_TRAINS);

        // The run must not have been vacuous.
        assertTrue(sawActivity, "The simulated autonomy should have executed at least one path");

        // Accessories must actually have been actuated a meaningful number of times (the switches toggle as
        // trains take the different routes).
        int totalActuations = 0;

        for (String name : ACCESSORY_NAMES)
        {
            Accessory acc = model.getAccessoryByName(name);
            assertTrue(acc != null, "Accessory " + name + " should exist");

            // MUTATION this catches: remove the accessory-command loop from PathLocks.configureEdge so autonomy never
            // throws a switch.  A baseline of 0 (or a DB carried-over count instead of a delta) would stay >=
            // MIN_TOTAL_ACTUATIONS from whatever the operator's own restored LocDB already had at this address; the
            // delta since setUpClass does not.
            totalActuations += acc.getNumActuations() - baselineActuations.get(name);
        }

        assertTrue(totalActuations >= MIN_TOTAL_ACTUATIONS,
            "Accessories should have actuated at least " + MIN_TOTAL_ACTUATIONS
                + " times since the run began (was " + totalActuations + ")");

        // Every locomotive must have changed stations enough times.
        for (String name : LOCO_NAMES)
        {
            int changes = stationChanges.get(name).get();
            assertTrue(changes >= MIN_STATION_CHANGES_PER_LOC,
                name + " should have changed stations at least " + MIN_STATION_CHANGES_PER_LOC
                    + " times (was " + changes + ")");
        }

        // And no path abandoned as misconfigured across the whole run.  See the same assertion
        // earlier in this class for what that does and does not cover.
        assertTrue(layout.getPathValidationFailureCount() == 0,
            "a path was abandoned as misconfigured during the run - a configure that failed or a lock "
            + "that threw; the actuation guard itself is skipped in simulate and cannot be covered here");
    }

    /**
     * Two consecutive path points sharing one s88 must not wedge the run.
     *
     * The simulation announces each point by setting its sensor, waits for the occupancy to hold
     * 201ms, then spawns a DETACHED thread to clear it "behind the train" after a random delay.
     * That clear has no relevance check.  When the next point shares the same sensor - routine on
     * the real layout, where BottomMainPost and TunnelLongParkReverse both report 2013 - the stale
     * clear can land after the next point's announcement: either inside the 201ms hold window
     * (the waiter starts over) or between the announcement and the wait (the waiter never sees
     * occupancy).  Both leave the waiter blocked on a sensor no producer will ever set again -
     * observed live at 04:07:37.970, one millisecond after the milestone.
     *
     * Real hardware is immune: a physical sensor spanning both points simply stays held.  Only the
     * per-point pulse model manufactures the false gap.
     *
     * This is a RACE, so the red is probabilistic per iteration; six iterations make a silent
     * pre-fix pass astronomically unlikely, and the first wedge fails fast by the run's limit.
     */
    @Test
    public void testSharedSensorPulsesDoNotWedgeThePath() throws Exception
    {
        MarklinLocomotive loc = locomotive("Sim race loc", 64);

        for (int i = 1; i <= 6; i++)
        {
            TrackPlan plan = TrackPlan.on(model, 47401).stations("SR A").plain("SR M1").stations("SR B");
            plan.layout().createPoint("SR M2", false, plan.layout().getPoint("SR M1").getS88());

            Layout layout = simulated(plan.line("SR A", "SR M1", "SR M2", "SR B"));

            assertTrue(layout.moveLocomotive("Sim race loc", "SR A", false),
                "iteration " + i + ": precondition - the locomotive must be placed");

            completes(() -> layout.executePath(TrackPlan.path(layout, "SR A", "SR M1", "SR M2", "SR B"), loc, 30, null), 15,
                layout, "iteration " + i + ": the path reported failure rather than completing",
                "iteration " + i + ": WEDGED - the stale clear-behind of SR M1 destroyed "
                + "the shared sensor 47402 after SR M2 was announced, and the waiter is now "
                + "blocked on a sensor no producer will ever set again");

            // Let the final detached clear threads settle before the next iteration resets state.
            // Belt and braces since the stand-down fence: constructing the next iteration's Layout
            // retires this one, so its stragglers stand down on their own.
            Thread.sleep(300);
        }
    }

    /**
     * A clear-behind that outlives its Layout must not clear a sensor the NEXT run needs.
     *
     * The clear is spawned detached after a delay of up to maxDelay SECONDS, so a run can end - and its
     * Layout be replaced by a reload - with clears still pending.  The epoch map is per instance, so an
     * orphan clear consults a map the new run never bumps: it passes its own stand-down check and
     * clears the sensor anyway.  That is the same stale-clear wedge the epoch guard fixes within one Layout,
     * one Layout boundary later.
     *
     * Deterministic, unlike its sibling: the delay makes the clear provably still pending when the
     * Layout is retired, and the precondition below asserts exactly that - so if the timing margin were
     * ever lost this test would fail loudly rather than start passing for the wrong reason.
     */
    @Test
    public void testAClearFromARetiredLayoutStandsDown() throws Exception
    {
        final int CLEAR_DELAY_S = 3;

        MarklinLocomotive loc = locomotive("Sim orphan loc", 65);

        Layout retiring = simulated(TrackPlan.on(model, 47411).stations("SO A", "SO B").rail("SO A", "SO B"));
        // Max before min - setMinDelay rejects a value above the current maximum
        retiring.setMaxDelay(CLEAR_DELAY_S);
        retiring.setMinDelay(CLEAR_DELAY_S);

        String destination = retiring.getPoint("SO B").getS88();

        assertTrue(retiring.moveLocomotive("Sim orphan loc", "SO A", false),
            "precondition: the locomotive must be placed");

        // Returns once SO B is reached - its clear-behind thread is still sleeping off the delay.
        assertTrue(retiring.executePath(TrackPlan.path(retiring, "SO A", "SO B"), loc, 30, null),
            "precondition: the path must complete");
        assertTrue(model.getFeedbackState(destination),
            "precondition: the destination sensor is still set and its clear-behind still pending");

        // Retire the layout, exactly as loading another autonomy configuration would.
        new Layout(model);
        assertFalse(retiring.isCurrentLayout(),
            "precondition: the first layout must now be retired");

        Thread.sleep((CLEAR_DELAY_S + 3) * 1000L);

        assertTrue(model.getFeedbackState(destination),
            "a clear-behind belonging to a retired Layout cleared a sensor that belongs to the "
                + "current one - the SF-B1 wedge, one reload later");
    }

    /**
     * Proves the actuation-confirmation guard that testSimulatedAutonomyRaisesNoWarning trusts to stay silent can fire.
     * The soak runs with "simulate": true, so Layout.configureAndLockPath returns BEFORE validatePathActuation and "no
     * warning fired" is unfalsifiable there.  This small Layout has simulate OFF and DEBUG_SIMULATE_PACKETS on, with
     * the path's one accessory driven to the wrong state so it can never confirm.
     *
     * MUTATION: delete the guard in Layout (or make validatePathActuation return true, or PATH_INTEGRITY_VALIDATION =
     * false); the failure is never recorded.
     */
    @Test
    public void testPathValidationCanActuallyFireOutsideSimulateMode() throws Exception
    {
        int originalMs = Layout.PATH_VALIDATION_MS;
        Layout.PATH_VALIDATION_MS = 100;

        MarklinLocomotive loc = locomotive("Sanity val loc", 66);

        try
        {
            Layout layout = TrackPlan.on(model, 47421).unsensed("SANITY_VAL_A").stations("SANITY_VAL_B")
                .rail("SANITY_VAL_A", "SANITY_VAL_B").layout();
            layout.setSimulate(false);

            assertFalse(layout.isSimulate(),
                "precondition: this Layout must run the real guard, not the simulate-mode bypass the "
                    + "soak test above relies on for its own reason to exist");

            Edge edge = layout.getEdge("SANITY_VAL_A", "SANITY_VAL_B");

            MarklinAccessory acc = model.newSwitch(8, MM2, false);
            edge.addConfigCommand(acc.getName(), Accessory.accessorySetting.TURN);

            // Continuously drives the accessory to the opposite of its commanded state so it can never
            // confirm.
            final boolean[] corrupting = { true };

            Thread corrupter = new Thread(() ->
            {
                while (corrupting[0])
                {
                    acc.setSwitched(false);

                    try
                    {
                        Thread.sleep(2);
                    }
                    catch (InterruptedException ex)
                    {
                        return;
                    }
                }
            });

            corrupter.setDaemon(true);
            corrupter.start();

            int before = layout.getPathValidationFailureCount();
            boolean result;

            try
            {
                result = layout.configureAndLockPath(Arrays.asList(edge), loc);
            }
            finally
            {
                corrupting[0] = false;
            }

            assertFalse(result,
                "a misconfigured accessory must fail configureAndLockPath outside simulate mode");

            assertTrue(layout.getPathValidationFailureCount() > before,
                "validatePathActuation must have recorded the failure - this is exactly the mechanism "
                    + "the soak test above trusts to stay silent, and its simulate=true Layout never lets "
                    + "it run at all");
        }
        finally
        {
            Layout.PATH_VALIDATION_MS = originalMs;
        }
    }
}
