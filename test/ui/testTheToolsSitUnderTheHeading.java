package ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.prefs.Preferences;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.AutonomyPanel;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.FrozenWindowTest;

/**
 * The autonomy editor's Test a Path button sits right under the window's heading, with only the form's own gap between,
 * and Page Settings sits under the mode buttons in Autonomy Setup only.
 *
 * Measured in shown editor windows on the frozen railway, never `cs2_sample_layout` (OB-111).
 *
 * @author Adam
 */
public class testTheToolsSitUnderTheHeading extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";

    /** The height of a row of the page list. */
    private static final int ROW = 24;

    private static LayoutDiagram page;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"), "no autonomy configuration, so there is no autonomy editor to open");

        page = frozen.pageOrFail(PAGE);
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        FrozenEditor.dispose(editor);
        editor = null;
    }

    /**
     * Test a Path's top is no further below the heading's bottom than the form's own gap between the heading and the
     * column, measured at 6 px (FlatLaf, 100%); the ordinary editor's first palette piece sits 8 px under its heading.
     *
     * MUTATION: give the panel a 6 px top inset (13 px under the heading), or the first row its 1 px top gap (7 px),
     * and this fails.
     */
    @Test
    public void testTestAPathSitsRightUnderTheHeading() throws Exception
    {
        show(false);

        assertTrue(!EditorWindow.palette(editor).isEmpty(), "precondition: the ordinary editor's palette is empty");

        int paletteForm = belowTheHeading(EditorWindow.column(editor));
        int palette = belowTheHeading(EditorWindow.palette(editor).get(0));

        show(true);

        int form = belowTheHeading(EditorWindow.column(editor));
        int testAPath = belowTheHeading(AutonomyPanel.part(AutonomyPanel.in(editor), "testButton"));

        System.out.println("Heading gaps: form " + form + " px, Test a Path " + testAPath + " px; ordinary editor: form "
            + paletteForm + " px, first palette piece " + palette + " px");

        assertTrue(form >= 0, "precondition: the column starts above the heading's bottom (" + form
            + " px), so the window is not laid out as the form lays it out");

        assertTrue(testAPath <= form, "Test a Path sits " + testAPath + " px under the autonomy editor's heading, more than"
            + " the form's own " + form + " px gap (the ordinary editor's first palette piece sits " + palette
            + " px under its heading).  Adam: *just remove the gap between the label and the \"test path\" \"why isn't it"
            + " moving\" buttons in the autonomy editor.*");
    }

    /** How far a component's top is below the bottom of the heading over the column. */
    private static int belowTheHeading(Component c)
    {
        return Components.onTheEventThread(() ->
        {
            Component heading = EditorWindow.columnHeading(editor);

            assertTrue(c.isShowing(), "precondition: " + c.getClass().getSimpleName() + " is not on the screen");

            return SwingUtilities.convertPoint(c.getParent(), c.getLocation(), heading.getParent()).y
                - (heading.getY() + heading.getHeight());
        });
    }

    /**
     * The Page Settings heading and its Exclude Page box sit in the side strip below the Layout and Autonomy Setup
     * buttons, in that order, and neither shows in Layout mode, opened there or switched to with its button.
     *
     * MUTATION: in `showPageSettings`, add the heading and show the panel in either mode, or leave out
     * `pageSettings.add(exclude)`, and this fails.
     */
    @Test
    public void testPageSettingsSitUnderTheModeButtonsInAutonomySetupOnly() throws Exception
    {
        show(false);

        assertTrue(pageSettingsHeadings().isEmpty(), "Layout mode shows a Page Settings heading");

        show(true);

        Component box = AutonomyPanel.in(editor).getExcludePage();

        assertTrue(box.isShowing(), "Autonomy Setup does not show Exclude Page");

        assertTrue(SwingUtilities.isDescendingFrom(box, EditorWindow.sidebar(editor)),
            "Exclude Page is not in the side strip with the mode buttons");

        List<JLabel> headings = pageSettingsHeadings();

        assertTrue(headings.size() == 1, "Autonomy Setup shows " + headings.size() + " Page Settings headings, not one");

        int buttonBottom = bottom(EditorWindow.modeButton(editor, true));

        assertTrue(top(headings.get(0)) >= buttonBottom, "the Page Settings heading (top " + top(headings.get(0))
            + ") is not below the Autonomy Setup button (bottom " + buttonBottom + ")");

        assertTrue(top(box) >= bottom(headings.get(0)), "Exclude Page (top " + top(box)
            + ") is not below its heading (bottom " + bottom(headings.get(0)) + ")");

        // Back to Layout by its own button: the setup is unchanged, so nothing is asked.
        switchTo(false);

        assertTrue(pageSettingsHeadings().isEmpty(), "Page Settings still shows after switching to Layout");
    }

    private static List<JLabel> pageSettingsHeadings()
    {
        String heading = I18n.t("autosetup.ui.labelPageSettings");

        return Components.all(editor, JLabel.class, label -> label.isShowing() && heading.equals(label.getText()));
    }

    /** A component's top, in screen pixels, so two in different panels compare. */
    private static int top(Component c)
    {
        return Components.onTheEventThread(() -> c.getLocationOnScreen().y);
    }

    private static int bottom(Component c)
    {
        return top(c) + c.getHeight();
    }

    /**
     * The page list keeps its height and place when the editor switches between the track diagram and Autonomy Setup,
     * both ways, by the mode buttons: the strip's spare room goes below it, not into it.
     *
     * MUTATION: drop the scroll pane's `setMaximumSize` in `scrollable`, and this fails.
     */
    @Test
    public void testThePageListKeepsItsHeightAcrossModes() throws Exception
    {
        show(false);

        int[] track = topAndHeightOfThePageList();

        switchTo(true);

        int[] autonomy = topAndHeightOfThePageList();

        switchTo(false);

        int[] back = topAndHeightOfThePageList();

        System.out.println("Page list (top, height): track diagram " + track[0] + ", " + track[1] + "; Autonomy Setup "
            + autonomy[0] + ", " + autonomy[1] + "; track diagram again " + back[0] + ", " + back[1]);

        assertTrue(autonomy[1] == track[1] && back[1] == track[1], "the page list's height jumps between modes: "
            + track[1] + " px in the track diagram, " + autonomy[1] + " px in Autonomy Setup, " + back[1] + " px back");

        assertTrue(autonomy[0] == track[0] && back[0] == track[0], "the page list moves between modes: top at "
            + track[0] + ", " + autonomy[0] + ", " + back[0]);
    }

    /** The top in the window and the height of the page list's showing part (its scroll pane's viewport), laid out. */
    private static int[] topAndHeightOfThePageList()
    {
        return Components.onTheEventThread(() ->
        {
            editor.validate();

            Component list = EditorWindow.pageList(editor);

            assertTrue(list.isShowing(), "precondition: the page list is not on the screen");

            Component viewport = list.getParent();

            return new int[] {SwingUtilities.convertPoint(viewport.getParent(), viewport.getLocation(),
                editor.getContentPane()).y, viewport.getHeight()};
        });
    }

    /**
     * A one-page list is still `SIDEBAR_ROWS_AT_LEAST` rows tall, filled to the bottom with empty rows, and a click or
     * hover in the empty rows names no page.
     *
     * MUTATION: drop the `Math.max` in `scrollable`, or `getScrollableTracksViewportHeight` from the list, or the bounds
     * check in the list's `locationToIndex`, and this fails.
     */
    @Test
    public void testOnePageStillShowsEmptyRows() throws Exception
    {
        show(false);

        JScrollPane scroll = aPageListOf(Collections.singletonList(PAGE));
        int rows = LayoutEditor.SIDEBAR_ROWS_AT_LEAST * ROW;

        assertEquals(scroll.getPreferredSize().height, rows, "the one-page list's height");
        assertEquals(scroll.getViewport().getView().getHeight(), scroll.getViewport().getHeight(),
            "the list does not fill its rows");
        assertEquals(EditorWindow.pageRowAt(editor, new Point(10, ROW / 2)), 0, "the page's own row");
        assertEquals(EditorWindow.pageRowAt(editor, new Point(10, rows - ROW / 2)), -1, "an empty row names a page");
    }

    /** The page list the editor would show for these pages, at the size it asks for. */
    private static JScrollPane aPageListOf(List<String> pages)
    {
        JScrollPane scroll = EditorWindow.pageListOf(editor, pages);

        Components.run(() ->
        {
            scroll.setSize(scroll.getPreferredSize());
            scroll.doLayout();
            scroll.getViewport().doLayout();
        });

        return scroll;
    }

    /**
     * A press in the page list's empty rows leaves the current page selected, in the track diagram and in Autonomy
     * Setup, and the editor stays on it; in a list long enough to scroll, scrolled to its end, a press still selects the
     * row under it.
     *
     * MUTATION: drop the page list's `locationToIndex` override, and this fails.
     */
    @Test
    public void testAPressInAnEmptyRowSelectsNoPage() throws Exception
    {
        for (boolean autonomy : new boolean[] {false, true})
        {
            String where = autonomy ? "Autonomy Setup" : "the track diagram";

            show(autonomy);

            JList<?> list = EditorWindow.pageList(editor);
            int below = middleOfRow(list.getModel().getSize());

            assertTrue(below < list.getHeight(), "precondition: " + where + "'s page list has no empty row");

            press(list, below);
            Components.run(() -> list.dispatchEvent(on(list, MouseEvent.MOUSE_CLICKED, 0, below)));
            Components.settle();

            assertEquals(list.getSelectedValue(), PAGE, "a press in " + where + "'s empty rows selected another page");
            assertEquals(editor.getMarklinLayout().getName(), PAGE, "a press in " + where + "'s empty rows left the page");
        }

        List<String> pages = new ArrayList<>();

        for (int at = 1; at <= 40; at++) pages.add(at + " - Page");

        show(false);

        JScrollPane scroll = aPageListOf(pages);
        JList<?> list = (JList<?>) scroll.getViewport().getView();

        Components.run(() -> list.scrollRectToVisible(list.getCellBounds(39, 39)));

        assertTrue(scroll.getViewport().getViewPosition().y > 0, "precondition: the long list did not scroll");

        // Not clicked: a click would switch to a page the editor does not have
        press(list, middleOfRow(39));

        assertEquals(list.getSelectedIndex(), 39, "a press on the scrolled list's last row did not select it");

        press(list, middleOfRow(30));

        assertEquals(list.getSelectedIndex(), 30, "a press on a scrolled list's row did not select it");
    }

    private static int middleOfRow(int row)
    {
        return row * ROW + ROW / 2;
    }

    /** A left press and release at this height in the list, as the pointer delivers them. */
    private static void press(JList<?> list, int y)
    {
        Components.run(() ->
        {
            list.dispatchEvent(on(list, MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, y));
            list.dispatchEvent(on(list, MouseEvent.MOUSE_RELEASED, 0, y));
        });
    }

    private static MouseEvent on(JList<?> list, int id, int modifiers, int y)
    {
        return new MouseEvent(list, id, System.currentTimeMillis(), modifiers, 20, y, 1, false, MouseEvent.BUTTON1);
    }

    /**
     * In a strip too short for every row of the page list and the controls under it, the list gives up rows down to
     * three, and Exclude Page stays wholly inside the strip.
     *
     * MUTATION: in `scrollable`, return the list unwrapped at 20 pages or fewer, as before, and this fails.
     */
    @Test
    public void testAShortStripKeepsExcludePageInside() throws Exception
    {
        show(true);

        Container sidebar = EditorWindow.sidebar(editor);
        Component box = AutonomyPanel.in(editor).getExcludePage();
        int rows = EditorWindow.pageList(editor).getPreferredSize().height;

        assertTrue(rows > 4 * ROW, "precondition: the page list has only " + rows + " px of rows, too few to give any up");

        // Every part at its full height, less all but three of the list's rows.
        int height = Components.onTheEventThread(() -> sidebar.getLayout().preferredLayoutSize(sidebar).height)
            - (rows - 3 * ROW);

        int bottom = Components.onTheEventThread(() ->
        {
            sidebar.setSize(sidebar.getWidth(), height);
            sidebar.doLayout();

            return SwingUtilities.convertPoint(box.getParent(), 0, box.getY() + box.getHeight(), sidebar).y;
        });

        int inside = height - sidebar.getInsets().bottom;

        assertTrue(bottom <= inside, "in a " + height + " px strip, Exclude Page ends at " + bottom
            + " px, below the strip's " + inside + " px");
    }

    /**
     * Switching from the track diagram to Autonomy Setup with its Text Labels off never shows the page's own text, not
     * even for the moment between the arrival's first drawing and the panel's settings, and neither does opening the
     * editor in Autonomy Setup: the probe looks between every event.  Captions are set to Hide for the claim, so any
     * writing on the diagram is the page's own.
     *
     * MUTATION: in `setAutonomyMode`, drop `takeTheSetupsTextLabels` and post `applyRememberedCaptionMode` to a later
     * event, and this fails; either one alone keeps the text away.
     */
    @Test
    public void testAutonomySetupNeverFlashesTheTextLabels() throws Exception
    {
        Preferences prefs = Util.preferencesFor(TrainControlUI.class);

        String captionKey = "autonomyEditorCaptionMode";
        String textKey = "autonomyEditorTextLabels";

        String captionWas = prefs.get(captionKey, null);
        String textWas = prefs.get(textKey, null);

        Set<String> own = new HashSet<>();

        for (LayoutDiagramComponent c : page.getAll())
        {
            if (c != null && c.getLabel() != null && !c.getLabel().trim().isEmpty()) own.add(c.getLabel());
        }

        assertTrue(!own.isEmpty(), "precondition: " + PAGE + " has no text of its own to flash");

        try
        {
            prefs.putInt(captionKey, AutonomyEditorPanel.CAPTIONS_NONE);
            prefs.putBoolean(textKey, false);

            show(false);

            Components.press(EditorWindow.modeButton(editor, true));

            Set<String> seen = textShownBetweenEvents(own, 3000);

            assertTrue(editor.isAutonomyMode(), "precondition: the Autonomy Setup button did not switch mode in 15 s");

            assertTrue(seen.isEmpty(), "Autonomy Setup, with Text Labels off, showed the page's own text on the way in: "
                + seen);

            closeTheEditor();

            // Opened straight into the setup over a page whose text the track diagram last showed.
            page.setEditHideText(false);

            editor = frozen.render(page, true);
            seen = textShownBetweenEvents(own, 3000);

            assertTrue(editor.isShowing(), "precondition: the editor opened in Autonomy Setup did not show in 3 s");

            assertTrue(seen.isEmpty(), "Autonomy Setup, opened with Text Labels off, showed the page's own text first: "
                + seen);
        }
        finally
        {
            putBack(prefs, captionKey, captionWas);
            putBack(prefs, textKey, textWas);
        }
    }

    private static void putBack(Preferences prefs, String key, String was)
    {
        if (was == null) prefs.remove(key);
        else prefs.put(key, was);
    }

    /**
     * The texts among `own` that a label around the page shows in Autonomy Setup, looked for this long at least and until
     * the editor is in that mode, 15 s at most.  The looks are queued back to back and nothing sleeps between them, so
     * one runs between each event a switch posts.
     */
    private static Set<String> textShownBetweenEvents(Set<String> own, long millis)
    {
        Set<String> seen = new TreeSet<>();
        long from = System.currentTimeMillis();

        while (System.currentTimeMillis() < from + millis
            || !editor.isAutonomyMode() && System.currentTimeMillis() < from + 15000)
        {
            Components.run(() ->
            {
                if (!editor.isAutonomyMode()) return;

                for (JLabel label : Components.all(EditorWindow.surround(editor), JLabel.class,
                    label -> label.isShowing() && own.contains(label.getText()))) seen.add(label.getText());
            });
        }

        return seen;
    }

    /** Opens the editor on the page in this mode, in place of the one open, shown and laid out. */
    private static void show(boolean autonomy) throws Exception
    {
        FrozenEditor.dispose(editor);

        editor = frozen.render(page, autonomy);

        // render() queues the showing.
        assertTrue(Components.waitFor(() -> editor.isShowing(), 15000), "precondition: the editor window did not show within"
            + " 15 s");

        Components.run(editor::validate);
        Components.drain(1);
    }

    /** Presses a mode button, as a click does, and waits for the mode to change. */
    private static void switchTo(boolean autonomy) throws Exception
    {
        Components.press(EditorWindow.modeButton(editor, autonomy));

        boolean switched = Components.waitFor(() -> editor.isAutonomyMode() == autonomy, 15000);

        Components.drain(2);

        assertTrue(switched, "precondition: the " + (autonomy ? "Autonomy Setup" : "Layout") + " button did not switch mode in"
            + " 15 s");
    }
}
