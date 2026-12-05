package org.traincontrol.gui.widgets;

import java.awt.image.BufferedImage;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `LampArt` on its own (FR-232): Adam's design 44, off and lit, unturned on a clear square of 30 and 60 pixels.  Its
 * integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testLampArt
{
    private static final LampArt ART = new LampArt();

    /** The colors at the points x, y of {@code xy}, as hex ARGB words. */
    static String at(BufferedImage image, int... xy)
    {
        StringBuilder words = new StringBuilder();

        for (int i = 0; i < xy.length; i += 2) words.append(' ').append(Integer.toHexString(image.getRGB(xy[i], xy[i + 1])));

        return words.toString().trim();
    }

    private static BufferedImage lamp(int s, int state)
    {
        return testTilePen.drawn(s, p -> ART.draw(p, "lamp", state));
    }

    /**
     * It draws the lamp and nothing else.
     *
     * MUTATION: in `LampArt.draws`, take every kind starting with "l".
     */
    @Test
    public void testItDrawsOnlyTheLamp()
    {
        assertTrue(ART.draws("lamp"));

        for (String kind : new String[] {"link", "straight", "signal", "switch_left", "s88"}) assertFalse(ART.draws(kind), kind);
    }

    /**
     * Off: gray glass under a black outline, clear under it with no rays, the mast and its disc on the left and the
     * head's free end on the right, clear of the edge.
     *
     * MUTATION: make the glass #888888 in `LampArt.GLASS`.
     */
    @Test
    public void testTheGlassIsGrayWhenOff()
    {
        assertEquals(at(lamp(30, 0), 16, 7, 16, 10, 16, 12, 13, 14, 5, 15, 5, 26, 0, 0, 28, 7),
            "ff999999 ff000000 0 0 ff000000 ff000000 0 0", "the lamp off at 30");
        assertEquals(at(lamp(60, 0), 35, 15, 30, 21, 35, 23, 34, 28, 10, 35, 10, 52, 52, 12, 57, 12),
            "ff999999 ff000000 0 0 ff000000 ff000000 ff000000 0", "the lamp off at 60");
    }

    /**
     * Lit: the glass and four rays below it in today's lamp yellow, #FFFF00, clear between the rays and between them and
     * the glass.
     *
     * MUTATION: draw the rays #FFCC00 in `LampArt.draw`, as the drawing did.
     */
    @Test
    public void testTheGlassAndFourRaysAreYellowWhenLit()
    {
        assertEquals(at(lamp(30, 1), 16, 7, 16, 10, 13, 14, 15, 14, 17, 14, 19, 14, 21, 14, 24, 14, 26, 13),
            "ffffff00 ff000000 ffffff00 0 ffffff00 0 ffffff00 0 ffffff00", "the lamp lit at 30");
        assertEquals(at(lamp(60, 1), 35, 15, 30, 21, 35, 23, 26, 28, 30, 28, 34, 28, 43, 28, 52, 28, 57, 28),
            "ffffff00 ff000000 0 ffffff00 0 ffffff00 ffffff00 ffffff00 0", "the lamp lit at 60");
    }
}
