package ui;

import java.awt.Component;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.LayoutPageEdit;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.DiskState;
import support.EditedPages;
import support.EditorWindow;
import support.LanguageFit;
import support.MainWindow;
import support.Mouse;
import support.Reflect;

/**
 * FR-109: the layout editor's page icons (FR-174) and Tools menu add, rename, duplicate, combine and delete pages with the
 * main window's own actions, on the page being edited, in the same window; FR-146: Layouts > Manage Pages... opens the
 * editor.  The user opens the editor, presses the icon or item and answers the real dialogs; what comes of it is the
 * layout's folder and the window, which stays the same throughout and unchanged when the action is refused or canceled.
 * Unsaved work is asked about only once nothing can refuse the action.
 *
 * Each claim has a window of its own over a fresh sandboxed copy of the five-page test layout.
 *
 * Layouts > Modify Layout edits the layout's folder: a page duplicated, renamed, added, combined or deleted is a file
 * written, renamed or removed, the page list and the index say the same, and the autonomy setup follows the page.  A
 * refusal changes nothing in the folder.  These claims pick a page in the page list, click the menu item, and answer
 * the real dialogs.
 *
 * MUTATIONS, each seen red: the duplicate written blank (the duplicate claim); the rename made a duplicate (the rename
 * claim); the blank page given the current page's squares (the blank claim); the delete's file removal skipped (the
 * delete claim); the default of the delete question taken as Yes (the No claim); the taken-name check dropped (the
 * taken-name claim); the combined page left in autonomy (the combine claim); the no-links refusal dropped (the no-links
 * claim).
 */
public class testTheLayoutEditorManagesPages extends EditedPages
{
    private static final String PROBE = "FR-109 probe route";

    private static final String ADD = "ui.main.toolbar.addBlackPage";
    private static final String RENAME = "ui.main.toolbar.renameCurrentPage";
    private static final String DUPLICATE = "ui.main.toolbar.duplicateCurrentPage";
    private static final String DELETE = "ui.main.toolbar.deleteCurrentPage";
    private static final String COMBINE = "layout.ui.menuCombineLinkedPages";
    private static final String SORT = "ui.main.toolbar.sortPages";

    @Override
    protected void stopTheWindow() throws Exception
    {
        try
        {
            Mouse.closeMenus();

            if (model != null && model.getRoute(PROBE) != null)
            {
                model.getRoute(PROBE).stopExecuting();
                model.deleteRoute(PROBE);
            }
        }
        finally
        {
            super.stopTheWindow();
        }
    }

    // ------------------------------------------------------------------------------------------------- from the editor

    /**
     * Add Blank Page, answered with a name, writes an empty page of that name, and the same window shows it.
     *
     * MUTATION: the add arrives on the page it left (`from.arriveOn(null)` in LayoutFileActions), and this fails.
     */
    @Test
    public void testAddBlankPageShowsTheNewPageInTheSameWindow() throws Exception
    {
        String blank = "P6 Blank";
        Watched editor = editPage("1 - Main", false);

        try (Answering answering = typing(blank))
        {
            click(editor, ADD);

            awaitQuestions(answering, 1, "Add Blank Page in the editor");
            awaitPage(blank);
            awaitShown(editor, blank);
        }

        editor.wasNeverClosed();

        assertABlankPageIsWritten(blank);

        assertTrue(pageFile("1 - Main").isFile(), "the page the editor was on is gone");
    }

    /**
     * Rename Current Page offers the page's own name, moves its file, its index entry and its name in the autonomy
     * setup, and the same window shows the page under its new name.
     *
     * MUTATION: the rename arrives on the page it left (`from.arriveOn(null)` in LayoutFileActions), which has gone,
     * and this fails.
     */
    @Test
    public void testRenameShowsTheRenamedPageInTheSameWindow() throws Exception
    {
        String page = "5 - Test";
        String renamed = "5 - Renamed";
        String id = idInTheSetup(page);

        assertNotNull(id, "precondition: the setup does not know the page " + page);

        Watched editor = editPage(page, false);

        try (Answering answering = typing(renamed))
        {
            click(editor, RENAME);

            awaitQuestions(answering, 1, "Rename Current Page in the editor");
            assertEquals(answering.asked().get(0), page, "the name offered is not the page's own");
            awaitRenamed(page, renamed);
            awaitShown(editor, renamed);
        }

        editor.wasNeverClosed();

        assertTheFileAndTheSetupAreRenamed(page, renamed, id);
    }

    /**
     * The excluded-page label's gesture opens the autonomy editor when the Edit item would be enabled.
     *
     * MUTATION: in `TrainControlUI.openAutonomyEditorIfItCan`, post nothing to open the editor, and this fails.
     */
    @Test
    public void testTheExcludedPageLabelOpensTheAutonomyEditor() throws Exception
    {
        assertTrue(editors().isEmpty(), "precondition: an editor is open: " + titles());

        Components.run(() -> ui.openAutonomyEditorIfItCan());

        assertTrue(Components.waitFor(() -> editors().size() == 1
            && Components.onTheEventThread(editors().get(0)::isAutonomyMode), 15000),
            "the label's gesture did not open the autonomy editor: " + titles());

        // Opened for good before the window is put away, or a late one shows in the next claim's window
        Components.settle();
    }

    /**
     * A right-click on the diagram's background opens the autonomy menu, which carries the setup itself.
     *
     * MUTATION: in `TrainControlUI.InnerLayoutPanelMouseClicked`, answer another button, and this fails.
     */
    @Test
    public void testARightClickOnTheDiagramOpensTheAutonomyMenu() throws Exception
    {
        assertNotNull(Mouse.rightClick(MainWindow.<Component>part(ui, "InnerLayoutPanel"), 15000),
            "a right-click on the diagram opened no menu");
    }

    /**
     * Delete Current Page, answered Yes to the Layouts menu's own question, removes the page's file, its index entry
     * and its name in the setup, and the same window shows another page.
     *
     * MUTATION: the delete arrives on the deleted page (`from.arriveOn(going)`), which closes the window, and this
     * fails.
     */
    @Test
    public void testDeleteShowsAnotherPageInTheSameWindow() throws Exception
    {
        String page = "4 - Combined";
        Watched editor = editPage(page, false);

        try (Answering answering = pressing("ui.yes"))
        {
            click(editor, DELETE);

            awaitQuestions(answering, 1, "Delete Current Page in the editor");
            assertEquals(answering.asked().get(0), deleteQuestion(page));
            awaitGone(page);
            awaitAnotherThan(page, editor);
        }

        editor.wasNeverClosed();

        assertThePageIsDeleted(page);
        assertEquals(model.getLayoutList().size(), 4, "the delete took more than the one page: " + model.getLayoutList());
    }

    /**
     * Delete Current Page that cannot remove the file, taken by another program after the door asked, says so, keeps the
     * page listed and its file, and leaves the editor open.
     *
     * MUTATION: drop the message dialog from the `catch` of `LayoutFileActions.deleteConfirmedPage`, and this fails.
     */
    @Test
    public void testDeleteThatCannotRemoveTheFileSaysSo() throws Exception
    {
        String page = "4 - Combined";
        Watched editor = editPage(page, false);

        try (AutoCloseable held = held(pageFile(page), true); Answering answering = Answering.start(this::yesThenOk))
        {
            // As the menu's handler goes on once its question and its check are done
            Components.run(() -> editor.window.stepOutFor(() -> ui.layoutFileActions().deleteConfirmedPage(page,
                editor.window)));

            awaitQuestions(answering, 1, "a delete that could not remove the file");
            assertTrue(answering.asked().get(0).startsWith(savingFailed()), "what the refused delete said: "
                + answering.asked().get(0));
        }

        assertTrue(model.getLayoutList().contains(page), "the page left the list though its file stayed");
        assertTrue(pageFile(page).exists(), "the file went though it was held");

        // Its arrival, which a refused delete still makes, has finished before the window is put away
        Components.settle();

        editor.wasNeverClosed();
    }

    /** Each page door, the file another program holds and whether it lets others read it (OB-777). */
    private Object[][] heldFiles()
    {
        File setup = new File(sandbox.getFolder(), "config/autonomy");

        File main = new File(setup, "configuration-Main.json");

        return new Object[][] {{DELETE, pageFile("5 - Test"), true}, {RENAME, main, true},
            {DUPLICATE, new File(setup, "setup.json"), false}, {ADD, indexFile(), true},
            {COMBINE, pageFile("1 - Main"), false}, {null, main, false}, {null, indexFile(), true}};
    }

    /**
     * Every page edit of the Layouts menu, and Move Page, is refused while another program holds a file it may write: one
     * message naming the file, and every file, the pages and the setup in memory as they were.  Let go, the same delete
     * removes the page, whose file stays gone though its arrows moved (OB-616).
     *
     * MUTATION: leave `refusedForAHeldFile` out of `runPageEdit`, `combineLinkedPages` or the window's
     * `deleteLayoutMenuItemActionPerformed`, or a folder or the page list out of the files it asks about; and this fails.
     */
    @Test
    public void testAHeldFileStopsEveryPageEditFromTheMenu() throws Exception
    {
        String page = "1 - Main";

        showInTheMainWindow(page);

        everyPageEditIsRefused(null, page);

        deleteFromTheMenu(page);

        assertThePageIsDeleted(page);
    }

