package org.traincontrol.gui.widgets;

import java.awt.image.BufferedImage;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `SensorArt` on its own (FR-232): the three feedback sensors, each unturned on a clear square, free and occupied.  Its
 * integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testSensorArt
{
    private static final SensorArt ART = new SensorArt();

    /** SensorArt's square of {@code kind} in {@code state}, unturned, {@code s} pixels. */
    static BufferedImage drawn(String kind, int state, int s)
    {
        return testTilePen.drawn(s, p -> ART.draw(p, kind, state));
    }

    /** Each pixel "x,y" in {@code spec} has the ARGB color in hex after it. */
    static void argb(BufferedImage image, String what, String spec)
    {
        Matcher m = Pattern.compile("([0-9]+),([0-9]+) ([0-9a-f]+)").matcher(spec);

        while (m.find())
        {
            int at = image.getRGB(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
            assertEquals(Integer.toHexString(at), m.group(3), what + ": " + m.group());
        }
    }

    /**
     * It draws the three sensors and nothing else.
     *
     * MUTATION: drop "s88_double_curve" from `SensorArt.draws`.
     */
    @Test
    public void testItDrawsTheSensors()
    {
        for (String kind : new String[] {"s88", "s88_curve", "s88_double_curve"}) assertTrue(ART.draws(kind), kind);
        for (String kind : new String[] {"straight", "curve", "signal", "lamp"}) assertFalse(ART.draws(kind), kind);
    }

    /**
     * The straight sensor: a black ring on the rail's middle, white inside when free; occupied, yellow inside with a red
     * arrow in from the north and the south.
     *
     * MUTATION: make the occupied ring white inside (`state == 1 ? Color.WHITE : ...`) in `SensorArt.draw`.
     */
    @Test
    public void testTheStraightSensor()
    {
        argb(drawn("s88", 0, 60), "free", "30,30 ffffffff 30,19 ff000000 5,30 ff000000 30,4 0");
        argb(drawn("s88", 1, 60), "occupied", "30,30 ffffff00 30,19 ff000000 30,4 ffe60000 30,55 ffe60000 5,45 0");
        argb(drawn("s88", 1, 30), "occupied at 30", "15,15 ffffff00 14,2 ffe60000 15,27 ffe60000");
    }

    /**
     * The curved sensors: the ring sits on the south-east chord's middle, its arrows in from the north and the west; the
     * double one has the north-west chord with its dash as well.
     *
     * MUTATION: in `SensorArt.arrows`, point the curves' second arrow in from the south (`'S'`).
     */
    @Test
    public void testTheCurvedSensors()
    {
        argb(drawn("s88_curve", 1, 60), "curve", "45,45 ffffff00 45,5 ffe60000 5,45 ffe60000 45,52 ffffff00 15,15 0");
        argb(drawn("s88_double_curve", 0, 60), "double curve", "45,45 ffffffff 15,15 ff999999 45,5 0");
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
        argb(drawn("s88", 1, 46), "a straight at 46", "21,3 ffe60000 23,3 ffe60000 24,3 0 20,3 0");
        BufferedImage curve = drawn("s88_curve", 1, 30);
        argb(curve, "a curve at 30", "22,2 ffe60000");

        for (int x : new int[] {21, 23})
        {
            int alpha = curve.getRGB(x, 2) >>> 24;
            assertTrue(alpha > 0x60 && alpha < 0xa0, "a curve at 30: the shaft's side at " + x + " is soft: " + alpha);
        }
    }
}
