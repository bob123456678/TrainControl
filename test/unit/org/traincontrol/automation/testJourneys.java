package org.traincontrol.automation;

import org.testng.annotations.Test;
import static org.testng.Assert.*;

/**
 * Layout's journeys and turning rules (FR-343) through Journeys alone, on a railway with no model: what one copy of a
 * square says for the others.  `core.testNonReversibleTrains` and `core.testReversalIsAboutTheTrainAndTheStation` are
 * its integration tests.
 */
public class testJourneys
{
    /** A blank railway with these sensorless points, the first two copies of one square ("square"). */
    private static Layout copies(String... names) throws Exception
    {
        Layout railway = Layout.forSettings();

        for (String name : names) railway.createPoint(name, false, null);

        railway.getPoint(names[0]).setBlock("square");
        railway.getPoint(names[1]).setBlock("square");

        return railway;
    }

    /**
     * A train may turn on a square when any copy of it says so, not only the copy it stands on; a point with no square
     * answers for itself.
     *
     * MUTATION: in Journeys.onAnyCopy, `return false;` in place of the loop over the other copies, and this fails.
     */
    @Test
    public void testAnyCopyOfASquareLetsATrainTurn() throws Exception
    {
        Layout railway = copies("Plain", "Turning", "Alone");

        railway.getPoint("Turning").setReversing(true);

        assertTrue(railway.journeys().mayReverseAt(railway.getPoint("Plain")), "the turning copy does not count");
        assertFalse(railway.journeys().mayReverseAt(railway.getPoint("Alone")), "a point with no square turns trains");
    }

    /**
     * A square is a station when any copy of it is a destination, so a copy built as no destination still belongs to it.
     *
     * MUTATION: Journeys.isAStationSquare reads `point.isDestination()` alone, and this fails.
     */
    @Test
    public void testACopyOfAStationIsAStationSquare() throws Exception
    {
        Layout railway = copies("Barred", "Platform", "Siding");

        railway.getPoint("Platform").setDestination(true);

        assertTrue(railway.journeys().isAStationSquare(railway.getPoint("Barred")), "the platform copy does not count");
        assertFalse(railway.journeys().isAStationSquare(railway.getPoint("Siding")), "a siding is a station");
    }

    /**
     * Turning is compulsory only where every copy of the square turns trains: one copy a train may run through makes it
     * a choice.
     *
     * MUTATION: drop `&& !other.isReversing()` from Journeys.turnsEveryTrainAt, and this fails.
     */
    @Test
    public void testATurnIsCompulsoryOnlyWhereEveryCopyTurns() throws Exception
    {
        Layout railway = copies("End", "Loop", "Other");

        railway.getPoint("End").setTerminus(true);
        railway.getPoint("Loop").setReversing(true);

        assertTrue(railway.journeys().turnsEveryTrainAt(railway.getPoint("End")), "a terminus and a turning copy let a"
            + " train run through");

        railway.getPoint("Loop").setReversing(false);

        assertFalse(railway.journeys().turnsEveryTrainAt(railway.getPoint("End")), "a plain copy turns every train");
    }
}
