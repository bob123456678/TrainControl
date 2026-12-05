package org.traincontrol.gui.widgets;

import java.awt.image.BufferedImage;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `TrackArt` on its own (FR-232): the plain track kinds it draws, each unturned on a clear square of 60 pixels, as the
 * 60 art.  Its integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testTrackArt
{
    private static final TrackArt ART = new TrackArt();

    /** TrackArt's square of {@code kind}, unturned, {@code s} pixels. */
    private static BufferedImage drawn(String kind, int s)
    {
        return testTilePen.drawn(s, p -> ART.draw(p, kind, 0));
    }

    private static void pixels(String kind, int s, String spec)
    {
        testTilePen.pixels(drawn(kind, s), kind + " at " + s, spec);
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

        for (String kind : new String[] {"signal", "switch_left", "s88", "lamp", "route"})
        {
            assertFalse(ART.draws(kind), kind);
        }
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
        pixels("straight", 60, "0,22 E 5,30 B 30,30 D 30,21 .");
        pixels("curve", 60, "59,30 B 30,59 B 45,45 D 0,30 . 30,0 .");
        pixels("curve_parallel", 60, "59,30 B 30,59 B 0,30 B 30,0 B 30,30 .");
        pixels("cross", 60, "30,5 B 5,30 B 22,5 E 22,23 B 30,30 D");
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
        pixels("overpass", 60, "25,10 B 25,20 . 25,39 . 19,18 B 19,10 . 5,30 B");

        for (int x : new int[] {9, 10, 19, 20}) pixels("overpass", 30, (x + ",9 B " + x + ",8 . " + x + ",10 . ") + (x
            + ",20 B " + x + ",19 . " + x + ",21 ."));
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
        pixels("tunnel", 60, "30,7 B 13,20 B 17,20 P 30,45 D 30,58 B 30,3 . 5,50 .");
        pixels("end", 60, "30,30 B 30,5 B 22,5 E 30,45 . 10,30 .");
        pixels("decouple", 60, "30,18 E 30,20 B 30,17 . 2,20 . 30,30 D");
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
        pixels("link", 60, "59,30 L 7,10 L 7,50 L 7,20 . 5,30 B 17,20 B 50,30 B 56,30 . 3,5 .");

        for (String kind : new String[] {"empty", "text"})
        {
            BufferedImage blank = drawn(kind, 30);

            for (int y = 0; y < 30; y++) for (int x = 0; x < 30; x++) assertEquals(blank.getRGB(x, y), 0, kind);
        }
    }
}