    /**
     * The same from the editor, whose message hangs off it, and which stays as it was with its unsaved work, not asked
     * about.
     *
     * MUTATION: ask in the work `stepOutFor` is given instead of before it, and the unsaved work is asked about.
     */
    @Test
    public void testAHeldFileStopsEveryPageEditFromTheEditor() throws Exception
    {
        String page = "1 - Main";
        Watched editor = editPage(page, false);

        turnASquare(editor);

        everyPageEditIsRefused(editor, page);

        editor.isAsItWas(page);
    }

    private void everyPageEditIsRefused(Watched editor, String page) throws Exception
    {
        // Where the trains stand, which every page edit writes into the setup before it begins
        Components.run(() -> ui.captureRunningLayout());

        Map<String, String> before = fingerprint();
        String setup = theSetupInMemory();

        for (Object[] each : heldFiles())
        {
            String item = (String) each[0];
            File file = (File) each[1];
            String refusal = I18n.f("layout.ui.errorFileInUse", file.getName());
            int asks = item == null || item.equals(DUPLICATE) ? 1 : 2;

            try (AutoCloseable held = held(file, (Boolean) each[2]);
                Answering answering = Answering.start(message -> message.equals(refusal) || DELETE.equals(item)
                    ? Answering.pressAt(0) : Answering.type("9 - Held")))
            {
                if (item == null) SwingUtilities.invokeLater(() -> ui.movePage(1, editor == null ? null : editor.window));
                else if (editor == null) choose(item);
                else click(editor, item);

                awaitQuestions(answering, asks, item + " with " + file.getName() + " held");
                Components.settle();

                assertEquals(answering.asked().size(), asks, item + " asked " + answering.asked());
                assertEquals(answering.asked().get(asks - 1), refusal, item + " with a held file");
                assertSame(answering.questions().get(asks - 1).owner, editor == null ? ui : editor.window, item);
            }

            assertNothingChanged(before, item + " with " + file.getName() + " held");
            assertEquals(theSetupInMemory(), setup, item + " with " + file.getName() + " held: the setup in memory");
            assertEquals(String.valueOf(pageList().getSelectedItem()), page, item + " moved the main window's page");
        }
    }

    /**
     * Save Changes, and Save and Continue on the way to another page, are refused while another program holds the page's
     * file or one of the setup's: a page edit's words, over the editor, which stays as it was with its unsaved work.
     * Another page's held file, or a write-protected setup, stops neither (FR-361).
     *
     * MUTATION: leave `refusedToSaveOverAHeldFile` out of `saveButtonActionPerformed` or `saveBeforeLeaving`, or the page
     * or the setup out of the files it asks about; or ask `refusedForAHeldFile` instead, and page 1's file stops the Save;
     * or ask about a setup file that cannot be written, and the write-protected one does.
     */
    @Test
    public void testAHeldFileStopsTheTrackEditorsSave() throws Exception
    {
        String page = "5 - Test", other = "1 - Main";
        File setup = new File(sandbox.getFolder(), "config/autonomy");
        Watched editor = editPage(page, false);
        int[] turned = turnASquare(editor);
        Map<String, String> before = fingerprint();

        for (File file : new File[] {pageFile(page), new File(setup, "configuration-Main.json"), new File(setup, "setup.json")})
        {
            for (boolean leaving : new boolean[] {false, true})
            {
                String what = (leaving ? "Save and Continue" : "Save Changes") + " with " + file.getName() + " held";
                int asks = leaving ? 2 : 1;

                try (AutoCloseable held = held(file, true); Answering answering = Answering.start(m -> Answering.pressAt(0)))
                {
                    SwingUtilities.invokeLater(() ->
                    {
                        if (leaving) EditorWindow.call(editor.window, "leaveFor", other, false);
                        else EditorWindow.saveButton(editor.window).doClick(0);
                    });

                    awaitQuestions(answering, asks, what);
                    Components.settle();

                    assertEquals(answering.asked().size(), asks, what + " asked " + answering.asked());
                    assertEquals(answering.asked().get(asks - 1), I18n.f("layout.ui.errorFileInUse", file.getName()), what);
                    assertSame(answering.questions().get(asks - 1).owner, editor.window, what);
                }

                assertNothingChanged(before, what);
                editor.isAsItWas(page);
            }
        }

        File setupFile = new File(setup, "setup.json");
        assertTrue(setupFile.setWritable(false));

        try (AutoCloseable held = held(pageFile(other), true); Answering answering = Answering.start(m -> Answering.pressAt(0)))
        {
            SwingUtilities.invokeLater(() -> EditorWindow.saveButton(editor.window).doClick(0));
            assertTrue(Components.waitFor(() -> editors().isEmpty(), 15000), "Save did not close the editor, and asked "
                + answering.asked());
            Components.settle();
            // The setup, if a claim before left something of it to save, is kept, and that is said
            List<String> said = new ArrayList<>(answering.asked());
            said.remove(I18n.t("layout.ui.infoSetupKeptUntilSaved"));
            assertEquals(said, Collections.emptyList(), "what Save said with another page's file held: " + said);
        }
        finally
        {
            setupFile.setWritable(true);
        }

        assertEquals(model.getLayout(page).getComponent(turned[0], turned[1]).getOrientation(), turned[2], "the turn is not in"
            + " the page as read back from its file");
    }

    /**
     * A file let go within the two seconds the check waits bothers nobody: the rename goes through and says nothing.
     *
     * MUTATION: `HELD_FILE_MS` 0, and the rename is refused.
     */
    @Test
    public void testAFileLetGoWithinASecondStopsNothing() throws Exception
    {
        String page = "5 - Test", renamed = "5 - Renamed", id = idInTheSetup(page);

        showInTheMainWindow(page);

        AutoCloseable held = held(new File(sandbox.getFolder(), "config/autonomy/configuration-Main.json"), false);
        long since = System.nanoTime();
        Thread letsGo = new Thread(() ->
        {
            try
            {
                // Held a second at least, and let go while the check waits
                Components.waitFor(() -> System.nanoTime() - since > 1_000_000_000L && theCheckWaits(), 5000);
                held.close();
            }
            catch (Exception e)
            {
                throw new IllegalStateException(e);
            }
        });

        try (Answering answering = Answering.start(message ->
        {
            if (!letsGo.isAlive()) letsGo.start();
            return Answering.type(renamed);
        }))
        {
            choose(RENAME);
            awaitRenamed(page, renamed);
            Components.settle();
            assertEquals(answering.asked().size(), 1, "the rename asked " + answering.asked());
        }

        letsGo.join();
        assertTheFileAndTheSetupAreRenamed(page, renamed, id);
    }

    private static boolean theCheckWaits()
    {
        return Thread.getAllStackTraces().values().stream().map(Arrays::toString)
            .anyMatch(frames -> frames.contains("notReplaceable"));
    }

    /** A read-only file is not one another program holds: the message says what it is and where. */
    @Test
    public void testAReadOnlyFileIsSaidToBeOne() throws Exception
    {
        Map<String, String> before = fingerprint();
        File file = indexFile();

        assertTrue(file.setWritable(false), "precondition: the page list could not be made read-only");

        try (Answering answering = typing("9 - Held"))
        {
            choose(ADD);
            awaitQuestions(answering, 2, "Add Blank Page with a read-only page list");
            assertEquals(answering.asked().get(1), I18n.f("layout.ui.errorFileReadOnly", file.getPath()));
            Components.settle();
        }
        finally
        {
            file.setWritable(true);
        }

        assertNothingChanged(before, "Add Blank Page with a read-only page list");
    }

    /** Another program's hold on a file, sharing nothing or, as a sync client's, reading alone. */
    private static AutoCloseable held(File file, boolean reading) throws IOException
    {
        return reading ? new RandomAccessFile(file, "r") : java.nio.channels.FileChannel.open(file.toPath(),
            java.nio.file.StandardOpenOption.READ, com.sun.nio.file.ExtendedOpenOption.NOSHARE_READ,
            com.sun.nio.file.ExtendedOpenOption.NOSHARE_WRITE, com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE);
    }

    private String theSetupInMemory()
    {
        return Components.onTheEventThread(() ->
            support.SetupDump.canonical(ui.getAutonomySession().edits().snapshotSetup()));
    }

    /**
     * Delete Current Page while the layout's `config` folder, or its folder of pages, is not where it was says the folder
     * cannot be found and makes nothing in its place; with the folder back, a page whose file alone is missing is deleted.
     *
     * MUTATION: drop the refusal from `LayoutDiagram.deleteLayoutFile(String, FileEdit)`, and this fails.
     */
    @Test
    public void testDeleteWithTheLayoutsFolderAwaySaysSoAndMakesNothing() throws Exception
    {
        String page = "5 - Test";

        showInTheMainWindow(page);

        for (String folder : new String[] {"config", "config/gleisbilder"})
        {
            File was = new File(sandbox.getFolder(), folder);
            File away = new File(sandbox.getFolder(), "away");

            Files.move(was.toPath(), away.toPath());

            Map<String, String> before = fingerprint();

            try (Answering answering = Answering.start(this::yesThenOk))
            {
                choose(DELETE);

                awaitQuestions(answering, 2, "a delete with " + folder + " away");
                Components.settle();

                assertTrue(answering.asked().size() == 2 && answering.asked().get(1).contains(
                    I18n.t("autosetup.ui.folderNotFound")), "a delete with " + folder + " away said: "
                    + answering.asked());
            }

            assertFalse(was.exists(), "the delete made a new " + folder);
            assertEquals(fingerprint(), before, "the delete with " + folder + " away changed a file");
            assertTrue(model.getLayoutList().contains(page), "the page left the list with " + folder + " away");

            Files.move(away.toPath(), was.toPath());
        }

        Files.delete(pageFile(page).toPath());

        deleteFromTheMenu(page);

        assertFalse(index().contains(".name=" + page), "the layout's index still lists the deleted page");
    }

