package org.traincontrol.automation;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;
import org.traincontrol.model.ViewListener;
import static org.testng.Assert.*;

/**
 * Layout's route search (FR-343) through RouteSearch alone, on a fake model: the visit history by name, which
 * stations a route runs through, the sensor rules' costs, and the searches that may or may not pass a stop-only
 * station.  `core.testRoutePicking` is its integration test: pickPath by each rule on a railway with a station.
 */
public class testRouteSearch
{
    /** A model with no trains and every feedback, answering nothing else. */
    private static ViewListener model()
    {
        return (ViewListener) Proxy.newProxyInstance(ViewListener.class.getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
            {
                Class<?> type = method.getReturnType();

                if (type == boolean.class) return "isFeedbackSet".equals(method.getName());

                return type == int.class ? (Object) 0 : type == long.class ? (Object) 0L
                    : type == double.class ? (Object) 0.0 : null;
            });
    }

    /** North, a station in the middle on sensor 2, and South, joined one way; the middle one is stop-only if asked. */
    private static Layout threeInARow(boolean stopOnly) throws Exception
    {
        Layout layout = new Layout(model());

        layout.createPoint("North", true, "1");
        layout.createPoint("Middle", true, "2");
        layout.createPoint("South", true, "3");
        layout.createEdge("North", "Middle");
        layout.createEdge("Middle", "South");
        layout.getPoint("Middle").setStopOnly(stopOnly);

        return layout;
    }

    private static List<Edge> northToSouth(Layout layout)
    {
        return Arrays.asList(layout.getEdge("North", "Middle"), layout.getEdge("Middle", "South"));
    }

    /**
     * The history goes out by name and comes back by name; a name the new layout lacks is dropped.
     *
     * MUTATION: drop `if (last != null)` in RouteSearch.getVisitHistory and this fails: unvisited squares come back.
     */
    @Test
    public void testTheVisitHistoryComesBackByName() throws Exception
    {
        Layout before = threeInARow(false);

        before.noteArrivalForTest("Middle");

        Map<String, Long> history = before.routes().getVisitHistory();

        assertEquals(history.keySet(), Collections.singleton("Middle"), "only the square a train reached has a visit");

        Map<String, Long> withAStranger = new HashMap<>(history);

        withAStranger.put("Gone", 1L);

        Layout after = threeInARow(false);

        after.routes().restoreVisitHistory(withAStranger);

        assertEquals(after.routes().getVisitHistory(), history, "the rebuilt layout holds the visits it has squares for");
    }

    /**
     * A route runs through a stop-only station only between its ends: it may end there or leave from there.
     *
     * MUTATION: loop to `i < path.size()` in RouteSearch.stopOnlyStationRunThrough and a route ending there fails.
     */
    @Test
    public void testAStopOnlyStationIsRunThroughOnlyBetweenItsEnds() throws Exception
    {
        Layout layout = threeInARow(true);
        List<Edge> through = northToSouth(layout);

        assertEquals(layout.routes().stopOnlyStationRunThrough(through), layout.getPoint("Middle"),
            "a route over the stop-only station did not name it");
        assertNull(layout.routes().stopOnlyStationRunThrough(through.subList(0, 1)), "a route ending there runs through it");
        assertNull(layout.routes().stopOnlyStationRunThrough(through.subList(1, 2)), "a route leaving it runs through it");
    }

    /**
     * Fewest and most sensors are mirrors, and a random rule does not rank at all.
     *
     * MUTATION: drop the minus on MOST_POINTS in RouteSearch.costOf and this fails.
     */
    @Test
    public void testTheSensorRulesAreMirrors() throws Exception
    {
        Layout layout = threeInARow(false);
        List<Edge> route = northToSouth(layout);

        layout.setPathPreference(Layout.PathPreference.FEWEST_POINTS);
        int fewest = layout.routes().costOf(route);

        layout.setPathPreference(Layout.PathPreference.MOST_POINTS);
        int most = layout.routes().costOf(route);

        layout.setPathPreference(Layout.PathPreference.RANDOM);

        assertTrue(fewest > 0, "the route crosses sensors, so fewest-sensors gives it a cost");
        assertEquals(most, -fewest, "most sensors is not the mirror of fewest");
        assertEquals(layout.routes().costOf(route), 0, "a random rule ranked a route");
    }

    /**
     * With no switch settings named, a way that joins the direct one a square later is found at every ask, whichever
     * square the search takes first (OB-802).
     *
     * MUTATION: in RouteSearch.bfsBySettings, note each step as reached when it is taken, and about half the asks miss it.
     */
    @Test
    public void testAWayAroundIsFoundAtEveryAsk() throws Exception
    {
        Layout layout = threeInARow(false);
        layout.createPoint("Siding", false, null);
        layout.createEdge("North", "Siding");
        layout.createEdge("Siding", "Middle");

        List<Edge> around = Arrays.asList(layout.getEdge("North", "Siding"), layout.getEdge("Siding", "Middle"),
            layout.getEdge("Middle", "South"));
        int missed = 0;

        for (int ask = 0; ask < 400; ask++)
        {
            if (!around.equals(layout.bfs(layout.getPoint("North"), layout.getPoint("South"),
                Collections.singletonList(northToSouth(layout))))) missed++;
        }

        assertEquals(missed, 0, "of 400 asks missed the way around");
    }

    /**
     * Autonomy's search stops at a stop-only station; Return Home's and the track question go through it.
     *
     * MUTATION: pass false for throughStopOnly in RouteSearch.bfsGoingHome and this fails.
     */
    @Test
    public void testOnlyReturnHomeAndTheTrackPassAStopOnlyStation() throws Exception
    {
        Layout layout = threeInARow(true);
        Point north = layout.getPoint("North");
        Point south = layout.getPoint("South");

        assertNull(layout.bfs(north, south, null), "autonomy's search ran through the stop-only station");
        assertEquals(layout.routes().bfsGoingHome(north, south, null), northToSouth(layout),
            "Return Home's search did not go through the stop-only station");
        assertTrue(layout.routes().anyTrackRouteBetween(north, south), "the track question stopped at the station");

        layout.getPoint("Middle").setStopOnly(false);

        assertEquals(layout.bfs(north, south, null), northToSouth(layout), "without the mark, autonomy's search stopped");
    }
}
