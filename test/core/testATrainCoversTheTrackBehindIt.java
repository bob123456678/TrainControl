package core;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import org.traincontrol.marklin.MarklinControlStation;
import support.SourceOf;
import support.TrackPlan;

/**
 * A train standing somewhere covers the track behind it, and nothing may route over that.
 *
 * Adam, 2026-09-06: **"the mechanics around collision detection are new complexity that we also need
 * to carefully check, especially if a train protrudes far behind where it is standing.  Those edges it
 * reaches need to be considered blocked.  For example, bottommainc should currently be blocked since a
 * train of length 4 is standing at bottommainb, which has a length of 1 leading up to its switch, but
 * the length of the train is 4, so it protrudes past the switch."**
 *
 * And his three rulings on how far the tail reaches, which are what this pins:
 *
 * 1. **EDGES, not points** - *"because the points are technically unoccupied.  But the blocked edges
 *    should prevent routing to the covered points."*  A destination reachable only across covered track
 *    becomes unreachable as a consequence rather than by a second rule.
 * 2. **Only the deterministic way back** - *"if entering a switch from the no fork direction, keep
 *    following it.  If entering a switch from the fork direction where it splits, just end locking at
 *    the switch and call it a day."*
 * 3. **Only measured track counts** - *"if no length specified, just stop there.  Only segments with a
 *    positive length are determinate."*
 *
 * The last two under-claim on purpose: the alternative is blocking track on a guess, which stops trains that could have
 * run.
 */
public class testATrainCoversTheTrackBehindIt
{
    /** The first sensor of every railway here; each claim builds its own. */
    private static final int SENSORS = 700;

    private static support.LayoutSandbox sandbox;

    private static MarklinControlStation model;

    /** The train whose tail each claim is about. */
    private static Locomotive standing;

    /** The train asked to run past it. */
    private static Locomotive mover;

    @BeforeClass
    public static void setUp() throws Exception
    {
        // BEFORE the model: `init` loads whatever the layout preference names (OB-111).
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulated();

        standing = model.getLocByName(model.getLocList().get(0));
        mover = model.getLocByName(model.getLocList().get(1));
    }

    @AfterClass(alwaysRun = true)
    public static void tearDown() throws Exception
    {
        if (sandbox != null) sandbox.close();
    }

    // ---------------------------------------------------------------- how far the tail reaches

    /** The train, the measured run in to its berth, the measured track behind that, and whether the tail is on it. */
    @DataProvider(name = "tails")
    public static Object[][] tails()
    {
        return new Object[][] {
            {"longer than its lead-in", 4, 1, 5, true,
                "a train of 4 with 1 unit of lead-in does not reach the track beyond it. That is Adam's"
                + " BottomMainB case exactly: it protrudes past the switch, and the edge past the switch"
                + " has to be blocked or the next train routes straight into it"},
            {"shorter than its lead-in", 1, 4, 5, false,
                "a train of 1 in 4 units of lead-in reaches past it, so this rule blocks track no train is"
                + " anywhere near - and the case above passes for no reason"},
            {"exactly its lead-in", 4, 4, 5, false,
                "a train that exactly fills its lead-in was taken to reach past it. Off by one at the"
                + " boundary blocks a whole extra section on every correctly measured layout"},
            {"up to unmeasured track", 9, 1, 0, false,
                "an unmeasured segment was counted as though its length were known. Adam: \"if no length"
                + " specified, just stop there - only segments with a positive length are determinate\""},
        };
    }

    /** The tail covers its lead-in always, and the track beyond only where the train is longer and that is measured. */
    @Test(dataProvider = "tails")
    public void testTheTailReachesAsFarAsTheTrainIsLong(String tail, int train, int leadIn, int behind, boolean reaches,
        String broken) throws Exception
    {
        Layout layout = aTrainAtTheBerth(train, leadIn, behind);

        Map<Edge, Locomotive> covered = layout.edgesCoveredByStandingTrains();

        assertTrue(covered.containsKey(layout.getEdge("NEAR", "BERTH")),
            "the track the train is standing on the end of is not covered at all");

        assertEquals(covered.containsKey(layout.getEdge("FAR", "NEAR")), reaches, broken);
    }

