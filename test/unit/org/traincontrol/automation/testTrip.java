package org.traincontrol.automation;

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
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
     * MUTATION: make either list of Trip a `new java.util.ArrayList<>()`, and this fails: the read throws.
     */
    @Test
    public void testItsEdgesAreReadWhileItsTrainAddsToThem() throws Exception
    {
        Edge first = new Edge(new Point("A", false, null), new Point("B", false, null));
        Edge second = new Edge(first.getEnd(), new Point("C", false, null));
        Trip trip = new Trip(null, null);

        for (List<Edge> edges : Arrays.asList(trip.cleared, trip.releasedEarly))
        {
            edges.add(first);

            Iterator<Edge> reader = edges.iterator();

            edges.add(second);

            assertSame(reader.next(), first, "the edge there when the read began");
        }
    }

    /**
     * An edge the path drives twice is done with after its second pass, any other after its only one (OB-651).
     *
     * MUTATION: in `Trip.isDoneWith`, answer `passes.contains(e)`, and this fails.
     */
    @Test
    public void testAnEdgeDrivenTwiceIsDoneWithAfterItsSecondPass() throws Exception
    {
        Edge there = new Edge(new Point("A", false, null), new Point("B", false, null));
        Edge back = new Edge(there.getEnd(), there.getStart());
        Trip trip = new Trip(Arrays.asList(there, back, there), null);

        assertFalse(trip.isDoneWith(there, trip.cleared), "an edge not driven yet");

        trip.cleared.addAll(Arrays.asList(there, back));

        assertTrue(trip.isDoneWith(back, trip.cleared), "an edge driven once, passed");
        assertFalse(trip.isDoneWith(there, trip.cleared), "an edge with a second pass to come");

        trip.cleared.add(there);

        assertTrue(trip.isDoneWith(there, trip.cleared), "an edge passed for the second time");
    }
}
