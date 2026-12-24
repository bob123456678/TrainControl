package regression;

import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.prefs.Preferences;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.util.UIScale;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.widgets.PositionAwareJFrame;
import org.traincontrol.util.I18n;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.FrozenWindowTest;

/**
 * Under Visible Elements, the first control is as far from the heading as under the editor's other headings (OB-289),
 * in both editors: the autonomy editor hides Text Labels (FR-061), so the gap above Grid must not stand at the top of
 * the column.  And the column is all there at the window's smallest size (OB-342), and the autonomy editor's notices
 * float over the bottom of the diagram without moving it (OB-366).
 *
 * MUTATION: leave the gap showing when Text Labels is hidden, and the autonomy claim fails.
 *
 * @author Adam
 */
public class testTheVisibleElementsHeadingIsSpacedLikeTheOthers extends FrozenWindowTest
{
    private static LayoutDiagram page;

    /** The run's own copy of "remember window location" for this folder, put back at the end. */
    private static String rememberedWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // THE EDITOR AT ITS OWN SIZE: with "remember window location" on, the editor opens at saved bounds, where nothing
        // may lie under the band.  Set, never toggled.
        rememberedWas = TrainControlUI.getPrefs().get(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, null);

        TrainControlUI.getPrefs().putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, false);

        use(FrozenEditor.window("single-switch"));

        if (session == null) throw new AssertionError("the sandbox holds no autonomy setup, so there is no autonomy editor");

        page = model.getLayout(model.getLayoutList().get(0));
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditors() throws Exception
    {
        EditorWindow.closeAll();
    }

    @Override
    @AfterClass(alwaysRun = true)
    public void closeTheWindow() throws Exception
    {
        try
        {
            super.closeTheWindow();
        }
        finally
        {
            putBack(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, rememberedWas);
        }
    }

    private static void putBack(String preference, String was)
    {
        if (was == null) TrainControlUI.getPrefs().remove(preference);
        else TrainControlUI.getPrefs().put(preference, was);
    }

    /**
     * In the track diagram editor the column is right: Visible Elements has the gap Diagram Size has over its buttons.
     */
    @Test
    public void testInTheTrackEditor() throws Exception
    {
        int[] gaps = gaps(false);

        assertEquals(gaps[1], gaps[0], "in the track diagram editor the first control under Visible Elements is " + gaps[1]
            + " pixels below it, and the first under Diagram Size " + gaps[0]);
    }

    /** And in the autonomy editor, where Adam saw it, Visible Elements has that same gap. */
    @Test
    public void testInTheAutonomyEditor() throws Exception
    {
        int standard = gaps(false)[1];

        int here = gaps(true)[1];

        assertEquals(here, standard, "in the autonomy editor the first control under Visible Elements is " + here
            + " pixels below it, and " + standard + " in the track diagram editor - OB-289, \"slightly too much"
            + " spacing/padding below visible elements\"");
    }

    /**
     * The checkboxes under Visible Elements are evenly spaced, and spaced alike in both editors (OB-312): the form
     * leaves 4 pixels between its own checkboxes, so the columns built beside it must not leave the heading's gap
     * between them (Adam: "make sure that in the autonomy editor, all the checkboxes are separated by the same gap
     * size").
     *
     * MUTATION: leave a heading's gap between two of the checkboxes, and this fails.
     */
    @Test
    public void testTheCheckboxesUnderItAreEvenlySpaced() throws Exception
    {
        List<String> track = checkboxGaps(false);
        List<String> autonomy = checkboxGaps(true);

        assertTrue(track.size() >= 2 && autonomy.size() >= 2, "precondition: too few checkboxes found under Visible"
            + " Elements: " + track + ", " + autonomy);

        Set<String> sizes = new TreeSet<>();

        for (String gap : track) sizes.add(gap.substring(gap.lastIndexOf(' ') + 1));
        for (String gap : autonomy) sizes.add(gap.substring(gap.lastIndexOf(' ') + 1));

        assertEquals(sizes.size(), 1, "the checkboxes under Visible Elements are not evenly spaced (OB-312) - track"
            + " editor " + track + ", autonomy editor " + autonomy);
    }

    /**
     * The autonomy editor, shrunk as far as it will go, still shows every control (OB-342): HEIGHT shows Cancel and the
     * status line; WIDTH, the status line's minimum must not be its text's; SCALE, the floor is in pixels, so it is
     * asked at 100%, 125% and 150% (`flatlaf.uiScale`, look and feel put back at the end).
     *
     * MUTATION: take out the floor the window's own layout asks for in `sizeForDiagram`, or give the status line in
     * `AutonomyEditorPanel` its text's width as its minimum again, and this fails.
     */
    @Test
    public void testTheAutonomyEditorShowsEveryControlAtItsSmallestSize() throws Exception
    {
        assertNothingIsCutOffAtTheSmallestSize(true);
    }

    /**
     * And the track diagram editor, which has the same floor: its Cancel button must not be cut off (OB-342).
     *
     * MUTATION: put `EXTRA_MINIMUM_HEIGHT` back to 50, or take out the floor the window's own layout asks for in
     * `sizeForDiagram`, and this fails.
     */
    @Test
    public void testTheTrackEditorShowsEveryControlAtItsSmallestSize() throws Exception
    {
        assertNothingIsCutOffAtTheSmallestSize(false);
    }

    /**
     * The notices float over the bottom of the diagram, across its visible width, and the diagram never moves for them:
     * not with none, nor when one of one, two or six lines arrives, nor when it is dismissed (OB-366).  The band lies
     * inside the diagram's viewport on its bottom edge, and is what a point in it finds first.
     *
     * MUTATION: mount the notices under the scroll pane again (`foot.add(autonomyBanner, BorderLayout.NORTH)` in
     * `LayoutEditor.setAutonomyMode`) and this fails.
     */
    @Test
    public void testANoticeFloatsOverTheDiagramAndNeverMovesIt() throws Exception
    {
        LayoutEditor editor = autonomyEditor();

        AutonomyBanner notices = EditorWindow.notices(editor);
        JViewport diagram = EditorWindow.view(editor);

        Rectangle before = onScreen(diagram);

        assertTrue(before.height > 0, "precondition: the diagram is not on screen: " + before);

        assertFalse(showing(notices), "with nothing to say, the notices are still showing");

        for (int count : new int[] {1, 2, 6})
        {
            say(editor, lines(count));

            Rectangle after = onScreen(diagram);

            assertEquals(after, before, "a notice of " + count + " line(s) moved or resized the diagram, from "
                + before + " to " + after + " (OB-366, \"2-line notices shift the track down\")");

            assertTrue(showing(notices), "a notice of " + count + " line(s) is not showing");

            Rectangle band = onScreen(notices);

            assertTrue(before.contains(band), "a notice of " + count + " line(s) is not inside the diagram's visible"
                + " area: the band is " + band + " and the diagram " + before + " (OB-366, \"have the band float\")");

            assertEquals(band.y + band.height, before.y + before.height, "a notice of " + count + " line(s) does not"
                + " sit on the diagram's bottom edge: the band is " + band + " and the diagram " + before);

            assertEquals(band.x, before.x, "the band does not start at the diagram's left edge: " + band + ", "
                + before);

            assertEquals(band.width, before.width, "the band is not the diagram's visible width: " + band + ", "
                + before);

            assertTrue(foundFirstIn(editor, notices), "a point in the band finds the diagram rather than the"
                + " band, so the notice of " + count + " line(s) is under the track rather than over it");
        }

        dismiss(editor);

        assertFalse(showing(notices), "pressing the X left the notice showing (OB-366, \"an x to dismiss\")");

        assertEquals(onScreen(diagram), before, "dismissing a notice moved or resized the diagram");
    }

    /**
     * A notice longer than four lines scrolls inside a band four lines tall, never sideways, and a shorter one gets a
     * band its own height (OB-366; MT-864), measured in the notice text's font.
     *
     * MUTATION: raise `AutonomyBanner.MOST_LINES` to 6, and this fails.
     */
    @Test
    public void testALongNoticeScrollsWithinFourLines() throws Exception
    {
        LayoutEditor editor = autonomyEditor();

        AutonomyBanner notices = EditorWindow.notices(editor);

        say(editor, lines(1));

        int one = onScreen(notices).height;

        say(editor, lines(6));

        JScrollPane area = Components.inside(notices, JScrollPane.class);

        assertNotNull(area, "the notices have nothing in them that scrolls");

        int line = area.getViewport().getView().getFontMetrics(AutonomyBanner.MESSAGE_FONT).getHeight();
        Insets pad = notices.getInsets();

        assertTrue(area.getViewport().getHeight() <= 4 * line, "a six-line notice is shown "
            + area.getViewport().getHeight() + " pixels tall, more than four lines of " + line + " (MT-864)");

        assertTrue(notices.getHeight() <= 4 * line + pad.top + pad.bottom, "the band is " + notices.getHeight()
            + " pixels tall for a six-line notice, more than four lines of " + line + " and its padding");

        assertTrue(area.getVerticalScrollBar().isShowing(), "a six-line notice in a band four lines tall has"
            + " no scrollbar, so the rest of it cannot be reached (OB-366)");

        assertFalse(area.getHorizontalScrollBar().isShowing(), "the notices scroll sideways; they wrap");

        assertTrue(one < notices.getHeight(), "a one-line notice's band is " + one + " pixels tall and a"
            + " six-line one's " + notices.getHeight() + ": the band does not fit what it says");

        say(editor, lines(4));

        assertFalse(area.getVerticalScrollBar().isShowing(), "a four-line notice does not fit the band: "
            + area.getViewport().getHeight() + " pixels for a text "
            + area.getViewport().getView().getPreferredSize().height + " tall (MT-864, \"4 lines\")");
    }

    /**
     * The X at the band's top right, clicked where it is drawn, hides the notice and leaves the diagram as it was: its
     * place on screen and the part of the railway it shows (OB-366).  The next notice shows the band again, even one
     * saying the same thing, as does a timed one: dismissed is until the next notice.  Tab reaches the X and Enter
     * presses it, but a click never takes the editor's keyboard (OB-200).
     *
     * MUTATION: make the X do nothing (an empty action in `AutonomyBanner.floatOver`), or never clear `dismissed` when
     * a notice arrives (in `AutonomyBanner.hold`), and this fails.
     */
    @Test
    public void testTheXHidesTheNoticeUntilTheNextOne() throws Exception
    {
        LayoutEditor editor = autonomyEditor();

        AutonomyBanner notices = EditorWindow.notices(editor);
        JViewport diagram = EditorWindow.view(editor);

        say(editor, lines(4));

        Rectangle place = onScreen(diagram);
        Point shown = Components.onTheEventThread(diagram::getViewPosition);

        assertTrue(showing(notices), "precondition: the notice is not showing, so there is nothing to dismiss");

        dismiss(editor);

        assertFalse(showing(notices), "pressing the X left the notice showing (OB-366, \"an x to dismiss\")");

        assertEquals(onScreen(diagram), place, "pressing the X moved or resized the diagram");
        assertEquals(Components.onTheEventThread(diagram::getViewPosition), shown, "pressing the X scrolled the diagram");
        assertFalse(EditorWindow.aSquareWasClicked(editor), "pressing the X clicked the square under it too");

        say(editor, lines(4));

        assertTrue(showing(notices), "the same notice said again after a dismiss stays hidden, and dismissing is until"
            + " the next notice (OB-366, \"each time it surfaces\")");

        // AND BY KEYBOARD: Tab reaches the X and Enter presses it, and a click never takes the window's keyboard
        AbstractButton x = theXOf(notices);

        assertTrue(x.isFocusable(), "the X cannot be reached with Tab");
        assertFalse(x.isRequestFocusEnabled(), "a click on the X takes the keyboard from the editor (OB-200)");

        Components.run(() -> x.dispatchEvent(new KeyEvent(x, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
            KeyEvent.VK_ENTER, '\n')));
        settle(editor);

        assertFalse(showing(notices), "Enter on the X left the notice showing");

        Components.run(() -> notices.show(lines(2)));
        settle(editor);

        assertTrue(showing(notices), "a timed notice after a dismiss stays hidden (OB-366, \"each time it surfaces\")");
    }

    /**
     * A click on the band stays on the band: on its padding, on its text or on its scrollbar, the square under it is
     * not clicked.  And a click on the diagram away from the band still reaches the square there.
     *
     * MUTATION: take the band's own mouse listener out of `AutonomyBanner.floatOver`, and this fails on the padding.
     */
    @Test
    public void testAClickOnTheBandNeverReachesTheDiagram() throws Exception
    {
        LayoutEditor editor = autonomyEditor();

        AutonomyBanner notices = EditorWindow.notices(editor);
        JViewport diagram = EditorWindow.view(editor);

        say(editor, lines(6));

        JScrollBar scrollBar = Components.inside(notices, JScrollPane.class).getVerticalScrollBar();
        Rectangle band = in(diagram, notices);
        Rectangle bar = in(diagram, scrollBar);

        Map<String, Point> onTheBand = new LinkedHashMap<>();

        // Each over a square, so a click that went through would reach one
        onTheBand.put("its padding", squareUnder(diagram, band, band.y + band.height - 2));
        onTheBand.put("its text", squareUnder(diagram, band, band.y + band.height / 2));
        onTheBand.put("its scrollbar", new Point(bar.x + bar.width / 2, bar.y + bar.height / 2));

        for (Map.Entry<String, Point> each : onTheBand.entrySet())
        {
            assertNotNull(each.getValue(), "precondition: no square lies under the band's " + each.getKey());

            click(editor, diagram, each.getValue());

            assertFalse(EditorWindow.aSquareWasClicked(editor), "a click on the band's " + each.getKey() + " at "
                + each.getValue() + " clicked the square under the band");

            assertTrue(showing(notices), "precondition: the click on " + each.getKey() + " closed the notice");
        }

        Point away = blankSquareAbove(editor, band.y);

        assertNotNull(away, "precondition: the diagram shows no empty square above the band to click");

        click(editor, diagram, away);

        assertTrue(EditorWindow.aSquareWasClicked(editor), "a click on the diagram away from the band at " + away
            + " did not reach the square there");
    }

    /**
     * Scrolled to the bottom with a notice showing, the diagram's last row lies above the notice, not under it: the
     * diagram gains the notice's height below while the notice shows, and loses it when it goes (OB-389).
     *
     * MUTATION: leave the notice's height out of `LayoutEditor.sizeTheDiagram`, and this fails.
     */
    @Test
    public void testTheLastRowScrollsClearOfANotice() throws Exception
    {
        LayoutEditor editor = autonomyEditor();

        AutonomyBanner notices = EditorWindow.notices(editor);
        JViewport diagram = EditorWindow.view(editor);
        LayoutGrid grid = EditorWindow.grid(editor);
        int quiet = Components.onTheEventThread(() -> diagram.getView().getPreferredSize().height);

        say(editor, lines(3));

        Components.run(() -> diagram.setViewPosition(new Point(diagram.getViewPosition().x,
            Math.max(0, diagram.getViewSize().height - diagram.getExtentSize().height))));

        settle(editor);

        Rectangle band = onScreen(notices);
        Rectangle rows = onScreen(grid.getContainer());

        int lastRow = rows.y + grid.maxHeight;

        Rectangle shown = onScreen(diagram);

        assertTrue(lastRow > shown.y && lastRow <= shown.y + shown.height, "precondition: scrolled to the bottom,"
            + " the diagram's last row is not on screen; the rows end at " + lastRow + ", the diagram shows " + shown
            + ", the rows are " + rows);

        assertTrue(lastRow <= band.y, "scrolled to the bottom, the diagram's last row ends at " + lastRow
            + ", under the notice, which starts at " + band.y + " (OB-389)");

        dismiss(editor);

        int after = Components.onTheEventThread(() -> diagram.getView().getPreferredSize().height);

        assertEquals(after, quiet, "the diagram kept the notice's height after the notice went (OB-389)");
    }

    /**
     * An autonomy editor on a 768-pixel screen (720 pixels of work area) is no taller than the work area, and Save
     * Changes and Cancel lie wholly inside its content, as it opens and shrunk to its smallest size (OB-399; Adam:
     * "ensure the autonomy editor window has a min height to prevent the cancel button from being hidden").
     *
     * MUTATION: give `AutonomyEditorPanel` its 640-pixel preferred and 240-pixel minimum height again, and this fails.
     */
    @Test
    public void testCancelStaysInsideTheWindowOnA768PixelScreen() throws Exception
    {
        Rectangle workArea = new Rectangle(0, 0, 1366, 720);

        OnAScreen editor = autonomyEditorOn(oneScreen(workArea));

        settle(editor);

        assertTrue(editor.getHeight() <= workArea.height, "the editor opened " + editor.getHeight() + " pixels tall on a"
            + " work area " + workArea.height + " tall (OB-399)");

        assertTrue(editor.getMinimumSize().height <= workArea.height, "the editor's smallest height is "
            + editor.getMinimumSize().height + ", more than the work area's " + workArea.height);

        assertEquals(outsideTheContent(editor), "", "as it opened, at " + editor.getSize() + " (OB-399)");

        Components.run(() -> editor.setSize(editor.getMinimumSize()));

        settle(editor);

        assertEquals(outsideTheContent(editor), "", "at its smallest size, " + editor.getSize() + " (OB-399)");
    }

    /**
     * The line over Save shows in Autonomy Setup, and still shows after switching to Track Diagram and back (D172): with
     * no Path Type radios since FR-221, the column has room for it on a 768-pixel screen.
     *
     * MUTATION: hide `jSeparator1` when Autonomy Setup mounts its Visible Elements column, and this fails.
     */
    @Test
    public void testTheLineOverSaveShowsInAutonomySetup() throws Exception
    {
        LayoutEditor editor = autonomyEditor();

        Component line = EditorWindow.lineOverSave(editor);

        settle(editor);

        assertTrue(line.isShowing(), "the line over Save is hidden in Autonomy Setup");

        Components.run(() -> editor.setAutonomyMode(null));
        settle(editor);

        assertTrue(line.isShowing(), "the line over Save is hidden in Track Diagram after Autonomy Setup");

        Components.run(() -> editor.setAutonomyMode(session));
        settle(editor);

        assertTrue(line.isShowing(), "the line over Save is hidden on coming back to Autonomy Setup");
    }

    /**
     * The findings under the diagram show 7 rows where the window has room and 5 where it is short, and change as the
     * window is resized: at its smallest size, just under the height that gives up two rows' worth to the list, at
     * that height, and tall, then short again (OB-399; Adam: "Things to look at can be fewer lines (5 instead of 7) on
     * smaller screens, resizing itself").  The list scrolls past its rows either way.
     *
     * MUTATION: pin the list at one height (`list.setPreferredSize(new java.awt.Dimension(100, 190))` in
     * `LayoutEditor.setAutonomyMode`, no `sizeTheFindings`), or make `EditorAutonomyMode.FINDINGS_ROWS_SHORT` 7, and this
     * fails.
     */
    @Test
    public void testTheFindingsShowSevenRowsWhenTallAndFiveWhenShort() throws Exception
    {
        OnAScreen editor = autonomyEditorOn(null);

        settle(editor);

        JScrollPane scroll = AutonomyEditorPanel.of(editor).getFindingsPanel();
        JList<?> list = (JList<?>) scroll.getViewport().getView();

        assertTrue(list.getModel().getSize() > 7, "precondition: the sandbox's setup has " + list.getModel().getSize()
            + " findings, too few to fill 7 rows");

        int chrome = editor.getHeight() - editor.getContentPane().getHeight();
        int least = chrome + Components.onTheEventThread(() -> editor.getContentPane().getMinimumSize().height);
        int twoRows = Components.onTheEventThread(() -> 2 * list.getCellBounds(0, 0).height);

        assertEquals(resizedTo(editor, least, list), 5, "rows shown at the smallest height");

        assertEquals(resizedTo(editor, least + twoRows - 1, list), 5,
            "rows shown a pixel under the height that gives the list two more rows");

        assertEquals(resizedTo(editor, least + twoRows, list), 7,
            "rows shown at the height that gives the list two more rows");

        assertEquals(resizedTo(editor, least + twoRows + 300, list), 7, "rows shown when tall");

        assertEquals(resizedTo(editor, least, list), 5, "rows shown after shrinking again");

        assertTrue(scroll.getVerticalScrollBar().isShowing(), "the list has more findings than rows and no way to"
            + " scroll to them");
    }

    /**
     * A remembered window bigger than the screen's work area (set on a larger screen) opens no taller than the work
     * area (OB-399).  The window's remembered entry is written, then removed.
     *
     * MUTATION: take `keepTheAutonomyEditorOnTheScreen` out of `LayoutEditor.render`, and this fails.
     */
    @Test
    public void testARememberedSizeTallerThanTheScreenIsBroughtDown() throws Exception
    {
        Rectangle workArea = new Rectangle(0, 0, 1366, 720);

        Rectangle opened = openedFromMemory(new Rectangle(0, 0, 1300, 1100), 0, oneScreen(workArea), false);

        assertTrue(opened.height <= workArea.height, "a window remembered 1100 pixels tall opened "
            + opened.height + " pixels tall on a work area " + workArea.height + " tall (OB-399)");
    }

    /**
     * A remembered window is measured against the screen it opens on, the one its bounds overlap most, with that
     * screen's taskbar, and the default screen when it overlaps none: on a taller second screen it keeps its height,
     * on a shorter one it is brought down and into it (OB-399).
     *
     * MUTATION: measure the screen the window was built on (`getGraphicsConfiguration()`) in
     * `PositionAwareJFrame.usableScreen`, and this fails.
     */
    @Test
    public void testARememberedWindowIsMeasuredOnItsOwnScreen() throws Exception
    {
        StringBuilder wrong = new StringBuilder();

        Rectangle opened = openedBeside(new Rectangle(0, 0, 1920, 1248));

        if (opened.height != 900) wrong.append("on a taller second screen: ").append(opened).append("; ");

        opened = openedBeside(new Rectangle(0, 100, 1920, 768));

        if (opened.height != 720 || opened.y != 100) wrong.append("on a shorter second screen at y=100: ").append(opened)
            .append("; ");

        opened = openedBeside(new Rectangle(3000, 0, 1920, 1248));

        if (opened.height != 720 || opened.y != 0) wrong.append("on no screen, so the default: ").append(opened);

        assertEquals(wrong.toString(), "", "a window remembered at (100, 0), 900 by 900, opened where its work area is"
            + " not the one it was measured against");
    }

    /**
     * Where an autonomy editor remembered at (100, 0), 900 by 900, opens with this second screen and a default screen
     * 768 tall at its left, both under a 48-pixel taskbar.  No taller than 900: Windows keeps a window within the
     * machine's real screen, 960 tall at 125% on Java 21.
     */
    private static Rectangle openedBeside(Rectangle second) throws Exception
    {
        Insets taskbar = new Insets(0, 0, 48, 0);
        Map<Rectangle, Insets> screens = new LinkedHashMap<>();

        screens.put(new Rectangle(-1366, 0, 1366, 768), taskbar);
        screens.put(second, taskbar);

        return openedFromMemory(new Rectangle(100, 0, 900, 900), 0, screens, false);
    }

    /**
     * A window remembered maximized keeps its remembered size under the maximize, as a maximized one does: brought back
     * to normal, it has that size, not the work area's height (OB-399).
     *
     * MUTATION: ask only `getExtendedState()` for the maximize in `LayoutEditor.keepTheAutonomyEditorOnTheScreen`, and
     * this fails.
     */
    @Test
    public void testARememberedMaximizedWindowKeepsItsSizeUnderneath() throws Exception
    {
        Rectangle restored = openedFromMemory(new Rectangle(0, 0, 1300, 900),
            Frame.MAXIMIZED_BOTH, oneScreen(new Rectangle(0, 0, 1366, 720)), true);

        assertEquals(restored.height, 900, "a window remembered maximized over a size 900 pixels tall, on a work area"
            + " 720 tall, came back to " + restored);
    }

    /**
     * The bounds of an autonomy editor opened where it is remembered at these bounds and state, on these screens (null
     * for the machine's), and, with `unmaximized`, then brought back to normal.  The window's remembered entry is
     * written, then removed.
     */
    private static Rectangle openedFromMemory(Rectangle remembered, int state, Map<Rectangle, Insets> screens,
        boolean unmaximized) throws Exception
    {
        Preferences prefs = TrainControlUI.getPrefs();
        String entry = OnAScreen.class.getSimpleName() + "_editor_";
        String rememberWas = prefs.get(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, null);

        try
        {
            prefs.putInt(entry + "x", remembered.x);
            prefs.putInt(entry + "y", remembered.y);
            prefs.putInt(entry + "width", remembered.width);
            prefs.putInt(entry + "height", remembered.height);
            prefs.putInt(entry + "state", state);
            prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, true);

            OnAScreen editor = autonomyEditorOn(screens);

            settle(editor);

            if (unmaximized)
            {
                assertTrue((editor.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0, "precondition: the window"
                    + " remembered maximized opened " + editor.getBounds() + ", not maximized");

                Components.run(() -> editor.setExtendedState(Frame.NORMAL));
                settle(editor);
            }

            return Components.onTheEventThread(editor::getBounds);
        }
        finally
        {
            // Closed first: a window going writes where it was
            EditorWindow.closeAll();

            for (String each : new String[] {"x", "y", "width", "height", "state"}) prefs.remove(entry + each);

            putBack(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, rememberWas);
        }
    }

    /** An editor on screens of the test's own, the default first, to stand for screens the machine does not have. */
    public static class OnAScreen extends LayoutEditor
    {
        private final Map<Rectangle, Insets> screens;

        OnAScreen(LayoutDiagram page, TrainControlUI ui, Map<Rectangle, Insets> screens)
        {
            super(page, 30, ui, 0);

            this.screens = screens;
        }

        @Override
        protected Map<Rectangle, Insets> screens()
        {
            return screens == null ? super.screens() : screens;
        }
    }

    /** One screen with this work area and no taskbar. */
    private static Map<Rectangle, Insets> oneScreen(Rectangle workArea)
    {
        return Collections.singletonMap(workArea, new Insets(0, 0, 0, 0));
    }

    /** An autonomy editor on the screens given (null for the machine's own), opened. */
    private static OnAScreen autonomyEditorOn(Map<Rectangle, Insets> screens) throws Exception
    {
        OnAScreen built = Components.onTheEventThread(() ->
        {
            OnAScreen made = new OnAScreen(page, ui, screens);

            made.render();
            made.setAutonomyMode(session);

            return made;
        });

        Components.drain(10);

        assertTrue(built.isShowing(), "precondition: the autonomy editor did not open");

        return built;
    }

    /** Which of Save Changes and Cancel lie even partly outside the window's content, or "" for neither. */
    private static String outsideTheContent(LayoutEditor editor)
    {
        return Components.onTheEventThread(() ->
        {
            Rectangle content = new Rectangle(editor.getContentPane().getSize());
            StringBuilder out = new StringBuilder();

            for (JButton button : new JButton[] {EditorWindow.saveButton(editor), EditorWindow.cancelButton(editor)})
            {
                Rectangle at = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), editor.getContentPane());

                if (!content.contains(at)) out.append(button.getText()).append(' ').append(at).append(" outside the content ")
                    .append(content).append("; ");
            }

            return out.toString();
        });
    }

    /** How many findings the list shows once the window is this tall, in rows. */
    private static int resizedTo(LayoutEditor editor, int height, JList<?> list)
    {
        Components.run(() -> editor.setSize(editor.getWidth(), height));
        settle(editor);

        return Components.onTheEventThread(() -> list.getLastVisibleIndex() - list.getFirstVisibleIndex() + 1);
    }

    /** An autonomy editor, on screen and settled. */
    private static LayoutEditor autonomyEditor() throws Exception
    {
        return autonomyEditorOn(null);
    }

    /** Says a notice that stays, and lets the window lay out what it now holds. */
    private static void say(LayoutEditor editor, String notice)
    {
        Components.run(() -> EditorWindow.notices(editor).showUntilChanged(notice));

        settle(editor);
    }

    private static void settle(LayoutEditor editor)
    {
        Components.settle();
        Components.run(editor::validate);
        Components.settle();
    }

    /** Presses the band's X where it is drawn, as a pointer would. */
    private static void dismiss(LayoutEditor editor)
    {
        AbstractButton x = theXOf(EditorWindow.notices(editor));

        assertTrue(x.isShowing(), "the notices' X is not showing");

        click(editor, x, new Point(x.getWidth() / 2, x.getHeight() / 2));
    }

    /** The band's X, found by its tooltip. */
    private static AbstractButton theXOf(AutonomyBanner notices)
    {
        String tip = I18n.t("autosetup.ui.tooltipDismissNotice");
        AbstractButton x = Components.find(notices, AbstractButton.class, each -> tip.equals(each.getToolTipText()));

        assertNotNull(x, "the notices have no button with the tooltip \"" + tip + "\" to dismiss them (OB-366, \"an x"
            + " to dismiss\")");

        return x;
    }

    /**
     * A left click at a point of a component, handed to the window at the window's own coordinates, so Swing finds the
     * component under the pointer as it does for a real one, without moving the real pointer.
     */
    private static void click(LayoutEditor editor, Component on, Point at)
    {
        Components.run(() ->
        {
            Point p = SwingUtilities.convertPoint(on, at, editor);

            tell(editor, MouseEvent.MOUSE_MOVED, 0, p, 0, MouseEvent.NOBUTTON);
            tell(editor, MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, p, 1, MouseEvent.BUTTON1);
            tell(editor, MouseEvent.MOUSE_RELEASED, 0, p, 1, MouseEvent.BUTTON1);
            tell(editor, MouseEvent.MOUSE_CLICKED, 0, p, 1, MouseEvent.BUTTON1);
        });

        settle(editor);
    }

    private static void tell(LayoutEditor editor, int id, int modifiers, Point at, int count, int button)
    {
        editor.dispatchEvent(new MouseEvent(editor, id, System.currentTimeMillis(), modifiers, at.x, at.y, count, false,
            button));
    }

    /** The middle of an empty square showing in the diagram wholly above a line, in the viewport's coordinates, or null. */
    private static Point blankSquareAbove(LayoutEditor editor, int line)
    {
        JViewport diagram = EditorWindow.view(editor);

        return Components.onTheEventThread(() ->
        {
            for (LayoutLabel each : EditorWindow.squares(editor))
            {
                Rectangle square = SwingUtilities.convertRectangle(each.getParent(), each.getBounds(), diagram);

                if (each.isShowing() && each.getComponent() == null && square.y >= 0 && square.x >= 0
                    && square.x + square.width <= diagram.getWidth() && square.y + square.height < line)
                {
                    return new Point(square.x + square.width / 2, square.y + square.height / 2);
                }
            }

            return null;
        });
    }

    /** A point on a line across the band, in the viewport's coordinates, with a square of the diagram under it, or null. */
    private static Point squareUnder(JViewport diagram, Rectangle band, int y)
    {
        return Components.onTheEventThread(() ->
        {
            for (int x = band.x + 12; x < band.x + band.width / 2; x += 5)
            {
                Point in = SwingUtilities.convertPoint(diagram, x, y, diagram.getView());

                if (SwingUtilities.getDeepestComponentAt(diagram.getView(), in.x, in.y) instanceof LayoutLabel)
                {
                    return new Point(x, y);
                }
            }

            return null;
        });
    }

    /** Where a component is, in the viewport's coordinates. */
    private static Rectangle in(JViewport diagram, Component component)
    {
        return Components.onTheEventThread(() ->
            SwingUtilities.convertRectangle(component.getParent(), component.getBounds(), diagram));
    }

    /** Whether the middle of the band, asked of the window, finds the band before anything under it. */
    private static boolean foundFirstIn(LayoutEditor editor, Component band)
    {
        return Components.onTheEventThread(() ->
        {
            Container content = editor.getContentPane();
            Point middle = SwingUtilities.convertPoint(band, band.getWidth() / 2, band.getHeight() / 2, content);
            Component hit = SwingUtilities.getDeepestComponentAt(content, middle.x, middle.y);

            return hit != null && SwingUtilities.isDescendingFrom(hit, band);
        });
    }

    private static boolean showing(Component component)
    {
        return Components.onTheEventThread(() -> component.isShowing() && component.getHeight() > 0);
    }

    /** A notice of this many short lines. */
    private static String lines(int count)
    {
        StringBuilder out = new StringBuilder("Line 1 of the notice");

        for (int at = 2; at <= count; at++) out.append("<br>Line ").append(at).append(" of the notice");

        return out.toString();
    }

    private static Rectangle onScreen(Component component)
    {
        return Components.onTheEventThread(() -> new Rectangle(component.getLocationOnScreen(), component.getSize()));
    }

    /** A status sentence longer than any language's: 521 pixels is English and 655 German, and this is over 900 */
    private static final String A_STATUS_LONGER_THAN_ANY_LANGUAGES = "This setup will run, with warnings.  13 of 33 stations"
        + " can be chosen in full autonomy, and the others are held back for reasons that the findings above give one at a time.";

    private static void assertNothingIsCutOffAtTheSmallestSize(boolean autonomy) throws Exception
    {
        int examined = 0;

        String was = System.getProperty("flatlaf.uiScale");

        try
        {
            // 100%, 125% and 150% - where the floor, in pixels, was short (OB-342)
            for (String scale : new String[] {"1.0", "1.25", "1.5"})
            {
                scaleTheInterface(scale);

                assertEquals(UIScale.getUserScaleFactor(), Float.parseFloat(scale), 0.001f,
                    "precondition: the interface did not take the scale " + scale + ", so nothing is asked of it");

                for (int size : new int[] {30, 46, 60})
                {
                    int[] floor = new int[2];

                    List<String> cut = cutOffAtTheSmallestSize(autonomy, size, floor);

                    // A floor the screen holds down cannot be raised, and says nothing about the floor
                    if (cut == null) continue;

                    examined++;

                    assertTrue(cut.isEmpty(), "at its smallest size - " + floor[0] + " by " + floor[1] + " pixels, at diagram"
                        + " size " + size + " and an interface scaled to " + scale + " - the " + (autonomy ? "autonomy"
                        : "track diagram") + " editor cuts off controls, and nothing in the window can bring them back (OB-342"
                        + (autonomy ? ", \"the min height of the autonomy editor window needs to be a few more pixels taller\""
                        : ", the same floor") + "): " + cut);
                }
            }
        }
        finally
        {
            // The scale the run began with, for the claims after this one
            scaleTheInterface(was);
        }

        if (examined == 0) throw new SkipException("the screen is too small for the editor's smallest size at any diagram size");
    }

    /** The look and feel at this scale; null for the machine's own. */
    private static void scaleTheInterface(String scale)
    {
        Components.run(() ->
        {
            if (scale == null) System.clearProperty("flatlaf.uiScale");
            else System.setProperty("flatlaf.uiScale", scale);

            FlatLightLaf.setup();
        });
    }

    /** The editor of the page at a diagram size, in autonomy mode when asked, in place of the one before it. */
    private static LayoutEditor builtEditor(boolean autonomy, int size) throws Exception
    {
        EditorWindow.closeAll();

        LayoutEditor built = Components.onTheEventThread(() ->
        {
            LayoutEditor made = new LayoutEditor(page, size, ui, 0);

            made.render();

            if (autonomy) made.setAutonomyMode(session);

            return made;
        });

        Components.settle();

        return built;
    }

    /**
     * What an editor's window cuts off of its controls once it is shrunk to its smallest size, each as "Cancel: 13 of 23
     * pixels high"; null where the screen, not the editor's own floor, is what held the floor down.
     *
     * @param floor receives the smallest width and height the window allowed
     */
    private static List<String> cutOffAtTheSmallestSize(final boolean autonomy, final int size, final int[] floor)
    throws Exception
    {
        LayoutEditor built = builtEditor(autonomy, size);
        final List<String> out = new ArrayList<>();
        final boolean[] heldDown = new boolean[1];

        Components.run(() ->
        {
            LayoutEditor editor = built;

            // The words are the railway's and the language's; the window is asked about the longest there could be
            if (autonomy) AutonomyEditorPanel.of(editor).getBanner().setText(A_STATUS_LONGER_THAN_ANY_LANGUAGES);

            GraphicsConfiguration screen = editor.getGraphicsConfiguration();

            Insets taskbar = Toolkit.getDefaultToolkit().getScreenInsets(screen);

            floor[0] = editor.getMinimumSize().width;
            floor[1] = editor.getMinimumSize().height;

            heldDown[0] = floor[0] >= screen.getBounds().width - taskbar.left - taskbar.right
                || floor[1] >= screen.getBounds().height - taskbar.top - taskbar.bottom;

            editor.setSize(editor.getMinimumSize());

            editor.validate();

            if (!EditorWindow.cancelButton(editor).isShowing())
            {
                out.add("precondition: Cancel is not showing, so nothing is asked of the controls");
            }

            cutOff(editor.getRootPane(), out);
        });

        return heldDown[0] ? null : out;
    }

    /**
     * Every control showing under a container, outside the scroll panes, that its ancestors clip - the window's edge among
     * them - with how much of it is missing.
     */
    private static void cutOff(Container in, List<String> out)
    {
        for (Component child : in.getComponents())
        {
            if (!child.isShowing()) continue;

            String text = child instanceof AbstractButton ? ((AbstractButton) child).getText()
                : child instanceof JLabel ? ((JLabel) child).getText() : null;

            boolean control = child instanceof AbstractButton || child instanceof JComboBox
                || (child instanceof JLabel && text != null && !text.isEmpty());

            if (control && child instanceof JComponent)
            {
                JComponent each = (JComponent) child;

                Rectangle shown = each.getVisibleRect();

                int high = each.getHeight() - shown.height;
                int wide = each.getWidth() - shown.width;

                if (high > 0 || wide > 0)
                {
                    out.add(child.getClass().getSimpleName() + (text == null ? "" : " '"
                        + (text.length() > 30 ? text.substring(0, 30) + "..." : text) + "'") + ": "
                        + (high > 0 ? high + " of " + each.getHeight() + " pixels high" : "")
                        + (high > 0 && wide > 0 ? ", " : "")
                        + (wide > 0 ? wide + " of " + each.getWidth() + " pixels wide" : ""));
                }
            }

            // The controls inside a control are its own, and a scroll pane has a way to reach what it holds
            if (child instanceof Container && !(child instanceof AbstractButton) && !(child instanceof JComboBox)
                && !(child instanceof JScrollPane))
            {
                cutOff((Container) child, out);
            }
        }
    }

    /** The gaps between one checkbox and the next under Visible Elements, top to bottom, in one editor: "A - B: n". */
    private static List<String> checkboxGaps(final boolean autonomy) throws Exception
    {
        LayoutEditor built = builtEditor(autonomy, 30);
        final List<String> out = new ArrayList<>();

        Components.run(() ->
        {
            Container pane = EditorWindow.form(built);
            JLabel heading = EditorWindow.visibleElementsHeading(built);
            Point at = SwingUtilities.convertPoint(heading.getParent(), heading.getLocation(), pane);

            List<JCheckBox> boxes = new ArrayList<>();

            checkboxes(pane, pane, at.x, at.y + heading.getHeight(), boxes);

            boxes.sort((a, b) -> Integer.compare(SwingUtilities.convertPoint(a.getParent(), a.getLocation(), pane).y,
                SwingUtilities.convertPoint(b.getParent(), b.getLocation(), pane).y));

            for (int i = 1; i < boxes.size(); i++)
            {
                JCheckBox above = boxes.get(i - 1);
                JCheckBox below = boxes.get(i);

                int gap = SwingUtilities.convertPoint(below.getParent(), below.getLocation(), pane).y
                    - (SwingUtilities.convertPoint(above.getParent(), above.getLocation(), pane).y + above.getHeight());

                // The column ends where the next control is far below it
                if (gap > 30) break;

                out.add(above.getText() + " - " + below.getText() + ": " + gap);
            }
        });

        return out;
    }

    private static void checkboxes(Container root, Container c, int x, int below, List<JCheckBox> out)
    {
        for (Component child : c.getComponents())
        {
            if (!child.isShowing()) continue;

            Point at = SwingUtilities.convertPoint(child.getParent(), child.getLocation(), root);

            if (child instanceof JCheckBox && Math.abs(at.x - x) < 40 && at.y >= below)
            {
                out.add((JCheckBox) child);
            }

            if (child instanceof Container && !(child instanceof JScrollPane))
            {
                checkboxes(root, (Container) child, x, below, out);
            }
        }
    }

    /**
     * The gap under Diagram Size (-1 where it is hidden), and under Visible Elements, in one editor.
     */
    private static int[] gaps(final boolean autonomy) throws Exception
    {
        LayoutEditor built = builtEditor(autonomy, 30);
        final int[] out = new int[2];

        Components.run(() ->
        {
            Container pane = EditorWindow.form(built);

            JLabel size = EditorWindow.diagramSizeHeading(built);

            out[0] = size.isShowing() ? gapUnder(pane, size) : -1;
            out[1] = gapUnder(pane, EditorWindow.visibleElementsHeading(built));
        });

        assertTrue(out[1] >= 0 && (autonomy || out[0] >= 0), "precondition: nothing was found under one of the"
            + " headings: " + out[0] + ", " + out[1]);

        return out;
    }

    /**
     * How far below a heading the nearest control in its column begins - a box, a list, a button, or a labeled
     * panel's first child - or -1 when there is none.
     */
    private static int gapUnder(Container pane, JLabel heading)
    {
        Point at = SwingUtilities.convertPoint(heading.getParent(), heading.getLocation(), pane);

        int bottom = at.y + heading.getHeight();

        int[] best = { Integer.MAX_VALUE };

        nearest(pane, pane, at.x, bottom, best);

        return best[0] == Integer.MAX_VALUE ? -1 : best[0] - bottom;
    }

    private static void nearest(Container root, Container c, int x, int below, int[] best)
    {
        for (Component child : c.getComponents())
        {
            if (!child.isShowing()) continue;

            Point at = SwingUtilities.convertPoint(child.getParent(), child.getLocation(), root);

            boolean control = child instanceof AbstractButton || child instanceof JComboBox
                || (child instanceof JLabel && ((JLabel) child).getText() != null && !((JLabel) child).getText().isEmpty());

            if (control && Math.abs(at.x - x) < 40 && at.y >= below && at.y < best[0]) best[0] = at.y;

            if (child instanceof Container && !(child instanceof JScrollPane)) nearest(root, (Container) child, x,
                below, best);
        }
    }
}
