package core;

import java.util.List;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.base.Locomotive;

/**
 * A train is judged for room where it stops, and not at a square it only passes (MT-333): one measured unit past the
 * switch at a square the train only passes does NOT refuse it; the destination and a square the train turns at are
 * still judged, and a STANDING train still blocks other roads wherever it is measured.  Only where lengths are
 * specified: unmeasured is unknown rather than zero, and unknown is not a refusal.
 *
 * The route runs from `BranchPlatform` to `WestEnd`, the direction in which the switch comes FIRST.
 * `regression.testAPassingTrainMayStandAcrossThePoints` and
 * `core.testTheLengthGuardsOnTheRealLayout.testRampDownIsOfferedPastTheOneUnitItOnlyPasses` are the same ruling on
 * Adam's own railway.
 *
 * @author Adam
 */
public class testATrainIsJudgedOnlyWhereItStops
{
    /** How long the train is unless a claim says otherwise. */
    private static final int TRAIN_LENGTH = 5;

    private static support.Scenario scenario;

    private static Locomotive train;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = support.Scenario.open("single-switch");

        train = scenario.newTrain("route length probe", 63);

        // One unit just past the switch at 5,3 going west, at 4,3, before Approach at 3,3; and a roomy berth beyond it,
        // as the square a rail ends on counts towards its length.
        scenario.getSession().lengths().setTileLength(scenario.tile(4, 3), 1);
        scenario.getSession().lengths().setTileLength(scenario.tile(2, 3), 10);
        scenario.getSession().lengths().setTileLength(scenario.tile(1, 3), 10);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    /**
     * The fixture really does put one measured unit just past the switch and ten at the far end.  Asserted first and on
     * its own: if the stretch past the switch ever grew long enough to hold the train, the refusal would stop happening
     * and the reason would not be the guard.
     */
    @Test
    public void testTheFixtureIsTightPastTheSwitchAndRoomyAtTheEnd() throws Exception
    {
        train.setTrainLength(TRAIN_LENGTH);

        List<Edge> route = theRouteFromBranchPlatformToWestEnd();

        assertEquals(route.size(), 2,
            "the route from BranchPlatform to WestEnd is " + route + " rather than the two"
            + " edges this class was measured on, so the numbers below are read off different track");

        assertTrue(route.get(0).crossesASwitch(),
            "the first edge - BranchPlatform to Approach - does not cross the switch, so nothing"
            + " bounds Approach and the rule is right to say nothing about it. That is a different"
            + " fixture from the one this class asserts on");

        assertEquals(route.get(0).getRoomAtTheEnd(), 1,
            "the stretch between the switch and Approach measures " + route.get(0).getRoomAtTheEnd()
            + " units rather than the one this class sets, so the train is not too long for it and"
            + " the refusal below would be testing nothing");

        Integer atTheBerth = TrainFit.measuredRoomAtTheEndOf(route, train);

        assertNotNull(atTheBerth, "the berth at WestEnd is not measured at all, so the refusal below"
            + " could be the guard declining to judge rather than the route rule");

        assertTrue(atTheBerth >= TRAIN_LENGTH,
            "WestEnd has " + atTheBerth + " units of room, which does not hold the " + TRAIN_LENGTH
            + "-unit train - so the refusal below could be the OLD rule refusing at the destination,"
            + " and this class would prove nothing about the route");
    }

    /**
     * One measured unit past the switch at a square the train only passes does not refuse it (MT-333).
     *
     * MUTATION: judge a passed square again - drop the `if (!comesToRest) continue;` in `TrainFit.whyTooLongForThisRoute`
     * - and WestEnd is refused and this fails.
     */
    @Test
    public void testATightStretchTheTrainOnlyPassesDoesNotRefuseIt() throws Exception
    {
        train.setTrainLength(TRAIN_LENGTH);

        assertTrue(isOfferedWestEndFromBranchPlatform(),
            "WestEnd is refused to a " + TRAIN_LENGTH + "-unit train because its route passes one measured unit"
            + " at Approach, where it does not stop.  Adam, MT-333: 'this switch blocking should only affect"
            + " berthes'");

        String refused = TrainFit.whyTooLongForThisRoute(theRouteFromBranchPlatformToWestEnd(), train);

        assertNull(refused, "the room rule refuses the route to WestEnd: '" + refused + "'");
    }

    /**
     * A train that fits the tight stretch is still offered the berth beyond it: the control showing the refusal is
     * about the train's length, not about that square being on the route.
     */
    @Test
    public void testAShorterTrainIsStillOfferedTheSameBerth() throws Exception
    {
        train.setTrainLength(1);

        assertTrue(isOfferedWestEndFromBranchPlatform(),
            "a one-unit train is refused a route across one measured unit, so the rule is not"
            + " comparing the train against the room - it is refusing the square");

        assertNull(TrainFit.whyTooLongForThisRoute(theRouteFromBranchPlatformToWestEnd(), train),
            "the rule refuses a train that exactly fits every stretch on its route, so the"
            + " comparison is >= where Adam's is >");
    }

    /** Taken from `bfs` rather than from what the railway offers, which is the thing under test. */
    private static List<Edge> theRouteFromBranchPlatformToWestEnd() throws Exception
    {
        Layout built = scenario.build();

        List<Edge> route = built.bfs(built.getPoint("BranchPlatform"), built.getPoint("WestEnd"), null);

        assertNotNull(route, "there is no route at all from BranchPlatform to WestEnd, so this class"
            + " is asserting about track that does not connect");

        return route;
    }

    /** Whether the railway offers to send the train there, standing alone at BranchPlatform. */
    private static boolean isOfferedWestEndFromBranchPlatform() throws Exception
    {
        Layout built = scenario.build();

        assertTrue(built.moveLocomotive(train.getName(), "BranchPlatform", false),
            "precondition: the train could not be stood at BranchPlatform");

        return support.Scenario.endsOffered(built, train).contains("WestEnd");
    }
}
