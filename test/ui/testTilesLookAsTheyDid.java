package ui;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.gui.widgets.TileArt;
import org.traincontrol.gui.widgets.TrainArt;
import support.TileMatch;

/**
 * The squares TileArt draws look as today's pictures did (FR-232, D305), held against the pictures kept in
 * test/fixtures/tiles: in every state and turn at 30, 46, 60 and 120 pixels, the ink masks overlap by IoU 0.90 at 60
 * and 120 and 0.85 at 30 and 46, and each color class, today's colors ruled (D303), covers within 15% of today's area
 * with its centroid within 1 pixel, drawn in that color.  Writes every number and a contact sheet to TC_SCRATCH.
 */
public class testTilesLookAsTheyDid
{
    private static final List<String> numbers = new ArrayList<>();

    private static final List<String[]> track = new ArrayList<>();

    /** The switch family's rows, for its own contact sheet (B). */
    private static final List<String[]> switches = new ArrayList<>();

    /** The sensor and device families' rows, for sheet C. */
    private static final List<String[]> devices = new ArrayList<>();

    private static void looksAsItDid(String kind, int states) throws Exception
    {
        List<String> misses = new ArrayList<>();

        for (int state = 0; state < states; state++)
        {
            track.add(new String[] {kind, String.valueOf(state)});

            for (int size : TileMatch.SIZES)
            {
                for (int turn = 0; turn < 4; turn++)
                {
                    TileMatch.Match m = TileMatch.match(kind, state, turn, size);
                    numbers.add(m.line());
                    misses.addAll(m.misses);
                }
            }
        }

        assertTrue(misses.isEmpty(), kind + " does not look as it did: " + misses);
    }

    @AfterClass(alwaysRun = true)
    public static void writeTheNumbersAndTheSheet() throws Exception
    {
        if (System.getenv("TC_SCRATCH") == null || track.isEmpty()) return;

        File folder = new File(System.getenv("TC_SCRATCH"), "fr232-tiles");
        folder.mkdirs();
        Files.write(new File(folder, "track-match.tsv").toPath(), numbers, StandardCharsets.UTF_8);
        track.removeAll(switches);
        track.removeAll(devices);
        TileMatch.sheet(new File(folder, "A-track.png"), 'A', "Track", track);
        if (!switches.isEmpty()) TileMatch.sheet(new File(folder, "B-switches.png"), 'B', "Switches", switches);
        if (!devices.isEmpty()) TileMatch.sheet(new File(folder, "C-sensors.png"), 'C',
            "Sensors, signal, route, turntable", devices);
    }

    /** MUTATION: make the rail 2 px wider in `TilePen` (`h = ... + 2`). */
    @Test
    public void testTheStraightLooksAsItDid() throws Exception
    {
        looksAsItDid("straight", 1);
    }

    /** MUTATION: in `TileArt.turned`, turn the other way (`turns = orientation % 4`). */
    @Test
    public void testTheCurveLooksAsItDid() throws Exception
    {
        looksAsItDid("curve", 1);
    }

    /** MUTATION: make a chord's dash 0.30 of the square long instead of 0.42 in `TilePen.dash`. */
    @Test
    public void testTheDoubleCurveLooksAsItDid() throws Exception
    {
        looksAsItDid("curve_parallel", 1);
    }

    /** MUTATION: make the dash 2 px higher in `TilePen` (`hin = h / 2 + 2`). */
    @Test
    public void testTheCrossingLooksAsItDid() throws Exception
    {
        looksAsItDid("cross", 1);
    }

    /** MUTATION: leave out the brackets in `TrackArt.overpass`. */
    @Test
    public void testTheOverpassLooksAsItDid() throws Exception
    {
        looksAsItDid("overpass", 1);
    }

    /** MUTATION: leave out the portal's light gray inside in `TrackArt.tunnel`, or make it #d4d4d4. */
    @Test
    public void testTheTunnelLooksAsItDid() throws Exception
    {
        looksAsItDid("tunnel", 1);
    }

    /** MUTATION: make `TilePen.endBar` 2 px wider each side, or put a 6-unit #999999 square in its middle. */
    @Test
    public void testTheEndLooksAsItDid() throws Exception
    {
        looksAsItDid("end", 1);
    }

    /** MUTATION: leave out the raised step in `TrackArt.decouple`. */
    @Test
    public void testTheDecouplerLooksAsItDid() throws Exception
    {
        looksAsItDid("decouple", 1);
    }

