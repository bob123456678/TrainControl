package core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import support.TileLengths;
import support.TrackPlan;

/**
 * The length guards, on the real railway, with lengths set deliberately small.
 *
 * Adam, 2026-09-06: **"For testing, it should be 1 between BottomMainA and BottomMainPost, and 1
 * between BottomMainA and TunnelLongPark.  Therefore, the route should be refused.  In your tests,
 * these are the types of setups I want you to set up.  It may not be realistic, but it will allow us
 * whether the guards work correctly."**
 *
 * A different instrument from `core.testLengthRulesUnderRandomLayouts`, which checks the rules against the spec on
 * shapes nobody drew: a rule can be perfect on a chain of synthetic points and never fire on the railway Adam
 * operates, where almost nothing carries a length.  So the lengths are set here, down until the guard has to fire, and
 * a refusal can only come from the measurement.
 *
 * On a copy of `test/layouts/live-snapshot` (OB-111), with the train put where it is wanted: where Adam's trains stand
 * is not the subject.
 */
public class testTheLengthGuardsOnTheRealLayout
{
    /** BottomMainA, where the claim about his two one-unit segments stands 75 407 DB. */
    private static final TileKey BOTTOM_MAIN_A = new TileKey("1 - Main", 20, 12);

    /** BottomMainB, where every other claim stands its train: the platform whose approach the snapshot measures. */
    private static final TileKey BOTTOM_MAIN_B = new TileKey("1 - Main", 20, 13);

    /** The last unswitched square before BottomMainPost.  Adam: *"I see no tracks with a defined length except for 22,7."* */
    private static final TileKey TWENTY_TWO_SEVEN = new TileKey("1 - Main", 22, 7);

    private static support.Scenario scenario;
    private static AutonomySession session;

    /** The setup each claim starts from: his, with no station's maximum. */
    private static JSONObject asOpened;

    /** The train this class asks with (Adam: *"generate trains programmatically in the tests"*). */
    private static Locomotive ourTrain;

    /** The lengths his own trains had that a claim borrowed, given back after it. */
    private static final Map<Locomotive, Integer> BORROWED = new LinkedHashMap<>();

    @BeforeClass
    public static void setUp() throws Exception
    {
        scenario = support.Scenario.open("live-snapshot");
        session = scenario.getSession();

        // A new locomotive cannot reverse, which is the train these claims were measured with.
        ourTrain = scenario.newTrain("length guard probe", 61);
        ourTrain.setReversible(false);

        // AND NO STATION'S SIZE.  Every station has a maximum train length, and `whyTooLongForThisRoute` asks that
        // first, so every claim below would be about the number typed on the station.  This class is about the TRACK:
        // the lengths it sets are the only thing that may decide.
        session.lengths().clearEveryMaxTrainLength();

        asOpened = session.getStore().snapshotSetup();

        int edges = session.getReducer().getEdges().size();

        assertTrue(edges > 50,
            "only " + edges + " edges were derived from the sample diagram. The railway is in"
            + " fragments and nothing below can be routed anywhere - which reads as \"the guard"
            + " refused it\" and is nothing of the kind");
    }

