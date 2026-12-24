package org.traincontrol.automation;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

/**
 * Which way a standing train's road goes back, and which side of its square a train leaves by (FR-298), on Points and
 * Edges alone: `StandingTrains.cameFromAlong` and `whatItHasDriven`, `LayoutStandingRules.sideLeftBy` and `leavesBy`,
 * all private, read through reflection.  `core.testStandingRulesAnswerAsTheDoorsDo` and the tail tests are their
 * integration tests.
 */
public class testStandingRoads
{
    private static Point at(String name, String block) throws Exception
    {
        return new Point(name, false, null).setBlock(block);
    }

    private static Edge edge(Point from, Point to)
    {
        return new Edge(from, to);
    }

    private static Object call(Object target, Class<?> owner, String name, Class<?>[] types, Object... args) throws Exception
    {
        Method method = owner.getDeclaredMethod(name, types);

        method.setAccessible(true);

        return method.invoke(target, args);
    }

    private static Point cameFromAlong(List<Edge> road, Point here, String... walked) throws Exception
    {
        return (Point) call(new StandingTrains(null), StandingTrains.class, "cameFromAlong",
            new Class<?>[] {List.class, Point.class, Set.class}, road, here, new HashSet<>(Arrays.asList(walked)));
    }

    @SuppressWarnings("unchecked")
    private static List<Edge> driven(List<Edge> path, Point head, Point... milestones) throws Exception
    {
        Class<?>[] types = {List.class, Point.class, List.class};

        return (List<Edge>) call(new StandingTrains(null), StandingTrains.class, "whatItHasDriven", types, path, head,
            Arrays.asList(milestones));
    }

    private static String sideLeftBy(String square, String... places) throws Exception
    {
        return (String) call(null, LayoutStandingRules.class, "sideLeftBy", new Class<?>[] {Point.class, Edge.class},
            copyOn(square, null), leaving(places));
    }

    private static Point copyOn(String square, String facing) throws Exception
    {
        Point copy = new Point("copy", false, null);

        copy.setSquare(square);
        copy.setCopyFacing(facing);

        return copy;
    }

    private static Edge leaving(String... places) throws Exception
    {
        Edge out = edge(at("a", null), at("b", null));

        out.setPlaces(Arrays.asList(places), new ArrayList<>(Collections.nCopies(places.length, 1)));

        return out;
    }

    /**
     * A tail goes back along the edge that ENDED at its square, the later arrival where a road passes it twice, and
     * along an edge that STARTS there only where none ended there (a road the operator gave, laid the other way).
     *
     * MUTATION: in `cameFromAlong`, loop over `{true}` instead of `{true, false}`, and a road laid the other way names no
     * square to go back to.
     */
    @Test
    public void testATailGoesBackAlongTheRoad() throws Exception
    {
        Point a = at("A", null);
        Point b = at("B", null);
        Point c = at("C", null);
        Point d = at("D", null);

        assertSame(cameFromAlong(Arrays.asList(edge(a, b), edge(b, c)), c), b, "the edge ending at C leads back to B");
        assertSame(cameFromAlong(Arrays.asList(edge(a, b), edge(d, b)), b), d, "a road passing B twice: the later arrival");
        assertSame(cameFromAlong(Arrays.asList(edge(b, a)), b), a, "a road laid the other way goes back to where it starts");
        assertSame(cameFromAlong(Arrays.asList(edge(b, a), edge(c, b)), b), c, "an edge ending here beats one starting here");
        Point twin = at("B1", "twins");

        assertSame(cameFromAlong(Arrays.asList(edge(a, twin)), at("B2", "twins")), a, "a copy of the square counts as the square");
        assertNull(cameFromAlong(Arrays.asList(edge(a, twin)), at("B2", "twins"), "A"), "a square already walked is not gone back to");
        assertNull(cameFromAlong(null, b), "no road says nothing");
        assertNull(cameFromAlong(Arrays.asList(edge(a, b), edge(c, null)), d), "a road that never reaches here says nothing");
    }

