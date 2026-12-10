package org.traincontrol.gui.widgets;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;

/**
 * `TurningArc` on its own: its size, and a step each frame that comes round again.  Its integration claims are
 * `ui.testTheWindowShowsTheConnection` and `regression.testTheAutoTabWaitsForTheTrains`.
 */
public class testTurningArc
{
    /**
     * The mark is square, the size it was made with.
     *
     * MUTATION: `getIconHeight` returns `size / 2`.
     */
    @Test
    public void testTheMarkIsAsBigAsAsked()
    {
        TurningArc arc = new TurningArc(14);

        assertEquals(arc.getIconWidth(), 14, "the mark is not as wide as asked");
        assertEquals(arc.getIconHeight(), 14, "the mark is not as tall as asked");
    }

    /**
     * Each step turns the arc, and twelve steps bring it back where it started.
     *
     * MUTATION: `advance` adds 360 instead of 330, and the arc never turns.
     */
    @Test
    public void testEachStepTurnsTheArcAndTwelveComeRound()
    {
        TurningArc arc = new TurningArc(20, Color.BLACK);
        int[] start = pixels(arc);

        arc.advance();

        assertFalse(Arrays.equals(pixels(arc), start), "a step did not turn the arc");

        for (int step = 1; step < 12; step++) arc.advance();

        assertTrue(Arrays.equals(pixels(arc), start), "twelve steps did not bring the arc round");
    }

    private static int[] pixels(TurningArc arc)
    {
        BufferedImage image = new BufferedImage(arc.getIconWidth(), arc.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();

        arc.paintIcon(null, g, 0, 0);
        g.dispose();

        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }
}
