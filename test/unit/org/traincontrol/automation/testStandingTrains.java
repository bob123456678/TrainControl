package org.traincontrol.automation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.TreeSet;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;

/**
 * Where trains stand (FR-343) through StandingTrains alone, on a railway with no model: the road a train came in on, as
 * the file keeps it and over its trips.  `core.testATrainIsDispatchedOnce`, `core.testATailFollowsTheRouteItCameIn` and
 * `regression.testTheTailCanBeGivenInTheEditor` are its integration tests.
 */
public class testStandingTrains
{
    /**
     * A road is written as its rails' end names in the order driven, and that text is looked up as the same rails.
     *
     * MUTATION: return null from StandingTrains.namesOfRoad in place of `pairs.toString()`, or from roadNamed for an edge
     * that is not there, and this fails.
     */
    @Test
    public void testARoadIsWrittenByItsNamesAndReadBack() throws Exception
    {
        Layout railway = points("A", "B", "C");

        railway.createEdge("A", "B");
        railway.createEdge("B", "C");

        List<Edge> road = Arrays.asList(railway.getEdge("A", "B"), railway.getEdge("B", "C"));

        String written = StandingTrains.namesOfRoad(road);

        assertEquals(written, "[[\"A\",\"B\"],[\"B\",\"C\"]]", "the road is not written as its rails' end names");
        assertEquals(railway.standingTrains().roadNamed(written), road, "the road written is not the road read back");
        assertNull(StandingTrains.namesOfRoad(Collections.<Edge>emptyList()), "a road of no rails was written");

        assertEquals(railway.standingTrains().roadNamed("[[\"Gone\",\"A\"],[\"A\",\"B\"],[\"C\",\"B\"],[\"B\",\"C\"]]"),
            road.subList(1, 2), "of a road over rails that are gone, the part after them is the road (OB-717)");
        assertNull(railway.standingTrains().roadNamed("[[\"A\",\"B\"],[\"B\",\"Gone\"]]"), "the rail by the train is gone");
    }

    /**
     * The road behind a train is this trip's and, in front, the road before it (OB-695), whatever its cars reach (OB-717):
     * not past a turn on either trip or between them, nor twice round a loop.
     *
     * MUTATION: in StandingTrains.roadBehind drop `been` or goesOn, or in goesOn the plain copy, the block or the tile, and
     * this fails.
     */
    @Test
    public void testTheRoadBehindATrainReachesOverItsTrips() throws Exception
    {
        Layout railway = points("A", "B", "C", "D", "E", "F");

        String[] cases =
        {
            "A B C | C D E | A B C D E | the road of the trip before is lost",
            "A B C | C B F | C B F | turned at the start, its cars lie ahead",
            "A B C | C D C B | C D C B | turned on the way, they lie on neither trip's start",
            "A B A F | F D E | B A F D E | the road goes back past a turn on the trip before",
            "A B C | D E | D E | a road that does not reach the start was put in front",
            "C D E C | C F | C D E C F | a loop is gone round once",
            "D E C D E C | C F | C D E C F | a loop is gone round once"
        };

        for (String each : cases)
        {
            String[] c = each.split(" \\| ");
            assertEquals(behind(railway, c[0], c[1]), c[2], c[3]);
        }

        assertEquals(behind(railway, null, "C D E"), "C D E", "a train with no road was given one");

        railway.getPoint("C").setReversing(true);
        assertEquals(behind(railway, "A B C", "C D E"), "C D E", "a train sets off turned from a point that turns trains");
        railway.getPoint("C").setReversing(false);

        for (String copy : new String[] {"P", "Q"})
        {
            railway.createPoint(copy, false, null).setReversing(true);
            railway.getPoint(copy).setBlock("1");
        }

        assertEquals(behind(railway, "A P", "Q D"), "A P D", "turned twice, the train goes on with its cars behind it");
    }