    /**
     * And the covered track is not routed over, which is the point of computing it (ruling 1).
     *
     * A -> B -> C -> D, straight, since a junction behind the train stops the walk by design: the train at D lies back
     * over C -> D and B -> C, and the other is asked to run to C, which is free.  The same route is asked again with a
     * train that does not protrude, since a refusal is only evidence when the route is allowed without its cause.
     */
    @Test
    public void testAPathOverCoveredTrackIsRefused() throws Exception
    {
        assertFalse(mayRunUpBehindATrainOf(4),
            "another train was cleared to run over track a standing train is protruding across. The"
            + " points either side are technically unoccupied, which is exactly why the EDGES have to"
            + " carry it (Adam's ruling 1)");

        assertTrue(mayRunUpBehindATrainOf(1),
            "the identical route is refused even when nothing protrudes across it, so the refusal"
            + " above says nothing about covered track");
    }

    private static boolean mayRunUpBehindATrainOf(int length) throws Exception
    {
        Layout layout = TrackPlan.on(model, SENSORS).stations("A", "C", "D").plain("B")
            .rail("A", "B", 5).rail("B", "C", 5).rail("C", "D", 1)
            .stands(standing, length, "D").stands(mover, 1, "A").layout();

        return layout.isPathClear(TrackPlan.path(layout, "A", "B", "C"), mover, false);
    }

    /**
     * A tail blocks the rail in BOTH directions, because a tail is not directional: one piece of rail is often two
     * `Edge`s, and a train lying across it fouls it whichever way traffic runs (`behaviour/tail.md` 5c).
     */
    @Test
    public void testATailBlocksTheRailInBothDirections() throws Exception
    {
        Layout layout = TrackPlan.on(model, SENSORS).stations("FAR", "NEAR", "BERTH")
            .rail("FAR", "NEAR", 5).rail("NEAR", "FAR", 5).rail("NEAR", "BERTH", 1)
            .stands(standing, 4, "BERTH").layout();

        Map<Edge, Locomotive> covered = layout.edgesCoveredByStandingTrains();

        assertTrue(covered.containsKey(layout.getEdge("NEAR", "BERTH")), "control: the lead in is not covered at all");

        boolean outward = covered.containsKey(layout.getEdge("FAR", "NEAR"));
        boolean backward = covered.containsKey(layout.getEdge("NEAR", "FAR"));

        assertTrue(outward || backward, "control: neither direction of the rail behind is covered");

        assertTrue(outward && backward,
            "the tail covers only one direction of a rail it is lying across, so a train routed the"
            + " other way over the same metal is cleared to run into it. A tail is not directional"
            + " (VAL8-A1)");
    }

    /**
     * A tail blocks every copy of the rail it lies on - the rail into a square's turning copy as well as into its plain
     * copy.  `isPathClear` must refuse both, or a train could be sent onto the turning copy of a square another train's
     * tail lies across while the diagram shows it gray (OB-280).
     *
     * MUTATION: take the by-place test out of `isPathClear` and this fails.
     */
    @Test
    public void testATailBlocksEveryCopyOfTheRailItLiesOn() throws Exception
    {
        // The same metal under the rails into both copies; three units at the berth, come in over the plain one.
        Layout layout = TrackPlan.on(model, SENSORS).stations("BEFORE", "BERTH").square("P-square", "PLAIN", "TURNING")
            .over("BEFORE", "PLAIN", "S", "q1", 1, "P", 1)
            .over("BEFORE", "TURNING", "S", "q1", 1, "P", 1)
            .over("PLAIN", "BERTH", "S", "s1", 1, "S", 1)
            .arrived(standing, 3, "S", "BEFORE", "PLAIN", "BERTH").stands(mover, 1, "BEFORE").layout();

        assertEquals(layout.placesCoveredByStandingTrains().get("P"), standing,
            "precondition: the standing train's tail does not lie over the square, so nothing below is about a tail");

        assertFalse(layout.isPathClear(TrackPlan.path(layout, "BEFORE", "PLAIN"), mover),
            "control: the rail the tail was walked along is not refused either");

        assertFalse(layout.isPathClear(TrackPlan.path(layout, "BEFORE", "TURNING"), mover),
            "a train was cleared onto the turning copy of a square another train's tail lies across - the same metal"
            + " as the rail that is refused, and drawn grey (OB-280: the grey is what routing refuses)");
    }

