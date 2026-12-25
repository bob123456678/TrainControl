package regression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.CoveredMarks;
import support.Railway;
import support.Rendered;
import support.Settle;
import support.TileLengths;

/**
 * MT-309, second half: the wash is as long as the train, not as long as the edge.  Coverage is recorded per EDGE, so a
 * train of length 1 claims one edge, which can be a dozen squares long; the railway still blocks the whole edge, but
 * the diagram says WHERE THE TRAIN IS, so the wash is a subset of what is blocked, the safe direction.  Every tile is
 * measured at ONE here, so a length is a number of squares.
 *
 * MUTATION: put the whole-edge loop back in `AutonomySession.tilesCoveredByStandingTrains` and
 * `testATrainOfLengthOneCoversOneSquare` fails with the number of squares in the edge behind the train.  Stop the walk
 * one tile early and `testALongerTrainCoversMoreOfIt` fails.
 *
 * @author Adam
 */
public class testTheWashIsNoLongerThanTheTrain
{
    private static Railway window;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static Layout layout;

    private static Locomotive train;
    private static Integer trainLengthWas;

    /** Put back in teardown: a static this class turns ON leaks into every later class in the JVM. */
    private static boolean simulatingWas;

    /** Where the train came to rest after the run, its square, and the squares of the edge behind it. */
    private static Point arrived;
    private static TileKey standingOn;
    private static int wholeEdgeBehind;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        simulatingWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        // The frozen copy, not the railway he is operating (OB-111), in a window, because the subject is what is drawn.
        window = Railway.open("live-snapshot");

        // The station echoes the accessory commands a path configuration waits for.
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        ui = window.ui;
        session = window.session();

        assertNotNull(session, "the sandbox copy holds no autonomy setup");

        // One unit per square, so "length" is a count of squares; almost nothing on the real railway carries a length
        // and the tail walk stops at the first unmeasured segment.
        Components.run(() -> TileLengths.measureEveryTileAs(session, 1));

        window.model.parseAuto(session.buildConfiguration());

        layout = window.model.getAutoLayout();

        assertNotNull(layout, "the setup did not build");

        train = CoveredMarks.leaveOneTrainThatCovers(layout, 2);

        assertNotNull(train, "no locomotive is standing on this railway");

        trainLengthWas = train.getTrainLength();

        // Short enough to go somewhere, on a railway measured at one unit a tile: the room rule is asked wherever a
        // train comes to rest, so a long train is refused everywhere.  Each claim sets its own length.
        train.setTrainLength(1);

        layout.setSimulate(true);
        Settle.simulate(layout);

        // The production monitor, pointed at the layout this class parsed - so the recompute and the
        // redraw below are the ones a run really goes through rather than a call made by the test.
        Components.run(() ->
        {
            ui.getDiagramMonitorDriver().bind(session);
            ui.getDiagramMonitorDriver().attach();
            ui.getDiagramMonitorDriver().start();
        });

        // A REAL RUN, because Adam's report is about what is on the screen after one.
        assertNotNull(Settle.driveToTheNextStation(layout, train, 90000),
            "the train never left " + layout.getLocomotiveLocation(train));

        arrived = layout.getLocomotiveLocation(train);
        standingOn = session.getStationIndex().squareOf(arrived);

        // With the train long enough to claim all of the edge it came in by
        train.setTrainLength(500);

        wholeEdgeBehind = CoveredMarks.tilesOfTheCoveredEdges(session, layout).size();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        // The global first: a throw in a later statement would leave mock packets echoing for every later class.
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = simulatingWas;

        if (layout != null) layout.stopLocomotives();

        // PUT BACK: a length this test chose is not a measurement of his train.
        if (train != null) train.setTrainLength(trainLengthWas == null ? 0 : trainLengthWas);

