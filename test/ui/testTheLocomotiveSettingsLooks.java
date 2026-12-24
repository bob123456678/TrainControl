package ui;

import support.LanguageFit;
import support.MainWindow;
import support.Mouse;
import support.ProgramConstants;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.table.JTableHeader;
import javax.swing.text.View;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Components;
import support.SettingsClass;
import support.SettingsWindow;

/** What the Locomotive Settings window looks like: its tab icons, its label style, and the (i) marks. */
public class testTheLocomotiveSettingsLooks extends SettingsClass
{
    private static final String NAME = "LK train";
    private static final String LONG = "LK train with a long long name";

    /** As long as a name may be, in the widest letter. */
    private static final String WIDEST = "WWWWWWWWWWWWWWWWWWWWWWWWWWWWWW";
    private static final String[] LANGUAGES = LanguageFit.BUNDLED;

    @Override
    protected String[] made()
    {
        return new String[] { NAME, LONG, WIDEST };
    }

    private static JTabbedPane opened() throws Exception
    {
        fixture.layDcc(NAME, 3801, LocomotiveSettingsWindow.Tab.LOCOMOTIVE);

        return SettingsWindow.showing().tabsForTest();
    }

    private static String pixels(Icon icon)
    {
        BufferedImage img = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);

        icon.paintIcon(null, img.getGraphics(), 0, 0);

        StringBuilder out = new StringBuilder();

        for (int y = 0; y < img.getHeight(); y++)
        {
            for (int x = 0; x < img.getWidth(); x++) out.append(img.getRGB(x, y) >>> 24 == 0 ? '.' : '#');
        }