    // ---------------------------------------------------------------- the square the train stands on

    /**
     * A train turned where it stands and re-stood on the other arrival's copy spends the square it stands on first, as
     * it does everywhere (OB-278): unless the square is spent the tail reaches one square too far back, over a switch.
     *
     * MUTATION: stop the walk spending the standing square on that rail and this fails (the track behind is claimed).
     * Without `places.put(own, loc)` it stays green: the walk from the copy it came in by claims the square too (OB-739).
     */
    @Test
    public void testATurnedTrainSpendsTheSquareItStandsOn() throws Exception
    {
        // On a row, W and E either side of the square X, whose block is its own place as the build writes both: the walk
        // spends a place as the square it stands on only when it can tell that it is.
        TrackPlan row = TrackPlan.on(model, SENSORS).stations("W", "E").square("X", "X FROM E", "X FROM W")
            .at(0, 0, "W").at(1, 0, "X FROM E", "X FROM W").at(2, 0, "E")
            .over("E", "X FROM E", "E", "e1", 1, "X", 2).over("X FROM E", "W", null, "w1", 1, "W", 1)
            .over("W", "X FROM W", "W", "w1", 1, "X", 2).over("X FROM W", "E", null, "e1", 1, "E", 1);

        // THE CONTROL: on the copy it arrived at from the west, a two-unit train fits on the two-unit square.
        Map<String, Locomotive> claimed = row.arrived(standing, 2, "W", "X FROM W").layout().placesCoveredByStandingTrains();

        assertEquals(claimed.get("X"), standing, "control: the train does not claim the square it stands on");
        assertFalse(claimed.containsKey("w1"), "control: a train that fits on its square claims track behind it");

        row.layout().getPoint("X FROM W").setLocomotive(null);

        // TURNED, AND RE-STOOD ON THE OTHER ARRIVAL'S COPY with the side it came in by - as the idle drain leaves it.
        claimed = row.arrived(standing, 2, "W", "X FROM E").layout().placesCoveredByStandingTrains();

        assertEquals(claimed.get("X"), standing, "a train turned on its square does not claim the square it stands"
            + " on: the walk took the rail running away from its copy and never put the square into the places (AUT-C3)."
            + "  Claimed: " + claimed.keySet());

        assertFalse(claimed.containsKey("w1"), "a two-unit train turned on a two-unit square claims the track"
            + " behind it: the walk took the rail running away from its copy, whose places begin after the square it"
            + " stands on, and that square was never spent (OB-278: the square a train stands on is spent first)."
            + "  Claimed: " + claimed.keySet());
    }

    /**
     * A train with no recorded side, on a square emitted as one Point, spends that square first like every other
     * (OB-278).
     *
     * MUTATION: let the fork rule keep the first rail it meets again and this fails.
     */
    @Test
    public void testATrainOnASquareEmittedOnceSpendsItFirst() throws Exception
    {
        // No block, and no side recorded: placed by hand and not asked, or answered Not Known.
        Layout layout = TrackPlan.on(model, SENSORS).stations("NEIGHBOR", "END")
            .over("NEIGHBOR", "END", null, "t1", 1, "END-square", 2)
            .over("END", "NEIGHBOR", null, "t1", 1, "NEIGHBOR-square", 1)
            .stands(standing, 2, "END").layout();

        Map<String, Locomotive> claimed = layout.placesCoveredByStandingTrains();

        assertEquals(claimed.get("END-square"), standing, "a train standing on a square emitted once does not claim the"
            + " square it stands on.  Claimed: " + claimed.keySet());

        assertFalse(claimed.containsKey("t1"), "a two-unit train on a two-unit square emitted once claims the"
            + " track behind it: the walk took the rail leaving its square, whose places begin after it, and the"
            + " square was never spent (TDY2-C5; OB-278: the square a train stands on is spent first).  Claimed: "
            + claimed.keySet());
    }

