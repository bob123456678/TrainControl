package core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * PROTOTYPE (OB-753): a route refused only for a switch under the train's own cars is run by autonomy as two ordinary
 * trips, the second right after the first.  On a copy of the live railway, simulated.
 */
public class testPrototypeTwoTrips
{
    private static support.Scenario scenario;
    private static Locomotive train;
    private static boolean validated;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        validated = Layout.PATH_INTEGRITY_VALIDATION;
        scenario = support.Scenario.openSimulated("live-snapshot");
        train = scenario.newTrain("OB-753 train", 77);
        train.setPreferredSpeed(40);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Layout.PATH_INTEGRITY_VALIDATION = validated;
        if (scenario != null) scenario.close();
    }

    /**
     * A train of 3 driven to BottomSecondary, LowerFront the only station autonomy may choose besides Tunnel: it goes to
     * Tunnel, then on to LowerFront at once, though the pause between trips is 30 s, and Switch 99 moves only once the train
     * stands at Tunnel.
     *
     * MUTATION: in `Layout.runLocomotive` do not take the rest of the way first, or pause before it, and this fails.
     */
    @Test
    public void testARefusedRouteIsRunAsTwoTrips() throws Exception
    {
        Layout layout = standAtBottomSecondary(3);
        List<String> trips = Collections.synchronizedList(new ArrayList<>());
        Accessory points = scenario.getModel().getAccessoryByName("Switch 99");
        boolean was = points.isSwitched();
        List<String> moved = Collections.synchronizedList(new ArrayList<>());
        layout.setCallback("OB-753", (path, loc, going) ->
        {
            Point end = path.get(path.size() - 1).getEnd();
            boolean leaves = going && layout.getReachedMilestones(loc).size() == 1;
            if (leaves) trips.add(end.getName());

            // The pause between trips, set only for it: a simulated train takes as long to every sensor
            if (!going || leaves) setPause(layout, going ? 0 : 30);
            if (points.isSwitched() != was && moved.isEmpty()) moved.add(path.get(0).getStart().getName());
            if (end.getName().startsWith("LowerFront")) layout.stopLocomotives();
            return null;
        });

        layout.setLocomotivesToRun(Collections.singletonList(train));
        layout.runLocomotives();
        for (long until = System.currentTimeMillis() + 25000; layout.isRunning() && System.currentTimeMillis() < until;) Thread.sleep(50);
        layout.stopLocomotives();

        assertEquals(trips.size(), 2, "trips " + trips);
        assertEquals(trips.get(0), "Tunnel (southbound)");
        assertTrue(trips.get(1).startsWith("LowerFront"), "trips " + trips);
        assertEquals(moved, Collections.singletonList("Tunnel (southbound)"), "Switch 99 moved on the trip from");
    }

    /** The way on taken meanwhile, the train is not held to it: it chooses anew, and the rest is forgotten. */
    @Test
    public void testAWayTakenMeanwhileIsForgotten() throws Exception
    {
        Layout layout = standAtBottomSecondary(3);
        List<Edge> first = layout.pickPath(train);
        assertEquals(first.get(first.size() - 1).getEnd().getName(), "Tunnel (southbound)");
        assertTrue(rest(layout).containsKey(train), "nothing kept for the second trip");

        for (Point p : layout.getPoints())
        {
            if (p.getName().startsWith("LowerFront") && p.hasS88()) scenario.getModel().setFeedbackState(p.getS88(), true);
        }

        layout.pickPath(train);
        assertFalse(rest(layout).containsKey(train), "the rest of a way that is taken was kept");
    }

    private static void setPause(Layout layout, int seconds)
    {
        try
        {
            if (seconds == 0) layout.setMinDelay(0);
            layout.setMaxDelay(seconds);
            layout.setMinDelay(seconds);
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static java.util.Map<?, ?> rest(Layout layout) throws Exception
    {
        return (java.util.Map<?, ?>) support.Reflect.field(Layout.class, "onward").get(layout);
    }

    /** The train alone on the railway, driven down RampDown to BottomSecondary, with autonomy's choice cut to LowerFront and Tunnel. */
    private static Layout standAtBottomSecondary(int length) throws Exception
    {
        Layout.PATH_INTEGRITY_VALIDATION = false;
        Layout layout = scenario.buildSimulated();
        for (Point p : layout.getPoints()) p.setLocomotive(null);

        clearSensors(layout);
        train.setTrainLength(length);

        // From wherever a train of this length is offered the way down RampDown
        for (Point from : new ArrayList<>(layout.getPoints()))
        {
            if (!from.isDestination() || !layout.moveLocomotive(train.getName(), from.getName(), true)) continue;

            for (List<Edge> path : layout.getPossiblePaths(train, true))
            {
                Edge last = path.get(path.size() - 1);
                if (!last.getEnd().getName().equals("BottomSecondary") || !last.getStart().getName().startsWith("RampDown")) continue;

                assertTrue(layout.executePath(path, train, 40, null), "precondition: it did not go to BottomSecondary");
                clearSensors(layout);

                // Now, as a station autonomy may not choose holds a shorter train (FR-087)
                for (Point p : layout.getPoints())
                {
                    boolean lower = p.getName().equals("LowerFront (eastbound)");
                    if (p.isDestination()) p.setAutoDestination(lower || p.getName().equals("Tunnel (southbound)"));
                    if (lower) p.setPriority(5);
                }

                return layout;
            }
        }

        throw new AssertionError("precondition: no way down RampDown to BottomSecondary for a train of " + length);
    }

    private static void clearSensors(Layout layout)
    {
        for (Point p : layout.getPoints()) if (p.hasS88()) scenario.getModel().setFeedbackState(p.getS88(), false);
    }
}
