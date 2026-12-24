package ui;

import java.awt.Component;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.HoverTooltips;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveKeyboardPages;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Keys;
import support.MainWindow;
import support.Mouse;
import support.OwnClipboard;
import support.Reflect;
import support.WireRecorder;
import support.WireRecorder.Sent;

/**
 * The locomotive mapping pages and the doors a locomotive's key opens, used as the operator uses them.
 *
 * The pages: the Prev and Next buttons and their keys, and the page menu's Copy, Paste and Reset Mappings with their
 * questions.  The doors: the notes, Find Similar Locomotives, the name and address, Delete from Database, and the
 * function and speed presets, reached by their shortcuts or the key's right-click menu.  Each claim asserts what the
 * pages hold, what the locomotive database now says, or what reached the railway.
 *
 * MUTATION: each claim names the change to the program that turns it red.
 *
 * @author Adam
 */
public class testMappingPagesAndLocomotiveDoors
{
    private static final String ONE = "P6 pages one";
    private static final String TWO = "P6 pages two";
    private static final String THREE = "P6 pages three";
    private static final String PLAIN = "P6 pages plain";
    private static final String DOOMED = "P6 pages doomed";
    private static final String RENAMED = "P6 pages renamed";

    private static final String[] NAMES = {ONE, TWO, THREE, PLAIN, DOOMED, RENAMED, RENAMED + " was"};

    /** No real railway calls itself this, so Find Similar can find only these. */
    private static final String RAILWAY = "P6 Test Railway";

    private static final long WAIT = 5000;

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static WireRecorder wire;

    private static MarklinLocomotive one;
    private static MarklinLocomotive two;
    private static MarklinLocomotive three;
    private static MarklinLocomotive plain;

    /** Two pages of our own at the end, so nothing of the operator's is in the way. */
    private static int pageP;
    private static int pageQ;

    /** Hide Hover Tooltips as the copied preferences had it, put back after. */
    private static String tipsWere;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the pages are on a window");

        OwnClipboard.take();

        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulatedWithWindowInDebug();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window");

        // The key menu's keys are read while it is open, where a tick of Hide Hover Tooltips (FR-199) hides them.
        tipsWere = TrainControlUI.getPrefs().get(HoverTooltips.PREF, null);

        TrainControlUI.getPrefs().putBoolean(HoverTooltips.PREF, false);

        Components.settle();

        wire = WireRecorder.open();

        for (String name : NAMES)
        {
            if (model.getLocByName(name) != null) model.deleteLoc(name);
        }

        one = model.newMFXLocomotive(ONE, 3201);
        two = model.newMFXLocomotive(TWO, 3202);
        three = model.newMFXLocomotive(THREE, 3203);
        plain = model.newMFXLocomotive(PLAIN, 3204);

        // Two new, empty pages at the end
        for (int add = 0; add < 2; add++)
        {
            Components.onTheEventThread(() ->
            {
                ui.locMappingPages().addLocMappingPage(ui);

                return null;
            });
        }

        pageQ = ui.getNumLocMappings();
        pageP = pageQ - 1;

        assertTrue(pageP >= 2, "precondition: there are not three pages");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (wire != null) wire.close();

            if (model != null)
            {
                for (String name : NAMES)
                {
                    if (model.getLocByName(name) != null) model.deleteLoc(name);
                }
            }

            if (ui != null)
            {
                final TrainControlUI closing = ui;

                SwingUtilities.invokeAndWait(() ->
                {
                    Reflect.call(TrainControlUI.class, closing, "stopDrivingTrainsFromTheWholeWindow");
                    closing.dispose();
                });
            }

