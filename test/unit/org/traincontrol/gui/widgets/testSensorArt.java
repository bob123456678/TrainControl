package org.traincontrol.gui.widgets;

import java.awt.image.BufferedImage;
import static org.testng.Assert.*;
import static org.traincontrol.gui.widgets.testTilePen.argb;
import static org.traincontrol.gui.widgets.testTilePen.drawn;
import org.testng.annotations.Test;

/**
 * `SensorArt` on its own (FR-232): the three feedback sensors, each unturned on a clear square, free and occupied.  Its
 * integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testSensorArt
{
    private static final SensorArt ART = new SensorArt();

    /**
     * It draws the three sensors and nothing else.
     *
     * MUTATION: drop "s88_double_curve" from `SensorArt.draws`.
     */
    @Test
    public void testItDrawsTheSensors()
    {
        testTilePen.draws(ART, "s88 s88_curve s88_double_curve", "straight curve signal lamp");
    }

    /**
     * The straight sensor: a black ring on the rail's middle, white inside when free; occupied, yellow inside with a red
     * arrow in from the north and the south.
     *
     * MUTATION: make the occupied ring white inside (`state == 1 ? Color.WHITE : ...`) in `SensorArt.draw`, or the
     * straight ring's outer radius 11.75.
     */
    @Test
    public void testTheStraightSensor()
    {
        argb(drawn(ART, "s88", 0, 60), "free", "30,30 ffffffff 30,19 ff000000 30,17 99000000 5,30 ff000000 30,4 0");
        argb(drawn(ART, "s88", 1, 60), "occupied", "30,30 ffffff00 30,19 ff000000 30,4 ffe60000 30,55 ffe60000 5,45 0");
        argb(drawn(ART, "s88", 1, 30), "occupied at 30", "15,15 ffffff00 14,2 ffe60000 15,27 ffe60000");
    }

    /**
     * The curved sensors: the ring sits on the south-east chord's middle, its arrows in from the north and the west, and
     * a dark line crosses the dash beside it from 46 px; the double one has the north-west chord with its dash as well.
     *
     * MUTATION: in `SensorArt.arrows`, point the curves' second arrow in from the south (`'S'`); or in `SensorArt.draw`,
     * leave out the dark line.
     */
    @Test
    public void testTheCurvedSensors()
    {
        assertTrue((drawn(ART, "s88_double_curve", 0, 120).getRGB(105, 67) & 0xff) < 0x40, "the dark line at (105,67)");
        argb(drawn(ART, "s88_curve", 1, 60), "curve", "45,45 ffffff00 45,5 ffe60000 5,45 ffe60000 45,52 ffffff00 "
            + "15,15 0");
        argb(drawn(ART, "s88_double_curve", 0, 60), "double curve", "45,45 ffffffff 15,15 ff999999 45,5 0");
    }

    /**
     * An arrow's shaft has crisp sides where it can: at 46 it is 3 whole pixels wide, however its axis falls; at 30 the
     * curves' shaft is a pixel's middle, so it stays soft each side, as the 30 art's.
     *
     * MUTATION: in `SensorArt.arrow`, center the shaft on its axis always (`left = c - w / 2`).
     */
    @Test
    public void testAnArrowsShaftIsCrisp()
    {
        BufferedImage curve = drawn(ART, "s88_curve", 1, 30);
        argb(drawn(ART, "s88", 1, 46), "a straight at 46", "21,3 ffe60000 23,3 ffe60000 24,3 0 20,3 0");
        argb(curve, "a curve at 30", "22,2 ffe60000");

        for (int x : new int[] {21, 23})
        {
            int alpha = curve.getRGB(x, 2) >>> 24;
            assertTrue(alpha > 0x60 && alpha < 0xa0, "a curve at 30: the shaft's side at " + x + " is soft: " + alpha);
        }
    }
}