    /**
     * The tail's first step takes the rail from the neighbor's plain copy, not its turning twin.  Both come in by the
     * same side and `getNeighborsAndIncoming` sorts them by name; the turning copy (", reverse") sorts first when the
     * plain heading is southbound or westbound, and from it every rail leads back, so a walk that took it would not
     * claim N's square.  The twin is named to sort first; the control names it to sort last.
     *
     * MUTATION: take the first arriving rail again, and this fails.
     */
    @Test
    public void testTheFirstStepTakesThePlainCopyOverItsTurningTwin() throws Exception
    {
        assertTrue(claimsPastTheNeighbor("N (zz, reverse)"), "control: with the turning twin"
            + " sorting after the plain copy, a five-unit train does not claim the neighbour's square and the rail beyond"
            + " it - the fixture is not the case");

        assertTrue(claimsPastTheNeighbor("N (northbound, reverse)"), "a train standing past a"
            + " square trains may turn at claims neither that square nor the rail beyond it when the square's turning copy"
            + " sorts before its plain one: the tail's first step took the rail from the turning copy, from which every"
            + " rail leads back (AUT3-C3)");
    }

    /**
     * M north of N, N north of D, and a five-unit train at D that came down from M through N's plain copy: whether N's
     * square and the rail from M are both claimed.  The twin is the copy a train turns around on, built as a terminus.
     */
    private static boolean claimsPastTheNeighbor(String twin) throws Exception
    {
        String plain = "N (southbound)";

        Layout layout = TrackPlan.on(model, SENSORS).plain("M", plain).stations(twin, "D").block("N", plain, twin)
            .at(0, 0, "M").at(0, 1, plain, twin).at(0, 2, "D")
            .over("M", plain, "N", "m1", 1, "N", 1)
            .over(plain, "D", "N", "d1", 1, "D", 1)
            .over(twin, "D", "N", "d1", 1, "D", 1)
            .arrived(standing, 5, "N", "M", plain, "D").layout();

        layout.getPoint(twin).setTerminus(true);

        Map<String, Locomotive> claimed = layout.placesCoveredByStandingTrains();

        return claimed.get("N") == standing && claimed.get("m1") == standing;
    }

    // ---------------------------------------------------------------- which side it came in by

    /**
     * The railway writes down which way a train came in, as it arrives (Adam: **"yes, auto write it."**).  Afterwards
     * nothing about a standing train says it: facing points the way it will LEAVE.
     *
     * **Checked as an ordering, not only as a value.**  `executePathInternal` turns the train round a few lines below
     * this write, and turning it does not move its carriages: the side recorded AFTER the reversal would be the way it
     * is about to depart, and a run with no reversal would not show it.
     */
    @Test
    public void testTheArrivalRecordsWhichWayTheTrainCameIn() throws Exception
    {
        String run = SourceOf.declaration("private boolean executePathInternal(").replaceAll("\\s+", " ");

        assertTrue(run.contains(
            "arrived.setArrivedFrom(owner.standingTrains().entrySideOf(path.get(path.size() - 1), arrived));"),
            "the arrival no longer records which way the train came in, so nothing knows where any"
            + " tail lies until somebody sets it by hand");

        // AND IT IS THE SAME RULE THE WALK READS BACK (OB-182).  The walk and the operator doors share `entrySideOf`,
        // not `sideTowards`, which names where the neighboring POINT lies: a reduced run turns corners, so on a curve
        // that is not the side the track comes in by.
        assertTrue(SourceOf.allCode().replaceAll("\\s+", " ").contains("String cameInBy = entrySideOf(candidate, here);"),
            "the tail walk works out the arrival side its own way again, so it can disagree with what"
            + " the arrival wrote - and on a curve it will, which blocks nothing while looking correct");

        int written = run.indexOf("arrived.setArrivedFrom(");
        // The turn, which asks whether its railway is still the current one after the pause before it
        int turned = run.indexOf("if (stillThisRailway) loc.switchDirection()");

        assertTrue(turned > written,
            "the arrival side is recorded AFTER the train is turned around. Turning it does not move"
            + " its carriages, so that records the side it is about to depart by - which is the"
            + " mistake arrivedFrom exists to end");

        assertTrue(run.contains("path.get(0).getStart().setArrivedFrom(null);"),
            "the square the train left keeps its arrival side, so the track behind an empty platform"
            + " stays blocked by a train that drove away from it - and only a rebuild clears it");
    }