    @AfterMethod(alwaysRun = true)
    public static void putTheSetupBack() throws Exception
    {
        BORROWED.forEach((train, was) -> train.setTrainLength(was == null ? 0 : was));
        BORROWED.clear();

        session.getStore().restoreSetup(asOpened);
        session.rebuild();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDown()
    {
        if (scenario != null) scenario.close();
    }

    // ---------------------------------------------------------------- the one unit at 22,7

    /**
     * ONE TILE, THREE MEASUREMENTS: unmeasured is offered, 22,7 at one refuses a nine-unit train, at nine it is
     * offered.
     *
     * Adam: **"Make sure you add a test case to confirm this pathing IS possible if no
     * lengths are set anywhere, and if those lengths are set to 9."**  `1 - Main:22,7` is the last unswitched square
     * before BottomMainPost, so its measure is the room a train has coming to rest there.
     *
     * MUTATION: `>=` for `>` at `TrainFit.whyTooLongForThisRoute` fails the third case; widening the comparison by any
     * constant fails the second.
     */
    @Test
    public void testTheOneUnitAtTwentyTwoSevenDecidesBottomMainPost() throws Exception
    {
        ourTrain.setTrainLength(9);

        List<String> unmeasured = offeredWithTheTightSquaresAt(0);
        List<String> atOne = offeredWithTheTightSquaresAt(1);
        List<String> atNine = offeredWithTheTightSquaresAt(9);

        assertTrue(reaches(unmeasured, "BottomMainPost"),
            "with nothing measured anywhere, BottomMainPost is not offered to a nine-unit train - so"
            + " the guard is refusing on the ABSENCE of a measurement, which makes every unmeasured"
            + " layout unusable and is what Adam's \"generally, allow it\" forbids. Offered: "
            + unmeasured);

        assertFalse(reaches(atOne, "BottomMainPost"),
            "one unit of room at BottomMainPost still admits a nine-unit train. It comes to rest eight"
            + " units across the switch behind it, which is the state Adam's covered-track rule already"
            + " refuses to route anything else over. Offered: " + atOne);

        assertTrue(reaches(atNine, "BottomMainPost"),
            "nine units of room REFUSED a nine-unit train, so exactly-fits is being refused and every"
            + " berth measured to the train that lives in it becomes unusable - Adam: \"that should be"
            + " the minimum acceptable length\". Offered: " + atNine);
    }

    /**
     * And the control: the same one unit of room, a train that fits, is still welcome.  Without this the refusal above
     * passes on a railway that offers BottomMainPost to nobody.
     */
    @Test
    public void testAOneUnitTrainIsStillAdmittedToTheOneUnitBerth() throws Exception
    {
        ourTrain.setTrainLength(1);

        List<String> offered = offeredWithTheTightSquaresAt(1);

        assertTrue(reaches(offered, "BottomMainPost"),
            "a ONE-unit train is refused a berth measured at one unit, so the refusal in the test above"
            + " says nothing about lengths - it says this berth is closed to everybody, which is a"
            + " different fault and would hide the guard entirely. Offered: " + offered);
    }

    /**
     * Turn the measurements up and the same long train becomes welcome again.  The whole-railway form of the control,
     * but **not the same claim**: measuring every TILE at one unit does not make every SECTION one unit (the run into
     * RampDown is eighteen tiles), so this asserts it of the berth whose approach really is short;
     * `core.testALongTrainIsOfferedNothingOnAOneUnitRailway` makes the every-section claim on `single-switch`.
     */
    @Test
    public void testTheSameTrainIsAdmittedOnceThereIsRoom() throws Exception
    {
        ourTrain.setTrainLength(9);

        TileLengths.measureEveryTileAs(session, 1);

        List<String> whenTight = offeredFromBottomMainB();

        TileLengths.measureEveryTileAs(session, 50);

        List<String> whenRoomy = offeredFromBottomMainB();

        assertFalse(reaches(whenTight, "BottomMainPost"),
            "the nine-unit train was admitted to BottomMainPost with every tile on its approach"
            + " measured at one unit. Offered: " + whenTight);

        assertTrue(reaches(whenRoomy, "BottomMainPost"),
            "the same train is refused BottomMainPost even with fifty units in every tile, so the guard"
            + " is refusing for a reason that has nothing to do with length and the test above passes"
            + " for that reason too. Offered: " + whenRoomy);
    }

    /**
     * A nine-unit train is offered RampDown, past the one unit at 22,7 that it only drives through (MT-333): a square a
     * train only passes is not judged for room.  The route comes from `bfs`, and edge counts are asserted rather than
     * names, since the road taken varies with what is measured.
     *
     * MUTATION: removing `if (!comesToRest) continue;` from `TrainFit.whyTooLongForThisRoute` refuses RampDown and
     * fails the offer assertion.
     */
    @Test
    public void testRampDownIsOfferedPastTheOneUnitItOnlyPasses() throws Exception
    {
        ourTrain.setTrainLength(9);

        assertTrue(reaches(offeredWithTheTightSquaresAt(1), "RampDown"),
            "RampDown is refused to a nine-unit train standing at BottomMainB with 22,7 measured at one unit."
            + "  The route only PASSES BottomMainPost, where that unit is, and stops at RampDown, which nothing"
            + " bounds.  Adam, MT-333, 2026-09-14: 'this switch blocking should only affect berthes'");

        // THE ROUTE STILL HAS THE SHAPE THE REASONING ABOVE DESCRIBES, so it is the length rule that decides it and not
        // the graph having changed underneath this test.
        Layout built = scenario.build();

        List<Edge> route = null;

        for (Point rampDown : pointsNamed(built, "RampDown"))
        {
            if (route == null) route = built.bfs(aloneAtBottomMainB(built, ourTrain), rampDown, null);
        }

        assertNotNull(route,
            "there is no route at all from BottomMainB to RampDown any more, so this test is recording"
            + " an offer that the geometry makes moot and the reasoning above is about track that no"
            + " longer connects");

        assertEquals(route.get(0).getEnd().getName().split(" ")[0], "BottomMainPost",
            "the route from BottomMainB to RampDown no longer starts by running to BottomMainPost, so"
            + " the tile at 22,7 is somewhere else on it and the reasoning above does not hold. It"
            + " runs: " + route);

        assertEquals(route.get(0).getRoomAtTheEnd(), 1,
            "the first edge of the route measures " + route.get(0).getRoomAtTheEnd() + " units after"
            + " its last switch rather than the one unit at 22,7, so that tile is not where this test"
            + " believes it is");

        // AND THE BERTH'S OWN APPROACH HAS NOTHING TO BOUND IT WITH, which makes this a test of the route rather than of
        // the destination.
        Edge last = route.get(route.size() - 1);

        assertFalse(last.crossesASwitch(),
            "the last edge into RampDown crosses a switch now, so it DOES bound where the train may"
            + " come to rest and the offer above is a question about the berth rather than about 22,7."
            + " That is a different railway from the one this test was measured on");

        assertEquals(last.getLength(), 0,
            "the last edge into RampDown is measured at " + last.getLength() + " units, so the snapshot"
            + " has grown a measurement on it and the \"then nothing\" in Adam's ruling is no longer"
            + " true of it");

        // SWITCHES IN BETWEEN: why a walk back from the berth never reaches 22,7.
        assertTrue(route.stream().skip(1).anyMatch(Edge::crossesASwitch),
            "there is no switch anywhere between BottomMainPost and RampDown, so the berth walk would"
            + " have run all the way back and 22,7 would have bound the berth even under the old rule."
            + " It runs: " + route);

        assertNull(TrainFit.measuredRoomAtTheEndOf(route, ourTrain),
            "the berth walk now measures " + TrainFit.measuredRoomAtTheEndOf(route, ourTrain) + " units"
            + " at RampDown where it used to decline to judge, so the offer above depends on the"
            + " destination and this test would no longer be about the square the train only passes");

        // AND THE RULE ITSELF GIVES NO REASON, so the offer above is the room rule's answer and not luck.
        assertNull(TrainFit.whyTooLongForThisRoute(route, ourTrain),
            "the room rule refuses the route to RampDown: '" + TrainFit.whyTooLongForThisRoute(route, ourTrain)
            + "' - it is still judging BottomMainPost, a square the train only passes");

        // AND ADAM'S TWO CASES: unmeasured and at nine, the route is offered again.
        assertTrue(reaches(offeredWithTheTightSquaresAt(0), "RampDown"),
            "with no lengths set anywhere, RampDown is not offered - Adam asked for this case by name,"
            + " and his ruling of 2026-09-09 is explicit that the route rule applies \"only if lengths"
            + " are specified\"");

        assertTrue(reaches(offeredWithTheTightSquaresAt(9), "RampDown"),
            "with the snapshot's three tiles measured at nine, RampDown is not offered - Adam asked for"
            + " this case by name, and nine units of room holds a nine-unit train");
    }

    // ---------------------------------------------------------------- his own trains, where they stand

    /**
     * TunnelLongPark refuses this train at every measurement (two units of room or eight), so the refusal is not the
     * length: it is authored as a place trains must turn (MT-309).  If this ever passes, find the rule that stopped
     * applying.
     */
    @Test
    public void testTunnelLongParkIsRefusedForReasonsOtherThanLength() throws Exception
    {
        Locomotive train = borrowed("75 407 DB", 4);

        // AMPLE ROOM EVERYWHERE.  If length were the reason, this would admit it.
        TileLengths.measureEveryTileAs(session, 8);

        assertFalse(reaches(offered(train), "TunnelLongPark"),
            "TunnelLongPark now admits " + train.getName() + " with every tile measured at eight."
            + " It refused at two and at eight when this was measured, so something other than"
            + " the length was refusing - find out which rule stopped applying before deleting"
            + " this line");
    }

    /**
     * EXACTLY FITS IS ADMITTED, and one unit more is not, on a berth this railway really offers.
     *
     * Adam: **"if we made both lengths 4, would it then be accepted?  That should be the minimum
     * acceptable length"**.  The guard agrees in code (`>` refuses, so four into four is admitted); this is the
     * behavioral half.
     *
     * It names no tile, room or berth, each of which goes stale: it searches for a destination the railway offers once
     * measured wide, reads the room back, and asserts the boundary there.
     *
     * MUTATION: `>=` in place of `>` at the guard leaves no berth where exactly-fits is offered.
     */
    @Test
    public void testExactlyFitsIsAdmittedAndOneMoreIsNot() throws Exception
    {
        // A SHORT TRAIN AND A WIDE RAILWAY, so that whatever is offered is offered because it fits rather than because
        // nothing was measured.
        Locomotive train = borrowed("75 407 DB", 1);

        TileLengths.measureEveryTileAs(session, 8);

        // A BERTH WHERE THE GUARD ACTUALLY BINDS.  Being offered is not enough: `measuredRoomAtTheEndOf` declines to
        // judge a run in nobody has measured, so on most of the railway there is no refusal to sit at the edge of.  So
        // the berth is one that admits exactly the room the guard is measured to see and refuses one unit more; what the
        // search cannot supply is that such a berth exists.
        String berth = null;
        int room = 0;

        for (String candidate : offered(train))
        {
            // A PARKING BERTH, Can Be Chosen In Full Autonomy off, since FR-087 (MT-431): the room rule binds there.
            if (scenario.build().getPoint(candidate).isAutoDestination()) continue;

            room = roomTheGuardSees(train, candidate);

            if (room > 1 && !isOffered(train, room + 1, candidate) && isOffered(train, room, candidate))
            {
                berth = candidate;

                break;
            }
        }

        assertNotNull(berth,
            "no parking berth on this railway admits a train exactly as long as the room the guard"
            + " measures there and refuses one unit more. That is a railway with no berth measured, a"
            + " guard that has stopped refusing, or one that refuses exactly-fits - `>=` where `>` is");

        // Both halves chose the berth; asserted again so that the pair reads as a boundary rather than as a search.
        assertTrue(isOffered(train, room, berth),
            room + " units of room at " + berth + " REFUSED a " + room + "-unit train."
            + " Exactly-fits must be admitted or every berth measured to the train that lives in"
            + " it becomes unusable - Adam: \"that should be the minimum acceptable length\"");

        assertFalse(isOffered(train, room + 1, berth),
            "a train one unit longer than the " + room + " units at " + berth + " was still"
            + " admitted, so the guard is not measuring and the boundary above means nothing");
    }

    private static boolean isOffered(Locomotive train, int length, String berth) throws Exception
    {
        train.setTrainLength(length);

        return offered(train).contains(berth);
    }

    /**
     * The largest train the guard lets into a station from where this one stands: tightest measured stretch where the
     * train comes to rest on the best route, largest across routes (MT-333); -1 when nothing measurable leads there.
     */
    private static int roomTheGuardSees(Locomotive train, String station) throws Exception
    {
        Layout built = scenario.build();

        int best = -1;

        for (List<Edge> route : TrackPlan.routesBetween(built, built.getLocomotiveLocation(train), built.getPoint(station),
            Integer.MAX_VALUE))
        {
            int tightest = Integer.MAX_VALUE;

            for (int i = 0; i < route.size(); i++)
            {
                // WHERE THE TRAIN COMES TO REST, as the guard asks (MT-333): the destination and a square it turns at,
                // not one it only passes.
                if (i < route.size() - 1 && !route.get(i).getEnd().isReversing()) continue;

                Integer room = TrainFit.measuredRoomAtTheEndOf(route.subList(0, i + 1), train);

                if (room != null) tightest = Math.min(tightest, room);
            }

            if (tightest != Integer.MAX_VALUE) best = Math.max(best, tightest);
        }

        return best;
    }

    /**
     * The railway as Adam describes it: two numbered segments, both one unit, and the route refused.
     *
     * **"There are only two numbered track segments, both of length 1.  Direction should not matter."**
     */
    @Test
    public void testTwoOneUnitSegmentsRefuseTheFourUnitTrain() throws Exception
    {
        // The two he named, and nothing else.
        session.lengths().clearEveryTileLength();
        session.lengths().setTileLength(new TileKey("1 - Main", 19, 12), 1);
        session.lengths().setTileLength(TWENTY_TWO_SEVEN, 1);

        Locomotive train = borrowed("75 407 DB", 4);

        // ALONE, AND STANDING WHERE THIS CLAIM SAYS (FR-136): at BottomMainA, facing east, in from the west.  Where his
        // trains stand is working state, and a train standing on its way blocks a route this claim needs.
        session.trains().clearEveryPlacement();
        session.trains().placeLocomotive(BOTTOM_MAIN_A, train.getName());
        session.stations().setPointProperty(BOTTOM_MAIN_A, "facing", "E");
        session.stations().setPointProperty(BOTTOM_MAIN_A, "arrivedFrom", "W");

        // THE FLOOR.  A railway that offers this train nothing at all - an unplaced locomotive, a configuration that
        // drops its Point - satisfies the refusal below by having closed down entirely.
        List<String> offered = offered(train);

        assertFalse(offered.isEmpty(),
            "this railway offers 75 407 DB nowhere at all, so the refusal below says nothing"
            + " about TunnelLongPark - it says the fixture is broken");

        assertFalse(reaches(offered, "TunnelLongPark"),
            "with only the two one-unit segments he measured, a four-unit train is still offered"
            + " TunnelLongPark - so the guard is wrong and the stale lengths were not the cause");

        // AND THE LENGTH IS WHAT REFUSES IT, which is the claim this test's NAME makes: TunnelLongPark refuses this
        // locomotive at every measurement (the claim above), so the rule is asked directly, of a route to that berth.
        List<Edge> route = theRouteOverTheTrackTo(train, "TunnelLongPark");

        assertNotNull(route,
            "there is no route at all from where 75 407 DB stands to TunnelLongPark, so the room"
            + " rule has nothing to judge and the claim below is about track that does not"
            + " connect");

        // WHY THE TRACK AND NOT THE RAILWAY'S SEARCH (OB-229), said as a precondition so that a wrong reading of it
        // shows: the route over the track passes a terminus, which `bfs` does not extend a route through.
        assertTrue(route.stream().skip(1).anyMatch(edge -> edge.getStart().isTerminus()),
            "precondition: the route over the track to TunnelLongPark passes no terminus, so the railway's own"
            + " search should still find it - this claim's reason for searching the track itself is wrong");

        // AND THE TWO LENGTHS ARE ON TRACK THE GUARD COUNTS, asked of the walk it counts with and not of the geometry.
        Integer room = TrainFit.measuredRoomAtTheEndOf(route, train);

        assertNotNull(room,
            "the room walk declines to judge the route to TunnelLongPark, so neither of the two"
            + " lengths set above is on a stretch it counts - which is the staleness this file's"
            + " own note at the RampDown claim is about");

        assertTrue(room < 4,
            "the walk measures " + room + " units on the way to TunnelLongPark with only Adam's"
            + " two one-unit tiles set, so it is counting track those two numbers are not on");

        String why = TrainFit.whyTooLongForThisRoute(route, train);

        assertNotNull(why,
            "the room rule admits a four-unit train over the two one-unit segments Adam named, so"
            + " the refusal above is somebody else's and this test does not test the length rule"
            + " at all - which is what it was doing until E8-B4 found it");

        assertTrue(why.contains("4"),
            "the refusal is \"" + why + "\" and does not carry the train's length, so it is not"
            + " the room rule's sentence");
    }

    /**
     * The shortest route from where the train stands to a station of this name over the track alone, through anything:
     * `Layout.bfs` extends no route through a terminus that is not its end (Adam: *"Search past termini"*).  Null when
     * nothing connects.
     */
    private static List<Edge> theRouteOverTheTrackTo(Locomotive train, String station) throws Exception
    {
        Layout built = scenario.build();

        Point from = built.getLocomotiveLocation(train);

        for (Point to : pointsNamed(built, station))
        {
            // The rail each point was first reached over
            Map<Point, Edge> reachedOver = new LinkedHashMap<>();
            Deque<Point> next = new ArrayDeque<>(Arrays.asList(from));

            while (!next.isEmpty() && !reachedOver.containsKey(to))
            {
                for (Edge rail : built.getNeighbors(next.remove()))
                {
                    if (rail.getEnd() != from && reachedOver.putIfAbsent(rail.getEnd(), rail) == null) next.add(rail.getEnd());
                }
            }

            if (!reachedOver.containsKey(to)) continue;

            Deque<Edge> route = new ArrayDeque<>();

            for (Point at = to; at != from; at = route.getFirst().getStart()) route.addFirst(reachedOver.get(at));

            return new ArrayList<>(route);
        }

        return null;
    }

    /**
     * BottomMainC is blocked while the 2-8-4 lies across the switch behind BottomMainB.
     *
     * Adam, 2026-09-07: **"I turned the 2-8-4 train around, so it is now facing east.  Assume it
     * arrived from the west.  We set arrivedFrom for 2-8-4 at BottomMainB to west.  Now, you should be
     * able to block the switch that leads to BottomMainC."**
     *
     * Facing cannot tell: a train faces the way it will leave, and once it has been turned round its tail lies that way
     * too.  The rail it is lying across is the one it came in by, and only the train knows that.
     *
     * The tail has to be longer than the run into the platform, so the lead in is measured at one and the train at
     * four: three units of it are past the switch.
     */
    @Test
    public void testBottomMainCIsBlockedByTheTailAtBottomMainB() throws Exception
    {
        session.lengths().clearEveryTileLength();
        session.lengths().setTileLength(new TileKey("1 - Main", 19, 13), 1);

        Layout built = scenario.build();

        Point platform = aloneAtBottomMainB(built, borrowed("2-8-4 3505 SP", 4));

        // THE CONTROL, NOTHING RECORDED: the walk cannot tell which way the tail lies, and says so by blocking nothing,
        // or the assertion below could pass on a rule that blocks the whole railway.
        platform.setArrivedFrom(null);

        assertTrue(built.edgesCoveredByStandingTrains().isEmpty(),
            "track is being blocked with no arrival side recorded, so the rule is guessing which way"
            + " the tail lies rather than being told");

        // AND NOW HIS CASE: it came in from the west.
        platform.setArrivedFrom("W");

        String covered = built.edgesCoveredByStandingTrains().keySet().toString();

        assertTrue(covered.contains("BottomMainBCPre") || covered.contains("BottomMainPost"),
            "with the arrival side recorded as west the tail covers " + covered + ", none of which is the track behind"
            + " BottomMainB - so whatever it found is not the rail the 2-8-4 is lying across.  The rails at "
            + platform.getName() + ": " + built.getNeighborsAndIncoming(platform));
    }

    // ---------------------------------------------------------------- his railway, and what it offers

    /** One of his own trains at this length, which is given back after the claim. */
    private static Locomotive borrowed(String name, int length)
    {
        Locomotive train = scenario.getModel().getLocByName(name);

        assertNotNull(train, name + " is not on this railway any more");

        BORROWED.putIfAbsent(train, train.getTrainLength());

        train.setTrainLength(length);

        return train;
    }

    /** Where the railway offers to send a train from where the setup has it. */
    private static List<String> offered(Locomotive train) throws Exception
    {
        return support.Scenario.endsOffered(scenario.build(), train);
    }

    /** Where our train is offered from BottomMainB with only the three tight squares measured, at this length. */
    private static List<String> offeredWithTheTightSquaresAt(int units) throws Exception
    {
        TileLengths.measureOnlyTheTightSquares(session, units);

        return offeredFromBottomMainB();
    }

    /** Where our train is offered from BottomMainB, alone so that only the measurements decide. */
    private static List<String> offeredFromBottomMainB() throws Exception
    {
        Layout built = scenario.build();

        aloneAtBottomMainB(built, ourTrain);

        return support.Scenario.endsOffered(built, ourTrain);
    }

    /** Empties the railway and stands this train at BottomMainB, on the first of its copies a train may stand on. */
    private static Point aloneAtBottomMainB(Layout built, Locomotive train)
    {
        for (Point point : built.getPoints())
        {
            if (point.getCurrentLocomotive() != null) built.moveLocomotive(null, point.getName(), true);
        }

        for (String name : session.getStationIndex().pointNamesAt(BOTTOM_MAIN_B))
        {
            if (!built.moveLocomotive(train.getName(), name, false)) continue;

            assertEquals(session.getStationIndex().baseNameOf(name), "BottomMainB",
                "1 - Main:20,13 is called " + name + " on this railway rather than BottomMainB,"
                + " so the square these claims are written about is not the one they name");

            return built.getPoint(name);
        }

        throw new AssertionError("there is no copy of 1 - Main:20,13 a train may stand on, so nothing was asked");
    }

    /** Whether any offered name is a copy of the station, which is offered as `BottomMainPost (northbound)`. */
    private static boolean reaches(List<String> offered, String station)
    {
        return offered.stream().anyMatch(name -> name.startsWith(station));
    }

    /** The copies of a square of this name. */
    private static List<Point> pointsNamed(Layout built, String name)
    {
        return built.getPoints().stream().filter(point -> point.getName().startsWith(name))
            .collect(Collectors.toList());
    }
}
