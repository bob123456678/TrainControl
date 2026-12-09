package ui;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.gui.accessory.AccessoryKeyboard;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.SegmentedControl;
import support.Components;
import support.Reflect;

/**
 * Where the keyboard tab's heading ("Control Accessories by Address") and its keys stand, measured on screen.
 */
public class testTheKeyboardHeadingSitsWhereTheRoutesDoes extends support.SettingsClass
{
    @Override
    protected String[] made()
    {
        return new String[0];
    }

    /** Where a heading's top left corner is, from the corner of the tab strip's page it is on. */
    private static Point corner(JTabbedPane tabs, String tab, String label) throws Exception
    {
        Component page = (Component) Reflect.get(TrainControlUI.class, ui, tab);
        Component heading = (Component) Reflect.get(TrainControlUI.class, ui, label);

        return Components.onTheEventThread(() ->
        {
            tabs.setSelectedComponent(page);
            tabs.validate();
            tabs.doLayout();

            return SwingUtilities.convertPoint(heading, 0, 0, page);
        });
    }

    /** Runs the work with the main window on screen, which hides again after. */
    private static <T> T shown(Callable<T> work) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            ui.setVisible(true);

            return null;
        });

        try
        {
            Components.settle();

            return work.call();
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                ui.setVisible(false);

                return null;
            });
        }
    }

    private static JTabbedPane tabs() throws Exception
    {
        JTabbedPane tabs = (JTabbedPane) Reflect.get(TrainControlUI.class, ui, "KeyboardTab");

        assertNotNull(tabs, "the main window has no keyboard tab strip");

        return tabs;
    }

    /**
     * The heading stands where the Routes tab's heading ("Route and Condition Setup") stands, from the tab's own corner
     * (OB-435).
     *
     * MUTATION: give the keyboard heading's GridBag insets in `TrainControlUI.mountKeyboardPanel` another left or top
     * than the Routes tab's, and this fails.
     */
    @Test
    public void testTheTwoHeadingsShareACorner() throws Exception
    {
        JTabbedPane tabs = tabs();

        shown(() ->
        {
            Point keyboard = corner(tabs, "KeyboardPanel", "KeyboardLabel");
            Point routes = corner(tabs, "RoutePanel", "routeLabel");

            assertEquals(keyboard, routes, "the keyboard heading is not where the Routes heading is, from its tab's corner");

            return null;
        });
    }

    /** The screen x of the heading's text, then of each row's first key, with the keyboard tab chosen. */
    private static List<Integer> leftEdges(JTabbedPane tabs) throws Exception
    {
        corner(tabs, "KeyboardPanel", "KeyboardLabel");

        JLabel heading = (JLabel) Reflect.get(TrainControlUI.class, ui, "KeyboardLabel");
        AccessoryKeyboard keys = (AccessoryKeyboard) Reflect.get(TrainControlUI.class, ui, "keyboardKeys");

        return Components.onTheEventThread(() ->
        {
            List<Integer> edges = new ArrayList<>();

            edges.add(heading.getLocationOnScreen().x + heading.getInsets().left);

            for (int row = 0; row < AccessoryKeyboard.ROWS; row++)
            {
                edges.add(keys.number(row * AccessoryKeyboard.COLUMNS + 1).getParent().getLocationOnScreen().x);
            }

            return edges;
        });
    }

    /**
     * Each row's first key starts at the heading's left edge, to the pixel, at the window's size and with the window
     * made wider and taller (MT-954).
     *
     * MUTATION: give the keys' GridBag insets in `TrainControlUI.mountKeyboardPanel` a left of 6, and this fails.
     */
    @Test
    public void testTheKeysStartAtTheHeadingsLeftEdge() throws Exception
    {
        JTabbedPane tabs = tabs();

        shown(() ->
        {
            Dimension was = Components.onTheEventThread(ui::getSize);

            try
            {
                for (int grown : new int[] {0, 300})
                {
                    Components.onTheEventThread(() ->
                    {
                        ui.setSize(was.width + grown, was.height + grown / 3);
                        ui.validate();

                        return null;
                    });

                    Components.settle();

                    List<Integer> edges = leftEdges(tabs);

                    for (int row = 1; row < edges.size(); row++)
                    {
                        assertEquals((int) edges.get(row), (int) edges.get(0), "row " + row + "'s first key does not start at the "
                            + "heading's left edge, with the window " + grown + " pixels wider");
                    }
                }
            }
            finally
            {
                Components.onTheEventThread(() ->
                {
                    ui.setSize(was);

                    return null;
                });
            }

            return null;
        });
    }

    /**
     * The key's height, its number strip's, the keys' bottom, the bottom row's top and bottom, the heading's top and the
     * gap between MM2 and DCC, in the keyboard page's pixels.
     */
    private static int[] measure(JTabbedPane tabs) throws Exception
    {
        corner(tabs, "KeyboardPanel", "KeyboardLabel");

        java.awt.Container page = (java.awt.Container) Reflect.get(TrainControlUI.class, ui, "KeyboardPanel");
        JLabel heading = (JLabel) Reflect.get(TrainControlUI.class, ui, "KeyboardLabel");
        AccessoryKeyboard keys = (AccessoryKeyboard) Reflect.get(TrainControlUI.class, ui, "keyboardKeys");
        Component row = ((Component) Reflect.get(TrainControlUI.class, ui, "resetActuationsButton")).getParent();
        Component mm2 = (Component) Reflect.get(TrainControlUI.class, ui, "MM2");
        Component dcc = (Component) Reflect.get(TrainControlUI.class, ui, "DCC");

        return Components.onTheEventThread(() -> new int[]
        {
            keys.number(1).getParent().getHeight(), keys.number(1).getHeight(), keys.getY() + keys.getHeight(), row.getY(),
            page.getHeight() - (row.getY() + row.getHeight()), heading.getY(), dcc.getX() - (mm2.getX() + mm2.getWidth())
        });
    }

    /**
     * The keys are 54 pixels tall with a 24 pixel number strip, the bottom row stands as far above the page's bottom as
     * the heading is below its top, and the keys end close above that row; with the window 200 pixels taller the keys
     * keep their height and the row stays at the bottom (OB-560).
     *
     * MUTATION: set `KEY_HEIGHT` back to 43 or `NUMBER_HEIGHT` back to 16 in `AccessoryKeyboard`, or put the weighty glue
     * back under the bottom row, or drop the strut between MM2 and DCC, in `TrainControlUI.mountKeyboardPanel`, and this
     * fails.
     */
    @Test
    public void testTheKeysAreTallAndTheBottomRowStaysAtTheBottom() throws Exception
    {
        JTabbedPane tabs = tabs();

        shown(() ->
        {
            Dimension was = Components.onTheEventThread(ui::getSize);

            try
            {
                for (int grown : new int[] {0, 200})
                {
                    Components.onTheEventThread(() ->
                    {
                        ui.setSize(was.width, was.height + grown);
                        ui.validate();

                        return null;
                    });

                    Components.settle();

                    int[] m = measure(tabs);
                    String at = ", with the window " + grown + " pixels taller";

                    assertEquals(m[0], 54, "a key is not 54 pixels tall" + at);
                    assertEquals(m[1], 24, "a key's number strip is not 24 pixels tall" + at);
                    assertEquals(m[4], m[5], "the bottom row is not the heading's top gap above the page's bottom" + at);
                    assertTrue(m[6] >= 6, "DCC starts " + m[6] + " pixels after MM2, not at least 6" + at);

                    if (grown == 0)
                    {
                        assertTrue(m[3] - m[2] <= 20, "the keys end more than 20 pixels above the bottom row (D327 A): " + (m[3] - m[2]));
                    }
                }
            }
            finally
            {
                Components.onTheEventThread(() ->
                {
                    ui.setSize(was);

                    return null;
                });
            }

            return null;
        });
    }

    /** The bar painted over white, as it shows on the page. */
    private static BufferedImage paintBar(Component bar)
    {
        BufferedImage img = new BufferedImage(bar.getWidth(), bar.getHeight(), BufferedImage.TYPE_INT_RGB);
        java.util.Arrays.fill(((java.awt.image.DataBufferInt) img.getRaster().getDataBuffer()).getData(), 0xFFFFFF);
        Graphics2D g = img.createGraphics();
        bar.paint(g);
        g.dispose();

        return img;
    }

    /**
     * The 16 ranges are one bar: no button paints its own border or fill, the chosen one is filled with the accent
     * blue, a divider (not the white background) sits between two ranges, one range is chosen at a time and clicking
     * one still switches the page; the bar is under the old 55 pixels and the bottom row stays the heading's gap above
     * the page's bottom (FR-318); a hovered or pressed range on the lower row keeps the line above it (MT-1170).
     *
     * MUTATION: give `AccessoryKeyboard`'s range buttons their content area and border back, or drop the strip's
     * painting, or the line `RangeBar` draws again after a hover fill (over the chosen range too), and this fails.
     */
    @Test
    public void testTheRangesAreOneBarWithTheChosenOneFilled() throws Exception
    {
        JTabbedPane tabs = tabs();

        shown(() ->
        {
            int[] m = measure(tabs);
            AccessoryKeyboard keys = (AccessoryKeyboard) Reflect.get(TrainControlUI.class, ui, "keyboardKeys");

            assertEquals(m[4], m[5], "the bottom row is not the heading's top gap above the page's bottom");

            for (int page : new int[] {1, 6, 16})
            {
                Components.press(keys.tab(page));
                Components.settle();

                int[] out = Components.onTheEventThread(() ->
                {
                    int chosen = 0;
                    int accents = 0;
                    int whiteInk = 0;
                    int accent = SegmentedControl.accent().getRGB() & 0xFFFFFF;
                    Component bar = keys.tab(1).getParent();
                    BufferedImage img = paintBar(bar);

                    for (int p = 1; p <= AccessoryKeyboard.PAGES; p++)
                    {
                        if (keys.tab(p).isSelected()) chosen++;
                        if (keys.tab(p).isBorderPainted() || keys.tab(p).isContentAreaFilled()) chosen += 100;
                        if ((img.getRGB(keys.tab(p).getX() + 4, keys.tab(p).getY() + 3) & 0xFFFFFF) == accent) accents += p == page ? 1 : 100;
                    }

                    Component sel = keys.tab(page);

                    for (int x = sel.getX(); x < sel.getX() + sel.getWidth(); x++)
                        for (int y = sel.getY(); y < sel.getY() + sel.getHeight(); y++)
                            if ((img.getRGB(x, y) & 0xF0F0F0) == 0xF0F0F0) whiteInk++;

                    return new int[] {chosen, bar.getHeight(), accents, img.getRGB(0, bar.getHeight() / 4) & 0xFFFFFF,
                        keys.getPage(), img.getRGB(keys.tab(2).getX() - 2, 3) & 0xFFFFFF, whiteInk};
                });

                assertEquals(out[0], 1, "not exactly one range is chosen and flat, with " + page + " clicked");
                assertTrue(out[1] < 55, "the bar is " + out[1] + " pixels tall, not under 55");
                assertEquals(out[2], 1, "not only range " + page + " is accent blue (1 for it, 100 for each other), with it clicked");
                assertTrue(out[6] > 10, "the chosen range's text is not white (" + out[6] + " white pixels)");
                assertEquals(out[4], page, "clicking range " + page + " did not switch the page");
                assertTrue(page == 1 || out[5] != 0xFFFFFF, "no divider between ranges 1 and 2 with " + page + " chosen");
                assertEquals(out[3], SegmentedControl.themeColor(java.awt.Color.GRAY, "Component.borderColor").getRGB() & 0xFFFFFF, "the bar's left edge is not the outline color");
            }

            Components.press(keys.tab(1));
            Components.settle();

            for (boolean pressed : new boolean[] {false, true})
            {
                int[] px = Components.onTheEventThread(() ->
                {
                    javax.swing.AbstractButton b = keys.tab(13);

                    if (pressed) b.getModel().setPressed(true);
                    else b.getModel().setRollover(true);

                    BufferedImage img = paintBar(b.getParent());
                    int rgb = img.getRGB(b.getX() + 4, b.getY() + 3) & 0xFFFFFF;
                    int edge = img.getRGB(b.getX() + 4, b.getY()) & 0xFFFFFF;

                    b.getModel().setPressed(false);
                    b.getModel().setRollover(false);

                    return new int[] {rgb, SegmentedControl.themeColor(java.awt.Color.WHITE, pressed ? "Button.pressedBackground" : "Button.hoverBackground").getRGB() & 0xFFFFFF, edge};
                });

                assertTrue(px[0] != 0xFFFFFF, "an unchosen range shows no " + (pressed ? "pressed" : "hover") + " fill");
                assertEquals(px[0], px[1], "an unchosen range's " + (pressed ? "pressed" : "hover") + " fill is not the Presets pills' one");
                assertEquals(px[2], SegmentedControl.themeColor(java.awt.Color.GRAY, "Component.borderColor").getRGB() & 0xFFFFFF, "a " + (pressed ? "pressed" : "hovered") + " range's top line is not the outline color (MT-1170)");
            }

            Components.press(keys.tab(13));
            Components.settle();

            int[] top = Components.onTheEventThread(() ->
            {
                javax.swing.AbstractButton b = keys.tab(13);

                b.getModel().setRollover(true);

                int edge = paintBar(b.getParent()).getRGB(b.getX() + 4, b.getY()) & 0xFFFFFF;

                b.getModel().setRollover(false);

                return new int[] {edge};
            });

            assertEquals(top[0], SegmentedControl.accent().getRGB() & 0xFFFFFF, "a line crosses the chosen range, hovered");

            return null;
        });
    }
}