    /** And the sides themselves, which `sideTowards` works out from where the points lie. */
    @Test
    public void testTheRecordedSideIsTheOneTheTrainCameFrom() throws Exception
    {
        Layout layout = TrackPlan.on(model, SENSORS).stations("WEST", "EAST", "SOUTH")
            .at(0, 0, "WEST").at(10, 0, "EAST").at(0, 10, "SOUTH").layout();

        assertEquals(sideTowards(layout, "EAST", "WEST"), "W",
            "a point at x=0 is not west of one at x=10, so every arrival side on this railway would"
            + " be recorded back to front");

        assertEquals(sideTowards(layout, "WEST", "EAST"), "E", "and the other way about");

        assertEquals(sideTowards(layout, "WEST", "SOUTH"), "S",
            "a point at y=10 is not south of one at y=0. Y grows downwards on the diagram, and getting"
            + " this the wrong way round puts every tail on the wrong side of its train");
    }

    private static String sideTowards(Layout layout, String from, String to)
    {
        return layout.sideTowards(layout.getPoint(from), layout.getPoint(to));
    }

    /**
     * A terminus forces the answer, so nothing is asked, on a square marked as one trains may turn at too: *"if the
     * station is a terminus, there is only one forced option."*  A dialog would have to be shown on something, and there
     * is no parent here.
     */
    @Test
    public void testATerminusForcesTheArrivalSide() throws Exception
    {
        Layout layout = TrackPlan.on(model, SENSORS).stations("BUFFER", "APPROACH")
            .at(10, 0, "BUFFER").at(0, 0, "APPROACH").line("APPROACH", "BUFFER").layout();

        assertEquals(sideRecordedAt(layout.getPoint("BUFFER"), layout, "E", true), "W",
            "a terminus with one way in did not force the arrival side, so the operator is being asked"
            + " a question with a single possible answer");
    }

    /**
     * An ordinary station assumes the train drove in forwards: *"otherwise, assume arrived from to be the opposite of
     * their facing on normal stations."*
     */
    @Test
    public void testAnOrdinaryStationAssumesTheOppositeOfFacing() throws Exception
    {
        // Two ways in, so the answer is not forced, and not one trains turn at, so it is not asked either.
        Layout layout = TrackPlan.on(model, SENSORS).stations("WEST", "MIDDLE", "EAST")
            .at(0, 0, "WEST").at(10, 0, "MIDDLE").at(20, 0, "EAST").line("WEST", "MIDDLE", "EAST").layout();

        Point middle = layout.getPoint("MIDDLE");

        assertEquals(sideRecordedAt(middle, layout, "E", false), "W",
            "a train facing east on an ordinary station was not assumed to have come from the west,"
            + " so its tail is being put in front of it");

        assertEquals(sideRecordedAt(middle, layout, "W", false), "E", "and the other way about");

        assertNull(sideRecordedAt(middle, layout, null, false),
            "a facing nobody has set was turned into an arrival side anyway, which blocks track on"
            + " no evidence at all");
    }

    /** The side a train placed here by hand is recorded as come in by, with nobody to ask. */
    private static String sideRecordedAt(Point square, Layout layout, String facing, boolean mayReverse)
    {
        return ArrivalSidePrompt.forPlacement(layout, square, facing, mayReverse, null, null);
    }

    /**
     * And the sides offered are the ones the railway has, not the four compass points: an answer about a side with no
     * track teaches the operator that the setting does nothing.
     */
    @Test
    public void testOnlyTheSidesWithTrackAreOffered() throws Exception
    {
        // One edge in, one out: a tail is not directional, so both count.
        Layout layout = TrackPlan.on(model, SENSORS).stations("WEST", "MIDDLE", "NORTH")
            .at(0, 10, "WEST").at(10, 10, "MIDDLE").at(10, 0, "NORTH").line("WEST", "MIDDLE", "NORTH").layout();

        List<String> sides = ArrivalSidePrompt.sidesOf(layout, layout.getPoint("MIDDLE"));

        assertTrue(sides.contains("W"), "the westward neighbour is not offered: " + sides);

        assertTrue(sides.contains("N"),
            "the northward neighbour is not offered, so an OUTGOING edge is being ignored - and a tail"
            + " lies across that rail whichever way traffic runs: " + sides);

        assertEquals(sides.size(), 2,
            "sides with no track at all are being offered, so the operator can record a tail on rail"
            + " that does not exist: " + sides);
    }

