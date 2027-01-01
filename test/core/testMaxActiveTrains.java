package core;

import java.util.Arrays;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.Reflect;
import support.Settle;
import support.TrackPlan;

/**
 * The limit on how many trains may be out at once is a limit, not a suggestion.
 *
 * The cap was counted from the locomotives REGISTERED as running, and a locomotive is not registered until its path is
 * locked, its accessories thrown and confirmed.  Two trains on routes that do not touch could both cross that gap,
 * each seeing the other uncounted, and a cap is often set for something the model cannot see (what a booster will
 * carry).  The race is made deterministic, not provoked with threads: a train that has locked its path but is not yet
 * registered is exactly the state the gap consists of.
 */
public class testMaxActiveTrains
{
    private static MarklinControlStation model;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // DEBUG ON, as every class that drives a journey in simulation has it: setSimulate refuses otherwise
        // (testAHandSendDuringARunIsNotRefusedByTheCap sends a train by hand)
        model = support.TestStation.simulatedInDebug();

        for (int sensor = 190; sensor <= 193; sensor++)
        {
            model.newFeedback(sensor, null);
        }
    }

    /**
     * A cap of two still lets the second train out: a fix that simply refused the second train would pass a claim that
     * asks only for the refusal, and halve the railway.
     */
    @Test
    public void testTheCapStillAllowsWhatItAllows() throws Exception
    {
        Layout layout = twoSeparateRoutes();

        layout.setMaxActiveTrains(2);

        Locomotive first = model.getLocByName(model.getLocList().get(0));
        Locomotive second = model.getLocByName(model.getLocList().get(1));

        layout.runLocomotives();

        try
        {
            assertTrue(layout.configureAndLockPath(routeOne(layout), first),
                "the first train's route should lock");

            assertTrue(layout.isPathClear(routeTwo(layout), second, false),
                "with room for two, the second train must still be allowed out on a route that does "
                + "not touch the first");
        }
        finally
        {
            layout.stopLocomotives();
        }
    }

    /**
     * A claim that comes to nothing gives its place back: a claim left behind lowers the cap for the rest of the
     * session.
     */
    @Test
    public void testAReleasedRouteGivesTheSlotBack() throws Exception
    {
        Layout layout = twoSeparateRoutes();

        layout.setMaxActiveTrains(1);

        Locomotive first = model.getLocByName(model.getLocList().get(0));
        Locomotive second = model.getLocByName(model.getLocList().get(1));

        layout.runLocomotives();

        try
        {
            assertTrue(layout.configureAndLockPath(routeOne(layout), first), "the route should lock");

            layout.unlockPath(routeOne(layout), first);

            assertTrue(layout.isPathClear(routeTwo(layout), second, false),
                "the first train gave up its route, so its place under the cap should have gone with "
                + "it.  A claim that outlives its path lowers the limit permanently");
        }
        finally
        {
            layout.stopLocomotives();
        }
    }

    /**
     * It binds only while the railway is running itself: a hand dispatch is exempt (Adam: the cap "stays enforced only
     * under full autonomy").  The guard is `maxActiveTrains > 0 && isAutoRunning()` and one train
     * more than `maxActiveTrains`, and the middle clause is the whole of this claim, deliberate
     * (behaviour/tiers-and-choice.md section 1): a cap is a preference about how much railway the operator wants moving, unlike the length rules.
     * `executeTimetableInternal` sets `running` too, so a timetable and Return Home are capped; the claim is only
     * "nothing running means no cap", wording that is Adam's to settle.  The claims above all start with
     * `runLocomotives()`, so they would pass with the clause deleted.
     *
     * MUTATION: take `this.isAutoRunning() &&` out of the guard in `Layout.isPathClear` and this is the only test in
     * the class that fails.
     */
    @Test
    public void testTheCapDoesNotBindAHandDispatch() throws Exception
    {
        Layout layout = twoSeparateRoutes();

        layout.setMaxActiveTrains(1);

        Locomotive first = model.getLocByName(model.getLocList().get(0));
        Locomotive second = model.getLocByName(model.getLocList().get(1));

        // NOT RUNNING is the whole fixture: during a run the same second train is refused, as
        // testAHandSendDuringARunIsNotRefusedByTheCap asserts.
        assertFalse(layout.isAutoRunning(),
            "the layout came up already running, so this is the autonomy case again and the claim"
            + " below is the reverse of what testAHandSendDuringARunIsNotRefusedByTheCap asserts");

        try
        {
            assertTrue(layout.configureAndLockPath(routeOne(layout), first),
                "the first train's route should lock");

            assertTrue(layout.isPathClear(routeTwo(layout), second, false),
                "a second HAND dispatch was refused by the concurrency cap, which is enforced only"
                + " under full autonomy.  The cap is a preference about how much the operator wants"
                + " moving at once, and somebody who has clicked a destination is looking at the"
                + " railway and has said what they want - the same reasoning that puts the occupancy"
                + " restrictions behind full autonomy");
        }
        finally
        {
            layout.unlockPath(routeOne(layout), first);
        }
    }

    /**
     * A train sent by hand while a run is going is not refused by the cap (behaviour/tiers-and-choice.md 1: a hand
     * dispatch is *"neither counted nor refused, however many trains a run already has out"*).  A run going, a cap of
     * one reached by the first train's claim, and the second sent by hand down a route that touches nothing: it
     * arrives.
     *
     * MUTATION: let the cap refuse a train on a hand send again, and this fails; or leave the routes claimed but not
     * yet driven out of `trainsUnderway`, and the cap refuses nothing.
     */
    @Test
    public void testAHandSendDuringARunIsNotRefusedByTheCap() throws Exception
    {
        Layout layout = twoSeparateRoutes();

        layout.setSimulate(true);

        layout.setMaxActiveTrains(1);

        Locomotive first = model.getLocByName(model.getLocList().get(0));
        Locomotive second = model.getLocByName(model.getLocList().get(1));

        layout.getPoint("CAP_a").setLocomotive(first);
        layout.getPoint("CAP_c").setLocomotive(second);

        layout.runLocomotives();

        try
        {
            assertTrue(layout.isAutoRunning(), "precondition: the run is not going, so the cap asks nothing");

            assertTrue(layout.configureAndLockPath(routeOne(layout), first), "precondition: the first train's route did not"
                + " lock, so the cap is not reached");

            assertFalse(layout.isPathClear(routeTwo(layout), second, false), "precondition: the cap does not refuse the"
                + " second train for the run, so a hand send's exemption asks nothing");

            assertTrue(layout.journeys().executePathByHand(routeTwo(layout), second, 30, Layout.ALWAYS_REVERSE, -1), "a train sent by"
                + " hand while a run is going was refused by the cap on trains out (" + Layout.getLastError() + ") - a hand"
                + " send is neither counted nor refused (behaviour.md 1)");
        }
        finally
        {
            layout.unlockPath(routeOne(layout), first);

            layout.stopLocomotives();
        }
    }

    /**
     * A train on a journey sent by hand does not count against the cap the run's own trains are held to: the second
     * train is marked as on a hand send, as `executePathByHand` marks it, and holds its route, while the first train's
     * claim, autonomy's, is still under a cap of one.
     *
     * MUTATION: count a train sent by hand again, and this fails.
     */
    @Test
    public void testAHandSentTrainDoesNotCountAgainstTheCap() throws Exception
    {
        Layout layout = twoSeparateRoutes();

        layout.setMaxActiveTrains(1);

        Locomotive first = model.getLocByName(model.getLocList().get(0));
        Locomotive second = model.getLocByName(model.getLocList().get(1));

        java.lang.reflect.Field field = Reflect.field(Layout.class, "sentByHand");

        @SuppressWarnings("unchecked")
        java.util.Set<Locomotive> sentByHand = (java.util.Set<Locomotive>) field.get(layout);

        layout.runLocomotives();

        try
        {
            // THE HAND SEND'S OWN CLAIM, as executePathByHand makes it
            sentByHand.add(second);

            assertTrue(layout.configureAndLockPath(routeTwo(layout), second), "precondition: the hand send's route did not"
                + " lock");

            assertTrue(layout.configureAndLockPath(routeOne(layout), first), "the run's own train was refused under a cap"
                + " of one because a train sent by hand was out - a hand send is not counted (behaviour.md 1)");
        }
        finally
        {
            sentByHand.remove(second);

            layout.unlockPath(routeOne(layout), first);
            layout.unlockPath(routeTwo(layout), second);

            layout.stopLocomotives();
        }
    }

    /**
     * The reasons a train's right-click menu gives for a hand send ask as a hand send: with a run going and the cap
     * reached by the first train's claim, the second train's destination down its own clear route is offered by hand,
     * with no reason against it.
     *
     * MUTATION: let the hand send's reasons ask the cap again, and this fails.
     */
    @Test
    public void testTheReasonsForAHandSendDoNotAskTheCap() throws Exception
    {
        Layout layout = twoSeparateRoutes();

        layout.setMaxActiveTrains(1);

        Locomotive first = model.getLocByName(model.getLocList().get(0));
        Locomotive second = model.getLocByName(model.getLocList().get(1));

        layout.getPoint("CAP_a").setLocomotive(first);
        layout.getPoint("CAP_c").setLocomotive(second);

        layout.runLocomotives();

        try
        {
            assertTrue(layout.configureAndLockPath(routeOne(layout), first), "precondition: the first train's route did not"
                + " lock, so the cap is not reached");

            java.util.Map<String, String> forTheRun = layout.explainDestinations(second, false);

            assertTrue(forTheRun.containsKey("CAP_d") && forTheRun.get("CAP_d") != null, "precondition: the run is not"
                + " refused CAP_d for the second train, so nothing here is about the cap: " + forTheRun);

            java.util.Map<String, String> byHand = layout.explainDestinations(second, true);

            assertTrue(byHand.containsKey("CAP_d"), "precondition: CAP_d is not among the second train's destinations: "
                + byHand);

            assertNull(byHand.get("CAP_d"), "the right-click menu says the second train cannot be sent by hand to CAP_d -"
                + " \"" + byHand.get("CAP_d") + "\" - but a hand send is not refused by the cap (behaviour.md 1)");
        }
        finally
        {
            layout.unlockPath(routeOne(layout), first);

            layout.stopLocomotives();
        }
    }

    /** Four points and two edges that share nothing. */
    private static Layout twoSeparateRoutes() throws Exception
    {
        // The four sensors clear first: the tests share them, and a train an earlier test sent clears its arrival's
        // sensor from its own thread up to 5 seconds after it arrived.
        long until = System.currentTimeMillis() + 15000;

        for (int sensor = 190; sensor <= 193; sensor++)
        {
            while (model.getFeedbackState(String.valueOf(sensor)) && System.currentTimeMillis() < until) Thread.sleep(20);
        }

        Layout layout = new Layout(model);

        layout.createPoint("CAP_a", true, "190");
        layout.createPoint("CAP_b", true, "191");
        layout.createPoint("CAP_c", true, "192");
        layout.createPoint("CAP_d", true, "193");

        layout.createEdge("CAP_a", "CAP_b");
        layout.createEdge("CAP_c", "CAP_d");

        return layout;
    }

    private static List<Edge> routeOne(Layout layout)
    {
        return Arrays.asList(layout.getEdge("CAP_a", "CAP_b"));
    }

    private static List<Edge> routeTwo(Layout layout)
    {
        return Arrays.asList(layout.getEdge("CAP_c", "CAP_d"));
    }

    /**
     * Trains that share track take turns when the minimum delay is 0 (OB-790): neither of two trains over one crossing
     * goes four times in a row, as the one that arrives would by choosing again before the other looks.
     *
     * MUTATION: in `Layout.runLocomotive`, delay by `getMinDelay() * 1000` after a trip whatever the minimum is, and it
     * fails without a maximum; in `Layout.pickPath`, wait `delay(minDelay, maxDelay)` whatever the minimum is, and with one.
     */
    @Test(dataProvider = "maximumDelays", timeOut = 120000)
    public void testTrainsThatShareTrackTakeTurnsWithoutADelay(int maximum) throws Exception
    {
        final TrackPlan plan = TrackPlan.on(model, 47700).stations("TT A1", "TT A2", "TT A3", "TT A4", "TT B1", "TT B2",
            "TT B3", "TT B4").unsensed("TT M");

        for (String station : new String[] {"TT A1", "TT A2", "TT A3", "TT A4", "TT B1", "TT B2", "TT B3", "TT B4"})
        {
            plan.rail(station, "TT M").rail("TT M", station);
        }

        final Layout layout = plan.simulated();
        final List<String> order = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        layout.setMinDelay(0);
        layout.setMaxDelay(maximum);

        for (int i = 1; i <= 2; i++)
        {
            Locomotive train = model.newMM2Locomotive("TT train " + i, 73 + i);

            train.setReversible(true);
            train.setPreferredSpeed(40);
            train.setCallback(Layout.CB_ROUTE_START, loc -> order.add(loc.getName()));
            assertTrue(layout.moveLocomotive(train.getName(), "TT A" + i, false), "precondition: not placed");
        }

        layout.runLocomotives();

        try
        {
            assertTrue(Settle.until(() -> order.size() >= 16, 90000), "precondition: too few trips: " + order);
        }
        finally
        {
            layout.stopLocomotives();
            Settle.idle(layout, 30000);
        }

        for (int at = 3; at < order.size(); at++)
        {
            assertTrue(new java.util.HashSet<>(order.subList(at - 3, at + 1)).size() > 1,
                "one train went four times in a row while the other waited: " + order);
        }
    }

    @org.testng.annotations.DataProvider
    public static Object[][] maximumDelays()
    {
        return new Object[][] {{0}, {2}};
    }
}