        return out.toString();
    }

    /**
     * Each of the five tabs carries its own drawn icon, beside the title it keeps.
     *
     * MUTATION: drop the icon from any `tabs.addTab` in `LocomotiveSettingsWindow.build`, or give two tabs the same
     * icon, and this fails.
     */
    @Test
    public void testEachTabCarriesItsOwnIcon() throws Exception
    {
        JTabbedPane tabs = opened();
        java.util.Set<String> seen = new HashSet<>();

        assertEquals(tabs.getTabCount(), 5);

        for (int i = 0; i < 5; i++)
        {
            final int tab = i;
            Icon icon = Components.onTheEventThread(() -> tabs.getIconAt(tab));

            assertNotNull(icon, "tab " + i + " has no icon");
            assertTrue(icon.getIconWidth() >= 20, "tab " + i + "'s icon is only " + icon.getIconWidth() + " wide");

            String drawn = pixels(icon);

            assertTrue(drawn.indexOf('#') >= 0, "tab " + i + "'s icon paints nothing");
            assertTrue(seen.add(drawn), "tab " + i + " has the icon of an earlier tab");
            assertTrue(!Components.onTheEventThread(() -> tabs.getTitleAt(tab)).isEmpty(), "tab " + i + " lost its title");
        }
    }

    private interface InALanguage
    {
        void run(String lang) throws Exception;
    }

    /** Makes the claim in each of these languages, and goes back to English. */
    private static void inEveryLanguage(String[] languages, InALanguage claim) throws Exception
    {
        try
        {
            for (String lang : languages)
            {
                I18n.setLocale(new Locale(lang));

                claim.run(lang);
            }
        }
        finally
        {
            I18n.setLocale(Locale.ENGLISH);
        }
    }

    /** The window's label of this text that is on screen. */
    private static JLabel labelShowing(String key)
    {
        String text = UiStyle.withoutColon(I18n.t(key));

        return Components.find(SettingsWindow.showing().getContentPane(), JLabel.class, l -> l.isShowing() && text.equals(l.getText()));
    }

    /** The window's label of this text, on any tab. */
    private static JLabel labelFor(String key)
    {
        String text = UiStyle.withoutColon(I18n.t(key));

        return Components.find(SettingsWindow.showing().getContentPane(), JLabel.class, l -> text.equals(l.getText()));
    }

    /**
     * The Autonomy tab's icon is the main window's sidebar Autonomy picture at the tab icon size: its silhouette agrees
     * with the sidebar's, scaled to the same height, on nine pixels in ten.
     *
     * MUTATION: have `TabIcons.autonomy` fill nothing, or draw the old signal, and this fails.
     */
    @Test
    public void testTheAutonomyTabShowsTheSidebarPicture() throws Exception
    {
        JTabbedPane tabs = opened();
        Icon tab = Components.onTheEventThread(() -> tabs.getIconAt(LocomotiveSettingsWindow.Tab.AUTONOMY.ordinal()));
        int w = tab.getIconWidth();
        int h = tab.getIconHeight();

        Icon picture = (Icon) ProgramConstants.get(TrainControlUI.class, "TAB_ICON_AUTONOMY");
        BufferedImage sidebar = new BufferedImage(picture.getIconWidth(), picture.getIconHeight(), BufferedImage.TYPE_INT_ARGB);

        picture.paintIcon(null, sidebar.getGraphics(), 0, 0);

        BufferedImage expected = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = expected.createGraphics();

        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(sidebar, 0, 0, w, h, null);
        g.dispose();

        BufferedImage drawn = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);

        tab.paintIcon(null, drawn.getGraphics(), 0, 0);

        int same = 0;

        for (int y = 0; y < h; y++)
        {
            for (int x = 0; x < w; x++)
            {
                if ((expected.getRGB(x, y) >>> 24 > 127) == (drawn.getRGB(x, y) >>> 24 > 127)) same++;
            }
        }

        assertTrue(same * 10 >= w * h * 9, "the tab's icon is not the sidebar's picture: " + same + " of " + (w * h)
            + " pixels agree");
    }

    /**
     * The undo arrow beside the preset buttons is a ring open at the upper left, with its head at 12 o'clock pointing
     * straight left: ring at 175 degrees and not at 158, the head's tip drawn left of 12 o'clock on the ring's line.
     *
     * MUTATION: begin the ring in `RowIcons.revert` at 150 degrees, or draw the old head at 11 o'clock, and this fails.
     */
    @Test
    public void testTheUndoArrowIsARingOpenAtTheUpperLeft() throws Exception
    {
        int size = 90;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);

        RowIcons.revert(size, Color.BLACK).paintIcon(null, img.getGraphics(), 0, 0);

        double c = size / 2.0;
        double r = size * 0.30;

        assertTrue(opaque(img, c, r, 175), "the ring does not run round to 175 degrees");
        assertTrue(!opaque(img, c, r, 158), "the ring runs on past 168 degrees: the gap is too small");
        assertTrue(opaque(img, c, r, 270), "the ring is missing at 6 o'clock");
        assertTrue(img.getRGB((int) (c - size * 0.15), (int) (c - r)) >>> 24 > 127, "no head left of 12 o'clock");
        assertTrue(img.getRGB((int) (c - size * 0.10), (int) (c - r - size * 0.13)) >>> 24 <= 127,
            "the head is not square to the ring: it fans out above its tip");
    }

    /**
     * The undo arrow's ring is round: below its center, where only the ring is drawn, it is its own mirror image left
     * to right and across the diagonal, within 48 of 255 in coverage, at the sizes the window draws it at 1x, 1.5x and
     * 2x.  Snapped to whole pixels it is out by 71 or more.
     *
     * MUTATION: drop the pure stroke hint from `RowIcons.revert`, and this fails.
     */
    @Test
    public void testTheUndoArrowsRingIsRound()
    {
        for (int size : new int[] {18, 27, 36})
        {
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);

            RowIcons.revert(size, Color.BLACK).paintIcon(null, img.getGraphics(), 0, 0);

            int half = (size + 1) / 2;
            int worst = 0;

            for (int y = half; y < size; y++)
            {
                for (int x = 0; x < size; x++)
                {
                    worst = Math.max(worst, Math.abs((img.getRGB(x, y) >>> 24) - (img.getRGB(size - 1 - x, y) >>> 24)));

                    if (x >= half) worst = Math.max(worst, Math.abs((img.getRGB(x, y) >>> 24) - (img.getRGB(y, x) >>> 24)));
                }
            }

            assertTrue(worst <= 48, "at " + size + " pixels the ring is not round: one side differs from its mirror by "
                + worst + " of 255");
        }
    }

    private static boolean opaque(BufferedImage img, double c, double r, double degrees)
    {
        double a = Math.toRadians(degrees);

        return img.getRGB((int) Math.round(c + r * Math.cos(a)), (int) Math.round(c - r * Math.sin(a))) >>> 24 > 127;
    }

    /**
     * The Functions tab's buttons carry no "Preset" or "Icons" label in front of them: the copy button starts at the
     * table's left edge, and only (i) marks share their row.
     *
     * MUTATION: put a label back in front of Copy Icons in `LocomotiveFunctionsTab`, and this fails.
     */
    @Test
    public void testTheFunctionsTabHasNoPresetOrIconsLabels() throws Exception
    {
        opened();

        Container pane = SettingsWindow.showing().getContentPane();
        JButton copy = SettingsWindow.part("functions.copyIcons", JButton.class);
        JTable table = SettingsWindow.part("functions.table", JTable.class);

        for (JLabel l : Components.all(copy.getParent(), JLabel.class, null))
        {
            assertTrue(l.getIcon() != null && l.getIcon() == InfoMark.icon(), "a label \"" + l.getText()
                + "\" stands in the button row");
        }

        int buttons = SettingsWindow.boundsOf(copy).x;
        int edge = SettingsWindow.boundsOf(table).x;

        assertTrue(Math.abs(buttons - edge) <= 1, "the buttons start at " + buttons + " and the table at " + edge);
    }

    /**
     * The Functions tab has one row of buttons, Copy Icons and its revert, on the left; and the table starts where the
     * Notes tab's labels do.
     *
     * MUTATION: put Reset All on a row of its own above Copy Icons in `LocomotiveFunctionsTab.buttons`, or take the
     * extra inset off `functionsTab` in `LocomotiveSettingsWindow.build`, and this fails.
     */
    @Test
    public void testTheFunctionsButtonsAreOneRowOnTheLeft() throws Exception
    {
        opened();
        SettingsWindow.selectTab(LocomotiveSettingsWindow.Tab.FUNCTIONS.ordinal());
        Components.settle();

        Container pane = SettingsWindow.showing().getContentPane();
        JButton copy = SettingsWindow.part("functions.copyIcons", JButton.class);
        JButton reset = SettingsWindow.part("functions.resetAll", JButton.class);
        JTable table = SettingsWindow.part("functions.table", JTable.class);

        Rectangle c = SettingsWindow.boundsOf(copy);
        Rectangle r = SettingsWindow.boundsOf(reset);
        Rectangle t = SettingsWindow.boundsOf(SwingUtilities.getAncestorOfClass(JScrollPane.class, table));

        assertTrue(Math.abs(c.getCenterY() - r.getCenterY()) <= 2, "the buttons are not in one row: " + c + " " + r);
        assertTrue(c.x + c.width <= r.x && r.x + r.width < t.getCenterX(), "Copy Icons and its revert are not one row on the left");

        SettingsWindow.selectTab(LocomotiveSettingsWindow.Tab.NOTES.ordinal());
        Components.settle();

        JLabel startYear = labelFor("loc.ui.labelStartYear");

        assertNotNull(startYear, "precondition: no Start Year label on Notes");

        int labels = SettingsWindow.boundsOf(startYear).x;

        assertEquals(t.x, labels, "the Functions table does not start where the Notes labels do");
    }

    /** The Multi-Unit tab's list of locomotives. */
    private static JScrollPane memberList()
    {
        return Components.find(SettingsWindow.showing().getContentPane(), JScrollPane.class,
            s -> s.isShowing() && s.getViewport().getView() instanceof JPanel);
    }

    /**
     * The Multi-Unit tab starts where the Notes tab does (filter row and list box on the Notes labels' left edge), and
     * each box-column heading starts where its check box's box is painted.
     *
     * MUTATION: put `MultiUnitPanel`'s `gbc.insets` or `scrollGbc.insets` back to 5 on the left, or drop the border
     * from its name or Reverse heading, and this fails.
     */
    @Test
    public void testTheMultiUnitTabAlignsWithTheOthers() throws Exception
    {
        fixture.layDcc(NAME, 3805, LocomotiveSettingsWindow.Tab.NOTES);
        Components.settle();

        Container pane = SettingsWindow.showing().getContentPane();
        JLabel startYear = labelFor("loc.ui.labelStartYear");
        int notes = SettingsWindow.boundsOf(startYear).x;

        SettingsWindow.selectTab(LocomotiveSettingsWindow.Tab.MULTI_UNIT.ordinal());
        Components.settle();

        JLabel filter = labelFor("loc.ui.filterList");
        JScrollPane list = memberList();
        JCheckBox box = Components.find(pane, JCheckBox.class, c -> c.isShowing() && !c.getText().isEmpty());
        JLabel name = labelShowing("loc.ui.labelLocomotiveName");
        JLabel reverse = labelShowing("loc.ui.labelReverse");
        JCheckBox reverseBox = Components.find(pane, JCheckBox.class, c -> c.isShowing() && c.getText().isEmpty());

        assertNotNull(box, "precondition: no member row on the Multi-Unit tab");
        assertNotNull(reverseBox, "precondition: no Reverse box on the Multi-Unit tab");

        int filterX = SettingsWindow.boundsOf(filter).x;
        int listX = SettingsWindow.boundsOf(list).x;
        int headingX = SettingsWindow.boundsOf(name).x + name.getInsets().left;
        int boxX = SettingsWindow.boundsOf(box).x + box.getInsets().left;
        int reverseX = SettingsWindow.boundsOf(reverse).x + reverse.getInsets().left;
        int reverseBoxX = SettingsWindow.boundsOf(reverseBox).x + reverseBox.getInsets().left;

        assertEquals(filterX, notes, "the filter row does not start where the Notes labels do");
        assertEquals(listX, notes, "the list does not start where the Notes labels do");
        assertEquals(headingX, boxX, "the Locomotive Name heading does not start where the check boxes are drawn");
        assertEquals(reverseX, reverseBoxX, "the Reverse heading does not start where its check boxes are drawn");
    }

    /**
     * Dragged as narrow as the window lets it go, the Functions tab's buttons and the Preset heading's (i) stay inside
     * the window, in each language.
     *
     * MUTATION: drop `keepTheRowsWhole` from `LocomotiveSettingsWindow.fit`, and this fails.
     */
    @Test
    public void testTheFunctionsRowNeverOverlapsAtTheNarrowestWindow() throws Exception
    {
        inEveryLanguage(new String[] {"en", "de", "pl", "fr", "es"}, lang ->
        {
            opened();
            SettingsWindow.selectTab(LocomotiveSettingsWindow.Tab.FUNCTIONS.ordinal());
            Components.settle();

            LocomotiveSettingsWindow window = SettingsWindow.showing();

            dragTo(window, 400, window.getHeight());

            Container pane = window.getContentPane();
            Rectangle copy = SettingsWindow.boundsOf(SettingsWindow.part("functions.copyGroup", JPanel.class));
            Rectangle mark = SettingsWindow.boundsOf(Components.find(
                SettingsWindow.part("functions.table", JTable.class).getTableHeader(), JLabel.class, null));

            assertTrue(copy.x + copy.width <= pane.getWidth(), lang + ": at " + pane.getWidth() + " wide the copy buttons end at "
                + (copy.x + copy.width));
            assertTrue(mark.x + mark.width <= pane.getWidth(), lang + ": the Preset heading's (i) runs past the window");
        });
    }

    /**
     * As it opens, and dragged as narrow as it lets itself go, the window keeps its five tabs on one row in every
     * language: each tab sits on the first one's y.
     *
     * MUTATION: leave the tab strip out of `LocomotiveSettingsWindow.keepTheRowsWhole`, and this fails.
     */
    @Test
    public void testTheTabsStayOnOneRowAtTheNarrowestWindow() throws Exception
    {
        inEveryLanguage(LANGUAGES, lang ->
        {
            JTabbedPane tabs = opened();
            LocomotiveSettingsWindow window = SettingsWindow.showing();

            for (boolean narrowed : new boolean[] {false, true})
            {
                if (narrowed) dragTo(window, 300, window.getHeight());

                List<Integer> rows = Components.onTheEventThread(() ->
                {
                    List<Integer> y = new ArrayList<>();

                    for (int i = 0; i < tabs.getTabCount(); i++) y.add(tabs.getBoundsAt(i).y);

                    return y;
                });

                assertEquals(new HashSet<>(rows).size(), 1, lang + (narrowed ? ": at the narrowest, " : ": as it opens, ")
                    + window.getWidth() + " wide, the tabs are on more than one row: " + rows);
            }
        });
    }

    /**
     * Dragged as short as it lets itself go, the window keeps its tab strip, Save and Cancel whole, and gives the tabs
     * just the height the tallest one's layout needs, so Basic Settings' first heading is whole, in every language.
     *
     * MUTATION: set no least height in `LocomotiveSettingsWindow.keepTheRowsWhole`, or take it from the tabs' preferred
     * height, and this fails.
     */
    @Test
    public void testTheTabsAndSaveStayWholeAtTheShortestWindow() throws Exception
    {
        inEveryLanguage(LANGUAGES, lang ->
        {
            JTabbedPane tabs = opened();
            LocomotiveSettingsWindow window = SettingsWindow.showing();

            for (int t = 0; t < tabs.getTabCount(); t++)
            {
                SettingsWindow.selectTab(t);
                shortest(window);

                String at = lang + ", tab " + t + ", " + Components.onTheEventThread(window::getHeight) + " tall: ";

                Components.run(() ->
                {
                    int tallest = 0;

                    for (int i = 0; i < tabs.getTabCount(); i++)
                    {
                        assertTrue(shown(tabs, tabs.getBoundsAt(i)), at + "tab " + i + " is cut off");

                        tallest = Math.max(tallest, tabs.getComponentAt(i).getMinimumSize().height);
                    }

                    assertEquals(tabs.getSelectedComponent().getHeight(), tallest,
                        at + "the tab's height is not the tallest tab's least");
                });
                assertWholeAtTheShortest(window, at, tabs.getSelectedIndex() == 0);
            }
        });
    }

    /**
     * Add Locomotive, as short as it goes, keeps Add, Cancel and its first heading whole; the shared-address strip adds
     * its height to that least, and gives it back when it closes.
     *
     * MUTATION: drop `keepTheRowsWhole` from `LocomotiveSettingsWindow.showShared`, or grow from the height after it, and
     * this fails.
     */
    @Test
    public void testAddStaysWholeAtTheShortestWindowUnderTheSharedStrip() throws Exception
    {
        fixture.forget(LONG);
        fixture.model.newDCCLocomotive(LONG, 3931);

        LocomotiveSettingsWindow window = openAdd();

        shortest(window);

        int least = Components.onTheEventThread(window::getHeight);

        assertWholeAtTheShortest(window, "Add, " + least + " tall: ", true);

        SettingsWindow.type("settings.address", "3931");
        Components.settle();
        Mouse.click(SettingsWindow.part("settings.sameAddress", JLabel.class));
        Components.settle();

        JPanel strip = SettingsWindow.part("settings.sharedStrip", JPanel.class);
        int up = Components.onTheEventThread(window::getHeight);

        assertEquals(up, least + Components.onTheEventThread(strip::getHeight), "opening the strip took Add to " + up);

        shortest(window);

        assertEquals((int) Components.onTheEventThread(window::getHeight), up, "the strip's least is not " + up);
        assertWholeAtTheShortest(window, "Add under the strip, " + up + " tall: ", true);

        Components.press(SettingsWindow.part("settings.sharedClose", JButton.class));
        Components.settle();

        assertEquals((int) Components.onTheEventThread(window::getHeight), least, "closing the strip kept its height");
    }

    /** Save and Cancel are whole, and so is Basic Settings' first heading when it is showing. */
    private static void assertWholeAtTheShortest(LocomotiveSettingsWindow window, String at, boolean basic)
    {
        Components.run(() ->
        {
            for (JButton b : new JButton[] { SettingsWindow.save(), SettingsWindow.cancel() })
            {
                assertTrue(shown(b, new Rectangle(b.getSize())), at + b.getText() + " is cut off");
            }

            String text = I18n.t("loc.ui.settingsNameAndAddress");
            JLabel heading = Components.find(window, JLabel.class, l -> l.isShowing() && text.equals(l.getText()));

            assertTrue(!basic || heading != null && shown(heading, new Rectangle(heading.getSize())),
                at + "the " + text + " heading is cut off");
        });
    }

    /** Drags the window to a size, or as near it as the least size it has set lets it go. */
    private static void dragTo(LocomotiveSettingsWindow window, int width, int height)
    {
        Components.run(() ->
        {
            Dimension least = window.isMinimumSizeSet() ? window.getMinimumSize() : new Dimension();

            window.setSize(Math.max(width, least.width), Math.max(height, least.height));
            window.validate();
        });
        Components.settle();
    }

    /** Drags the window as short as it lets itself go. */
    private static void shortest(LocomotiveSettingsWindow window)
    {
        dragTo(window, window.getWidth(), 1);
    }

    /** Whether an area of a part lies whole inside the part and each of its parents up to its window. */
    private static boolean shown(Component part, Rectangle area)
    {
        Rectangle r = new Rectangle(area);

        for (Component at = part; at != null; at = at.getParent())
        {
            if (r.x < 0 || r.y < 0 || r.x + r.width > at.getWidth() || r.y + r.height > at.getHeight()) return false;

            r.translate(at.getX(), at.getY());

            if (at instanceof java.awt.Window) break;
        }

        return true;
    }

    /**
     * Opens the window on a tab, or as Add Locomotive for a null tab, and drags it as narrow as it lets itself go.
     */
    private static LocomotiveSettingsWindow narrowest(LocomotiveSettingsWindow.Tab tab) throws Exception
    {
        if (tab != null) fixture.layDcc(NAME, 3806, tab);

        return narrowed(tab == null ? openAdd() : SettingsWindow.showing());
    }

    /** Drags the window as narrow as it lets itself go. */
    private static LocomotiveSettingsWindow narrowed(LocomotiveSettingsWindow window)
    {
        dragTo(window, 200, window.getHeight());

        return window;
    }

    /** Opens Add Locomotive, in the window already open if there is one, and gives it once it is on screen. */
    private static LocomotiveSettingsWindow openAdd() throws Exception
    {
        assertTrue(Components.onTheEventThread(ui::openAddLocomotive), "Add did not open");

        return SettingsWindow.awaited();
    }

    /** Whether a label or a button shows its whole text: no narrower than its text, icon and border need. */
    private static boolean whole(JComponent c)
    {
        javax.swing.plaf.ComponentUI look = c instanceof JLabel ? ((JLabel) c).getUI() : ((AbstractButton) c).getUI();

        return look.getPreferredSize(c).width <= c.getWidth();
    }

    /**
     * At the narrowest window, in every language, the Multi-Unit list's Reverse column shows whole: its heading's text
     * uncut, and the heading and every Reverse box end inside the list's view, left of its scroll bar.
     *
     * MUTATION: leave the Multi-Unit list out of `least` in `LocomotiveSettingsWindow.fit`, and this fails.
     */
    @Test
    public void testTheReverseColumnIsWholeAtTheNarrowestWindow() throws Exception
    {
        inEveryLanguage(LANGUAGES, lang ->
        {
            Container pane = narrowest(LocomotiveSettingsWindow.Tab.MULTI_UNIT).getContentPane();
            JScrollPane list = memberList();
            Component view = list.getViewport().getView();
            JLabel heading = labelShowing("loc.ui.labelReverse");
            List<Component> ends = new ArrayList<>(Components.all(view, JCheckBox.class,
                c -> c.isShowing() && c.getText().isEmpty()));

            assertTrue(!ends.isEmpty() && Components.onTheEventThread(list.getVerticalScrollBar()::isShowing),
                "precondition: no Reverse box, or no scroll bar, on the Multi-Unit tab");
            assertTrue(Components.onTheEventThread(() -> whole(heading)), lang + ": the Reverse heading is cut short");

            ends.add(heading);

            for (Component c : ends)
            {
                int right = Components.onTheEventThread(() -> SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), view).x + c.getWidth());
                int visible = Components.onTheEventThread(() -> list.getViewport().getViewRect().x + list.getViewport().getWidth());

                assertTrue(right <= visible, lang + ": at " + pane.getWidth() + " wide the Reverse column ends at " + right
                    + ", under the scroll bar from " + visible);
            }
        });
    }

    /**
     * At the narrowest window, in every language, the Behavior column dragged as wide as it goes stops the Preset column
     * at its least width and leaves the Test heading's text uncut, every column inside the list (MT-1147).
     *
     * MUTATION: drop the Test column's `setMinWidth` in `LocomotiveFunctionsTab`, and this fails.
     */
    @Test
    public void testTheTestHeadingIsWholeAtTheNarrowestPresetColumn() throws Exception
    {
        inEveryLanguage(LANGUAGES, lang ->
        {
            narrowest(LocomotiveSettingsWindow.Tab.FUNCTIONS);

            JTable table = SettingsWindow.part("functions.table", JTable.class);
            JTableHeader header = Components.onTheEventThread(table::getTableHeader);

            // The Behavior|Preset edge dragged to the heading's right end, through the heading's own mouse handling; the
            // table lays its columns out before the release, as between a real drag's moves
            Rectangle behavior = Components.onTheEventThread(() -> header.getHeaderRect(2));

            for (int[] e : new int[][] {{MouseEvent.MOUSE_PRESSED, behavior.x + behavior.width - 1},
                {MouseEvent.MOUSE_DRAGGED, header.getWidth()}, {MouseEvent.MOUSE_RELEASED, header.getWidth()}})
            {
                Components.run(() ->
                {
                    header.dispatchEvent(new MouseEvent(header, e[0], System.currentTimeMillis(),
                        e[0] == MouseEvent.MOUSE_RELEASED ? 0 : java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                        e[1], behavior.height / 2, 1, false, MouseEvent.BUTTON1));
                });
                Components.settle();
            }

            // Preset's width and least width, Test's width and its heading's need, all columns' width, the list's
            int[] w = Components.onTheEventThread(() ->
            {
                javax.swing.table.TableColumnModel columns = table.getColumnModel();

                return new int[] {columns.getColumn(3).getWidth(), columns.getColumn(3).getMinWidth(), columns.getColumn(4).getWidth(),
                    header.getDefaultRenderer().getTableCellRendererComponent(table, columns.getColumn(4).getHeaderValue(), false,
                    false, -1, 4).getPreferredSize().width, columns.getTotalColumnWidth(), table.getParent().getWidth()};
            });

            assertEquals(w[0], w[1], lang + ": precondition: the drag did not take the Preset column to its least width");
            assertTrue(w[3] <= w[2], lang + ": the Test heading needs " + w[3] + " pixels and has " + w[2]);
            assertTrue(w[4] <= w[5], lang + ": the columns take " + w[4] + " pixels of the list's " + w[5]);
        });
    }

    /**
     * At the narrowest window, in every language, no label on Basic Settings is cut short, nor on Add Locomotive, and the
     * footer's buttons and (i) are whole and inside the window.
     *
     * MUTATION: leave Basic Settings, or the footer, out of `least` in `LocomotiveSettingsWindow.fit`, and this fails.
     */
    @Test
    public void testNoBasicSettingsLabelIsCutShortAtTheNarrowestWindow() throws Exception
    {
        inEveryLanguage(LANGUAGES, lang ->
        {
            for (LocomotiveSettingsWindow.Tab tab : new LocomotiveSettingsWindow.Tab[] {LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null})
            {
                LocomotiveSettingsWindow window = narrowest(tab);
                List<String> cut = Components.onTheEventThread(() -> Components.all(window.getContentPane(), JLabel.class,
                    l -> l.isShowing() && l.getText() != null && !l.getText().isEmpty() && !whole(l)).stream()
                    .map(l -> "'" + l.getText() + "' " + l.getWidth() + " wide").collect(java.util.stream.Collectors.toList()));

                assertTrue(cut.isEmpty(), lang + (tab == null ? ": Add Locomotive" : ": Basic Settings") + " at "
                    + window.getWidth() + " wide cuts " + cut);

                JButton save = SettingsWindow.save();

                for (JComponent c : new JComponent[] {save, SettingsWindow.cancel(),
                    Components.find(save.getParent(), JLabel.class, l -> l.getIcon() == InfoMark.icon())})
                {
                    Rectangle r = SettingsWindow.boundsOf(c);

                    assertTrue(Components.onTheEventThread(() -> whole(c)) && r.x >= 0 && r.x + r.width <= window.getContentPane().getWidth(),
                        lang + (tab == null ? ": Add Locomotive" : ": Basic Settings") + " at " + window.getWidth() + " wide shows "
                        + c.getClass().getSimpleName() + " '" + (c instanceof JLabel ? "(i)" : ((AbstractButton) c).getText()) + "' at " + r + ", cut or outside");
                }
            }
        });
    }

    /**
     * At the narrowest window, in every language, the lock strip shows its whole sentence, for a moving train with a
     * thirty-letter name and while autonomy runs, in a window just opened: it wraps rather than ending in "...", and is
     * as tall as its lines.
     *
     * MUTATION: drop the strip's own `getPreferredSize` in `LocomotiveSettingsWindow`, and this fails.
     */
    @Test
    public void testTheLockStripIsWholeAtTheNarrowestWindow() throws Exception
    {
        inEveryLanguage(LANGUAGES, lang ->
        {
            for (boolean moving : new boolean[] {true, false})
            {
                // A window of its own each time: the strip first comes up with no width
                SettingsWindow.closeIfOpen();

                MarklinLocomotive train = fixture.layDcc(LONG, 3807, LocomotiveSettingsWindow.Tab.LOCOMOTIVE);

                LocomotiveSettingsWindow window = narrowed(SettingsWindow.showing());

                JLabel strip = SettingsWindow.part("settings.strip", JLabel.class);

                try
                {
                    if (moving)
                    {
                        MainWindow.power(ui, fixture.model, true);
                        train.setSpeed(40);
                    }
                    else
                    {
                        fixture.model.getAutoLayout().setStagingInProgress(true);
                    }

                    assertTrue(Components.waitFor(() -> Components.onTheEventThread(strip::isShowing), 8000),
                        "precondition: no strip came up");

                    Components.settle();
                    Components.settle();

                    assertTrue(Components.onTheEventThread(() -> wholeSentence(strip)), lang + ": at " + window.getWidth()
                        + " wide, the strip cuts '" + Components.onTheEventThread(strip::getText) + "' to "
                        + Components.onTheEventThread(strip::getSize));
                }
                finally
                {
                    train.setSpeed(0);
                    MainWindow.power(ui, fixture.model, false);
                    fixture.model.getAutoLayout().setStagingInProgress(false);
                }
            }
        });
    }

    /** Whether a label's text, plain or wrapped as HTML, fits the room it shows: its own, cut to its parents'. */
    private static boolean wholeSentence(JLabel label)
    {
        java.awt.Insets in = label.getInsets();
        Rectangle shown = label.getVisibleRect();

        int width = shown.width - in.left - in.right;

        View html = BasicHTML.createHTMLView(label, "<html>"
            + label.getText().replace("&", "&amp;").replace("<", "&lt;") + "</html>");

        html.setSize(width, 0);

        return html.getMinimumSpan(View.X_AXIS) <= width && (label.getClientProperty(
            BasicHTML.propertyKey) == null ? label.getFontMetrics(label.getFont()).stringWidth(
            label.getText()) <= width : html.getPreferredSpan(View.Y_AXIS) <= shown.height - in.top - in.bottom);
    }

    /**
     * The lock strip never widens the window: opened while its train moves, its strip up from the start, the window is
     * as wide as it opens at rest, in every language, for a name as long as names go in its widest letter.
     *
     * MUTATION: drop the strip's own `getPreferredSize` in `LocomotiveSettingsWindow`, and the window opens as wide as
     * the sentence and this fails.
     */
    @Test
    public void testTheLockStripNeverWidensTheWindow() throws Exception
    {
        inEveryLanguage(LANGUAGES, lang ->
        {
            MarklinLocomotive train = fixture.layDcc(WIDEST, 3808, LocomotiveSettingsWindow.Tab.LOCOMOTIVE);

            int atRest = Components.onTheEventThread(SettingsWindow.showing()::getWidth);

            SettingsWindow.closeIfOpen();

            try
            {
                MainWindow.power(ui, fixture.model, true);
                train.setSpeed(40);
                fixture.show(train, LocomotiveSettingsWindow.Tab.LOCOMOTIVE);

                LocomotiveSettingsWindow locked = SettingsWindow.showing();
                JLabel strip = SettingsWindow.part("settings.strip", JLabel.class);

                assertTrue(Components.onTheEventThread(strip::isVisible), lang + ": precondition: no strip at opening");
                assertEquals((int) Components.onTheEventThread(locked::getWidth), atRest, lang + ": the strip '"
                    + Components.onTheEventThread(strip::getText) + "' widened the window");
            }
            finally
            {
                train.setSpeed(0);
                MainWindow.power(ui, fixture.model, false);
            }
        });
    }

    /**
     * The window's watch says the lock strip's sentence again every second: the strip keeps the HTML it drew for that
     * sentence, and draws it again only for a new one.
     *
     * MUTATION: drop the early return for an unchanged sentence from the strip's `setText` in `LocomotiveSettingsWindow`,
     * and this fails.
     */
    @Test
    public void testTheWatchDrawsTheStripAgainOnlyForANewSentence() throws Exception
    {
        fixture.layDcc(LONG, 3807, LocomotiveSettingsWindow.Tab.LOCOMOTIVE);

        JLabel strip = SettingsWindow.part("settings.strip", JLabel.class);

        try
        {
            fixture.model.getAutoLayout().setStagingInProgress(true);
            SettingsWindow.lookNow();

            Object drawn = Components.onTheEventThread(() -> strip.getClientProperty(BasicHTML.propertyKey));

            assertNotNull(drawn, "precondition: the strip is not drawn as HTML");

            SettingsWindow.lookNow();

            org.testng.Assert.assertSame(Components.onTheEventThread(() -> strip.getClientProperty(
                BasicHTML.propertyKey)), drawn, "the watch drew the same sentence again");
        }
        finally
        {
            fixture.model.getAutoLayout().setStagingInProgress(false);
        }
    }

    /**
     * Add Locomotive opened in a window that was showing a locomotive opens as wide as Add opened on its own, not held at
     * the locomotive's least width.
     *
     * MUTATION: drop `setMinimumSize(null)` from `LocomotiveSettingsWindow.fit`, and this fails.
     */
    @Test
    public void testAddOpensAtItsOwnWidthInAWindowThatShowedALocomotive() throws Exception
    {
        SettingsWindow.closeIfOpen();
        fixture.quiet();

        int own = Components.onTheEventThread(openAdd()::getWidth);

        opened();

        assertEquals((int) Components.onTheEventThread(openAdd()::getWidth), own,
            "Add opened in the locomotive's window is not as wide as Add on its own");
    }

    /**
     * The open window's once-a-second watch leaves the tab strip alone: over two of its ticks the strip is not resized.
     *
     * MUTATION: measure the tab strip in `LocomotiveSettingsWindow.keepTheRowsWhole`, which the watch calls, instead of
     * in `fit`, and this fails.
     */
    @Test
    public void testTheWatchDoesNotResizeTheTabStrip() throws Exception
    {
        JTabbedPane tabs = opened();

        Components.settle();

        AtomicInteger resized = new AtomicInteger();
        java.awt.event.ComponentListener count = new java.awt.event.ComponentAdapter()
        {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e)
            {
                resized.incrementAndGet();
            }
        };

        Components.run(() -> tabs.addComponentListener(count));

        try
        {
            // The watch ticks every second, so 2.5 s holds two ticks
            assertTrue(!Components.waitFor(() -> resized.get() > 0, 2500), "the watch resized the tab strip "
                + resized.get() + " times");
        }
        finally
        {
            Components.run(() -> tabs.removeComponentListener(count));
        }
    }

    /**
     * Blue is for section headings: exactly "Name and Address", "Customize Behavior" and "Locomotive Icon" on the first
     * tab, "Metadata" and "Notes" on the Notes tab, and the Autonomy tab's two are dark blue, and every item label there
     * and on the other tabs, and the Functions table's column headings, are black, all Semibold 13.
     *
     * MUTATION: make `LocomotiveSettingsWindow.label` build a blue `UiStyle.heading`, or `UiStyle.style` blue, or the
     * Functions table header's foreground blue, or drop `styleHeading(notesCaption)` from
     * `LocomotiveNotesPanel.styleCaptions`, and this fails.
     */
    @Test
    public void testOnlyTheSectionHeadingsAreBlue() throws Exception
    {
        opened();

        String[] blue = { "loc.ui.settingsNameAndAddress", "loc.ui.settingsCustomizeBehavior",
            "loc.ui.settingsLocomotiveIcon", "loc.ui.settingsMetadata", "loc.ui.labelNotes", "loc.ui.settingsAutonomyHeading",
            "loc.ui.settingsAutonomyFunctionsHeading" };
        String[] black = { "ui.name", "loc.ui.decoderType", "layout.ui.address", "loc.ui.settingsPresetSpeed",
            "loc.ui.labelStartYear",
            "loc.ui.labelEndYear", "loc.ui.labelRailwayName", "loc.ui.filterList",
            "autolayout.ui.trainLength", "autolayout.ui.reversible", "autosetup.ui.trainActive",
            "autolayout.ui.departureFunction", "autolayout.ui.arrivalFunction" };

        for (String key : blue)
        {
            JLabel l = labelFor(key);

            assertNotNull(l, "no label for " + key);
            assertEquals(l.getForeground(), UiStyle.BLUE, key + " is not blue");
            assertEquals(l.getFont(), UiStyle.LABEL_FONT, key + " is not Semibold 13");
        }

        for (String key : black)
        {
            JLabel l = labelFor(key);

            assertNotNull(l, "no label for " + key);
            assertEquals(l.getForeground(), UiStyle.TEXT, key + " is not black");
            assertEquals(l.getFont(), UiStyle.LABEL_FONT, key + " is not Semibold 13");
        }

        JTableHeader header = SettingsWindow.part("functions.table", JTable.class).getTableHeader();

        assertEquals(header.getForeground(), UiStyle.TEXT, "the column headings are not black");
        assertEquals(header.getFont(), UiStyle.LABEL_FONT, "the column headings are not Semibold 13");

        List<JLabel> blues = Components.all(SettingsWindow.showing().getContentPane(), JLabel.class,
            l -> UiStyle.BLUE.equals(l.getForeground()));

        assertEquals(blues.size(), blue.length, "the blue labels are not just the seven headings");
    }

    /**
     * The Notes tab opens with a Metadata heading in the heading style, above Start Year and starting where it does.
     *
     * MUTATION: drop the Metadata caption from `LocomotiveNotesPanel`, or move it below Start Year, and this fails.
     */
    @Test
    public void testTheMetadataHeadingSitsAboveStartYear() throws Exception
    {
        opened();
        SettingsWindow.selectTab(LocomotiveSettingsWindow.Tab.NOTES.ordinal());
        Components.settle();

        JLabel heading = labelFor("loc.ui.settingsMetadata");
        JLabel start = labelFor("loc.ui.labelStartYear");

        assertNotNull(heading, "no Metadata heading on the Notes tab");
        assertNotNull(start, "precondition: no Start Year label on Notes");
        assertEquals(heading.getForeground(), UiStyle.BLUE, "the Metadata heading is not blue");
        assertEquals(heading.getFont(), UiStyle.LABEL_FONT, "the Metadata heading is not Semibold 13");

        Rectangle h = SettingsWindow.boundsOf(heading);
        Rectangle s = SettingsWindow.boundsOf(start);

        assertTrue(h.y + h.height <= s.y, "the Metadata heading at " + h + " is not above Start Year at " + s);
        assertEquals(h.x, s.x, "the Metadata heading does not start where Start Year does");
    }

    /** Where a named part of the window is, in the window's own coordinates. */
    private static Rectangle at(String name, Class<? extends Component> type)
    {
        return SettingsWindow.boundsOf(SettingsWindow.part(name, type));
    }

    /** Where the first tab's divider is. */
    private static Rectangle divider()
    {
        return SettingsWindow.boundsOf(Components.find(SettingsWindow.showing().getContentPane(), javax.swing.JSeparator.class, null));
    }

    /**
     * The divider on the first tab sits midway between the Address row above it and the Customize Behavior heading
     * below it, within 2 pixels.
     *
     * MUTATION: give the divider's row in `LocomotiveSettingsWindow.LocomotiveTab` a bottom inset of 20, and this fails.
     */
    @Test
    public void testTheDividerIsMidwayBetweenTheAddressRowAndTheNextHeading() throws Exception
    {
        opened();

        Rectangle can = at("settings.address", JTextField.class);
        Rectangle heading = SettingsWindow.boundsOf(labelFor("loc.ui.settingsCustomizeBehavior"));
        Rectangle line = divider();

        int above = line.y - (can.y + can.height);
        int below = heading.y - (line.y + line.height);

        assertTrue(Math.abs(above - below) <= 2, "the divider is " + above + " px under Address and " + below
            + " px above Customize Behavior");
    }

    /**
     * The Preset Speed label, its spinner, the % sign and the (i) share one vertical center, and the spinner is as tall
     * as the fields above.
     *
     * MUTATION: add 10 to the spinner's preferred height in `LocomotiveSettingsWindow.LocomotiveTab`, or set the % label's
     * alignment so it sits on the top of the row, and this fails.
     */
    @Test
    public void testThePresetSpeedRowIsCenteredAndAsTallAsTheFields() throws Exception
    {
        opened();

        JLabel label = labelFor("loc.ui.settingsPresetSpeed");
        JSpinner speed = SettingsWindow.part("settings.speed", JSpinner.class);
        Container row = speed.getParent();
        JLabel percent = Components.find(row, JLabel.class, l -> "%".equals(l.getText()));
        JLabel info = Components.find(row, JLabel.class, l -> l != percent && l.getIcon() != null || l != percent && l.getText() != null && l.getText().length() > 1);

        assertNotNull(percent, "no % sign");
        assertNotNull(info, "no (i) mark");

        int center = SettingsWindow.boundsOf(speed).y + SettingsWindow.boundsOf(speed).height / 2;

        for (Component c : new Component[] { label, percent, info })
        {
            Rectangle r = SettingsWindow.boundsOf(c);

            assertTrue(Math.abs(r.y + r.height / 2 - center) <= 1, c + " is not on the spinner's center line");
        }

        int field = at("settings.name", JTextField.class).height;

        assertEquals(SettingsWindow.boundsOf(speed).height, field, "the spinner is not as tall as the fields");
    }

    /**
     * The first tab keeps its fields at the left edge and its picture, at least 260 by 130 and wider than tall, at the
     * right, level with Name and ending where Cancel ends, under a blue "Locomotive Icon" heading that starts at the
     * picture's left edge; "Name and Address" heads the fields and "Customize Behavior" heads Preset Speed, each at the
     * left edge of the labels under it; the trash can is at the tab's lower left, under the divider and Customize Behavior,
     * level with the bottom of the tab.
     *
     * MUTATION: put the picture back in the first column of `LocomotiveSettingsWindow.LocomotiveTab`, or the trash can
     * back under Address, or drop the label, and this fails.
     */
    @Test
    public void testThePictureIsAtTheRightAndTheFieldsAndTheTrashCanAtTheLeft() throws Exception
    {
        opened();

        JLabel picture = SettingsWindow.part("settings.picture", JLabel.class);
        JButton trash = SettingsWindow.part("settings.trash", JButton.class);
        Rectangle box = SettingsWindow.boundsOf(picture);
        Rectangle can = SettingsWindow.boundsOf(trash);
        Rectangle name = at("settings.name", JTextField.class);
        Rectangle address = at("settings.address", JTextField.class);
        Rectangle nameLabel = SettingsWindow.boundsOf(labelFor("ui.name"));
        Rectangle cancel = SettingsWindow.boundsOf(SettingsWindow.cancel());
        Rectangle line = divider();
        JLabel caption = labelFor("loc.ui.settingsLocomotiveIcon");

        assertTrue(box.width >= 260 && box.height >= 130, "the picture box is only " + box.width + " by " + box.height);
        assertTrue(box.width > box.height, "the picture box is not wide like a locomotive picture");
        assertTrue(Math.abs(box.x + box.width - (cancel.x + cancel.width)) <= 1, "the picture ends at " + (box.x + box.width)
            + ", Cancel at " + (cancel.x + cancel.width));
        assertTrue(name.x + name.width < box.x, "the fields are not left of the picture");
        assertTrue(nameLabel.x <= 20, "the labels start " + nameLabel.x + " px in");
        assertTrue(Math.abs(Math.min(name.y, box.y) - box.y) <= 12 && name.y - box.y <= 12,
            "Name (y " + name.y + ") is not level with the picture (y " + box.y + ")");

        assertNotNull(caption, "no Locomotive Icon label");
        assertEquals(caption.getForeground(), UiStyle.BLUE, "the Locomotive Icon label is not blue");
        assertTrue(SettingsWindow.boundsOf(caption).y + SettingsWindow.boundsOf(caption).height <= box.y, "the label is not above the picture");
        assertTrue(Math.abs(SettingsWindow.boundsOf(caption).x - box.x) <= 1, "the label starts at " + SettingsWindow.boundsOf(caption).x + ", the picture at "
            + box.x);

        Rectangle nameHeading = SettingsWindow.boundsOf(labelFor("loc.ui.settingsNameAndAddress"));
        Rectangle behaviorHeading = SettingsWindow.boundsOf(labelFor("loc.ui.settingsCustomizeBehavior"));
        Rectangle presetLabel = SettingsWindow.boundsOf(labelFor("loc.ui.settingsPresetSpeed"));

        assertTrue(nameHeading.y + nameHeading.height <= name.y, "Name and Address is not above the fields");
        assertEquals(nameHeading.x, nameLabel.x, "Name and Address is not at the labels' left edge");
        assertEquals(behaviorHeading.x, presetLabel.x, "Customize Behavior is not at its label's left edge");
        assertTrue(behaviorHeading.y + behaviorHeading.height <= presetLabel.y, "Customize Behavior is not above Preset Speed");

        Rectangle tab = SettingsWindow.boundsOf(trash.getParent());
        int content = tab.y + tab.height - Components.onTheEventThread(() -> trash.getParent().getInsets().bottom);

        assertTrue(address.y + address.height <= line.y && line.y + line.height <= behaviorHeading.y
            && behaviorHeading.y + behaviorHeading.height <= can.y,
            "Address, the divider, Customize Behavior and the trash can are not in that order");
        assertTrue(Math.abs(can.x - nameLabel.x) <= 8, "the trash can (x " + can.x + ") is not at the fields' left edge (x "
            + nameLabel.x + ")");
        assertTrue(content - (can.y + can.height) <= 8, "the trash can ends " + (content - can.y - can.height)
            + " px above the tab's content area");
        assertTrue(can.y + can.height <= cancel.y, "the trash can is not above the Save and Cancel row");
    }

    /**
     * With no picture the box shows the application's stand-in locomotive at the box's width, not stretched.
     *
     * MUTATION: show a blank 10 by 10 image instead of `LocomotivePlaceholder.image` for a locomotive without a picture in
     * `LocomotiveSettingsWindow.LocomotiveTab.refreshPicture`, and this fails.
     */
    @Test
    public void testNoPictureShowsTheStandInLocomotive() throws Exception
    {
        opened();

        JLabel picture = SettingsWindow.part("settings.picture", JLabel.class);
        Icon shown = Components.onTheEventThread(picture::getIcon);

        assertNotNull(shown, "the empty picture box shows nothing");

        int box = Components.onTheEventThread(picture::getWidth);

        assertTrue(shown.getIconWidth() <= box - 2 && shown.getIconHeight() <= picture.getHeight() - 2, "the stand-in does not fit the box");
        assertEquals(pixels(shown), pixels(new ImageIcon(
            org.traincontrol.gui.locomotive.LocomotivePlaceholder.image(shown.getIconWidth()))),
            "the box does not show the application's stand-in locomotive");
    }

    /**
     * The revert icons beside Preset and Icons are dim (Preset's hidden) when there is nothing to put back, lit when
     * there is a preset or a customization, and the Preset one clears the preset on a click and hides again.
     *
     * MUTATION: leave `refreshReverts` out of `changed`, or show the Preset arrow always, and this fails.
     */
    @Test
    public void testTheRevertIconsLightWhenThereIsSomethingToReset() throws Exception
    {
        MarklinLocomotive loc = fixture.layDcc(NAME, 3802, LocomotiveSettingsWindow.Tab.FUNCTIONS);
        JButton clear = SettingsWindow.part("functions.clearPreset", JButton.class);
        JButton reset = SettingsWindow.part("functions.resetAll", JButton.class);
        JTable table = SettingsWindow.part("functions.table", JTable.class);

        assertTrue(!Components.onTheEventThread(clear::isVisible), "Clear Preset shows with no preset");
        assertTrue(!Components.onTheEventThread(reset::isEnabled), "Reset All is lit with nothing customized");

        Components.run(() -> table.setValueAt(Boolean.TRUE, 1, 3));

        assertTrue(Components.onTheEventThread(clear::isVisible), "a ticked preset did not show Clear Preset");

        SettingsWindow.press(clear);

        assertEquals(Components.onTheEventThread(() -> table.getValueAt(1, 3)), Boolean.FALSE, "the click left the tick");
        assertTrue(!Components.onTheEventThread(clear::isVisible), "Clear Preset stayed after it cleared");

        loc.setCustomFunctions(true);
        // The window asks again every second
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(reset::isEnabled), 8000),
            "a customized locomotive did not light Reset All");
    }

    /**
     * The Fn column holds the widest function number and its heading, and keeps exactly that width when the window is
     * made wider, the extra room going to the other columns.
     *
     * MUTATION: drop `fixTheFnColumn` from the tab's constructor and the width changes with the window; this fails.
     */
    @Test
    public void testTheFnColumnKeepsItsWidthWhenTheWindowResizes() throws Exception
    {
        MarklinLocomotive loc = fixture.layDcc(NAME, 3803, LocomotiveSettingsWindow.Tab.FUNCTIONS);
        LocomotiveSettingsWindow window = SettingsWindow.showing();
        JTable table = SettingsWindow.part("functions.table", JTable.class);

        int before = Components.onTheEventThread(() -> table.getColumnModel().getColumn(0).getWidth());
        int needs = Components.onTheEventThread(() -> table.getFontMetrics(table.getFont()).stringWidth("F" + (loc.getNumF() - 1)));

        assertTrue(before > needs, "F" + (loc.getNumF() - 1) + " needs " + needs + " pixels and the column is " + before);

        Components.run(() ->
        {
            window.setSize(window.getWidth() + 300, window.getHeight());
            window.validate();
        });

        Components.settle();

        assertEquals((int) Components.onTheEventThread(() -> table.getColumnModel().getColumn(0).getWidth()), before,
            "the Fn column changed width with the window");
        assertTrue(!Components.onTheEventThread(() -> table.getColumnModel().getColumn(0).getResizable()), "the user can resize it");
    }

    /**
     * An (i) mark carries the shared icon and its sentence as a tooltip, which stays up long enough to read while the
     * pointer is on it.
     *
     * MUTATION: give `InfoMark.label` no tooltip, or drop the dismiss delay, and this fails.
     */
    @Test
    public void testTheInfoMarkShowsASentenceLongEnoughToRead()
    {
        JLabel mark = InfoMark.label("A sentence");

        assertEquals(mark.getIcon(), InfoMark.icon());
        assertTrue(mark.getToolTipText().contains("A sentence"));

        int was = ToolTipManager.sharedInstance().getDismissDelay();

        for (MouseListener l : mark.getMouseListeners())
        {
            l.mouseEntered(new MouseEvent(mark, MouseEvent.MOUSE_ENTERED, 0, 0, 1, 1, 0, false));
        }

        assertTrue(ToolTipManager.sharedInstance().getDismissDelay() >= 20000, "the tooltip would vanish in "
            + ToolTipManager.sharedInstance().getDismissDelay() + " ms");

        for (MouseListener l : mark.getMouseListeners())
        {
            l.mouseExited(new MouseEvent(mark, MouseEvent.MOUSE_EXITED, 0, 0, 1, 1, 0, false));
        }

        assertEquals(ToolTipManager.sharedInstance().getDismissDelay(), was);
    }

    /**
     * Every (i) is light gray (#CCCCCC) with a white "i" and clear corners, so it does not draw the eye (Adam).
     *
     * MUTATION: return the untinted image from `InfoMark.load`, and the disk is dark and this fails.
     */
    @Test
    public void testTheInfoMarkIsLightGray()
    {
        ImageIcon icon = InfoMark.icon();

        BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(),
            BufferedImage.TYPE_INT_ARGB);

        icon.paintIcon(null, image.getGraphics(), 0, 0);

        int[] all = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());

        long gray = Arrays.stream(all).filter(p -> p >>> 24 != 0 && (p & 0xffffff) == 0xCCCCCC).count();
        long white = Arrays.stream(all).filter(p -> p >>> 24 != 0 && (p & 0xffffff) == 0xFFFFFF).count();
        long dark = Arrays.stream(all).filter(p -> p >>> 24 != 0).count() - gray - white;

        assertEquals(dark, 0, "pixels of the mark are neither the gray disk nor the white i");
        assertTrue(gray > 60, "the disk is not #CCCCCC: " + gray + " pixels");
        assertTrue(white > 5, "the i is not white: " + white + " pixels");
        assertEquals(image.getRGB(0, 0) >>> 24, 0, "the corner is not clear");
    }

    /** Where the text starts in a field, from the left edge of the box it sits in (the field itself, or its spinner). */
    private static int textStart(javax.swing.text.JTextComponent field, Component box)
    {
        return Components.onTheEventThread(() ->
        {
            field.setCaretPosition(0);

            try
            {
                return SwingUtilities.convertPoint(field, field.modelToView(0).x, 0, box).x;
            }
            catch (javax.swing.text.BadLocationException e)
            {
                throw new IllegalStateException(e);
            }
        });
    }

    /**
     * The Address number stands as far in from its field's left edge as the Name does (OB-442): the spinner's editor
     * is a text field of its own.
     *
     * MUTATION: take the left inset off the address field's border in `LocomotiveSettingsWindow.LocomotiveTab`, and
     * this fails.
     */
    @Test
    public void testTheAddressNumberHasTheNamesLeftInset() throws Exception
    {
        opened();

        JTextField name = SettingsWindow.part("settings.name", JTextField.class);
        JTextField address = SettingsWindow.part("settings.address", JTextField.class);
        JSpinner spinner = SettingsWindow.part("settings.addressSpinner", JSpinner.class);

        assertTrue(!address.getText().isEmpty(), "precondition: the address field is empty");

        int nameStart = textStart(name, name);
        int addressStart = textStart(address, spinner);

        assertTrue(nameStart > 0, "precondition: the name's text starts at " + nameStart);
        assertEquals(addressStart, nameStart, "the address number starts " + addressStart + " px in from its field's edge,"
            + " the name " + nameStart + " px");
    }
}
