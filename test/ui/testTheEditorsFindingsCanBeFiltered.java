package ui;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.Display;
import support.EditorWindow;
import support.FrozenEditor;
import support.LayoutSandbox;
import support.MainWindow;
import support.OwnClipboard;
import support.SandboxedWindow;
import support.Scenario;
import support.TestStation;

/**
 * The autonomy editor's "Things to look at" list has a filter box (FR-073).  Every claim types into the box the
 * editor mounts and reads the list the user sees; the rows and words come from the railway itself.
 *
 * @author Adam
 */
public class testTheEditorsFindingsCanBeFiltered
{
    private static final SandboxedWindow held = new SandboxedWindow();
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static LayoutSandbox sandbox;

    /** The editor a claim opened. */
    private static LayoutEditor editor;

    private static final String PAGE = "1 - Main";
    private static final String OTHER_PAGE = "2 - Bottom";

    /** Where a click on a notice copies to, through the clipboard's one door: no other program can hold it open. */
    private static Clipboard clipboard;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the autonomy editor needs a display");

        sandbox = held.hold(LayoutSandbox.open(Scenario.folderFor("live-snapshot")));
        clipboard = OwnClipboard.take();

        model = TestStation.simulatedInDebug();

        ui = held.hold(Components.onTheEventThread(TrainControlUI::new));
        SandboxedWindow.wire(ui, model);

        session = ui.getAutonomySession();

