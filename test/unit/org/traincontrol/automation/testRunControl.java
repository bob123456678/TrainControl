package org.traincontrol.automation;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.model.ViewListener;
import static org.testng.Assert.*;

/**
 * A run's claims and stops (FR-343) through RunControl alone, on a railway with no model and no trains.
 * `core.testAFailedDispatchSaysWhichKindItWas` and `regression.testTheRunDoorsShareOneStart` are its integration tests.
 */
public class testRunControl
{
    /**
     * A claim numbers the run and starts it; a second claim while it runs, or any claim while a staging flow plans, is
     * refused with 0.
     *
     * MUTATION: drop `owner.isRunning() || ` from RunControl.claimTheRun, and this fails.
     */
    @Test
    public void testOneClaimHoldsTheRailway() throws Exception
    {
        Layout railway = Layout.forSettings();

        int first = railway.runs().claimTheRun(false);

        assertTrue(first > 0, "a claim on an idle railway was refused");
        assertTrue(railway.isAutoRunning() && railway.runs().isFullAutonomyRunning(), "the claim did not start the run");
        assertEquals(railway.runs().claimTheRun(false), 0, "a second claim was granted while the first one runs");

        railway.stopLocomotives();

        assertEquals(railway.runs().claimTheRun(true), -1, "a staging flow's first claim does not plan");
        assertTrue(railway.isStagingInProgress(), "a staging claim did not mark the railway as staging");
        assertEquals(railway.runs().claimTheRun(false), 0, "a run was granted while a staging flow plans");
    }

    /**
     * Each stop is counted, the graceful one and the one where every train stands apart, and both end the run.
     *
     * MUTATION: drop `owner.gracefulStops.incrementAndGet();` from RunControl.stopGracefully, and this fails.
     */
    @Test
    public void testEveryStopIsCounted() throws Exception
    {
        Layout railway = Layout.forSettings();
        RunControl runs = railway.runs();

        assertTrue(runs.claimTheRun(false) > 0, "precondition: a claim on an idle railway was refused");

        runs.stopGracefully();

        assertEquals(runs.gracefulStops(), 1, "the Graceful Stop was not counted");
        assertFalse(railway.isAutoRunning(), "the Graceful Stop left the run going");

        assertTrue(runs.claimTheRun(false) > 0, "precondition: a claim after the stop was refused");

        railway.stopEveryTrainWhereItIs();

        assertEquals(runs.stopsOrdered(), 1, "the stop where every train stands was not counted");
        assertEquals(runs.gracefulStops(), 1, "the stop where every train stands was counted as a Graceful Stop");
        assertFalse(railway.isAutoRunning(), "the stop where every train stands left the run going");
    }

    /**
     * A stop ordered as the train is given its speed leaves it standing.
     *
     * MUTATION: in `RunControl.drive`, answer true once the speed is set, and this fails.
     */
    @Test
    public void testAStopAsTheSpeedIsSetLeavesTheTrainStanding() throws Exception
    {
        Layout railway = new Layout(null);
        List<Integer> speeds = new CopyOnWriteArrayList<>();
        Locomotive train = new MarklinLocomotive(null, 1, MarklinLocomotive.decoderType.MM2, "Stopped")
        {
            @Override
            public synchronized Locomotive setSpeed(int speed)
            {
                speeds.add(speed);
                if (speed > 0) railway.stopEveryTrainWhereItIs();
                return this;
            }
        };

        Trip trip = new Trip(null, null);
        trip.forward = train.goingForward();

        assertFalse(railway.runs().drive(trip, train, 30, railway.runs().stopsOrdered()), "the train counts as driven");
        assertEquals(speeds.toString(), "[30, 0]", "the speeds it was given");
    }

    /**
     * A door whose press a Graceful Stop followed claims nothing, to run or to plan; one pressed after it does (OB-615).
     *
     * MUTATION: drop the `gracefulStops() != gracefulAtPress` refusal from RunControl.claimTheRun, and this fails.
     */
    @Test
    public void testAPressAGracefulStopFollowedClaimsNothing() throws Exception
    {
        Layout railway = Layout.forSettings();
        RunControl runs = railway.runs();
        int before = runs.gracefulStops();

        runs.stopGracefully();

        assertEquals(runs.claimTheRun(false, before), 0, "a run was granted to a press made before the Graceful Stop");
        assertEquals(runs.claimTheRun(true, before), 0, "a staging flow was granted to a press made before the stop");
        assertFalse(railway.isAutoRunning() || railway.isStagingInProgress(), "a refused claim holds the railway");
        assertTrue(runs.claimTheRun(false, runs.gracefulStops()) > 0, "a press after the Graceful Stop was refused");
    }

