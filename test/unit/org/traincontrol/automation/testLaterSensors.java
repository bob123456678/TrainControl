package org.traincontrol.automation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;

/**
 * Which later sensors a press counts a train at, and what a press is (FR-320), through LaterSensors alone on a railway
 * with no model.  `core.testALaterSensorCountsTheTrain` and `core.testItsOwnCarsCountNoTrain` are its integration tests.
 */
public class testLaterSensors
{
    /** The sensors the train finds occupied. */
    private final Set<String> occupied = new TreeSet<>();

    /** The time the sensors are read at, which passes only as the train waits, and what happens on the way. */
    private long now;

    private final Map<Long, Runnable> then = new TreeMap<>();

    private final Locomotive train = new MarklinLocomotive(null, 3200, Locomotive.decoderType.MM2, "Later A")
    {
        @Override
        public boolean isFeedbackSet(String name)
        {
            return true;
        }

        @Override
        public boolean getFeedbackState(String name)
        {
            return occupied.contains(name);
        }

        @Override
        public Locomotive delay(long ms)
        {
            now += ms;
            then.entrySet().removeIf(e ->
            {
                if (e.getKey() <= now) e.getValue().run();

                return e.getKey() <= now;
            });

            return this;
        }
    };

    @BeforeMethod
    public void on()
    {
        occupied.clear();
        then.clear();
        Layout.COUNT_LATER_SENSORS = true;
    }

    @AfterMethod(alwaysRun = true)
    public void off()
    {
        Layout.COUNT_LATER_SENSORS = false;
    }

    /**
     * Behind the start, on every road into it, the sensors as far back as the train reaches are not looked at: by its
     * length on measured track, four rails back where the track is not known.  With no length nothing is guessed, and
     * only the start's own is left out (D516).
     *
     * MUTATION: look back one rail only (RAILS_BACK 1), stop at the first rail of a measured road, or look back for a train
     * with no length, and this fails.
     */
    @Test
    public void testNoSensorItsCarsReachBackToIsLookedAt() throws Exception
    {
        assertEquals(lookedAt(15, 10), "[2, 3, 4, 5, 6]", "a train of 15 on rails of 10 reaches one sensor back on each road");
        assertEquals(lookedAt(10, 10), "[2, 3, 4, 5, 6]", "a train of 10 ends on the sensor 10 back");
        assertEquals(lookedAt(9, 10), "[1, 2, 3, 4, 5, 6, 11]", "a train of 9 ends short of the sensors 10 back");
        assertEquals(lookedAt(45, 10), "[5, 6]", "a train of 45 on rails of 10 reaches four sensors back");
        assertEquals(lookedAt(60, 10), "[]", "a train of 60 on rails of 10 reaches six sensors back");
        assertEquals(lookedAt(0, 10), "[1, 2, 3, 4, 5, 6, 11]", "a guess was made for a train with no length");
        assertEquals(lookedAt(null, 10), "[1, 2, 3, 4, 5, 6, 11]", "a guess was made for a train with no length");
        assertEquals(lookedAt(0, 0), "[1, 2, 3, 4, 5, 6, 11]", "a guess was made for a train with no length on unmeasured track");
        assertEquals(lookedAt(15, 0), "[5, 6]", "on unmeasured track a train may lie four rails back");
    }

    /** Which of sensors 1 to 6, one behind the other behind the start, and 11, on another road into it, a route past all looks at. */
    private String lookedAt(Integer length, int rail) throws Exception
    {
        Layout railway = Layout.forSettings();
        point(railway, "S", 50, null);
        String before = "S";

        for (int k = 1; k <= 6; k++, before = "B" + (k - 1))
        {
            point(railway, "B" + k, k, null);
            railway.createEdge("B" + k, before).setLength(rail);
        }

        point(railway, "C", 11, null);
        railway.createEdge("C", "S").setLength(rail);

        List<Edge> path = new ArrayList<>();
        before = "S";

        for (int sensor : new int[] {60, 1, 2, 3, 4, 5, 6, 11, 61})
        {
            point(railway, "R" + sensor, sensor, null);
            path.add(railway.createEdge(before, "R" + sensor));
            before = "R" + sensor;
        }

        Set<String> seen = new TreeSet<>(java.util.Comparator.comparing(Integer::valueOf));
        seen.addAll(ahead(new LaterSensors(railway, path.get(0), train, length), path, 0, null).keySet());
        assertTrue(seen.remove("61"), "precondition: the destination's sensor is not looked at");

        return seen.toString();
    }

