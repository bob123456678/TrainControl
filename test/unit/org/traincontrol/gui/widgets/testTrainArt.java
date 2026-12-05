package org.traincontrol.gui.widgets;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `TrainArt` on its own (FR-232, D307): the running train's marker painted on a clear square, at its own 64 units and
 * at other sizes and turns.  Its integration test is `ui.testTilesLookAsTheyDid`, against today's picture.
 */
public class testTrainArt
{
    /** A clear square of {@code px} pixels after {@code paint}. */
    private static BufferedImage painted(int px, Consumer<Graphics2D> paint)
    {
        BufferedImage image = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        paint.accept(g);
        g.dispose();
        return image;
    }

    /** The marker painted at (x, y) on a clear square of 64 pixels: its colors at the points {@code xy}. */
    private static String marker(double x, double y, double side, double halo, boolean paused, String points)
    {
        return testLampArt.at(painted(64, g -> TrainArt.paint(g, x, y, side, halo, paused)), points);
    }

    /**
     * The body is dark, #1A1C20, with a white cab window, edged in white 2 units wide (from 8 to 10 left of the cab,
     * 60 to 62 right of the boiler) and clear beyond; the wheels are apart.
     *
     * MUTATION: leave the window out of the body in `TrainArt.paint` (drop `body.subtract(...)`).
     */
    @Test
    public void testItIsADarkLocomotiveEdgedInWhite()
    {
        String body = "40,33 11,33 21,50", window = "20,25", edges = "9,33 61,33", beyond = "6,33 63,33";
        String apart = "29,48";
        assertEquals(marker(0, 0, 64, 0, false, String.join(" ", body, window, edges, beyond, apart)),
            "ff1a1c20 ff1a1c20 ff1a1c20 ffffffff ffffffff ffffffff 0 0 ffffffff");
    }

    /**
     * The halo reaches as far past the white edge as asked: 3 pixels more makes pixels 5 and 6 left of the cab white,
     * 4 still clear.
     *
     * MUTATION: in `TrainArt.paint`, leave the halo out of the white stroke (`4 * u` alone).
     */
    @Test
    public void testTheHaloReachesPastTheEdge()
    {
        assertEquals(marker(0, 0, 64, 3, false, "6,33 5,33 4,33 40,33"), "ffffffff ffffffff 0 ff1a1c20");
    }

    /**
     * A paused train's body is the mid gray today's loop makes of the dark, #A1A1A1; its window and edge stay white.
     *
     * MUTATION: in `TrainArt.paint`, draw a paused train `DARK`.
     */
    @Test
    public void testAPausedTrainIsGray()
    {
        assertEquals(marker(0, 0, 64, 0, true, "40,33 20,25 9,33"), "ffa1a1a1 ffffffff ffffffff");
    }

    /**
     * It is drawn where asked, at the size asked and under the Graphics' turn: at (10, 6) and 32 pixels its body and
     * window move and halve; turned a quarter clockwise the window lies where the dome was.
     *
     * MUTATION: in `TrainArt.paint`, paint at (0, 0) whatever x and y are.
     */
    @Test
    public void testItFollowsThePlaceSizeAndTurn()
    {
        assertEquals(marker(10, 6, 32, 0, false, "30,22 20,18 14,22 12,22"), "ff1a1c20 ffffffff ffffffff 0");

        BufferedImage turned = painted(64, g ->
        {
            g.translate(64, 0);
            g.rotate(Math.PI / 2);
            TrainArt.paint(g, 0, 0, 64, 0, false);
        });

        assertEquals(testLampArt.at(turned, "39,20 31,40"), "ffffffff ff1a1c20");
        assertEquals(marker(0, 0, 64, 0, false, "39,20"), "ff1a1c20", "the dome");
    }

    /**
     * It antialiases its own edge whatever the Graphics asks: on a plain Graphics some pixel is partly clear.
     *
     * MUTATION: in `TrainArt.paint`, turn `KEY_ANTIALIASING` off.
     */
    @Test
    public void testItAntialiasesItself()
    {
        BufferedImage image = new BufferedImage(30, 30, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        TrainArt.paint(g, 3, 3, 24, 0, false);
        g.dispose();
        boolean partial = false;

        for (int y = 0; y < 30; y++)
        {
            for (int x = 0; x < 30; x++) partial |= (image.getRGB(x, y) >>> 24) % 255 != 0;
        }

        assertTrue(partial, "no pixel is partly clear");
    }
}
