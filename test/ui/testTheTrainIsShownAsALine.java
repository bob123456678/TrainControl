package ui;

import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JComponent;
import javax.swing.JPanel;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Components;
import support.CoveredMarks;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Pixels;
import support.Railway;
import support.Reflect;
import support.Rendered;
import support.RepaintRecorder;
import support.TileLengths;

/**
 * MT-309, first half - a train is shown as a line along the track, not as a gray wash over the tile.  Asserted in
 * pixels, because neither fact can be read off the model: that a covered square is marked at all, and that the mark is
 * a LINE.  So the same tile is painted with the train and without, and compared.  The orange is recognized by hue, not
 * by production's constant, which would pass for any color it was changed to, gray included.
 *
 * MUTATION: put `ImageUtil.addCoveredOverlay` back and `testTheMarkIsALineAndNotAWash` fails with every pixel of the
 * tile changed.  Draw nothing at all and `testACoveredSquareIsMarkedInOrange` fails.
 *
 * @author Adam
 */
public class testTheTrainIsShownAsALine
{
    private static Railway railway;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static Layout layout;

    /** The parent these labels are given, so they and the window's own can never evict each other. */
    private static final JPanel OURS = new JPanel();

    private static final int TILE = 30;

    private static Locomotive train;
    private static Integer trainLengthWas;

    /** A square the train is lying across, and the tile drawn on it. */
    private static TileKey covered;
    private static LayoutLabel tile;

    /** The same tile painted with the train standing there, and with it gone. */
    private static BufferedImage withTheTrain;
    private static BufferedImage without;

    /** The tile with the train standing there, drawn in the other style a preference may choose: coaches. */
    private static BufferedImage asCoaches;

    /** And in the other color a preference may choose: the soft orange, solid. */
    private static BufferedImage asSoftOrange;

    /** Why the set-up found no fixture, or null; each claim asks it, so it fails rather than skips. */
    private static String unbuilt;

