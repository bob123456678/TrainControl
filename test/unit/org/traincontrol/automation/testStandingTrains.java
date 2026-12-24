package org.traincontrol.automation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
     * MUTATION: return null from StandingTrains.namesOfRoad in place of `pairs.toString()`, and this fails.
     */
    @Test
    public void testARoadIsWrittenByItsNamesAndReadBack() throws Exception
    {
        Layout railway = Layout.forSettings();

        for (String name : new String[] {"A", "B", "C"}) railway.createPoint(name, false, null);

        railway.createEdge("A", "B");
        railway.createEdge("B", "C");

        List<Edge> road = Arrays.asList(railway.getEdge("A", "B"), railway.getEdge("B", "C"));

        String written = StandingTrains.namesOfRoad(road);

        assertEquals(written, "[[\"A\",\"B\"],[\"B\",\"C\"]]", "the road is not written as its rails' end names");
        assertEquals(railway.standingTrains().roadNamed(written), road, "the road written is not the road read back");
        assertNull(StandingTrains.namesOfRoad(Collections.<Edge>emptyList()), "a road of no rails was written");
    }

    /**
     * The road behind a train is this trip's and, in front, as much of the road before it as its cars reach (OB-695): not
     * past a turn on either trip or between them, nor track with no length, nor twice round a loop.
     *
     * MUTATION: in StandingTrains.roadBehind drop the length, isMeasured, `been` or goesOn, or in goesOn the plain copy, the
     * block or the tile, and this fails.
     */
    @Test
    public void testTheRoadBehindATrainReachesOverItsTrips() throws Exception
    {
        Layout railway = Layout.forSettings();

        for (String name : new String[] {"A", "B", "C", "D", "E", "F"}) railway.createPoint(name, false, null);

        String[] cases =
        {
            "2 | A B C | C D E | C D E | a train of 2 lies on this trip's two rails alone",
            "3 | A B C | C D E | B C D E | a train of 3 reaches one rail of the trip before",
            "9 | A B C | C D E | A B C D E | a train of 9 reaches all of it",
            "9 | A B C | C B F | C B F | turned at the start, its cars lie ahead",
            "9 | A B C | C D C B | C D C B | turned on the way, they lie on neither trip's start",
            "9 | A B A F | F D E | B A F D E | the road goes back past a turn on the trip before",
            "9 | A B C | D E | D E | a road that does not reach the start was put in front",
            "9 | C D E C | C F | C D E C F | a loop is gone round once",
            "9 | D E C D E C | C F | C D E C F | a loop is gone round once"
        };

        for (String each : cases)
        {
            String[] c = each.split(" \\| ");
            assertEquals(behind(railway, Integer.valueOf(c[0]), c[1], c[2]), c[3], c[4]);
        }

        assertEquals(behind(railway, null, "A B C", "C D E"), "C D E", "with no length nothing is known to be under it");
        assertEquals(behind(railway, 9, null, "C D E"), "C D E", "a train with no road was given one");

        railway.getPoint("C").setReversing(true);
        assertEquals(behind(railway, 9, "A B C", "C D E"), "C D E", "a train sets off turned from a point that turns trains");
        railway.getPoint("C").setReversing(false);

        for (String copy : new String[] {"P", "Q"})
        {
            railway.createPoint(copy, false, null).setReversing(true);
            railway.getPoint(copy).setBlock("1");
        }

        assertEquals(behind(railway, 9, "A P", "Q D"), "A P D", "turned twice, the train goes on with its cars behind it");

        railway.getEdge("B", "C").setLength(0);
        assertEquals(behind(railway, 9, "A B C", "C D E"), "C D E", "nothing is known past a rail with no length");
    }

    /**
     * A point's road counts for the train standing there, by the side the point says it came in by (OB-695).
     *
     * MUTATION: in StandingTrains.roadRecordedAt drop the locomotive or the side, and this fails.
     */
    @Test
    public void testAPointsRoadIsItsOwnTrains() throws Exception
    {
        Layout railway = Layout.forSettings();

        for (String name : new String[] {"A", "B"}) railway.createPoint(name, false, null);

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
        assertNull(railway.standingTrains().roadRecordedAt(b, train), "the side was changed since, and the road still used");
    }

    /**
     * A train turned to another copy of its square covers what it covered there, and what the rail out on its side names
     * (OB-711).  Where no rail comes in by its side it is walked from its own copy alone.
     *
     * MUTATION: in `StandingTrains.walkOneTail` drop either walk, and this fails.
     */
    @Test
    public void testATurnedTrainIsWalkedFromTheCopyItCameInto() throws Exception
    {
        Layout railway = Layout.forSettings();

        for (String name : new String[] {"P in", "P out", "J", "A", "B"}) railway.createPoint(name, false, null);
        for (String copy : new String[] {"P in", "P out"}) railway.getPoint(copy).setBlock("1:5,5");

        testLaterSensors.rail(railway, "P out", "J", "1:5,4 1:0,4", 1, 1);
        testLaterSensors.rail(railway, "J", "P in", "1:5,4 1:5,5", 1, 1).setEntrySide("N");
        testLaterSensors.rail(railway, "A", "J", "1:1,4 1:0,4", 1, 1).setEntrySide("N");
        testLaterSensors.rail(railway, "B", "J", "1:1,3 1:0,4", 1, 1);

        Locomotive train = new MarklinLocomotive(null, 1, Locomotive.decoderType.MM2, "Road A");
        train.setTrainLength(3);

        railway.getPoint("P in").reserve(train).setArrivedFrom("N");
        assertEquals(covered(railway), "[1:5,4, 1:5,5]", "where it came in, up to the fork");
        railway.getPoint("P in").setLocomotive(null);

        Point out = railway.getPoint("P out");
        out.reserve(train).setArrivedFrom("N");
        assertEquals(covered(railway), "[1:5,4, 1:5,5]", "turned there");

        out.setY(5);
        assertEquals(covered(railway), "[1:0,4, 1:5,4, 1:5,5]", "turned, and the rail out reads north");

        out.setY(0);
        out.setX(5);
        out.setArrivedFrom("W");
        assertEquals(covered(railway), "[1:0,4, 1:5,4]", "no rail comes in by the west, the rail out leaves by it");
    }

    private static String covered(Layout railway)
    {
        return new TreeSet<>(railway.placesCoveredByStandingTrains().keySet()).toString();
    }

    /** The points a train of this length has behind it, having come `before` and driven `driven`. */
    private static String behind(Layout railway, Integer length, String before, String driven) throws Exception
    {
        Locomotive train = new MarklinLocomotive(null, 1, Locomotive.decoderType.MM2, "Road A");
        train.setTrainLength(length);

        List<Edge> road = StandingTrains.roadBehind(road(railway, before), road(railway, driven), train);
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
