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
import org.traincontrol.util.I18n;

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
     * A train at NA is sent over a switch its cars lie on only by the leg they lie on, turned (OB-741) or driving on and
     * coming back round (OB-745): 11,2 behind the platform, a three-way one, and one behind the next sensor.  As far as
     * they are known to lie, only.
     *
     * MUTATION: in `TrainFit.whyItWouldMeetItsOwnTail` for a Body look at the first rail out alone or refuse where the roads
     * share neither square, in `bodyOfATrainAt` drop the question of `reach` or of the first rail, or in `legsAt` take the start's square from its
     * name or not at all, and this fails.  In `StandingTrains.walkOneTail` keep `sure`, and the guess fails; in
     * `claimUpToWhereTheRailsPart` keep no legs, or the first way's where they differ, or behind a guess do not clear them (there
     * and in `bodyOfATrainAt`), and the trains put down fail.  Refuse by any way in, not by all, or keep them behind a road
     * too, or in `TrainFit.Body.cameBy` do not stop at the last car, and the cases of OB-761 fail.
     */
    @Test
    public void testATurnedTrainLeavesByTheLegItsCarsLieOn() throws Exception
    {
        Layout railway = points("NA in", "NA out", "CH", "NB", "NC", "K", "J", "LW", "LW2", "LW3", "LW4", "LW5", "LW6", "LW7", "S", "Y", "X", "Q", "Z");
        for (String copy : new String[] {"NA in", "NA out"}) railway.getPoint(copy).setBlock("1:8,2");
        railway.getPoint("K").setBlock("1:12,1");
        railway.getPoint("CH").setSquare("CH");

        for (String leg : new String[] {"CH 11,3", "NB 12,2", "NC 11,1", "K 12,1"})
        {
            String to = leg.split(" ")[0], beside = "1:" + leg.split(" ")[1];
            if (to.equals("K"))
            {
                testLaterSensors.rail(railway, "K", "NA in", "1:11,2 1:10,2 1:9,2 1:8,2", 1, 1, 1, 1).setEntrySide("E");
                testLaterSensors.rail(railway, "NA out", "K", "1:9,2 1:10,2 1:11,2 1:12,1", 1, 1, 1, 1);
                continue;
            }
            testLaterSensors.rail(railway, to, "NA in", beside + " 1:11,2 1:10,2 1:9,2 1:8,2", 1, 1, 1, 1, 1).setEntrySide("E");
            testLaterSensors.rail(railway, "NA out", to, "1:9,2 1:10,2 1:11,2 " + beside + " " + to, 1, 1, 1, 1, 1);
        }

        for (String leg : new String[] {"J", "LW"})
        {
            testLaterSensors.rail(railway, leg, "CH", leg + "p 1:11,5 1:11,4 CH", 1, 1, 0, 1);
            testLaterSensors.rail(railway, "CH", leg, "1:11,4 1:11,5 " + leg + "p " + leg, 0, 1, 1, 1);
        }
        testLaterSensors.rail(railway, "NA in", "NB", "1:7,2 NB", 1, 1);
        testLaterSensors.rail(railway, "NA out", "S", "1:9,2 1:10,2", 1, 1);
        for (String way : new String[] {"1:11,9 1:11,2 1:12,8 LW", "1:11,2 1:10,2 1:10,3 LW2", "1:11,5 1:11,4 1:10,4 LW3",
            "1:11,8 1:11,2 1:10,2 LW4", "1:11,8 1:11,2 1:12,2 LW5", "1:11,6 1:11,5 1:11,4 LW6",
            "1:11,8 1:11,2 1:11,3 LW7"})
        {
            // To LW4, LW6 and LW7 the rail ends on the square before the name
            String[] at = way.split(" ");
            boolean on = "LW4 LW6 LW7".contains(at[3]) && !at[3].equals("LW");
            testLaterSensors.rail(railway, "NB", at[3], on ? way.substring(0, way.lastIndexOf(' ')) : way, on ? new Integer[] {1, 1, 1} : new Integer[] {1, 1, 1, 1});
        }
        testLaterSensors.rail(railway, "Y", "X", "Yp X", 1, 1).getEnd().setX(1);
        testLaterSensors.rail(railway, "Q", "Z", "Qp Z", 1, 1).getEnd().setX(1);
        testLaterSensors.rail(railway, "CH", "Z", "1:11,3 Z", 1, 1);

        assertRefused(railway,
            // came along | length | leaves along | refused
            "CH,NA in | 5 | NA out,NB | true | the other leg, a car on its own",
            "CH,NA in | 4 | NA out,NB | true | the last car stands on the switch itself",
            "CH,NA in | 3 | NA out,NB | false | its cars stop short of the switch",
            "CH,NA in | 5 | NA out,NC | true | the third leg of a three-way switch",
            "NB,NA in | 5 | NA out,CH | true | the same the other way round",
            "CH,NA in | 5 | NA out,CH | false | the way it came in",
            "CH,NA in | 5 | NA out,S | false | the way it came in, to a sensor on it",
            "Y,X | 2 | Y,X | false | the way it came in, a rail laid only from here",
            "K,NA in | 4 | NA out,K | false | the way it came in, from a sensor beside the switch",
            "K,NA in | 4 | NA out,CH | true | from that sensor, by another leg",
            "J,CH,NA in | 7 | NA out,CH,LW | true | a switch behind the sensor behind",
            "J,CH,NA in | 7 | NA out,CH,J | false | the way it came in over it",
            "J,CH,NA in | 6 | NA out,CH,LW | false | its cars stop short of that one",
            "CH,NA in | 5 | NA in,NB | false | not turned, it drives on",
            "CH,NA in | 5 | NA in,NB,NA in | true | it drives on, and round to the other leg",
            "CH,NA in | 4 | NA in,NB,NA in | true | the same, its last car on the switch itself",
            "CH,NA in | 3 | NA in,NB,NA in | false | the same, its cars short of the switch",
            "CH,NA in | 0 | NA in,NB,NA in | false | the same, and nobody filled in its length",
            "NB,NA in | 5 | NA in,NB,NA in | false | round to the leg it lies on",
            "CH,NA in | 5 | NA in,NB,LW | false | round and straight across, both roads on one setting",
            " | 5 | NA in,NB,NA in | false | put down, and which leg it is on is not known, round",
            "CH,NA in | 0 | NA out,NB | false | nobody filled in its length",
            " | 5 | NA out,NB | false | put down, and which leg it is on is not known",
            " | 3 | NA in,NB,LW2 | true | put down, and every way in lies on one leg of the switch before it (OB-752)",
            " | 2 | NA in,NB,LW2 | false | the same, its cars short of that switch",
            "J,CH,NA in | 7 | NA in,NB,LW2 | true | the same leg, driven",
            "CH,NA in | 7 | NA in,NB,LW3 | true | longer than its road, and every way on behind it lies on one leg",
            "CH,NA in | 6 | NA in,NB,LW3 | false | the same, its cars short of that switch");
        assertRefused(railway,
            " | 4 | NA in,NB,LW4 | true | put down, and it moves the switch under it whichever way it came (OB-761)",
            " | 3 | NA in,NB,LW4 | false | the same, its cars short of that switch",
            " | 0 | NA in,NB,LW4 | false | the same, and nobody filled in its length",
            " | 5 | NA in,NB,LW5 | false | put down, and straight across from one of the ways in",
            " | 5 | NA in,NB,LW7 | false | the same, from another of them",
            "NB,NA in | 5 | NA in,NB,LW5 | true | the same, known to have come by another",
            "CH,NA in | 8 | NA in,NB,LW6 | false | longer than its road, and the ways part behind it: not asked");
        testLaterSensors.rail(railway, "CH", "LW4", "1:12,3 1:12,2 1:11,2 1:10,2", 5, 1, 1, 1);
        // Over a crossing on 1:11,2 and 1:11,3, about 1:12,3 and back over it
        List<String> round = Arrays.asList("1:12,5 1:11,2 1:11,3 1:12,3 1:11,3 1:11,2 1:10,2 1:9,2 1:8,2".split(" "));
        List<Integer> lengths = Arrays.asList(1, 1, 1, 9, 1, 1, 1, 1, 1);
        railway.createEdge("LW5", "NA in").setPlaces(round, lengths);
        railway.getEdge("LW5", "NA in").setLength(17);
        railway.getEdge("LW5", "NA in").setEntrySide("E");
        Collections.reverse(round);
        Collections.reverse(lengths);
        railway.createEdge("NA out", "LW5").setPlaces(round.subList(1, 9), lengths.subList(1, 9));
        railway.getEdge("NA out", "LW5").setLength(16);
        assertPermanentTurnoutHoldsATurnedTrainOnly(railway);

        railway.getEdge("NC", "NA in").setLength(0);
        railway.getEdge("NC", "NA in").setPlaces(Arrays.asList("1:11,1", "1:8,2"), Arrays.asList(0, 0));
        assertFalse(refused(railway, "", 5, rails(railway, "NA out,NB")), "with one leg not measured the walk picks a leg, a guess");
        assertFalse(refused(railway, "", 7, rails(railway, "NA in,NB,LW3")), "nor does a switch behind the leg it picked count");
        railway.getEdge("NC", "NA in").setPlaces(Arrays.asList("1:11,1", "1:11,2", "1:10,2", "1:8,2"), Arrays.asList(0, 0, 0, 0));
        assertFalse(refused(railway, "", 4, rails(railway, "NA in,NB,LW4")), "nor every way in, where one is not measured");
        assertFalse(refused(railway, "", 5, Arrays.asList(railway.getEdge("Q", "Z"), railway.getEdge("NB", "LW3"))),
            "nor one behind a first rail that only leaves");

        railway.getPoint("Y").setSquare("Y");
        testLaterSensors.rail(railway, "Y", "CH", "Yp CH", 1, 1);
        assertFalse(refused(railway, "", 2, rails(railway, "Y,CH")), "no rail comes in by its side, and one that leaves is a guess");

        railway.getPoint("K").setBlock(null);
        assertFalse(refused(railway, "K,NA in", 4, rails(railway, "NA out,CH")), "which square K is on is not known");
        railway.getPoint("K").setSquare("1:12,1");
        assertFalse(refused(railway, "K,NA in", 4, rails(railway, "NA out,K")), "K's square known, the way it came in");
        assertTrue(refused(railway, "K,NA in", 4, rails(railway, "NA out,CH")), "K's square known, by another leg");
    }

    /**
     * Switch 1:2,0 with a sensor right on each of its legs, X and Y: two ways in over the same squares, not one road.  A
     * train put down may lie on either, and is on switch 1:1,0 before it by one leg; round a loop too short for it, it runs
     * into its own tail whichever way it came.
     *
     * MUTATION: in `StandingTrains.waysInto` or `claimUpToWhereTheRailsPart` leave out where the rail starts, or in
     * `TrainFit.Body.cameBy` do not copy `reach`, and this fails.
     */
    @Test
    public void testTwoWaysInFromSensorsOnOneSwitchAreTwoRoads() throws Exception
    {
        Layout railway = points("P in", "P out", "T in", "T out", "X", "Y", "Q");
        for (String at : new String[] {"P in 0,0", "P out 0,0", "T in 9,0", "T out 9,0", "X 3,0", "Y 2,1", "Q 1,1"})
            railway.getPoint(at.substring(0, at.lastIndexOf(' '))).setBlock("1:" + at.substring(at.lastIndexOf(' ') + 1));
        for (String leg : new String[] {"X 1:3,0", "Y 1:2,1"})
        {
            testLaterSensors.rail(railway, leg.substring(0, 1), "P in", "1:2,0 1:1,0 1:0,0", 1, 5, 1).setEntrySide("E");
            testLaterSensors.rail(railway, "P out", leg.substring(0, 1), "1:1,0 1:2,0 " + leg.substring(2), 5, 1, 1);
        }
        testLaterSensors.rail(railway, "P out", "Q", "1:1,0 1:1,1", 5, 1);
        testLaterSensors.rail(railway, "P in", "X", "1:3,0", 1);
        testLaterSensors.rail(railway, "P in", "T in", "1:9,1 1:9,0", 1, 1).setEntrySide("E");
        testLaterSensors.rail(railway, "T out", "P out", "1:9,1 1:0,0", 1, 1);
        assertRefused(railway,
            " | 2 | P out,Q | true | put down, the switch under it set by either way in",
            " | 7 | P out,X | false | put down, and it may have come from there",
            " | 7 | P out,Y | false | or from there",
            "P in,T in | 9 | T out,P out,X | false | longer than its road, and the same behind it",
            "P in,T in | 9 | T out,P out,Y | false | or from there",
            "P in,T in | 4 | T out,P out,Q | true | the switch before them");
        railway.getPoint("P in").reserve(trainOf(7)).setArrivedFrom("E");
        assertNotNull(railway.routes().whyItWouldMeetItsOwnTail(rails(railway, "P in,X,P in"), railway.getPoint("P in").getCurrentLocomotive()));
    }

    /**
     * The same with a permanent turnout for the switch at 1:11,2, where nothing is ever set (OB-760).
     *
     * MUTATION: in `TrainFit.whyItWouldMeetItsOwnTail` for a Body drop `overItsCars`, never set it back, or ask `reach`
     * and not `ahead`, and this fails.
     */
    private static void assertPermanentTurnoutHoldsATurnedTrainOnly(Layout railway) throws Exception
    {
        for (Edge rail : railway.getEdges()) rail.neverSet.add("1:11,2");
        assertRefused(railway,
            "CH,NA in | 5 | NA out,NB | true | turned, its cars cannot follow by the other leg",
            "CH,NA in | 5 | NA out,CH | false | turned, by the leg its cars lie on",
            "CH,NA in | 5 | NA out,CH,LW4 | false | turned, by that leg and back by another",
            "LW5,NA in | 7 | NA out,LW5 | false | turned, back over a crossing from the square its last car is on",
            "CH,NA in | 5 | NA in,NB,NA in | false | it drives on, and round to the other leg",
            "J,CH,NA in | 7 | NA out,CH,LW | true | the switch behind it is one still");
        for (Edge rail : railway.getEdges()) rail.neverSet.clear();
    }

    /** Asks each "came along | length | leaves along | refused | why". */
    private static void assertRefused(Layout railway, String... cases) throws Exception
    {
        for (String each : cases)
        {
            String[] c = each.split(" \\| ");
            List<Edge> out = rails(railway, c[2]);

            assertEquals(refused(railway, c[0].trim(), Integer.parseInt(c[1]), out), Boolean.parseBoolean(c[3]), each);
        }
    }

    /** Whether a train standing turned at NA, having come in along these points, is refused this way out for its cars. */
    private static boolean refused(Layout railway, String came, int length, List<Edge> out) throws Exception
    {
        for (Point p : railway.getPoints()) p.setLocomotive(null);
        Locomotive train = trainOf(length);

        Point at = out.get(0).getStart();
        at.reserve(train).setArrivedFrom("E");
        at.setArrivedAlong(came.isEmpty() ? null : rails(railway, came));

        String why = railway.routes().whyItWouldMeetItsOwnTail(out, train);
        assertTrue(why == null || why.equals(I18n.f("autolayout.errorTrackCoveredByStandingTrain", train.getName(),
            Layout.placeNameOf(out.get(out.size() - 1)))), "it says another reason: " + why);

        // The rule the hand doors ask says the same, unless the train is too long for the road or the berth
        String tooLong = TrainFit.whyTooLongForThisRoute(out, train);
        if (tooLong == null) tooLong = TrainFit.whyABerthCannotHoldIt(out, train);
        assertEquals(railway.routes().whyItCannotFit(out, train), tooLong != null ? tooLong : why, "the hand doors' rule");

        return why != null;
    }

    /** The rails over these points, as laid. */
    private static List<Edge> rails(Layout railway, String points)
    {
        String[] names = points.split(",");
        List<Edge> road = new ArrayList<>();
        for (int i = 1; i < names.length; i++) road.add(railway.getEdge(names[i - 1], names[i]));

        return road;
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
