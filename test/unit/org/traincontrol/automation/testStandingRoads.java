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
 * Edges alone: `StandingTrains.cameInAt` and `whatItHasDriven`, `LayoutStandingRules.sideLeftBy` and `leavesBy`,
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

    private static Point cameInAt(Edge rail, Point here, String side, Edge walkedLast) throws Exception
    {
        return (Point) call(new StandingTrains(null), StandingTrains.class, "cameInAt",
            new Class<?>[] {Edge.class, Point.class, String.class, Edge.class}, rail, here, side, walkedLast);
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
     * A tail goes back over a rail of its road that ENDS at its square, whatever copy of it, or STARTS there (a road the
     * operator gave, laid the other way): at rest by the side recorded, behind that straight on, not past a turn.
     *
     * MUTATION: in `cameInAt` take `rail.getEnd()` alone, or drop the side or `goesOn`, and this fails.
     */
    @Test
    public void testATailGoesBackAlongTheRoad() throws Exception
    {
        Point a = at("A", null);
        Point b = at("B", null);
        Point c = at("C", null);
        Point d = at("D", null);

        Edge in = edge(a, b);
        in.setEntrySide("W");
        Point twin = at("B1", "twins");

        assertSame(cameInAt(in, b, null, null), b, "the edge ending at B, no side recorded");
        assertSame(cameInAt(in, b, "w", null), b, "the edge ending at B, by the side recorded");
        assertNull(cameInAt(in, b, "E", null), "the side was changed since the road was driven");
        assertSame(cameInAt(edge(b, a), b, null, null), b, "a road laid the other way comes in where it starts");
        assertSame(cameInAt(edge(a, twin), at("B2", "twins"), null, null), twin, "a copy of the square counts as the square");
        assertNull(cameInAt(edge(a, c), b, null, null), "a road that never reaches here says nothing");

        assertSame(cameInAt(in, b, "E", edge(b, d)), b, "straight on, and the side is of the square it stands on alone");
        assertNull(cameInAt(in, b, null, edge(b, a)), "it turned there, and its cars lie ahead");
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
