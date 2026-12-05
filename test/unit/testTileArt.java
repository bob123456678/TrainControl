package unit;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;
import java.util.TreeSet;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.widgets.TileArt;

/**
 * `TileArt` on its own (FR-232): the rail, dash, chord and end bar it draws every square from, at any size, turn and
 * screen scale, in one color at every size (D303).  Its integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testTileArt
{
    private static final int BLACK = 0xff000000, EDGE = 0xff666666, DASH = 0xff999999;

    /** Column {@code x} of the picture, top to bottom, as ARGB. */
    private static int[] column(BufferedImage image, int x)
    {
        int[] out = new int[image.getHeight()];
        for (int y = 0; y < out.length; y++) out[y] = image.getRGB(x, y);
        return out;
    }

    private static boolean ink(int argb)
    {
        return (argb >>> 24) > 127;
    }

    private static boolean same(BufferedImage a, BufferedImage b, int left, int top)
    {
        for (int y = 0; y < b.getHeight(); y++)
        {
            for (int x = 0; x < b.getWidth(); x++) if (a.getRGB(left + x, top + y) != b.getRGB(x, y)) return false;
        }

        return true;
    }

    /**
     * A straight is today's rail: 8/30 of the square wide and centered, black between edge lines 1 px wide per 60 (rows
     * 11-18 at 30, 22-37 at 60, 44-75 at 120), the width rounded so it stays centered at other sizes.
     *
     * MUTATION: make the rail 2 px wider in `TilePen` (`h = ... + 2`), or its edge lines `s / 30` thick.
     */
    @Test
    public void testAStraightIsTodaysRailAtEverySize()
    {
        int[][] rows = {{30, 11, 18}, {60, 22, 37}, {120, 44, 75}, {46, 17, 28}, {75, 27, 47}};

        for (int[] r : rows)
        {
            int s = r[0], edge = Math.max(1, s / 60);
            int[] col = column(TileArt.image("straight", 0, 0, s), 1);

            for (int y = 0; y < s; y++)
            {
                int want = y < r[1] || y > r[2] ? 0 : y < r[1] + edge || y > r[2] - edge ? EDGE : BLACK;
                assertEquals(Integer.toHexString(col[y]), Integer.toHexString(want), "row " + y + " of a straight at " + s);
            }
        }
    }

    /**
     * One color at every size (D303): a straight, a crossing and an end are drawn only in black, the edge gray #666666
     * and the dash gray #999999, at 30 too, where today's art has #333333 edges.
     *
     * MUTATION: draw the edges #333333 below 46 px in `TilePen`.
     */
    @Test
    public void testOneGrayAtEverySize()
    {
        for (String kind : new String[] {"straight", "cross", "end"})
        {
            for (int s : new int[] {30, 46, 60, 120})
            {
                Set<String> colors = new TreeSet<>();
                BufferedImage image = TileArt.image(kind, 0, 0, s);

                for (int y = 0; y < s; y++)
                {
                    for (int x = 0; x < s; x++) if (ink(image.getRGB(x, y))) colors.add(Integer.toHexString(image.getRGB(x, y)));
                }

                assertTrue(new TreeSet<>(java.util.Arrays.asList("ff000000", "ff666666", "ff999999")).containsAll(colors),
                    kind + " at " + s + " uses " + colors);
                assertTrue(colors.contains("ff666666"), kind + " at " + s + " has no edge gray: " + colors);
            }
        }
    }

    /**
     * The dash is half the rail high and half the square long; outlined where 4 pixels stay inside (46 up), with end
     * caps only below, as the 30 art.
     *
     * MUTATION: always outline the dash in `TilePen.dash` (`outlined = true`).
     */
    @Test
    public void testTheDashIsOutlinedWhereItHasRoom()
    {
        BufferedImage small = TileArt.image("straight", 0, 0, 30), large = TileArt.image("straight", 0, 0, 60);

        assertEquals(column(small, 15)[13], DASH, "the 30 dash's top row is gray: end caps only");
        assertEquals(column(small, 7)[14], EDGE, "the 30 dash has an end cap");
        assertEquals(column(small, 6)[14], BLACK, "the 30 dash starts at a quarter of the square");
        assertEquals(column(large, 30)[26], EDGE, "the 60 dash is outlined");
        assertEquals(column(large, 30)[27], DASH);
        assertEquals(column(large, 44)[30], EDGE, "the 60 dash ends at three quarters of the square");
        assertEquals(column(large, 45)[30], BLACK);
    }

    /**
     * A chord meets a straight on the square's edge: its ink on the edge it leaves through spans the straight's rows,
     * within a pixel at each end, so neighbors join with no step.
     *
     * MUTATION: cut the chord as wide as a straight's dash instead of its rail in `TilePen.cut`.
     */
    @Test
    public void testAChordMeetsAStraightOnTheEdge()
    {
        for (int s : new int[] {30, 46, 60, 120})
        {
            int[] chord = column(TileArt.image("curve", 0, 0, s), s - 1);
            int[] straight = column(TileArt.image("straight", 0, 0, s), s - 1);
            int first = -1, last = -1, from = -1, to = -1;

            for (int y = 0; y < s; y++)
            {
                if (ink(chord[y]) && first < 0) first = y;
                if (ink(chord[y])) last = y;
                if (ink(straight[y]) && from < 0) from = y;
                if (ink(straight[y])) to = y;
            }

            assertTrue(Math.abs(first - from) <= 1 && Math.abs(last - to) <= 1,
                "at " + s + " the curve leaves through rows " + first + "-" + last + ", the straight " + from + "-" + to);
        }
    }

    /**
     * A turned square is the unturned one turned (4 - orientation) quarter turns clockwise, as the bitmaps are, pixel
     * for pixel: an end's stem points north, then west, south and east.
     *
     * MUTATION: in `TileArt.turned`, turn the other way (`turns = orientation % 4`).
     */
    @Test
    public void testATurnIsAQuarterTurnOfTheSquare()
    {
        String[] stem = {"north", "west", "south", "east"};

        for (int s : new int[] {30, 46, 60})
        {
            int c = s / 2;
            int[][] ends = {{c, 1}, {1, c}, {c, s - 2}, {s - 2, c}};

            for (int turn = 0; turn < 4; turn++)
            {
                BufferedImage end = TileArt.image("end", 0, turn, s);

                for (int at = 0; at < 4; at++)
                {
                    assertEquals(ink(end.getRGB(ends[at][0], ends[at][1])), at == turn,
                        "an end turned " + turn + " at " + s + " has its stem " + stem[turn]);
                }
            }

            BufferedImage curve = TileArt.image("curve", 0, 0, s), turned = TileArt.image("curve", 0, 3, s);

            for (int y = 0; y < s; y++)
            {
                for (int x = 0; x < s; x++)
                {
                    assertEquals(turned.getRGB(s - 1 - y, x), curve.getRGB(x, y), "a curve turned 3 at " + s);
                }
            }
        }
    }

    /**
     * On a scaled screen a square is drawn at the screen's pixels: 60 at twice the scale is the 120 square, and at
     * 125% from (10, 10) the 75 square from pixel (13, 13), not the 60 square stretched.
     *
     * MUTATION: in `TileArt.paint`, draw at `size` pixels under g's own transform.
     */
    @Test
    public void testAScaledScreenGetsTheFinerSquare()
    {
        for (String kind : new String[] {"curve", "link", "tunnel"})
        {
            BufferedImage twice = new BufferedImage(120, 120, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = twice.createGraphics();
            g.scale(2, 2);
            assertTrue(TileArt.paint(g, kind, 0, 1, 0, 0, 60));
            g.dispose();
            assertTrue(same(twice, TileArt.image(kind, 0, 1, 120), 0, 0), kind + " at 60 on a 200% screen");

            BufferedImage quarter = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
            g = quarter.createGraphics();
            g.scale(1.25, 1.25);
            TileArt.paint(g, kind, 0, 2, 10, 10, 60);
            g.dispose();
            assertTrue(same(quarter, TileArt.image(kind, 0, 2, 75), 13, 13), kind + " at 60 on a 125% screen");
        }
    }

    /**
     * A kind no family draws yet is today's picture, turned and sized as LayoutDiagramComponent draws it; one with no
     * picture draws nothing and says so; empty and text squares are blank.
     *
     * MUTATION: in `TileArt.paint`, return without drawing when no family draws the kind.
     */
    @Test
    public void testAKindNotYetDrawnIsTodaysPicture() throws Exception
    {
        assertTrue(TileArt.drawn("curve"));
        assertFalse(TileArt.drawn("lamp"));

        BufferedImage today = new BufferedImage(60, 60, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = today.createGraphics();
        g.drawImage(LayoutDiagramComponent.getImage("lamp_active.png", 60, 1), 0, 0, null);
        g.dispose();
        assertTrue(same(TileArt.image("lamp", 1, 1, 60), today, 0, 0), "a lit lamp is today's picture");

        BufferedImage nothing = new BufferedImage(30, 30, BufferedImage.TYPE_INT_ARGB);
        g = nothing.createGraphics();
        assertFalse(TileArt.paint(g, "no such kind", 0, 0, 0, 0, 30));
        g.dispose();

        for (BufferedImage blank : new BufferedImage[] {nothing, TileArt.image("empty", 0, 0, 30),
            TileArt.image("text", 0, 2, 60)})
        {
            for (int y = 0; y < blank.getHeight(); y++)
            {
                for (int x = 0; x < blank.getWidth(); x++) assertEquals(blank.getRGB(x, y), 0, "a blank square");
            }
        }
    }
    /**
     * An active sensor's red arrows come alone, turned as its square, and are exactly the active square's red:
     * LayoutLabel can draw them unfaded without cutting them out of the picture.  Other kinds have none.
     *
     * MUTATION: in `TileArt.arrows`, leave out the turn (`return art`).
     */
    @Test
    public void testASensorsArrowsComeAlone()
    {
        for (String kind : new String[] {"s88", "s88_curve", "s88_double_curve"})
        {
            for (int turn = 0; turn < 4; turn++)
            {
                BufferedImage arrows = TileArt.arrows(kind, turn, 60), square = TileArt.image(kind, 1, turn, 60);
                int solid = 0;

                for (int i = 0; i < 3600; i++)
                {
                    int a = arrows.getRGB(i % 60, i / 60), q = square.getRGB(i % 60, i / 60);
                    String where = kind + " turn " + turn + " at (" + i % 60 + ", " + i / 60 + ")";

                    if (a >>> 24 == 255) solid++;
                    if (a >>> 24 == 255) assertEquals(Integer.toHexString(q), Integer.toHexString(a), where);
                    else assertNotEquals(Integer.toHexString(q), "ffe60000", where + ": left out");
                }

                assertTrue(solid > 100, kind + " turn " + turn + ": " + solid + " arrow pixels");
            }
        }

        BufferedImage none = TileArt.arrows("straight", 0, 30);

        for (int i = 0; i < 900; i++) assertEquals(none.getRGB(i % 30, i / 30), 0, "a straight has no arrows");
    }
}