            if (model != null) model.stop();
        }
        finally
        {
            if (tipsWere == null) TrainControlUI.getPrefs().remove(HoverTooltips.PREF);
            else TrainControlUI.getPrefs().put(HoverTooltips.PREF, tipsWere);

            if (sandbox != null) sandbox.close();

            OwnClipboard.giveBack();
        }
    }

    /**
     * Page P holds one on A and two on S; page Q holds three on A and nothing on S; page P is showing, with A chosen.
     */
    @BeforeMethod
    public void lay() throws Exception
    {
        support.SettingsWindow.closeIfOpen();
        closeStrayDialogs();

        one.setStructuredNotes(1950, 1970, RAILWAY, "");
        two.setStructuredNotes(1960, 1980, RAILWAY, "");
        three.setStructuredNotes(1990, 2000, RAILWAY, "");
        plain.setStructuredNotes(0, 0, "", "");

        for (MarklinLocomotive loc : new MarklinLocomotive[] {one, two, three, plain})
        {
            loc.setSpeed(0);
            loc.functionsOff();
        }

        turnTo(pageQ);

        // What Map to Page left on its other keys goes too
        Components.onTheEventThread(() -> Reflect.call(LocomotiveKeyboardPages.class, ui.locMappingPages(),
            "doClearCurrentPage"));

        setKey(KeyEvent.VK_A, three);
        setKey(KeyEvent.VK_S, null);

        turnTo(pageP);
        setKey(KeyEvent.VK_S, two);
        setKey(KeyEvent.VK_A, one);

        assertTrue(waitFor(() -> ui.getActiveLoc() == one), "precondition: A does not show the first train");
    }

    // Turning the page

    /**
     * Next shows the next page, whose A drives that page's train; Prev turns back, and A drives the first page's again.
     *
     * MUTATION: `locMappingNumber - 1` in `NextLocMappingActionPerformed`, and this fails.
     */
    @Test
    public void testNextAndPrevTurnThePage() throws Exception
    {
        JButton next = (JButton) MainWindow.part(ui, "NextLocMapping");
        JButton prev = (JButton) MainWindow.part(ui, "PrevLocMapping");

        assertTrue(next.isEnabled(), "precondition: Next is greyed on a page that has one after it");

        Components.onTheEventThread(() ->
        {
            next.doClick();

            return null;
        });

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == pageQ), "Next did not turn to the next page");
        assertEquals(tabs().getSelectedIndex(), pageQ - 1, "Next turned the page and the page tabs did not follow");

        Keys.press(keyboard(), KeyEvent.VK_A);

        assertTrue(waitFor(() -> ui.getActiveLoc() == three), "after Next, A did not drive the next page's train");

        assertFalse(next.isEnabled(), "Next is still lit on the last page");

        Components.onTheEventThread(() ->
        {
            prev.doClick();

            return null;
        });

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == pageP), "Prev did not turn back");

        Keys.press(keyboard(), KeyEvent.VK_A);

        assertTrue(waitFor(() -> ui.getActiveLoc() == one), "after Prev, A did not drive the first page's train again");
    }

    /**
     * Full stop and comma turn a page forward and back; with Alt, they go to the last page and the first.
     *
     * MUTATION: `switchLocMapping(1)` in the "last locomotive page" row of `TrainControlUI.KeyShortcuts`, and this fails.
     */
    @Test
    public void testThePageKeysTurnThePage() throws Exception
    {
        Keys.press(keyboard(), KeyEvent.VK_PERIOD);

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == pageQ), "full stop did not turn to the next page");

        Keys.press(keyboard(), KeyEvent.VK_COMMA);

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == pageP), "comma did not turn back a page");

        Keys.press(keyboard(), KeyEvent.VK_COMMA, InputEvent.ALT_DOWN_MASK);

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == 1), "Alt+comma did not go to the first page");

        Keys.press(keyboard(), KeyEvent.VK_PERIOD, InputEvent.ALT_DOWN_MASK);

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == ui.getNumLocMappings()),
            "Alt+full stop did not go to the last page");

        Keys.press(keyboard(), KeyEvent.VK_LEFT, InputEvent.ALT_DOWN_MASK);

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == pageP), "Alt+Left did not turn back a page");

        Keys.press(keyboard(), KeyEvent.VK_RIGHT, InputEvent.ALT_DOWN_MASK);

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == pageQ), "Alt+Right did not turn to the next page");
    }

    /**
     * A page turn by its tab runs `repaintMappings` once and paints the names that change in one pass, from one place:
     * two names go to "---" and come back, so both of its ways of setting a name are seen.
     *
     * MUTATION: put back the `repaintMappings()` after `switchLocMapping` in the page tabs' listener, and this fails (2
     * runs).  Each of `showKeyName`'s caret policy, `viewToModel` and `LocContainer.repaint()` dropped fails it too: the
     * caret's later repaint and the scroll range the paint changes each paint the names again, and without the one
     * repaint each name is its own place.
     */
    @Test
    public void testAPageTurnPaintsItsNamesOnce() throws Exception
    {
        setKey(KeyEvent.VK_D, plain);

        Component container = (Component) MainWindow.part(ui, "LocContainer");

        int tabWas = Components.onTheEventThread(() -> ((JTabbedPane) keyboard()).getSelectedIndex());

        // Only a component on screen asks for a paint
        Components.select(container);

        assertTrue(waitFor(() -> Components.onTheEventThread(container::isShowing)),
            "precondition: the keys are not on screen");

        @SuppressWarnings("unchecked")
        Set<Component> names = new HashSet<>(((Map<JButton, Component>) MainWindow.part(ui, "labelMapping")).values());
        java.util.concurrent.ThreadPoolExecutor mapping =
            (java.util.concurrent.ThreadPoolExecutor) MainWindow.part(ui, "MappingRenderer");
        List<Long> passes = new java.util.ArrayList<>();

        // Each paint pass: 1 when the keys' container asked for it, else how many names did
        javax.swing.RepaintManager counting = new javax.swing.RepaintManager()
        {
            private final Set<Component> asked = new HashSet<>();

            @Override
            public void paintDirtyRegions()
            {
                if (!this.asked.isEmpty()) passes.add(this.asked.contains(container) ? 1L : this.asked.size());

                this.asked.clear();
                super.paintDirtyRegions();
            }

            @Override
            public void addDirtyRegion(javax.swing.JComponent c, int x, int y, int w, int h)
            {
                if (c == container || names.contains(c)) this.asked.add(c);

                super.addDirtyRegion(c, x, y, w, h);
            }
        };
        javax.swing.RepaintManager before =
            Components.onTheEventThread(() -> javax.swing.RepaintManager.currentManager(container));

        try
        {
            Components.onTheEventThread(() ->
            {
                javax.swing.RepaintManager.setCurrentManager(counting);

                return null;
            });

            for (int page : new int[] {pageQ, pageP})
            {
                long runs = mapping.getCompletedTaskCount();

                passes.clear();
                turnTo(page);

                assertEquals(mapping.getCompletedTaskCount() - runs, 1L, "turning to page " + page + " ran repaintMappings");
                assertEquals(passes, java.util.Collections.singletonList(1L),
                    "turning to page " + page + " painted the names in these passes, each from this many places");
            }
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                javax.swing.RepaintManager.setCurrentManager(before);
                ((JTabbedPane) keyboard()).setSelectedIndex(tabWas);

                return null;
            });

            setKey(KeyEvent.VK_D, null);
        }
    }

    // Copy, paste and reset

    /**
     * Copy Mappings on one page, then Paste Mappings on another, answered Yes: the second page holds what the first
     * does.
     *
     * MUTATION: copy the page onto itself in `pasteCopiedPage` (`locMappingNumber - 1` for `pageToCopy - 1`), and this
     * fails.
     */
    @Test
    public void testPasteMappingsAnsweredYesCopiesThePage() throws Exception
    {
        copyMappingsAndTurnTo(pageQ);

        AbstractButton paste = pageMenuItem(I18n.t("page.ui.menuPasteMappings"));

        List<String> asked = answering(I18n.t("ui.yes"), () -> Mouse.choose((JMenuItem) paste));

        assertEquals(asked.size(), 1, "Paste Mappings asked nothing: " + asked);

        assertTrue(waitFor(() -> onKey(KeyEvent.VK_A) == one && onKey(KeyEvent.VK_S) == two),
            "Paste Mappings, answered Yes, left the page holding " + onKey(KeyEvent.VK_A) + " and " + onKey(KeyEvent.VK_S));

        turnTo(pageP);

        assertSame(onKey(KeyEvent.VK_A), one, "the page copied from lost its A");
    }

    /**
     * Paste Mappings answered No changes nothing.
     *
     * MUTATION: paste whatever the answer in `pasteCopiedPage`, and this fails.
     */
    @Test
    public void testPasteMappingsAnsweredNoChangesNothing() throws Exception
    {
        copyMappingsAndTurnTo(pageQ);

        AbstractButton paste = pageMenuItem(I18n.t("page.ui.menuPasteMappings"));

        List<String> asked = answering(I18n.t("ui.no"), () -> Mouse.choose((JMenuItem) paste));

        assertEquals(asked.size(), 1, "Paste Mappings asked nothing: " + asked);

        Components.settle();

        assertSame(onKey(KeyEvent.VK_A), three, "Paste Mappings, answered No, replaced the page's A");
        assertNull(onKey(KeyEvent.VK_S), "Paste Mappings, answered No, filled the page's S");
    }

    /**
     * Reset Mappings, asked over the main window, answered Yes empties the page showing and no other; answered No it
     * empties nothing.
     *
     * MUTATION: clear whatever the answer in `clearCurrentPage`, and the No half fails; take `doClearCurrentPage()`
     * out, and the Yes half fails; ask over null, and the question hangs off no window.
     */
    @Test
    public void testResetMappingsEmptiesOnlyThisPageAndOnlyOnYes() throws Exception
    {
        AbstractButton reset = pageMenuItem(I18n.t("page.ui.menuResetCurrentMappings"));

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.no"))))
        {
            Mouse.choose((JMenuItem) reset);

            assertTrue(answering.awaitAsked(1, WAIT), "Reset Mappings asked nothing");
            assertSame(answering.questions().get(0).owner, ui, "Reset Mappings asks over another window");
        }

        Components.settle();

        assertSame(onKey(KeyEvent.VK_A), one, "Reset Mappings, answered No, emptied the page");

        AbstractButton resetAgain = pageMenuItem(I18n.t("page.ui.menuResetCurrentMappings"));

        List<String> yes = answering(I18n.t("ui.yes"), () -> Mouse.choose((JMenuItem) resetAgain));

        assertEquals(yes.size(), 1, "Reset Mappings asked nothing: " + yes);

        assertTrue(waitFor(() -> onKey(KeyEvent.VK_A) == null && onKey(KeyEvent.VK_S) == null),
            "Reset Mappings, answered Yes, left the page holding something");

        turnTo(pageQ);

        assertSame(onKey(KeyEvent.VK_A), three, "Reset Mappings emptied another page as well");
    }

    /**
     * Reset Mappings lets go of the active locomotive only if it was on the page emptied: clearing a page the train
     * is not on leaves it active, clearing the page it is on releases it.
     *
     * MUTATION: `if (false) ui.releaseActiveLoc();` or `ui.releaseActiveLoc();` for the test in
     * `LocomotiveKeyboardPages.doClearCurrentPage`, and this fails.
     */
    @Test
    public void testResetMappingsReleasesTheActiveLocomotiveOnlyFromItsOwnPage() throws Exception
    {
        turnTo(pageQ);

        Reflect.set(TrainControlUI.class, ui, "activeLoc", one);

        resetCurrentPage();

        assertNull(onKey(KeyEvent.VK_A), "precondition: the page was not emptied");
        assertSame(ui.getActiveLoc(), one, "emptying a page the train is not on took the keyboard from it");

        turnTo(pageP);

        Reflect.set(TrainControlUI.class, ui, "activeLoc", one);

        resetCurrentPage();

        assertTrue(waitFor(() -> ui.getActiveLoc() == null), "emptying the train's own page left it active");
    }

    /**
     * Menus and dialogs word a page by "Page 5 (Example)", the name cut to MAX_PAGE_NAME_LENGTH_TOP letters and
     * "..."; shown in the paste confirmation.
     *
     * MUTATION: cut at MAX_PAGE_NAME_LENGTH_TOP - 1 in `LocomotiveKeyboardPages.getPageName`, and this fails.
     */
    @Test
    public void testThePasteQuestionCutsALongPageName() throws Exception
    {
        String name = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        int cut = LocomotiveKeyboardPages.MAX_PAGE_NAME_LENGTH_TOP;

        assertTrue(name.length() > cut, "precondition: the name is not longer than the cut");

        @SuppressWarnings("unchecked")
        Map<Integer, String> names = (Map<Integer, String>) MainWindow.part(ui, "pageNames");

        names.put(pageP, name);

        try
        {
            copyMappingsAndTurnTo(pageQ);

            AbstractButton paste = pageMenuItem(I18n.t("page.ui.menuPasteMappings"));

            List<String> asked = answering(I18n.t("ui.no"), () -> Mouse.choose((JMenuItem) paste));

            assertTrue(asked.get(0).contains(I18n.f("page.ui.confirmReplaceMappings", I18n.f("page.ui.pageNo", pageQ),
                I18n.f("page.ui.plainPageName", pageP, name.substring(0, cut) + "..."))),
                "the question does not word the long name as cut, got: " + asked.get(0));
        }
        finally
        {
            names.remove(pageP);
        }
    }

    /**
     * Rename Page asks, over the main window, for the page's name and names it, trimmed, in the label too; its own name
     * is taken again, and a name another page has is refused with a message and the page keeps its name.
     *
     * MUTATION: in `LocomotiveKeyboardPages.renameCurrentPage`, leave out the `namesOfPages().contains(input)` test, and the
     * other page's name is taken.
     */
    @Test
    public void testRenamePageNamesThePageAndRefusesATakenName() throws Exception
    {
        @SuppressWarnings("unchecked")
        Map<Integer, String> names = (Map<Integer, String>) MainWindow.part(ui, "pageNames");
        String prompt = I18n.f("page.ui.promptEnterPageName", pageQ);

        names.put(pageP, "P6 taken");
        turnTo(pageQ);

        try
        {
            assertEquals(renamePage("  P6 yard ", 1), Arrays.asList(prompt), "Rename Page asked");
            assertEquals(Arrays.asList(names.get(pageQ), ((JLabel) MainWindow.part(ui, "LocMappingNumberLabel")).getText()),
                Arrays.asList("P6 yard", "P6 yard"), "the name, then the label");

            assertEquals(renamePage("P6 yard", 1), Arrays.asList(prompt), "its own name");
            assertEquals(renamePage("P6 taken ", 2), Arrays.asList(prompt, I18n.t("page.ui.errorDuplicatePageName")),
                "a taken name");
            assertEquals(names.get(pageQ), "P6 yard", "a taken name was given to the page");
        }
        finally
        {
            names.remove(pageP);
            names.remove(pageQ);
        }
    }

    // The locomotive's doors

    /**
     * Control+N opens the Locomotive Settings window on its Notes tab: the year typed is the year kept, and Cancel keeps
     * it.
     *
     * MUTATION: open the window on the Locomotive tab in the "locomotive notes" row of `TrainControlUI.KeyShortcuts`, or
     * leave the start year out of the window's write, and this fails.
     */
    @Test
    public void testControlNEditsTheNotes() throws Exception
    {
        openWithControl(KeyEvent.VK_N, 2);

        support.SettingsWindow.type("notes.startYear", "1957");
        support.SettingsWindow.press(support.SettingsWindow.save());

        assertTrue(waitFor(() -> one.getStructuredNotes().getStartYear() == 1957),
            "the notes kept " + one.getStructuredNotes().getStartYear() + ", not the year typed");
        assertEquals(one.getStructuredNotes().getRailway(), RAILWAY, "saving the notes lost the railway");

        support.SettingsWindow.closeIfOpen();

        openWithControl(KeyEvent.VK_N, 2);

        support.SettingsWindow.type("notes.startYear", "1960");
        support.SettingsWindow.cancelDiscarding();

        assertEquals(one.getStructuredNotes().getStartYear(), 1957, "Cancel changed the notes");
    }

    /**
     * Control+Enter in the Locomotive Settings window is Save, pressed in the field typed into (FR-200): the year is kept
     * and the window closes.
     *
     * MUTATION: drop the Control+Enter binding from `LocomotiveSettingsWindow`, and the year is not kept.
     */
    @Test
    public void testControlEnterSavesTheSettings() throws Exception
    {
        openWithControl(KeyEvent.VK_N, 2);

        support.SettingsWindow.type("notes.startYear", "1962");

        Keys.chord(support.SettingsWindow.part("notes.startYear", javax.swing.JTextField.class), KeyEvent.VK_ENTER,
            InputEvent.CTRL_DOWN_MASK);

        assertTrue(waitFor(() -> one.getStructuredNotes().getStartYear() == 1962),
            "Control+Enter did not keep the year typed: " + one.getStructuredNotes().getStartYear());

        assertTrue(waitFor(() -> support.SettingsWindow.showing() == null), "Control+Enter left the window open");
    }

    /**
     * Find Similar Locomotives, from the key's right-click menu, finds the trains of the same railway and years, and
     * "Map to Page" puts them, and the train searched from, on the page chosen; asked first, as that page holds a train.
     *
     * MUTATION: drop `matches.add(searchLoc)` in `findSimilarLocs`, and this fails.
     */
    @Test
    public void testFindSimilarMapsTheMatchesToAPage() throws Exception
    {
        List<Answering.Question> asked = mapToPageQ(I18n.t("ui.yes"), 4);

        assertTrue(asked.get(1).message.contains(TWO), "the results do not name the train of the same railway and years: "
            + asked.get(1).message);
        assertFalse(asked.get(1).message.contains(THREE), "the results name a train of other years: "
            + asked.get(1).message);

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == pageQ), "Map to Page did not show the page chosen");

        assertTrue(waitFor(() -> mapped().equals(new HashSet<>(Arrays.asList(one, two)))),
            "the page chosen holds " + mapped() + ", not the train searched from and its match");
    }

    /**
     * Map to Page asks before it empties a page that holds a locomotive, starting on No, as Paste Mappings does
     * (OB-649).  No, and closing the question, change nothing: the page keeps its train, the page showing and the
     * Settings window stay.  An empty page is filled without the question.
     *
     * MUTATION: in `LocomotiveKeyboardPages.mayMapTo`, answer true at once, and the page is emptied unasked; or drop
     * `isEmpty(number) || `, and the empty page is asked about.
     */
    @Test
    public void testMapToPageAsksBeforeItEmptiesAPage() throws Exception
    {
        for (String answer : new String[] {I18n.t("ui.no"), null})
        {
            Answering.Question question = mapToPageQ(answer, 4).get(3);

            assertEquals(Arrays.asList(question.title, question.message, question.startsOn), Arrays.asList(
                I18n.t("page.ui.dialogMapLocomotives"), I18n.f("page.ui.confirmMapToPage", I18n.f("page.ui.pageNo", pageQ)),
                I18n.t("ui.no")), "the question's title, words and default");
            assertSame(question.owner, support.SettingsWindow.awaited(), "the question hangs off another window");
            assertEquals(ui.getLocMappingNumber(), pageP, "answered " + answer + ", the page showing changed");
            assertEquals(support.SettingsWindow.tabShowing(), 2, "answered " + answer + ", the Notes tab is not showing");

            support.SettingsWindow.closeIfOpen();
            turnTo(pageQ);
            assertEquals(mapped(), java.util.Collections.singleton(three), "answered " + answer + ", the page changed");
            turnTo(pageP);
        }

        turnTo(pageQ);
        setKey(KeyEvent.VK_A, null);
        turnTo(pageP);

        mapToPageQ(null, 3);

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == pageQ && mapped().equals(new HashSet<>(Arrays.asList(one,
            two)))), "the empty page was not filled at once: " + mapped());
    }

    /**
     * Find Similar for the train on A, Map to Page and page Q chosen, the last in the list; `answer` pressed on the
     * question that follows, or that question closed for null.  What was asked, once `questions` were.
     */
    private static List<Answering.Question> mapToPageQ(String answer, int questions) throws Exception
    {
        String similar = I18n.t("search.ui.labelSimilarLocomotives");
        String choosing = I18n.t("page.ui.labelSelectPageToMapLocomotives");

        AbstractButton item = findSimilarOnTheNotesTab(KeyEvent.VK_A);

        try (Answering answering = Answering.start(message ->
            message.contains(similar) ? Answering.press(I18n.t("page.ui.optionMapToPage"))
                : answer != null && message.startsWith(I18n.f("page.ui.confirmMapToPage", I18n.f("page.ui.pageNo", pageQ)))
                    ? Answering.press(answer) : Answering.pressAt(0)).looking(dialog ->
            {
                javax.swing.JComboBox<?> pages = Components.find(dialog.getContentPane(), javax.swing.JComboBox.class,
                    box -> true);

                if (dialog.getTitle().equals(I18n.t("page.ui.dialogMapLocomotives")) && pages != null)
                    pages.setSelectedIndex(pages.getItemCount() - 1);
                else if (dialog.getTitle().equals(I18n.t("page.ui.dialogMapLocomotives")) && answer == null) dialog.dispose();
            }))
        {
            SwingUtilities.invokeLater(item::doClick);

            assertTrue(answering.awaitAsked(questions, WAIT), "Find Similar did not ask its " + questions + " questions: "
                + answering.asked());

            Components.settle();
            Components.settle();

            assertEquals(answering.asked().size(), questions, "Find Similar asked " + answering.asked());
            assertTrue(answering.asked().get(2).contains(choosing), "the page was not asked for: " + answering.asked());

            return new java.util.ArrayList<>(answering.questions());
        }
    }

    /**
     * Find Similar over the current page, least used first, finds its trains with a key on the page cleared (OB-653).
     *
     * MUTATION: in `LocomotiveActions.findSimilarLocs`, take out the `Objects::nonNull` filter.
     */
    @Test
    public void testFindSimilarOnAPageWithAClearedKey() throws Exception
    {
        // Cleared as Delete clears it, which keeps the key's place
        Keys.press(keyboard(), KeyEvent.VK_D);
        Keys.press(keyboard(), KeyEvent.VK_DELETE);
        assertTrue(waitFor(() -> ui.currentLocMapping().containsValue(null)), "precondition: no key on the page is cleared");

        AbstractButton item = findSimilarOnTheNotesTab(KeyEvent.VK_A);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)).looking(dialog ->
        {
            for (String choice : new String[] {"search.ui.checkboxOnlySearchCurrentPage", "search.ui.radioLeastUsed"})
            {
                AbstractButton box = Components.withText(dialog.getContentPane(), I18n.t(choice));

                if (box != null) box.setSelected(true);
            }
        }))
        {
            SwingUtilities.invokeLater(item::doClick);

            assertTrue(answering.awaitAsked(2, WAIT), "Find Similar showed no answer: " + answering.asked());
            assertTrue(answering.asked().get(1).startsWith(I18n.t("search.ui.labelTargetLocomotive")),
                "Find Similar did not answer: " + answering.asked().get(1));
        }
    }

    /**
     * Find Similar searches with the years typed on the Notes tab, unsaved (OB-477), names the train by the name typed,
     * and Cancel still keeps the old ones.
     *
     * MUTATION: pass `loc.getStructuredNotes()` instead of `panel.asTyped(loc)` in the Notes tab's Find Similar, or
     * `loc.getName()` for the name, and this fails.
     */
    @Test
    public void testFindSimilarSearchesWhatIsTyped() throws Exception
    {
        List<String> asked;

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            AbstractButton item = findSimilarOnTheNotesTab(KeyEvent.VK_A);

            support.SettingsWindow.type("settings.name", ONE + " typed");
            support.SettingsWindow.type("notes.startYear", "1990");
            support.SettingsWindow.type("notes.endYear", "2000");

            SwingUtilities.invokeLater(item::doClick);

            assertTrue(answering.awaitAsked(2, WAIT), "Find Similar did not show its results: " + answering.asked());

            asked = answering.asked();
        }

        assertTrue(asked.get(1).contains(ONE + " typed [1990-2000"),
            "the results do not show the name and years typed: " + asked.get(1));
        assertTrue(asked.get(1).contains(THREE), "the results do not name the train of the years typed: " + asked.get(1));
        assertFalse(asked.get(1).contains(TWO), "the results name a train of the saved years: " + asked.get(1));

        support.SettingsWindow.cancelDiscarding();

        assertEquals(one.getStructuredNotes().getStartYear(), 1950, "Find Similar saved the years typed");
        assertEquals(one.getName(), ONE, "Find Similar saved the name typed");
    }

    /**
     * Find Similar on a train with no railway and no years says so, and goes no further.
     *
     * MUTATION: take the insufficient-data return out of `findSimilarLocs`, and this fails.
     */
    @Test
    public void testFindSimilarWithNoNotesSaysWhy() throws Exception
    {
        setKey(KeyEvent.VK_D, plain);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            AbstractButton item = findSimilarOnTheNotesTab(KeyEvent.VK_D);

            SwingUtilities.invokeLater(item::doClick);

            assertTrue(answering.awaitAsked(1, WAIT), "Find Similar said nothing");

            Thread.sleep(300);

            assertEquals(answering.asked(), Arrays.asList(I18n.t("search.ui.errorNoRailwayOrStartYear")),
                "Find Similar on a train with no notes did not say why it cannot search, or went on to ask more");
        }
    }

    /**
     * Control+R opens the Locomotive Settings window on its first tab: the name and address typed there are what the
     * database answers to, and the key still holds the train.
     *
     * MUTATION: open the window on the Notes tab in the "change the address" row of `TrainControlUI.KeyShortcuts`, or
     * drop `renameLoc` from `LocomotiveActions.writeNameAndAddress`, and this fails.
     */
    @Test
    public void testControlRChangesTheNameAndAddress() throws Exception
    {
        MarklinLocomotive renamed = model.newMFXLocomotive(RENAMED + " was", 3205);

        try
        {
            setKey(KeyEvent.VK_F, renamed);

            final int newAddress = 3206;

            openWithControl(KeyEvent.VK_R, 0);

            support.SettingsWindow.type("settings.name", RENAMED);
            support.SettingsWindow.type("settings.address", String.valueOf(newAddress));
            support.SettingsWindow.press(support.SettingsWindow.save());

            assertTrue(waitFor(() -> model.getLocByName(RENAMED) != null), "Control+R, answered with a new name, did not "
                + "rename the train");
            assertNull(model.getLocByName(RENAMED + " was"), "the old name still answers");
            assertEquals(model.getLocByName(RENAMED).getAddress(), newAddress, "the new address was not kept");
            assertSame(onKey(KeyEvent.VK_F), model.getLocByName(RENAMED), "the key lost the renamed train");
        }
        finally
        {
            setKey(KeyEvent.VK_F, null);
        }
    }

    /**
     * Control+Delete asks before it deletes: No keeps the train, Yes takes it out of the database and off its key.
     *
     * MUTATION: delete on No in `deleteLoc` (`NO_OPTION` for `YES_OPTION`), and this fails.
     */
    @Test
    public void testControlDeleteAsksAndYesDeletes() throws Exception
    {
        MarklinLocomotive doomed = model.newMFXLocomotive(DOOMED, 3207);

        setKey(KeyEvent.VK_G, doomed);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.no"))))
        {
            Keys.press(keyboard(), KeyEvent.VK_DELETE, InputEvent.CTRL_DOWN_MASK);

            assertTrue(answering.awaitAsked(1, WAIT), "Control+Delete asked nothing");
            assertEquals(answering.asked().get(0), I18n.f("ui.confirmDeleteFromDatabase", DOOMED),
                "Control+Delete asked something else");
        }

        Components.settle();

        assertNotNull(model.getLocByName(DOOMED), "Control+Delete answered No deleted the train");

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            Keys.press(keyboard(), KeyEvent.VK_DELETE, InputEvent.CTRL_DOWN_MASK);

            assertTrue(answering.awaitAsked(1, WAIT), "Control+Delete asked nothing the second time");
        }

        assertTrue(waitFor(() -> model.getLocByName(DOOMED) == null), "Control+Delete answered Yes left the train in the database");
        assertTrue(waitFor(() -> onKey(KeyEvent.VK_G) == null), "the deleted train is still on its key");
    }

    /**
     * Alt+S saves the functions that are on, Alt+O turns every function off, and Alt+P puts the saved ones back; each
     * reaches the railway.
     *
     * MUTATION: `locFunctionsOff` for `applyPreferredFunctions` in the Alt+P arm, and this fails.
     */
    @Test
    public void testTheFunctionPresetKeys() throws Exception
    {
        Keys.press(keyboard(), KeyEvent.VK_F1);
        Keys.press(keyboard(), KeyEvent.VK_F3);

        assertTrue(waitFor(() -> one.getF(1) && one.getF(3)), "precondition: F1 and F3 did not switch f1 and f3 on");

        Keys.press(keyboard(), KeyEvent.VK_S, InputEvent.ALT_DOWN_MASK);

        // Saved on a thread of its own
        assertTrue(waitFor(() -> saved(one, 1) && saved(one, 3)), "Alt+S did not save f1 and f3");

        int off = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_O, InputEvent.ALT_DOWN_MASK);

        assertTrue(waitFor(() -> !one.getF(1) && !one.getF(3)), "Alt+O left a function on");
        assertTrue(waitFor(() -> lastFunction(off, one, 1) == 0 && lastFunction(off, one, 3) == 0),
            "Alt+O did not tell the railway");

        int back = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_P, InputEvent.ALT_DOWN_MASK);

        assertTrue(Components.waitFor(() -> one.getF(1) && one.getF(3), WAIT * 4),
            "Alt+P did not put the saved functions back");
        assertTrue(waitFor(() -> lastFunction(back, one, 1) == 1 && lastFunction(back, one, 3) == 1),
            "Alt+P did not tell the railway");
        assertFalse(one.getF(2), "Alt+P switched on a function that was not saved");
    }

    /**
     * Alt+U saves the shown train's speed and Alt+V runs it at that speed again.
     *
     * MUTATION: take `applyPreferredSpeed` out of the Alt+V arm, and this fails.
     */
    @Test
    public void testTheSpeedPresetKeys() throws Exception
    {
        Keys.press(keyboard(), KeyEvent.VK_5);

        assertTrue(waitFor(() -> one.getSpeed() > 0), "precondition: 5 did not start the train");

        final int saved = one.getSpeed();

        Keys.press(keyboard(), KeyEvent.VK_U, InputEvent.ALT_DOWN_MASK);

        assertTrue(waitFor(() -> one.getPreferredSpeed() == saved), "Alt+U did not save the speed");

        Keys.press(keyboard(), KeyEvent.VK_1);

        assertTrue(waitFor(() -> one.getSpeed() == 0), "precondition: 1 did not stop the train");

        int mark = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_V, InputEvent.ALT_DOWN_MASK);

        assertTrue(waitFor(() -> one.getSpeed() == saved), "Alt+V ran the train at " + one.getSpeed() + ", not the "
            + saved + " Alt+U saved");

        assertTrue(waitFor(() -> lastSpeed(mark, one) == saved), "Alt+V did not tell the railway");
    }

    // The key's menu shows the keys

    /** The rows of the window's shortcut table behind the key menu's items, in the menu's order, every item offered. */
    private static final String[] KEY_MENU_ROWS = ("choose a locomotive, locomotive settings, copy the button, paste onto"
        + " the button, move onto the button, swap with the button, apply preferred functions, apply preferred speed, save"
        + " preferred functions, save preferred speed, functions off, linked locomotives, cut the button, clear the button")
        .split(", ");

    /**
     * Every item of a key's right-click menu shows on its right the key the window's shortcut table binds for it, and no
     * tooltip that only named the key; the key is shown, not bound, so only the window's own key handling acts on it.
     * With no speed preset, the grayed Apply item keeps the tip that says why.
     *
     * MUTATION: in `LocomotiveButtonContextMenu.keyed`, a plain `setAccelerator` (the item binds its key); or swap two rows'
     * names there.
     */
    @Test
    public void testTheKeyMenuShowsTheKeysTheTableBinds() throws Exception
    {
        one.setPreferredSpeed(30);

        try
        {
            // Two copied from S, so Paste, Move and Swap are offered on A
            Keys.press(keyboard(), KeyEvent.VK_S);
            Keys.press(keyboard(), KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK);

            List<javax.swing.JMenuItem> items = keyMenuItems(KeyEvent.VK_A);

            assertEquals(items.size(), KEY_MENU_ROWS.length, "the key's menu offers other items: " + texts(items));

            for (int at = 0; at < items.size(); at++)
            {
                javax.swing.JMenuItem item = items.get(at);
                javax.swing.KeyStroke key = TrainControlUI.KeyShortcuts.named(KEY_MENU_ROWS[at]).stroke();

                assertEquals(item.getAccelerator(), key, "\"" + item.getText() + "\" does not show " + KEY_MENU_ROWS[at]
                    + "'s key");

                assertNull(item.getToolTipText(), "\"" + item.getText() + "\" still has a tooltip");

                Object bound = item.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(key);

                assertNull(bound == null ? null : item.getActionMap().get(bound), "\"" + item.getText() + "\" binds "
                    + key);
            }

            closeMenus();

            one.setPreferredSpeed(0);

            String apply = I18n.f("loc.ui.menuApplySavedSpeedPreset", 0);

            javax.swing.JMenuItem none = keyMenuItems(KeyEvent.VK_A).stream().filter(i -> i.getText().equals(apply))
                .findFirst().orElse(null);

            assertNotNull(none, "with no speed preset, the menu has no \"" + apply + "\"");
            assertFalse(none.isEnabled(), "Apply with no speed preset is not grayed");
            assertEquals(none.getToolTipText(), I18n.t("loc.ui.tooltip.noSpeedPreset"), "the grayed Apply lost its reason");
        }
        finally
        {
            one.setPreferredSpeed(0);

            ui.clearCopyTarget();
        }
    }

    /**
     * After the key's menu has been open, Control+X, its Cut item's key, cuts the shown train exactly once: a second cut
     * of the now empty key would empty the clipboard.
     *
     * MUTATION: in the row "cut the button", `setCopyTarget` twice, and the copied train is gone.
     */
    @Test
    public void testAKeyTheMenuShowsActsOnceWithTheMenuClosed() throws Exception
    {
        try
        {
            keyMenuItems(KeyEvent.VK_A);

            closeMenus();

            assertTrue(waitFor(() -> Components.popupShowing() == null), "precondition: the key's menu did not close");

            Keys.press(keyboard(), KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK);

            assertTrue(waitFor(() -> onKey(KeyEvent.VK_A) == null), "Control+X left the train on A");
            assertSame(Components.onTheEventThread(ui::getCopyTarget), one, "Control+X did not hold the cut train once");
        }
        finally
        {
            ui.clearCopyTarget();
        }
    }

    private static void closeMenus()
    {
        Components.onTheEventThread(() ->
        {
            javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();

            return null;
        });
    }

    /** A letter key's right-click menu, opened as a user does: its items, dividers left out. */
    private static List<javax.swing.JMenuItem> keyMenuItems(int key) throws Exception
    {
        JPopupMenu menu = rightClick(letters().get(key), null);

        return Components.onTheEventThread(() ->
        {
            List<javax.swing.JMenuItem> items = new java.util.ArrayList<>();

            for (Component each : menu.getComponents())
            {
                if (each instanceof javax.swing.JMenuItem) items.add((javax.swing.JMenuItem) each);
            }

            return items;
        });
    }

    private static List<String> texts(List<javax.swing.JMenuItem> items)
    {
        List<String> texts = new java.util.ArrayList<>();

        for (javax.swing.JMenuItem item : items) texts.add(item.getText());

        return texts;
    }

    /** Whether a function is on in the train's saved preset. */
    private static boolean saved(Locomotive loc, int fn)
    {
        boolean[] preset = loc.getPreferredFunctions();

        return preset != null && preset.length > fn && preset[fn];
    }

    private static int lastSpeed(int mark, MarklinLocomotive loc)
    {
        List<Sent> sent = wire.speedCommandsSince(mark, loc.getIntUID());

        return sent.isEmpty() ? -1 : sent.get(sent.size() - 1).speed();
    }

    private static int lastFunction(int mark, MarklinLocomotive loc, int fn)
    {
        int last = -1;

        for (Sent s : wire.functionCommandsSince(mark, loc.getIntUID()))
        {
            if (s.fifth() == fn) last = s.sixth();
        }

        return last;
    }

    /** The trains on the page showing. */
    private static Set<Locomotive> mapped()
    {
        return Components.onTheEventThread(() ->
        {
            Set<Locomotive> on = new HashSet<>();

            for (JButton key : letters().values())
            {
                Locomotive loc = ui.getButtonLocomotive(key);

                if (loc != null) on.add(loc);
            }

            return on;
        });
    }

    /** The train on a letter of the page showing. */
    private static Locomotive onKey(int key)
    {
        return Components.onTheEventThread(() -> ui.getButtonLocomotive(letters().get(key)));
    }

    /** Copies the mappings of the page showing, as its menu does, and turns to the page. */
    private static void copyMappingsAndTurnTo(int page) throws Exception
    {
        AbstractButton copy = pageMenuItem(I18n.t("page.ui.menuCopyMappings"));

        Components.onTheEventThread(() ->
        {
            copy.doClick();

            return null;
        });

        turnTo(page);
    }

    /** Reset Mappings on the page showing, answered Yes. */
    private static void resetCurrentPage() throws Exception
    {
        AbstractButton reset = pageMenuItem(I18n.t("page.ui.menuResetCurrentMappings"));

        answering(I18n.t("ui.yes"), () -> Mouse.choose((JMenuItem) reset));

        Components.settle();
    }

    /** Turns to a page by its tab, as clicking the tab does. */
    private static void turnTo(int page) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            tabs().setSelectedIndex(page - 1);

            return null;
        });

        assertTrue(waitFor(() -> ui.getLocMappingNumber() == page), "precondition: page " + page + " did not show");

        Components.settle();
    }

    /** Puts a train on a letter of the page showing, or takes it off with null, as the selector does. */
    private static void setKey(int key, Locomotive loc) throws Exception
    {
        JButton button = letters().get(key);

        Keys.press(keyboard(), key);

        assertTrue(waitFor(() -> field0("currentButton") == button), "precondition: the letter did not choose its key");

        Components.onTheEventThread(() ->
        {
            Locomotive there = ui.getButtonLocomotive(button);

            // Mapping the train already there takes it off
            if (loc == null && there != null) ui.mapLocToCurrentButton(there.getName());

            if (loc != null && there != loc) ui.mapLocToCurrentButton(loc.getName());

            return null;
        });

        assertTrue(waitFor(() -> ui.getButtonLocomotive(button) == loc), "precondition: the key does not hold " + loc);
    }

    /** Right-clicks the page label and finds an item of its menu, for `Mouse.choose`: an open menu hides its question. */
    private static AbstractButton pageMenuItem(String item) throws Exception
    {
        // The page label, or the tab of the page showing where the preference shows page tabs instead: both carry the page
        // menu.  On the tab, not beside it: a right-click on another tab turns to that page first
        Component label = (Component) MainWindow.part(ui, "LocMappingNumberLabel");

        Components.select(label);

        JPopupMenu menu;

        if (Components.onTheEventThread(label::isShowing))
        {
            menu = rightClick(label, null);
        }
        else
        {
            JTabbedPane tabs = tabs();

            java.awt.Rectangle tab = Components.onTheEventThread(() -> tabs.getBoundsAt(tabs.getSelectedIndex()));

            menu = rightClick(tabs, new java.awt.Point((int) tab.getCenterX(), (int) tab.getCenterY()));
        }

        AbstractButton chosen = Components.withText(menu, item);

        assertNotNull(chosen, "the page menu has no \"" + item + "\"");

        return chosen;
    }

    /** Rename Page from the page menu, typed in answer and every message after it closed; what was asked. */
    private static List<String> renamePage(String typed, int questions) throws Exception
    {
        int page = ui.getLocMappingNumber();
        AbstractButton rename = pageMenuItem(I18n.f("page.ui.menuRenamePage", page));
        String prompt = I18n.f("page.ui.promptEnterPageName", page);

        try (Answering answering = Answering.start(message -> message.equals(prompt) ? Answering.type(typed) : null))
        {
            Mouse.choose((JMenuItem) rename);

            assertTrue(answering.awaitAsked(questions, WAIT), "Rename Page asked " + answering.asked());

            Components.settle();

            for (Answering.Question q : answering.questions())
                assertSame(q.owner, ui, "\"" + q.message + "\" hangs off another window");

            return answering.asked();
        }
    }

    /**
     * Does something that asks one question, answers it with a button, and lets the answer's work finish; returns what
     * was asked.
     */
    private static List<String> answering(String button, Runnable ask)
    {
        try (Answering answering = Answering.start(message -> Answering.press(button)))
        {
            ask.run();

            assertTrue(answering.awaitAsked(1, WAIT), "nothing was asked");

            Components.settle();

            return answering.asked();
        }
    }

    /**
     * Find Similar Locomotives, where it lives now: the Notes tab of the Locomotive Settings window the key's menu opens.
     */
    private static AbstractButton findSimilarOnTheNotesTab(int key) throws Exception
    {
        AbstractButton settings = rightClickMenuItem(key, I18n.t("loc.ui.menuEditLocomotive"));

        Mouse.choose((JMenuItem) settings);

        assertNotNull(support.SettingsWindow.awaited(), "Locomotive Settings... opened no window");

        support.SettingsWindow.selectTab(2);

        AbstractButton find = support.SettingsWindow.part("settings.findSimilar", JButton.class);

        assertNotNull(find, "the Notes tab has no Find Similar Locomotives");

        return find;
    }

    /** Opens a letter key's right-click menu and finds an item in it, in a submenu or not. */
    private static AbstractButton rightClickMenuItem(int key, String item) throws Exception
    {
        JPopupMenu menu = rightClick(letters().get(key), null);

        AbstractButton found = Components.withText(menu, item);

        assertNotNull(found, "the key's menu has no \"" + item + "\"");

        return found;
    }

    private static void closeStrayDialogs()
    {
        Components.onTheEventThread(() ->
        {
            for (Window w : Window.getWindows())
            {
                if (w instanceof JDialog && w.isShowing()) w.dispose();
            }

            javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();

            return null;
        });
    }

    /** Presses Control and a key on the keyboard, and checks that the Locomotive Settings window opened on this tab. */
    private static void openWithControl(int key, int tab) throws Exception
    {
        Keys.press(keyboard(), key, InputEvent.CTRL_DOWN_MASK);

        assertNotNull(support.SettingsWindow.awaited(), "Control+" + KeyEvent.getKeyText(key) + " opened no window");
        assertEquals(support.SettingsWindow.tabShowing(), tab, "Control+" + KeyEvent.getKeyText(key) + " opened another tab");
    }

    private static Component keyboard() throws Exception
    {
        return (Component) MainWindow.part(ui, "KeyboardTab");
    }

    private static JTabbedPane tabs() throws Exception
    {
        return (JTabbedPane) MainWindow.part(ui, "locKeyTabs");
    }

    private static Object field0(String name)
    {
        try
        {
            return MainWindow.<Object>part(ui, name);
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, JButton> letters()
    {
        return (Map<Integer, JButton>) field0("buttonMapping");
    }

    private static boolean waitFor(BooleanSupplier condition)
    {
        return Components.waitFor(condition, WAIT);
    }

    /**
     * A right-click as Windows delivers it: the press, then the release that is the pop-up trigger; at `at`, or the
     * middle when null.
     */
    private static JPopupMenu rightClick(final Component on, final java.awt.Point at)
    {
        Components.select(on);

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(on::isShowing), WAIT),
            "precondition: the component to right-click is not on screen");

        // Clicked once more where AWT closes the menu as it opens (OB-514)
        JPopupMenu menu = Mouse.rightClickAt(on, at != null ? at
            : new java.awt.Point(Math.max(1, on.getWidth() / 2), Math.max(1, on.getHeight() / 2)), WAIT);

        assertNotNull(menu, "the right-click opened no menu");

        return menu;
    }
}