    /**
     * What a running train has driven ends at the visit it is on of the point it is at, though the path passes that point
     * before or after, or sets off from it (OB-651), and is nothing at the start or where the milestones are another
     * path's.
     *
     * MUTATION: in `StandingTrains.whatItHasDriven`, take `indexOf` for `lastIndexOf`, and the way since the first visit
     * is dropped; or drop the test of `getEnd() != head`, and another path's milestones name a road.
     */
    @Test
    public void testWhatATrainHasDrivenEndsWhereItIs() throws Exception
    {
        Point a = at("A", null), b = at("B", null), c = at("C", null);
        Point[] milestones = {a, b, c, b, a, c};
        List<Edge> path = new ArrayList<>();

        for (int i = 1; i < milestones.length; i++) path.add(edge(milestones[i - 1], milestones[i]));

        for (int driven = 0; driven <= path.size(); driven++)
        {
            assertEquals(driven(path, milestones[driven], Arrays.copyOf(milestones, driven + 1)), path.subList(0, driven),
                "edges driven: " + driven);
        }

        assertTrue(driven(path, c, a, c).isEmpty(), "the milestones of another path are nothing driven");
        assertTrue(driven(path, a, c, b, c, b, c, b, a).isEmpty(), "nor are more of them than the path has edges");
    }

    /**
     * A square's side a train leaves by is read off the first place its edge runs over: next to the square on the
     * same page it is the side the neighbor lies on, y growing southward.
     *
     * MUTATION: in `sideLeftBy`, swap "S" and "N" and this fails.
     */
    @Test
    public void testASideIsReadOffTheNeighbor() throws Exception
    {
        assertEquals(sideLeftBy("Main:3,3", "Main:4,3"), "E");
        assertEquals(sideLeftBy("Main:3,3", "Main:2,3"), "W");
        assertEquals(sideLeftBy("Main:3,3", "Main:3,4/2"), "S");
        assertEquals(sideLeftBy("Main:3,3", "Main:3,2"), "N");
    }

    /**
     * Where the build does not say, there is no side: a place two squares away, on another page, none at all, or one
     * that is not numbers.
     *
     * MUTATION: in `sideLeftBy`, drop the `!= 1` test (or catch only ArrayIndexOutOfBoundsException) and this fails.
     */
    @Test
    public void testNoSideWhereTheBuildSaysNothing() throws Exception
    {
        String none = StandingRules.NO_SIDE;

        assertEquals(sideLeftBy("Main:3,3", "Main:5,3"), none, "two squares away");
        assertEquals(sideLeftBy("Main:3,3", "Main:4,4"), none, "a diagonal");
        assertEquals(sideLeftBy("Main:3,3", "Other:4,3"), none, "another page");
        assertEquals(sideLeftBy("Main:3,3"), none, "an edge that names no place");
        assertEquals(sideLeftBy("Main:3,3", "Main:x,3"), none, "not a number");
        assertEquals(sideLeftBy("Main:3,3", "Main:4"), none, "one number");
        assertEquals(sideLeftBy("Main:3", "Main:4,3"), none, "a square of one number");
        assertEquals(sideLeftBy(null, "Main:4,3"), none, "a copy with no square");
    }

    /**
     * An edge leaves a copy with no facing by the side it runs toward, or by one the build does not name; a copy with a
     * facing lets every edge out by the side asked.
     *
     * MUTATION: in `leavesBy`, drop `|| by.equals(StandingRules.NO_SIDE)` and an edge the build does not name stops
     * letting trains out.
     */
    @Test
    public void testAnEdgeLeavesByTheSideItRunsToward() throws Exception
    {
        Class<?>[] types = {Point.class, Edge.class, String.class};
        Point plain = copyOn("Main:3,3", null);

        assertEquals(call(null, LayoutStandingRules.class, "leavesBy", types, plain, leaving("Main:4,3"), "E"), true);
        assertEquals(call(null, LayoutStandingRules.class, "leavesBy", types, plain, leaving("Main:4,3"), "W"), false);
        assertEquals(call(null, LayoutStandingRules.class, "leavesBy", types, plain, leaving("Main:9,9"), "W"), true,
            "an edge the build does not name may leave by any side");
        assertEquals(call(null, LayoutStandingRules.class, "leavesBy", types, copyOn("Main:3,3", "N"),
            leaving("Main:4,3"), "W"), true, "a copy with a facing takes the side asked");
    }
}
