package core;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.Reflect;
import support.TrackPlan;

/**
 * One train's tail claim does not hide another train's on the same place.  The walk that claims the track behind every
 * standing train records ONE train per place, the one walked last, in the order of the railway's map of Points.  Two
 * tails that foul one switch from its two legs both claim its square; when the one recorded is the train being routed
 * (its own tail is never an obstacle to it, behaviour/tail.md 5c) the other's claim is gone and a route leaving over
 * its own tail is cleared into the other train.
 *
 * The fixture is the smallest with the shape: a switch square S, two berths behind its two legs, a train in each that
 * came in over S and faces back out over it, each asked about with the other standing.  A third train on a rail of its
 * own gives a record that blamed every train for every tail somebody to blame.
 *
 * MUTATION: walk the train being routed along with the others in `isPathClear`, and
 * `testTheRailwayAsksAboutEveryTailOnThePlace` fails; give each train Return Home's whole record of the starting tails
 * (R2e), and `testReturnHomeAsksAboutEveryTailOnThePlace` fails at its control, where the unmoved third train is
 * charged with the first train's own rail; keep one owner per place in it (R2f), and it fails at the two-train claims,
 * the train that does not own the switch's square losing it.  Both fail
 * `testReturnHomeKeepsTheSensorShutWhileEitherTailIsOnIt` too.
 *
 * @author Adam
 */
public class testATailIsNotHiddenByAnother
{
    private static final String ONE = "TDD-A1 one";
    private static final String TWO = "TDD-A1 two";
    private static final String THREE = "TDD-A1 three";

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static Layout layout;

    private static Locomotive one;
    private static Locomotive two;

    private static Point berthOne;
    private static Point berthTwo;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulated();

        one = model.newMM2Locomotive(ONE, 2298);
        two = model.newMM2Locomotive(TWO, 2299);

        // J is the switch, with a berth behind each leg; its square S is on both, and each leg has a square of its own.
        // Each train came in over S and lies back across it, and leaves the way it came, over its own tail.  The third
        // is nowhere near the switch, and never moved.
        layout = TrackPlan.on(model, 2600).plain("J", "K").stations("BERTH ONE", "BERTH TWO", "BERTH THREE")
            .over("J", "BERTH ONE", "N", "S", 1, "a", 1).over("BERTH ONE", "J", null, "a", 1, "S", 1)
            .over("J", "BERTH TWO", "N", "S", 1, "b", 1).over("BERTH TWO", "J", null, "b", 1, "S", 1)
            .over("K", "BERTH THREE", "N", "T", 1, "c", 1).over("BERTH THREE", "K", null, "c", 1, "T", 1)
            .arrived(one, 2, "N", "J", "BERTH ONE")
            .arrived(two, 2, "N", "J", "BERTH TWO")
            .arrived(model.newMM2Locomotive(THREE, 2297), 2, "N", "K", "BERTH THREE").layout();