    /**
     * `wouldAsk` answers exactly when the prompt would ask.  The paste door abandons a placement when the question
     * came back null AND the prompt would have asked one: null also means "no side to choose" or "could not show the
     * dialog".  `return mayReverse;` restores the defect with every other test green: a square with several sides
     * asks and one with fewer does not, whatever the mark says.
     */
    @Test
    public void testWouldAskAgreesWithWhatThePromptDoes() throws Exception
    {
        // A through point with track either side, a real choice, and a dead end, which answers itself.
        Layout layout = TrackPlan.on(model, SENSORS).stations("WEST", "MIDDLE", "EAST", "BUFFER")
            .at(0, 0, "WEST").at(10, 0, "MIDDLE").at(20, 0, "EAST").at(30, 0, "BUFFER")
            .line("WEST", "MIDDLE").line("EAST", "MIDDLE").line("EAST", "BUFFER").layout();

        Point middle = layout.getPoint("MIDDLE");
        Point buffer = layout.getPoint("BUFFER");

        int sidesInTheMiddle = ArrivalSidePrompt.sidesOf(layout, middle).size();
        int sidesAtTheBuffer = ArrivalSidePrompt.sidesOf(layout, buffer).size();

        assertTrue(sidesInTheMiddle > 1,
            "the through point offers " + sidesInTheMiddle + " arrival sides, so there is nothing to"
            + " choose between and the asking half below cannot be exercised");

        assertTrue(sidesAtTheBuffer <= 1,
            "the dead end offers " + sidesAtTheBuffer + " arrival sides, so the not-asking half below"
            + " cannot be exercised");

        assertFalse(ArrivalSidePrompt.wouldAsk(layout, middle, false, null),
            "a square the operator has not marked as one trains may turn at is never asked about - the"
            + " side is assumed from the facing. Answering true here makes the paste door abandon"
            + " placements onto ordinary track");

        assertTrue(ArrivalSidePrompt.wouldAsk(layout, middle, true, null),
            "a marked square with several arrival sides is exactly the case the question exists for,"
            + " and wouldAsk says it would not be asked - so a dismissal there is read as \"nothing to"
            + " record\" and the paste goes ahead against the operator (VAL9-B4)");

        assertFalse(ArrivalSidePrompt.wouldAsk(layout, buffer, true, null),
            "a marked square with one way in or none has no question to put, and saying otherwise"
            + " refuses every paste onto it - silently and permanently, which is IND9-B5 restored");

        assertFalse(ArrivalSidePrompt.wouldAsk(layout, null, true, null),
            "a null point must not be reported as askable");
    }

    // ---------------------------------------------------------------- the redraw

    /**
     * MOVING A TRAIN CHANGES THE COVERED SET, WHICH IS WHAT THE DIAGRAM HAS TO REDRAW (OB-180).  The redraw
     * (`CoveredTrackView.workOutCoveredTrack`) needs a window; what does not is that moving a train leaves a NON-EMPTY
     * difference between the old set and the new one, else the redraw would repaint nothing with every test green.
     *
     * MUTATION: making the walk keep the departed train's edges fails the second assertion.
     */
    @Test
    public void testMovingATrainLeavesTheOldTrackToBeRedrawn() throws Exception
    {
        Layout layout = aTrainAtTheBerth(4, 1, 5);

        Set<Edge> before = new HashSet<>(layout.edgesCoveredByStandingTrains().keySet());

        assertTrue(before.containsAll(Arrays.asList(layout.getEdge("NEAR", "BERTH"), layout.getEdge("FAR", "NEAR"))),
            "the train is not covering the track behind it to begin with, so moving it away cannot"
            + " show anything about what stops being covered");

        // AWAY, by the door the operator uses: the same call the paste makes.
        layout.moveLocomotive(null, "BERTH", true);

        Set<Edge> after = new HashSet<>(layout.edgesCoveredByStandingTrains().keySet());

        assertTrue(after.isEmpty(),
            "track is still reported as covered with no train standing anywhere - so the diagram would"
            + " be right to stay grey, and OB-180 is not about redrawing at all");

        before.removeAll(after);

        assertFalse(before.isEmpty(),
            "moving the train away left the covered set unchanged, so there is nothing for the"
            + " diagram to redraw and the squares behind where it used to stand stay grey forever"
            + " (OB-180). The locomotive is " + standing.getName());
    }

