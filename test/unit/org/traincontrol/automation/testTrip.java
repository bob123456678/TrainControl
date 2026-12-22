package org.traincontrol.automation;

import java.util.Arrays;
import java.util.Iterator;
import java.util.Set;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

/**
 * What a running trip has done (FR-344) through Trip alone.  `core.testAnUnlockGivesBackOnlyWhatItHolds` and
 * `core.testTrainTailClearsEdges` are its integration tests.
 */
public class testTrip
{
    /**
     * The window and the route guard read a trip's edges, with no lock, while its train adds to them.
     *
     * MUTATION: make either set of Trip a `new java.util.HashSet<>()`, and this fails: the read throws.
     */
    @Test
    public void testItsEdgesAreReadWhileItsTrainAddsToThem() throws Exception
    {
        Edge first = new Edge(new Point("A", false, null), new Point("B", false, null));
        Edge second = new Edge(first.getEnd(), new Point("C", false, null));
        Trip trip = new Trip(null, null);

        for (Set<Edge> edges : Arrays.asList(trip.cleared, trip.releasedEarly))
        {
            edges.add(first);

            Iterator<Edge> reader = edges.iterator();

            edges.add(second);

            assertSame(reader.next(), first, "the edge there when the read began");
        }
    }
}
