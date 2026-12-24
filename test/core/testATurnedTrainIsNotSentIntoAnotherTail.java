package core;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.Reflect;

/**
 * A train turned where it stands is not sent out into another train's tail (OB-285): its tail is on the side it will
 * now leave by, so `Layout.isPathClear` must not stop at the moving train's own tail before asking about the others'.
 * Return Home's planner mirrors the same exit on purpose (never refuse a move the railway would make), so the two
 * change together and both are claimed here.  And its own tail stays where its cars are, whichever copy it stands on
 * (OB-711).
 *
 * MUTATION: stop at the moving train's own tail again, in either, and the matching claim fails.
 *
 * @author Adam
 */
public class testATurnedTrainIsNotSentIntoAnotherTail
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static AutonomySession session;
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
        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

        model = support.TestStation.simulated();

        session = new AutonomySession(sandbox.getFolder());

        session.open(support.LayoutSandbox.wiredPages(model));
        session.rebuild();

        layout = support.LayoutSandbox.builtWithNoTrains(model, session);

        List<String> names = model.getLocList();

        if (names.size() < 2) throw new AssertionError("this fixture needs two locomotives");

        turned = model.getLocByName(names.get(0));
        parked = model.getLocByName(names.get(1));

        turnedWas = turned.getTrainLength();
        parkedWas = parked.getTrainLength();

        atTunnel = layout.getPoint("Tunnel (southbound)");

        assertNotNull(atTunnel, "precondition: the frozen railway has no southbound copy of Tunnel");

        for (Edge out : layout.getNeighbors(atTunnel))
        {
            if (out.getEnd().getName().startsWith("BottomMainAPre")) wayOut = out;
        }

        assertNotNull(wayOut, "precondition: no rail leaves Tunnel's southbound copy for BottomMainAPre");

        // The copy of TunnelRightPark a train stands on having come in over the points the way out runs over.
        for (String name : session.getStationIndex().pointNamesAt(named("TunnelRightPark")))
        {
            Point copy = layout.getPoint(name);

            if (copy == null || !copy.isDestination()) continue;

            for (Edge in : layout.getNeighborsAndIncoming(copy))
            {
                if (in.getEnd() != copy) continue;

                List<String> shared = new java.util.ArrayList<>(in.getPlaceIds());

                shared.retainAll(wayOut.getPlaceIds());

                if (!shared.isEmpty())
                {
                    inThePark = copy;
                    parkApproach = in;
                }
            }
        }

        assertNotNull(inThePark, "precondition: no copy of TunnelRightPark is come into over the track Tunnel's way south"
            + " runs over");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (turned != null) turned.setTrainLength(turnedWas);
            if (parked != null) parked.setTrainLength(parkedWas);

            if (model != null) model.stop();
        }
        finally
        {
            if (sandbox != null) sandbox.close();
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

    private static TileKey named(String name)
    {
        for (TileKey key : session.getStore().getNamedTiles())
        {
            if (name.equals(session.getStore().getPointName(key))) return key;
        }

        return null;
    }

    /** The train at Tunnel: came in from BottomMainAPre in the south, turned where it stands, so its tail lies on its way out. */
    private static void standTheTurnedTrain()
    {
        turned.setTrainLength(1);

        atTunnel.setLocomotive(turned);
        atTunnel.setArrivedFrom("S");
        atTunnel.setArrivedAlong(Arrays.asList(layout.getEdge("BottomMainAPre (westbound)", "Tunnel (northbound)")));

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

    /** {square, the side its cars run back by, whether it drove there}: each has a curve or a switch on that side. */
    @DataProvider
    public Object[][] besideACurve()
    {
        return new Object[][] {{"Tunnel", "N", true}, {"Tunnel", "N", false}, {"BottomInner", "S", true},
            {"BottomInner", "S", false}, {"TopMainR2Inter", "N", true}, {"TopMainR1Inter", "N", true}};
    }

    /**
     * Turned where it stands, on the throttle or with Change Direction and the Train tab, a train covers the track it
     * covered before, saved and loaded too, and no other train is let onto it (OB-711).
     *
     * MUTATION: in `StandingTrains.walkTail` walk from `standing` alone, and every case fails.
     */
    @Test(dataProvider = "besideACurve")
    public void testATurnedTrainCoversTheTrackItCoveredBefore(String square, String side, boolean drove) throws Exception
    {
        TileKey at = named(square);
        Edge in = null;

        for (Edge rail : layout.getEdges())
        {
            Point end = rail.getEnd();

            if (at.equals(session.getStationIndex().squareOf(end)) && side.equals(rail.getEntrySide())
                && !end.isTerminus() && !rail.getStart().isTerminus()
                && (in == null || rail.getName().compareTo(in.getName()) < 0)) in = rail;
        }

        assertNotNull(in, "precondition: no rail comes into " + square + " by " + side);

        session.setRunningLayoutSource(() -> layout);

        try
        {
            turned.setTrainLength(7);
            parked.setTrainLength(1);

            in.getEnd().setLocomotive(turned);
            in.getEnd().setArrivedFrom(side);
            if (drove) in.getEnd().setArrivedAlong(Arrays.asList(in));

            Set<String> before = support.LayoutSandbox.claimedBy(layout, turned);

            assertTrue(before.size() > 1, "precondition: the train covers nothing behind " + square);

            for (boolean onTheThrottle : new boolean[] {true, false})
            {
                if (onTheThrottle) session.trains().flipFacing(turned.getName(), layout);
                else session.setFacingAndMove(at, session.trains().theOtherFacing(at, session.trains().facingOnTheRailway(at, layout)));

                Point on = layout.getLocomotiveLocation(turned);

                assertNotSame(on, in.getEnd(), "precondition: the train was not turned");
                assertStillCovered(before, layout, square + ", turned to stand on " + on);
                assertStillCovered(before, Layout.fromJSON(layout.toJSON(), model), square + ", saved and loaded");
                assertFalse(layout.isPathClear(Arrays.asList(in), parked, false), "another train was let onto " + in
                    + ", under the cars of the train turned at " + square);

                session.trains().flipFacing(turned.getName(), layout);
            }
        }
        finally
        {
            session.setRunningLayoutSource(null);
            layout.moveLocomotive(null, layout.getLocomotiveLocation(turned).getName(), true);
        }
    }

    /** Fails naming the squares the train covered before and does not on this railway. */
    private static void assertStillCovered(Set<String> before, Layout railway, String where)
    {
        Set<String> gone = new TreeSet<>(before);
        gone.removeAll(support.LayoutSandbox.claimedBy(railway, turned));

        assertTrue(gone.isEmpty(), where + ": its cars lie where they did, and the railway holds nothing at " + gone);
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
        parkATrainOf(3);

        assertTrue(parkedTailLiesOnTheWayOut(), "precondition: a three-unit train in TunnelRightPark does not lie on"
            + " Tunnel's way south");

        assertFalse(layout.isPathClear(Arrays.asList(wayOut), turned, false), "a train turned at Tunnel was cleared south"
            + " through the points a train in TunnelRightPark is lying across: its own tail was the first found on its"
            + " way out and nothing else was asked (OB-285)");
    }

    /** Return Home asks the same: the way out stays shut while the parked train has not moved. */
    @Test
    public void testReturnHomeRefusesTheSameWayOut() throws Exception
    {
        standTheTurnedTrain();

        parkATrainOf(3);

        assertTrue(parkedTailLiesOnTheWayOut(), "precondition: a three-unit train in TunnelRightPark does not lie on"
            + " Tunnel's way south");

        HomeStaging staging = HomeStaging.snapshot(layout);

        Method passes = Reflect.method(HomeStaging.class,
            "passesTheTailsOfTrainsThatHaveNotMoved", Edge.class, Locomotive.class, Map.class);

        Field startField = Reflect.field(HomeStaging.class, "start");

        @SuppressWarnings("unchecked")
        Map<Point, Locomotive> start = new LinkedHashMap<>((Map<Point, Locomotive>) startField.get(staging));

        // THE CONTROL: once the parked train has moved, its tail is not where it was.
        Map<Point, Locomotive> parkedGone = new LinkedHashMap<>(start);

        parkedGone.remove(inThePark);

        assertTrue((Boolean) passes.invoke(staging, wayOut, turned, parkedGone), "control: with the parked train gone,"
            + " Return Home still refuses the turned train's way south, so the claim below is not about its tail");

        assertFalse((Boolean) passes.invoke(staging, wayOut, turned, start), "Return Home let the train turned at Tunnel"
            + " out south through the points a train in TunnelRightPark is lying across, because the turned train's own"
            + " tail was the first found there (OB-285)");
    }
}
