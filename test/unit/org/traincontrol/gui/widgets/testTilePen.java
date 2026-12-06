package org.traincontrol.gui.widgets;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `TilePen` on its own (FR-232): its sizes, and the rail, chord, dash, end bar and arrowhead it draws, each alone on a
 * clear square.  Its integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testTilePen
{
    /** The colors a pixel spec names: clear, black, edge, dash, portal, link box, red. */
    private static final String CODES = ".BEDPLR";

    private static final int[] ARGB = {0, 0xff000000, 0xff666666, 0xff999999, 0xffeeeeee, 0xff787878, 0xffff0000};

    /** What {@code draw} puts on a clear square of {@code s} pixels, antialiased as TileArt draws. */
    static BufferedImage drawn(int s, Consumer<TilePen> draw)
    {
        BufferedImage image = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        draw.accept(new TilePen(g, s));
        g.dispose();
        return image;
    }

    /** A family's square of {@code kind} in {@code state}, unturned, {@code s} pixels. */
    static BufferedImage drawn(TileArt.Family art, String kind, int state, int s)
    {
        return drawn(s, p -> art.draw(p, kind, state));
    }

    /** The family draws each of {@code kinds} and none of {@code others}, space-separated. */
    static void draws(TileArt.Family art, String kinds, String others)
    {
        for (String kind : kinds.split(" ")) assertTrue(art.draws(kind), kind);
        for (String kind : others.split(" ")) assertFalse(art.draws(kind), kind);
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

    /** Each pixel "x,y" in {@code spec} has the color of the CODES letter after it. */
    static void pixels(BufferedImage image, String what, String spec)
    {
        String[] words = spec.split(" ");

        for (int i = 0; i < words.length; i += 2)
        {
            String[] xy = words[i].split(",");
            int argb = image.getRGB(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
            assertEquals(Integer.toHexString(argb), Integer.toHexString(ARGB[CODES.indexOf(words[i + 1])]),
                what + " at (" + words[i] + ")");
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
        pixels(drawn(60, p -> p.rails("NS")), "a whole rail at 60", "21,30 . 22,30 E 23,30 B 36,59 B 37,0 E 38,0 .");
        pixels(drawn(60, p -> p.rail("WE", 10, 20)), "a rail from 10 to 20 at 60",
            "9,30 . 10,22 E 10,30 B 19,37 E 20,30 .");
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
        pixels(drawn(60, p -> p.rails("SE")), "a chord from south to east at 60",
            "45,45 B 40,50 B 59,25 B 25,59 B 30,30 . 52,52 . 0,30 .");
        pixels(drawn(60, p -> p.rails("SE", "WE")), "a straight over a chord at 60", "50,22 E 50,30 B");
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
        pixels(drawn(46, p -> p.dashes("NS")), "the dash at 46",
            "20,11 E 21,11 E 21,12 D 24,20 D 25,20 E 26,20 . 22,34 E 22,35 .");
        pixels(drawn(30, p -> p.dashes("WE")), "the dash at 30", "7,13 E 8,13 D 21,16 D 22,14 E 15,12 .");
    }

    /**
     * The end bar is the dash's length and the rail's width, black inside edge lines.
     *
     * MUTATION: make `TilePen.endBar` 2 px wider each side.
     */
    @Test
    public void testTheEndBarSpansTheDash()
    {
        pixels(drawn(60, TilePen::endBar), "the end bar at 60",
            "14,30 . 15,30 E 16,30 B 44,30 E 45,30 . 30,21 . 30,22 E 30,23 B 30,37 E 30,38 .");
    }

    /**
     * An arrowhead is a filled triangle from the middle of its base to its tip, {@code half} wide each side at the base.
     *
     * MUTATION: in `TilePen.head`, put the base's corners `half / 2` from its middle.
     */
    @Test
    public void testAnArrowheadNarrowsToItsTip()
    {
        pixels(drawn(60, p -> p.arrow(Color.RED, 10, 30, 50, 30, 10)), "an arrowhead from 10 to 50 at 60",
            "12,21 R 12,38 R 45,30 R 12,19 . 9,30 . 51,30 . 40,25 .");
    }

    /**
     * A solid fill covers each pixel by its share of a 16 x 16 grid of points, the same on every Java; with levels the
     * share snaps to 0, 0.4, 0.6 or 1, as a black or white disc's edge does from 46 px, so it takes the dash grays.
     *
     * MUTATION: in `TilePen.solid`, ignore `levels`; or in `TilePen.disc`, give the levels at every size.
     */
    @Test
    public void testASolidFillCoversEachPixelByItsShare()
    {
        List<Integer> alphas = Arrays.asList(0, 0x66, 0x99, 0xff);
        Rectangle2D half = new Rectangle2D.Double(0, 0, 10.5, 4), quarter = new Rectangle2D.Double(0, 0, 10.25, 4);
        argb(drawn(60, p -> p.solid(Color.BLACK, half, false)), "half", "9,1 ff000000 10,1 80000000 11,1 0");
        argb(drawn(60, p -> p.solid(Color.BLACK, quarter, false)), "a quarter", "10,1 40000000");
        argb(drawn(60, p -> p.solid(Color.BLACK, half, true)), "half, in levels", "10,1 99000000");
        argb(drawn(60, p -> p.solid(Color.BLACK, quarter, true)), "a quarter, in levels", "10,1 66000000");

        for (int s : new int[] {30, 46})
        {
            BufferedImage disc = drawn(s, p -> p.disc(Color.BLACK, s / 2.0, s / 2.0, s / 3.3));
            boolean levels = true;
            for (int i = 0; i < s * s; i++) levels &= alphas.contains(disc.getRGB(i % s, i / s) >>> 24);
            assertEquals(levels, s >= 46, "a black disc's edge in levels at " + s);
        }
    }
}