        assertNotNull(session, "no setup, so there is no editor to open");
        assertNotNull(session.getStore().getActiveConfiguration(), "no configuration, so there is no editor to open");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null) model.stop();
        }
        finally
        {
            OwnClipboard.giveBack();
            held.close();
        }
    }

    /** Whatever a claim opened, and the main window's own word that it may open another. */
    @AfterMethod(alwaysRun = true)
    public void closeTheEditors() throws Exception
    {
        EditorWindow.closeAll();
        Components.settle();
        Components.run(() -> ui.editorWindows().setEditLayoutEnabled(true));
    }

    // ---- claims

    /**
     * Typing narrows the rows to those containing the text, and each heading says how many of its rows are left.
     *
     * MUTATION: in `AutonomyEditorPanel.section`, keep every row (drop the `contains` test), or print the count
     * without "of"; this fails.
     */
    @Test
    public void testTypingNarrowsTheRowsAndTheCountsSay() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        List<String> all = rows(editor);
        String word = aWord(all, false);

        type(editor, word);

        List<String> shown = rows(editor);

        for (String row : findings(all))
        {
            assertEquals(shown.contains(row), row.toLowerCase().contains(word),
                "the row \"" + row + "\" with \"" + word + "\" typed");
        }

        for (String heading : headings(all))
        {
            int total = findings(under(all, heading)).size();
            int left = 0;

            for (String row : findings(under(all, heading))) if (row.toLowerCase().contains(word)) left++;

            if (left == 0) continue;

            assertTrue(shown.contains(headingOf(heading, left, total)),
                "the heading of " + total + " rows with " + left + " left, among " + shown);
        }

        assertTrue(findings(shown).size() < findings(all).size(), "precondition: the word narrowed nothing");
    }

    /**
     * A heading none of whose rows match goes, and the others stay.
     *
     * MUTATION: in `AutonomyEditorPanel.section`, add the heading before the empty-rows return; this fails.
     */
    @Test
    public void testAHeadingWithNoMatchesGoes() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        List<String> all = rows(editor);
        String word = aWord(all, true);

        type(editor, word);

        List<String> shown = rows(editor);
        int headingsLeft = 0;

        for (String heading : headings(all))
        {
            boolean any = false;

            for (String row : findings(under(all, heading))) any |= row.toLowerCase().contains(word);

            if (any) headingsLeft++;
        }

        assertEquals(headings(shown).size(), headingsLeft, "the headings left with \"" + word + "\" typed: " + shown);
        assertTrue(headingsLeft < headings(all).size(), "precondition: every heading had a match");
    }

    /**
     * Nothing matching says so, and capitals do not matter.
     *
     * MUTATION: drop the `findingsNoMatch` row from `showFindings` (empty list), or compare without
     * `toLowerCase`; this fails.
     */
    @Test
    public void testNothingMatchingSaysSoAndCapitalsAreIgnored() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        List<String> all = rows(editor);

        type(editor, "zzqqxx");

        List<String> shown = rows(editor);

        assertEquals(shown.size(), 1, "the list with nothing matching: " + shown);
        assertEquals(shown.get(0), I18n.f("autosetup.ui.findingsNoMatch", "zzqqxx"));

        String word = aWord(all, false);

        type(editor, word);

        List<String> lower = rows(editor);

        type(editor, word.toUpperCase());

        assertEquals(rows(editor), lower, "capitals typed");
        assertTrue(findings(lower).size() > 0, "precondition: the word matched nothing");
    }

    /**
     * The x clears the box and brings every row back.
     *
     * MUTATION: make the button's action do nothing; this fails.
     */
    @Test
    public void testTheCrossClearsTheFilter() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        List<String> all = rows(editor);

        type(editor, aWord(all, false));

        assertTrue(rows(editor).size() < all.size(), "precondition: typing narrowed nothing");

        Components.run(Components.inside(box(editor), JButton.class)::doClick);

        assertEquals(box(editor).getText(), "", "the box after the cross");
        assertEquals(rows(editor), all, "the list after the cross");
    }

    /**
     * Typing selects no row: nothing jumps or is revealed, and the clipboard keeps what it had.
     *
     * MUTATION: select a row at the end of `showFindings`; this fails.
     */
    @Test
    public void testTypingNeverSelectsNorCopiesNorJumps() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        final List<String> events = new ArrayList<>();
        AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);

        panel.setOnReveal(tile -> events.add("reveal " + tile));
        panel.setOnJumpToPage(tile -> events.add("page " + tile));
        panel.setOnJumpToNotice((tile, named) -> events.add("notice " + tile));

        String sentinel = "FR-073 sentinel " + System.nanoTime();

        clipboard.setContents(new StringSelection(sentinel), null);

        List<String> all = rows(editor);
        String word = aWord(all, false);

        for (char c : word.toCharArray()) type(editor, box(editor).getText() + c);

        assertEquals(list(editor).getSelectedIndex(), -1, "the row selected after typing");

        assertEquals(OwnClipboard.text(clipboard), sentinel, "the clipboard after typing");
        assertTrue(events.isEmpty(), "what happened while typing: " + events);
        assertTrue(findings(rows(editor)).size() > 0, "precondition: nothing was left to select");
    }

    /**
     * A click on a filtered row reaches that row's finding, the one the same row reaches unfiltered, and copies that
     * row's text (MT-767).
     *
     * MUTATION: in `section`, skip `findingTiles.add(...)` for the rows after the first; this fails.  So does dropping
     * the copy from `AutonomyEditorPanel`'s selection listener.
     */
    @Test
    public void testAClickOnAFilteredRowReachesItsFinding() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        final List<Object> reached = new ArrayList<>();
        AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);

        panel.setOnReveal(tile -> reached.add(tile));
        panel.setOnJumpToPage(tile -> reached.add(tile));
        panel.setOnJumpToNotice((tile, named) -> reached.add(tile));

        // What each row reaches with nothing typed
        Map<String, Object> expected = new LinkedHashMap<>();
        List<String> all = rows(editor);

        for (String row : findings(all))
        {
            reached.clear();

            click(editor, all.indexOf(row));

            if (reached.size() == 1) expected.put(row, reached.get(0));

            Components.run(() -> list(editor).clearSelection());
        }

        assertTrue(expected.size() >= 2, "precondition: fewer than two rows reach a square: " + all);

        String word = aWord(all, false);

        type(editor, word);

        List<String> shown = rows(editor);
        int clicked = 0;

        for (String row : findings(shown))
        {
            if (!expected.containsKey(row)) continue;

            reached.clear();

            click(editor, shown.indexOf(row));

            assertEquals(reached, Collections.singletonList(expected.get(row)),
                "the square the filtered row \"" + row + "\" reached");

            assertEquals(OwnClipboard.text(clipboard), row.trim(),
                "what a click on the filtered row \"" + row + "\" copied (MT-767)");

            clicked++;

            Components.run(() -> list(editor).clearSelection());
        }

        assertTrue(clicked > 0, "precondition: no filtered row reaches a square");
    }

    /**
     * The list is rebuilt on every refresh, and the filter is applied again; the banner counts everything.
     *
     * MUTATION: in `refresh`, fill the list without `showFindings` (the unfiltered rows), or make the banner count
     * from the filtered rows; this fails.
     */
    @Test
    public void testARebuildKeepsTheFilterAndTheBannerCountsAll() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        final AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);
        List<String> all = rows(editor);
        String banner = panel.getBanner().getText();

        type(editor, aWord(all, false));

        List<String> shown = rows(editor);

        assertEquals(panel.getBanner().getText(), banner, "the banner after typing");

        Components.run(panel::refresh);

        assertEquals(rows(editor), shown, "the list after a rebuild");
        assertEquals(panel.getBanner().getText(), banner, "the banner after a rebuild with the filter on");
    }

    /**
     * The filter stays across a page change in place and across each door that closes the editor and opens another.
     *
     * MUTATION: in `LayoutEditor`, drop `setFindingFilter(findingFilter)` (page change in place), or pass null for
     * `typed` in any of the three reopenings; this fails.
     */
    @Test
    public void testThePageChangeKeepsTheFilter() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        String word = aWord(rows(editor), false);

        type(editor, word);

        // IN PLACE
        Components.run(() -> EditorWindow.call(editor, "leaveFor", OTHER_PAGE, true));

        Components.settle();

        assertTrue(editor.isDisplayable(), "precondition: the page change closed the window");
        assertEquals(AutonomyEditorPanel.of(editor).getFindingFilter(), word, "the box after a page change in place");

        List<String> narrowed = rows(editor);

        for (String row : findings(narrowed)) assertTrue(row.toLowerCase().contains(word), row);

        // THE DOORS THAT REOPEN, all asked before one is reported
        LayoutEditor from = editor;
        StringBuilder wrong = new StringBuilder();

        for (String door : new String[] {"notice", "finding", "link"})
        {
            LayoutEditor to = throughDoor(from, door, new TileKey(PAGE, 1, 1));

            if (!word.equals(AutonomyEditorPanel.of(to).getFindingFilter()))
            {
                wrong.append(" the box after the ").append(door).append("'s door is \"")
                    .append(AutonomyEditorPanel.of(to).getFindingFilter()).append("\";");

                // So the next door is asked on its own
                type(to, word);
            }

            from = to;
        }

        assertEquals(wrong.toString(), "", "the filter \"" + word + "\" typed before the doors:");
    }

    /**
     * Closing the editor clears the filter: the next editor opens with an empty box.
     *
     * MUTATION: in `EditorWindows.openCarryingTheClick`, leave `filterCarried` set after the opening; this fails.
     */
    @Test
    public void testClosingTheEditorClearsTheFilter() throws Exception
    {
        // Opened as the main window opens it, so a closing tells it
        LayoutEditor first = openedBy(() -> ui.editorWindows().openAutonomyEditor(new TileKey(PAGE, 1, 1)), null);

        List<String> unfiltered = rows(first);

        type(first, aWord(unfiltered, false));

        // Through a door, which hands the text on; the editor it opens is the one closed
        LayoutEditor second = throughDoor(first, "notice", new TileKey(PAGE, 1, 1));

        assertTrue(!box(second).getText().isEmpty(), "precondition: the door did not carry the text");

        // By its X, so that the main window is told
        Components.run(() -> second.dispatchEvent(new WindowEvent(second, WindowEvent.WINDOW_CLOSING)));
        Components.settle();

        LayoutEditor next = openedBy(() -> ui.editorWindows().openAutonomyEditor(new TileKey(PAGE, 1, 1)), second);

        assertEquals(box(next).getText(), "", "the box of an editor opened after the first was closed");
        assertEquals(rows(next), unfiltered, "the list of an editor opened after the first was closed");
    }

    /**
     * The box leaves the keyboard with the window as every other control does: it cannot be focused until it is
     * clicked, and Escape clears it and gives the keyboard back.
     *
     * MUTATION: `setFocusable(true)` in the field's constructor, or no `letGo` on Escape; this fails.
     */
    @Test
    public void testTheBoxGivesTheKeyboardBack() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        final JTextField box = box(editor);

        assertFalse(box.isFocusable(), "the box before it is clicked");

        Components.run(() -> clickInto(box));

        assertTrue(box.isFocusable(), "the box once clicked");

        type(editor, "ab");

        Components.run(() -> press(box, KeyEvent.VK_ESCAPE, 0));

        assertEquals(box.getText(), "", "the box after Escape");
        assertFalse(box.isFocusable(), "the box after Escape");
    }

    /**
     * Control+Enter typed into the filter saves the editor once (FR-200) and closes it; plain Enter only gives the
     * keyboard back.  The save is seen by what only Save does: closing saves the setup too, but a Save that fails keeps
     * the editor open and says why.
     *
     * MUTATION: in `LayoutEditor.saveButtonActionPerformed`, close the autonomy editor without `autonomyPanel.save()`;
     * the editor closes over the failed save.  Or drop the hand-up of Control+Enter in the filter's Enter branch; the
     * editor stays open.
     */
    @Test
    public void testControlEnterInTheBoxSaves() throws Exception
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);

        final JTextField box = box(editor);

        Components.run(() -> clickInto(box));
        type(editor, "ab");

        Components.run(() -> press(box, KeyEvent.VK_ENTER, 0));
        Components.settle();

        assertTrue(editor.isDisplayable(), "plain Enter must not save");
        assertFalse(box.isFocusable(), "plain Enter gives the keyboard back");

        // Open allows writing but not replacing; a lock on top of it stops the write as well
        File setup = new File(sandbox.getFolder(), "config/autonomy/setup.json");

        assertTrue(setup.isFile(), "precondition: no setup file");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0));
            RandomAccessFile holding = new RandomAccessFile(setup, "rw");
            FileLock lock = holding.getChannel().lock())
        {
            SwingUtilities.invokeLater(() -> controlEnter(box));

            assertTrue(answering.awaitAsked(1, 8000), "a Save that failed said nothing");

            Components.settle();

            assertTrue(editor.isDisplayable(), "Control+Enter closed the editor without saving the setup");
        }

        Components.run(() -> controlEnter(box));
        Components.settle();

        assertFalse(editor.isDisplayable(), "Control+Enter in the box saves and closes the editor");
        assertFalse(box.isFocusable(), "Control+Enter gives the keyboard back");
    }

    // ---- helpers

    /** Clicks into the filter box and types Control+Enter there, on the event thread. */
    private static void controlEnter(JTextField box)
    {
        clickInto(box);
        press(box, KeyEvent.VK_ENTER, InputEvent.CTRL_MASK);
    }

    /** The mouse pressed in the box, on the event thread. */
    private static void clickInto(JTextField box)
    {
        box.dispatchEvent(new MouseEvent(box, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 2, 2, 1, false));
    }

    /** A key pressed in the box, whose character is its code (Enter, Escape), on the event thread. */
    private static void press(JTextField box, int key, int modifiers)
    {
        box.dispatchEvent(new KeyEvent(box, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), modifiers, key, (char) key));
    }

    private static JList<?> list(LayoutEditor editor)
    {
        return AutonomyPanel.part(AutonomyEditorPanel.of(editor), "findings");
    }

    private static List<String> rows(LayoutEditor editor)
    {
        return AutonomyPanel.findings(AutonomyEditorPanel.of(editor));
    }

    private static List<String> findings(List<String> rows)
    {
        List<String> out = new ArrayList<>();

        for (String row : rows) if (row.startsWith("   ")) out.add(row);

        return out;
    }

    private static List<String> headings(List<String> rows)
    {
        List<String> out = new ArrayList<>();

        for (String row : rows) if (!row.startsWith("   ")) out.add(row);

        return out;
    }

    /** The finding rows under one heading. */
    private static List<String> under(List<String> rows, String heading)
    {
        List<String> out = new ArrayList<>();
        boolean in = false;

        for (String row : rows)
        {
            if (!row.startsWith("   ")) in = row.equals(heading);
            else if (in) out.add(row);
        }

        return out;
    }

    /** The heading text of a filtered section, by whichever key the unfiltered heading was built from. */
    private static String headingOf(String unfiltered, int left, int total)
    {
        String[] keys = {"Errors", "WarningsShort", "Notices"};

        for (String key : keys)
        {
            if (unfiltered.equals(I18n.f("autosetup.ui.heading" + key, total)))
            {
                return I18n.f("autosetup.ui.heading" + key + "Of", left, total);
            }
        }

        throw new AssertionError("precondition: not a heading: " + unfiltered);
    }

    /**
     * A word out of the rows that matches some finding rows but not all; with {@code oneHeading}, one that also
     * leaves a whole heading without a match.
     */
    private static String aWord(List<String> all, boolean oneHeading)
    {
        List<String> found = findings(all);

        for (String row : found)
        {
            for (String word : row.toLowerCase().split("[^a-z0-9]+"))
            {
                // Letters only, so capitals can differ
                if (!word.matches("[a-z]{4,}")) continue;

                int matches = 0;
                Set<String> sections = new HashSet<>();

                for (String heading : headings(all))
                {
                    for (String each : findings(under(all, heading)))
                    {
                        if (each.toLowerCase().contains(word))
                        {
                            matches++;
                            sections.add(heading);
                        }
                    }
                }

                if (matches == 0 || matches == found.size()) continue;

                if (oneHeading && sections.size() == headings(all).size()) continue;

                return word;
            }
        }

        throw new AssertionError("precondition: no word narrows the rows" + (oneHeading ? " and drops a heading" : "")
            + ": " + all);
    }

    private static JTextField box(LayoutEditor editor)
    {
        return Components.inside(AutonomyEditorPanel.of(editor).getFindingsBox(), JTextField.class);
    }

    /** Typing: the text set in the box, as the document sees it. */
    private static void type(LayoutEditor editor, String text) throws Exception
    {
        final JTextField box = box(editor);

        assertNotNull(box, "the filter box");

        Components.run(() -> box.setText(text));
    }

    /** A click on a row of the list: its selection changes. */
    private static void click(LayoutEditor editor, int row) throws Exception
    {
        Components.run(() -> list(editor).setSelectedIndex(row));
    }

    /** The editor that opens when the panel sends the user to a square through one of its three doors, by its name. */
    private static LayoutEditor throughDoor(LayoutEditor from, String door, TileKey tile) throws Exception
    {
        LayoutEditor opened = openedBy(() ->
        {
            AutonomyEditorPanel panel = AutonomyEditorPanel.of(from);

            if ("finding".equals(door)) AutonomyPanel.<Consumer<TileKey>>part(panel, "onJumpToPage").accept(tile);
            else if ("notice".equals(door)) AutonomyPanel.<BiConsumer<TileKey, List<TileKey>>>part(panel, "onJumpToNotice")
                .accept(tile, new ArrayList<TileKey>());
            else from.jumpToSquare(tile);
        }, from);

        assertFalse(from.isDisplayable(), "precondition: the " + door + "'s door did not close the window it left");

        return opened;
    }

    /** The editor the main window shows once {@code opening} has run, a different window from {@code not}. */
    private static LayoutEditor openedBy(Runnable opening, LayoutEditor not) throws Exception
    {
        Components.run(() ->
        {
            ui.editorWindows().setEditLayoutEnabled(true);
            opening.run();
        });

        boolean came = Components.waitFor(() ->
        {
            LayoutEditor now = MainWindow.openEditor(ui);

            return now != null && now != not && now.isDisplayable() && now.isAutonomyMode() && AutonomyEditorPanel.of(now) != null;
        }, 20000);

        assertTrue(came, "precondition: no autonomy editor was opened");

        Components.settle();

        return MainWindow.openEditor(ui);
    }
}