    /**
     * A point's road counts for the train standing there, by the side the point says it came in by (OB-695); by another side,
     * the rails it is sure to lie on (OB-715).
     *
     * MUTATION: in StandingTrains.roadRecordedAt drop the locomotive or the side, or walk only the train's length, and this fails.
     */
    @Test
    public void testAPointsRoadIsItsOwnTrains() throws Exception
    {
        Layout railway = points("A", "B", "C");

        Point b = railway.getPoint("B");
        List<Edge> road = road(railway, "A B");
        road.get(0).setEntrySide("W");

        Locomotive train = new MarklinLocomotive(null, 1, Locomotive.decoderType.MM2, "Road A");
        b.reserve(train).setArrivedAlong(road);

        assertEquals(railway.standingTrains().roadRecordedAt(b, train), road, "the train's own road, no side said");

        b.setArrivedFrom("W");
        assertEquals(railway.standingTrains().roadRecordedAt(b, train), road, "the train's own road");
        assertNull(railway.standingTrains().roadRecordedAt(b, new MarklinLocomotive(null, 2, Locomotive.decoderType.MM2,
            "Road B")), "another train was given the road");

        b.setArrivedFrom("E");
        train.setTrainLength(1);
        railway.createEdge("C", "B").setEntrySide("E");
        railway.createEdge("A", "C").setLength(1);
        railway.getEdge("C", "B").setLength(1);
        assertEquals(railway.standingTrains().roadRecordedAt(b, train), road(railway, "A C B"),
            "the side was changed since: the one road by the new side, whole, though the train is 1 long now");
    }

    /**
     * A train turned to another copy of its square covers what it covered there, and what the rail out on its side names
     * (OB-711).  Where no rail comes in by its side it is walked from its own copy alone.  At a copy no rail arrives at, its own
     * square is under it as at the other (OB-750).
     *
     * MUTATION: in `StandingTrains.walkTail` drop either walk, or in walkOneTail read its square off a rail to its own copy
     * alone, and this fails.
     */
    @Test
    public void testATurnedTrainIsWalkedFromTheCopyItCameInto() throws Exception
    {
        Layout railway = points("P in", "P out", "J", "A", "B");
        for (String copy : new String[] {"P in", "P out"}) railway.getPoint(copy).setBlock("1:5,5");

        testLaterSensors.rail(railway, "P out", "J", "1:5,4 1:0,4", 1, 1);
        testLaterSensors.rail(railway, "J", "P in", "1:5,4 1:5,5", 1, 1).setEntrySide("N");
        testLaterSensors.rail(railway, "A", "J", "1:1,4 1:0,4", 1, 1).setEntrySide("N");
        testLaterSensors.rail(railway, "B", "J", "1:1,3 1:0,4", 1, 1);

        Locomotive train = trainOf(3);

        railway.getPoint("P in").reserve(train).setArrivedFrom("N");
        assertEquals(covered(railway), "[1:0,4, 1:5,4, 1:5,5]", "whichever way it came, it lies on the fork's own square");
        train.setTrainLength(2);
        assertEquals(covered(railway), "[1:5,4, 1:5,5]", "where it came in, up to the fork");
        railway.getPoint("P in").setLocomotive(null);

        Point out = railway.getPoint("P out");
        out.reserve(train).setArrivedFrom("N");
        assertEquals(covered(railway), "[1:5,4, 1:5,5]", "turned there");

        out.setY(5);
        assertEquals(covered(railway), "[1:5,4, 1:5,5]", "turned, and the rail out reads north");
        train.setTrainLength(1);
        assertEquals(covered(railway), "[1:5,5]", "it fits its square, and it closes the switch behind it");
        train.setTrainLength(2);

        out.setY(0);
        out.setX(5);
        out.setArrivedFrom("W");
        assertEquals(covered(railway), "[1:5,4, 1:5,5]", "no rail comes in by the west, the rail out leaves by it");
    }