    /** MUTATION: end the link's arrow at 44 units instead of 54 in `TrackArt.link`, or make its box #8c8c8c. */
    @Test
    public void testTheLinkLooksAsItDid() throws Exception
    {
        looksAsItDid("link", 1);
    }

    /** MUTATION: draw a straight for `empty` in `TrackArt.draw`. */
    @Test
    public void testTheEmptyAndTextSquaresStayBlank() throws Exception
    {
        looksAsItDid("empty", 1);
        looksAsItDid("text", 1);
    }

    /** A lamp pixel's kinds: drawn at all, half opaque or more, today's lamp yellow in any opacity. */
    private static boolean ink(int argb)
    {
        return argb >>> 24 != 0;
    }

    private static boolean solid(int argb)
    {
        return argb >>> 24 >= 128;
    }

    private static boolean yellow(int argb)
    {
        return (argb & 0xffffff) == 0xffff00;
    }

    /** The pixels {@code in} holds that touch pixel i, 8 ways, on a square of {@code s}. */
    private static List<Integer> around(int i, int s, java.util.function.IntPredicate in)
    {
        List<Integer> out = new ArrayList<>();

        for (int dy = -1; dy <= 1; dy++)
        {
            for (int dx = -1; dx <= 1; dx++)
            {
                int x = i % s + dx, y = i / s + dy;
                boolean inside = x >= 0 && y >= 0 && x < s && y < s && (dx != 0 || dy != 0);
                if (inside && in.test(y * s + x)) out.add(y * s + x);
            }
        }

        return out;
    }

    /** The groups of solid yellow pixels that touch, 8 ways, each as its pixels' indexes. */
    private static List<List<Integer>> yellowGroups(int[] argb, int s)
    {
        List<List<Integer>> groups = new ArrayList<>();
        boolean[] seen = new boolean[argb.length];

        for (int i = 0; i < argb.length; i++)
        {
            if (seen[i] || !solid(argb[i]) || !yellow(argb[i])) continue;

            List<Integer> group = new ArrayList<>();
            seen[i] = true;
            group.add(i);

            for (int k = 0; k < group.size(); k++)
            {
                for (int j : around(group.get(k), s, n -> !seen[n] && solid(argb[n]) && yellow(argb[n])))
                {
                    seen[j] = true;
                    group.add(j);
                }
            }

            groups.add(group);
        }

        return groups;
    }

    private static int[] pixels(BufferedImage image)
    {
        int s = image.getWidth();
        return image.getRGB(0, 0, s, s, null, 0, s);
    }

    /**
     * The lamp, Adam's design 44 (FR-232, D321), off and lit at 30, 46, 60 and 120 pixels: its glass gray #999999 when
     * off and #FFFF00 when lit, every glass pixel walled in by the black outline; no yellow at all when off.
     *
     * MUTATION: leave out the glass's black outline in `LampArt.draw`.
     */
    @Test
    public void testTheLampsGlassIsGrayOffAndYellowLit()
    {
        for (int s : TileMatch.SIZES)
        {
            int[] off = pixels(TileArt.image("lamp", 0, 0, s)), lit = pixels(TileArt.image("lamp", 1, 0, s));
            List<Integer> gray = new ArrayList<>();

            for (int i = 0; i < off.length; i++)
            {
                assertFalse(yellow(off[i]) && ink(off[i]), "yellow in the lamp off at " + s);
                if (off[i] == 0xff999999) gray.add(i);
            }

            List<Integer> glass = yellowGroups(lit, s).get(0);
            assertTrue(gray.size() > s * s / 40, "gray glass at " + s + ": " + gray.size() + " px");
            assertEquals(glass.size(), gray.size(), 2 + s / 30, "the lit glass at " + s + " is the gray glass's size");

            for (int[] look : new int[][] {off, lit})
            {
                for (int i : look == off ? gray : glass)
                {
                    assertTrue(around(i, s, n -> !solid(look[n])).isEmpty(), "the glass at " + s + " touches a clear "
                        + "pixel at " + i % s + "," + i / s);
                }
            }
        }
    }

    /**
     * Lit, it has four rays below the glass, each its own group of solid yellow at least 2 pixels wide on some row
     * (2.2 pixels at 30), with no solid pixel of the outline touching them: the white gap.
     *
     * MUTATION: start the rays at the glass in `LampArt.draw` (drop the `+ 0.07` gap).
     */
    @Test
    public void testALitLampHasFourSeparateRays()
    {
        for (int s : TileMatch.SIZES)
        {
            int[] lit = pixels(TileArt.image("lamp", 1, 0, s));
            List<List<Integer>> groups = yellowGroups(lit, s);
            assertEquals(groups.size(), 5, "the glass and four rays at " + s);

            for (List<Integer> ray : groups.subList(1, 5))
            {
                int widest = 0;

                for (int i : ray)
                {
                    int run = 0;
                    while (ray.contains(i + run)) run++;
                    widest = Math.max(widest, run);
                    assertTrue(around(i, s, n -> solid(lit[n]) && !yellow(lit[n])).isEmpty(), "a ray at " + s
                        + " touches the outline at " + i % s + "," + i / s);
                }

                assertTrue(widest >= 2, "a ray at " + s + " is " + widest + " px wide");
            }
        }
    }

