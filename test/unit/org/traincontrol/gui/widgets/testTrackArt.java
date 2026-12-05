package org.traincontrol.gui.widgets;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `TrackArt` on its own (FR-232): the plain track kinds it draws, each unturned on a clear square of 60 pixels, as the
 * 60 art.  Its integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testTrackArt
{
    private static final int CLEAR = 0, BLACK = 0xff000000, EDGE = 0xff666666, DASH = 0xff999999;

    private static final TrackArt ART = new TrackArt();

    /** TrackArt's square of {@code kind}, unturned, {@code s} pixels, antialiased as TileArt draws. */
    private static BufferedImage drawn(String kind, int s)
    {
        BufferedImage image = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        ART.draw(new TilePen(g, s), kind, 0);
        g.dispose();
        return image;
    }

    private static void pixels(String kind, int s, int... xyArgb)
    {
        BufferedImage image = drawn(kind, s);

        for (int i = 0; i < xyArgb.length; i += 3)
        {
            assertEquals(Integer.toHexString(image.getRGB(xyArgb[i], xyArgb[i + 1])), Integer.toHexString(xyArgb[i + 2]),
                kind + " at " + s + ", pixel (" + xyArgb[i] + ", " + xyArgb[i + 1] + ")");
        }
    }

    /**
     * It draws the plain track kinds, empty and text, and nothing else.
     *
     * MUTATION: drop "link" from `TrackArt.KINDS`.
     */
    @Test
    public void testItDrawsThePlainTrackKinds()
    {
        for (String kind : new String[] {"straight", "curve", "curve_parallel", "cross", "overpass", "tunnel", "end",
            "decouple", "link", "empty", "text"}) assertTrue(ART.draws(kind), kind);

        for (String kind : new String[] {"signal", "switch_left", "s88", "lamp", "route"}) assertFalse(ART.draws(kind), kind);
    }

    /**
     * Rails, curves and the crossing: a straight edged with its dash, a chord from south to east with its dash, two
     * chords, and two straights where each one's black covers the other's edge lines.
     *
     * MUTATION: draw the crossing's rails one after the other (`p.rails("WE"); p.rails("NS")`) in `TrackArt.draw`.
     */
    @Test
    public void testItDrawsTheRailsAndCurves()
    {
        pixels("straight", 60, 0, 22, EDGE, 5, 30, BLACK, 30, 30, DASH, 30, 21, CLEAR);
        pixels("curve", 60, 59, 30, BLACK, 30, 59, BLACK, 45, 45, DASH, 0, 30, CLEAR, 30, 0, CLEAR);
        pixels("curve_parallel", 60, 59, 30, BLACK, 30, 59, BLACK, 0, 30, BLACK, 30, 0, BLACK, 30, 30, CLEAR);
        pixels("cross", 60, 30, 5, BLACK, 5, 30, BLACK, 22, 5, EDGE, 22, 23, BLACK, 30, 30, DASH);
    }

    /**
     * The overpass: the lower rail stops 2 units short of the upper each side, under a bracket; at 30 the bracket's
     * long side is a crisp 1 pixel row, as the 30 art.
     *
     * MUTATION: in `TrackArt.overpass`, draw the brackets 3 units wide at every size (`thin = false`).
     */
    @Test
    public void testItDrawsTheOverpass()
    {
        pixels("overpass", 60, 25, 10, BLACK, 25, 20, CLEAR, 25, 39, CLEAR, 19, 18, BLACK, 19, 10, CLEAR, 5, 30, BLACK);

        for (int x : new int[] {9, 10, 19, 20}) pixels("overpass", 30, x, 9, BLACK, x, 8, CLEAR, x, 10, CLEAR, x, 20, BLACK,
            x, 19, CLEAR, x, 21, CLEAR);
    }

    /**
     * The tunnel, the end and the decoupler: a roofed portal, light gray inside, with the rail running out south; an
     * end bar on a stem from the north; a straight with a raised step edged in gray.
     *
     * MUTATION: leave out the portal's light gray inside in `TrackArt.tunnel`.
     */
    @Test
    public void testItDrawsTheTunnelEndAndDecoupler()
    {
        pixels("tunnel", 60, 30, 7, BLACK, 13, 20, BLACK, 17, 20, 0xffeeeeee, 30, 45, DASH, 30, 58, BLACK, 30, 3, CLEAR,
            5, 50, CLEAR);
        pixels("end", 60, 30, 30, BLACK, 30, 5, BLACK, 22, 5, EDGE, 30, 45, CLEAR, 10, 30, CLEAR);
        pixels("decouple", 60, 30, 18, EDGE, 30, 20, BLACK, 30, 17, CLEAR, 2, 20, CLEAR, 30, 30, DASH);
    }

    /**
     * The link: an open box in its own gray, open to the west, with the rail and an arrowhead running into it; empty
     * and text squares are blank.
     *
     * MUTATION: close the link's box (one left wall from 0 to the bottom) in `TrackArt.link`.
     */
    @Test
    public void testItDrawsTheLinkAndBlankSquares()
    {
        pixels("link", 60, 59, 30, 0xff787878, 7, 10, 0xff787878, 7, 50, 0xff787878, 7, 20, CLEAR, 5, 30, BLACK, 17, 20,
            BLACK, 50, 30, BLACK, 56, 30, CLEAR, 3, 5, CLEAR);

        for (String kind : new String[] {"empty", "text"})
        {
            BufferedImage blank = drawn(kind, 30);

            for (int y = 0; y < 30; y++) for (int x = 0; x < 30; x++) assertEquals(blank.getRGB(x, y), CLEAR, kind);
        }
    }
}
