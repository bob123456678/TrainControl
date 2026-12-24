package core;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import support.LayoutSandbox;
import support.Reflect;
import support.Scenario;
import static support.StandingTrain.squareNamed;

/**
 * A train turned where it stands is not sent out into another train's tail (OB-285): its tail is on the side it will
 * now leave by, so `Layout.isPathClear` must not stop at the moving train's own tail before asking about the others'.
 * Return Home's planner mirrors the same exit on purpose (never refuse a move the railway would make), so the two
 * change together and both are claimed here.
 *
 * MUTATION: stop at the moving train's own tail again, in either, and the matching claim fails.
 *
 * @author Adam
 */
public class testATurnedTrainIsNotSentIntoAnotherTail
{
    private static Scenario scenario;
    private static Layout layout;

    private static Locomotive turned;
    private static Locomotive parked;
    private static Integer turnedWas;
    private static Integer parkedWas;

    private static Point atTunnel;
    private static Point inThePark;
    private static Edge parkApproach;
    private static Edge wayOut;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = Scenario.open("live-snapshot");

        layout = LayoutSandbox.builtWithNoTrains(scenario.getModel(), scenario.getSession());

        List<String> names = scenario.getModel().getLocList();

        if (names.size() < 2) throw new AssertionError("this fixture needs two locomotives");

        turned = scenario.getModel().getLocByName(names.get(0));
        parked = scenario.getModel().getLocByName(names.get(1));

        turnedWas = turned.getTrainLength();
        parkedWas = parked.getTrainLength();

        atTunnel = layout.getPoint("Tunnel (southbound)");

        assertNotNull(atTunnel, "precondition: the frozen railway has no southbound copy of Tunnel");

        for (Edge out : layout.getNeighbors(atTunnel))
        {
            if (out.getEnd().getName().startsWith("BottomMainAPre")) wayOut = out;
        }

        assertNotNull(wayOut, "precondition: no rail leaves Tunnel's southbound copy for BottomMainAPre");

        findTheParkComeInOverTheWayOut();

        assertNotNull(inThePark, "precondition: no copy of TunnelRightPark is come into over the track Tunnel's way south"
            + " runs over");
    }

    /** The copy of TunnelRightPark a train stands on having come in over the points the way out runs over, and that way in. */
    private static void findTheParkComeInOverTheWayOut()
    {
        for (String name : scenario.getSession().getStationIndex().pointNamesAt(squareNamed(scenario.getSession(),
            "TunnelRightPark")))
        {
            Point copy = layout.getPoint(name);

            if (copy == null || !copy.isDestination()) continue;

            for (Edge in : layout.getNeighborsAndIncoming(copy))
            {
                if (in.getEnd() != copy || java.util.Collections.disjoint(in.getPlaceIds(), wayOut.getPlaceIds())) continue;

                inThePark = copy;
                parkApproach = in;
            }
        }
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (scenario == null) return;

        try
        {
            if (turned != null) turned.setTrainLength(turnedWas);
            if (parked != null) parked.setTrainLength(parkedWas);

            scenario.getModel().stop();
        }
        finally
        {
            scenario.close();
        }
    }

    @AfterMethod(alwaysRun = true)
    public void clearTheRailway()
    {
        for (Point point : new Point[] {atTunnel, inThePark})
        {
            if (point == null) continue;

            point.setLocomotive(null);
            point.setArrivedFrom(null);
            point.setArrivedAlong(null);
        }
    }

    /** The train at Tunnel: came in from the south, turned where it stands, so its tail lies on its way out. */
    private static void standTheTurnedTrain()
    {
        turned.setTrainLength(1);

        atTunnel.setLocomotive(turned);
        atTunnel.setArrivedFrom("S");

        assertEquals(layout.edgesCoveredByStandingTrains().get(wayOut), turned, "precondition: the turned train's own"
            + " tail is not what lies on its way out, so this is not the case OB-285 is about");
    }

    /** The train in TunnelRightPark, come in over the points, as long as given. */
    private static void parkATrainOf(int length)
    {
        parked.setTrainLength(length);

        inThePark.setLocomotive(parked);
        inThePark.setArrivedFrom(layout.standingTrains().entrySideOf(parkApproach, inThePark));
        inThePark.setArrivedAlong(Arrays.asList(parkApproach));
    }

    private static boolean parkedTailLiesOnTheWayOut()
    {
        Map<String, Locomotive> claimed = layout.placesCoveredByStandingTrains();

        for (String place : wayOut.getPlaceIds())
        {
            if (claimed.get(place) == parked) return true;
        }

        return false;
    }

    /** A three-unit train in the park lies back across the points on Tunnel's way south. */
    private static void parkATrainAcrossTheWayOut()
    {
        parkATrainOf(3);

        assertTrue(parkedTailLiesOnTheWayOut(), "precondition: a three-unit train in TunnelRightPark does not lie on"
            + " Tunnel's way south");
    }

    /** The railway refuses the turned train's way out while the parked train's tail lies across it. */
    @Test
    public void testTheRailwayRefusesTheWayOutAcrossAnotherTail() throws Exception
    {
        standTheTurnedTrain();

        // THE CONTROL: a one-unit train in the park lies on none of it, and the way out is clear.
        parkATrainOf(1);

        assertFalse(parkedTailLiesOnTheWayOut(), "precondition: a one-unit train in TunnelRightPark already lies on"
            + " Tunnel's way south");

        assertTrue(layout.isPathClear(Arrays.asList(wayOut), turned, false), "control: with nothing lying on it, the"
            + " turned train's way south from Tunnel is refused anyway, so the claim below is not about a tail");

        // THE CASE: three units, lying back across the points at column 7.
        parkATrainAcrossTheWayOut();

        assertFalse(layout.isPathClear(Arrays.asList(wayOut), turned, false), "a train turned at Tunnel was cleared south"
            + " through the points a train in TunnelRightPark is lying across: its own tail was the first found on its"
            + " way out and nothing else was asked (OB-285)");
    }

    /** Return Home asks the same: the way out stays shut while the parked train has not moved. */
    @Test
    public void testReturnHomeRefusesTheSameWayOut() throws Exception
    {
        standTheTurnedTrain();

        parkATrainAcrossTheWayOut();

        HomeStaging staging = HomeStaging.snapshot(layout);

        @SuppressWarnings("unchecked")
        Map<Point, Locomotive> start = new LinkedHashMap<>((Map<Point, Locomotive>) Reflect.get(HomeStaging.class, staging, "start"));

        // THE CONTROL: once the parked train has moved, its tail is not where it was.
        Map<Point, Locomotive> parkedGone = new LinkedHashMap<>(start);

        parkedGone.remove(inThePark);

        assertTrue(returnHomeSendsItOut(staging, parkedGone), "control: with the parked train gone,"
            + " Return Home still refuses the turned train's way south, so the claim below is not about its tail");

        assertFalse(returnHomeSendsItOut(staging, start), "Return Home let the train turned at Tunnel"
            + " out south through the points a train in TunnelRightPark is lying across, because the turned train's own"
            + " tail was the first found there (OB-285)");
    }

    /** Whether Return Home's plan would send the turned train out with the trains standing so. */
    private static boolean returnHomeSendsItOut(HomeStaging staging, Map<Point, Locomotive> standing)
    {
        return Reflect.call(HomeStaging.class, staging, "passesTheTailsOfTrainsThatHaveNotMoved", wayOut, turned, standing);
    }
}
