package org.traincontrol.automation;

import org.traincontrol.base.Locomotive;

/** A sensor as it last settled, occupied until known clear, and since when it has read otherwise, or -1 (FR-363). */
final class SensorReading
{
    boolean occupied = true;
    long since = -1;

    /** Whether this reading makes it a press.  A change counts once held for the threshold, a press only if still on. */
    boolean isPress(long now, boolean reads)
    {
        boolean held = since >= 0 && now - since >= Locomotive.FEEDBACK_DURATION_THRESHOLD && (occupied || reads);
        if (held) occupied = !occupied;
        if (reads == occupied) since = -1;
        else if (held || since < 0) since = now;
        return held && occupied;
    }
}
