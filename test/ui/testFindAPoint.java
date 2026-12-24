package ui;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.swing.AbstractButton;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.Keys;
import support.OwnClipboard;
import support.Questions;
import support.Reflect;

/**
 * Find a Point... on the autonomy editor's Tools menu, and Control+F (FR-055), and a finding that names a point on
 * another page.  Every claim opens the editor as the main window does, presses the real key or menu item, answers the
 * real prompt, and reads what the user would see: the page that opened, the square outlined and flashed.
 *
 * @author Adam
 */
public class testFindAPoint extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";
    private static final String OTHER_PAGE = "2 - Bottom";

    private static final String HERE = "Qx Here Siding";
    private static final String THERE = "Qx There Siding";
    private static final String TWIN = "Qx Twin";

    private static TileKey here;
    private static TileKey there;
    private static TileKey twinHere;
    private static TileKey twinThere;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        OwnClipboard.take();

        use(FrozenEditor.window("live-snapshot"), "no setup, so there is no editor to open");

        List<TileKey> onMain = new ArrayList<>();
        List<TileKey> onOther = new ArrayList<>();

        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            if (PAGE.equals(tile.getPage())) onMain.add(tile);
            else if (OTHER_PAGE.equals(tile.getPage())) onOther.add(tile);
        }

        assertTrue(onMain.size() >= 2 && onOther.size() >= 2, "precondition: the layout has fewer than two points on a"
            + " page: " + onMain.size() + " and " + onOther.size());

        here = onMain.get(0);
        twinHere = onMain.get(1);
        there = onOther.get(0);
        twinThere = onOther.get(1);

        nameThePoints(session);
    }

    private static void nameThePoints(AutonomySession in)
    {
        Components.run(() ->
        {
            in.getStore().setPointName(here, HERE);
            in.getStore().setPointName(twinHere, TWIN);
            in.getStore().setPointName(there, THERE);
            in.getStore().setPointName(twinThere, TWIN);
        });
    }

    /** The points' names back, in an open editor's setup first: with nothing unsaved it closes without asking. */
    @AfterMethod(alwaysRun = true)
    public void putItBack() throws Exception
    {
        if (session == null) return;

        for (LayoutEditor open : EditorWindow.editors())
        {
            if (open.isAutonomyMode()) nameThePoints(setupOf(open));
        }

        closeThem();
        nameThePoints(session);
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
            OwnClipboard.giveBack();
        }
    }

    // ---- claims

    /**
     * Control+F opens a prompt over the editor listing every named point of every page, each with its page; two points
     * with one name are both there; typing narrows the list with capitals ignored; nothing matching says so.
     *
     * MUTATION: in `FindAPointPrompt.narrow`, compare `entry.name.contains(wanted)` without `toLowerCase`; this fails.
     */
    @Test
    public void testControlFListsEveryNamedPointAndTypingNarrowsIt() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        JDialog prompt = pressControlF(editor);

        assertSame(prompt.getOwner(), editor, "the prompt does not hang off the editor window");

        List<String> rows = rows(prompt);

        assertTrue(rows.contains(rowOf(HERE, here)), "the point on this page is not listed: " + rows);
        assertTrue(rows.contains(rowOf(THERE, there)), "the point on the other page is not listed: " + rows);
        assertTrue(rows.contains(rowOf(TWIN, twinHere)) && rows.contains(rowOf(TWIN, twinThere)),
            "the two points called alike are not both listed, each with its page: " + rows);

        assertEquals(rows.size(), session.getStore().getNamedTiles().size(), "an unnamed point is listed, or a named"
            + " one is missing: " + rows);

        type(prompt, "qX tHeRe");

        assertEquals(rows(prompt), Arrays.asList(rowOf(THERE, there)), "the list typed to \"qX tHeRe\"");

        type(prompt, "zzqqxx");

        assertTrue(rows(prompt).isEmpty(), "rows are left for a name nothing matches");
        assertEquals(statusOf(prompt), I18n.f("layout.ui.findPointNoMatch", "zzqqxx"), "the empty state");

        // Enter with nothing to choose does nothing at all
        Keys.press(boxOf(prompt), KeyEvent.VK_ENTER);

        assertTrue(prompt.isShowing(), "Enter with nothing chosen closed the prompt");

        // Escape cancels
        Keys.press(boxOf(prompt), KeyEvent.VK_ESCAPE);

        assertFalse(prompt.isShowing(), "Escape did not close the prompt");
        assertTrue(editor.isShowing(), "Escape closed the editor too");
    }

    /**
     * The prompt reads the points when it is used, not as it opened: a point renamed while it is open is found by its
     * new name and no longer by its old one, and choosing the old row goes nowhere.
     *
     * MUTATION: have `FindAPointPrompt` keep the points it opened with, and this fails.
     */
    @Test
    public void testThePromptReadsThePointsWhenItIsUsed() throws Exception
    {
        String renamed = "Qx Renamed Siding";
        LayoutEditor editor = anAutonomyEditor(PAGE);

        JDialog prompt = pressControlF(editor);

        type(prompt, "qx here");

        assertEquals(rows(prompt), Arrays.asList(rowOf(HERE, here)), "precondition: the list typed to \"qx here\"");

        Components.run(() -> setupOf(editor).getStore().setPointName(here, renamed));

        // Enter on the row read before the rename: the prompt reads again rather than go to a name now gone
        Keys.press(boxOf(prompt), KeyEvent.VK_ENTER);

        assertTrue(prompt.isShowing(), "Enter went to a point by the name it no longer has");
        assertTrue(rows(prompt).isEmpty(), "the old name is still listed: " + rows(prompt));

        type(prompt, "renamed");

        assertEquals(rows(prompt), Arrays.asList(rowOf(renamed, here)), "the new name is not found");
    }

    /**
     * The points are listed by their letters, as Sort Pages orders pages (`Util.byLetters`): a space counts, so "Main
     * Yard" comes before "Mainline", and "\u00d6lberg" sorts among the O's, before "Zebra", on a machine set to Swedish too.
     *
     * MUTATION: compare the names with `compareToIgnoreCase` in `FindAPointPrompt.narrow`, and this fails.
     */
    @Test
    public void testThePointsAreListedByTheirLetters() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);
        Locale was = Locale.getDefault();

        try
        {
            Locale.setDefault(new Locale("sv"));

            Components.run(() ->
            {
                AutonomyCompanionStore names = setupOf(editor).getStore();

                names.setPointName(twinThere, "Qy Zebra");
                names.setPointName(here, "Qy Mainline");
                names.setPointName(there, "Qy \u00d6lberg");
                names.setPointName(twinHere, "Qy Main Yard");
            });

            JDialog prompt = pressControlF(editor);

            type(prompt, "qy");

            assertEquals(rows(prompt), Arrays.asList(rowOf("Qy Main Yard", twinHere), rowOf("Qy Mainline", here),
                rowOf("Qy \u00d6lberg", there), rowOf("Qy Zebra", twinThere)), "the points are not in their letters' order");
        }
        finally
        {
            Locale.setDefault(was);
        }
    }

    /**
     * Choosing a point on another page opens that page's editor with the square outlined and flashing.
     *
     * MUTATION: in `LayoutEditor.findAPoint`, call `autonomyPanel.outlineTheNotice(tile, null)` in place of `goToNotice`,
     * and this fails (no page opens).  MUTATION: in `LayoutEditor.reveal`, make the wait for the square's picture never
     * happen (`false && tried < REVEAL_TRIES`), and the flash assertion fails: a freshly opened editor has no picture
     * on the square yet.
     */
    @Test
    public void testChoosingAPointOnAnotherPageOpensItAndHighlightsIt() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        JDialog prompt = pressControlF(editor);

        type(prompt, THERE.toLowerCase());
        Keys.press(boxOf(prompt), KeyEvent.VK_ENTER);

        LayoutEditor opened = editorAfterTheSwitch(OTHER_PAGE, there);

        assertFalse(editor.isDisplayable(), "the editor on the first page is still there");
        assertHighlighted(opened, there, prompt);
    }

    /**
     * Control+F to a point on another page, with unsaved work in the editor, asks the page switch's question first, as a
     * link's other end does: Cancel stays on the page with the work, Discard throws it away and goes (FR-055).
     *
     * MUTATION: leave `settleUnsavedWork` out of the editor's `onJumpToNotice`, and the jump goes without asking.
     */
    @Test(timeOut = 180000)
    public void testControlFToAnotherPageAsksAboutUnsavedWork() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        renameTwinHere(editor);

        JDialog prompt = pressControlF(editor);

        type(prompt, THERE.toLowerCase());

        try (Answering answering = Answering.start(m -> Answering.press(
            I18n.t("layout.ui.switchCancel"))))
        {
            Keys.press(boxOf(prompt), KeyEvent.VK_ENTER);

            Components.settle();

            assertEquals(answering.asked(), Arrays.asList(I18n.t("layout.ui.confirmSwitchWithUnsavedWork")),
                "Control+F to another page did not ask the page switch's question about the unsaved work");
        }

        assertTrue(editor.isDisplayable() && editor == EditorWindow.editorOn(PAGE), "Cancel left the page");
        assertEquals(nameOfTwinHere(), "Qx Edited", "Cancel threw the work away");

        prompt = pressControlF(editor);

        type(prompt, THERE.toLowerCase());

        try (Answering answering = Answering.start(m -> Answering.press(
            I18n.t("layout.ui.switchDiscard"))))
        {
            Keys.press(boxOf(prompt), KeyEvent.VK_ENTER);

            editorAfterTheSwitch(OTHER_PAGE, there);
        }

        assertEquals(nameOfTwinHere(), TWIN, "Discard kept the work done before the jump");
    }

    /**
     * A finding clicked on another page asks the same question before the editor goes (FR-055): Discard throws the
     * work away, where the jump used to write it out of Cancel's reach.
     *
     * MUTATION: leave `settleUnsavedWork` out of the editor's `onJumpToNotice`, and the rename is kept unasked.
     */
    @Test(timeOut = 180000)
    public void testAFindingOnAnotherPageAsksAboutUnsavedWork() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        renameTwinHere(editor);

        AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);

        JList<?> findings = oneFindingAbout(panel, null);

        try (Answering answering = Answering.start(m -> Answering.press(
            I18n.t("layout.ui.switchDiscard"))))
        {
            // Posted: the question it asks is modal
            SwingUtilities.invokeLater(() -> findings.setSelectedIndex(0));

            editorAfterTheSwitch(OTHER_PAGE, there);

            assertEquals(answering.asked(), Arrays.asList(I18n.t("layout.ui.confirmSwitchWithUnsavedWork")),
                "a finding on another page did not ask the page switch's question about the unsaved work");
        }

        assertEquals(nameOfTwinHere(), TWIN, "Discard kept the work done before the jump");
    }

    /** Makes the findings list one row about the other page's point, naming these squares beside it; the list. */
    private static JList<?> oneFindingAbout(AutonomyEditorPanel panel, final List<TileKey> named)
    {
        return Components.onTheEventThread(() ->
        {
            // One list for the words and one each for what a row is about, as `AutonomyEditorPanel` keeps them
            DefaultListModel<String> rows = AutonomyPanel.part(panel, "findingsModel");
            List<TileKey> tiles = AutonomyPanel.part(panel, "findingTiles");
            List<List<TileKey>> related = AutonomyPanel.part(panel, "findingRelated");
            List<Object> severity = AutonomyPanel.part(panel, "findingSeverity");

            rows.clear();
            tiles.clear();
            related.clear();
            severity.clear();

            rows.addElement("a finding on another page");
            tiles.add(there);
            related.add(named);
            severity.add(null);

            return (JList<?>) panel.getFindingsPanel().getViewport().getView();
        });
    }

    /** Renames a point on the first page through the store, as unsaved work in this editor. */
    private static void renameTwinHere(LayoutEditor editor) throws Exception
    {
        Components.run(() -> session.getStore().setPointName(twinHere, "Qx Edited"));

        assertTrue(EditorWindow.hasUnsavedAutonomyWork(editor), "precondition: the rename is not unsaved work in the editor");
    }

    private static String nameOfTwinHere()
    {
        return Components.onTheEventThread(() -> session.getStore().getPointName(twinHere));
    }

    /**
     * A double-click chooses too, and a point on the page being edited is outlined without the window reopening.
     *
     * MUTATION: in `FindAPointPrompt`'s mouse listener, require three clicks (`e.getClickCount() < 3`); this fails.
     */
    @Test
    public void testDoubleClickChoosesAPointOnThisPageWithoutReopening() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        JDialog prompt = pressControlF(editor);

        type(prompt, HERE);

        JList<?> list = Components.find(prompt, JList.class, null);

        Components.run(() ->
        {
            Rectangle row = list.getCellBounds(0, 0);
            Point at = new Point(row.x + 5, row.y + 5);

            for (int count = 1; count <= 2; count++)
            {
                list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(), 0, at.x, at.y, count, false));
            }
        });

        Components.settle();

        assertTrue(editor.isDisplayable() && editor.isShowing(), "the window went for a point on its own page");
        assertHighlighted(editor, here, prompt);
    }

    /**
     * Find a Point... is a Tools item in the autonomy editor, shown with its shortcut named, and in the Track Diagram
     * editor it is not shown at all (the Tools menu has no stray separator either), and Control+F does nothing there.
     * Switching the open editor between the two modes shows and hides it again.
     *
     * MUTATION: in `LayoutEditor.refreshFindPointItem`, `findPointItem.setVisible(true)`; this fails.
     */
    @Test
    public void testTrackDiagramModeHidesItAndControlFDoesNothing() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        JMenuItem item = findItemOf(editor);

        assertTrue(item.isEnabled() && item.isVisible(), "Find a Point... is not shown in the autonomy editor");
        assertSame(item.getAccelerator(), LayoutEditor.FIND_A_POINT_KEY, "Find a Point... does not show its key");

        // Opened by the menu as well as by the key
        Components.run(() -> item.doClick());

        Components.settle();

        JDialog byMenu = aPrompt();

        assertNotNull(byMenu, "the menu item opened no prompt");

        Keys.press(boxOf(byMenu), KeyEvent.VK_ESCAPE);

        LayoutEditor track = aTrackEditor(PAGE);

        assertFalse(findItemOf(track).isVisible(), "Find a Point... is shown in the Track Diagram editor");
        assertFalse(lastToolsItemIsASeparator(track), "the Tools menu ends in a separator");

        Keys.press(track, KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK);

        assertNull(aPrompt(), "Control+F opened the prompt in the Track Diagram editor");
    }

    /**
     * A finding that names a point on another page opens that page and outlines the point after the window switch.
     *
     * MUTATION: in `EditorWindows.openLayoutEditor`, leave out the `outlineTheNotice` call, and this fails; with
     * `LayoutEditor.reveal`'s wait for the square's picture removed, the flash assertion fails (the outline alone
     * survived the switch before FR-055).
     */
    @Test
    public void testAFindingOnAnotherPageHighlightsItAfterTheSwitch() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);

        // A finding row naming the other page's point and a neighbor, in the list the user clicks
        JList<?> findings = oneFindingAbout(panel, Arrays.asList(twinThere));

        Components.run(() -> findings.setSelectedIndex(0));

        LayoutEditor opened = editorAfterTheSwitch(OTHER_PAGE, there);

        assertFalse(editor.isDisplayable(), "the editor on the first page is still there");
        assertTrue(AutonomyEditorPanel.of(opened).isOutlined(there), "the finding's point is not outlined after the switch");
        assertTrue(AutonomyEditorPanel.of(opened).isOutlined(twinThere), "the finding's other square is not outlined");
        assertTrue(isFlashing(opened, there), "the finding's point is not flashing after the switch");
    }

    // ---- helpers

    /** Closes every editor by its X, as the user does, so the main window is told and opens the next. */
    private static void closeThem() throws Exception
    {
        for (LayoutEditor editor : EditorWindow.editors())
        {
            Components.run(() ->
            {
                editor.dispatchEvent(new WindowEvent(editor, WindowEvent.WINDOW_CLOSING));
            });
        }

        Components.waitFor(() -> EditorWindow.editors().isEmpty(), 5000);
        Components.settle();
    }

    /** The setup this editor works on, which it copied as it opened. */
    private static AutonomySession setupOf(LayoutEditor editor)
    {
        return AutonomyPanel.part(AutonomyPanel.in(editor), "session");
    }

    /** Opens the autonomy editor as the main window's Edit does, and waits for its build. */
    private static LayoutEditor anAutonomyEditor(String page) throws Exception
    {
        closeThem();

        Components.run(() -> ui.openLayoutEditor(page, Boolean.TRUE, null));

        assertTrue(Components.waitFor(() -> editorReady(page), 15000), "the autonomy editor on " + page
            + " did not open: " + EditorWindow.titles());

        return EditorWindow.editorOn(page);
    }

    private static LayoutEditor aTrackEditor(String page) throws Exception
    {
        closeThem();

        Components.run(() -> ui.openLayoutEditor(page, Boolean.FALSE, null));

        assertTrue(Components.waitFor(() -> EditorWindow.editorOn(page) != null
            && EditorWindow.editorOn(page).getJMenuBar() != null, 15000), "the track editor did not open: "
            + EditorWindow.titles());

        Components.settle();

        return EditorWindow.editorOn(page);
    }

    private static boolean editorReady(String page)
    {
        LayoutEditor editor = EditorWindow.editorOn(page);

        return editor != null && editor.isAutonomyMode() && editor.getJMenuBar() != null;
    }

    /** The editor the main window opened on a page after a jump, once it is built and has outlined the square. */
    private static LayoutEditor editorAfterTheSwitch(String page, TileKey outlined) throws Exception
    {
        assertTrue(Components.waitFor(() -> editorReady(page)
            && AutonomyEditorPanel.of(EditorWindow.editorOn(page)).isOutlined(outlined), 15000),
            "no editor opened on " + page + " with the square outlined: " + EditorWindow.titles());

        return EditorWindow.editorOn(page);
    }

    private static boolean isFlashing(LayoutEditor editor, TileKey tile) throws Exception
    {
        // The flash is the editor's own work after the switch, posted behind the build; a moment, not instantly
        return Components.waitFor(() ->
        {
            LayoutLabel label = EditorWindow.square(editor, tile.getX(), tile.getY());

            return label != null && Components.onTheEventThread(label::isFlashOutstanding);
        }, 1500);
    }

    /** Whether the last shown part of the Tools menu is a separator, which would hang under nothing. */
    private static boolean lastToolsItemIsASeparator(LayoutEditor editor) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            Component[] parts = editor.getJMenuBar().getMenu(0).getMenuComponents();

            for (int i = parts.length - 1; i >= 0; i--)
            {
                if (parts[i].isVisible()) return parts[i] instanceof JSeparator;
            }

            return false;
        });
    }

    /**
     * Switching an open editor between the modes shows Find a Point... in autonomy mode and hides it in Track Diagram
     * mode, with the Tools menu built once.
     *
     * MUTATION: leave `refreshFindPointItem` out of `setAutonomyMode` and this fails.
     */
    @Test
    public void testSwitchingModesShowsAndHidesIt() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        JMenuItem item = findItemOf(editor);

        Components.press(Components.withText(editor, I18n.t("layout.ui.sidebarTrack")));
        Components.waitFor(() -> !editor.isAutonomyMode(), 15000);
        Components.settle();

        assertFalse(findItemOf(editor).isVisible(), "still shown after switching to Track Diagram mode");

        Components.press(Components.withText(editor, I18n.t("layout.ui.sidebarAutonomy")));
        Components.waitFor(() -> editor.isAutonomyMode(), 15000);
        Components.settle();

        assertTrue(findItemOf(editor).isVisible(), "not shown again after switching back");
    }

    /**
     * Find a Point... shows the editor's own Control+F on its right and its tooltip keeps only
     * its sentence; the menu binds the key to nothing, so Control+F runs Find a Point once, through the editor's key
     * handler, which still opens the prompt.
     *
     * MUTATION: drop the "none" binding in `ControlHints.showShortcut`, and the menu bar clicks the item on Control+F.
     */
    @Test
    public void testTheItemShowsTheKeyAndBindsNothing() throws Exception
    {
        LayoutEditor editor = anAutonomyEditor(PAGE);

        JMenuItem item = findItemOf(editor);

        assertSame(item.getAccelerator(), LayoutEditor.FIND_A_POINT_KEY, "the item does not show the key the"
            + " editor acts on");

        assertEquals(item.getToolTipText(), I18n.t("layout.ui.tooltipFindAPoint"), "the tooltip is not its sentence");

        // What the window's key handling asks of its menu bar for a key no component took (Swing's
        // KeyboardManager), asked directly; the item's own handler is taken off first, so the mutation opens nothing.
        Method bindings = Reflect.method(JMenuBar.class, "processKeyBinding", KeyStroke.class, KeyEvent.class,
            int.class, boolean.class);

        int[] clicked = new int[1];

        Components.run(() ->
        {
            ActionListener[] own = item.getActionListeners();
            ActionListener counting = e -> clicked[0]++;

            for (ActionListener each : own) item.removeActionListener(each);

            item.addActionListener(counting);

            bindings.invoke(editor.getJMenuBar(), LayoutEditor.FIND_A_POINT_KEY, new KeyEvent(editor.getRootPane(),
                KeyEvent.KEY_PRESSED, System.currentTimeMillis(), InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_F,
                KeyEvent.CHAR_UNDEFINED), JComponent.WHEN_IN_FOCUSED_WINDOW, true);

            item.removeActionListener(counting);

            for (ActionListener each : own) item.addActionListener(each);
        });

        assertEquals(clicked[0], 0, "the menu acted on Control+F itself: with the editor's handler, it acts twice");

        Keys.press(boxOf(pressControlF(editor)), KeyEvent.VK_ESCAPE);
    }

    /** Find a Point... on this editor's Tools menu, shown or not. */
    private static JMenuItem findItemOf(LayoutEditor editor)
    {
        AbstractButton item = Components.withText(editor.getJMenuBar().getMenu(0), I18n.t("layout.ui.menuFindAPoint"));

        if (item == null) throw new AssertionError("no Find a Point... on the Tools menu");

        return (JMenuItem) item;
    }

    /** The Control+F the user presses; the prompt it opens. */
    private static JDialog pressControlF(LayoutEditor editor) throws Exception
    {
        Keys.press(editor, KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK);

        assertTrue(Components.waitFor(() -> aPrompt() != null, 5000), "Control+F opened no prompt");

        return aPrompt();
    }

    /** The prompt on the screen, or null. */
    private static JDialog aPrompt()
    {
        return Questions.titled(I18n.t("layout.ui.findPointTitle"));
    }

    private static JTextField boxOf(JDialog prompt)
    {
        return Components.find(prompt, JTextField.class, null);
    }

    private static void type(JDialog prompt, final String text)
    {
        JTextField box = boxOf(prompt);

        Components.run(() -> box.setText(text));

        Components.settle();
    }

    /** What the user chose is drawn outlined and flashing in the window that shows its page, and the prompt is gone. */
    private static void assertHighlighted(LayoutEditor shown, TileKey tile, JDialog prompt) throws Exception
    {
        assertTrue(AutonomyEditorPanel.of(shown).isOutlined(tile), "the chosen point is not outlined");
        assertTrue(isFlashing(shown, tile), "the chosen point is not flashing");
        assertFalse(prompt.isShowing(), "the prompt is still up");
    }

    private static List<String> rows(JDialog prompt)
    {
        JList<?> list = Components.find(prompt, JList.class, null);

        return Components.onTheEventThread(() -> IntStream.range(0, list.getModel().getSize())
            .mapToObj(i -> String.valueOf(list.getModel().getElementAt(i))).collect(Collectors.toList()));
    }

    private static String statusOf(JDialog prompt)
    {
        List<JLabel> labels = Components.all(prompt.getContentPane(), JLabel.class, null);

        return labels.get(labels.size() - 1).getText();
    }

    private static String rowOf(String name, TileKey tile)
    {
        return I18n.f("layout.ui.findPointRow", name, tile.getPage());
    }
}