    /** Fails the claim when the set-up found no fixture: a skip or an assert in `setUpClass` reads as skipped tests. */
    private static void assertBuilt()
    {
        if (unbuilt != null) throw new AssertionError(unbuilt);
    }

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("painting a tile needs a display");

        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111): `cs2_sample_layout` moves as Adam runs trains on
        // it, and a class that skips everything reads as a green one.  `live-snapshot` is the same railway with the
        // clock stopped, and `LayoutSandbox` copies what it names before anything reads it.
        railway = Railway.open("live-snapshot");
        model = railway.model;
        ui = railway.ui;

        session = railway.session();

        if (session == null)
        {
            unbuilt = "no autonomy setup on this railway";
            return;
        }

        Components.run(() -> TileLengths.measureEveryTileAs(session, 1));

        model.parseAuto(session.buildConfiguration());

        layout = model.getAutoLayout();

        train = CoveredMarks.leaveOneTrainThatCovers(layout, 4);

        if (train == null)
        {
            unbuilt = "no standing train covers any track here";
            return;
        }

        trainLengthWas = train.getTrainLength();

        layTheTrain(4);

        covered = firstCoveredSquareWithATile();

        if (covered == null)
        {
            unbuilt = "no covered square has a tile to draw";
            return;
        }

        tile = drawnTileFor(covered, TILE);

        withTheTrain = Pixels.paint(tile, TILE);

        // And in the style a preference may choose instead of the line: whole coaches (T2)
        LayoutLabel.setTailStyle(LayoutLabel.TailStyle.COACHES);

        try
        {
            asCoaches = Pixels.paint(tile, TILE);
        }
        finally
        {
            LayoutLabel.setTailStyle(null);
        }

        LayoutLabel.setTailColour(LayoutLabel.TailColour.SOFT);

        try
        {
            asSoftOrange = Pixels.paint(tile, TILE);
        }
        finally
        {
            LayoutLabel.setTailColour(null);
        }

        // AND THE SAME SQUARE WITH NOTHING STANDING ANYWHERE: a length of zero is "not set", and an unmeasured train
        // covers nothing.
        layTheTrain(0);
        redrawTheMark(tile);

        assertFalse(covered(covered),
            "the square is still reported as covered with the train's length cleared, so the second "
            + "picture is of the same state as the first");

        without = Pixels.paint(tile, TILE);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (layout != null) layout.stopLocomotives();

            // PUT BACK: init() opens Adam's own locomotive database.
            if (train != null) train.setTrainLength(trainLengthWas == null ? 0 : trainLengthWas);
        }
        finally
        {
            if (railway != null) railway.close();
        }
    }

    /** The mark is there, and it is orange. */
    @Test
    public void testACoveredSquareIsMarkedInOrange()
    {
        assertBuilt();

        assertEquals(orangePixels(without), 0,
            "the square is drawn with orange on it while nothing is standing anywhere, so the "
            + "assertion below cannot tell the mark from the tile art");

        assertTrue(orangePixels(withTheTrain) > 0,
            "nothing orange is drawn on " + covered + " while a train is lying across it. Adam: "
            + "\"we need to draw a line (let's say in orange) to show that the train is there\"");
    }

    /**
     * And the TRAIN mark is a LINE - it covers a small part of the square, not the whole of it.  MEASURED IN ORANGE,
     * not in changed pixels: a covered square that is an intermediate tile of a covered edge is also BLOCKED, so it
     * carries the gray wash as well as the line.  The wash is asserted whole-square by
     * `ui.testTheGreyAppearsAtIdleToo`.
     */
    @Test(dependsOnMethods = "testACoveredSquareIsMarkedInOrange")
    public void testTheMarkIsALineAndNotAWash()
    {
        assertBuilt();

        int changed = Pixels.differing(withTheTrain, without);

        int all = TILE * TILE;

        assertTrue(changed > 0, "the two pictures are identical, so nothing marks the square at all");

        int line = orangePixels(withTheTrain);

        assertTrue(line < all / 2,
            line + " of the tile's " + all + " pixels are orange when a train is lying across this "
            + "square, which is the train drawn as a wash over the whole of it rather than as a line "
            + "along the track. Adam: \"instead of shading the entire tiles, we need to draw a line "
            + "... graying makes it look confusing on double curve tiles\"");
    }

    /**
     * CONTROL - the mark lands on the square's own track rather than anywhere on the tile (a corner-to-corner line
     * would satisfy both tests above); the rails are the darkest thing on a tile, so the mark has to sit where the art
     * is.
     */
    @Test(dependsOnMethods = "testTheMarkIsALineAndNotAWash")
    public void testTheLineFollowsTheTrack()
    {
        assertBuilt();

        int on = 0;
        int off = 0;

        for (int x = 0; x < TILE; x++)
        {
            for (int y = 0; y < TILE; y++)
            {
                if (!Rendered.isTrainOrange(withTheTrain.getRGB(x, y))) continue;

                if (nearArt(without, x, y)) on++; else off++;
            }
        }

        assertTrue(on > off,
            "only " + on + " of the " + (on + off) + " orange pixels lie near the track art on "
            + covered + ", so the mark is drawn across the square rather than along the rails");
    }

    // ---------------------------------------------------------------- looking at the picture

    private static int orangePixels(BufferedImage image)
    {
        return Pixels.count(image, Rendered::isTrainOrange);
    }

    /**
     * Whether the UNMARKED picture has tile art within a couple of pixels of here: the mark is a stroke centered on the
     * rail, so its edges sit a little either side of the art (as testDiagramLooksRight asks of the run line).
     */
    private static boolean nearArt(BufferedImage bare, int atX, int atY)
    {
        Rectangle around = new Rectangle(atX - 3, atY - 3, 7, 7).intersection(
            new Rectangle(bare.getWidth(), bare.getHeight()));

        return Pixels.count(bare.getSubimage(around.x, around.y, around.width, around.height), rgb ->
            (rgb >> 16 & 0xFF) < 236 || (rgb >> 8 & 0xFF) < 236 || (rgb & 0xFF) < 236) > 0;
    }

    // ---------------------------------------------------------------- the fixture

    /** The train made this many units long (none: it covers nothing), and the window's marks worked out again. */
    private static void layTheTrain(int length) throws Exception
    {
        train.setTrainLength(length);

        // AND WAITED FOR (OB-192): the window works the marks out on a worker, so asking and reading are two moments,
        // and `support.CoveredMarks` is the one place that knows it.
        CoveredMarks.refresh(ui);

        Components.drain(1);
    }

    private static void redrawTheMark(LayoutLabel label) throws Exception
    {
        Components.run(label::refreshCoveredMark);

        Components.drain(1);
    }

    /** Runs a claim with the train lying across the covered square, then lifts it off again with any run overlay. */
    private static void withTheTrainAcrossTheSquare(Components.Action claim) throws Exception
    {
        layTheTrain(4);
        redrawTheMark(tile);

        try
        {
            assertTrue(covered(covered), "precondition: the train's length back, the square is not covered");

            claim.run();
        }
        finally
        {
            Components.run(() -> tile.setAutonomyOverlay(null));

            layTheTrain(0);
            redrawTheMark(tile);
        }
    }

    /** The road across the square the tail is drawn on. */
    private static TilePorts.Route roadUnderTheTail()
    {
        List<TilePorts.Route> covering = Reflect.call(LayoutLabel.class, tile, "coveredRoads");

        assertFalse(covering.isEmpty(), "precondition: the tile names no road the tail is on");

        return covering.get(0);
    }

    /** The square painted under this overlay of a run. */
    private static BufferedImage paintedUnder(TileOverlay overlay) throws Exception
    {
        Components.run(() -> tile.setAutonomyOverlay(overlay));

        Components.drain(1);

        return Pixels.paint(tile, TILE);
    }

    /** A run's reached line along the whole of a road. */
    private static TileOverlay aRunAlong(TilePorts.Route road)
    {
        return new TileOverlay(TileOverlay.State.REACHED, false,
            Arrays.asList(new TileOverlay.Segment(road.getA(), road.getB(), TileOverlay.State.REACHED)));
    }

    private static TileKey firstCoveredSquareWithATile()
    {
        for (TileKey square : TileLengths.onTheEdges(session))
        {
            if (covered(square) && artOn(square) != null) return square;
        }

        return null;
    }

    /** What the diagram draws on a square; null for nothing there, or a text. */
    private static LayoutDiagramComponent artOn(TileKey square)
    {
        LayoutDiagram page = model.getLayout(square.getPage());
        LayoutDiagramComponent art = page == null ? null : page.getComponent(square.getX(), square.getY());

        return art == null || art.isText() ? null : art;
    }

    /** A real tile for a square at a size, drawn and ready to be painted. */
    private static LayoutLabel drawnTileFor(TileKey square, int size) throws Exception
    {
        final LayoutLabel built = Components.onTheEventThread(() ->
        {
            LayoutLabel label = new LayoutLabel(artOn(square), OURS, size, ui, false);

            label.setSquare(square);

            return label;
        });

        ui.getDiagramTileRegistry().register(square, built);

        Components.waitFor(() -> Components.onTheEventThread(built::getIcon) != null, 30000);

        assertNotNull(built.getIcon(), "the tile on " + square + " never drew its image");

        redrawTheMark(built);

        return built;
    }

    /**
     * The tail shows over a run line too (FR-106): the covered square is painted again with the run's reached line
     * along the road the tail is drawn on, and the orange is all still there.
     *
     * MUTATION: draw the tail under the run line alone, and this fails.
     */
    @Test(dependsOnMethods = "testTheLineFollowsTheTrack")
    public void testTheTailShowsOverARunLine() throws Exception
    {
        assertBuilt();

        withTheTrainAcrossTheSquare(() ->
        {
            int alone = orangePixels(Pixels.paint(tile, TILE));

            assertTrue(alone > 0, "precondition: no orange on the covered square");

            int underARun = orangePixels(paintedUnder(aRunAlong(roadUnderTheTail())));

            assertTrue(underARun * 10 >= alone * 9, "the train's tail on " + covered + " is drawn under the run's line"
                + " along the road it lies on - " + underARun + " orange pixels of " + alone + " - so a running train's tail"
                + " is not shown (FR-106)");
        });
    }

    /**
     * A running train's line is the orange of a standing train's: the see-through orange laid over its own dark gray
     * run line came out a brown, where it should match the standing color (commonest orange of each, within a few
     * shades).
     *
     * MUTATION: draw the line over the run in the standing orange again, and this fails.
     */
    @Test(dependsOnMethods = "testTheLineFollowsTheTrack")
    public void testARunningTrainIsTheOrangeOfAStandingOne() throws Exception
    {
        assertBuilt();

        withTheTrainAcrossTheSquare(() ->
        {
            int standing = commonestOrange(Pixels.paint(tile, TILE));
            int running = commonestOrange(paintedUnder(aRunAlong(roadUnderTheTail())));

            int apart = Math.max(Math.abs(((running >> 16) & 0xFF) - ((standing >> 16) & 0xFF)),
                Math.max(Math.abs(((running >> 8) & 0xFF) - ((standing >> 8) & 0xFF)), Math.abs((running & 0xFF) - (standing & 0xFF))));

            assertTrue(apart <= 12, "a running train's line on " + covered + " is " + rgbOf(running) + ", a standing one's "
                + rgbOf(standing) + " - " + apart + " shades apart.  Adam: \"brighten the color of the orange train tail while"
                + " running so that it more closely matches the normal stopped color\"");
        });
    }

    /**
     * A standing train's own square is one orange: its overlay has no run line, and the second line must not lie over
     * the first.  The same on the part of a run's first or last square its run line does not reach.
     *
     * MUTATION: draw the second line over the whole of any square with an overlay again, and this fails.
     */
    @Test(dependsOnMethods = "testTheLineFollowsTheTrack")
    public void testAStandingTrainsOwnSquareIsOneOrange() throws Exception
    {
        assertBuilt();

        withTheTrainAcrossTheSquare(() ->
        {
            BufferedImage once = Pixels.paint(tile, TILE);
            TilePorts.Route road = roadUnderTheTail();

            // the mark of a train standing on the square
            int standing = laidTwice(paintedUnder(TileOverlay.parked(road.getB())), once);

            assertTrue(standing <= 3, standing + " pixels of the train's line on " + covered + " are laid twice under the"
                + " mark of a train standing there - a second orange beside " + rgbOf(commonestOrange(once)) + " (RSA66-C5)");

            // and a run that ends on the square, its line along half the road
            int ending = laidTwice(paintedUnder(new TileOverlay(TileOverlay.State.REACHED, true, false,
                Arrays.asList(new TileOverlay.Segment(road.getA(), null, TileOverlay.State.REACHED)))), once);

            assertTrue(ending <= 3, ending + " pixels of the train's line on " + covered + " are laid twice where a run"
                + " that ends there does not reach (RSA66-C5)");
        });
    }

    /**
     * The pixels of a train's line laid twice: against the same square painted with its line laid once, orange in both
     * and redder by 15 or more, and not paled toward white as a chevron under the line is.  Pixel by pixel because the
     * line laid once is not one color: a sensor's light contact shows through it.
     */
    private static int laidTwice(BufferedImage shot, BufferedImage once)
    {
        int count = 0;

        for (int y = 0; y < shot.getHeight(); y++)
        {
            for (int x = 0; x < shot.getWidth(); x++)
            {
                int rgb = shot.getRGB(x, y) & 0xFFFFFF, was = once.getRGB(x, y) & 0xFFFFFF;

                if (Rendered.isTrainOrange(rgb) && Rendered.isTrainOrange(was)
                    && ((rgb >> 16) & 0xFF) - ((was >> 16) & 0xFF) >= 15 && ((rgb >> 8) & 0xFF) < 160) count++;
            }
        }

        return count;
    }

    /**
     * Where coaches are chosen, a train is drawn as whole coaches, one to a square, each stopping short of the square's
     * edge, so the gaps fall at the joins on a curve as on a straight (T2 of the look's train tails); a dash pattern
     * would restart at every square and leave a stub.
     *
     * MUTATION: draw the line edge to edge again and this fails.
     */
    @Test(dependsOnMethods = "testACoveredSquareIsMarkedInOrange")
    public void testTheTrainIsDrawnAsWholeCoaches()
    {
        assertBuilt();

        int atTheEdge = orangeAtTheEdge(asCoaches);

        assertEquals(atTheEdge, 0, atTheEdge + " orange pixels lie on the edge of " + covered + " - the train is drawn"
            + " edge to edge, not as a coach that stops short of the square, so the next square's coach meets it with no"
            + " gap");
    }

    /**
     * The train is drawn as the line, edge to edge along its road, unless a preference chooses coaches.  Adam: "revert
     * back to the original occupied line shape".
     *
     * MUTATION: make coaches the default again, or draw coaches whatever the style, and this fails.
     */
    @Test(dependsOnMethods = "testACoveredSquareIsMarkedInOrange")
    public void testTheTrainIsDrawnAsALineByDefault()
    {
        assertBuilt();

        assertTrue(orangeAtTheEdge(withTheTrain) > 0, "the train on " + covered + " stops short of the square's edge -"
            + " it is drawn as coaches, where Adam chose the line: \"revert back to the original occupied line shape\"");
    }

    /**
     * The train's line is see-through.  Adam: "can we change to the see through tail line".  Read off the picture as
     * the commonest orange pixel, not off the constant: a solid line's commonest pixel is the solid color.
     *
     * MUTATION: draw it solid, or make the soft orange the default, and this fails.
     */
    @Test(dependsOnMethods = "testACoveredSquareIsMarkedInOrange")
    public void testTheTrainIsSeeThrough()
    {
        assertBuilt();

        int commonest = commonestOrange(withTheTrain);

        int brightest = Math.max((commonest >> 16) & 0xFF, Math.max((commonest >> 8) & 0xFF, commonest & 0xFF));

        assertTrue(brightest <= 220, "the train's line on " + covered + " is a solid " + rgbOf(commonest) + " - the"
            + " track does not show through it, where Adam chose the see-through line");
    }

    /**
     * The soft orange, rgb(245,140,60), solid, is still the other color a preference may choose.
     *
     * MUTATION: let the switch choose nothing, or the soft orange be another color, and this fails.
     */
    @Test(dependsOnMethods = "testACoveredSquareIsMarkedInOrange")
    public void testTheSoftOrangeIsStillAChoice()
    {
        assertBuilt();

        int commonest = commonestOrange(asSoftOrange);

        assertTrue(Pixels.within(commonest, new Color(245, 140, 60).getRGB(), 4), "set to the soft orange,"
            + " the train's line on " + covered + " is " + rgbOf(commonest) + ", not rgb(245,140,60)");
    }

    /** The commonest orange pixel in a picture of the square. */
    private static int commonestOrange(BufferedImage shot)
    {
        // Not Pixels.commonest: three oranges tie on this square, and these claims read the one this map gives first
        Map<Integer, Integer> counts = new HashMap<>();

        for (int y = 0; y < shot.getHeight(); y++)
        {
            for (int x = 0; x < shot.getWidth(); x++)
            {
                int rgb = shot.getRGB(x, y) & 0xFFFFFF;

                if (Rendered.isTrainOrange(rgb)) counts.merge(rgb, 1, Integer::sum);
            }
        }

        assertFalse(counts.isEmpty(), "nothing orange on " + covered + " to read the colour off");

        return Collections.max(counts.entrySet(), Map.Entry.comparingByValue()).getKey();
    }

    private static String rgbOf(int rgb)
    {
        return "rgb(" + ((rgb >> 16) & 0xFF) + "," + ((rgb >> 8) & 0xFF) + "," + (rgb & 0xFF) + ")";
    }

    /** The orange pixels on a picture's outermost ring. */
    private static int orangeAtTheEdge(BufferedImage shot)
    {
        return orangePixels(shot) - orangePixels(shot.getSubimage(1, 1, shot.getWidth() - 2, shot.getHeight() - 2));
    }

    /** The large size, where a cap is wide enough to tell round from flat. */
    private static final int LARGE = 60;

    /** What a claim looks at on a square at the end of the train: the square, its painting, and its uncovered sides. */
    private interface EndSquare
    {
        void look(TileKey square, BufferedImage shot, List<TilePorts.Side> open);
    }

    /**
     * Gives the look each covered square beside a covered one that has a side the train does not reach, painted at the
     * large size; returns how many it gave.
     */
    private static int eachEndSquareOfTheTrain(EndSquare look) throws Exception
    {
        int ends = 0;

        for (TileKey square : TileLengths.onTheEdges(session))
        {
            if (!covered(square) || artOn(square) == null) continue;

            List<TilePorts.Side> open = new ArrayList<>();

            boolean runsOn = false;

            for (TilePorts.Side side : TilePorts.Side.values())
            {
                TileKey beside = besideOn(square, side);

                if (beside == null) continue;

                if (covered(beside)) runsOn = true;
                else open.add(side);
            }

            if (!runsOn || open.isEmpty()) continue;

            BufferedImage shot = Pixels.paint(drawnTileFor(square, LARGE), LARGE);

            // A square the train covers with no line to draw - a link's - says nothing about how a line ends
            if (orangePixels(shot) == 0) continue;

            ends++;

            look.look(square, shot, open);
        }

        return ends;
    }

    /**
     * The train's line ends rounded where the train ends, not cut off flat on the square's edge: each of the train's
     * end squares is painted at the large size, with nothing orange on the edge of a side the train does not reach.
     *
     * MUTATION: run the line to the edge at the train's end as it runs between squares, and this fails.
     */
    @Test(dependsOnMethods = "testACoveredSquareIsMarkedInOrange")
    public void testTheTrainEndsRounded() throws Exception
    {
        assertBuilt();

        try
        {
            layTheTrain(4);

            int ends = eachEndSquareOfTheTrain((square, shot, open) ->
            {
                for (TilePorts.Side side : open)
                {
                    int onTheEdge = orangeOnTheEdge(shot, side);

                    assertTrue(onTheEdge <= 1, "the train's line on " + square + " is cut off flat on its " + side
                        + " edge (" + onTheEdge + " orange pixels on it), where the train goes no further - it does not"
                        + " end rounded");
                }
            });

            assertTrue(ends > 0, "precondition: the train has no end square with a line on it to look at");
        }
        finally
        {
            layTheTrain(0);
        }
    }

    /**
     * The train's line can end square again, run to the edge and cut off flat, with one switch
     * (`LayoutLabel.TailEnds`); rounded is the default.  Adam: "make it easy to revert to the old, non rounded orange
     * train tails".  With the switch set to SQUARE, an end square's line lays its width on the edge it stops at.
     *
     * MUTATION: let the line ignore the switch and this fails.
     */
    @Test(dependsOnMethods = "testACoveredSquareIsMarkedInOrange")
    public void testTheTrainsEndsCanBeSquareAgain() throws Exception
    {
        assertBuilt();

        assertEquals(LayoutLabel.tailEnds(), LayoutLabel.TailEnds.ROUNDED,
            "a train's line does not end rounded by default");

        try
        {
            LayoutLabel.setTailEnds(LayoutLabel.TailEnds.SQUARE);

            layTheTrain(4);

            final int[] flat = new int[1];

            int ends = eachEndSquareOfTheTrain((square, shot, open) ->
            {
                for (TilePorts.Side side : open)
                {
                    if (orangeOnTheEdge(shot, side) > LARGE / 30) flat[0]++;
                }
            });

            assertTrue(ends > 0, "precondition: the train has no end square with a line on it to look at");

            assertTrue(flat[0] > 0, "with the train's ends set SQUARE, no end square's line reaches the edge it stops at - the"
                + " switch back to the old tails does nothing");
        }
        finally
        {
            LayoutLabel.setTailEnds(null);

            layTheTrain(0);
        }
    }

    /**
     * A square whose own line did not change is redrawn when the square beside it changed: the train's last square ends
     * rounded only while the train goes no further.  Asked of the window's own refresh, with Swing's repaint requests
     * recorded.
     *
     * MUTATION: redraw only the squares whose roads changed, and this fails.
     */
    @Test(dependsOnMethods = "testACoveredSquareIsMarkedInOrange")
    public void testTheSquareBesideAChangedLineIsRedrawn() throws Exception
    {
        assertBuilt();

        try
        {
            Map<TileKey, Set<TileGraph.RouteId>> atThree = coveredAt(3);
            Map<TileKey, Set<TileGraph.RouteId>> atFour = coveredAt(4);

            // THE SQUARE: covered at both lengths along the same roads, beside one only the longer train covers
            TileKey kept = null;

            for (TileKey square : atThree.keySet())
            {
                if (!atThree.get(square).equals(atFour.get(square))) continue;

                for (TilePorts.Side side : TilePorts.Side.values())
                {
                    TileKey beside = besideOn(square, side);

                    if (beside != null && atFour.containsKey(beside) && !atThree.containsKey(beside)) kept = square;
                }
            }

            assertNotNull(kept, "precondition: no square the train covers at a length of 3 lies beside one it covers only"
                + " at 4: " + atThree.keySet() + " / " + atFour.keySet());

            coveredAt(3);

            final LayoutLabel watched = drawnTileFor(kept, TILE);

            Set<JComponent> asked;

            try (RepaintRecorder repaints = RepaintRecorder.install())
            {
                coveredAt(4);

                asked = repaints.dirtied();
            }

            assertTrue(asked.contains(watched), "the train grew from 3 to 4 and " + kept + ", its last square before,"
                + " was not redrawn - its line stays rounded short of a square the train now covers");
        }
        finally
        {
            layTheTrain(0);
        }
    }

    /** The train at a length, the window's marks worked out again, and the squares it covers along their roads. */
    private static Map<TileKey, Set<TileGraph.RouteId>> coveredAt(int length)
        throws Exception
    {
        layTheTrain(length);

        Map<TileKey, Set<TileGraph.RouteId>> out = new LinkedHashMap<>();

        // THE SENSORS' SQUARES TOO, which `TileLengths.onTheEdges` - the squares along the roads - leaves out: a train
        // lies across them
        Set<TileKey> squares = new LinkedHashSet<>(TileLengths.onTheEdges(session));

        squares.addAll(session.getReducer().getPoints().keySet());

        for (TileKey square : squares)
        {
            if (covered(square)) out.put(square, new LinkedHashSet<>(ui.coveredRoutesAt(square)));
        }

        return out;
    }

    /** The square beside one across a side, on the same page. */
    private static TileKey besideOn(TileKey square, TilePorts.Side side)
    {
        switch (side)
        {
            case N: return new TileKey(square.getPage(), square.getX(), square.getY() - 1);
            case S: return new TileKey(square.getPage(), square.getX(), square.getY() + 1);
            case E: return new TileKey(square.getPage(), square.getX() + 1, square.getY());
            case W: return new TileKey(square.getPage(), square.getX() - 1, square.getY());
            default: return null;
        }
    }

    /** The orange pixels on one side's edge of a picture. */
    private static int orangeOnTheEdge(BufferedImage shot, TilePorts.Side side)
    {
        int w = shot.getWidth(), h = shot.getHeight();

        switch (side)
        {
            case N: return orangePixels(shot.getSubimage(0, 0, w, 1));
            case S: return orangePixels(shot.getSubimage(0, h - 1, w, 1));
            case W: return orangePixels(shot.getSubimage(0, 0, 1, h));
            default: return orangePixels(shot.getSubimage(w - 1, 0, 1, h));
        }
    }

    /** Whether the window draws a standing train across `square`. */
    private static boolean covered(TileKey square)
    {
        return MainWindow.<Boolean>call(ui, "isTrackCovered", square);
    }
}