    /**
     * And the refresh redraws exactly that difference, in both directions.  Read from the source, since the redraw
     * needs a window and live tiles: the previous set is kept, the two are compared, and the labels that changed
     * re-apply the wash.  BOTH marks (covered and blocked) go through this one comparison, since they do not move
     * together (starting autonomy changes every blocked square and no covered one).
     */
    @Test
    public void testTheRefreshRedrawsWhatChanged() throws Exception
    {
        assertTrue(SourceOf.declaration("    void workOutCoveredTrack()")
            .contains("repaintTheWashWhereItChanged(was, this.coveredTrack, wasBlocked, this.blockedTrack)"),
            "the covered set is recomputed and nothing is redrawn, so a train that moves leaves the"
            + " track behind where it used to be greyed until an unrelated repaint clears it (OB-180)");

        String redraw = SourceOf.declaration("    public void repaintTheWashWhereItChanged(");

        // Both marks are compared by one helper, asked once for each.
        String diff = SourceOf.plain(SourceOf.declaration(
            "java.util.Set<org.traincontrol.automationui.TileGraph.TileKey> squaresWhoseRoadsChanged("));

        assertTrue(redraw.contains("changed = squaresWhoseRoadsChanged(before, now)"),
            "the covered squares are no longer compared road by road, so a train that moves leaves its line behind");

        // THE UNION, THEN WHAT DID NOT CHANGE TAKEN BACK OUT (MT-309): a square can stay covered while what it draws
        // changes (the covered set maps a square to the ROADS a train lies across), so the redraw walks the union of
        // the two sets and drops the squares whose answer is the same, not the plain symmetric difference.
        assertTrue(diff.contains("changed.addAll(now.keySet())"),
            "the redraw no longer walks both sets, so one of the two directions is not being"
            + " repainted - either the mark is not put on, or it is not taken off");

        assertTrue(diff.contains("if (then == null ? after == null : then.equals(after)) key.remove()"),
            "the redraw repaints every square in either set rather than the ones that changed, which"
            + " is the whole-diagram repaint the targeted one exists to avoid (MT-334)");

        // AND THE GRAY IS DIFFED IN THE SAME PASS, both directions, BY ROAD (OB-208): a double curve on a covered edge
        // fades only its arc, so a square can stay gray while what it fades changes; compared as the line is.
        assertTrue(diff.contains("new HashSet<>(was.keySet())"),
            "the grey diff no longer starts from the old set, so a square that has stopped being blocked"
            + " is not redrawn - the grey stays on track nothing blocks, on every square once a train moves");

        assertTrue(redraw.contains("changed.addAll(squaresWhoseRoadsChanged(greyBefore, greyAfter))"),
            "the grey diff does not add a square whose blocked roads changed, in either direction");

        assertTrue(redraw.contains("label.refreshCoveredMark()"),
            "nothing asks the tiles to re-apply the wash, so the set changed and the screen did not");

        assertTrue(SourceOf.occurrences("public void refreshCoveredMark()") == 1,
            "the label cannot re-apply its wash without a full rebuild - and a full rebuild through"
            + " updateImage(true) would flash every signal and switch it touched");
    }

    // ---------------------------------------------------------------- the railway

    /** A straight run, FAR -> NEAR -> BERTH, with a train of this length at the berth; 0 leaves a rail unmeasured. */
    private static Layout aTrainAtTheBerth(int length, int leadIn, int behind) throws Exception
    {
        return TrackPlan.on(model, SENSORS).plain("FAR", "NEAR").stations("BERTH")
            .rail("FAR", "NEAR", behind).rail("NEAR", "BERTH", leadIn).stands(standing, length, "BERTH").layout();
    }
}
