package org.traincontrol.automation;

import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * When a sensor counts as pressed or clear (FR-363), through SensorReading alone.  `unit testLaterSensors` and
 * `core.testALaterSensorCountsTheTrain` are its integration tests.
 */
public class testSensorReading
{
    /**
     * A press and a clear each count from 201 ms on, once.
     *
     * MUTATION: compare with `>` in place of `>=`, or with a threshold 1 ms less, and this fails.
     */
    @Test
    public void testAChangeCountsOnceHeldForTheThreshold()
    {
        for (int ms : new int[] {200, 201, 202})
        {
            SensorReading r = clear();
            assertFalse(r.isPress(1000, true), "a press counts before it has held");
            assertEquals(r.isPress(1000 + ms, true), ms >= 201, "a press held " + ms + " ms");
            assertFalse(r.isPress(2000, true) && ms >= 201, "one press counts twice");

            r = new SensorReading();
            r.isPress(1000, false);
            r.isPress(1000 + ms, false);
            assertEquals(r.occupied, ms < 201, "a clear held " + ms + " ms");
        }
    }

    /**
     * A reading back in between starts the time again: short pulses are no press, and short gaps under a train no clear.
     *
     * MUTATION: keep `since` where the sensor reads as it last settled, and this fails.
     */
    @Test
    public void testShortPulsesAndGapsNeverAddUp()
    {
        SensorReading r = clear();
        for (int ms = 1000; ms < 2000; ms += 10) assertFalse(r.isPress(ms, ms / 100 % 2 == 0), "pulses of 100 ms make a press at " + ms);

        r = new SensorReading();
        for (int ms = 1000; ms < 2000; ms += 10)
        {
            r.isPress(ms, ms % 200 >= 60);
            assertTrue(r.occupied, "gaps of 60 ms make a clear at " + ms);
        }
    }

    /**
     * A new sensor counts as occupied, so one a train stands on is no press until it has been clear.
     *
     * MUTATION: start with `occupied = false`, and this fails.
     */
    @Test
    public void testOccupiedUntilKnownClear()
    {
        SensorReading r = new SensorReading();
        r.isPress(1000, true);

        assertFalse(r.isPress(1300, true), "a sensor occupied all along counts as pressed");
    }

    /**
     * Where the last look saw the change begin and the next, past the threshold, sees the sensor read otherwise again, a
     * clear counts and a press does not; the press ending that clear is timed from this look.
     *
     * MUTATION: drop `(occupied || reads)`, or ask it of a clear too; or drop `held ||`, and the new press has no start of
     * its own: each fails here.
     */
    @Test
    public void testAChangeGoneAtTheNextLook()
    {
        SensorReading r = clear();
        r.isPress(1000, true);
        assertFalse(r.isPress(1300, false), "a press already gone counts");
        assertFalse(r.occupied, "a press already gone is kept as the sensor's state");

        r = new SensorReading();
        r.isPress(1000, false);
        assertFalse(r.isPress(1300, true), "the press that ends a clear counts at once");
        assertFalse(r.occupied, "a clear held until now does not count");
        assertFalse(r.isPress(1500, true), "that press is timed from before it was seen");
        assertTrue(r.isPress(1501, true), "that press never counts");
    }

    private static SensorReading clear()
    {
        SensorReading r = new SensorReading();
        r.occupied = false;

        return r;
    }
}
