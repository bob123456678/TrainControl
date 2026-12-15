package org.traincontrol.automation;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

/**
 * Where trains stand (FR-343) through StandingTrains alone, on a railway with no model: the road a train came in on, as
 * the file keeps it.  `core.testATrainIsDispatchedOnce` and `regression.testTheTailCanBeGivenInTheEditor` are its
 * integration tests.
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
}
