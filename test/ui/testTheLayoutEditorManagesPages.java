package ui;

import java.awt.Frame;
import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.LayoutLabel;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Reflect;

/**
 * FR-109: the layout editor's page icons (FR-174) and Tools menu add, rename, duplicate, combine and delete pages with the
 * main window's own actions, on the page being edited, in the same window; FR-146: Layouts > Manage Pages... opens the
 * editor.  The user opens the editor, presses the icon or item and answers the real dialogs; what comes of it is the layout's folder and the
 * window, which stays the same throughout and unchanged when the action is refused or canceled.  Unsaved work is asked
 * about only once nothing can refuse the action.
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
public class testTheLayoutEditorManagesPages
{
    private static final String PROBE = "FR-109 probe route";

    private support.LayoutSandbox sandbox;
    private MarklinControlStation model;
    private TrainControlUI ui;

    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the main window needs a display");

        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulatedWithWindow();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window");

        assertTrue(Components.waitFor(() -> model.getLayoutList().size() == 5, 10000), "precondition: the test layout"
            + " does not have its five pages: " + model.getLayoutList());

        Components.settle();
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheWindow() throws Exception
    {
        try
        {
            if (model != null && model.getRoute(PROBE) != null)
            {
                model.getRoute(PROBE).stopExecuting();

                model.deleteRoute(PROBE);
            }

            for (LayoutEditor editor : editors())
            {
                final LayoutEditor closing = editor;

                SwingUtilities.invokeAndWait(closing::dispose);
            }

            if (ui != null)
            {
                final TrainControlUI closing = ui;

                SwingUtilities.invokeAndWait(closing::dispose);
            }

            if (model != null) model.stop();
        }
        finally
        {
            ui = null;
            model = null;

            if (sandbox != null) sandbox.close();

            sandbox = null;
        }
    }

    /**
     * Add Blank Page, answered with a name, writes an empty page of that name, and the same window shows it.
     *
     * MUTATION: the add arrives on the page it left (`from.arriveOn(null)` in LayoutFileActions), and this fails.
     */
    @Test
    public void testAddBlankPageShowsTheNewPageInTheSameWindow() throws Exception
    {
        final String blank = "P6 Blank";

        Watched editor = editPage("1 - Main", false);

        try (Answering answering = Answering.start(message -> Answering.type(blank)))
        {
            click(editor, "ui.main.toolbar.addBlackPage");

            assertTrue(answering.awaitAsked(1, 10000), "Add Blank Page in the editor asked for no name");

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(blank), 15000), "Add Blank Page made no"
                + " page called " + blank + ": " + model.getLayoutList());

            assertTrue(Components.waitFor(() -> editor.shows(blank), 15000), "the editor does not show the new page "
                + blank + ": " + titles());
        }

        editor.wasNeverClosed();

        assertTrue(pageFile(blank).isFile(), "the blank page has no file: " + pageFile(blank));

        assertEquals(tilesIn(pageFile(blank)), Collections.emptyList(), "the blank page has squares on it");

        assertTrue(index().contains(".name=" + blank), "the layout's index does not list the blank page");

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
        final String page = "5 - Test";
        final String renamed = "5 - Renamed";

        String id = idInTheSetup(page);

        assertNotNull(id, "precondition: the setup does not know the page " + page);

        Watched editor = editPage(page, false);

        try (Answering answering = Answering.start(message -> Answering.type(renamed)))
        {
            click(editor, "ui.main.toolbar.renameCurrentPage");

            assertTrue(answering.awaitAsked(1, 10000), "Rename Current Page in the editor asked for no name");

            assertEquals(answering.asked().get(0), page, "the name offered is not the page's own");

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(renamed)
                && !model.getLayoutList().contains(page), 15000), "the page list after the rename: "
                + model.getLayoutList());

            assertTrue(Components.waitFor(() -> editor.shows(renamed), 15000), "the editor does not show the renamed"
                + " page " + renamed + ": " + titles());
        }

        editor.wasNeverClosed();

        assertTrue(pageFile(renamed).isFile(), "the renamed page has no file: " + pageFile(renamed));

        assertFalse(pageFile(page).exists(), "the page's file is still there under its old name");

        assertTrue(Components.waitFor(() -> renamed.equals(namesInTheSetup().get(id)), 10000), "the autonomy setup"
            + " does not call the page by its new name: " + namesInTheSetup());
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

        SwingUtilities.invokeAndWait(() -> ui.openAutonomyEditorIfItCan());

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
        final java.awt.Component panel = (java.awt.Component) support.Reflect.get(TrainControlUI.class, ui,
            "InnerLayoutPanel");

        try
        {
            assertNotNull(support.Mouse.rightClick(panel, 15000), "a right-click on the diagram opened no menu");
        }
        finally
        {
            support.Mouse.closeMenus();
        }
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
        final String page = "4 - Combined";

        Watched editor = editPage(page, false);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            click(editor, "ui.main.toolbar.deleteCurrentPage");

            assertTrue(answering.awaitAsked(1, 10000), "Delete Current Page in the editor asked nothing");

            assertEquals(answering.asked().get(0), I18n.f("layout.ui.confirmDeleteLayoutPageAreYouSure", page));

            assertTrue(Components.waitFor(() -> !model.getLayoutList().contains(page), 15000), "the page is still"
                + " listed after the delete: " + model.getLayoutList());

            assertTrue(Components.waitFor(() -> editor.page() != null && !page.equals(editor.page()), 15000),
                "the editor does not show another page after the delete: " + titles());
        }

        editor.wasNeverClosed();

        assertFalse(pageFile(page).exists(), "the deleted page's file is still there");

        assertFalse(index().contains(".name=" + page), "the layout's index still lists the deleted page");

        assertTrue(Components.waitFor(() -> !namesInTheSetup().containsValue(page), 10000), "the autonomy setup still"
            + " names the deleted page: " + namesInTheSetup());

        assertEquals(model.getLayoutList().size(), 4, "the delete took more than the one page: "
            + model.getLayoutList());
    }

    /**
     * Delete Current Page that cannot remove the file says so, keeps the page listed and its file, and leaves the
     * editor open.
     *
     * MUTATION: drop the message dialog from the `catch` of `LayoutFileActions.deleteConfirmedPage`, and this fails.
     */
    @Test
    public void testDeleteThatCannotRemoveTheFileSaysSo() throws Exception
    {
        final String page = "4 - Combined";

        Watched editor = editPage(page, false);

        try (java.io.FileInputStream held = new java.io.FileInputStream(pageFile(page));
            Answering answering = Answering.start(message ->
                Answering.press(I18n.t(message.startsWith(I18n.t("layout.ui.errorSavingLayoutWithMessage")
                    .replace("{0}", "")) ? "ui.ok" : "ui.yes"))))
        {
            click(editor, "ui.main.toolbar.deleteCurrentPage");

            assertTrue(answering.awaitAsked(2, 15000), "a delete that could not remove the file said nothing: "
                + answering.asked());

            assertTrue(answering.asked().get(1).startsWith(I18n.t("layout.ui.errorSavingLayoutWithMessage")
                .replace("{0}", "")), "what the refused delete said: " + answering.asked().get(1));
        }

        assertTrue(model.getLayoutList().contains(page), "the page left the list though its file stayed");

        assertTrue(pageFile(page).exists(), "the file went though it was held");

        // Its arrival, which a refused delete still makes, has finished before the window is put away
        Components.settle();

        editor.wasNeverClosed();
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
        final String page = "5 - Test";
        final String renamed = "5 - Renamed";

        Watched editor = editPage(page, true);

        assertTrue(editor.window.isAutonomyMode(), "precondition: the setup editor did not open: " + titles());

        try (Answering answering = Answering.start(message -> Answering.type(renamed)))
        {
            click(editor, "ui.main.toolbar.renameCurrentPage");

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(renamed)
                && !model.getLayoutList().contains(page), 15000), "the page list after the rename: "
                + model.getLayoutList());

            assertTrue(Components.waitFor(() -> editor.shows(renamed), 15000), "the editor does not show the renamed"
                + " page " + renamed + ": " + titles());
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
        final String page = "2 - Bottom";

        Watched editor = editPage(page, false);

        turnASquare(editor);

        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.no"))))
        {
            click(editor, "ui.main.toolbar.deleteCurrentPage");

            assertTrue(answering.awaitAsked(1, 10000), "Delete Current Page in the editor asked nothing");

            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(
                I18n.f("layout.ui.confirmDeleteLayoutPageAreYouSure", page)), "a No to the delete asked more");
        }

        editor.isAsItWas(page);

        assertEquals(model.getLayoutList().size(), 5, "No deleted a page: " + model.getLayoutList());

        assertEquals(fingerprint(), before, "No changed the layout's folder");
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
        final String taken = "1 - Main";
        final String page = "2 - Bottom";

        Watched editor = editPage(page, false);

        turnASquare(editor);

        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> message.equals(page)
            ? Answering.type(taken) : Answering.pressAt(0)))
        {
            click(editor, "ui.main.toolbar.renameCurrentPage");

            assertTrue(answering.awaitAsked(2, 10000), "a rename to a taken name was not refused: "
                + answering.asked());

            Components.settle();

            assertEquals(answering.asked(), java.util.Arrays.asList(page,
                I18n.f("layout.ui.errorPageAlreadyExistsDeleteOrRenameFirst", taken)), "what the refused rename asked");
        }

        editor.isAsItWas(page);

        assertEquals(fingerprint(), before, "a refused rename changed the layout's folder");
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
        final String page = "3 - Top Parking";

        Watched editor = editPage(page, false);

        turnASquare(editor);

        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
        {
            click(editor, "ui.main.toolbar.renameCurrentPage");

            assertTrue(answering.awaitAsked(1, 10000), "Rename Current Page in the editor asked for no name");

            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(page), "a Cancel at the name asked more");
        }

        editor.isAsItWas(page);

        assertEquals(model.getLayoutList().size(), 5, "a Cancel changed the pages: " + model.getLayoutList());

        assertEquals(fingerprint(), before, "a Cancel changed the layout's folder");
    }

    /**
     * Edits the page with a route running and clicks each item in turn: each is refused in one dialog, the run
     * refusal, over the editor, and the pages, the folder and the window are as they were.
     */
    private void assertTheItemsAreRefusedInOneDialogWhileARouteRuns(final String page, String... items) throws Exception
    {
        Watched editor = editPage(page, false);

        turnASquare(editor);

        Map<String, String> before = fingerprint();

        aRouteRuns();

        String refusal = I18n.t("ui.main.errorNoEditsWhileRunning");

        try (Owners owners = new Owners())
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                int asked = 0;

                for (String item : items)
                {
                    click(editor, item);

                    asked++;

                    assertTrue(answering.awaitAsked(asked, 10000), I18n.t(item) + " asked nothing while a route runs");

                    Components.settle();

                    assertEquals(answering.asked().size(), asked, I18n.t(item) + " asked more than one question while"
                        + " a route runs: " + answering.asked());

                    assertEquals(answering.asked().get(asked - 1), refusal, I18n.t(item) + " was not refused while a"
                        + " route runs");
                }
            }

            owners.allAre(editor.window);
        }

        editor.isAsItWas(page);

        assertEquals(model.getLayoutList().size(), 5, "a page action changed the pages while a route runs: "
            + model.getLayoutList());

        assertEquals(fingerprint(), before, "a page action changed the layout's folder while a route runs");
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
        assertTheItemsAreRefusedInOneDialogWhileARouteRuns("2 - Bottom", "ui.main.toolbar.addBlackPage",
            "ui.main.toolbar.renameCurrentPage", "ui.main.toolbar.deleteCurrentPage");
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
        final String page = "5 - Test";
        final String renamed = "5 - Renamed";
        final String elsewhere = "2 - Bottom";

        Watched editor = editPage(page, false);

        showInTheMainWindow(elsewhere);

        try (Answering answering = Answering.start(message -> Answering.type(renamed)))
        {
            click(editor, "ui.main.toolbar.renameCurrentPage");

            assertTrue(answering.awaitAsked(1, 10000), "Rename Current Page in the editor asked for no name");

            assertEquals(answering.asked().get(0), page, "the rename offered the main window's page, not the edited"
                + " one");

            assertTrue(Components.waitFor(() -> editor.shows(renamed), 15000), "the editor does not show the renamed"
                + " page " + renamed + ": " + titles());
        }

        assertTrue(model.getLayoutList().contains(elsewhere), "the main window's page was renamed: "
            + model.getLayoutList());

        assertFalse(model.getLayoutList().contains(page), "the edited page was not renamed: " + model.getLayoutList());

        showInTheMainWindow(elsewhere);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            click(editor, "ui.main.toolbar.deleteCurrentPage");

            assertTrue(answering.awaitAsked(1, 10000), "Delete Current Page in the editor asked nothing");

            assertEquals(answering.asked().get(0), I18n.f("layout.ui.confirmDeleteLayoutPageAreYouSure", renamed),
                "the delete asked about another page than the edited one");

            assertTrue(Components.waitFor(() -> !model.getLayoutList().contains(renamed), 15000), "the edited page is"
                + " still listed after the delete: " + model.getLayoutList());

            assertTrue(Components.waitFor(() -> editor.page() != null && !renamed.equals(editor.page()), 15000),
                "the editor does not show another page after the delete: " + titles());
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
        final String page = "5 - Test";
        final String renamed = "5 - Renamed";

        Watched editor = editPage(page, false);

        int[] turned = turnASquare(editor);

        final String unsaved = I18n.t("layout.ui.confirmPageActionWithUnsavedWork");

        try (Answering answering = Answering.start(message -> unsaved.equals(message)
            ? Answering.press(I18n.t("layout.ui.switchSave")) : Answering.type(renamed)))
        {
            click(editor, "ui.main.toolbar.renameCurrentPage");

            assertTrue(answering.awaitAsked(2, 10000), "the rename did not ask for a name and about the unsaved"
                + " work: " + answering.asked());

            assertEquals(answering.asked().subList(0, 2), java.util.Arrays.asList(page, unsaved), "the name and the"
                + " unsaved work were not asked in that order");

            assertTrue(Components.waitFor(() -> editor.shows(renamed), 15000), "the editor does not show the renamed"
                + " page " + renamed + ": " + titles());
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
        final String page = "5 - Test";

        Watched editor = editPage(page, false);

        turnASquare(editor);

        try (Answering answering = Answering.start(message -> message.equals(page)
            ? Answering.type("5 - Renamed") : Answering.press(I18n.t("layout.ui.switchCancel"))))
        {
            click(editor, "ui.main.toolbar.renameCurrentPage");

            assertTrue(answering.awaitAsked(2, 10000), "the rename did not ask for a name and about the unsaved work: "
                + answering.asked());

            Components.settle();

            String question = answering.asked().get(1);

            assertFalse(question.equals(I18n.t("layout.ui.confirmSwitchWithUnsavedWork")),
                "Rename Current Page asked the page-or-mode switch's question, which talks of the editor closing and"
                + " reopening: " + question);

            assertEquals(question, I18n.t("layout.ui.confirmPageActionWithUnsavedWork"),
                "Rename Current Page asked something else about the unsaved work");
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
        final String page = "2 - Bottom";
        final String taken = "1 - Main";

        Watched editor = editPage(page, false);

        try (Owners owners = new Owners())
        {
            try (Answering answering = Answering.start(message -> message.equals(page)
                ? Answering.type(taken) : Answering.pressAt(0)))
            {
                click(editor, "ui.main.toolbar.renameCurrentPage");

                assertTrue(answering.awaitAsked(2, 10000), "the rename to a taken name asked: " + answering.asked());
            }

            try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.no"))))
            {
                click(editor, "ui.main.toolbar.deleteCurrentPage");

                assertTrue(answering.awaitAsked(1, 10000), "Delete Current Page in the editor asked nothing");
            }

            turnASquare(editor);

            final String unsaved = I18n.t("layout.ui.confirmPageActionWithUnsavedWork");

            try (Answering answering = Answering.start(message -> unsaved.equals(message)
                ? Answering.press(I18n.t("layout.ui.switchCancel")) : Answering.type("P6 Blank")))
            {
                click(editor, "ui.main.toolbar.addBlackPage");

                assertTrue(answering.awaitAsked(2, 10000), "the add did not ask for a name and about the unsaved work: "
                    + answering.asked());

                Components.settle();
            }

            assertEquals(owners.count(), 5, "not every question was seen");

            owners.allAre(editor.window);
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
        final String page = "3 - Top Parking";
        final String copy = page + " copy";

        Watched editor = editPage(page, false);

        int[] turned = turnASquare(editor);

        final String unsaved = I18n.t("layout.ui.confirmPageActionWithUnsavedWork");

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("layout.ui.switchSave"))))
        {
            click(editor, "ui.main.toolbar.duplicateCurrentPage");

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(copy), 15000), "Duplicate Current Page"
                + " in the editor made no page called " + copy + ": " + model.getLayoutList() + ", asked "
                + answering.asked());

            assertTrue(Components.waitFor(() -> editor.shows(copy), 15000), "the editor does not show the copy "
                + copy + ": " + titles());

            assertEquals(answering.asked(), Collections.singletonList(unsaved), "Duplicate Current Page asked more"
                + " than about the unsaved work");
        }

        editor.wasNeverClosed();

        assertTrue(pageFile(copy).isFile(), "the copy has no file of its own: " + pageFile(copy));

        assertEquals(tilesIn(pageFile(copy)), tilesIn(pageFile(page)), "the copy's squares are not the page's");

        assertEquals(model.getLayout(copy).getComponent(turned[0], turned[1]).getOrientation(), turned[2], "the"
            + " saved turn is not in the copy");

        assertTrue(index().contains(".name=" + copy), "the layout's index does not list the copy");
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
        final String page = "1 - Main";
        final String combined = "P6 Combined";

        Watched editor = editPage(page, false);

        try (Answering answering = Answering.start(message -> Answering.type(combined)))
        {
            click(editor, "layout.ui.menuCombineLinkedPages");

            assertTrue(answering.awaitAsked(1, 10000), "Combine Linked Pages in the editor asked for no name");

            assertEquals(answering.asked().get(0).split("\n")[0], I18n.t("layout.ui.promptCombinedPageName"),
                "Combine Linked Pages did not ask what to call the page");

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(combined), 15000), "Combine Linked"
                + " Pages made no page called " + combined + ": " + model.getLayoutList());

            assertTrue(Components.waitFor(() -> editor.shows(combined), 15000), "the editor does not show the"
                + " combined page " + combined + ": " + titles());
        }

        editor.wasNeverClosed();

        assertEquals(String.valueOf(Components.onTheEventThread(() -> pageList().getSelectedItem())), combined,
            "the main window does not end on the combined page");

        assertTrue(pageFile(combined).isFile(), "the combined page has no file: " + pageFile(combined));

        assertTrue(tilesIn(pageFile(combined)).size() > tilesIn(pageFile(page)).size(), "the combined page holds no"
            + " more than the page it was combined from");

        assertTrue(Components.waitFor(() -> idInTheSetup(combined) != null && setup().optJSONArray("excludedPages")
            != null && setup().getJSONArray("excludedPages").toList().stream().map(String::valueOf)
            .anyMatch(idInTheSetup(combined)::equals), 10000), "the combined page is not kept out of autonomy: "
            + setup());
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
        assertTheItemsAreRefusedInOneDialogWhileARouteRuns("1 - Main", "ui.main.toolbar.duplicateCurrentPage",
            "layout.ui.menuCombineLinkedPages");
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
        final String page = "1 - Main";
        final String taken = "2 - Bottom";

        Watched editor = editPage(page, false);

        final String prompt = I18n.t("layout.ui.promptCombinedPageName");

        try (Owners owners = new Owners())
        {
            try (Answering answering = Answering.start(message -> message.startsWith(prompt)
                ? Answering.type(taken) : Answering.pressAt(0)))
            {
                click(editor, "layout.ui.menuCombineLinkedPages");

                assertTrue(answering.awaitAsked(2, 10000), "a combine to a taken name asked: " + answering.asked());

                Components.settle();

                assertEquals(answering.asked().get(1), I18n.f("layout.ui.errorPageAlreadyExistsDeleteOrRenameFirst",
                    taken), "a combine to a taken name was not refused");
            }

            turnASquare(editor);

            final String unsaved = I18n.t("layout.ui.confirmPageActionWithUnsavedWork");

            try (Answering answering = Answering.start(message -> Answering.press(I18n.t("layout.ui.switchCancel"))))
            {
                click(editor, "ui.main.toolbar.duplicateCurrentPage");

                assertTrue(answering.awaitAsked(1, 10000), "Duplicate with unsaved work asked nothing");

                Components.settle();

                assertEquals(answering.asked(), Collections.singletonList(unsaved), "what Duplicate with unsaved work"
                    + " asked");
            }

            assertEquals(owners.count(), 3, "not every question was seen");

            owners.allAre(editor.window);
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
        final String page = "5 - Test";

        Watched editor = editPage(page, false);

        Map<String, String> before = fingerprint();

        try (Owners owners = new Owners())
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                click(editor, "layout.ui.menuCombineLinkedPages");

                assertTrue(answering.awaitAsked(1, 10000), "Combine on a page with no links said nothing");

                Components.settle();

                assertEquals(answering.asked(),
                    Collections.singletonList(I18n.t("layout.ui.infoNothingLinkedFromHere")),
                    "what Combine on a page with no links asked");
            }

            owners.allAre(editor.window);
        }

        editor.wasNeverClosed();

        assertTrue(editor.shows(page), "the editor left its page: " + titles());

        assertEquals(fingerprint(), before, "Combine with nothing linked changed the layout's folder");
    }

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
        final String page = "2 - Bottom";

        showInTheMainWindow(page);

        final javax.swing.JMenuItem item = managePages();

        javax.swing.JMenu hidden = field("modifyLocalLayoutMenu", javax.swing.JMenu.class);

        final javax.swing.JMenu layouts = field("layoutMenu", javax.swing.JMenu.class);

        openTheLayoutsMenu();

        assertFalse(hidden.isVisible(), "the Layouts menu still shows the Manage Pages menu");

        List<java.awt.Component> all = Components.onTheEventThread(() -> java.util.Arrays.asList(layouts.getMenuComponents()));

        assertEquals(all.indexOf(item) + 1, all.indexOf(hidden), "Edit/Add Pages... is not where the hidden Manage Pages menu is");

        assertTrue(item.isEnabled(), "precondition: Manage Pages... is grayed with a page loaded");

        try (Answering answering = Answering.start(message -> null))
        {
            Components.press(item);

            assertTrue(Components.waitFor(() -> editorOn(page) != null, 15000), "Manage Pages... opened no editor on "
                + page + ": " + titles());

            Components.settle();

            assertFalse(pageMenuOpenIn(editorOn(page)), "Manage Pages... popped the editor's Tools menu open");

            assertEquals(answering.asked(), Collections.emptyList(), "Manage Pages... asked something");
        }

        assertEquals(editors().size(), 1, "more than one editor is open: " + titles());

        assertNull(Components.popupShowing(), "a menu is showing");

        assertNotNull(iconsOf(editorOn(page)).get(I18n.t("ui.main.toolbar.addBlackPage")),
            "the editor Manage Pages... opened has no Add icon");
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
        final javax.swing.JMenu layouts = field("layoutMenu", javax.swing.JMenu.class);

        openTheLayoutsMenu();

        List<String> texts = Components.onTheEventThread(() ->
        {
            List<String> out = new ArrayList<>();

            for (java.awt.Component c : layouts.getMenuComponents())
            {
                if (c.isVisible() && c instanceof javax.swing.AbstractButton) out.add(((javax.swing.AbstractButton) c).getText());
            }

            return out;
        });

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
        final String page = "5 - Test";

        Watched editor = editPage(page, false);

        showInTheMainWindow("2 - Bottom");

        javax.swing.JMenuItem item = managePages();

        openTheLayoutsMenu();

        assertTrue(item.isEnabled(), "Manage Pages... is grayed with an editor open");

        try (Answering answering = Answering.start(message -> null))
        {
            Components.press(item);

            Components.settle();

            assertFalse(pageMenuOpenIn(editor.window), "the open editor's Tools menu was opened");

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
        javax.swing.JMenuItem item = managePages();

        javax.swing.JMenu hidden = field("modifyLocalLayoutMenu", javax.swing.JMenu.class);

        openTheLayoutsMenu();

        assertTrue(item.isEnabled() && hidden.isEnabled(), "precondition: grayed at rest");

        final String tip = item.getToolTipText();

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

        java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();

        final String folder = prefs.get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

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

        javax.swing.JMenu menu = Components.find(editor.window, javax.swing.JMenu.class,
            m -> I18n.t("layout.ui.menuTools").equals(m.getText()));

        assertNotNull(menu, "the layout editor has no Tools menu");

        assertNull(Components.find(editor.window, javax.swing.JMenu.class,
            m -> I18n.t("ui.main.toolbar.modifyLayout").equals(m.getText())), "the editor still has a Manage Pages menu");

        String[] keys = {"ui.main.toolbar.addBlackPage", "ui.main.toolbar.renameCurrentPage",
            "ui.main.toolbar.duplicateCurrentPage", "ui.main.toolbar.sortPages", "layout.ui.menuCombineLinkedPages",
            "ui.main.toolbar.deleteCurrentPage", "layout.ui.menuFindAPoint"};

        List<String> items = Components.onTheEventThread(() ->
        {
            List<String> out = new ArrayList<>();

            for (java.awt.Component part : menu.getMenuComponents())
            {
                String named = part instanceof javax.swing.JSeparator ? "|"
                    : part instanceof javax.swing.JMenuItem ? ((javax.swing.JMenuItem) part).getText() : part.toString();

                for (String key : keys) if (I18n.t(key).equals(named)) named = key;

                out.add(named);
            }

            return out;
        });

        assertEquals(String.join(" ", items), "ui.main.toolbar.sortPages | layout.ui.menuCombineLinkedPages | layout.ui.menuFindAPoint",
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
        final String page = "2 - Bottom";

        Watched editor = editPage(page, false);

        turnASquare(editor);

        showInTheMainWindow("1 - Main");

        if (routeRuns) aRouteRuns();

        List<String> pages = model.getLayoutList();

        Map<String, String> before = fingerprint();

        javax.swing.JMenu menu = Components.find(editor.window, javax.swing.JMenu.class,
            m -> I18n.t("layout.ui.menuTools").equals(m.getText()));

        assertNotNull(menu, "the layout editor has no Tools menu");

        Components.press(menu);

        assertTrue(Components.waitFor(() -> pageMenuOpenIn(editor.window), 10000), "the editor's Tools menu did not"
            + " open");

        try (Owners owners = new Owners())
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                click(editor, "ui.main.toolbar.sortPages");

                if (routeRuns)
                {
                    assertTrue(answering.awaitAsked(1, 10000), "Sort Pages by Name said nothing while a route runs");

                    assertEquals(answering.asked(), Collections.singletonList(I18n.t("ui.main.errorNoEditsWhileRunning")),
                        "Sort Pages by Name did not refuse in the run's one dialog");
                }

                Components.settle();

                if (!routeRuns) assertEquals(answering.asked(), Collections.emptyList(), "Sort Pages by Name said"
                    + " something on a layout already in name order");
            }

            assertEquals(owners.count(), routeRuns ? 1 : 0, "Sort Pages by Name opened the wrong number of dialogs");

            owners.allAre(editor.window);
        }

        editor.isAsItWas(page);

        assertEquals(model.getLayoutList(), pages, "Sort Pages by Name changed the pages");

        assertEquals(fingerprint(), before, "Sort Pages by Name changed the layout's folder");

        // Refused, or nothing to write: either way the main window is where it was
        assertEquals(String.valueOf(pageList().getSelectedItem()), "1 - Main", "Sort Pages by Name moved the main"
            + " window's page");
    }

    // ------------------------------------------------------------------------------------------- the Layouts menu

    /**
     * Duplicate Current Page writes a copy of the page under a new name: the same squares, its own file, in the index
     * and the page list, and shown.
     */
    @Test
    public void testDuplicateCurrentPageWritesACopyOfThePage() throws Exception
    {
        final String page = "3 - Top Parking";
        final String copy = page + " copy";

        onPage(page);

        try (Answering answering = Answering.start(message -> null))
        {
            SwingUtilities.invokeLater(menuItem("ui.main.toolbar.duplicateCurrentPage")::doClick);

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(copy), 15000), "Duplicate Current Page"
                + " made no page called " + copy + ": " + model.getLayoutList());

            assertTrue(Components.waitFor(() -> copy.equals(pageList().getSelectedItem()), 15000), "the copy is not"
                + " shown in the page list: " + pageList().getSelectedItem());

            assertEquals(answering.asked(), Collections.emptyList(), "Duplicate Current Page asked something");
        }

        assertTrue(pageFile(copy).isFile(), "the copy has no file of its own: " + pageFile(copy));

        assertEquals(tilesIn(pageFile(copy)), tilesIn(pageFile(page)), "the copy's squares are not the page's");

        assertTrue(tilesIn(pageFile(page)).size() > 10, "precondition: the page has too few squares to compare");

        assertTrue(index().contains(".name=" + copy), "the layout's index does not list the copy");

        assertTrue(pageFile(page).isFile(), "the page duplicated is gone");
    }

    /**
     * Rename Current Page, answered with a new name, moves the page's file, the index entry and the autonomy setup's
     * page name over to it, and keeps nothing under the old one.
     */
    @Test
    public void testRenameCurrentPageMovesItsFileAndItsSetup() throws Exception
    {
        final String page = "5 - Test";
        final String renamed = "5 - Renamed";

        String id = idInTheSetup(page);

        assertNotNull(id, "precondition: the setup does not know the page " + page);

        onPage(page);

        try (Answering answering = Answering.start(message -> Answering.type(renamed)))
        {
            SwingUtilities.invokeLater(menuItem("ui.main.toolbar.renameCurrentPage")::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Rename Current Page asked for no name");

            assertTrue(answering.asked().get(0).contains(page), "the name offered is not the page's own: "
                + answering.asked());

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(renamed)
                && !model.getLayoutList().contains(page), 15000), "the page list after the rename: "
                + model.getLayoutList());
        }

        assertTrue(pageFile(renamed).isFile(), "the renamed page has no file: " + pageFile(renamed));

        assertFalse(pageFile(page).exists(), "the page's file is still there under its old name");

        assertTrue(index().contains(".name=" + renamed) && !index().contains(".name=" + page + "\n"),
            "the layout's index does not follow the rename:\n" + index());

        assertTrue(Components.waitFor(() -> renamed.equals(namesInTheSetup().get(id)), 10000), "the autonomy setup"
            + " does not call the page by its new name: " + namesInTheSetup());
    }

    /**
     * Add Blank Page, answered with a name, writes a page of that name with nothing on it.
     */
    @Test
    public void testAddBlankPageWritesAnEmptyPage() throws Exception
    {
        final String blank = "P6 Blank";

        onPage("1 - Main");

        try (Answering answering = Answering.start(message -> Answering.type(blank)))
        {
            SwingUtilities.invokeLater(menuItem("ui.main.toolbar.addBlackPage")::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Add Blank Page asked for no name");

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(blank), 15000), "Add Blank Page made no"
                + " page called " + blank + ": " + model.getLayoutList());
        }

        assertTrue(pageFile(blank).isFile(), "the blank page has no file: " + pageFile(blank));

        assertEquals(tilesIn(pageFile(blank)), Collections.emptyList(), "the blank page has squares on it");

        assertTrue(index().contains(".name=" + blank), "the layout's index does not list the blank page");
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
        final String first = I18n.f("layout.ui.newPageName", 1);
        final String second = I18n.f("layout.ui.newPageName", 2);
        final String third = I18n.f("layout.ui.newPageName", 3);

        onPage("1 - Main");

        addBlankPage(null, first);

        // Taken in another case: the next offer skips it.
        addBlankPage(second.toUpperCase(), second);

        addBlankPage(null, third);

        assertTrue(model.getLayoutList().containsAll(Arrays.asList(first, second.toUpperCase(), third)),
            "the pages added: " + model.getLayoutList());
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
        java.util.Locale was = I18n.getLocale();

        List<String> changed = new ArrayList<>();

        try
        {
            for (String language : new String[] {"en", "da", "de", "es", "fr", "it", "nl", "pl"})
            {
                I18n.setLocale(new java.util.Locale(language));

                List<String> taken = new ArrayList<>();

                for (int x = 1; x < 1000; x++) taken.add(I18n.f("layout.ui.newPageName", x));

                for (List<String> pages : Arrays.asList(new ArrayList<String>(), taken))
                {
                    String offered = org.traincontrol.automationui.LayoutPageEdit.unusedNewPageName(pages);

                    javax.swing.JTextField box = new javax.swing.JTextField(offered);

                    TrainControlUI.validateLayoutName(new java.awt.event.KeyEvent(box,
                        java.awt.event.KeyEvent.KEY_RELEASED, 0, 0, java.awt.event.KeyEvent.VK_END,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED));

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
        final String offered = I18n.f("layout.ui.newPageName", 1);

        onPage("1 - Main");

        Map<String, String> before = fingerprint();

        for (String taken : Arrays.asList("2 - Bottom", "2 - BOTTOM"))
        {
            try (Answering answering = Answering.start(message -> message.equals(offered)
                ? Answering.type(taken) : Answering.press(I18n.t("ui.ok"))))
            {
                SwingUtilities.invokeLater(menuItem("ui.main.toolbar.addBlackPage")::doClick);

                assertTrue(answering.awaitAsked(2, 10000), "Add Blank Page did not refuse " + taken + ": "
                    + answering.asked());

                assertEquals(answering.asked().get(1),
                    I18n.f("layout.ui.errorPageAlreadyExistsDeleteOrRenameFirst", "2 - Bottom"));

                Components.settle();
            }
        }

        assertEquals(fingerprint(), before, "a refused Add Blank Page changed the layout's folder");
    }

    /** Add Blank Page, checking the name it offers, then typing `typed` over it, or OK on the offer for null. */
    private void addBlankPage(final String typed, final String offered) throws Exception
    {
        final String added = typed == null ? offered : typed;

        try (Answering answering = Answering.start(message -> typed == null ? null : Answering.type(typed)))
        {
            SwingUtilities.invokeLater(menuItem("ui.main.toolbar.addBlackPage")::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Add Blank Page asked for no name");

            assertEquals(answering.asked().get(0), offered, "Add Blank Page offered another name, with "
                + model.getLayoutList());

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(added), 15000), "Add Blank Page made no"
                + " page called " + added + ": " + model.getLayoutList());

            Components.settle();
        }
    }

    /**
     * Delete Current Page, answered Yes, removes the page's file, its index entry and its name in the setup.
     */
    @Test
    public void testDeleteCurrentPageAnsweredYesRemovesThePage() throws Exception
    {
        final String page = "4 - Combined";

        onPage(page);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            SwingUtilities.invokeLater(menuItem("ui.main.toolbar.deleteCurrentPage")::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Delete Current Page asked nothing");

            assertEquals(answering.asked().get(0), I18n.f("layout.ui.confirmDeleteLayoutPageAreYouSure", page));

            assertTrue(Components.waitFor(() -> !model.getLayoutList().contains(page), 15000), "the page is still"
                + " listed after the delete: " + model.getLayoutList());
        }

        assertFalse(pageFile(page).exists(), "the deleted page's file is still there");

        assertFalse(index().contains(".name=" + page), "the layout's index still lists the deleted page");

        assertTrue(Components.waitFor(() -> !namesInTheSetup().containsValue(page), 10000), "the autonomy setup still"
            + " names the deleted page: " + namesInTheSetup());

        assertEquals(model.getLayoutList().size(), 4, "the delete took more than the one page: " + model.getLayoutList());
    }

    /**
     * Delete Current Page answered No leaves the folder as it was, byte for byte.
     */
    @Test
    public void testDeleteAnsweredNoLeavesTheFolderAsItWas() throws Exception
    {
        onPage("2 - Bottom");

        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.no"))))
        {
            SwingUtilities.invokeLater(menuItem("ui.main.toolbar.deleteCurrentPage")::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Delete Current Page asked nothing");

            Components.settle();
        }

        assertEquals(model.getLayoutList().size(), 5, "No deleted a page: " + model.getLayoutList());

        assertEquals(fingerprint(), before, "No changed the layout's folder");
    }

    /**
     * Renaming a page to another page's name is refused, naming the page in the way, and the folder is left as it was.
     */
    @Test
    public void testRenameToATakenNameIsRefusedAndChangesNothing() throws Exception
    {
        final String taken = "1 - Main";

        onPage("2 - Bottom");

        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> message.contains("2 - Bottom")
            ? Answering.type(taken) : Answering.press(I18n.t("ui.ok"))))
        {
            SwingUtilities.invokeLater(menuItem("ui.main.toolbar.renameCurrentPage")::doClick);

            assertTrue(answering.awaitAsked(2, 10000), "a rename to a taken name was not refused: " + answering.asked());

            assertEquals(answering.asked().get(1), I18n.f("layout.ui.errorPageAlreadyExistsDeleteOrRenameFirst", taken));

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
        final String page = "1 - Main";
        final String combined = "P6 Combined";

        onPage(page);

        try (Answering answering = Answering.start(message -> Answering.type(combined)))
        {
            SwingUtilities.invokeLater(menuItem("layout.ui.menuCombineLinkedPages")::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Combine Linked Pages asked for no name");

            assertEquals(answering.asked().get(0).split("\n")[0], I18n.t("layout.ui.promptCombinedPageName"),
                "Combine Linked Pages did not ask what to call the page");

            assertTrue(Components.waitFor(() -> model.getLayoutList().contains(combined), 15000), "Combine Linked"
                + " Pages made no page called " + combined + ": " + model.getLayoutList());
        }

        assertTrue(pageFile(combined).isFile(), "the combined page has no file: " + pageFile(combined));

        assertTrue(tilesIn(pageFile(combined)).size() > tilesIn(pageFile(page)).size(), "the combined page holds no"
            + " more than the page it was combined from");

        assertTrue(Components.waitFor(() -> idInTheSetup(combined) != null
            && excludedInTheSetup().contains(idInTheSetup(combined)), 10000), "the combined page is not kept out of"
            + " autonomy: excluded " + excludedInTheSetup() + ", pages " + namesInTheSetup());
    }

    /**
     * Combine Linked Pages on a page with no links says there is nothing to combine, and changes nothing.
     */
    @Test
    public void testCombineWithNoLinksSaysSoAndChangesNothing() throws Exception
    {
        onPage("5 - Test");

        Map<String, String> before = fingerprint();

        try (Answering answering = Answering.start(message -> null))
        {
            SwingUtilities.invokeLater(menuItem("layout.ui.menuCombineLinkedPages")::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Combine Linked Pages said nothing on a page with no links");

            assertEquals(answering.asked().get(0), I18n.t("layout.ui.infoNothingLinkedFromHere"));

            Components.settle();
        }

        assertEquals(model.getLayoutList().size(), 5, "a page was made from a page with no links");

        assertEquals(fingerprint(), before, "the refusal changed the layout's folder");
    }

    // -------------------------------------------------------------------------------- leaving with unsaved work (FR-295)

    private static final String MAIN = "1 - Main";

    /** The saved data as found: the exits these claims make save the window and the locomotives. */
    private static final support.SavedData FOUND = support.SavedData.take();

    @org.testng.annotations.AfterClass(alwaysRun = true)
    public static void putTheDataBack() throws Exception
    {
        FOUND.putBack();
    }

    /** The answer to the switch question (Save, Discard or Cancel); every other dialog is read and closed. */
    private static java.util.function.Function<String, Answering.Answer> pressing(String question, String button)
    {
        return message -> message.contains(question) ? Answering.press(button) : null;
    }

    /** Changes a station's longest train in the setup, so the editor holds unsaved work; returns that square. */
    private org.traincontrol.automationui.TileGraph.TileKey editTheSetup() throws Exception
    {
        final org.traincontrol.automationui.AutonomySession session = ui.getAutonomySession();

        final org.traincontrol.automationui.TileGraph.TileKey edited = session.getReducer().getPoints().keySet().stream()
            .filter(tile -> session.getStore().isStation(tile)).findFirst().orElse(null);

        assertNotNull(edited, "precondition: no station in the setup");

        longestTrainFound = longestTrainAt(edited);

        final int length = longestTrainFound == 7 ? 6 : 7;

        // And the running layout rebuilt, as a gesture does, or the exit's fold of the railway would undo the edit itself
        SwingUtilities.invokeAndWait(() ->
        {
            session.setPointProperty(edited, "maxTrainLength", length);

            ui.rebuildRunningLayoutFromSetup();
        });

        Components.settle();

        assertEquals(longestTrainAt(edited), length, "precondition: the setup edit did not take");

        return edited;
    }

    /** The station's longest train as the setup held it before `editTheSetup`. */
    private int longestTrainFound;

    private int longestTrainAt(org.traincontrol.automationui.TileGraph.TileKey station)
    {
        Object value = ui.getAutonomySession().getPointProperty(station, "maxTrainLength");

        return value instanceof Number ? ((Number) value).intValue() : -1;
    }

    /** The setup's configuration file made read-only, as a locked disk refuses it; the caller frees it again. */
    private File refuseTheSetupFile()
    {
        File file = new File(sandbox.getFolder(), "config/autonomy/configuration-"
            + ui.getAutonomySession().getStore().getActiveConfiguration() + ".json");

        assertTrue(file.isFile() && file.setReadOnly(), "precondition: " + file + " could not be made read-only");

        return file;
    }

    /** What the editor says when the setup could not be put back by a Discard. */
    private static String theFailedDiscardSaid()
    {
        return I18n.f("autosetup.ui.errorDiscardFailed", I18n.t("autosetup.log.restoreFailedAfterCancel"));
    }

    /**
     * The exit's question answered with `button` for an editor whose `file` cannot be written: the exit must be
     * refused.  Frees the file again and returns what was asked, the question first.
     */
    private List<String> theExitIsRefusedAfter(Watched editor, File file, String button) throws Exception
    {
        try (Answering answering = Answering.start(pressing(I18n.t("layout.ui.confirmSwitchWithUnsavedWork"), button)))
        {
            assertFalse(maySettle(editor), "the exit went ahead although " + file.getName() + " could not be written");

            return new ArrayList<>(answering.asked());
        }
        finally
        {
            file.setWritable(true);
        }
    }

    private static boolean maySettle(Watched editor) throws Exception
    {
        return Components.onTheEventThread(editor.window::maySettleBeforeExit);
    }

    private static void callOnTheEditor(Watched editor, String method, Class<?>[] types, Object... args) throws Exception
    {
        final java.lang.reflect.Method call = Reflect.method(LayoutEditor.class, method, types);

        Components.onTheEventThread(() -> call.invoke(editor.window, args));
    }

    /** The close box, on the event thread; the exit it ends in is refused by `guard`. */
    private void closeTheMainWindow() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                ui.dispatchEvent(new java.awt.event.WindowEvent(ui, java.awt.event.WindowEvent.WINDOW_CLOSING));
            }
            catch (RuntimeException refused)
            {
                // the exit, refused by the guard
            }
        });

        Components.settle();
    }

    private File preEditNote()
    {
        return new File(sandbox.getFolder(), "config/autonomy/setup-before-edit.json");
    }

    /**
     * Discard in the setup editor that cannot write the setup back says so and keeps the editor, with the exit
     * canceled, so the user can try again.
     *
     * MUTATION: in `settleUnsavedWork`, leave out the `return false` after the failed discard's message.
     */
    @Test
    public void testADiscardThatCannotBeWrittenKeepsTheSetupEditorOpen() throws Exception
    {
        Watched editor = editPage(MAIN, true);

        editTheSetup();

        List<String> asked = theExitIsRefusedAfter(editor, refuseTheSetupFile(), I18n.t("layout.ui.switchDiscard"));

        assertEquals(asked.size(), 2, "the failed discard did not say so: " + asked);

        assertEquals(asked.get(1), theFailedDiscardSaid(), "the failed discard says something else");

        editor.wasNeverClosed();
    }

    /**
     * Save in the setup editor that cannot be written says why and keeps the editor and the edit: the exit does not
     * go ahead on a save that did not happen.
     *
     * MUTATION: in `settleUnsavedWork`, drop the `saveBeforeLeaving` test after a Save.
     */
    @Test
    public void testASaveThatCannotBeWrittenKeepsTheSetupEditorAndItsEdit() throws Exception
    {
        Watched editor = editPage(MAIN, true);

        org.traincontrol.automationui.TileGraph.TileKey station = editTheSetup();

        int edited = longestTrainAt(station);

        List<String> asked = theExitIsRefusedAfter(editor, refuseTheSetupFile(), I18n.t("layout.ui.switchSave"));

        assertEquals(asked.size(), 2, "the failed save did not say so: " + asked);

        editor.wasNeverClosed();

        assertEquals(longestTrainAt(station), edited, "the failed save lost the edit");
    }

    /**
     * Cancel at the exit's question stays: the exit is refused and the edit is neither saved nor thrown away.
     *
     * MUTATION: in `settleUnsavedWork`, read Cancel as an answer that goes on (`answer != 0 && answer != 1` removed).
     */
    @Test
    public void testCancelOnTheExitQuestionKeepsTheEditorAndItsEdit() throws Exception
    {
        Watched editor = editPage(MAIN, true);

        org.traincontrol.automationui.TileGraph.TileKey station = editTheSetup();

        int edited = longestTrainAt(station);

        try (Answering answering = Answering.start(pressing(I18n.t("layout.ui.confirmSwitchWithUnsavedWork"),
            I18n.t("layout.ui.switchCancel"))))
        {
            assertFalse(maySettle(editor), "Cancel did not cancel the exit");

            assertEquals(answering.asked().size(), 1, "Cancel was asked again or followed by a message: "
                + answering.asked());
        }

        editor.wasNeverClosed();

        assertEquals(longestTrainAt(station), edited, "Cancel changed the setup");
    }

    /**
     * The editor's own Cancel button, answered Yes to throwing the setup edits away, says so when the setup cannot be
     * written back, and the editor stays.
     *
     * MUTATION: in `mayLeave`, return true after the failed discard's message.
     */
    @Test
    public void testLeavingThroughCancelWithADiscardThatFailsKeepsTheEditor() throws Exception
    {
        Watched editor = editPage(MAIN, true);

        editTheSetup();

        File refused = refuseTheSetupFile();

        try (Answering answering = Answering.start(pressing(I18n.t("autosetup.ui.confirmExitWithoutSaving"),
            String.valueOf(TrainControlUI.YES_NO_OPTS[0]))))
        {
            callOnTheEditor(editor, "confirmExit", new Class<?>[0]);

            assertEquals(answering.asked().size(), 2, "the failed discard did not say so: " + answering.asked());

            assertEquals(answering.asked().get(1), theFailedDiscardSaid(), "the failed discard says something else");
        }
        finally
        {
            refused.setWritable(true);
        }

        editor.wasNeverClosed();
    }

    /**
     * Save in the track editor that cannot write the page says so and keeps the editor and its unsaved turn.
     *
     * MUTATION: in `saveBeforeLeaving`, return true from the catch.
     */
    @Test
    public void testASaveThatCannotWriteThePageKeepsTheTrackEditorAndItsTurn() throws Exception
    {
        Watched editor = editPage(MAIN, false);

        turnASquare(editor);

        assertTrue(pageFile(MAIN).setReadOnly(), "precondition: the page could not be made read-only");

        List<String> asked = theExitIsRefusedAfter(editor, pageFile(MAIN), I18n.t("layout.ui.switchSave"));

        assertEquals(asked.size(), 2, "the failed save did not say so: " + asked);

        editor.wasNeverClosed();

        assertTrue(Components.onTheEventThread(editor.window::canUndo), "the failed save dropped the unsaved turn");
    }

    /**
     * A switch to the setup that finds no setup to edit by the time it arrives says so and stays on the track page in
     * the same window.
     *
     * MUTATION: in `arriveAt`, leave out the message and the fall back to the track.
     */
    @Test
    public void testASwitchToASetupThatWentAwayStaysOnTheTrack() throws Exception
    {
        Watched editor = editPage(MAIN, false);

        final org.traincontrol.automationui.AutonomySession session = ui.getAutonomySession();

        String active = session.getStore().getActiveConfiguration();

        assertNotNull(active, "precondition: the setup has no active configuration");

        try (Answering answering = Answering.start(message -> null))
        {
            // The setup chosen away while the switch was on its way
            session.getStore().setActiveConfiguration(null);

            callOnTheEditor(editor, "arriveAt", new Class<?>[] {String.class, boolean.class}, MAIN, true);

            assertTrue(answering.awaitAsked(1, 10000), "the switch to a missing setup said nothing");

            assertEquals(answering.asked().get(0), I18n.t("autosetup.ui.errorNoSetupToEdit"), "it said something else");

            Components.settle();
        }
        finally
        {
            session.getStore().setActiveConfiguration(active);
        }

        assertTrue(Components.waitFor(() -> editor.shows(MAIN), 10000), "the window left the page: " + titles());

        assertFalse(Components.onTheEventThread(editor.window::isAutonomyMode), "the window shows a setup that is not there");
    }

    /**
     * Edit pressed with an editor already open brings that editor forward and asks nothing.
     *
     * MUTATION: in `openLayoutEditor`, skip the open editor's case (`if (isLayoutEditorOpen())` to `if (false)`).
     */
    @Test
    public void testEditWithAnEditorOpenBringsItForwardAndAsksNothing() throws Exception
    {
        Watched editor = editPage(MAIN, false);

        try (Answering answering = Answering.start(message -> null))
        {
            SwingUtilities.invokeAndWait(() -> ui.openLayoutEditor(MAIN, false, null));

            Components.settle();

            assertEquals(answering.asked(), Collections.emptyList(), "Edit with an editor open asked something");
        }

        editor.wasNeverClosed();
    }

    /**
     * Edit pressed while its button is gray with no editor open says why and opens nothing.
     *
     * MUTATION: in `openLayoutEditor`, leave out the message of a gray button.
     */
    @Test
    public void testEditWithItsButtonGraySaysWhy() throws Exception
    {
        final javax.swing.JButton edit = (javax.swing.JButton) Reflect.get(TrainControlUI.class, ui, "editLayoutButton");

        SwingUtilities.invokeAndWait(() -> edit.setEnabled(false));

        try (Answering answering = Answering.start(message -> null))
        {
            SwingUtilities.invokeAndWait(() -> ui.openLayoutEditor(MAIN, false, null));

            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(I18n.t("autosetup.ui.errorEditorAlreadyOpen")),
                "Edit with a gray button did not say why");
        }

        assertEquals(editors().size(), 0, "an editor opened from a gray button: " + titles());
    }

    /** Runs `exit` under a guard that refuses and records System.exit; returns the guard. */
    private support.NoExit exitingWith(java.util.concurrent.Callable<Void> exit) throws Exception
    {
        support.NoExit guard = new support.NoExit();

        System.setSecurityManager(guard);

        try
        {
            exit.call();
        }
        finally
        {
            System.setSecurityManager(null);
        }

        return guard;
    }

    /**
     * An update that cannot start is told to the user at the exit, and TrainControl and its open editor stay: the
     * editor is closed only once nothing can refuse the exit.
     *
     * MUTATION: in `WindowClosed`, leave out the `return` after the updater's message.
     */
    @Test
    public void testAnUpdateThatCannotStartKeepsTheWindowAndItsEditorOpen() throws Exception
    {
        Watched editor = editPage(MAIN, false);

        final File download = new File(sandbox.getFolder(), "TrainControl-9.9.9.jar");

        final File jar = new File(sandbox.getFolder(), "TrainControl.jar");

        support.NoExit guard;

        try (Answering answering = Answering.start(message -> null))
        {
            guard = exitingWith(() ->
            {
                ui.updateHandOver.exitWith(new org.traincontrol.util.SelfUpdate.Pending(jar, download, "9.9.9"),
                    () ->
                    {
                        try
                        {
                            closeTheMainWindow();
                        }
                        catch (Exception e)
                        {
                            throw new IllegalStateException(e);
                        }
                    });

                return null;
            });

            assertEquals(answering.asked().size(), 1, "the refused update did not say so once: " + answering.asked());

            assertTrue(answering.asked().get(0).startsWith(I18n.t("ui.update.errorCannotStart").split("[{]0[}]")[0])
                && answering.asked().get(0).contains(download.getName()), "it said something else: "
                + answering.asked());
        }
        finally
        {
            org.traincontrol.util.SelfUpdate.releaseTheExitLockForTests();
        }

        assertEquals(guard.exits(), Collections.emptyList(), "TrainControl closed although the updater did not start");

        editor.wasNeverClosed();

        assertTrue(ui.isDisplayable(), "the main window closed");
    }

    /**
     * Closing TrainControl with the track editor holding unsaved work, answered Discard, closes the editor first,
     * puts the setup back as the editor found it and leaves no pre-edit note for the next start to apply.
     *
     * MUTATION: in `WindowClosed`, leave out `openEditor.completeExitDiscard()`.
     */
    @Test
    public void testDiscardOnTheWayOutPutsTheSetupBackAndClosesTheEditor() throws Exception
    {
        Watched editor = editPage(MAIN, false);

        org.traincontrol.automationui.TileGraph.TileKey station = editTheSetup();

        turnASquare(editor);

        assertTrue(preEditNote().isFile(), "precondition: the open editor left no pre-edit note");

        support.NoExit guard;

        try (Answering answering = Answering.start(pressing(I18n.t("layout.ui.confirmSwitchWithUnsavedWork"),
            I18n.t("layout.ui.switchDiscard"))))
        {
            guard = exitingWith(() ->
            {
                closeTheMainWindow();

                return null;
            });
        }

        assertEquals(guard.exits(), Collections.singletonList(0), "TrainControl did not close");

        assertFalse(editor.window.isDisplayable(), "the editor was left open by the exit");

        assertEquals(longestTrainAt(station), longestTrainFound, "Discard on the way out did not put the setup back");

        assertFalse(preEditNote().isFile(), "the exit left the pre-edit note, which the next start would apply");
    }

    /**
     * Closing TrainControl with an editor open and nothing to settle closes the editor too, so its pre-edit note is
     * removed and the next start does not take the setup back to before the edit.
     *
     * MUTATION: in `WindowClosed`, leave out `openEditor.dispose()`.
     */
    @Test
    public void testClosingTheApplicationClosesTheEditorAndItsNote() throws Exception
    {
        Watched editor = editPage(MAIN, false);

        assertTrue(preEditNote().isFile(), "precondition: the open editor left no pre-edit note");

        support.NoExit guard = exitingWith(() ->
        {
            closeTheMainWindow();

            return null;
        });

        assertEquals(guard.exits(), Collections.singletonList(0), "TrainControl did not close");

        assertFalse(editor.window.isDisplayable(), "the editor was left open by the exit");

        assertFalse(preEditNote().isFile(), "the exit left the pre-edit note, which the next start would apply");
    }

    /**
     * Cancel at the exit's question keeps TrainControl open with the editor and its unsaved turn.
     *
     * MUTATION: in `WindowClosed`, leave out the `return` after the open windows' question.
     */
    @Test
    public void testCancelOnTheWayOutKeepsTheApplicationAndTheEditorsWork() throws Exception
    {
        Watched editor = editPage(MAIN, false);

        turnASquare(editor);

        support.NoExit guard;

        try (Answering answering = Answering.start(pressing(I18n.t("layout.ui.confirmSwitchWithUnsavedWork"),
            I18n.t("layout.ui.switchCancel"))))
        {
            guard = exitingWith(() ->
            {
                closeTheMainWindow();

                return null;
            });
        }

        assertEquals(guard.exits(), Collections.emptyList(), "TrainControl closed although the user canceled");

        editor.wasNeverClosed();

        assertTrue(Components.onTheEventThread(editor.window::canUndo), "Cancel lost the editor's unsaved turn");

        assertTrue(ui.isDisplayable(), "the main window closed");
    }

    // ------------------------------------------------------------------------------------------------ the window

    /** An editor window, with what has been done to the window itself. */
    private final class Watched
    {
        final LayoutEditor window;
        final AtomicInteger closedOrHidden = new AtomicInteger();

        Watched(LayoutEditor window)
        {
            this.window = window;

            window.addWindowListener(new java.awt.event.WindowAdapter()
            {
                @Override
                public void windowClosing(java.awt.event.WindowEvent e)
                {
                    closedOrHidden.incrementAndGet();
                }

                @Override
                public void windowClosed(java.awt.event.WindowEvent e)
                {
                    closedOrHidden.incrementAndGet();
                }
            });

            window.addComponentListener(new java.awt.event.ComponentAdapter()
            {
                @Override
                public void componentHidden(java.awt.event.ComponentEvent e)
                {
                    closedOrHidden.incrementAndGet();
                }
            });
        }

        /** The page this window shows, from its title, or null when it is not showing. */
        String page()
        {
            for (String page : model.getLayoutList())
            {
                if (shows(page)) return page;
            }

            return null;
        }

        boolean shows(String page)
        {
            return window.isShowing() && (window.getTitle().startsWith(I18n.f("app.ui.windowLayoutEditorTitle", page))
                || window.getTitle().startsWith(I18n.f("autosetup.ui.windowTitle", page)));
        }

        /** The window was never closed, hidden or replaced. */
        void wasNeverClosed()
        {
            assertEquals(closedOrHidden.get(), 0, "the editor window was closed or hidden: " + titles());

            assertTrue(window.isShowing(), "the editor window is gone: " + titles());

            assertEquals(editors().size(), 1, "more than one editor is open: " + titles());
        }

        /** The same window, on the same page, with its unsaved turn still there. */
        void isAsItWas(String page) throws Exception
        {
            wasNeverClosed();

            assertTrue(shows(page), "the editor is not on " + page + ": " + titles());

            assertTrue(Components.onTheEventThread(window::canUndo), "the editor's unsaved work is gone");
        }
    }

    /** The windows the questions hang off, one per question opened while it watches. */
    private static final class Owners implements AutoCloseable
    {
        private final Map<JDialog, Window> owners = Collections.synchronizedMap(new java.util.IdentityHashMap<>());

        // Any of the question's window events counts it, once: a question answered at once can close before its
        // WINDOW_OPENED is delivered, and its WINDOW_CLOSED always is
        private final java.awt.event.AWTEventListener opened = event ->
        {
            if (event.getSource() instanceof JDialog && !owners.containsKey(event.getSource())
                && Components.find((JDialog) event.getSource(), JOptionPane.class, null) != null)
            {
                owners.put((JDialog) event.getSource(), ((JDialog) event.getSource()).getOwner());
            }
        };

        Owners()
        {
            java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(opened, java.awt.AWTEvent.WINDOW_EVENT_MASK);
        }

        @Override
        public void close()
        {
            java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(opened);
        }

        int count()
        {
            return owners.size();
        }

        void allAre(Window expected)
        {
            synchronized (owners)
            {
                for (Window owner : owners.values())
                {
                    assertTrue(owner == expected, "a question hangs off " + (owner == null ? null
                        : owner.getName() + " " + owner.getClass().getSimpleName()) + ", not the editor");
                }
            }
        }
    }

    /** Opens the editor on this page in the mode wanted, without remembering the mode, and waits for it. */
    private Watched editPage(final String page, final boolean autonomy) throws Exception
    {
        showInTheMainWindow(page);

        SwingUtilities.invokeAndWait(() -> ui.openLayoutEditor(page, autonomy, null));

        assertTrue(Components.waitFor(() -> editorOn(page) != null, 15000), "the editor did not open on " + page + ": "
            + titles());

        Components.settle();

        return new Watched(editorOn(page));
    }

    private void showInTheMainWindow(final String page)
    {
        javax.swing.JComboBox<?> box = pageList();

        Components.select(box, page);

        assertTrue(Components.waitFor(() -> page.equals(String.valueOf(box.getSelectedItem())), 5000),
            "precondition: the page list would not show " + page);

        Components.settle();
    }

    /** The main window's page list. */
    private javax.swing.JComboBox<?> pageList()
    {
        final String first = model.getLayoutList().get(0);

        javax.swing.JComboBox<?> box = Components.find(ui, javax.swing.JComboBox.class, b ->
        {
            for (int i = 0; i < b.getItemCount(); i++)
            {
                if (first.equals(String.valueOf(b.getItemAt(i)))) return true;
            }

            return false;
        });

        assertNotNull(box, "the window has no page list");

        return box;
    }

    /** Picks a page in the page list, as the user does. */
    private void onPage(final String page) throws Exception
    {
        Components.select(pageList(), page);

        assertTrue(Components.waitFor(() -> page.equals(String.valueOf(pageList().getSelectedItem())), 5000),
            "precondition: the page list would not show " + page);

        Components.settle();
    }

    /** The menu item whose text is this key's. */
    private AbstractButton menuItem(String key)
    {
        final AbstractButton item = Components.withText(ui, I18n.t(key));

        assertNotNull(item, "the window has no " + I18n.t(key));

        return item;
    }

    /** Layouts > Manage Pages... */
    private javax.swing.JMenuItem managePages()
    {
        AbstractButton item = Components.withText(ui, I18n.t("ui.main.toolbar.managePages"));

        assertTrue(item instanceof javax.swing.JMenuItem, "the Layouts menu has no "
            + I18n.t("ui.main.toolbar.managePages"));

        return (javax.swing.JMenuItem) item;
    }

    /** Opens and shuts the Layouts menu, so its guard runs as it does for the user. */
    private void openTheLayoutsMenu() throws Exception
    {
        final javax.swing.JMenu layouts = field("layoutMenu", javax.swing.JMenu.class);

        SwingUtilities.invokeAndWait(() ->
        {
            layouts.setSelected(true);
            layouts.setSelected(false);
        });

        Components.settle();
    }

    /** Whether this editor's Manage Pages menu is open. */
    private static boolean pageMenuOpenIn(LayoutEditor editor)
    {
        if (editor == null) return false;

        javax.swing.JMenu menu = Components.find(editor, javax.swing.JMenu.class,
            m -> I18n.t("layout.ui.menuTools").equals(m.getText()));

        return menu != null && Components.onTheEventThread(menu::isPopupMenuVisible);
    }

    private <T> T field(String name, Class<T> type) throws Exception
    {
        return type.cast(Reflect.get(TrainControlUI.class, ui, name));
    }

    /** Presses the editor's own item for this action. */
    private static void click(Watched editor, String key)
    {
        AbstractButton item = iconsOf(editor.window).get(I18n.t(key));

        if (item == null) item = Components.withText(editor.window, I18n.t(key));

        assertNotNull(item, "the layout editor has no " + I18n.t(key));

        // An item of an open menu closes it first, as a click on it does
        if (item instanceof javax.swing.JMenuItem && !(item instanceof javax.swing.JMenu))
        {
            support.Mouse.choose((javax.swing.JMenuItem) item);
        }
        else Components.press(item);
    }

    /** The sidebar's strip icons by tooltip (FR-174): they have no text. */
    private static Map<String, AbstractButton> iconsOf(LayoutEditor editor)
    {
        return Components.onTheEventThread(() ->
        {
            Map<String, AbstractButton> found = new java.util.HashMap<>();

            collectIcons(editor, found);

            return found;
        });
    }

    private static void collectIcons(java.awt.Component part, Map<String, AbstractButton> found)
    {
        if (part instanceof javax.swing.JButton && !(part instanceof javax.swing.JMenuItem)
            && "toolBarButton".equals(((javax.swing.JButton) part).getClientProperty("JButton.buttonType"))
            && ((javax.swing.JButton) part).getToolTipText() != null)
        {
            found.put(((javax.swing.JButton) part).getToolTipText(), (javax.swing.JButton) part);
        }

        if (part instanceof java.awt.Container)
        {
            for (java.awt.Component child : ((java.awt.Container) part).getComponents()) collectIcons(child, found);
        }
    }

    /** Turns a track square, so the editor has unsaved work; returns its x, y and new orientation. */
    private static int[] turnASquare(Watched editor) throws Exception
    {
        LayoutLabel square = Components.find(editor.window, LayoutLabel.class,
            l -> l.getComponent() != null && !l.getComponent().isText());

        assertNotNull(square, "precondition: the page has no track square to turn");

        final org.traincontrol.base.LayoutDiagramComponent tile = square.getComponent();

        final int was = tile.getOrientation();

        SwingUtilities.invokeAndWait(() -> editor.window.rotate(square));

        assertTrue(Components.onTheEventThread(editor.window::canUndo), "precondition: the turn left nothing unsaved");

        final int now = Components.onTheEventThread(() -> square.getComponent().getOrientation());

        assertTrue(now != was, "precondition: the turn did not change the square's orientation");

        return new int[] {tile.getX(), tile.getY(), now};
    }

    /** Marks a probe route running, as `MarklinRoute.execRoute` does. */
    private void aRouteRuns()
    {
        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(PROBE, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the probe route could not be made");

        assertTrue(model.getRoute(PROBE).setExecuting(), "precondition: the probe route would not run");
    }

    private static List<LayoutEditor> editors()
    {
        return support.EditorsOpen.editors();
    }

    private static List<String> titles()
    {
        return support.EditorsOpen.titles();
    }

    /** The editor that is showing this page, or null. */
    private static LayoutEditor editorOn(String page)
    {
        return support.EditorsOpen.editorOn(page);
    }

    private File pageFile(String page)
    {
        return new File(sandbox.getFolder(), "config/gleisbilder/" + page + ".cs2");
    }

    private String index() throws Exception
    {
        return new String(Files.readAllBytes(new File(sandbox.getFolder(), "config/gleisbild.cs2").toPath()),
            StandardCharsets.UTF_8).replace("\r", "");
    }

    /** A page file's squares, each as its kind and turn, sorted. */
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

    /** The autonomy setup's page names, by page id. */
    private Map<String, String> namesInTheSetup()
    {
        Map<String, String> names = new TreeMap<>();

        org.json.JSONObject pages = setup().optJSONObject("pages");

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

    private List<String> excludedInTheSetup()
    {
        List<String> excluded = new ArrayList<>();

        org.json.JSONArray ids = setup().optJSONArray("excludedPages");

        if (ids != null) for (int i = 0; i < ids.length(); i++) excluded.add(String.valueOf(ids.get(i)));

        return excluded;
    }

    private org.json.JSONObject setup()
    {
        try
        {
            return new org.json.JSONObject(new String(Files.readAllBytes(
                new File(sandbox.getFolder(), "config/autonomy/setup.json").toPath()), StandardCharsets.UTF_8));
        }
        catch (Exception e)
        {
            return new org.json.JSONObject();
        }
    }

    /** Every file in the layout's folder, by its path there, with a digest of its bytes. */
    private Map<String, String> fingerprint() throws Exception
    {
        Map<String, String> files = new TreeMap<>();

        Path root = sandbox.getFolder().toPath();

        List<Path> found = new ArrayList<>();

        try (java.util.stream.Stream<Path> walk = Files.walk(root))
        {
            walk.filter(Files::isRegularFile).forEach(found::add);
        }

        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");

        for (Path file : found)
        {
            files.put(root.relativize(file).toString(),
                java.util.Base64.getEncoder().encodeToString(digest.digest(Files.readAllBytes(file))));
        }

        return files;
    }
}