    /**
     * From the setup editor, Rename Current Page renames, and the same window shows the renamed page in the setup
     * editor still.
     *
     * MUTATION: the arrival always in the track editor (`arriveAt(to, false)` in `arriveOn`), and this fails.
     */
    @Test
    public void testRenameInTheSetupEditorStaysInTheSetupEditor() throws Exception
    {
        String page = "5 - Test";
        String renamed = "5 - Renamed";
        Watched editor = editPage(page, true);

        assertTrue(editor.window.isAutonomyMode(), "precondition: the setup editor did not open: " + titles());

        try (Answering answering = typing(renamed))
        {
            click(editor, RENAME);

            awaitRenamed(page, renamed);
            awaitShown(editor, renamed);
        }

        assertTrue(Components.onTheEventThread(editor.window::isAutonomyMode), "the window came back as the track"
            + " editor: " + titles());

        editor.wasNeverClosed();

        assertTrue(pageFile(renamed).isFile(), "the renamed page has no file: " + pageFile(renamed));
    }

    /**
     * Delete answered No, with a square turned and unsaved, asks nothing about the unsaved work, changes nothing in
     * the folder, and leaves the same window on the same page with the turn still there to save.
     *
     * MUTATION: the editor's item settles unsaved work before the handler runs (`settleUnsavedWork()` in
     * `pageMenuItem`), and this fails.
     */
    @Test
    public void testDeleteAnsweredNoLeavesTheWindowAsItWas() throws Exception
    {
        String page = "2 - Bottom";
        Watched editor = editPage(page, false);

        turnASquare(editor);

        Map<String, String> before = fingerprint();

        try (Answering answering = pressing("ui.no"))
        {
            click(editor, DELETE);

            awaitQuestions(answering, 1, "Delete Current Page in the editor");
            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(deleteQuestion(page)), "a No to the delete asked more");
        }

        editor.isAsItWas(page);