    /**
     * A train turned beside a switch covers the leg it came by and not the other, and neither where its road is not known
     * (OB-739).
     *
     * MUTATION: in `StandingTrains.walkTail` walk out by every rail on its side, or in walkOneTail
     * give back only the measured rails, and this fails.
     */
    @Test
    public void testATurnedTrainIsWalkedOutOnlyWhereItCameFrom() throws Exception
    {
        Layout railway = points("P in", "P out", "M", "Q");
        for (String copy : new String[] {"P in", "P out"}) railway.getPoint(copy).setBlock("1:5,5");

        for (String leg : new String[] {"M", "Q"})
        {
            testLaterSensors.rail(railway, "P out", leg, "1:5,4 " + leg + "p " + leg, 1, 1, 1);
            testLaterSensors.rail(railway, leg, "P in", leg + "p 1:5,4 1:5,5", 1, 1, 1).setEntrySide("N");
        }

        Point out = railway.getPoint("P out");
        out.setY(5);
        out.reserve(trainOf(4)).setArrivedFrom("N");
        assertEquals(covered(railway), "[1:5,4, 1:5,5]", "put down there, it may lie on either leg");

        out.setArrivedAlong(Arrays.asList(railway.getEdge("Q", "P in")));
        assertEquals(covered(railway), "[1:5,4, 1:5,5, Q, Qp]", "it came from Q");

        railway.getEdge("Q", "P in").setLength(0);
        assertEquals(covered(railway), "[1:5,4, 1:5,5, Q, Qp]", "it came from Q by a rail with no length, and the rail out has one");
    }

    /**
     * A train almost as long as its loop lies on every rail of it: the last goes back to the place its front stands on
     * (OB-716), told by its road or, where nothing else comes in, by the graph.
     *
     * MUTATION: in `StandingTrains.cameInAt` answer null for a rail from a place walked, or in walkOneTail stop where every
     * neighbor has been walked, and this fails.
     */
    @Test
    public void testATrainAsLongAsItsLoopLiesAllRoundIt() throws Exception
    {
        Layout railway = points("A", "B", "C", "Z");

        List<Edge> round = Arrays.asList(testLaterSensors.rail(railway, "A", "B", "ab A-B", 1, 1),
            testLaterSensors.rail(railway, "B", "C", "bc B-C", 1, 1), testLaterSensors.rail(railway, "C", "A", "ca C-A", 1, 1));

        Locomotive train = trainOf(6);
        railway.getPoint("A").reserve(train).setArrivedAlong(round.subList(2, 3));
        assertEquals(covered(railway), "[A-B, B-C, C-A, ab, bc, ca]", "a road of its last rail, and one way in to each point");

        testLaterSensors.rail(railway, "Z", "B", "zb Z-B", 1, 1);
        railway.getPoint("A").setArrivedAlong(round);
        assertEquals(covered(railway), "[A-B, B-C, C-A, ab, bc, ca]", "the squares under a train of 6 on a loop of 6");
    }

    /**
     * Put down with a side where two roads join behind it, a train is sure of a rail only where there is one: with one of two
     * not measured the first is held at rest, and never goes into the road of its trip (OB-715).
     *
     * MUTATION: in `StandingTrains.walkOneTail` keep `sure`, and this fails.
     */
    @Test
    public void testAGuessedRailIsNotPutIntoARoad() throws Exception
    {
        Layout railway = points("A", "K", "D", "B");

        Edge in = testLaterSensors.rail(railway, "A", "D", "a D-D", 1, 1), on = testLaterSensors.rail(railway, "D", "B", "b B-B", 1, 1);
        in.setEntrySide("W");

        Locomotive train = trainOf(4);
        railway.getPoint("D").reserve(train).setArrivedFrom("W");

        assertEquals(rails(railway, "D", train, "W", null), Arrays.asList(in), "where it stands, one road behind it");
        assertEquals(rails(railway, "B", train, null, on), Arrays.asList(in, on), "past B, as it stood at D");

        railway.createEdge("K", "D").setEntrySide("W");

        assertEquals(rails(railway, "D", train, "W", null), Collections.emptyList(), "where it stands, a road picked at a fork");
        assertEquals(rails(railway, "B", train, null, on), Arrays.asList(on), "past B, a road picked at a fork");
    }

