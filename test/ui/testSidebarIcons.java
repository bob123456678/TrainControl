package ui;

import java.awt.image.BufferedImage;
import java.net.URL;
import javax.imageio.ImageIO;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import support.SourceOf;

/**
 * The sidebar icons are one flat color, and that color is the theme's (FR-029).
 *
 * Adam: "Try using dark gray like 333 for the icons, rather than the blue."  So the color asserted here is #333333.
 * Safe on this application because there is exactly one look and feel (`FlatLightLaf.setup()`, no dark variant); if a
 * dark theme is ever added this has to be revisited.
 *
 * Asserted: the file is there, it is one color, and it is the color the rest of the window is painted in.  The size is
 * deliberately NOT asserted: `getTabIcon` scales whatever it finds to 30 pixels tall.
 *
 * @author Adam
 */
public class testSidebarIcons
{
    /** Every tab in the sidebar, by the file it is drawn from. */
    private static final String[] ICONS =
    {
        "loc", "track", "autonomy", "signal", "route", "stats", "log"
    };

    /**
     * The one color every icon is drawn in, written down twice on purpose - here and in `docs/tools/tab-icons.py`,
     * which drew the files - because nothing the compiler can see connects them.
     */
    private static final int ICON_INK = 0x333333;

    /**
     * Each icon is a single color on transparency.
     *
     * A flat mark reads at 30 pixels; a picture does not.  Partial alpha is allowed (the edges are antialiased) but
     * every pixel with any opacity at all has to be the same color underneath.
     */
    @Test
    public void testEverySidebarIconIsOneFlatColour() throws Exception
    {
        for (String name : ICONS)
        {
            URL url = TrainControlUI.class.getResource("resources/tabs/" + name + ".png");

            assertNotNull(url, "resources/tabs/" + name + ".png is not on the classpath. The sidebar "
                + "draws it by name and would come up blank, which is a thing nobody looks at twice");

            BufferedImage image = ImageIO.read(url);

            assertNotNull(image, name + ".png could not be decoded as an image");

            int ink = 0;

            for (int x = 0; x < image.getWidth(); x++)
            {
                for (int y = 0; y < image.getHeight(); y++)
                {
                    int pixel = image.getRGB(x, y);

                    int alpha = (pixel >>> 24) & 0xFF;

                    // Nearly transparent is the antialiased edge, where the color is unreliable and
                    // nobody can see it anyway.
                    if (alpha < 128) continue;

                    ink++;

                    assertEquals(pixel & 0xFFFFFF, ICON_INK,
                        name + ".png has a pixel at " + x + "," + y + " that is #"
                        + Integer.toHexString(pixel & 0xFFFFFF) + " rather than #"
                        + Integer.toHexString(ICON_INK) + ". These are meant to be one flat colour: "
                        + "a mark that reads at thirty pixels, which is the size the sidebar draws "
                        + "them at");
                }
            }

            assertTrue(ink > 1000, name + ".png is nearly empty - " + ink + " opaque pixels - so "
                + "whatever is in the file, it is not an icon");
        }
    }

    /**
     * Each tab's icon is set on the tab that icon is for.
     *
     * `showTabIcons` pairs each icon with its tab's page and finds the tab by the page, so moving a tab cannot move its
     * icon (OB-528).  What can still drift: a page paired with another tab's icon, and `setViewListener` applying the
     * icons before the routes tab is moved, whose `insertTab` gives the tab its title back.  This reads the source: the
     * real order needs a model and a control station.
     *
     * MUTATION: swap two icons in `showTabIcons`' table, or call it before the routes tab's `insertTab`, and this fails.
     */
    @Test
    public void testEachTabIconIsOnTheTabItNames() throws Exception
    {
        String table = SourceOf.withoutComments(SourceOf.declaration("private void showTabIcons("));
        java.util.Map<String, String> icons = new java.util.TreeMap<>();
        java.util.regex.Matcher pair = java.util.regex.Pattern.compile("\\{this\\.(\\w+), (TAB_ICON_\\w+),").matcher(table);

        while (pair.find()) icons.put(pair.group(1), pair.group(2));

        java.util.Map<String, String> expected = new java.util.TreeMap<>();
        expected.put("layoutPanel", "TAB_ICON_LAYOUT");
        expected.put("autoPanel", "TAB_ICON_AUTONOMY");
        expected.put("RoutePanel", "TAB_ICON_ROUTES");
        expected.put("KeyboardPanel", "TAB_ICON_KEYBOARD");
        expected.put("stats", "TAB_ICON_STATS");
        expected.put("logPanel", "TAB_ICON_LOG");

        assertEquals(icons, expected, "a tab's page is paired with another tab's icon, or has none");

        String listener = SourceOf.withoutComments(SourceOf.declaration("public void setViewListener("));
        int moved = listener.indexOf("insertTab(\"Rout\""), shown = listener.indexOf("showTabIcons();");

        assertTrue(moved >= 0 && shown > moved, "the icons are not applied after the routes tab is moved, so its "
            + "title comes back beside its icon");
    }

    /**
     * An icon legible at 512 pixels can be a gray smudge at 30.  The scaling the application does is done here too, and
     * what is asserted is that a useful part of the mark survives it: enough ink to be a shape, and not so much that it
     * is a filled square.
     */
    @Test
    public void testEverySidebarIconSurvivesBeingScaledDown() throws Exception
    {
        for (String name : ICONS)
        {
            BufferedImage source =
                ImageIO.read(TrainControlUI.class.getResource("resources/tabs/" + name + ".png"));

            BufferedImage small = new BufferedImage(30, 30, BufferedImage.TYPE_INT_ARGB);

            java.awt.Graphics2D g = small.createGraphics();

            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);

            g.drawImage(source, 0, 0, 30, 30, null);
            g.dispose();

            int ink = 0;

            for (int x = 0; x < 30; x++)
            {
                for (int y = 0; y < 30; y++)
                {
                    if (((small.getRGB(x, y) >>> 24) & 0xFF) > 100) ink++;
                }
            }

            assertTrue(ink > 40,
                name + " leaves only " + ink + " visible pixels at 30x30, which is a smudge rather "
                + "than an icon. Whatever it is, it is drawn too finely for the size it is seen at");

            assertTrue(ink < 700,
                name + " covers " + ink + " of 900 pixels at 30x30, which is close enough to a filled "
                + "square that its shape says nothing");
        }
    }

}