    /**
     * A route given back unrun gives its track back though its switches cannot be looked up, for a Java Error too
     * (OB-630).
     *
     * MUTATION: in `RunControl.forgetConfirmations`, catch `RuntimeException` alone, and this fails.
     */
    @Test
    public void testARouteGivenBackIsFreeThoughItsSwitchesFail() throws Exception
    {
        ViewListener model = (ViewListener) java.lang.reflect.Proxy.newProxyInstance(ViewListener.class.getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
            {
                if ("getAccessoryByName".equals(method.getName())) throw new LinkageError("deliberate");
                return method.getReturnType() == boolean.class ? (Object) false : null;
            });
        Layout railway = new Layout(model);
        Locomotive train = new MarklinLocomotive(null, 1, MarklinLocomotive.decoderType.MM2, "OB630");

        Trip trip = claimed(railway, train);
        Edge edge = trip.path.get(0);

        edge.addConfigCommand("Switch 1", Accessory.accessorySetting.TURN);

        railway.runs().giveBackUnrun(trip, train, null, "autolayout.log.notSentAfterTheStop");

        assertFalse(edge.isLockHeld(train), "the track given back is still held");
        assertFalse(railway.runs().isAlreadyUnderway(train), "the train still counts as under way");
        assertSame(railway.getPoint("From").getCurrentLocomotive(), train, "the train is not where it stood");
    }

    /**
     * A door about to replace the railway goes on once a route given back has its signals asked too (OB-849).
     *
     * MUTATION: in `Journeys.endTrip`, set `mine.ended` before the signals, and this fails.
     */
    @Test
    public void testADoorWaitsForTheSignalsOfARouteGivenBack() throws Exception
    {
        CountDownLatch goneOn = new CountDownLatch(1);
        List<Boolean> asked = new CopyOnWriteArrayList<>();
        ViewListener model = (ViewListener) java.lang.reflect.Proxy.newProxyInstance(ViewListener.class.getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
            {
                if (!"getAccessoryByName".equals(method.getName())) return method.getReturnType() == boolean.class ? (Object) false : null;
                asked.add(goneOn.await(150, TimeUnit.MILLISECONDS));
                return null;
            });
        Layout railway = new Layout(model);
        Locomotive train = new MarklinLocomotive(null, 1, MarklinLocomotive.decoderType.MM2, "OB849");
        Trip trip = claimed(railway, train);

        railway.getPoint("From").setProtectingSignals(Collections.singletonList("Signal 1"));
        railway.runs().makeCurrent();
        railway.locomotiveThreads.incrementAndGet();

        Thread givesBack = new Thread(() -> railway.runs().giveBackUnrun(trip, train, null, null));
        givesBack.start();
        railway.runs().awaitTheGiveBack();
        goneOn.countDown();
        givesBack.join(5000);

        assertFalse(asked.isEmpty(), "precondition: the exit signal was not asked for");
        assertFalse(asked.contains(true), "the door went on before the exit signal was set");
    }

    /**
     * It waits half a second at most, for a route never given back, and not at all for a train under way (OB-849).
     *
     * MUTATION: in `RunControl.awaitTheGiveBack`, drop the time limit, or `trip.claimed &&`, and this fails.
     */
    @Test(timeOut = 20000)
    public void testADoorWaitsNoLongerThanItsLimit() throws Exception
    {
        Layout railway = Layout.forSettings();
        Trip trip = claimed(railway, new MarklinLocomotive(null, 1, MarklinLocomotive.decoderType.MM2, "OB849"));

        long waited = theDoorWaits(railway);
        assertTrue(waited > 400 && waited < 3000, "for a route never given back the door waited " + waited + " ms");

        trip.claimed = false;
        waited = theDoorWaits(railway);
        assertTrue(waited < 300, "for a train under way the door waited " + waited + " ms");
    }

    private static long theDoorWaits(Layout railway)
    {
        long from = System.currentTimeMillis();
        railway.runs().awaitTheGiveBack();
        return System.currentTimeMillis() - from;
    }

    /** The train's claim on a railway of one edge, From to To. */
    private static Trip claimed(Layout railway, Locomotive train) throws Exception
    {
        railway.createPoint("From", false, null);
        railway.createPoint("To", false, null);
        Edge edge = railway.createEdge("From", "To");
        Trip trip = new Trip(Collections.singletonList(edge), null);

        railway.trips.put(train, trip);
        edge.setOccupied();
        edge.getEnd().reserve(train);

        return trip;
    }
}