    /**
     * Nothing is drawn on the square's outer pixels; the mast stands on the left (the lower 40%'s ink all in its left
     * third) and the head reaches right (ink in the upper half past 85% of the square).
     *
     * MUTATION: draw the lamp unmirrored in `LampArt.draw` (`square = new AffineTransform(s, 0, 0, s, 0, 0)`).
     */
    @Test
    public void testTheLampsMastIsLeftAndItKeepsOffTheEdge()
    {
        for (int s : TileMatch.SIZES)
        {
            for (int state = 0; state < 2; state++)
            {
                int[] lamp = pixels(TileArt.image("lamp", state, 0, s));
                int right = 0;

                for (int i = 0; i < lamp.length; i++)
                {
                    int x = i % s, y = i / s;
                    if (!ink(lamp[i])) continue;
                    assertFalse(x == 0 || y == 0 || x == s - 1 || y == s - 1, "ink on the edge at " + s);
                    assertFalse(y >= 0.6 * s && x >= s / 3, "ink right of the mast at " + s + ": " + x + "," + y);
                    if (y < s / 2) right = Math.max(right, x);
                }

                assertTrue(right >= 0.85 * s, "the head at " + s + " reaches " + right);
            }
        }
    }

    /**
     * Each turn TileArt applies to the lamp is the unturned square turned, off and lit, at every size.
     *
     * MUTATION: in `TileArt.turned`, turn the other way (`turns = orientation % 4`).
     */
    @Test
    public void testTheLampTurnsAsTheSquare()
    {
        for (int s : TileMatch.SIZES)
        {
            for (int state = 0; state < 2; state++)
            {
                BufferedImage lamp = TileArt.image("lamp", state, 0, s);

                for (int turn = 1; turn < 4; turn++)
                {
                    BufferedImage turned = TileArt.image("lamp", state, turn, s);

                    for (int y = 0; y < s; y++)
                    {
                        for (int x = 0; x < s; x++)
                        {
                            int[] to = turn == 1 ? new int[] {y, s - 1 - x} : turn == 2 ? new int[] {s - 1 - x,
                                s - 1 - y} : new int[] {s - 1 - y, x};
                            assertEquals(turned.getRGB(to[0], to[1]), lamp.getRGB(x, y), "the lamp turned " + turn
                                + " at " + s);
                        }
                    }
                }
            }
        }
    }

    /**
     * Today's train marker on a square of {@code tile} at {@code scale}: what TileOverlay.paintTrain drew before
     * TrainArt, with its 90% undone, kept in test/fixtures/tiles/train.
     */
    private static BufferedImage todaysTrain(int tile, double scale, boolean paused) throws IOException
    {
        return ImageIO.read(new File("test/fixtures/tiles/train/" + tile + "_" + Math.round(scale * 100)
            + (paused ? "_paused" : "_moving") + ".png"));
    }

    /** TrainArt's marker where TileOverlay puts its picture: 0.76 of the square, centered, with today's halo reach. */
    private static BufferedImage drawnTrain(int tile, double scale, boolean paused)
    {
        int px = (int) Math.round(tile * scale), side = Math.max((int) Math.round(tile * 0.76), Math.max(6, tile / 3));
        double halo = Math.min(Math.round(5 * side / 64.0), Math.max(2, Math.round(side / 15.0)))
            - (scale > 1 ? Math.round(scale) / scale : 0);
        BufferedImage image = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.scale(scale, scale);
        g.translate(tile / 2, tile / 2);
        TrainArt.paint(g, -side / 2, -side / 2, side, halo, paused);
        g.dispose();
        return image;
    }

    /** The picture's shape alone: black, as opaque as each pixel. */
    private static BufferedImage shape(BufferedImage image)
    {
        int s = image.getWidth();
        BufferedImage black = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);