        berthOne = layout.getPoint("BERTH ONE");
        berthTwo = layout.getPoint("BERTH TWO");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null) for (String train : new String[] {ONE, TWO, THREE}) model.deleteLoc(train);
        }
        finally
        {
            support.Teardown.close(sandbox, model);
        }
    }

    /** Each train, walked alone, claims S - the premise of every claim here. */
    private static void bothTailsClaimTheSwitch()
    {
        berthTwo.setLocomotive(null);
        assertEquals(layout.placesCoveredByStandingTrains().get("S"), one, "precondition: the first train's tail does"
            + " not reach the switch square");

        berthTwo.setLocomotive(two);
        berthOne.setLocomotive(null);
        assertEquals(layout.placesCoveredByStandingTrains().get("S"), two, "precondition: the second train's tail does"
            + " not reach the switch square");

        berthOne.setLocomotive(one);
    }

    /** The railway refuses each train's way out through the switch while the other's tail lies across it. */
    @Test
    public void testTheRailwayAsksAboutEveryTailOnThePlace()
    {
        bothTailsClaimTheSwitch();

        assertFalse(mayLeave(berthOne, one), "the first train was cleared out through the"
            + " switch the second train's tail lies across - its own claim on the switch square hid the other's (TDD-A1)");

        assertFalse(mayLeave(berthTwo, two), "the second train was cleared out through the"
            + " switch the first train's tail lies across - its own claim on the switch square hid the other's (TDD-A1)");

        // THE CONTROL: with the other train gone, each way out is clear.
        berthTwo.setLocomotive(null);

        try
        {
            assertTrue(mayLeave(berthOne, one), "control: with the second train gone the"
                + " first is still refused, so the claims above are not about the second train's tail - " + Layout.getLastError());
        }
        finally
        {
            berthTwo.setLocomotive(two);
        }
    }

    private static boolean mayLeave(Point berth, Locomotive train)
    {
        return layout.isPathClear(Arrays.asList(outOf(berth)), train, false);
    }

    private static Edge outOf(Point berth)
    {
        return layout.getEdge(berth.getName(), "J");
    }

    /** Return Home asks the same: its record of the tails at the start of a plan keeps every train on a place. */
    @Test
    public void testReturnHomeAsksAboutEveryTailOnThePlace() throws Exception
    {
        bothTailsClaimTheSwitch();

        ReturnHome plan = new ReturnHome();

        assertFalse(plan.letsOver(outOf(berthOne), one), "Return Home let the first train out through"
            + " the switch the second train's tail lies across - its own claim on the switch square hid the other's"
            + " (TDD-A1)");

        assertFalse(plan.letsOver(outOf(berthTwo), two), "Return Home let the second train out through"
            + " the switch the first train's tail lies across - its own claim on the switch square hid the other's"
            + " (TDD-A1)");

        // THE CONTROL: once the other train has moved, its tail is not where it was.
        assertTrue(plan.letsOver(outOf(berthOne), one, berthTwo), "control: with the second train moved, Return"
            + " Home still refuses the first train's way out, so the claims above are not about the second train's tail");

        // AND THE RAIL THE SECOND TRAIN'S TAIL LAY ALONG IS FREE, though the third train has not moved:
        // each train answers only for its own tail.
        assertTrue(plan.letsOver(layout.getEdge("J", "BERTH TWO"), one, berthTwo), "with the second train moved, the rail its tail"
            + " lay along is still refused - blamed on the third train, which stands unmoved on a rail of its own: each"
            + " train's record holds every train's tail (TDA2-C2)");
    }

    /**
     * Return Home keeps the switch's sensor shut while EITHER train still lies across it (tails hold sensors, with no
     * train standing on its square): the first to move does not free the sensor under the other.
     */
    @Test
    public void testReturnHomeKeepsTheSensorShutWhileEitherTailIsOnIt() throws Exception
    {
        bothTailsClaimTheSwitch();

        String sensor = layout.getPoint("J").getS88();

        model.setFeedbackState(sensor, true);

        try
        {
            assertTrue(layout.isFeedbackOccupied(sensor), "precondition: the switch's sensor does not read"
                + " occupied");

            ReturnHome plan = new ReturnHome();

            assertTrue(plan.shuts(sensor),
                "precondition: with both trains where they started, the switch's sensor is not shut");

            assertTrue(plan.shuts(sensor, berthOne),
                "with the first train moved, the switch's sensor was freed though the second train's tail still lies on"
                + " it - the planner offers a leg the railway refuses (TDD2-C5, OB-073)");

            assertTrue(plan.shuts(sensor, berthTwo),
                "with the second train moved, the switch's sensor was freed though the first train's tail still lies on"
                + " it - the planner offers a leg the railway refuses (TDD2-C5, OB-073)");

            // THE CONTROL: with both gone, nothing explains it any more but the tails that have left - it is free.
            assertFalse(plan.shuts(sensor, berthOne, berthTwo),
                "control: with both trains moved the switch's sensor is still shut, so the claims above are not about"
                + " the tails");
        }
        finally
        {
            model.setFeedbackState(sensor, false);
        }
    }

    /** A plan of Return Home begun on this railway, asked with the trains where they started but for those of `moved`. */
    private static final class ReturnHome
    {
        private final HomeStaging staging = HomeStaging.snapshot(layout);

        /** Whether the tails of the trains that have not moved leave this rail to a train. */
        private boolean letsOver(Edge rail, Locomotive train, Point... moved) throws Exception
        {
            return Reflect.<Boolean>call(HomeStaging.class, staging, "passesTheTailsOfTrainsThatHaveNotMoved", rail, train,
                standingAfter(moved));
        }

        /** Whether a sensor counts as occupied. */
        private boolean shuts(String sensor, Point... moved) throws Exception
        {
            return Reflect.<Set<String>>call(HomeStaging.class, staging, "blockedSensors", standingAfter(moved)).contains(sensor);
        }

        @SuppressWarnings("unchecked")
        private Map<Point, Locomotive> standingAfter(Point... moved) throws Exception
        {
            Map<Point, Locomotive> standing =
                new LinkedHashMap<>((Map<Point, Locomotive>) Reflect.get(HomeStaging.class, staging, "start"));

            standing.keySet().removeAll(Arrays.asList(moved));

            return standing;
        }
    }
}
