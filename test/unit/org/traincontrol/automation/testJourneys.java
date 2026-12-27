package org.traincontrol.automation;

import java.util.Collections;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;
import static org.testng.Assert.*;

/**
 * Layout's turning rules (FR-343) through Journeys alone, on a railway with no model: what one copy of a square says
 * for the others.  `core.testNonReversibleTrains` and `core.testReversalIsAboutTheTrainAndTheStation` are its
 * integration tests.
 */
public class testJourneys
{
    /**
     * The end of a trip takes its train off the railway's lists; one that is no longer the train's leaves both alone.
     *
     * MUTATION: drop the test for another's trip from Journeys.endTrip, and this fails.
     */
    @Test
    public void testATripEndsItselfAlone() throws Exception
    {
        Layout railway = squares();
        Locomotive train = new MarklinLocomotive(null, 1, MarklinLocomotive.decoderType.MM2, "FR344");
        Trip ended = new Trip(Collections.<Edge>emptyList(), null), next = new Trip(ended.path, null);

        railway.trips.put(train, next);
        railway.activeLocomotives.put(train, next.path);
        railway.journeys().endTrip(train, ended);

        assertSame(railway.trips.get(train), next, "a dispatch ended another's trip of the same train (OB-631)");
        assertTrue(railway.activeLocomotives.containsKey(train), "and took the train off the run list");

        railway.journeys().endTrip(train, next);

        assertTrue(railway.trips.isEmpty() && railway.activeLocomotives.isEmpty(), "a trip that ended is still kept");
    }

    /** A blank railway: A and B two copies of one square, B a turning copy, and C a square of its own. */
    private static Layout squares() throws Exception
    {
        Layout railway = Layout.forSettings();

        for (String name : new String[] {"A", "B", "C"}) railway.createPoint(name, false, null);

        railway.getPoint("A").setBlock("square");
        railway.getPoint("B").setReversing(true).setBlock("square");

        return railway;
    }

    /**
     * A train may turn on a square when any copy of it says so; a point with no square answers for itself.
     *
     * MUTATION: in Journeys.onAnyCopy, `return false;` in place of the loop over the other copies, and this fails.
     */
    @Test
    public void testAnyCopyOfASquareLetsATrainTurn() throws Exception
    {
        Layout railway = squares();

        assertTrue(railway.journeys().mayReverseAt(railway.getPoint("A")), "the turning copy does not count");
        assertFalse(railway.journeys().mayReverseAt(railway.getPoint("C")), "a plain square of its own turns trains");
    }

    /**
     * Turning is compulsory only where every copy of the square turns trains: one plain copy makes it a choice.
     *
     * MUTATION: drop `&& !other.isReversing()` from Journeys.turnsEveryTrainAt, and this fails.
     */
    @Test
    public void testATurnIsCompulsoryOnlyWhereEveryCopyTurns() throws Exception
    {
        Layout railway = squares();

        railway.getPoint("A").setReversing(true);

        assertTrue(railway.journeys().turnsEveryTrainAt(railway.getPoint("A")), "two turning copies are a choice");

        railway.getPoint("B").setReversing(false);

        assertFalse(railway.journeys().turnsEveryTrainAt(railway.getPoint("A")), "a plain copy turns every train");
    }
}