        if (window != null) window.close();
    }

    /**
     * The defect, in Adam's own words: a train one square long shades one square, the one it stands on.  Every tile
     * measures one, so a one-unit train fits on its own square and nothing behind it is washed.  Adam (OB-278):
     * *"the 2 length tile with the s88 consumes 2 units of the train"*.
     */
    @Test
    public void testATrainOfLengthOneCoversOneSquare() throws Exception
    {
        assertTrue(wholeEdgeBehind > 1,
            "the edge behind " + arrived.getName() + " is " + wholeEdgeBehind + " square(s) long, so "
            + "the whole-edge answer and the one-square answer are the same number and this test "
            + "cannot tell them apart");

        Set<TileKey> washed = washedBehindATrainOf(1);

        assertTrue(washed.isEmpty(),
            "the train is one square long, stands on a square measuring one, and " + washed.size()
            + " squares behind it are shaded: " + washed + ". Adam: \"all of bottommaina stayed shaded"
            + " ... as I set the length of EN57-203 to 1\" - and the square it stands on consumes its one"
            + " unit (OB-278)");

        assertTrue(CoveredMarks.covers(ui, standingOn),
            "a one-unit train shades nothing at all - not even the square it stands on - so the claim above"
            + " would pass equally well with the wash switched off altogether");
    }

    /** CONTROL: a longer train shades more of it; otherwise the fix could be "shade one square, whatever is there". */
    @Test(dependsOnMethods = "testATrainOfLengthOneCoversOneSquare")
    public void testALongerTrainCoversMoreOfIt() throws Exception
    {
        // ITS OWN SQUARE AND THE REST BEHIND IT: a train n squares long lies on the one it stands on and n - 1
        // behind (OB-278).
        int longer = Math.min(3, wholeEdgeBehind + 1);

        assertTrue(longer > 2, "the edge behind the train is too short to lengthen the train into");

        Set<TileKey> washed = washedBehindATrainOf(longer);

        assertEquals(washed.size(), longer - 1,
            "a train " + longer + " squares long, on a square measuring one, shades " + washed.size()
            + " squares behind it: " + washed + ". The wash has to follow the length rather than being one"
            + " square whatever is there");
    }

    /**
     * CONTROL: the picture never claims track the railway has not blocked; the wash is a subset of the covered edges.
     */
    @Test(dependsOnMethods = "testALongerTrainCoversMoreOfIt")
    public void testTheWashNeverClaimsMoreThanTheRailwayBlocks() throws Exception
    {
        Set<TileKey> washed = washedBehindATrainOf(2);

        assertFalse(washed.isEmpty(), "nothing is shaded, so the containment below is vacuous");

        assertTrue(everySquareTheRailwayHoldsCovered().containsAll(washed),
            "the diagram is shading track the railway does not hold covered: " + washed
            + " against " + everySquareTheRailwayHoldsCovered());
    }

    /**
     * The square the train stands on is drawn with the orange line (OB-277).  Adam: *"when we draw orange lines, they
     * don't overlap with sensors"*, on every sensor, occupied or not.
     */
    @Test
    public void testTheSquareTheTrainStandsOnIsOrange() throws Exception
    {
        washedBehindATrainOf(1);

        assertTrue(CoveredMarks.covers(ui, standingOn),
            "the train stands on " + standingOn + " and the orange line leaves that square out (OB-277)");

        assertDrawnOrange(standingOn, "the standing square");
    }

    /**
     * A sensor the train's tail lies across is drawn with the orange line, from the length that reaches it and not
     * before (OB-277).  The CONTROL is the same train one unit shorter, without which a walk marking every sensor of
     * every covered edge would pass.
     */
    @Test
    public void testASensorTheTailLiesAcrossIsOrange() throws Exception
    {
        TileKey reached = null;
        int length = 0;

        while (reached == null && length < 40)
        {
            Set<TileKey> sensors = washedBehindATrainOf(++length);

            sensors.retainAll(session.getReducer().getPoints().keySet());

            if (!sensors.isEmpty()) reached = sensors.iterator().next();
        }

        assertNotNull(reached, "no train up to 40 units long reaches a sensor behind " + standingOn
            + " with the orange line, so the tail's sensor squares are never drawn (OB-277)");

        assertDrawnOrange(reached, "the sensor " + reached);

        washedBehindATrainOf(length - 1);

        assertFalse(CoveredMarks.covers(ui, reached),
            "a train one unit too short to reach " + reached + " is drawn across it anyway - the line follows the"
            + " covered edges rather than the train's length");
    }

    /** A square in the covered set names a road, and its tile is drawn with the orange line. */
    private static void assertDrawnOrange(TileKey square, String which) throws Exception
    {
        assertFalse(ui.coveredRoutesAt(square).isEmpty(),
            which + " is covered but no road of it is named, so the tile has nothing to draw the line along");

        LayoutLabel tile = CoveredMarks.tilesOn(ui, Collections.singleton(square)).get(square);

        assertNotNull(tile, which + " has no tile on the diagram, so there is nothing an operator could have seen");

        assertTrue(Rendered.showsTheTrainMark(tile),
            which + " is in the covered set and is still drawn without the orange line");
    }

    /**
     * A path locked ahead of the train does not move the wash (MT-438): a locked path reserves every Point on it, so an
     * anchor taken from `Layout.getLocomotiveLocation` could be a destination the train has not reached
     * (`StandingTrains.whereTheTrainIs` is the one rule).  A LOCK rather than a run, because a lock returns with the train
     * still standing; the placement AND the arrival record are captured before it and written back.
     *
     * MUTATION: anchor `walkBackFrom` at `getLocomotiveLocation` again and this goes red.
     */
    @Test(dependsOnMethods = "testALongerTrainCoversMoreOfIt")
    public void testAPathLockedAheadDoesNotMoveTheWash() throws Exception
    {
        Point standing = layout.getLocomotiveLocation(train);

        assertNotNull(standing, "precondition: nothing holds the train, so there is no anchor to move");

        Set<TileKey> before = washedBehindATrainOf(2);

        assertFalse(before.isEmpty(),
            "precondition: nothing is shaded before the lock, so this claim could not see it move");

        // WHAT THE LOCK MUST NOT COST, captured first.
        String sideWas = standing.getArrivedFrom();
        List<Edge> roadWas = standing.getArrivedAlong();

        List<Edge> locked = lockARouteOverAnEarlierPoint(standing);

        boolean putBack = false;

        try
        {
            // Measured, not derived, and inside the block that puts the railway back: the route was chosen by the
            // graph's point order, sound only while `getPoints()` and `getLocomotiveLocation` walk the same collection
            // the same way.  By place, not by object: a square is several Points, and a first leg onto the other copy
            // of the train's square reserves a different Point on the same track, which is not the anchor moving.
            Point held = layout.getLocomotiveLocation(train);

            assertNotNull(held, "the lock left no Point holding the train at all, which is a worse"
                + " failure than the one this claim is about: the record the wash is computed from"
                + " has been swept by a path being reserved");

            assertFalse(held.isSamePlaceAs(standing),
                "the lock reserved no Point on another square, so the anchor this claim is about did"
                + " not move and the claim would pass without asking anything.  The prediction above"
                + " and `getLocomotiveLocation` have stopped agreeing about the graph's order");

            Set<TileKey> washed = washedBehindATrainOf(2);

            String anchor = "  Anchor: " + layout.standingTrains().whereTheTrainIs(train) + ", standing at "
                + standing.getName();

            assertFalse(washed.isEmpty(),
                "with a path locked ahead of it the train has no wash at all: the walk anchored"
                + " somewhere the covered track cannot be reached from, so the operator loses the one"
                + " mark that says which track is blocked.  covered=" + layout.edgesCoveredByStandingTrains().keySet()
                + " side=" + standing.getArrivedFrom() + " road=" + standing.getArrivedAlong() + " milestones="
                + layout.getReachedMilestones(train) + anchor);

            assertTrue(everySquareTheRailwayHoldsCovered().containsAll(washed),
                "with a path locked ahead of it, the diagram shades track the railway does not hold"
                + " covered: " + washed + " against " + everySquareTheRailwayHoldsCovered()
                + ".  The train has not moved - the lock only reserved the road - so the wash cannot"
                + " have moved either (VD12-B1)." + anchor);

            assertEquals(washed, before,
                "the wash moved when a path was locked ahead of the train.  Before: " + before
                + ", after: " + washed + ".  The lock reserves the road; it does not move the train,"
                + " and the picture has to follow the train");
        }
        finally
        {
            layout.unlockPath(locked, train);

            // Back where it was, with the record the wash is computed from: `unlockPath` keeps the path's arrival and
            // `setLocomotive` clears the arrival side on a change of occupant, so both halves are written back in this
            // order.  Nothing is asserted in here, which would replace the body's failure with its own.
            boolean back = layout.moveLocomotive(train.getName(), standing.getName(), false);

            standing.setArrivedFrom(sideWas);
            standing.setArrivedAlong(roadWas);

            putBack = back && before.equals(washedBehindATrainOf(2));
        }

        assertTrue(putBack,
            "this claim has not put the railway back: the train is at " + layout.getLocomotiveLocation(train) + " and the"
            + " wash is " + washedBehindATrainOf(2) + " against " + before + " before the lock.  Every"
            + " claim after it in this class would be measuring the leftovers of this one");
    }

    /**
     * Locks a route that would move an anchor taken from `getLocomotiveLocation`, the first Point in the graph's order
     * that holds the train: one with an edge ending at a Point before the one it stands at.  Worked out rather than
     * tried, as unlocking a candidate sweeps the train off every Point but the route's arrival; the lock happens once.
     */
    private static List<Edge> lockARouteOverAnEarlierPoint(Point standing) throws Exception
    {
        List<Point> inOrder = new ArrayList<>(layout.getPoints());

        List<Point> earlier = inOrder.subList(0, inOrder.indexOf(standing));

        for (Point to : inOrder)
        {
            if (!to.isDestination() || to.isSamePlaceAs(standing)) continue;

            List<Edge> route = layout.bfs(standing, to, null);

            if (route != null && route.stream().anyMatch(leg -> earlier.contains(leg.getEnd()))
                && layout.configureAndLockPath(route, train)) return route;
        }

        throw new AssertionError("no path from " + standing.getName() + " reserves a Point that comes"
            + " before it in the graph's own iteration order, so the anchor this is about cannot be"
            + " made to move on this railway - the claim would pass without asking anything");
    }

    // ---------------------------------------------------------------- the wash

    /**
     * Every square the window draws the train on BEHIND it, at this length: all but the one it stands on (OB-277 put
     * the orange there).  A length is not a movement, so nothing fires the monitor's callback and the recompute the
     * window does on every refresh is asked for.
     */
    private static Set<TileKey> washedBehindATrainOf(int squares) throws Exception
    {
        train.setTrainLength(squares);

        CoveredMarks.refresh(ui);

        Components.drain(1);

        Set<TileKey> out = TileLengths.everyTile(session);

        out.removeIf(square -> square.equals(standingOn) || !CoveredMarks.covers(ui, square));

        return out;
    }

    /**
     * Every square the train can lie on while the railway holds these edges covered: their tiles and the sensor squares
     * at their ends.
     */
    private static Set<TileKey> everySquareTheRailwayHoldsCovered()
    {
        Set<TileKey> out = CoveredMarks.tilesOfTheCoveredEdges(session, layout);

        for (Edge covered : layout.edgesCoveredByStandingTrains().keySet())
        {
            out.add(session.getStationIndex().squareOf(covered.getStart()));
            out.add(session.getStationIndex().squareOf(covered.getEnd()));
        }

        return out;
    }
}
