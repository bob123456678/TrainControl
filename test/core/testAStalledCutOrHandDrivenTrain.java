package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Logger;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.StandingTrains;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinFeedback;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Reflect;
import static support.Settle.until;

/**
 * A journey that does not go to plan still ends cleanly (FR-210): a train that stalls, a power cut, an operator who
 * stops or drives a train autonomy holds, a destination sensor already lit, a failure part way.
 *
 * Every journey here is driven by hand: autonomy's simulation is off, and each claim makes the sensors as the train
 * would, so nothing waits on a guessed time.
 */
public class testAStalledCutOrHandDrivenTrain
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;

    private static final List<String> logged = new CopyOnWriteArrayList<>();
    private static Handler tap;
    private static long adviseWas;

    /** A ceiling for each wait, never a pause: every wait ends the moment its condition holds. */
    private static final long WAIT_MS = 20000;

    /** The journeys' speed, chosen so no square's multiplier caps it. */
    private static final int SPEED = 30;

    private static int nextSensor = 4810;
    private static int nextTrain = 0;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulated();

        adviseWas = Locomotive.FEEDBACK_ADVISORY_MS;

        tap = support.LogTap.messagesInto(logged);

        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        Locomotive.FEEDBACK_ADVISORY_MS = adviseWas;

        if (tap != null) Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);

        if (sandbox != null) sandbox.close();
    }

    /**
     * After the stuck-train advisory the journey still holds its route, and a sensor that answers late completes it.
     * The advisory is a notice, not a give-up: "TrainControl is still waiting for that sensor".
     *
     * MUTATION: in `Locomotive.waitForOccupiedFeedback`, `return this;` straight after `waitedTooLongFor(...)`, so the
     * wait ends at the advisory, and this fails on the route being held.
     */
    @Test(timeOut = 120000)
    public void testAfterTheAdvisoryTheRouteIsHeldAndALateSensorEndsTheJourney() throws Exception
    {
        Journey j = new Journey(null, "SA", "SB", "SC");

        Locomotive.FEEDBACK_ADVISORY_MS = 500;

        try
        {
            j.go().light("SB");

            assertTrue(until(() -> j.reached("SB"), WAIT_MS), "precondition: SB was never recorded");

            String advisory = I18n.f("autolayout.warnLocomotiveWaitingLong", j.train.getName(), j.s88("SC"), 0);

            assertTrue(until(() -> logged.contains(advisory) || !j.thread.isAlive(), WAIT_MS),
                "the advisory for a train that has not reached SC was never said: " + logged);

            assertTrue(j.thread.isAlive() && j.outcome.get() == null, "the journey ended at the advisory, with no "
                + "sensor to say the train had arrived: " + j.outcome.get());

            assertTrue(j.holdsItsRoute(), "after the advisory the route was no longer held for the train, so another "
                + "could be routed onto track it may still be standing on: " + j.heldState());

            assertTrue(j.rail.getActiveLocomotives().containsKey(j.train), "the train is no longer counted as under "
                + "way");

            // THE LATE SENSOR, which must still end the journey as an arrival
            int journeysBefore = j.train.getNumPaths();

            assertEquals(j.light("SC").end(), Boolean.TRUE, "a sensor answering after the advisory did not complete "
                + "the journey");
            assertEquals((int) j.train.getNumPaths(), journeysBefore + 1, "the late arrival was not counted as a "
                + "journey");
            j.assertFreed("SC");
        }
        finally
        {
            Locomotive.FEEDBACK_ADVISORY_MS = adviseWas;

            j.train.setSpeed(0);
        }
    }

    /**
     * Kept by Adam ("A: Keep it"): a destination sensor already lit as the last stretch begins (another train, a dirty
     * contact) stops the train where it is, records it as arrived, and frees the track behind it.
     *
     * MUTATION: in `Journeys.executePathInternal`'s destination step, wait for the sensor to clear before waiting for it
     * (`if (loc.getFeedbackState(current.getS88())) loc.waitForClearFeedback(current.getS88(), 0);`), and this fails.
     */
    @Test(timeOut = 120000)
    public void testADestinationSensorLitAsTheLastStretchBeginsEndsTheJourneyThere() throws Exception
    {
        Journey j = new Journey(null, "EA", "EB", "EC");

        try
        {
            // After the dispatch, whose own check refuses a lit destination (see the door claims below)
            j.go();

            int journeysBefore = j.train.getNumPaths();

            assertEquals(j.light("EC").light("EB").end(), Boolean.TRUE, "a destination sensor lit before the last "
                + "stretch did not end the journey: the train was left running toward a sensor that was already made");
            assertEquals(j.train.getSpeed(), 0, "the train was not stopped where it was");
            assertEquals((int) j.train.getNumPaths(), journeysBefore + 1, "the journey was not counted as an arrival");
            j.assertFreed("EC");
        }
        finally
        {
            j.train.setSpeed(0);
        }
    }

    /**
     * A lit destination sensor refuses a journey sent by hand (Adam: "it shouldn't be possible to start a route if the
     * destination is occupied"): the Send To list says why, and the dispatch leaves the train and the track as they
     * were.
     *
     * MUTATION: in `Layout.isPathClear`, skip the `errorFeedbackNotClear` check for the path's last edge, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testALitDestinationSensorRefusesAJourneySentByHand() throws Exception
    {
        // One edge, so a dispatch the check let through ends at once on the lit sensor rather than waiting on another
        Journey j = new Journey(null, "HA", "HC");

        assertNull(j.rail.explainDestinations(j.train, true).get("HC"), "control: HC is offered while its sensor is "
            + "clear");

        j.light("HC");

        try
        {
            assertNotNull(j.rail.explainDestinations(j.train, true).get("HC"),
                "the Send To list offers a station whose sensor is lit");

            assertFalse(j.rail.journeys().executePathByHand(j.path, j.train, SPEED, Layout.ALWAYS_REVERSE, -1),
                "a journey by hand to a station whose sensor is lit was dispatched");

            assertEquals(j.train.getSpeed(), 0, "the refused train was set moving");
            assertSame(j.rail.getPoint("HA").getCurrentLocomotive(), j.train, "the refused train is no longer where "
                + "it stands");
            j.assertNothingTaken("the refusal");
        }
        finally
        {
            model.setFeedbackState(j.s88("HC"), false);

            j.train.setSpeed(0);
        }
    }

    /**
     * A timetable entry whose destination sensor is lit waits, the train standing and the track free, and goes once the
     * sensor clears.
     *
     * MUTATION: in `Layout.isPathClear`, skip the `errorFeedbackNotClear` check for the path's last edge, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testATimetableWaitsForALitDestinationSensorThenGoes() throws Exception
    {
        aTimetableWaitsForALitDestination(false, "TA", "TB", "TC");
    }

    /**
     * And the same for Return Home's plan, which runs as a timetable one train at a time and retries on its own pace.
     * The entry is built by hand as a sequential timetable rather than planned by `loadReturnToHomeTimetable`, and the
     * sensor is cleared after the first refusal: this run tries three times, two seconds apart, before it gives up.
     *
     * MUTATION: in `Layout.isPathClear`, skip the `errorFeedbackNotClear` check for the path's last edge, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testReturnHomesOneAtATimeRunWaitsForALitDestinationSensorThenGoes() throws Exception
    {
        aTimetableWaitsForALitDestination(true, "RA", "RB", "RC");
    }

    /** One entry from the first point to the last, with the last one's sensor lit until the entry has waited. */
    private void aTimetableWaitsForALitDestination(boolean oneAtATime, String... names) throws Exception
    {
        Journey j = new Journey(null, names);
        String destination = names[names.length - 1];

        int preferredWas = j.train.getPreferredSpeed();
        Thread run = null;

        try
        {
            j.train.setPreferredSpeed(SPEED);
            j.light(destination);

            TimetablePath entry = new TimetablePath(j.train, j.path, 0);

            j.rail.setTimetable(Arrays.asList(entry));
            j.rail.setTimetableSequential(oneAtATime);

            String waiting = I18n.f("autolayout.infoTimetableEntryNotYetExecutable", entry.toString(),
                I18n.f("autolayout.errorFeedbackNotClear", j.s88(destination)));

            run = new Thread(() -> j.rail.executeTimetable(), "timetable-under-test");
            run.setDaemon(true);
            run.start();

            assertTrue(until(() -> logged.contains(waiting) || j.train.getSpeed() > 0, WAIT_MS),
                "the entry neither waited nor ran: " + logged);

            assertEquals(j.train.getSpeed(), 0, "the entry set off toward a station whose sensor is lit");
            j.assertNothingTaken("the waiting entry");

            // CLEARED: the next attempt goes
            int journeysBefore = j.train.getNumPaths();

            model.setFeedbackState(j.s88(destination), false);

            assertTrue(support.Settle.underWay(j.rail, j.train, WAIT_MS), "the entry did not go once the destination "
                + "sensor cleared: " + logged);

            for (int i = 1; i < names.length; i++) j.light(names[i]);

            assertTrue(support.Settle.journeys(j.train, journeysBefore + 1, WAIT_MS), "the entry never arrived");
            assertTrue(support.Settle.idle(j.rail, WAIT_MS), "the timetable never finished");
            j.assertFreed(destination);
        }
        finally
        {
            j.rail.stopLocomotives();

            if (run != null) run.join(WAIT_MS);

            j.train.setPreferredSpeed(preferredWas);
            j.train.setSpeed(0);
        }
    }

    /**
     * A power cut and restore mid-journey neither ends the journey nor gives its track back twice: a lock another route
     * holds through the same throat is still held once the journey has ended, and is free once that route lets go.
     *
     * MUTATION: in `Journeys.executePathInternal`, after the destination's wait, add
     * `if (owner.control.getPowerEpoch() != powerAtDispatch) owner.unlockPath(path, loc);`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAPowerCutMidJourneyEndsItOnceAtItsDestination() throws Exception
    {
        Journey j = new Journey(null, "PA", "PB", "PC");

        // ANOTHER ROUTE'S CLAIM ON A SHARED THROAT: PY -> PZ, held, locks PX -> PY, which the journey's last edge locks
        // too.  Propagated, so the journey is not refused for it; a second release would free it under the other route.
        for (String point : new String[] {"PX", "PY", "PZ"}) j.rail.createPoint(point, false, aSensor());

        Edge throat = j.rail.createEdge("PX", "PY");
        Edge other = j.rail.createEdge("PY", "PZ");

        other.addLockEdge(throat);
        j.path.get(1).addLockEdge(throat);

        other.setOccupied();

        java.lang.reflect.Method power = Reflect.method(MarklinControlStation.class, "setPowerState", boolean.class);

        try
        {
            j.go();

            power.invoke(model, false);
            power.invoke(model, true);

            j.light("PB");

            assertTrue(until(() -> j.reached("PB"), WAIT_MS), "the journey did not go on after a power cut");

            power.invoke(model, false);
            power.invoke(model, true);

            assertEquals(j.light("PC").end(), Boolean.TRUE, "a journey with a power cut on the way did not end as an "
                + "arrival");
            j.assertFreed("PC");

            assertTrue(throat.isLockHeld(null), "the journey released the throat twice, so it reads free while "
                + "another route still holds it");

            other.setUnoccupied();

            assertFalse(throat.isLockHeld(null), "the journey left its own claim on the throat behind");
        }
        finally
        {
            power.invoke(model, true);

            if (other.isLockHeld(null)) other.setUnoccupied();

            j.train.setSpeed(0);
        }
    }

    /**
     * Kept by Adam ("A: Keep it"): an operator's stop on a train autonomy is running gets no reaction at once.  The
     * train stands, its route still held, and the "has not reached" notice comes after the usual wait.
     *
     * MUTATION: in `Journeys.executePathInternal`'s intermediate wait, pass
     * `() -> this.retiredRailway.getAsBoolean() || loc.getSpeed() == 0` as the abandon, so a hand stop ends the wait,
     * and this fails.
     */
    @Test(timeOut = 120000)
    public void testAHandStopLeavesTheTrainStandingOnItsHeldRoute() throws Exception
    {
        Journey j = new Journey(null, "KA", "KB", "KC", "KD");

        Locomotive.FEEDBACK_ADVISORY_MS = 600;

        try
        {
            // Once the journey has set its speed for KB's stretch, so the stop is the last word on it
            j.go().waitsOn("KB");

            // THE OPERATOR'S STOP, through the same call the hand controls make
            j.train.setSpeed(0);

            String advisory = I18n.f("autolayout.warnLocomotiveWaitingLong", j.train.getName(), j.s88("KB"), 0);

            assertTrue(until(() -> logged.contains(advisory) || j.train.getSpeed() > 0 || !j.awaits("KB"), WAIT_MS),
                "nothing happened after a hand stop, not even the notice: " + logged);

            assertEquals(j.train.getSpeed(), 0, "autonomy put its speed back after the operator stopped the train");
            assertTrue(j.awaits("KB") && !j.reached("KB"), "the journey stopped waiting on KB without its sensor");
            assertTrue(logged.contains(advisory), "the notice for a train stopped by hand did not come");
            assertTrue(j.holdsItsRoute(), "a hand stop gave up the train's route: " + j.heldState());

            // And it still ends as a journey once the sensors answer
            assertEquals(j.light("KB").light("KC").light("KD").end(), Boolean.TRUE, "the journey did not end once its "
                + "sensors answered");
            j.assertFreed("KD");
        }
        finally
        {
            Locomotive.FEEDBACK_ADVISORY_MS = adviseWas;

            j.train.setSpeed(0);
        }
    }

    /**
     * The same ruling: a train the operator stops and sets going at a speed of their own keeps that speed until the
     * next sensor, where autonomy puts its own back, and is still stopped at the destination.
     *
     * MUTATION: in `Journeys.executePathInternal`'s intermediate step, drop the speed adjustment
     * (`if (false && loc.getSpeed() != calculatedSpeed ...`), and this fails.
     */
    @Test(timeOut = 120000)
    public void testAHandSpeedLastsUntilTheNextSensorAndTheTrainStillStopsAtItsDestination() throws Exception
    {
        Journey j = new Journey(null, "GA", "GB", "GC", "GD");

        final int byHand = 50;

        try
        {
            j.go().waitsOn("GB");

            assertEquals(j.train.getSpeed(), SPEED, "precondition: the train did not set off at the journey's speed");

            j.train.setSpeed(0);
            j.train.setSpeed(byHand);

            assertEquals(j.train.getSpeed(), byHand, "the operator's speed was overridden before the next sensor");

            // GC's stretch is set before its wait begins, so waiting on GC means GB's answer has been acted on
            j.light("GB").waitsOn("GC");

            assertEquals(j.train.getSpeed(), SPEED, "autonomy did not put its own speed back at the next sensor");

            assertEquals(j.light("GC").light("GD").end(), Boolean.TRUE, "the journey did not end at its destination");
            assertEquals(j.train.getSpeed(), 0, "the train was not stopped at its destination");
            j.assertFreed("GD");
        }
        finally
        {
            j.train.setSpeed(0);
        }
    }

    /**
     * A failure thrown from the progress callback after the head has moved gives the track back: nothing is left
     * locked, the train is not left counted as under way, and it is recorded at FB, the last point it reached, with
     * its destination free (OB-493).
     *
     * MUTATION: in `Journeys.executePath`'s catch, drop `owner.unlockPath(path, loc, mine);`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAFailureInTheProgressCallbackGivesTheTrackBack() throws Exception
    {
        // A locomotive of the test's own, so the callback it carries cannot reach another class
        Journey j = new Journey(new MarklinLocomotive(model, 77, MarklinLocomotive.decoderType.MM2,
            "FR210 failing train"), "FA", "FB", "FC");

        RuntimeException failure = new IllegalStateException("thrown by the progress callback");

        j.train.setCallback(Layout.CB_ROUTE_PROG, l -> { throw failure; });

        try
        {
            assertSame(j.go().light("FB").end(), failure, "precondition: the callback's failure did not end the "
                + "journey");

            assertEquals(j.train.getSpeed(), 0, "the failed journey left the train running");
            j.assertNothingTaken("the failed journey");

            j.assertStandsOnlyAt("FB", "the failed journey");
        }
        finally
        {
            j.train.setSpeed(0);
        }
    }

    /**
     * A failure before the train reaches its first sensor leaves it recorded at its start, its tail side kept, and its
     * destination free (OB-493).
     *
     * MUTATION: in `Journeys.executePath`'s catch, drop the `reached.setLocomotive(loc)` block, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAFailureBeforeTheFirstSensorLeavesTheTrainAtItsStart() throws Exception
    {
        Journey j = new Journey(new MarklinLocomotive(model, 78, MarklinLocomotive.decoderType.MM2,
            "OB493 failing train"), "GA", "GB", "GC");

        j.rail.getPoint("GA").setArrivedFrom("W");

        j.failsAtTheStart();

        j.assertNothingTaken("the failed journey");
        j.assertStandsOnlyAt("GA", "the failed journey");

        assertEquals(j.rail.getPoint("GA").getArrivedFrom(), "W", "the failed journey lost the start's tail side");
    }

    /**
     * A failure at an intermediate point records there the side the train came in by and the road it drove, as the
     * running walk had them, so its body still claims the track behind it (OB-493).
     *
     * MUTATION: in `Journeys.executePath`'s catch, take the tail from `reached.getArrivedFrom()` and
     * `reached.getArrivedAlong()` instead of `standingTrains.tailAt`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAFailureAtAnIntermediatePointKeepsTheTrackBehindItClaimed() throws Exception
    {
        MarklinLocomotive train = new MarklinLocomotive(model, 81, MarklinLocomotive.decoderType.MM2, "OB493 tail");

        Journey j = new Journey(train, "WA", "WB", "WC", "WD");

        for (Edge e : j.path)
        {
            e.setLength(100);
            e.setEntrySide("W");
        }

        train.setTrainLength(150);

        AtomicReference<List<Edge>> whileRunning = new AtomicReference<>();
        RuntimeException failure = new IllegalStateException("thrown by the progress callback");

        // At WC, with the track its body covers while running read just before the failure
        train.setCallback(Layout.CB_ROUTE_PROG, l ->
        {
            if (!j.reached("WC")) return;

            whileRunning.set(j.coveredByTheTrain());
            throw failure;
        });

        try
        {
            j.go().light("WB").waitsOn("WC");
            assertSame(j.light("WC").end(), failure, "precondition: the callback's failure did not end the journey");

            j.assertStandsOnlyAt("WC", "the failed journey");

            assertEquals(j.rail.getPoint("WC").getArrivedFrom(), "W", "the train recorded at WC has no tail side");
            assertEquals(j.rail.getPoint("WC").getArrivedAlong(), j.path.subList(0, 2), "the train recorded at WC "
                + "has not the road it drove");

            assertFalse(whileRunning.get().isEmpty(), "precondition: the running train covered no track");
            assertTrue(j.coveredByTheTrain().containsAll(whileRunning.get()), "the track under the stopped train is no "
                + "longer claimed: while running " + whileRunning.get() + ", after the failure "
                + j.coveredByTheTrain());
        }
        finally
        {
            j.train.setSpeed(0);
        }
    }

    /**
     * A failure just after the train turned at an intermediate point stands it on the copy of that square it now faces
     * on from, and tells the window of the turn, as a turn at a destination does (OB-493, MT-368).
     *
     * MUTATION: in `Journeys.executePath`'s catch, drop the `standOnTheCopyItFacesAfterTheTurn(reached, loc)` block, and
     * this fails.
     */
    @Test(timeOut = 120000)
    public void testAFailureJustAfterATurnPartWayStandsTheTrainOnTheCopyItFaces() throws Exception
    {
        MarklinLocomotive train = new MarklinLocomotive(model, 83, MarklinLocomotive.decoderType.MM2, "OB493 turn");

        Journey j = new Journey(train, "TA", "TB", "TC").turningAtTB();

        j.failsAt("TB");

        j.assertStandsOnlyAt("TB2", "the failed journey that turned at TB");

        assertEquals(j.rail.journeys().turnedOnArrivalAt(train.getName()), "TB2", "the window was not told of the turn");
    }

    /**
     * A train that turned part way and drove on, failing at a later point, stands on the copy of that square it arrived
     * on, and the window is told of no turn: only a turn at the point it reached moves it (OB-493).
     *
     * MUTATION: in `Journeys.executePath`'s catch, count a turn anywhere on the journey (`mine.milestonesAtTurn > 0`), and
     * this fails.
     */
    @Test(timeOut = 120000)
    public void testAFailureAfterATurnFurtherBackLeavesTheTrainOnTheCopyItArrivedOn() throws Exception
    {
        MarklinLocomotive train = new MarklinLocomotive(model, 86, MarklinLocomotive.decoderType.MM2,
            "OB493 turn back");

        Journey j = new Journey(train, "UA", "UB", "UC", "UD");

        // UB turns trains; UC2 is the other copy of UC's square, the one a turn at UC would stand the train on
        j.rail.getPoint("UB").setReversing(true);

        Point uc = j.rail.getPoint("UC");

        uc.setBlock("UC square");
        uc.setCopyFacing("E");

        j.rail.createPoint("UC2", true, uc.getS88()).setBlock("UC square");
        j.rail.getPoint("UC2").setCopyFacing("W");

        j.path.get(1).setEntrySide("W");

        RuntimeException failure = new IllegalStateException("thrown by the progress callback");

        train.setCallback(Layout.CB_ROUTE_PROG, l ->
        {
            if (j.reached("UC")) throw failure;
        });

        try
        {
            j.go().light("UB").waitsOn("UC");
            assertSame(j.light("UC").end(), failure, "precondition: the callback's failure did not end the journey");

            j.assertStandsOnlyAt("UC", "the failed journey that turned at UB");

            assertNull(j.rail.journeys().turnedOnArrivalAt(train.getName()), "the window was told of a turn at the point reached");
        }
        finally
        {
            train.setSpeed(0);
        }
    }

    /**
     * A failure never takes the point the train last reached from another train that holds it now (OB-493).
     *
     * MUTATION: in `Journeys.executePath`'s catch, place the train whenever `reached != null`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAFailureLeavesAnotherTrainOnThePointItReached() throws Exception
    {
        Journey j = new Journey(new MarklinLocomotive(model, 84, MarklinLocomotive.decoderType.MM2,
            "OB493 failing train 2"), "KA", "KB", "KC");

        Locomotive other = new MarklinLocomotive(model, 85, MarklinLocomotive.decoderType.MM2, "OB493 other train");

        // Non-atomic, where the unlock leaves a point another train has taken to that train
        j.rail.setAtomicRoutes(false);

        RuntimeException failure = new IllegalStateException("thrown by the progress callback");

        j.train.setCallback(Layout.CB_ROUTE_PROG, l ->
        {
            j.rail.getPoint("KB").setLocomotive(other);
            throw failure;
        });

        try
        {
            assertSame(j.go().light("KB").end(), failure, "precondition: the callback's failure did not end the "
                + "journey");

            assertSame(j.rail.getPoint("KB").getCurrentLocomotive(), other, "the failed journey took KB from the "
                + "train that holds it");
        }
        finally
        {
            j.train.setSpeed(0);
        }
    }

    /**
     * The train a failure left at its start, tail side and all, is saved and read back the same (OB-493).
     *
     * MUTATION: in `Journeys.executePath`'s catch, drop `reached.setArrivedFrom(tail.getKey())`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheStartAFailureLeftTheTrainAtRoundTrips() throws Exception
    {
        Journey j = new Journey(null, "XA", "XB", "XC");

        j.rail.getPoint("XA").setArrivedFrom("W");

        j.failsAtTheStart();

        assertNull(j.readBack("XA", "W").getPoint("XC").getCurrentLocomotive(), "XC holds a train after the reload");
    }

    /**
     * The train a failure left at an intermediate point is saved and read back there, its side and road with it
     * (OB-493).
     *
     * MUTATION: in `Journeys.executePath`'s catch, drop the `reached.setLocomotive(loc)` block, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheIntermediatePointAFailureLeftTheTrainAtRoundTrips() throws Exception
    {
        Journey j = new Journey(null, "YA", "YB", "YC");

        j.path.get(0).setEntrySide("W");

        j.failsAt("YB");

        assertEquals(StandingTrains.namesOfRoad(j.readBack("YB", "W").getPoint("YB").getArrivedAlong()),
            StandingTrains.namesOfRoad(j.path.subList(0, 1)), "the road did not survive the reload");
    }

    /**
     * Force End Autonomy while the train stands for its turn part way: it is not moving, so it stays at the turn, on
     * the copy it now faces, and the run gives its route back.
     * Adam: "if train was stationary, then no action is needed".
     *
     * MUTATION: in `Journeys.executePathInternal`, drop `if (stopsAtDispatch >= owner.stopsArrived) setOffAt = -1;`, and
     * the train is recorded at TC.
     */
    @Test(timeOut = 120000)
    public void testAForcedEndWhileATrainStandsForItsTurnLeavesItAtTheTurn() throws Exception
    {
        Journey j = aTurnAtTB(91, 4);

        try
        {
            j.go().light("TB");

            assertTrue(until(() -> j.reached("TB") && j.train.getSpeed() == 0, WAIT_MS), "precondition: the train "
                + "never stood at TB for its turn");

            assertEquals(forceEnd(j), Boolean.TRUE, "the forced end did not end the journey as asked");
            j.assertNothingTaken("the forced end");
            j.assertStandsOnlyAt("TB2", "a forced end while the train stood for its turn at TB");
        }
        finally
        {
            power(true);
        }
    }

    /**
     * Force End Autonomy as a train runs toward its turn part way: it was moving, so it arrives at its destination,
     * even though it stops to turn after the forced end.
     *
     * MUTATION: in `Journeys.executePathInternal`, drop `if (stopsAtDispatch >= owner.stopsArrived)` before `setOffAt =
     * -1`, and the train is left at TB2.
     */
    @Test(timeOut = 120000)
    public void testAForcedEndBeforeATurnPartWayStillTakesTheTrainToItsDestination() throws Exception
    {
        Journey j = aTurnAtTB(92, 1);

        try
        {
            assertEquals(forceEnd(j.go()), Boolean.TRUE, "the forced end did not end the journey as an arrival");
            j.assertFreed("TC");
        }
        finally
        {
            power(true);
        }
    }

    /**
     * Force End Autonomy once a train has turned part way and driven on: it is moving again, so it arrives at its
     * destination.
     *
     * MUTATION: in `Journeys.executePathInternal`, drop `setOffAt = owner.control.getPowerEpoch();` after the turn's
     * resume, and the train is left at TB2.
     */
    @Test(timeOut = 120000)
    public void testAForcedEndAfterATurnPartWayTakesTheTrainToItsDestination() throws Exception
    {
        Journey j = aTurnAtTB(93, 1);

        try
        {
            j.go().light("TB").waitsOn("TC");

            assertEquals(forceEnd(j), Boolean.TRUE, "the forced end did not end the journey as an arrival");
            j.assertFreed("TC");
        }
        finally
        {
            power(true);
        }
    }

    /**
     * Force End Autonomy while a timetable entry's train is still in its departure functions: the train stays at its
     * start, and the entry no longer reads as run, so a resumed timetable runs it.
     *
     * MUTATION: in `Journeys.executePath`'s catch, drop `if (ttp != null && e instanceof JourneyNeverSetOff)
     * ttp.setExecutionTime(0);`, and the entry still reads as run.
     */
    @Test(timeOut = 120000)
    public void testAForcedEndBeforeATimetableEntrySetOffLetsItRunAgain() throws Exception
    {
        Journey j = aJourney(null, 94, "XA", "XB", "XC");

        j.rail.setTimetable(Arrays.asList(j.entry));

        try
        {
            j.sendHeldAtDeparture(3000);

            assertEquals(forceEnd(j), Boolean.TRUE, "the forced end did not end the journey as asked");
            j.assertNothingTaken("the forced end");
            j.assertStandsOnlyAt("XA", "a forced end before the train set off");

            assertFalse(j.entry.isExecuted(), "the entry whose train never set off still reads as run, so a resumed "
                + "timetable skips it");
        }
        finally
        {
            power(true);
        }
    }

    /**
     * Force End Autonomy in a timetable whose entries overlap, while the first entry's train is still in its departure
     * functions and the second's is under way: the first entry no longer reads as run, Start Timetable is not refused,
     * and the resumed run takes the first and third trains but not the second, whose entry has already run (FR-335).
     *
     * MUTATION: in `TimetableRun.executeTimetableInternal`, drop `if (!sends[i]) continue;`, and the resume sends FR330 97
     * again.
     */
    @Test(timeOut = 120000)
    public void testAForcedEndInAnOverlappingTimetableResumesWithTheEntriesNotRun() throws Exception
    {
        aForcedEndInAnOverlappingTimetable(96, false);
    }

    /**
     * And when the entry held in its departure functions comes after one already run: it no longer reads as run, and
     * the resume sends it alone (FR-335).
     *
     * MUTATION: in `Journeys.executePath`'s catch, add `&& owner.timetable.indexOf(ttp) == 0` to the never-set-off clear's
     * condition, and FR330 117's entry still reads as run.
     */
    @Test(timeOut = 120000)
    public void testAForcedEndWithALaterEntryHeldAtDepartureResumesWithIt() throws Exception
    {
        aForcedEndInAnOverlappingTimetable(116, true);
    }

    /** Force End over [x held, y under way, z], or [x run, y held, z under way] when `heldSecond`, then a resume. */
    private static void aForcedEndInAnOverlappingTimetable(int address, boolean heldSecond) throws Exception
    {
        Journey x = aJourney(null, address, "XXA", "XXB", "XXC");
        Journey y = aJourney(x.rail, address + 1, "YYA", "YYB", "YYC");
        Journey z = aJourney(x.rail, address + 2, "ZZA", "ZZB", "ZZC");
        Journey held = heldSecond ? y : x;
        Journey underWay = heldSecond ? z : y;

        if (heldSecond) x.ranItsEntry();
        x.rail.setTimetable(Arrays.asList(x.entry, y.entry, z.entry));

        try
        {
            held.sendHeldAtDeparture(4000);
            underWay.send(underWay.entry);

            assertTrue(until(() -> underWay.train.getSpeed() > 0, WAIT_MS), "precondition: the train under way never "
                + "set off");

            assertEquals(forceEnd(held), Boolean.TRUE, "the forced end did not end the held journey as asked");
            assertEquals(underWay.end(), Boolean.TRUE, "the forced end did not end the journey under way as an "
                + "arrival");
            held.assertStandsOnlyAt(heldSecond ? "YYA" : "XXA", "a forced end before the held train set off");
            underWay.assertFreed(heldSecond ? "ZZC" : "YYC");

            assertFalse(held.entry.isExecuted(), "the entry whose train never set off still reads as run, so a resume "
                + "skips it");

            TimetablePath refused = x.rail.timetable().aTrainNotAtItsStart();

            assertNull(refused, "Start Timetable is refused over " + (refused == null ? null : refused.getLoc()
                .getName()) + ", whose entry has already run");

            // RESUMED
            power(true);
            held.train.setCallback(Layout.CB_ROUTE_START, l -> { });

            CompletableFuture<Boolean> run = resume(x.rail);

            held.arrives();
            if (!heldSecond) z.arrives();

            assertEquals(run.get(WAIT_MS, TimeUnit.MILLISECONDS), Boolean.TRUE, "the resumed run did not finish");
            underWay.assertNeverSentAgain();
            if (heldSecond) x.assertNeverSentAgain();
        }
        finally
        {
            x.rail.stopLocomotives();
            power(true);
        }
    }

    /**
     * A resumed timetable whose last two entries have already run, as a Force End inside a resume can leave it, ends
     * once the entry before them arrives, and not before: the last entry the run sends ends the run (FR-335).
     *
     * MUTATION: in `TimetableRun.executeTimetableInternal`, `while (!sends[last]) last--;` to `if (!sends[last]) last--;`,
     * and the run never ends.
     */
    @Test(timeOut = 120000)
    public void testAResumeWhoseLastEntriesHaveRunEndsWhenTheOneBeforeThemArrives() throws Exception
    {
        Journey x = aJourney(null, 100, "VVA", "VVB", "VVC");
        Journey y = aJourney(x.rail, 101, "WWA", "WWB", "WWC").ranItsEntry();
        Journey z = aJourney(x.rail, 102, "UUA", "UUB", "UUC").ranItsEntry();

        x.rail.setTimetable(Arrays.asList(x.entry, y.entry, z.entry));

        CompletableFuture<Boolean> run = resume(x.rail);

        try
        {
            assertTrue(support.Settle.underWay(x.rail, x.train, WAIT_MS), "the resume never sent " + x.train.getName());
            assertFalse(run.isDone(), "the run ended before its only entry to run had arrived");

            x.arrives();

            assertEquals(run.get(WAIT_MS, TimeUnit.MILLISECONDS), Boolean.TRUE, "the resumed run did not finish");
            y.assertNeverSentAgain();
            z.assertNeverSentAgain();
        }
        finally
        {
            x.rail.stopLocomotives();
        }
    }

    /**
     * A one-at-a-time timetable resumed after its first entry ran runs the other two in turn, the third waiting for the
     * second to arrive, as before FR-335.
     *
     * MUTATION: in `TimetableRun.executeTimetableInternal`, `&& owner.activeLocomotives.containsKey(previous.getLoc())` to
     * `&& false`, and the third train sets off before the second arrives.
     */
    @Test(timeOut = 120000)
    public void testAOneAtATimeResumeRunsTheRestInTurn() throws Exception
    {
        aOneAtATimeResume(106, 0);
    }

    /**
     * And when the entry already run lies between the two to run, the third waits for the first to arrive, not for the
     * one skipped (FR-335).
     *
     * MUTATION: in `TimetableRun.executeTimetableInternal`, `containsKey(previous.getLoc())` to
     * `containsKey(owner.timetable.get(i - 1).getLoc())`, and the third train sets off before the first arrives.
     */
    @Test(timeOut = 120000)
    public void testAOneAtATimeResumeSkipsAnEntryRunBetweenTheOthers() throws Exception
    {
        aOneAtATimeResume(109, 1);
    }

    /** Three entries run one at a time on one railway, entry `ran` already run: a resume runs the other two in turn. */
    private void aOneAtATimeResume(int address, int ran) throws Exception
    {
        Journey a = aJourney(null, address, "SA", "SB", "SC");
        List<Journey> all = new ArrayList<>(Arrays.asList(a, aJourney(a.rail, address + 1, "TA", "TB", "TC"),
            aJourney(a.rail, address + 2, "UA", "UB", "UC")));

        a.rail.setTimetable(Arrays.asList(all.get(0).entry, all.get(1).entry, all.get(2).entry));
        a.rail.setTimetableSequential(true);

        Journey skipped = all.remove(ran).ranItsEntry();
        Journey first = all.get(0);
        Journey second = all.get(1);

        CompletableFuture<Boolean> run = resume(a.rail);

        try
        {
            assertTrue(support.Settle.underWay(a.rail, first.train, WAIT_MS), "the resume never sent "
                + first.train.getName());

            // A bound, not a pace: with no delay set the run asks again every COMPLETION_POLL
            assertFalse(until(() -> a.rail.getActiveLocomotives().containsKey(second.train), 1000),
                second.train.getName() + " set off before " + first.train.getName() + " arrived");

            first.arrives();
            second.arrives();

            assertEquals(run.get(WAIT_MS, TimeUnit.MILLISECONDS), Boolean.TRUE, "the resumed run did not finish");
            skipped.assertNeverSentAgain();
        }
        finally
        {
            a.rail.stopLocomotives();
        }
    }

    /**
     * Start Timetable on a resume is refused over the first entry the run would send whose train is not at its start,
     * not over an entry already run; once every entry has run, the run starts afresh and all are judged (FR-335).
     *
     * MUTATION: in `TimetableRun.entriesTheRunSends`, `fresh || !owner.timetable.get(i).isExecuted()` to `true`, and it is
     * refused over FR330 113.
     */
    @Test(timeOut = 120000)
    public void testStartIsRefusedOverTheEntryTheResumeWouldSend() throws Exception
    {
        Journey x = aJourney(null, 112, "XXA", "XXB", "XXC");
        Journey y = aJourney(x.rail, 113, "YYA", "YYB", "YYC").ranItsEntry();
        Journey z = aJourney(x.rail, 114, "ZZA", "ZZB", "ZZC");

        x.rail.setTimetable(Arrays.asList(x.entry, y.entry, z.entry));
        z.atItsEnd();

        assertSame(x.rail.timetable().aTrainNotAtItsStart(), z.entry, "Start Timetable is not refused over the third train, the "
            + "first the resume sends away from its start");

        x.entry.setExecutionTime(System.currentTimeMillis());
        z.entry.setExecutionTime(System.currentTimeMillis());

        assertSame(x.rail.timetable().aTrainNotAtItsStart(), y.entry, "with every entry run, Start Timetable is not refused over "
            + "the second train, away from its start");
    }

    /**
     * Start Timetable is not refused over a train the run never sets off: the run stops at an entry through a station
     * trips must stop at, so neither that entry's train nor a later one's need stand at its start (D429).
     *
     * MUTATION: in `TimetableRun.entriesTheRunSends`, drop `if (sends[i] && whyEntryCannotRun(owner.timetable.get(i)) !=
     * null) break;`, and it is refused over FR330 128.
     */
    @Test(timeOut = 120000)
    public void testStartIsNotRefusedOverATrainBeyondWhereTheRunStops() throws Exception
    {
        Journey x = aJourney(null, 126, "XXA", "XXB", "XXC");
        Journey y = aJourney(x.rail, 127, "YYA", "YYB", "YYC").atItsEnd();
        Journey z = aJourney(x.rail, 128, "ZZA", "ZZB", "ZZC").atItsEnd();

        x.rail.setTimetable(Arrays.asList(x.entry, y.entry, z.entry));
        x.rail.getPoint("YYB").setStopOnly(true);

        TimetablePath refused = x.rail.timetable().aTrainNotAtItsStart();

        assertNull(refused, "Start Timetable is refused over " + (refused == null ? null : refused.getLoc().getName())
            + ", which the run never sets off: it stops at the entry through a stop-only station");
    }

    /** Runs the railway's timetable, as Start Timetable does, with no delays between its tries. */
    private static CompletableFuture<Boolean> resume(Layout rail) throws Exception
    {
        rail.setMinDelay(0);
        rail.setMaxDelay(0);

        return CompletableFuture.supplyAsync(rail::executeTimetable);
    }

    /**
     * A timetable built through the API that lists its two entries twice, out, home, out and home again, runs all four
     * legs: the entries a run sends are decided as it starts, not by stamps made while it runs (FR-335).
     *
     * MUTATION: in `TimetableRun.executeTimetableInternal`, `if (!sends[i]) continue;` to `if (ttp.isExecuted()) continue;`,
     * and the third leg is never sent.
     */
    @Test(timeOut = 120000)
    public void testATimetableThatListsItsEntriesTwiceRunsEveryLeg() throws Exception
    {
        Journey a = aJourney(null, 124, "RRA", "RRB", "RRC");
        a.rail.createPoint("RRD", false, aSensor());
        List<Edge> back = Arrays.asList(a.rail.createEdge("RRC", "RRD"), a.rail.createEdge("RRD", "RRA"));
        TimetablePath home = new TimetablePath(a.train, back, 0);
        long stuckWas = Layout.TIMETABLE_STUCK_MS;

        // A leg sent twice gives up after this, well inside the claim's time
        Layout.TIMETABLE_STUCK_MS = 6000;
        a.rail.setTimetable(Arrays.asList(a.entry, home, a.entry, home));

        CompletableFuture<Boolean> run = resume(a.rail);

        try
        {
            drives(a.rail, a.train, a.path, "leg 1");
            drives(a.rail, a.train, back, "leg 2");
            drives(a.rail, a.train, a.path, "leg 3");
            drives(a.rail, a.train, back, "leg 4");

            assertEquals(run.get(WAIT_MS, TimeUnit.MILLISECONDS), Boolean.TRUE, "the run did not finish");
        }
        finally
        {
            Layout.TIMETABLE_STUCK_MS = stuckWas;
            a.rail.stopLocomotives();
        }
    }

    /** Once a timetable sends `train` along `path`, makes its sensors, and once it has arrived clears them again. */
    private static void drives(Layout rail, Locomotive train, List<Edge> path, String leg)
    {
        assertTrue(support.Settle.underWay(rail, train, WAIT_MS), leg + " was never sent");

        for (Edge e : path) model.setFeedbackState(e.getEnd().getS88(), true);

        assertTrue(until(() -> !rail.getActiveLocomotives().containsKey(train), WAIT_MS), leg + " never arrived");

        for (Edge e : path) model.setFeedbackState(e.getEnd().getS88(), false);
    }

    /**
     * Unload before a timetable entry's train set off: the entry keeps its stamp, as before Force End Autonomy.
     * Adam: "Keep it unchanged compared to what it was before".
     *
     * MUTATION: in `Journeys.executePath`'s catch, `e instanceof JourneyNeverSetOff` becomes `e instanceof JourneyEnded`,
     * and the entry no longer reads as run.
     */
    @Test(timeOut = 120000)
    public void testUnloadBeforeATimetableEntrySetOffKeepsItsStamp() throws Exception
    {
        Journey j = aJourney(null, 99, "UUA", "UUB", "UUC");

        j.rail.setTimetable(Arrays.asList(j.entry));
        j.sendHeldAtDeparture(3000);

        j.rail.stopEveryTrainWhereItIs();
        j.rail.runs().endTheStoppedJourneys();

        assertEquals(j.end(), Boolean.TRUE, "Unload did not end the journey");
        j.assertNothingTaken("Unload");
        j.assertStandsOnlyAt("UUA", "Unload before the train set off");

        assertTrue(j.entry.isExecuted(), "Unload cleared the entry's stamp, which it kept before");
    }

    /**
     * Simulate: a train given its speed with the power off, then Force End Autonomy, then the power back on before its
     * simulated travel time is up.  The forced end stopped it first, so it never moved and stays at its start.
     *
     * MUTATION: in `RunControl.awaitTheSensor`, compare `setOffAt` with `owner.control.getPowerEpoch()` instead of
     * `owner.epochAtEnd`, and the train is recorded at EC.
     */
    @Test(timeOut = 120000)
    public void testAForcedEndJudgesASimulatedTrainByThePowerWhenTheRunEnded() throws Exception
    {
        Journey j = new Journey(new MarklinLocomotive(model, 95, MarklinLocomotive.decoderType.MM2, "FR330 simulated"),
            "EA", "EB", "EC");

        j.rail.setSimulate(true);
        j.rail.setMaxDelay(4);
        j.rail.setMinDelay(4);

        // Its speed goes into a dead track
        j.train.setCallback(Layout.CB_ROUTE_START, l -> power(false));

        try
        {
            j.go().rail.runs().endTheRunNow();

            assertEquals(j.train.getSpeed(), 0, "precondition: the forced end did not stop the train");

            power(true);

            assertEquals(j.end(), Boolean.TRUE, "the forced end did not end the journey as asked");
            j.assertNothingTaken("the forced end");
            j.assertStandsOnlyAt("EA", "a forced end before the train moved");
        }
        finally
        {
            power(true);
        }
    }

    /** A journey along `names` for a new train `address`, on `rail`, or on a railway of its own when null. */
    private static Journey aJourney(Layout rail, int address, String... names) throws Exception
    {
        Locomotive train = new MarklinLocomotive(model, address, MarklinLocomotive.decoderType.MM2, "FR330 " + address);

        // The speed a timetable sends it at
        train.setPreferredSpeed(SPEED);

        return rail == null ? new Journey(train, names) : new Journey(rail, train, names);
    }

    /** A journey TA, TB, TC turning at TB, with `turnSeconds` to turn, for train `address`. */
    private static Journey aTurnAtTB(int address, int turnSeconds) throws Exception
    {
        Journey j = aJourney(null, address, "TA", "TB", "TC").turningAtTB();

        j.rail.setMaxDelay(turnSeconds);
        j.rail.setMinDelay(turnSeconds);

        return j;
    }

    /** The track power turned off or on as the station's echo turns it, so its epoch moves as on a real railway. */
    private static void power(boolean on)
    {
        try
        {
            Reflect.method(MarklinControlStation.class, "setPowerState", boolean.class).invoke(model, on);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** The power off, then Force End Autonomy's `endTheRunNow`; returns the journey's outcome once it has ended. */
    private static Object forceEnd(Journey j) throws InterruptedException
    {
        power(false);
        j.rail.runs().endTheRunNow();

        return j.end();
    }

    /** A new sensor, clear. */
    private static String aSensor()
    {
        MarklinFeedback sensor = model.newFeedback(nextSensor++, null);

        model.setFeedbackState(sensor.getName(), false);

        return sensor.getName();
    }

    /**
     * A train on a railway of its own, made current: one line through the points named, a clear sensor each, its two
     * ends stations, the train standing still on the first.  `go` sends it along the whole line, as a door does.
     */
    private static final class Journey
    {
        final Layout rail;
        final List<Edge> path = new ArrayList<>();
        final Locomotive train;
        /** The journey as a timetable entry, not yet run. */
        final TimetablePath entry;
        final AtomicReference<Object> outcome = new AtomicReference<>();
        Thread thread;

        /** @param train the train, or null for a locomotive of the database, a different one for each claim */
        Journey(Locomotive train, String... names) throws Exception
        {
            this(new Layout(model), train, names);
        }

        /** On railway `rail`, which other journeys may share. */
        Journey(Layout rail, Locomotive train, String... names) throws Exception
        {
            this.rail = rail;
            // The test reports the sensors itself, which a simulation would otherwise do (FR-267)
            rail.setSimulate(false);

            for (int i = 0; i < names.length; i++)
            {
                rail.createPoint(names[i], i == 0 || i == names.length - 1, aSensor());
            }

            for (int i = 0; i + 1 < names.length; i++) path.add(rail.createEdge(names[i], names[i + 1]));

            rail.runs().makeCurrent();

            this.train = train != null ? train : model.getLocByName(model.getLocList().get(nextTrain++));

            this.train.setSpeed(0);

            rail.getPoint(names[0]).setLocomotive(this.train);
            entry = new TimetablePath(this.train, path, 0);
        }

        /** Sends the train, as `send` does, and returns once it moves. */
        Journey go()
        {
            send(null);

            assertTrue(until(() -> train.getSpeed() > 0, WAIT_MS), "precondition: the train never set off");

            return this;
        }

        /** Sends the train on its own thread, for timetable entry `ttp` or null; `outcome` gets what it gives. */
        void send(TimetablePath ttp)
        {
            thread = new Thread(() ->
            {
                try
                {
                    outcome.set(rail.executePath(path, train, SPEED, ttp));
                }
                catch (RuntimeException e)
                {
                    outcome.set(e);
                }
            }, "journey-" + train.getName());

            thread.setDaemon(true);
            thread.start();
        }

        /** Sends the train for its `entry` with its departure functions lasting `ms`; returns once they have begun. */
        void sendHeldAtDeparture(long ms) throws InterruptedException
        {
            java.util.concurrent.CountDownLatch departing = new java.util.concurrent.CountDownLatch(1);

            train.setCallback(Layout.CB_ROUTE_START, l ->
            {
                departing.countDown();
                l.delay(ms);
            });
            send(entry);

            assertTrue(departing.await(WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS), "precondition: the "
                + "journey never began its departure");
        }

        /** TB turns trains; TB2 is the other copy of its square, facing on from the side the train comes in by. */
        Journey turningAtTB() throws Exception
        {
            Point tb = rail.getPoint("TB");

            tb.setReversing(true);
            tb.setBlock("TB square");
            tb.setCopyFacing("E");

            rail.createPoint("TB2", true, tb.getS88()).setBlock("TB square");
            rail.getPoint("TB2").setCopyFacing("W");

            path.get(0).setEntrySide("W");

            return this;
        }

        /** Its entry stamped as run, the train recorded at the end of its line. */
        Journey ranItsEntry()
        {
            entry.setExecutionTime(System.currentTimeMillis());

            return atItsEnd();
        }

        /** The train recorded at the end of its line, as after its journey. */
        Journey atItsEnd()
        {
            path.get(0).getStart().setLocomotive(null);
            path.get(path.size() - 1).getEnd().setLocomotive(train);

            return this;
        }

        /** Once a timetable sends the train, makes every sensor on its way, and returns once it has arrived. */
        void arrives()
        {
            assertTrue(support.Settle.underWay(rail, train, WAIT_MS), "the resume never sent " + train.getName());

            for (Edge e : path) model.setFeedbackState(e.getEnd().getS88(), true);

            assertTrue(until(() -> !rail.getActiveLocomotives().containsKey(train), WAIT_MS), train.getName()
                + " never arrived");
            assertFreed(path.get(path.size() - 1).getEnd().getName());
        }

        /** A timetable never sent the train again for its entry, already run, and it stands where that left it. */
        void assertNeverSentAgain()
        {
            assertFalse(logged.contains(I18n.f("autolayout.infoStartingTimetableRoute", entry.toString())),
                "the resume sent " + train.getName() + " again, for an entry already run");
            assertSame(path.get(path.size() - 1).getEnd().getCurrentLocomotive(), train, train.getName()
                + " no longer stands at the end of its line");
        }

        /** Waits for the journey's thread to end, and gives its outcome. */
        Object end() throws InterruptedException
        {
            thread.join(WAIT_MS);

            return outcome.get();
        }

        String s88(String point)
        {
            return rail.getPoint(point).getS88();
        }

        /** Makes a point's sensor, as the train would. */
        Journey light(String point)
        {
            model.setFeedbackState(s88(point), true);

            return this;
        }

        /** Whether the journey is waiting on this point's sensor now. */
        boolean awaits(String point)
        {
            try
            {
                java.util.Map<?, ?> pending =
                    (java.util.Map<?, ?>) Reflect.get(Layout.class, rail, "locomotivePendingS88");

                return s88(point).equals(pending.get(train));
            }
            catch (Exception e)
            {
                throw new AssertionError("cannot read which sensor the journey waits on", e);
            }
        }

        /** Returns once the journey is waiting on this point's sensor. */
        Journey waitsOn(String point)
        {
            assertTrue(until(() -> awaits(point), WAIT_MS), "the journey never began waiting on " + point);

            return this;
        }

        boolean reached(String point)
        {
            List<Point> reached = rail.getReachedMilestones(train);

            return reached != null && reached.contains(rail.getPoint(point));
        }

        /** Whether every edge of the path is locked and every point past its start is held for the train. */
        boolean holdsItsRoute()
        {
            for (Edge e : path)
            {
                if (!e.isLockHeld(null) || e.getEnd().getCurrentLocomotive() != train) return false;
            }

            return true;
        }

        String heldState()
        {
            StringBuilder out = new StringBuilder();

            for (Edge e : path)
            {
                out.append(e.getName()).append(e.isLockHeld(null) ? " locked, " : " free, ")
                    .append(e.getEnd().getName()).append(" holds ").append(e.getEnd().getCurrentLocomotive())
                    .append("; ");
            }

            return out.toString();
        }

        /** The train is not under way and no edge of its path is locked; `who` names what should have left it so. */
        void assertNothingTaken(String who)
        {
            assertFalse(rail.getActiveLocomotives().containsKey(train), who + " left the train counted as under way");

            for (Edge e : path) assertFalse(e.isLockHeld(null), who + " left " + e.getName() + " locked");
        }

        /**
         * Sends the train with its progress callback failing, lights `point`, and returns once the failure has ended
         * the journey.  The callback is taken off again: the train may be a database locomotive the next claim drives.
         */
        void failsAt(String point) throws InterruptedException
        {
            RuntimeException failure = new IllegalStateException("thrown by the progress callback");

            train.setCallback(Layout.CB_ROUTE_PROG, l -> { throw failure; });

            try
            {
                assertSame(go().light(point).end(), failure, "precondition: the callback's failure did not end the "
                    + "journey");
            }
            finally
            {
                train.setSpeed(0);
                train.setCallback(Layout.CB_ROUTE_PROG, l -> { });
            }
        }

        /** Runs the journey with its start callback failing, and returns once that has ended it; as failsAt. */
        void failsAtTheStart()
        {
            RuntimeException failure = new IllegalStateException("thrown as the journey starts");

            train.setCallback(Layout.CB_ROUTE_START, l -> { throw failure; });

            try
            {
                rail.executePath(path, train, SPEED, null);
                fail("precondition: the start callback's failure did not end the journey");
            }
            catch (IllegalStateException e)
            {
                assertSame(e, failure, "precondition: the journey ended on another failure");
            }
            finally
            {
                train.setCallback(Layout.CB_ROUTE_START, l -> { });
            }
        }

        /** The railway saved and read back: valid, saved again the same, the train at `point` come in by `side`. */
        Layout readBack(String point, String side) throws Exception
        {
            // A railway saves only with a default speed in range
            rail.setDefaultLocSpeed(SPEED);

            String saved = rail.toJSON();
            Layout loaded = Layout.fromJSON(saved, model);

            assertTrue(loaded.isValid(), "the saved railway reads back invalid: " + loaded.getInvalidReason());

            assertSame(loaded.getLocomotiveLocation(train), loaded.getPoint(point), "the train read back is not at "
                + point);
            assertEquals(loaded.getPoint(point).getArrivedFrom(), side, "the tail side did not survive the reload");
            assertEquals(loaded.toJSON(), saved, "the railway read back is not the one saved");

            return loaded;
        }

        /** The edges the train's body claims, as the walk of standing trains reads them. */
        List<Edge> coveredByTheTrain()
        {
            List<Edge> out = new ArrayList<>();

            for (java.util.Map.Entry<Edge, Locomotive> c : rail.edgesCoveredByStandingTrains().entrySet())
            {
                if (c.getValue() == train) out.add(c.getKey());
            }

            return out;
        }

        /** The train is recorded at this point and at no other on the railway; `who` names what should have left it so. */
        void assertStandsOnlyAt(String point, String who)
        {
            assertSame(rail.getLocomotiveLocation(train), rail.getPoint(point), who + " did not record the train at "
                + point);

            for (Point p : rail.getPoints())
            {
                if (p != rail.getPoint(point)) assertNotSame(p.getCurrentLocomotive(), train, who + " left the train "
                    + "recorded at " + p.getName());
            }
        }

        /** The journey is over: nothing taken, the train recorded at its destination and nowhere before. */
        void assertFreed(String destination)
        {
            assertNothingTaken("the journey");

            assertSame(rail.getPoint(destination).getCurrentLocomotive(), train, "the train is not recorded at "
                + destination);

            for (Edge e : path)
            {
                assertNotSame(e.getStart().getCurrentLocomotive(), train, "the track behind the train is still held: "
                    + e.getStart().getName());
            }
        }
    }
}