    /**
     * A rail that comes in by the side a train went on by is no way it came: turned at P, it leaves P open to a train from E,
     * however long it is.
     *
     * MUTATION: in `StandingTrains.waysInto` drop goesOn, and this fails.
     */
    @Test
    public void testATrainThatTurnedLeavesTheWayPastItOpen() throws Exception
    {
        Layout railway = points("E", "P", "P (reverse)", "W");
        for (String copy : new String[] {"P", "P (reverse)"}) railway.getPoint(copy).setBlock("1:5,5");
        railway.getPoint("P (reverse)").setReversing(true);

        testLaterSensors.rail(railway, "E", "P", "1:6,5 1:5,5", 1, 1);
        testLaterSensors.rail(railway, "W", "P (reverse)", "1:4,5 1:5,5", 1, 1);
        Edge out = testLaterSensors.rail(railway, "P (reverse)", "W", "1:4,5 1:3,5", 1, 1);

        railway.getPoint("W").reserve(trainOf(4)).setArrivedAlong(Arrays.asList(out));
        assertEquals(covered(railway), "[1:3,5, 1:4,5]", "P is closed to a train from E by one that turned there and left");
    }

    /**
     * Behind its first rail a train put down by hand lies on the one piece of track there is, whatever leads off ahead of it
     * and from however many copies of the place before; where the track itself parts it stops there (OB-738).
     *
     * MUTATION: in `StandingTrains.walkOneTail` stop where any neighbor has not been walked, or in waysInto count a piece of
     * track once for each copy or keep the last copy's, and this fails.
     */
    @Test
    public void testTheOnePieceOfTrackBehindIsFollowed() throws Exception
    {
        Layout railway = points("Z", "A (eastbound)", "A (westbound, reverse)", "X", "D", "U", "B");
        for (String copy : new String[] {"A (eastbound)", "A (westbound, reverse)"}) railway.getPoint(copy).setBlock("1:0,0");
        railway.getPoint("A (westbound, reverse)").setReversing(true);

        testLaterSensors.rail(railway, "Z", "A (eastbound)", "za 1:0,0", 1, 1);
        testLaterSensors.rail(railway, "A (eastbound)", "X", "ax X", 1, 1);
        testLaterSensors.rail(railway, "X", "D", "xd D", 1, 1).setEntrySide("W");

        railway.getPoint("D").reserve(trainOf(6)).setArrivedFrom("W");
        assertEquals(covered(railway), "[1:0,0, D, X, ax, xd, za]", "one road to where it was put down");

        testLaterSensors.rail(railway, "X", "U", "xu U", 1, 1);
        assertEquals(covered(railway), "[1:0,0, D, X, ax, xd, za]", "a rail leads off ahead of X, and the train is not on it");

        testLaterSensors.rail(railway, "A (westbound, reverse)", "X", "ax X", 1, 1);
        assertEquals(covered(railway), "[1:0,0, D, X, ax, xd, za]", "trains may turn at A, from which there is still one rail");

        testLaterSensors.rail(railway, "B", "X", "bx X", 1, 1);
        assertEquals(covered(railway), "[D, X, xd]", "two rails come in, and it may lie on either");
    }

    /**
     * A train that turned at S and drove back out to A, longer than that, does not lie on B, the other leg of the switch right
     * beside S, though it is the one rail left there: nor once it is turned at A (OB-746).  Of a rail that comes from B it holds
     * the square of S.
     *
     * MUTATION: in `StandingTrains.walkOneTail` follow the one neighbor wherever it is, or ask only behind a rail that starts
     * where the walk stands, or claim no square of S, and this fails.
     */
    @Test
    public void testTheOneRailAheadIsNotFollowed() throws Exception
    {
        Layout railway = points("S (westbound, reverse)", "A (eastbound)", "A (westbound)", "B");
        railway.getPoint("S (westbound, reverse)").setReversing(true);
        railway.getPoint("S (westbound, reverse)").setBlock("1:0,0");
        for (String copy : new String[] {"A (eastbound)", "A (westbound)"}) railway.getPoint(copy).setBlock("1:2,0");

        Edge in = testLaterSensors.rail(railway, "S (westbound, reverse)", "A (eastbound)", "1:1,0 1:2,0", 1, 1);
        testLaterSensors.rail(railway, "A (westbound)", "S (westbound, reverse)", "1:1,0 1:0,0", 1, 1);
        testLaterSensors.rail(railway, "B", "S (westbound, reverse)", "1:1,0 1:0,0", 1, 1);
        in.setEntrySide("W");

        Locomotive train = trainOf(5);
        railway.getPoint("A (eastbound)").reserve(train).setArrivedFrom("W");
        railway.getPoint("A (eastbound)").setArrivedAlong(Arrays.asList(in));
        assertEquals(covered(railway), "[1:0,0, 1:1,0, 1:2,0]", "back to S, by the rail from B");

        testLaterSensors.rail(railway, "S (westbound, reverse)", "B", "1:1,0 1:2,1", 1, 1);
        assertEquals(covered(railway), "[1:1,0, 1:2,0]", "B is closed to other trains by a train that is not on it");

        railway.getPoint("A (eastbound)").setLocomotive(null);
        Point turned = railway.getPoint("A (westbound)");
        turned.setX(2);
        turned.reserve(train).setArrivedFrom("W");
        turned.setArrivedAlong(Arrays.asList(in));
        assertEquals(covered(railway), "[1:0,0, 1:1,0, 1:2,0]", "turned at A, it closes B");
    }