    /**
     * On a built graph the sides are told apart by the square beside the start: the rail it leaves by leads to nothing
     * behind it, whichever way that rail runs, and a rail drawn one way only is behind it all the same.  The start's own
     * square is not counted, since the head may have only just entered it; one further back is, where its length is known.
     *
     * MUTATION: drop the test of the side, and the sensor ahead on the way out is left out; read only the rails that
     * arrive, and the one behind on the one-way rail is looked at; count no square, and a train of 8 reaches past W's.
     */
    @Test
    public void testTheWayOutIsNotBehindTheTrain() throws Exception
    {
        for (int length : new int[] {6, 8, 12})
        {
            Layout railway = Layout.forSettings();
            String[] squares = {"S east", "1:5,5", "S west", "1:5,5", "E", "1:8,5", "W", "1:3,5", "N", "1:5,3", "Z", "1:10,5",
                "V", "1:1,5", "X", "1:5,1"};
            for (int i = 0; i < 16; i += 2) point(railway, squares[i], i < 4 ? 50 : i / 2 - 1, squares[i + 1]);

            // East and on to Z, one-way west to W and V, and a road in from the north whose own square holds 4 of its 10
            Edge out = rail(railway, "S east", "E", "1:6,5 1:7,5 1:8,5", 2, 3, 5);
            rail(railway, "E", "S west", "1:7,5 1:6,5 1:5,5", 3, 2, 5);
            rail(railway, "E", "Z", "1:9,5 1:10,5", 1, 1);
            rail(railway, "S west", "W", "1:4,5 1:3,5", 6, 5);
            rail(railway, "W", "V", "1:2,5 1:1,5", 1, 1);
            rail(railway, "N", "S east", "1:5,4 1:5,5", 6, 4);
            rail(railway, "N", "X", "1:5,2 1:5,1", 1, 1);

            List<Edge> path = new ArrayList<>(Arrays.asList(out));
            String before = "E";

            for (int sensor : new int[] {1, 2, 3, 4, 5, 6})
            {
                point(railway, "R" + sensor, sensor, null);
                path.add(railway.createEdge(before, "R" + sensor));
                before = "R" + sensor;
            }

            // W's square is 5 long, N's not known, so V lies 12 behind the start and X 7
            assertEquals(ahead(new LaterSensors(railway, out, train, length), path, 0, null).keySet().toString(),
                length == 6 ? "[4, 5, 6]" : length == 8 ? "[4, 5]" : "[4]", "behind a train of " + length + " leaving east lie the"
                + " sensors west and north of it, 2 and 3, then V's 5 and X's 6 where it reaches them, and not 4");
        }
    }

    /**
     * The route is looked at up to the first point it may turn at, that one included; a sensor on it twice counts at its
     * first appearance, and one passed on the way counts no more.
     *
     * MUTATION: look past the turn; count a repeated sensor at its last point; or do not leave out the one waited for.
     */
    @Test
    public void testWhichPointsOfTheRouteAreLookedAt() throws Exception
    {
        Layout railway = Layout.forSettings();
        List<Edge> path = route(railway, 1, 2, 3, 2, 1, 4, 5);

        LaterSensors later = new LaterSensors(railway, path.get(0), train, 1);

        assertEquals(ahead(later, path, 0, null).toString(), "{2=1, 3=2, 4=5, 5=6}");
        assertEquals(ahead(later, path, 0, path.get(2).getEnd()).toString(), "{2=1, 3=2}", "past the turn at the third point");
        assertEquals(ahead(later, path, 1, null).toString(), "{3=2, 4=5, 5=6}", "the second point's sensor, passed, counts again");
        assertEquals(ahead(later, path, 6, null).toString(), "{}", "past the destination");
    }

    /**
     * A press is a change from clear to occupied, each held for the threshold while the run watches.
     *
     * MUTATION: settle a sensor at its first reading; or carry a clear reading over into the next wait.
     */
    @Test
    public void testAPressIsAHeldChangeFromClear() throws Exception
    {
        LaterSensors later = waiting();
        train.delay(250);
        occupied.add("3");
        long pressed = now;

        assertTrue(later.sees("1"), "a sensor pressed after a held clear is not seen");
        assertEquals(later.held("1", () -> false), 2, "the held press does not count at its point");
        assertTrue(now - pressed >= 201, "the press counted before it had held");

        later = waiting();
        train.delay(30);
        occupied.add("3");
        assertFalse(later.sees("1"), "a sensor clear for 30 ms counts as having been clear");
        train.delay(250);
        assertFalse(later.sees("1"), "and once it has been occupied a while");

        // Seen clear at the end of one wait, and occupied again as the next begins: the clear may have been a gap
        occupied.clear();
        later.look(true);
        train.delay(250);
        occupied.add("3");
        later.look(false);
        assertFalse(later.sees("1"), "a clear reading nobody watched to its end counts as held");
        train.delay(250);
        assertFalse(later.sees("1"));

        // Nor is it one where the sensor reads clear again as the next wait begins: that may be another gap
        occupied.clear();
        later.look(true);
        train.delay(250);
        later.look(false);
        occupied.add("3");
        assertFalse(later.sees("1"), "two clear readings with nobody watching between them count as one held");

        // A press begun as one wait ended and gone as the next begins: nobody saw it hold
        later = waiting();
        train.delay(250);
        later.look(true);
        occupied.add("3");
        later.look(true);
        train.delay(250);
        occupied.remove("3");
        later.look(false);
        assertFalse(later.sees("1"), "a press nobody watched to its end counts as held");
    }