        for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) black.setRGB(x, y, image.getRGB(x, y) & 0xff000000);

        return black;
    }

    /**
     * The running train's marker drawn in code looks as today's picture did where TileOverlay draws it (D307 B): on
     * squares of 30, 46 and 60 at 100%, 125%, 150% and 200%, moving and paused, its body's color class and its whole
     * shape, halo and white edge with it, pass D305's measures against what paintTrain drew (the fixtures in test/fixtures/tiles/train).
     *
     * MUTATION: drop the boiler from `TrainArt.body`, or draw a paused train #909090.
     */
    @Test
    public void testTheTrainMarkerLooksAsItDid() throws IOException
    {
        List<String> misses = new ArrayList<>();

        for (double scale : new double[] {1, 1.25, 1.5, 2})
        {
            for (int tile : new int[] {30, 46, 60})
            {
                for (boolean paused : new boolean[] {false, true})
                {
                    BufferedImage was = todaysTrain(tile, scale, paused), now = drawnTrain(tile, scale, paused);
                    int px = was.getWidth();
                    TileMatch.Match body = TileMatch.compare(new TileMatch.Match(paused ? "running_train_paused"
                        : "running_train", 0, 0, px), was, now, now, null);
                    TileMatch.Match whole = TileMatch.compare(new TileMatch.Match("running_train_shape", 0, 0, px),
                        shape(was), shape(now), shape(now), null);

                    for (TileMatch.Match m : new TileMatch.Match[] {body, whole})
                    {
                        numbers.add(m.line() + "\tscale " + scale);
                        for (String miss : m.misses) misses.add("at " + scale + ": " + miss);
                    }
                }
            }
        }

        assertTrue(misses.isEmpty(), "the train marker does not look as it did: " + misses);
    }
    /** The switch family's kinds (FR-232 1b). */
    @DataProvider
    public static Object[][] switchKinds()
    {
        return Arrays.stream(("switch_left switch_right switch_y threeway crossswitch custom_scissors custom_perm_left"
            + " custom_perm_right custom_perm_scissors custom_perm_threeway custom_perm_y").split(" "))
            .map(kind -> new Object[] {kind}).toArray(Object[][]::new);
    }

    /** As looksAsItDid, its rows going on a family's own sheet instead of the track sheet. */
    private static void looksAsItDidOn(List<String[]> sheet, String kind, int states) throws Exception
    {
        int from = track.size();

        try
        {
            looksAsItDid(kind, states);
        }
        finally
        {
            sheet.addAll(track.subList(from, track.size()));
        }
    }

    /**
     * Each switch kind looks as it did in each of its states, one run per kind; its rows go on the switch family's
     * sheet (B).
     *
     * MUTATION: in `SwitchArt.ROADS`, change one kind's roads (the left switch's states "SW" then "NS", the fixed Y
     * switch "NW NE", ...): that kind's run fails.
     */
    @Test(dataProvider = "switchKinds")
    public void testEachSwitchKindLooksAsItDid(String kind) throws Exception
    {
        looksAsItDidOn(switches, kind, kind.equals("threeway") ? 3 : kind.startsWith("custom_perm") ? 1 : 2);
    }

    /** The kinds of the 1c family a claim names (FR-232), one run each. */
    @DataProvider
    public static Object[][] familyKinds(Method claim)
    {
        String kinds = claim.getName().contains("Sensor") ? "s88 s88_curve s88_double_curve" : "signal route turntable";
        return Arrays.stream(kinds.split(" ")).map(kind -> new Object[] {kind}).toArray(Object[][]::new);
    }

    /**
     * Each sensor kind (SensorArt, FR-232 1c) looks as it did, free and occupied, one run per kind; sheet C.
     *
     * MUTATION: in `SensorArt.draw`, make the straight ring's inside 1 unit smaller (`8.04`) or leave out the dark line
     * across the curves' dash; or in `TilePen.disc`, give no disc the levels: that kind's run fails.
     */
    @Test(dataProvider = "familyKinds")
    public void testEachSensorKindLooksAsItDid(String kind) throws Exception
    {
        looksAsItDidOn(devices, kind, 2);
    }

    /**
     * The signal, the route and the turntable (DeviceArt, FR-232 1c) look as they did, one run per kind; sheet C.
     *
     * MUTATION: light the red lamp at the right end in `DeviceArt.signal`, draw the lit route at 30 as the larger ones
     * (`small = false`), or in `DeviceArt.turntable` leave out the pit or the spokes' clamp: that kind's run fails.
     */
    @Test(dataProvider = "familyKinds")
    public void testEachDeviceKindLooksAsItDid(String kind) throws Exception
    {
        looksAsItDidOn(devices, kind, kind.equals("turntable") ? 1 : 2);
    }
}