    /**
     * Two sensors right at one switch have rails with the same squares behind it, and are two roads: a train put down past the
     * switch lies on the switch and may lie on either (OB-747).
     *
     * MUTATION: in `StandingTrains.waysInto` tell two rails apart by their squares alone, or in claimUpToWhereTheRailsPart
     * claim nothing for rails with the same squares, or in walkOneTail claim up to where such rails part by its side too, and
     * this fails.
     */
    @Test
    public void testTwoSensorsAtOneSwitchAreTwoRoads() throws Exception
    {
        Layout railway = points("Y", "Z", "A", "B", "H", "D");

        testLaterSensors.rail(railway, "Y", "A", "ya A", 1, 1);
        testLaterSensors.rail(railway, "Z", "B", "zb B", 1, 1);
        for (String leg : new String[] {"A", "B"}) testLaterSensors.rail(railway, leg, "H", "switch H", 1, 1).setEntrySide("W");
        testLaterSensors.rail(railway, "H", "D", "hd D", 1, 1).setEntrySide("W");

        railway.getPoint("D").reserve(trainOf(8)).setArrivedFrom("W");
        assertEquals(covered(railway), "[D, H, hd, switch]", "it closes one of the two roads it may lie on");

        railway.getPoint("D").setLocomotive(null);
        railway.getPoint("H").reserve(trainOf(8)).setArrivedFrom("W");
        assertEquals(covered(railway), "[A, H, switch, ya]", "right past the switch the first of the two is still taken");
    }

    /** The rails a train is sure to lie on from this point, having come there by this side or along this rail. */
    private static List<Edge> rails(Layout railway, String at, Locomotive train, String side, Edge along)
    {
        return railway.standingTrains().walkTail(railway.getPoint(at), train, side, along == null ? null : Arrays.asList(along),
            new HashMap<>(), new HashMap<>(), null);
    }

    /** A railway of these points and no rail. */
    private static Layout points(String... names) throws Exception
    {
        Layout railway = Layout.forSettings();

        for (String name : names) railway.createPoint(name, false, null);

        return railway;
    }

    private static Locomotive trainOf(int length)
    {
        Locomotive train = new MarklinLocomotive(null, 1, Locomotive.decoderType.MM2, "Road A");
        train.setTrainLength(length);

        return train;
    }

    private static String covered(Layout railway)
    {
        return new TreeSet<>(railway.placesCoveredByStandingTrains().keySet()).toString();
    }

    /** The points a train has behind it, having come `before` and driven `driven`. */
    private static String behind(Layout railway, String before, String driven) throws Exception
    {
        List<Edge> road = StandingTrains.roadBehind(road(railway, before), road(railway, driven));
        StringBuilder out = new StringBuilder(road.get(0).getStart().getName());

        for (Edge e : road) out.append(' ').append(e.getEnd().getName());

        return out.toString();
    }

    /** The rails over these points in order, laid one unit long where there is none yet; null for null. */
    private static List<Edge> road(Layout railway, String points) throws Exception
    {
        if (points == null) return null;

        String[] names = points.split(" ");
        List<Edge> road = new ArrayList<>();

        for (int i = 1; i < names.length; i++)
        {
            if (railway.getEdge(names[i - 1], names[i]) == null) railway.createEdge(names[i - 1], names[i]).setLength(1);

            road.add(railway.getEdge(names[i - 1], names[i]));
        }

        return road;
    }
}