    /**
     * Followed together, neither sensor's press costs the other's: a blip ends nothing, the next sensor's press counts
     * beside one, and of two held presses the furthest wins, unless the wait is over.
     *
     * MUTATION: answer NEXT once every press is let go; return the nearest; or go on once `over`.
     */
    @Test
    public void testEachSensorIsFollowedOnItsOwn() throws Exception
    {
        LaterSensors later = waiting();
        train.delay(250);

        occupied.add("3");
        assertTrue(later.sees("1"));
        then.put(now + 60, () -> occupied.remove("3"));
        assertEquals(later.held("1", () -> false), LaterSensors.NONE, "a blip of a later sensor ended the wait");

        // The next sensor from 60 ms on, held 260, the later one blipping before and during it
        occupied.add("3");
        assertTrue(later.sees("1"));
        then.put(now + 60, () -> occupied.add("1"));
        then.put(now + 80, () -> occupied.remove("3"));
        then.put(now + 180, () -> occupied.add("3"));
        then.put(now + 220, () -> occupied.remove("3"));
        then.put(now + 320, () -> occupied.remove("1"));
        assertEquals(later.held("1", () -> false), LaterSensors.NEXT, "the next sensor's own press was lost beside a blip");

        later = waiting();
        train.delay(250);
        occupied.addAll(Arrays.asList("1", "2", "3"));
        assertTrue(later.sees("1"));
        assertEquals(later.held("1", () -> false), 2, "of the presses that held, the furthest does not win");

        later = waiting();
        train.delay(250);
        occupied.add("3");
        assertTrue(later.sees("1"));
        assertEquals(later.held("1", () -> true), LaterSensors.NEXT, "a press counted once the wait was over");
    }

    /**
     * The option is read at each look: off, nothing is seen, and a press made meanwhile is none once it is on.
     *
     * MUTATION: read the sensors without asking the option, and the press made while it was off counts.
     */
    @Test
    public void testTheOptionIsReadAtEachLook() throws Exception
    {
        Layout.COUNT_LATER_SENSORS = false;
        LaterSensors later = waiting();
        train.delay(250);
        occupied.addAll(Arrays.asList("1", "3"));

        assertFalse(later.sees("1"), "with the option off a press ends the wait early");
        assertEquals(later.held("1", () -> false), LaterSensors.NEXT, "with the option off the wait's own answer is not the next sensor");

        occupied.remove("1");
        Layout.COUNT_LATER_SENSORS = true;
        assertFalse(later.sees("1"), "a press made before the option was on counts");

        occupied.remove("3");
        assertFalse(later.sees("1"));
        train.delay(250);
        occupied.add("3");
        assertTrue(later.sees("1"), "a press after the option was on does not count");

        Layout.COUNT_LATER_SENSORS = false;
        occupied.add("1");
        assertEquals(later.held("1", () -> false), LaterSensors.NEXT, "a press counted after the option was turned off");
    }

    /** Waiting for sensor 1 on a route past 2, 3 and 4, all read clear, the first look just taken. */
    private LaterSensors waiting() throws Exception
    {
        Layout railway = Layout.forSettings();
        List<Edge> path = route(railway, 1, 2, 3, 4);

        occupied.clear();
        LaterSensors later = new LaterSensors(railway, path.get(0), train, 1);
        later.clock = () -> now;
        later.lookPast(path, 0, p -> false);
        later.look(false);

        return later;
    }

    /** A route from S over new points on these sensors. */
    private static List<Edge> route(Layout railway, int... sensors) throws Exception
    {
        List<Edge> path = new ArrayList<>();
        point(railway, "S", 50, null);
        String before = "S";

        for (int k = 0; k < sensors.length; k++)
        {
            point(railway, "P" + k, sensors[k], null);
            path.add(railway.createEdge(before, "P" + k));
            before = "P" + k;
        }

        return path;
    }

    private static Map<String, Integer> ahead(LaterSensors later, List<Edge> path, int i, Point turn) throws Exception
    {
        later.lookPast(path, i, p -> p == turn);

        return later.ahead;
    }

    private static void point(Layout railway, String name, int sensor, String block) throws Exception
    {
        railway.createPoint(name, false, null).setS88(sensor);
        railway.getPoint(name).setBlock(block);
    }

    /** A rail over these squares, each with its length. */
    private static Edge rail(Layout railway, String from, String to, String squares, Integer... lengths) throws Exception
    {
        Edge e = railway.createEdge(from, to);
        e.setLength(Arrays.stream(lengths).mapToInt(n -> n).sum());
        e.setPlaces(Arrays.asList(squares.split(" ")), Arrays.asList(lengths));

        return e;
    }
}
