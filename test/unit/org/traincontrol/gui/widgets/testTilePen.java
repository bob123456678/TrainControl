package org.traincontrol.gui.widgets;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.function.Consumer;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `TilePen` on its own (FR-232): its sizes, and the rail, chord, dash, end bar and arrowhead it draws, each alone on a
 * clear square.  Its integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testTilePen
{
    private static final int CLEAR = 0, BLACK = 0xff000000, EDGE = 0xff666666, DASH = 0xff999999;

    /** What {@code draw} puts on a clear square of {@code s} pixels, antialiased as TileArt draws. */
    private static BufferedImage drawn(int s, Consumer<TilePen> draw)
    {
        BufferedImage image = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        draw.accept(new TilePen(g, s));
        g.dispose();
        return image;
    }

    private static void pixels(BufferedImage image, String what, int... xyArgb)
    {
        for (int i = 0; i < xyArgb.length; i += 3)
        {
            assertEquals(Integer.toHexString(image.getRGB(xyArgb[i], xyArgb[i + 1])), Integer.toHexString(xyArgb[i + 2]),
                what + " at (" + xyArgb[i] + ", " + xyArgb[i + 1] + ")");
        }
    }

    /**
     * The rail is 8/30 of the square, made even with the square so it centers, its edge lines 1 px per 60; the dash is
     * half the rail high and runs from a quarter of the square to three quarters.
     *
     * MUTATION: in `TilePen`, leave the rail odd at 75 (drop the `width + 1`).
     */
    @Test
    public void testItsSizesFollowTheSquare()
    {
        int[][] want = {{30, 8, 11, 1, 4, 7, 22}, {46, 12, 17, 1, 6, 11, 34}, {60, 16, 22, 1, 8, 15, 44},
            {75, 21, 27, 1, 10, 18, 56}, {120, 32, 44, 2, 16, 30, 89}};

        for (int[] w : want)
        {
            TilePen p = new TilePen(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics(), w[0]);
            assertEquals(Arrays.toString(new int[] {p.s, p.h, p.top, p.e, p.hin, p.x0, p.x1}), Arrays.toString(w),
                "the pen's sizes at " + w[0]);
        }

        TilePen p = new TilePen(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics(), 30);
        assertEquals(p.u(3), 1.5, 1e-9);
        assertEquals(p.at(3), 2);
    }

    /**
     * A straight rail is black between its edge lines; cut short, it fills only from {@code from} to {@code to}.
     *
     * MUTATION: in `TilePen.rail`, leave out the edge lines.
     */
    @Test
    public void testARailIsBlackBetweenItsEdges()
    {
        pixels(drawn(60, p -> p.rails("NS")), "a whole rail at 60", 21, 30, CLEAR, 22, 30, EDGE, 23, 30, BLACK, 36, 59, BLACK,
            37, 0, EDGE, 38, 0, CLEAR);
        pixels(drawn(60, p -> p.rail("WE", 10, 20)), "a rail from 10 to 20 at 60", 9, 30, CLEAR, 10, 22, EDGE, 10, 30, BLACK,
            19, 37, EDGE, 20, 30, CLEAR);
    }

    /**
     * A chord is a 45-degree band from one port to the next, as wide as a rail where it leaves the square, black with no
     * edge lines; it covers a straight's edge lines only where the straight is drawn first.
     *
     * MUTATION: in `TilePen.cut`, cut the chord as wide as the dash (`hin` for `h`).
     */
    @Test
    public void testAChordIsABandBetweenTwoPorts()
    {
        pixels(drawn(60, p -> p.rails("SE")), "a chord from south to east at 60", 45, 45, BLACK, 40, 50, BLACK, 59, 25,
            BLACK, 25, 59, BLACK, 30, 30, CLEAR, 52, 52, CLEAR, 0, 30, CLEAR);
        pixels(drawn(60, p -> p.rails("SE", "WE")), "a straight over a chord at 60", 50, 22, EDGE, 50, 30, BLACK);
    }

    /**
     * A straight's dash is outlined in the edge gray where 4 pixels stay inside, from 46 up; at 30 it has end caps
     * only.
     *
     * MUTATION: outline the dash only from 60 in `TilePen.dash` (`hin - 2 * e >= 6`).
     */
    @Test
    public void testADashIsOutlinedFrom46()
    {
        pixels(drawn(46, p -> p.dashes("NS")), "the dash at 46", 20, 11, EDGE, 21, 11, EDGE, 21, 12, DASH, 24, 20, DASH,
            25, 20, EDGE, 26, 20, CLEAR, 22, 34, EDGE, 22, 35, CLEAR);
        pixels(drawn(30, p -> p.dashes("WE")), "the dash at 30", 7, 13, EDGE, 8, 13, DASH, 21, 16, DASH, 22, 14, EDGE,
            15, 12, CLEAR);
    }

    /**
     * The end bar is the dash's length and the rail's width, black inside edge lines.
     *
     * MUTATION: make `TilePen.endBar` 2 px wider each side.
     */
    @Test
    public void testTheEndBarSpansTheDash()
    {
        pixels(drawn(60, TilePen::endBar), "the end bar at 60", 14, 30, CLEAR, 15, 30, EDGE, 16, 30, BLACK, 44, 30, EDGE,
            45, 30, CLEAR, 30, 21, CLEAR, 30, 22, EDGE, 30, 23, BLACK, 30, 37, EDGE, 30, 38, CLEAR);
    }

    /**
     * An arrowhead is a filled triangle from the middle of its base to its tip, {@code half} wide each side at the base.
     *
     * MUTATION: in `TilePen.arrow`, put the base's corners `half / 2` from its middle.
     */
    @Test
    public void testAnArrowheadNarrowsToItsTip()
    {
        BufferedImage arrow = drawn(60, p -> p.arrow(Color.RED, 10, 30, 50, 30, 10));
        pixels(arrow, "an arrowhead from 10 to 50 at 60", 12, 21, 0xffff0000, 12, 38, 0xffff0000, 45, 30, 0xffff0000,
            12, 19, CLEAR, 9, 30, CLEAR, 51, 30, CLEAR, 40, 25, CLEAR);
    }
}