        assertNothingChanged(before, "No");
    }

    /**
     * A rename to another page's name is refused with the Layouts menu's sentence, before anything is asked about
     * unsaved work; the folder is as it was, and the same window is on the same page with the edit still unsaved.
     *
     * MUTATION: the editor that asked refused as an open editor (`from == null &&` dropped in LayoutFileActions), and
     * this fails.
     */
    @Test
    public void testARenameToATakenNameIsRefusedAndLeavesTheWindowAsItWas() throws Exception
    {
        String taken = "1 - Main";
        String page = "2 - Bottom";
        Watched editor = editPage(page, false);

        turnASquare(editor);

        Map<String, String> before = fingerprint();

        try (Answering answering = answering(page, Answering.type(taken), Answering.pressAt(0)))
        {
            click(editor, RENAME);

            awaitQuestions(answering, 2, "a rename to a taken name");
            Components.settle();

            assertEquals(answering.asked(), Arrays.asList(page, takenRefusal(taken)), "what the refused rename asked");
        }

        editor.isAsItWas(page);

        assertNothingChanged(before, "a refused rename");
    }

    /**
     * Cancel at the name, with a square turned and unsaved, asks nothing about the unsaved work, and leaves the same
     * window open on the same page with the turn still there to save.
     *
     * MUTATION: the editor's item settles unsaved work before the handler asks for the name (`settleUnsavedWork()` in
     * `pageMenuItem`), and this fails.
     */
    @Test
    public void testACancelAtTheNameLeavesTheSameWindowOnTheSamePage() throws Exception
    {
        String page = "3 - Top Parking";
        Watched editor = editPage(page, false);

        turnASquare(editor);

        Map<String, String> before = fingerprint();

        try (Answering answering = pressing("ui.cancel"))
        {
            click(editor, RENAME);

            awaitQuestions(answering, 1, "Rename Current Page in the editor");
            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(page), "a Cancel at the name asked more");
        }

        editor.isAsItWas(page);

        assertNothingChanged(before, "a Cancel");
    }

    /**
     * While a route runs, each of the three items is refused in one dialog, the run refusal, over the editor: no
     * name is asked for and nothing about unsaved work; the pages and the folder are as they were and the same window
     * is on the same page.
     *
     * MUTATION: the editor's own run refusal dropped (`runPageAction`), so Add and Rename ask for a name first, and
     * this fails.
     */
    @Test
    public void testTheItemsRefuseWhileARouteRunsInOneDialog() throws Exception
    {
        assertTheItemsAreRefusedInOneDialogWhileARouteRuns("2 - Bottom", ADD, RENAME, DELETE);
    }

    /**
     * While a route runs, Duplicate and Combine are each refused in one dialog, the run refusal, over the editor:
     * nothing about unsaved work or a name is asked; the pages and the folder are as they were and the same window is
     * on the same page.
     *
     * MUTATION: the editor's own run refusal dropped (`runPageAction`) and Combine's asked over the main window
     * (`refuseWhileARunHoldsTheSetup(this.ui)` in `combineLinkedPages`), and this fails.
     */
    @Test
    public void testDuplicateAndCombineRefuseWhileARouteRunsInOneDialog() throws Exception
    {
        assertTheItemsAreRefusedInOneDialogWhileARouteRuns("1 - Main", DUPLICATE, COMBINE);
    }

    /**
     * Edits the page with a route running and clicks each item in turn: each is refused in one dialog, the run
     * refusal, over the editor, and the pages, the folder and the window are as they were.
     */
    private void assertTheItemsAreRefusedInOneDialogWhileARouteRuns(String page, String... items) throws Exception
    {
        Watched editor = editPage(page, false);

        turnASquare(editor);

        Map<String, String> before = fingerprint();

        aRouteRuns();

        for (String item : items)
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                click(editor, item);

                awaitQuestions(answering, 1, I18n.t(item) + " while a route runs");
                Components.settle();

                assertEquals(answering.asked(), Collections.singletonList(I18n.t("ui.main.errorNoEditsWhileRunning")),
                    I18n.t(item) + " was not refused in one dialog while a route runs");

                assertAskedOver(editor, answering, 1);
            }
        }

        editor.isAsItWas(page);

        assertNothingChanged(before, "a page action while a route runs");
    }

    /**
     * With the main window showing another page, Rename and then Delete in the editor act on the page being edited:
     * the name offered and the page renamed are the editor's, and so are the page asked about and deleted; the page
     * the main window shows is untouched.
     *
     * MUTATION: the editor does not select its page in the main window before the action (`pageMenuItem`), and this
     * fails.
     */
    @Test
    public void testTheItemsActOnTheEditedPageWhenTheMainWindowShowsAnother() throws Exception
    {
        String page = "5 - Test";
        String renamed = "5 - Renamed";
        String elsewhere = "2 - Bottom";
        Watched editor = editPage(page, false);

        showInTheMainWindow(elsewhere);

        try (Answering answering = typing(renamed))
        {
            click(editor, RENAME);

            awaitQuestions(answering, 1, "Rename Current Page in the editor");
            assertEquals(answering.asked().get(0), page, "the rename offered the main window's page, not the edited one");
            awaitShown(editor, renamed);
        }

        assertTrue(model.getLayoutList().contains(elsewhere), "the main window's page was renamed: "
            + model.getLayoutList());
        assertFalse(model.getLayoutList().contains(page), "the edited page was not renamed: " + model.getLayoutList());

        showInTheMainWindow(elsewhere);

        try (Answering answering = pressing("ui.yes"))
        {
            click(editor, DELETE);

            awaitQuestions(answering, 1, "Delete Current Page in the editor");
            assertEquals(answering.asked().get(0), deleteQuestion(renamed), "the delete asked about another page than the"
                + " edited one");
            awaitGone(renamed);
            awaitAnotherThan(renamed, editor);
        }

        assertTrue(model.getLayoutList().contains(elsewhere), "the main window's page was deleted: "
            + model.getLayoutList());
        assertTrue(pageFile(elsewhere).isFile(), "the main window's page has lost its file");

        editor.wasNeverClosed();
    }

    /**
     * A square turned and unsaved, then Rename: the name is asked for first, then the unsaved work, and Save writes the
     * turn into the page that the rename then moves, so the renamed page's file has it.
     *
     * MUTATION: Save's answer not written (`saveBeforeLeaving` returns true without saving), and this fails.
     */
    @Test
    public void testSaveThenRenameKeepsTheEditUnderTheNewName() throws Exception
    {
        String page = "5 - Test";
        String renamed = "5 - Renamed";
        Watched editor = editPage(page, false);
        int[] turned = turnASquare(editor);

        try (Answering answering = answering(unsavedQuestion(), Answering.press(I18n.t("layout.ui.switchSave")),
            Answering.type(renamed)))
        {
            click(editor, RENAME);

            awaitQuestions(answering, 2, "the rename with unsaved work");
            assertEquals(answering.asked().subList(0, 2), Arrays.asList(page, unsavedQuestion()), "the name and the"
                + " unsaved work were not asked in that order");
            awaitShown(editor, renamed);
        }

        editor.wasNeverClosed();

        assertFalse(pageFile(page).exists(), "the page's file is still there under its old name");

        assertEquals(model.getLayout(renamed).getComponent(turned[0], turned[1]).getOrientation(), turned[2], "the"
            + " saved turn is not in the renamed page as read back from its file");

        assertFalse(Components.onTheEventThread(editor.window::canUndo), "the editor still has unsaved work after"
            + " Save");
    }

    /**
     * Rename Current Page with a square turned and unsaved asks its own question, not the sidebar's: no page or mode
     * was chosen and the window stays, so it must not talk of changing either or of the editor closing.
     *
     * MUTATION: `settleUnsavedWork` asks `layout.ui.confirmSwitchWithUnsavedWork` for a page action too, and this
     * fails.
     */
    @Test
    public void testRenameAsksItsOwnQuestionAboutUnsavedWork() throws Exception
    {
        String page = "5 - Test";
        Watched editor = editPage(page, false);

        turnASquare(editor);

        try (Answering answering = answering(page, Answering.type("5 - Renamed"),
            Answering.press(I18n.t("layout.ui.switchCancel"))))
        {
            click(editor, RENAME);

            awaitQuestions(answering, 2, "the rename with unsaved work");
            Components.settle();

            String question = answering.asked().get(1);

            assertFalse(question.equals(I18n.t("layout.ui.confirmSwitchWithUnsavedWork")),
                "Rename Current Page asked the page-or-mode switch's question, though it changes neither: " + question);

            assertEquals(question, unsavedQuestion(), "Rename Current Page asked something else about the unsaved work");
        }

        editor.isAsItWas(page);
    }

    /**
     * Every question the items ask hangs off the editor: the name, a refusal, the delete question and the unsaved-work
     * question (answered Cancel, which leaves the window as it was).
     *
     * MUTATION: the name asked over the main window (`promptUserForLayout(this, ...)`), and this fails.
     */
    @Test
    public void testEveryQuestionHangsOffTheEditor() throws Exception
    {
        String page = "2 - Bottom";
        Watched editor = editPage(page, false);

        try (Answering answering = answering(page, Answering.type("1 - Main"), Answering.pressAt(0)))
        {
            click(editor, RENAME);

            awaitQuestions(answering, 2, "the rename to a taken name");
            assertAskedOver(editor, answering, 2);
        }

        try (Answering answering = pressing("ui.no"))
        {
            click(editor, DELETE);

            awaitQuestions(answering, 1, "Delete Current Page in the editor");
            assertAskedOver(editor, answering, 1);
        }

        turnASquare(editor);

        try (Answering answering = answering(unsavedQuestion(), Answering.press(I18n.t("layout.ui.switchCancel")),
            Answering.type("P6 Blank")))
        {
            click(editor, ADD);

            awaitQuestions(answering, 2, "the add with unsaved work");
            Components.settle();
            assertAskedOver(editor, answering, 2);
        }

        editor.isAsItWas(page);

        assertFalse(model.getLayoutList().contains("P6 Blank"), "a Cancel at the unsaved work added the page");
    }

    /**
     * Duplicate Current Page, with a square turned and unsaved, asks only about the unsaved work; answered Save, it
     * writes a copy of the saved page under the Layouts menu's name for it, and the same window shows the copy.
     *
     * MUTATION: the duplicate hands the layout actions no editor (`pageActionFrom` as null in
     * `duplicateOrRenameCurrentLayout`), so the editor is refused as an open one, and this fails.
     */
    @Test
    public void testDuplicateShowsTheCopyInTheSameWindow() throws Exception
    {
        String page = "3 - Top Parking";
        String copy = page + " copy";
        Watched editor = editPage(page, false);
        int[] turned = turnASquare(editor);

        try (Answering answering = answering(unsavedQuestion(), Answering.press(I18n.t("layout.ui.switchSave")),
            Answering.pressAt(0)))
        {
            click(editor, DUPLICATE);

            awaitPage(copy);
            awaitShown(editor, copy);
            awaitQuestions(answering, 2, "a copy left out of autonomy");
            Components.settle();

            assertEquals(answering.asked(), Arrays.asList(unsavedQuestion(), leftOut(copy)),
                "what Duplicate Current Page asked and said");

            assertAskedOver(editor, answering, 2);
        }

        editor.wasNeverClosed();

        assertACopyIsWritten(page, copy);

        assertEquals(model.getLayout(copy).getComponent(turned[0], turned[1]).getOrientation(), turned[2], "the"
            + " saved turn is not in the copy");
    }

    /**
     * Combine Linked Pages, from a page with links, answered with a name, writes the combined page, kept out of
     * autonomy, and the same window shows the page the main window ends on, the combined one.
     *
     * MUTATION: the combine arrives on the page it left (`editor.arriveOn(null)` in `combineOnAWorker`), and this
     * fails.
     */
    @Test
    public void testCombineShowsTheCombinedPageInTheSameWindow() throws Exception
    {
        String page = "1 - Main";
        String combined = "P6 Combined";
        Watched editor = editPage(page, false);

        try (Answering answering = typing(combined))
        {
            click(editor, COMBINE);

            awaitQuestions(answering, 1, "Combine Linked Pages in the editor");
            assertAsksWhatToCallTheCombinedPage(answering);
            awaitPage(combined);
            awaitShown(editor, combined);
        }

        editor.wasNeverClosed();

        assertEquals(String.valueOf(Components.onTheEventThread(() -> pageList().getSelectedItem())), combined,
            "the main window does not end on the combined page");

        assertACombinedPageIsWritten(page, combined);
    }

    /**
     * Combine's name and its refusal of a taken name, and Duplicate's unsaved-work question (answered Cancel), all hang
     * off the editor, and leave the window as it was.
     *
     * MUTATION: Combine's name asked over the main window (`showInputDialog(this.ui, ...)`), and this fails.
     */
    @Test
    public void testCombineAndDuplicateAskOverTheEditor() throws Exception
    {
        String page = "1 - Main";
        String taken = "2 - Bottom";
        Watched editor = editPage(page, false);

        try (Answering answering = Answering.start(message -> message.startsWith(I18n.t("layout.ui.promptCombinedPageName"))
            ? Answering.type(taken) : Answering.pressAt(0)))
        {
            click(editor, COMBINE);

            awaitQuestions(answering, 2, "a combine to a taken name");
            Components.settle();

            assertEquals(answering.asked().get(1), takenRefusal(taken), "a combine to a taken name was not refused");
            assertAskedOver(editor, answering, 2);
        }

        turnASquare(editor);

        try (Answering answering = pressing("layout.ui.switchCancel"))
        {
            click(editor, DUPLICATE);

            awaitQuestions(answering, 1, "Duplicate with unsaved work");
            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(unsavedQuestion()), "what Duplicate with unsaved work"
                + " asked");
            assertAskedOver(editor, answering, 1);
        }

        editor.isAsItWas(page);

        assertEquals(model.getLayoutList().size(), 5, "a refused or canceled action changed the pages: "
            + model.getLayoutList());
    }

    /**
     * Combine on a page with no links says so over the editor, and leaves the same window on the same page.
     *
     * MUTATION: the "nothing linked" message shown over the main window (`showMessageDialog(this.ui, ...)` in
     * `combineLinkedPages`), and this fails.
     */
    @Test
    public void testCombineWithNoLinksSaysSoOverTheEditor() throws Exception
    {
        String page = "5 - Test";
        Watched editor = editPage(page, false);
        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            click(editor, COMBINE);

            awaitQuestions(answering, 1, "Combine on a page with no links");
            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(I18n.t("layout.ui.infoNothingLinkedFromHere")),
                "what Combine on a page with no links asked");
            assertAskedOver(editor, answering, 1);
        }

        editor.wasNeverClosed();

        assertTrue(editor.shows(page), "the editor left its page: " + titles());

        assertNothingChanged(before, "Combine with nothing linked");
    }

    // ------------------------------------------------------------------------------- Edit/Add Pages... and the Tools menu

    /**
     * Layouts > Edit/Add Pages... stands where the Manage Pages menu was, which is hidden, and opens the layout editor
     * on the main window's page, with no menu open: the page actions are the icons in its sidebar (FR-174).
     *
     * MUTATION: the editor opens its Tools menu after Manage Pages... (a `doClick` on the menu from
     * `LayoutMenus.openManagePages`), and this fails.
     */
    @Test
    public void testManagePagesOpensTheEditorWithNoMenuOpen() throws Exception
    {
        String page = "2 - Bottom";
        JMenuItem item = managePages();

        showInTheMainWindow(page);
        openTheLayoutsMenu();

        assertFalse(hiddenPagesMenu().isVisible(), "the Layouts menu still shows the Manage Pages menu");

        List<Component> all = theLayoutsMenusItems();

        assertEquals(all.indexOf(item) + 1, all.indexOf(hiddenPagesMenu()), "Edit/Add Pages... is not where the hidden"
            + " Manage Pages menu is");

        assertTrue(item.isEnabled(), "precondition: Manage Pages... is grayed with a page loaded");

        try (Answering answering = Answering.start(message -> null))
        {
            Components.press(item);

            assertTrue(Components.waitFor(() -> editorOn(page) != null, 15000), "Manage Pages... opened no editor on "
                + page + ": " + titles());

            Components.settle();

            assertFalse(toolsMenuIsOpen(editorOn(page)), "Manage Pages... popped the editor's Tools menu open");
            assertEquals(answering.asked(), Collections.emptyList(), "Manage Pages... asked something");
        }

        assertEquals(editors().size(), 1, "more than one editor is open: " + titles());
        assertNull(Components.popupShowing(), "a menu is showing");
        assertNotNull(iconOf(editorOn(page), ADD), "the editor Manage Pages... opened has no Add icon");
    }

    /**
     * Edit/Add Pages... opens the track diagram editor though the autonomy editor was the last one used (FR-348), and
     * leaves the Edit button's memory of that alone.
     *
     * MUTATION: in `LayoutMenus.openManagePages`, pass null for the mode as the Edit button does, and this fails.
     */
    @Test
    public void testManagePagesOpensTheTrackEditorThoughAutonomyWasUsedLast() throws Exception
    {
        String page = "2 - Bottom";
        String was = TrainControlUI.getPrefs().get(Preference.EDIT_OPENS_AUTONOMY.key, null);

        TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, true);

        try
        {
            showInTheMainWindow(page);
            openTheLayoutsMenu();
            Components.press(managePages());

            assertTrue(Components.waitFor(() -> editorOn(page) != null, 15000), "no editor on " + page + ": " + titles());
            Components.settle();

            assertFalse(Components.onTheEventThread(editorOn(page)::isAutonomyMode), "the autonomy editor opened");
            assertTrue(Preference.EDIT_OPENS_AUTONOMY.flag(), "the Edit button forgot the editor used last");
        }
        finally
        {
            if (was == null) TrainControlUI.getPrefs().remove(Preference.EDIT_OPENS_AUTONOMY.key);
            else TrainControlUI.getPrefs().put(Preference.EDIT_OPENS_AUTONOMY.key, was);
        }
    }

    /**
     * The Layouts menu has one entry for the page editor, named Edit/Add Pages..., and no Edit Layout Page submenu
     * beside it (OB-434).
     *
     * MUTATION: mount the page-per-item submenu again after Edit/Add Pages (or restore the old label), and this fails.
     */
    @Test
    public void testTheLayoutsMenuHasEditAddPagesAndNoEditLayoutPageSubmenu() throws Exception
    {
        openTheLayoutsMenu();

        List<String> texts = Components.onTheEventThread(() -> theLayoutsMenusItems().stream()
            .filter(item -> item.isVisible() && item instanceof AbstractButton)
            .map(item -> ((AbstractButton) item).getText()).collect(Collectors.toList()));

        assertTrue(texts.contains(I18n.t("ui.main.toolbar.managePages")), "the Layouts menu has no Edit/Add Pages...: " + texts);
        assertFalse(texts.contains("Edit Layout Page"), "the Layouts menu still has an Edit Layout Page submenu: " + texts);
        assertFalse(texts.contains("Manage Pages..."), "the Layouts menu still says Manage Pages...: " + texts);
    }

    /**
     * With an editor already open on one page and the main window on another, Manage Pages... is lit, brings that
     * editor forward, and opens no second editor nor moves it off its page, nor opens a menu.
     *
     * MUTATION: Manage Pages... grayed with an editor open (`setEnabled(live)` in `applyLayoutEditingAvailability`),
     * and this fails.
     */
    @Test
    public void testManagePagesBringsTheOpenEditorForward() throws Exception
    {
        String page = "5 - Test";
        Watched editor = editPage(page, false);

        showInTheMainWindow("2 - Bottom");
        openTheLayoutsMenu();

        assertTrue(managePages().isEnabled(), "Manage Pages... is grayed with an editor open");

        try (Answering answering = Answering.start(message -> null))
        {
            Components.press(managePages());
            Components.settle();

            assertFalse(toolsMenuIsOpen(editor.window), "the open editor's Tools menu was opened");
            assertEquals(answering.asked(), Collections.emptyList(), "Manage Pages... asked something");
        }

        editor.wasNeverClosed();

        assertTrue(editor.shows(page), "the editor left its page: " + titles());
    }

    /**
     * Manage Pages... is grayed when the hidden menu is: during a run, saying why, and given back with its own tooltip
     * after; and with no local layout.  Lit again at rest.
     *
     * MUTATION: Manage Pages... left out of the run's graying (`greyForTheRun(managePagesItem, ...)` in
     * `guardLayoutMenu`), and this fails.
     */
    @Test
    public void testManagePagesIsGrayedWhenTheHiddenMenuWouldBe() throws Exception
    {
        JMenuItem item = managePages();
        JMenu hidden = hiddenPagesMenu();

        openTheLayoutsMenu();

        assertTrue(item.isEnabled() && hidden.isEnabled(), "precondition: grayed at rest");

        String tip = item.getToolTipText();

        aRouteRuns();
        openTheLayoutsMenu();

        assertFalse(hidden.isEnabled(), "precondition: the hidden menu is lit while a route runs");
        assertFalse(item.isEnabled(), "Manage Pages... is lit while a route runs");
        assertTrue(String.valueOf(item.getToolTipText()).contains(I18n.t("ui.main.errorNoEditsWhileRunning")),
            "Manage Pages... grayed for the run does not say why: " + item.getToolTipText());

        model.getRoute(PROBE).stopExecuting();

        assertTrue(Components.waitFor(() -> !ui.aRunHoldsTheSetup(), 10000), "precondition: the route still holds");

        openTheLayoutsMenu();

        assertTrue(item.isEnabled(), "Manage Pages... stayed grayed after the route stopped");
        assertEquals(item.getToolTipText(), tip, "Manage Pages... did not get its own tooltip back");

        Preferences prefs = TrainControlUI.getPrefs();
        String folder = prefs.get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        try
        {
            // A Central Station layout, as switching to one stores it
            prefs.put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
            openTheLayoutsMenu();

            assertFalse(hidden.isEnabled(), "precondition: the hidden menu is lit with no local layout");
            assertFalse(item.isEnabled(), "Manage Pages... is lit with no local layout");
        }
        finally
        {
            prefs.put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, folder);
        }

        openTheLayoutsMenu();

        assertTrue(item.isEnabled(), "Manage Pages... stayed grayed with the local layout back");
    }

    /**
     * FR-174: the editor's menu is called Tools, and holds only what has no icon: Sort Pages by Name, a separator, and
     * Combine Linked Pages, then (FR-055) a separator and Find a Point.  The page actions with icons are not in it.
     *
     * MUTATION: put Add Blank Page back in `mountPageMenu`, or the title back to Manage Pages, and this fails.
     */
    @Test
    public void testTheToolsMenuHoldsSortCombineAndFind() throws Exception
    {
        Watched editor = editPage("1 - Main", false);
        JMenu menu = toolsMenu(editor.window);

        assertNotNull(menu, "the layout editor has no Tools menu");

        assertNull(menuCalled(editor.window, "ui.main.toolbar.modifyLayout"), "the editor still has a Manage Pages menu");

        List<String> items = Components.onTheEventThread(() -> Arrays.stream(menu.getMenuComponents())
            .map(part -> part instanceof JSeparator ? "|" : ((JMenuItem) part).getText()).collect(Collectors.toList()));

        assertEquals(items, Arrays.asList(I18n.t(SORT), "|", I18n.t(COMBINE), "|", I18n.t("layout.ui.menuFindAPoint")),
            "the Tools menu's items, | for a separator");
    }

    /**
     * Sort Pages by Name on a layout already in name order changes nothing and says nothing: no dialog, no write, the
     * same window on the same page with its unsaved work.
     *
     * MUTATION: `sortPagesByName` writes without comparing (the `sorted.equals(order)` return dropped), and the
     * folder's index is rewritten.
     */
    @Test
    public void testSortPagesByNameOnAnOrderedLayoutChangesNothing() throws Exception
    {
        sortPagesByName(false);
    }

    /**
     * Sort Pages by Name writes, so a running route refuses it in the run's one dialog, as the other page actions are.
     *
     * MUTATION: build Sort Pages by Name outside `pageMenuItem`, and the run does not refuse it.
     */
    @Test
    public void testSortPagesByNameIsRefusedWhileARouteRuns() throws Exception
    {
        sortPagesByName(true);
    }

    private void sortPagesByName(boolean routeRuns) throws Exception
    {
        String page = "2 - Bottom";
        Watched editor = editPage(page, false);

        turnASquare(editor);
        showInTheMainWindow("1 - Main");

        if (routeRuns) aRouteRuns();

        List<String> pages = model.getLayoutList();
        Map<String, String> before = fingerprint();

        assertNotNull(toolsMenu(editor.window), "the layout editor has no Tools menu");

        Components.press(toolsMenu(editor.window));

        assertTrue(Components.waitFor(() -> toolsMenuIsOpen(editor.window), 10000), "the editor's Tools menu did not open");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            click(editor, SORT);

            if (routeRuns) awaitQuestions(answering, 1, "Sort Pages by Name while a route runs");

            Components.settle();

            assertEquals(answering.asked(), routeRuns ? Collections.singletonList(I18n.t("ui.main.errorNoEditsWhileRunning"))
                : Collections.emptyList(), "what Sort Pages by Name said" + (routeRuns ? " while a route runs"
                : " on a layout already in name order"));

            assertAskedOver(editor, answering, routeRuns ? 1 : 0);
        }

        editor.isAsItWas(page);

        assertEquals(model.getLayoutList(), pages, "Sort Pages by Name changed the pages");
        assertEquals(fingerprint(), before, "Sort Pages by Name changed the layout's folder");

        // Refused, or nothing to write: either way the main window is where it was
        assertEquals(String.valueOf(pageList().getSelectedItem()), "1 - Main", "Sort Pages by Name moved the main"
            + " window's page");
    }

    // ------------------------------------------------------------------------------------------- from the Layouts menu

    /**
     * Duplicate Current Page writes a copy of the page under a new name: the same squares, its own file, in the index
     * and the page list, and shown.
     */
    @Test
    public void testDuplicateCurrentPageWritesACopyOfThePage() throws Exception
    {
        String page = "3 - Top Parking";
        String copy = page + " copy";

        showInTheMainWindow(page);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            choose(DUPLICATE);

            awaitPage(copy);

            assertTrue(Components.waitFor(() -> copy.equals(pageList().getSelectedItem()), 15000), "the copy is not"
                + " shown in the page list: " + pageList().getSelectedItem());

            awaitQuestions(answering, 1, "a copy left out of autonomy");
            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(leftOut(copy)), "what Duplicate Current Page said");
        }

        assertACopyIsWritten(page, copy);

        assertTrue(tilesIn(pageFile(page)).size() > 10, "precondition: the page has too few squares to compare");
    }

    /**
     * A duplicate of a page in autonomy is left out of it, from the Layouts menu and from the editor, and still after
     * the editor's Cancel: the configuration stays loaded, and the setup has the errors it had (OB-661).
     *
     * MUTATION: leave `leaveOutOfAutonomy` out of `duplicateOrRenameCurrentLayout`, and the copy is in autonomy.
     */
    @Test
    public void testADuplicateOfAPageInAutonomyIsLeftOut() throws Exception
    {
        String page = "1 - Main";
        String copy = page + " copy";
        String second = copy + " " + I18n.t("layout.ui.copy");

        showInTheMainWindow(page);

        String running = ui.getActiveDiagramConfiguration();
        List<String> found = findings();

        assertNotNull(running, "precondition: no configuration is loaded");
        assertFalse(excluded().contains(page), "precondition: the page is out of autonomy");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            choose(DUPLICATE);

            awaitQuestions(answering, 1, "a copy left out of autonomy");
        }

        assertLeftOut(copy, running, found);

        Watched editor = editPage(page, false);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            click(editor, DUPLICATE);

            awaitQuestions(answering, 1, "a second copy left out of autonomy");
            assertEquals(answering.asked(), Collections.singletonList(leftOut(second)), "what Duplicate Current Page said");
            awaitShown(editor, second);
        }

        turnASquare(editor);

        try (Answering answering = pressing("ui.yes"))
        {
            Components.press(EditorWindow.cancelButton(editor.window));

            assertTrue(Components.waitFor(() -> !editor.window.isDisplayable(), 15000), "Cancel did not close the"
                + " editor, asked " + answering.asked());
        }

        Components.settle();

        assertLeftOut(copy, running, found);
        assertLeftOut(second, running, found);
    }

    /**
     * So is a copy named as another page's id: the other page stays in, on disk too (OB-808).
     *
     * MUTATION: leave `readTheIdsJustWritten` out of `leaveOutOfAutonomy`, and `2 - Bottom`, whose id is 1, goes out.
     */
    @Test
    public void testACopyNamedAsAnotherPagesIdIsLeftOut() throws Exception
    {
        String copy = "1";
        showInTheMainWindow("1 - Main");

        String running = ui.getActiveDiagramConfiguration();
        List<String> found = findings();
        assertEquals(idInTheSetup("2 - Bottom"), copy, "precondition: the id of 2 - Bottom");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.run(() -> ui.layoutFileActions().duplicateOrRenameCurrentLayout(copy, false, true, false, null));

            awaitQuestions(answering, 1, "a copy left out of autonomy");
        }
        Components.settle();

        assertLeftOut(copy, running, found);
        assertFalse(excluded().contains("2 - Bottom"), "2 - Bottom went out with it: " + excluded());
    }

    private void assertLeftOut(String copy, String running, List<String> found)
    {
        assertTrue(model.getLayoutList().contains(copy), "no page " + copy + ": " + model.getLayoutList());
        assertTrue(excluded().contains(copy), copy + " is in autonomy: excluded " + excluded());
        assertTrue(excludedInTheSetup().contains(idInTheSetup(copy)), copy + " is in autonomy on disk");
        assertEquals(ui.getActiveDiagramConfiguration(), running, "the configuration loaded after " + copy);
        assertEquals(findings(), found, "what the checks say after " + copy);
    }

    private List<String> findings()
    {
        return Components.onTheEventThread(() -> ui.autonomySession().checks().check().stream()
            .map(finding -> finding.getMessageKey()).sorted().collect(Collectors.toList()));
    }

    /**
     * With no autonomy setup, Duplicate Current Page says nothing and writes no setup (OB-661).
     *
     * MUTATION: `leaveOutOfAutonomy` answers true whether or not a setup exists, and the message comes up.
     */
    @Test
    public void testADuplicateWithoutASetupSaysNothing() throws Exception
    {
        String copy = "1 - Main copy";

        stopTheWindow();

        for (File file : new File(sandbox.getFolder(), "config/autonomy").listFiles()) Files.delete(file.toPath());

        startTheWindow(5);
        showInTheMainWindow("1 - Main");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            choose(DUPLICATE);

            assertTrue(Components.waitFor(() -> copy.equals(pageList().getSelectedItem()), 15000), "no copy was shown");

            Components.settle();

            assertEquals(answering.asked(), Collections.emptyList(), "Duplicate said something without a setup");
        }

        assertFalse(new File(sandbox.getFolder(), "config/autonomy/setup.json").exists(), "a setup was written");
    }

    /**
     * Rename Current Page, answered with a new name, moves the page's file, the index entry and the autonomy setup's
     * page name over to it, and keeps nothing under the old one.
     */
    @Test
    public void testRenameCurrentPageMovesItsFileAndItsSetup() throws Exception
    {
        String page = "5 - Test";
        String renamed = "5 - Renamed";
        String id = idInTheSetup(page);

        assertNotNull(id, "precondition: the setup does not know the page " + page);

        showInTheMainWindow(page);

        try (Answering answering = typing(renamed))
        {
            choose(RENAME);

            awaitQuestions(answering, 1, "Rename Current Page");
            assertTrue(answering.asked().get(0).contains(page), "the name offered is not the page's own: "
                + answering.asked());
            awaitRenamed(page, renamed);
        }

        assertTheFileAndTheSetupAreRenamed(page, renamed, id);

        assertTrue(index().contains(".name=" + renamed) && !index().contains(".name=" + page + "\n"),
            "the layout's index does not follow the rename:\n" + index());
    }

    /**
     * Add Blank Page, answered with a name, writes a page of that name with nothing on it.
     */
    @Test
    public void testAddBlankPageWritesAnEmptyPage() throws Exception
    {
        String blank = "P6 Blank";

        showInTheMainWindow("1 - Main");

        try (Answering answering = typing(blank))
        {
            choose(ADD);

            awaitQuestions(answering, 1, "Add Blank Page");
            awaitPage(blank);
        }

        assertABlankPageIsWritten(blank);
    }

    /**
     * Add Blank Page offers New Page 1, then the next number no page takes: a name differing only in case shares the
     * file, so it counts as taken too.  OK on the offer adds the page under it.
     *
     * MUTATION: offer "" as before, or test the numbers with `layoutList.contains` in `unusedNewPageName`, and this
     * fails.
     */
    @Test
    public void testAddBlankPageOffersTheFirstFreeNewPageName() throws Exception
    {
        String first = I18n.f("layout.ui.newPageName", 1);
        String second = I18n.f("layout.ui.newPageName", 2);
        String third = I18n.f("layout.ui.newPageName", 3);

        showInTheMainWindow("1 - Main");

        addBlankPage(null, first);

        // Taken in another case: the next offer skips it.
        addBlankPage(second.toUpperCase(), second);

        addBlankPage(null, third);

        assertTrue(model.getLayoutList().containsAll(Arrays.asList(first, second.toUpperCase(), third)),
            "the pages added: " + model.getLayoutList());
    }

    private void addBlankPage(String typed, String offered) throws Exception
    {
        try (Answering answering = Answering.start(message -> typed == null ? null : Answering.type(typed)))
        {
            choose(ADD);

            awaitQuestions(answering, 1, "Add Blank Page");
            assertEquals(answering.asked().get(0), offered, "Add Blank Page offered another name, with "
                + model.getLayoutList());
            awaitPage(typed == null ? offered : typed);
            Components.settle();
        }
    }

    /**
     * In every language, the suggestion is a name the box itself lets stand: its filter changes nothing on a key, at
     * New Page 1 or New Page 1000.
     *
     * MUTATION: give `messages_es.properties` back `Página nueva {0}`, and this fails.
     */
    @Test
    public void testEveryLanguagesSuggestionSurvivesTheNameBox() throws Exception
    {
        Locale was = I18n.getLocale();
        List<String> changed = new ArrayList<>();

        try
        {
            for (String language : LanguageFit.BUNDLED)
            {
                I18n.setLocale(new Locale(language));

                List<String> taken = new ArrayList<>();

                for (int x = 1; x < 1000; x++) taken.add(I18n.f("layout.ui.newPageName", x));

                for (List<String> pages : Arrays.asList(new ArrayList<String>(), taken))
                {
                    String offered = LayoutPageEdit.unusedNewPageName(pages);
                    JTextField box = new JTextField(offered);

                    Reflect.call(TrainControlUI.class, null, "validateLayoutName", new KeyEvent(box, KeyEvent.KEY_RELEASED,
                        0, 0, KeyEvent.VK_END, KeyEvent.CHAR_UNDEFINED));

                    if (!box.getText().equals(offered)) changed.add(language + ": " + offered + " -> " + box.getText());
                }
            }
        }
        finally
        {
            I18n.setLocale(was);
        }

        assertTrue(changed.isEmpty(), "the name box rewrites the suggestion on the first key: " + changed);
    }

    /**
     * Add Blank Page refuses a name another page has, or one differing from it only in case, naming that page, and the
     * folder is left as it was.
     *
     * MUTATION: drop the file-sharing check (`pageUsingTheFileOf`) from `duplicateOrRenameCurrentLayout`, and this fails.
     */
    @Test
    public void testAddBlankPageRefusesATakenName() throws Exception
    {
        showInTheMainWindow("1 - Main");

        Map<String, String> before = fingerprint();

        for (String taken : Arrays.asList("2 - Bottom", "2 - BOTTOM"))
        {
            try (Answering answering = answering(I18n.f("layout.ui.newPageName", 1), Answering.type(taken),
                Answering.press(I18n.t("ui.ok"))))
            {
                choose(ADD);

                awaitQuestions(answering, 2, "Add Blank Page to the taken name " + taken);
                assertEquals(answering.asked().get(1), takenRefusal("2 - Bottom"));
                Components.settle();
            }
        }

        assertEquals(fingerprint(), before, "a refused Add Blank Page changed the layout's folder");
    }

    /**
     * Delete Current Page, answered Yes, removes the page's file, its index entry and its name in the setup.
     */
    @Test
    public void testDeleteCurrentPageAnsweredYesRemovesThePage() throws Exception
    {
        String page = "4 - Combined";

        showInTheMainWindow(page);

        try (Answering answering = pressing("ui.yes"))
        {
            choose(DELETE);

            awaitQuestions(answering, 1, "Delete Current Page");
            assertEquals(answering.asked().get(0), deleteQuestion(page));
            awaitGone(page);
        }

        assertThePageIsDeleted(page);
        assertEquals(model.getLayoutList().size(), 4, "the delete took more than the one page: " + model.getLayoutList());
    }

    /**
     * Delete Current Page answered No leaves the folder as it was, byte for byte.
     */
    @Test
    public void testDeleteAnsweredNoLeavesTheFolderAsItWas() throws Exception
    {
        showInTheMainWindow("2 - Bottom");

        Map<String, String> before = fingerprint();

        try (Answering answering = pressing("ui.no"))
        {
            choose(DELETE);

            awaitQuestions(answering, 1, "Delete Current Page");
            Components.settle();
        }

        assertNothingChanged(before, "No");
    }

    /**
     * Renaming a page to another page's name is refused, naming the page in the way, and the folder is left as it was.
     */
    @Test
    public void testRenameToATakenNameIsRefusedAndChangesNothing() throws Exception
    {
        String taken = "1 - Main";

        showInTheMainWindow("2 - Bottom");

        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> message.contains("2 - Bottom")
            ? Answering.type(taken) : Answering.press(I18n.t("ui.ok"))))
        {
            choose(RENAME);

            awaitQuestions(answering, 2, "a rename to a taken name");
            assertEquals(answering.asked().get(1), takenRefusal(taken));
            Components.settle();
        }

        assertEquals(fingerprint(), before, "a refused rename changed the layout's folder");
    }

    /**
     * Combine Linked Pages, from a page with links, answered with a name, writes one page holding this page and every
     * page it links to, and keeps it out of autonomy, since its squares are drawings of squares on the other pages.
     */
    @Test
    public void testCombineLinkedPagesWritesOnePageOutOfAutonomy() throws Exception
    {
        String page = "1 - Main";
        String combined = "P6 Combined";

        showInTheMainWindow(page);

        try (Answering answering = typing(combined))
        {
            choose(COMBINE);

            awaitQuestions(answering, 1, "Combine Linked Pages");
            assertAsksWhatToCallTheCombinedPage(answering);
            awaitPage(combined);
        }

        assertACombinedPageIsWritten(page, combined);
    }

    /**
     * Combine Linked Pages leaves the new page out of the setup on the event thread (OB-613), where the window's own
     * edits are made: with that thread held once the name is given, the page is in the index and not yet in the setup.
     *
     * MUTATION: run `combineOnAWorker`'s exclusion on the worker again, and this fails.
     */
    @Test
    public void testCombineWritesTheSetupOnTheEventThread() throws Exception
    {
        String combined = "P6 Combined";

        showInTheMainWindow("1 - Main");

        AbstractButton item = menuItem(COMBINE);

        try (Answering answering = typing(combined))
        {
            Components.withTheEventThreadHeld(() ->
            {
                item.doClick();

                return null;
            }, () ->
            {
                assertTrue(Components.waitFor(() -> theIndexListsAlready(combined), 8000), "precondition: the page was not"
                    + " written while the event thread was held");

                assertTrue(Components.waitFor(() -> excluded().contains(combined) || combineWaitsForTheEventThread(),
                    8000), "precondition: Combine neither wrote the setup nor asked the event thread to");

                assertFalse(excluded().contains(combined), "the setup was written off the event thread");

                return null;
            });

            assertTrue(Components.waitFor(() -> excluded().contains(combined), 15000), "the combined page was never"
                + " left out of the setup");

            awaitPage(combined);
        }
    }

    private static boolean combineWaitsForTheEventThread()
    {
        return Thread.getAllStackTraces().values().stream().map(Arrays::toString).anyMatch(frames ->
            frames.contains("LayoutFileActions.") && frames.contains("combineOnAWorker")
            && frames.contains("invokeAndWait"));
    }

    /** Whether the page list's file names the page; one half written does not yet. */
    private boolean theIndexListsAlready(String page)
    {
        try
        {
            return index().contains(".name=" + page);
        }
        catch (IOException halfWritten)
        {
            return false;
        }
    }

    /**
     * A failure in that write is said with its own words, as any other failure of Combine Linked Pages.
     *
     * MUTATION: in `combineOnAWorker`'s `catch`, take `failed` for its cause, and the message ends in "null".
     */
    @Test
    public void testAFailureWhileCombineWritesTheSetupIsSaidInItsOwnWords() throws Exception
    {
        String combined = "P6 Combined";
        String why = "OB-613: the setup would not take it";

        showInTheMainWindow("1 - Main");

        AutonomySession session = ui.autonomySession();
        Object pages = Reflect.get(AutonomySession.class, session, "pages");

        // The session's pages, which refuse to be walked once the combined page is left out
        @SuppressWarnings("unchecked")
        List<Object> refusing = new ArrayList<Object>((List<Object>) pages)
        {
            @Override
            public Iterator<Object> iterator()
            {
                if (excluded().contains(combined)) throw new IllegalStateException(why);

                return super.iterator();
            }
        };

        try (Answering answering = Answering.start(message ->
            message.startsWith(I18n.t("layout.ui.promptCombinedPageName")) ? Answering.type(combined) : Answering.pressAt(0)))
        {
            setThePages(session, refusing);
            choose(COMBINE);

            awaitQuestions(answering, 2, "a Combine that failed");
            assertEquals(answering.asked().get(1), I18n.f("layout.ui.errorSavingLayoutWithMessage", why));
        }
        finally
        {
            setThePages(session, pages);
        }
    }

    private static void setThePages(AutonomySession session, Object pages)
    {
        Components.run(() -> Reflect.set(AutonomySession.class, session, "pages", pages));
    }

    /**
     * Combine Linked Pages on a page with no links says there is nothing to combine, and changes nothing.
     */
    @Test
    public void testCombineWithNoLinksSaysSoAndChangesNothing() throws Exception
    {
        showInTheMainWindow("5 - Test");

        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> null))
        {
            choose(COMBINE);

            awaitQuestions(answering, 1, "Combine Linked Pages on a page with no links");
            assertEquals(answering.asked().get(0), I18n.t("layout.ui.infoNothingLinkedFromHere"));
            Components.settle();
        }

        assertNothingChanged(before, "the refusal");
    }

    // ------------------------------------------------------------------------------------------- choosing and answering

    /** Chooses an item of the main window's menu bar, by its text's key. */
    private void choose(String key)
    {
        Components.press(menuItem(key));
    }

    private AbstractButton menuItem(String key)
    {
        final AbstractButton item = Components.withText(ui, I18n.t(key));

        assertNotNull(item, "the window has no " + I18n.t(key));

        return item;
    }

    /** Presses the editor's own icon or menu item for this action. */
    private static void click(Watched editor, String key)
    {
        AbstractButton icon = iconOf(editor.window, key);
        AbstractButton item = icon != null ? icon : Components.withText(editor.window, I18n.t(key));

        assertNotNull(item, "the layout editor has no " + I18n.t(key));

        // An item of an open menu closes it first, as a click on it does
        if (item instanceof JMenuItem) Mouse.choose((JMenuItem) item);
        else Components.press(item);
    }

    /** The sidebar's icon for this action, or null: an icon has no text, and is known by its tooltip (FR-174). */
    private static JButton iconOf(LayoutEditor editor, String key)
    {
        return Components.find(editor, JButton.class, button -> I18n.t(key).equals(button.getToolTipText())
            && "toolBarButton".equals(button.getClientProperty("JButton.buttonType")));
    }

    /** Deletes the page shown with Delete Current Page, answered Yes, and waits until it is gone. */
    private void deleteFromTheMenu(String page) throws Exception
    {
        try (Answering answering = pressing("ui.yes"))
        {
            choose(DELETE);

            awaitGone(page);
            Components.settle();
        }
    }

    private static Answering typing(String text)
    {
        return Answering.start(message -> Answering.type(text));
    }

    private static Answering pressing(String button)
    {
        return Answering.start(message -> Answering.press(I18n.t(button)));
    }

    /** Gives one question an answer of its own, and any other question the second. */
    private static Answering answering(String question, Answering.Answer itsAnswer, Answering.Answer otherwise)
    {
        return Answering.start(message -> message.equals(question) ? itsAnswer : otherwise);
    }

    /** Yes to the question, OK to an error. */
    private Answering.Answer yesThenOk(String message)
    {
        return Answering.press(I18n.t(message.startsWith(savingFailed()) ? "ui.ok" : "ui.yes"));
    }

    private static String savingFailed()
    {
        return I18n.t("layout.ui.errorSavingLayoutWithMessage").replace("{0}", "");
    }

    private static String unsavedQuestion()
    {
        return I18n.t("layout.ui.confirmPageActionWithUnsavedWork");
    }

    private static String deleteQuestion(String page)
    {
        return I18n.f("layout.ui.confirmDeleteLayoutPageAreYouSure", page);
    }

    private static String takenRefusal(String page)
    {
        return I18n.f("layout.ui.errorPageAlreadyExistsDeleteOrRenameFirst", page);
    }

    private static String leftOut(String page)
    {
        return I18n.f("layout.ui.infoPageLeftOutOfAutonomy", page);
    }

    // -------------------------------------------------------------------------------------------------- what came of it

    /** Waits until this many questions, refusals and messages have come up. */
    private static void awaitQuestions(Answering answering, int count, String what)
    {
        assertTrue(answering.awaitAsked(count, 15000), what + " asked " + answering.asked() + ", not " + count + " times");
    }

    /** Exactly this many questions were asked, each over the editor. */
    private static void assertAskedOver(Watched editor, Answering answering, int count)
    {
        assertEquals(answering.questions().size(), count, "the questions seen: " + answering.asked());

        for (Answering.Question question : answering.questions())
        {
            assertSame(question.owner, editor.window, "\"" + question.message + "\" does not hang off the editor");
        }
    }

    private static void assertAsksWhatToCallTheCombinedPage(Answering answering)
    {
        assertEquals(answering.asked().get(0).split("\n")[0], I18n.t("layout.ui.promptCombinedPageName"),
            "Combine Linked Pages did not ask what to call the page");
    }

    private void awaitPage(String page)
    {
        assertTrue(Components.waitFor(() -> model.getLayoutList().contains(page), 15000), "no page called " + page
            + " was made: " + model.getLayoutList());
    }

    private void awaitGone(String page)
    {
        assertTrue(Components.waitFor(() -> !model.getLayoutList().contains(page), 15000), "the page is still listed"
            + " after the delete: " + model.getLayoutList());
    }

    private void awaitRenamed(String page, String renamed)
    {
        assertTrue(Components.waitFor(() -> model.getLayoutList().contains(renamed) && !model.getLayoutList().contains(page),
            15000), "the page list after the rename: " + model.getLayoutList());
    }

    private static void awaitShown(Watched editor, String page)
    {
        assertTrue(Components.waitFor(() -> editor.shows(page), 15000), "the editor does not show " + page + ": "
            + titles());
    }

    private static void awaitAnotherThan(String deleted, Watched editor)
    {
        assertTrue(Components.waitFor(() -> editor.page() != null && !deleted.equals(editor.page()), 15000),
            "the editor does not show another page after the delete: " + titles());
    }

    /** The five pages and every file of the layout are as they were. */
    private void assertNothingChanged(Map<String, String> before, String by) throws Exception
    {
        assertEquals(model.getLayoutList().size(), 5, by + " changed the pages: " + model.getLayoutList());
        assertEquals(fingerprint(), before, by + " changed the layout's folder");
    }

    private void assertABlankPageIsWritten(String blank) throws Exception
    {
        assertTrue(pageFile(blank).isFile(), "the blank page has no file: " + pageFile(blank));
        assertEquals(tilesIn(pageFile(blank)), Collections.emptyList(), "the blank page has squares on it");
        assertTrue(index().contains(".name=" + blank), "the layout's index does not list the blank page");
    }

    private void assertTheFileAndTheSetupAreRenamed(String page, String renamed, String id)
    {
        assertTrue(pageFile(renamed).isFile(), "the renamed page has no file: " + pageFile(renamed));
        assertFalse(pageFile(page).exists(), "the page's file is still there under its old name");
        assertTrue(Components.waitFor(() -> renamed.equals(namesInTheSetup().get(id)), 10000), "the autonomy setup"
            + " does not call the page by its new name: " + namesInTheSetup());
    }

    private void assertThePageIsDeleted(String page) throws Exception
    {
        assertFalse(pageFile(page).exists(), "the deleted page's file is still there");
        assertFalse(index().contains(".name=" + page), "the layout's index still lists the deleted page");
        assertTrue(Components.waitFor(() -> !namesInTheSetup().containsValue(page), 10000), "the autonomy setup still"
            + " names the deleted page: " + namesInTheSetup());
    }

    private void assertACopyIsWritten(String page, String copy) throws Exception
    {
        assertTrue(pageFile(copy).isFile(), "the copy has no file of its own: " + pageFile(copy));
        assertEquals(tilesIn(pageFile(copy)), tilesIn(pageFile(page)), "the copy's squares are not the page's");
        assertTrue(index().contains(".name=" + copy), "the layout's index does not list the copy");
        assertTrue(pageFile(page).isFile(), "the page duplicated is gone");
    }

    /** The combined page holds more squares than the page it was made from, and is kept out of autonomy. */
    private void assertACombinedPageIsWritten(String page, String combined) throws Exception
    {
        assertTrue(pageFile(combined).isFile(), "the combined page has no file: " + pageFile(combined));

        int alone = tilesIn(pageFile(page)).size();

        // Filled after it is written and indexed, so waited for
        assertTrue(Components.waitFor(() -> grew(pageFile(combined), alone), 10000), "the combined page holds no"
            + " more than the page it was combined from");

        assertTrue(Components.waitFor(() -> idInTheSetup(combined) != null
            && excludedInTheSetup().contains(idInTheSetup(combined)), 10000), "the combined page is not kept out of"
            + " autonomy: excluded " + excludedInTheSetup() + ", pages " + namesInTheSetup());
    }

    // --------------------------------------------------------------------------------------------------------- the menus

    /** Layouts > Edit/Add Pages... */
    private JMenuItem managePages()
    {
        return (JMenuItem) menuItem("ui.main.toolbar.managePages");
    }

    /** The menu Edit/Add Pages... replaced, which stands hidden behind it. */
    private JMenu hiddenPagesMenu()
    {
        return MainWindow.part(ui, "modifyLocalLayoutMenu");
    }

    private List<Component> theLayoutsMenusItems()
    {
        return Components.onTheEventThread(() -> Arrays.asList(MainWindow.<JMenu>part(ui, "layoutMenu").getMenuComponents()));
    }

    /** Opens and shuts the Layouts menu, so its guard runs as it does for the user. */
    private void openTheLayoutsMenu()
    {
        JMenu layouts = MainWindow.part(ui, "layoutMenu");

        Components.run(() ->
        {
            layouts.setSelected(true);
            layouts.setSelected(false);
        });

        Components.settle();
    }

    private static JMenu toolsMenu(LayoutEditor editor)
    {
        return menuCalled(editor, "layout.ui.menuTools");
    }

    private static JMenu menuCalled(LayoutEditor editor, String key)
    {
        return Components.find(editor, JMenu.class, menu -> I18n.t(key).equals(menu.getText()));
    }

    private static boolean toolsMenuIsOpen(LayoutEditor editor)
    {
        JMenu menu = toolsMenu(editor);

        return menu != null && Components.onTheEventThread(menu::isPopupMenuVisible);
    }

    private void aRouteRuns()
    {
        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(PROBE, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the probe route could not be made");

        assertTrue(model.getRoute(PROBE).setExecuting(), "precondition: the probe route would not run");
    }

    // --------------------------------------------------------------------------------------------- the layout's folder

    private File indexFile()
    {
        return new File(sandbox.getFolder(), "config/gleisbild.cs2");
    }

    private String index() throws IOException
    {
        return DiskState.text(indexFile()).replace("\r", "");
    }

    private static boolean grew(File page, int than)
    {
        try
        {
            return tilesIn(page).size() > than;
        }
        catch (Exception halfWritten)
        {
            return false;
        }
    }

    private static List<String> tilesIn(File page) throws Exception
    {
        List<String> tiles = new ArrayList<>();

        StringBuilder tile = null;

        for (String line : Files.readAllLines(page.toPath(), StandardCharsets.UTF_8))
        {
            if (line.trim().equals("element"))
            {
                if (tile != null) tiles.add(tile.toString());

                tile = new StringBuilder();
            }
            else if (tile != null && (line.startsWith(" .typ=") || line.startsWith(" .drehung=")))
            {
                tile.append(line.trim()).append(' ');
            }
        }

        if (tile != null) tiles.add(tile.toString());

        Collections.sort(tiles);

        return tiles;
    }

    private Map<String, String> namesInTheSetup()
    {
        Map<String, String> names = new TreeMap<>();
        JSONObject pages = setup().optJSONObject("pages");

        if (pages != null) for (String id : pages.keySet()) names.put(id, pages.getString(id));

        return names;
    }

    private String idInTheSetup(String page)
    {
        for (Map.Entry<String, String> entry : namesInTheSetup().entrySet())
        {
            if (entry.getValue().equals(page)) return entry.getKey();
        }

        return null;
    }

    /** The pages the window's setup leaves out, in memory. */
    private Set<String> excluded()
    {
        return ui.autonomySession().getStore().getExcludedPages();
    }

    /** The ids of the pages the setup on disk leaves out. */
    private List<String> excludedInTheSetup()
    {
        JSONArray ids = setup().optJSONArray("excludedPages");

        return ids == null ? Collections.emptyList()
            : ids.toList().stream().map(String::valueOf).collect(Collectors.toList());
    }

    /** The autonomy setup on disk; empty when there is none, or it is half written. */
    private JSONObject setup()
    {
        try
        {
            return DiskState.json(new File(sandbox.getFolder(), "config/autonomy/setup.json"));
        }
        catch (Exception e)
        {
            return new JSONObject();
        }
    }
}
