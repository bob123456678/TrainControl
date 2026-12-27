package ui;

import java.awt.Component;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.Rectangle;
import java.awt.Window;
import java.io.Closeable;
import java.io.File;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.RailwayFold;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RemoteDeviceCollection;
import org.traincontrol.gui.app.UpdateFlow;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.autonomy.AutonomyMenu;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.SelfUpdate;
import support.Answering;
import support.Components;
import support.DiskState;
import support.EditedPages;
import support.EditorWindow;
import support.LayoutSandbox;
import support.LogTap;
import support.MainWindow;
import support.NoExit;
import support.Reflect;
import support.SavedData;
import support.Scenario;
import support.SettingsWindow;
import support.StandingTrain;

/**
 * FR-295: leaving or closing with unsaved work.  A Discard or Save that cannot be written, Cancel on the exit question,
 * the editor's Cancel button, a switch to a setup that went away, Edit with an editor open or a gray button, an update
 * that cannot start, and the application's close with an editor open (Discard, clean, Cancel): each refused exit keeps
 * the editor and its work, each allowed one closes the editor and leaves no note for the next start.  And the main window's
 * doors onto the setup, which leave the autonomy editor's unsaved edit alone.
 *
 * Each claim has a window of its own over a fresh sandboxed copy of the five-page test layout.
 */
public class testLeavingWithUnsavedWork extends EditedPages
{
    private static final String MAIN = "1 - Main";
    /** A train the live layout has standing at a station of its first page. */
    private static final String TRAIN = "EN57-947";

    /** The saved data as found: the exits these claims make save the window and the locomotives. */
    private static final SavedData FOUND = SavedData.take();

    @AfterClass(alwaysRun = true)
    public static void putTheDataBack() throws Exception
    {
        FOUND.putBack();
    }

    private static final String SAVE = "layout.ui.switchSave";
    private static final String DISCARD = "layout.ui.switchDiscard";
    private static final String CANCEL = "layout.ui.switchCancel";

    /** What an editor with unsaved work asks on the way out. */
    private static String theQuestion()
    {
        return I18n.t("layout.ui.confirmSwitchWithUnsavedWork");
    }

    /** Answers `theQuestion` by this button, `SAVE`, `DISCARD` or `CANCEL`; every other dialog is read and closed. */
    private static Answering answering(String button)
    {
        return answering(theQuestion(), button);
    }

    private static Answering answering(String question, String button)
    {
        return Answering.start(message -> message.contains(question) ? Answering.press(I18n.t(button)) : null);
    }

    /** Reads and closes whatever is asked. */
    private static Answering onlyListening()
    {
        return Answering.start(message -> null);
    }

    /** Changes a station's longest train in the setup, so the editor holds unsaved work; returns that square. */
    private TileGraph.TileKey editTheSetup() throws Exception
    {
        final AutonomySession session = ui.getAutonomySession();

        final TileGraph.TileKey edited = session.getReducer().getPoints().keySet().stream()
            .filter(tile -> session.getStore().isStation(tile)).findFirst().orElse(null);

        assertNotNull(edited, "precondition: no station in the setup");

        longestTrainFound = longestTrainAt(edited);

        final int length = longestTrainFound == 7 ? 6 : 7;

        // And the running layout rebuilt, as a gesture does, or the exit's fold of the railway would undo the edit itself
        Components.run(() ->
        {
            session.stations().setPointProperty(edited, "maxTrainLength", length);

            ui.rebuildRunningLayoutFromSetup();
        });

        Components.settle();

        assertEquals(longestTrainAt(edited), length, "precondition: the setup edit did not take");

        return edited;
    }

    /** Another edit of the setup, left unsaved. */
    private void editThePriority(TileKey station, int priority)
    {
        Components.onTheEventThread(() ->
            ui.getAutonomySession().stations().setPointNumber(station, "priority", priority, 0));
    }

    /** The station's longest train as the setup held it before `editTheSetup`. */
    private int longestTrainFound;

    private int longestTrainAt(TileGraph.TileKey station)
    {
        Object value = ui.getAutonomySession().stations().getPointProperty(station, "maxTrainLength");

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
        try (Answering answering = answering(button))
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

    /** The close box; the exit it ends in is refused by `exitingWith`'s guard. */
    private void closeTheMainWindow()
    {
        Components.run(() ->
        {
            try
            {
                ui.dispatchEvent(new WindowEvent(ui, WindowEvent.WINDOW_CLOSING));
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

        List<String> asked = theExitIsRefusedAfter(editor, refuseTheSetupFile(), DISCARD);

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

        TileGraph.TileKey station = editTheSetup();

        int edited = longestTrainAt(station);

        List<String> asked = theExitIsRefusedAfter(editor, refuseTheSetupFile(), SAVE);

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

        TileGraph.TileKey station = editTheSetup();

        int edited = longestTrainAt(station);

        try (Answering answering = answering(CANCEL))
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

        try (Answering answering = answering(I18n.t("autosetup.ui.confirmExitWithoutSaving"), "ui.yes"))
        {
            EditorWindow.askToLeave(editor.window);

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
     * MUTATION: in `saveBeforeLeaving`, return true where `refusedToSaveOverAHeldFile` refuses.
     */
    @Test
    public void testASaveThatCannotWriteThePageKeepsTheTrackEditorAndItsTurn() throws Exception
    {
        Watched editor = editPage(MAIN, false);

        turnASquare(editor);

        assertTrue(pageFile(MAIN).setReadOnly(), "precondition: the page could not be made read-only");

        List<String> asked = theExitIsRefusedAfter(editor, pageFile(MAIN), SAVE);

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

        final AutonomySession session = ui.getAutonomySession();

        String active = session.getStore().getActiveConfiguration();

        assertNotNull(active, "precondition: the setup has no active configuration");

        try (Answering answering = onlyListening())
        {
            // The setup chosen away while the switch was on its way
            session.getStore().setActiveConfiguration(null);

            EditorWindow.arriveAt(editor.window, MAIN, true);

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

        try (Answering answering = onlyListening())
        {
            Components.run(() -> ui.openLayoutEditor(MAIN, false, null));

            Components.settle();

            assertEquals(answering.asked(), Collections.emptyList(), "Edit with an editor open asked something");
        }

        editor.wasNeverClosed();
    }

    /**
     * Edit pressed while its button is gray with no editor open gives exactly one message and opens nothing (the text is
     * not pinned).
     *
     * MUTATION: in `openLayoutEditor`, leave out the message of a gray button.
     */
    @Test
    public void testEditWithItsButtonGrayGivesOneMessageAndOpensNothing() throws Exception
    {
        final JButton edit = MainWindow.part(ui, "editLayoutButton");

        Components.run(() -> edit.setEnabled(false));

        try (Answering answering = onlyListening())
        {
            Components.run(() -> ui.openLayoutEditor(MAIN, false, null));

            Components.settle();

            assertEquals(answering.asked().size(), 1, "Edit with a gray button did not give exactly one message: "
                + answering.asked());
        }

        assertEquals(editors().size(), 0, "an editor opened from a gray button: " + titles());
    }

    /** Closes TrainControl by its close box, the exit it ends in refused; the statuses it would have ended with. */
    private List<Integer> closingTrainControl() throws Exception
    {
        return exitingWith(this::closeTheMainWindow);
    }

    /** Runs `exit` with System.exit refused; the statuses it was called with. */
    private static List<Integer> exitingWith(Components.Action exit) throws Exception
    {
        NoExit guard = new NoExit();

        System.setSecurityManager(guard);

        try
        {
            exit.run();
        }
        finally
        {
            System.setSecurityManager(null);
        }

        return guard.exits();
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

        final SelfUpdate.HandOver handOver =
            MainWindow.<UpdateFlow>part(ui, "updateFlow").updateHandOver;

        List<Integer> exits;

        try (Answering answering = onlyListening())
        {
            exits = exitingWith(() -> handOver.exitWith(new SelfUpdate.Pending(jar, download, "9.9.9"), this::closeTheMainWindow));

            assertEquals(answering.asked().size(), 1, "the refused update did not say so once: " + answering.asked());

            assertTrue(answering.asked().get(0).startsWith(I18n.t("ui.update.errorCannotStart").split("[{]0[}]")[0])
                && answering.asked().get(0).contains(download.getName()), "it said something else: "
                + answering.asked());
        }
        finally
        {
            SelfUpdate.releaseTheExitLockForTests();
        }

        assertEquals(exits, Collections.emptyList(), "TrainControl closed although the updater did not start");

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

        TileGraph.TileKey station = editTheSetup();

        turnASquare(editor);

        assertTrue(preEditNote().isFile(), "precondition: the open editor left no pre-edit note");

        List<Integer> exits;

        try (Answering answering = answering(DISCARD))
        {
            exits = closingTrainControl();
        }

        assertEquals(exits, Collections.singletonList(0), "TrainControl did not close");

        assertFalse(editor.window.isDisplayable(), "the editor was left open by the exit");

        assertEquals(longestTrainAt(station), longestTrainFound, "Discard on the way out did not put the setup back");

        assertFalse(preEditNote().isFile(), "the exit left the pre-edit note, which the next start would apply");
    }

    /** What was asked with a choice of buttons: a notice about the setup can come up as a page refresh ends. */
    private static List<String> choicesIn(Answering answering)
    {
        return answering.questions().stream().filter(question -> question.buttons.size() > 1)
            .map(question -> question.message).collect(Collectors.toList());
    }

    /** Picks another page in the editor's list and closes `closed` in the same breath, before that page arrives. */
    private static void pickAPageAndClose(Watched editor, String page, Window closed) throws Exception
    {
        final JList<?> pages = Components.find(editor.window, JList.class,
            list -> list.getModel().getSize() > 0 && MAIN.equals(list.getModel().getElementAt(0)));

        assertNotNull(pages, "the editor has no page list");

        Components.run(() ->
        {
            int row = 0;

            while (!page.equals(pages.getModel().getElementAt(row))) row++;

            java.awt.Point at = pages.indexToLocation(row);

            pages.dispatchEvent(new MouseEvent(pages, MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, at.x + 2, at.y + 2, 1, false, MouseEvent.BUTTON1));

            assertTrue(editor.shows(MAIN), "precondition: the other page has arrived already");

            try
            {
                closed.dispatchEvent(new WindowEvent(closed, WindowEvent.WINDOW_CLOSING));
            }
            catch (SecurityException refused)
            {
                // the exit, refused by the guard
            }
        });

        Components.settle();
    }

    /**
     * Work answered Discard on the way to another page is not asked about again by closing the editor, or TrainControl,
     * before that page arrives.  A page action that fails and leaves the page up does not silence the question: a turn
     * made after it is asked about, and Cancel keeps it.
     *
     * MUTATION: drop `!changingPage &&` from `hasUnsavedWork`, and each close asks a second time.
     */
    @Test
    public void testWorkDiscardedOnTheWayToAnotherPageIsNotAskedAboutAgain() throws Exception
    {
        final String other = model.getLayoutList().stream().filter(page -> !MAIN.equals(page)).findFirst().get();

        final List<String> once = Collections.singletonList(theQuestion());

        Watched editor = editPage(MAIN, false);

        turnASquare(editor);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t(DISCARD))))
        {
            Components.run(() -> editor.window.stepOutFor(() -> editor.window.arriveOn(null)));

            Components.settle();

            assertEquals(answering.asked().size(), 1, "precondition: the page action asked: " + answering.asked());
        }

        assertTrue(Components.waitFor(() -> !EditorWindow.isSwitching(editor.window), 15000), "the page did not come back");

        turnASquare(editor);

        try (Answering answering = answering(CANCEL))
        {
            assertFalse(maySettle(editor), "the exit went ahead over a turn made after a page action that failed");

            assertEquals(answering.asked(), once, "the turn made after a page action that failed was not asked about");
        }

        editor.isAsItWas(MAIN);

        // The editor's close box: a second question would be another sentence, and is closed unanswered
        try (Answering answering = answering(DISCARD))
        {
            pickAPageAndClose(editor, other, editor.window);

            assertEquals(choicesIn(answering), once, "closing the editor asked again about discarded work");
        }

        assertFalse(editor.window.isDisplayable(), "the editor did not close");

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(
            MainWindow.<JButton>part(ui, "editLayoutButton")::isEnabled), 15000),
            "Edit did not come back after the close");

        Watched again = editPage(MAIN, false);

        turnASquare(again);

        List<Integer> exits;

        try (Answering answering = answering(DISCARD))
        {
            exits = exitingWith(() -> pickAPageAndClose(again, other, ui));

            assertEquals(choicesIn(answering), once, "closing TrainControl asked again about discarded work");
        }

        assertEquals(exits, Collections.singletonList(0), "TrainControl did not close");
    }

    /**
     * Closing the editor before the page picked in it arrives reads the pages twice, and the first read's end comes
     * while the second is still filling its pages (OB-618).  It finds every page: no notice says some are missing, the
     * setup's files keep their bytes, and the configuration, the page shown and Edit are as before.
     *
     * MUTATION: in `MarklinControlStation.syncLayouts`, assign `this.layoutDB = read` before the loop that fills it.
     */
    @Test
    public void testClosingTheEditorBeforeAPageArrivesMissesNoPage() throws Exception
    {
        final List<String> pages = model.getLayoutList();
        final String running = ui.getActiveDiagramConfiguration();
        final Object shown = pageList().getSelectedItem();

        // Folded once, so the setup's files are as a fold of this railway leaves them
        Components.run(ui::captureRunningLayout);

        final Map<String, String> files = fingerprint();

        assertNotNull(running, "precondition: no configuration is running");

        final List<String> inBetween = new ArrayList<>();

        try (Answering answering = onlyListening())
        {
            closeWithTheSecondReadHeld(() -> inBetween.addAll(model.getLayoutList()));

            assertEquals(answering.asked(), Collections.emptyList(), "closing the editor said something is wrong");

            assertEquals(inBetween, pages, "the second read was seen with only some of its pages");
        }

        assertEquals(fingerprint(), files, "closing the editor changed the layout's files");

        assertEquals(ui.getActiveDiagramConfiguration(), running, "the running configuration is not the one before");

        assertEquals(pageList().getSelectedItem(), shown, "the main window is on another page");

        assertEquals(litDoors(), DOORS, "Edit did not come back after the close");
    }

    /**
     * No door opens an editor while pages are still being read: the last read's end puts the session in the setup's
     * file back in use, and a Save made in an editor on the one before is undone with no message (OB-619).  Once the
     * last read ends every door is back, and an edit saved then stays, in the setup and in its file.
     *
     * MUTATION: in `applyLayoutEditingAvailability`, leave out `!ui.diagramRefreshUnderWay()`; or in `countRefresh`,
     * leave out the ask, and the doors stay lit until the refresh counted begins.
     */
    @Test
    public void testNoEditorOpensBeforeTheLastPageReadEnds() throws Exception
    {
        final String reading = "autosetup.ui.errorDiagramRefreshing";

        try (Answering answering = onlyListening())
        {
            closeWithTheSecondReadHeld(() ->
            {
                assertEquals(litDoors(), Collections.emptyList(), "an editor's door is lit with pages still being read");

                assertEquals(ui.whyAutonomyEditorCannotOpen(), reading, "the menus do not say the pages are being read");

                Components.run(() ->
                {
                    ui.openLayoutEditor(MAIN, false, null);
                    ui.openAutonomyEditor(null);
                    ui.openAutonomyEditorOnPage(MAIN);
                });

                Components.settle();

                assertEquals(editors().size(), 0, "an editor opened with pages still being read: " + titles());
            });

            assertEquals(answering.asked(), Collections.nCopies(3, I18n.t(reading)), "a door did not say why it is shut");
        }

        assertEquals(litDoors(), DOORS, "a door did not come back after the last read");

        assertEquals(Components.onTheEventThread(() ->
        {
            ui.layoutEditingCompleteFromTheEditor();

            return litDoors();
        }), Collections.emptyList(), "a door is lit with a refresh counted and not begun");

        assertTrue(Components.waitFor(() -> !ui.diagramRefreshUnderWay(), 15000), "the pages were not read again");

        Components.settle();

        final Watched editor = editPage(MAIN, true);

        final TileGraph.TileKey station = editTheSetup();

        final int saved = longestTrainAt(station);

        Components.press(EditorWindow.saveButton(editor.window));

        assertTrue(Components.waitFor(() -> !editor.window.isDisplayable() && !ui.diagramRefreshUnderWay(), 15000),
            "precondition: Save did not close the editor");

        Components.settle();

        assertEquals(longestTrainAt(station), saved, "the setup lost the longest train saved");

        assertEquals(theConfigurationOnDisk().getJSONObject("points")
            .getJSONObject(station.toString()).getInt("maxTrainLength"), saved, "the file lost the longest train saved");
    }

    /** The main window's buttons and menu that open an editor or change the pages. */
    private static final List<String> DOORS =
        Arrays.asList("editLayoutButton", "editAutonomyFromSettings", "modifyLocalLayoutMenu");

    /** Those of `DOORS` that can be pressed now. */
    private List<String> litDoors() throws Exception
    {
        final List<String> lit = new ArrayList<>();

        for (String door : DOORS)
        {
            final JComponent control = MainWindow.part(ui, door);

            if (Components.onTheEventThread(control::isEnabled)) lit.add(door);
        }

        return lit;
    }

    /**
     * Closes the track editor before the page picked in it arrives, so the pages are read twice; holds the second read
     * at its first page, and once the first one's end has run runs `meanwhile`; then lets it go and waits for it.
     */
    private void closeWithTheSecondReadHeld(Components.Action meanwhile) throws Exception
    {
        final List<String> pages = model.getLayoutList();

        final AtomicInteger underWay = MainWindow.part(ui, "refreshesUnderWay");
        final Thread inTheTest = Thread.currentThread();
        final Set<Thread> reads = ConcurrentHashMap.newKeySet();
        final CountDownLatch held = new CountDownLatch(1);
        final CountDownLatch letGo = new CountDownLatch(1);

        final Runnable atAPage = () ->
        {
            if (!reads.add(Thread.currentThread())) return;

            // The first read's end is posted behind this, so it runs only once the second read is held
            if (reads.size() == 1) SwingUtilities.invokeLater(() -> await(held));
            else
            {
                held.countDown();
                await(letGo);
            }
        };

        final Handler tap = LogTap.messagesInto(new ArrayList<String>()
        {
            @Override
            public boolean add(String message)
            {
                if (I18n.f("layout.imported", pages.get(0)).equals(message)) atAPage.run();

                return false;
            }
        });

        // Pages read into the list in use are held before the first one is in it
        final RemoteDeviceCollection<LayoutDiagram, String> inUse =
            new RemoteDeviceCollection<LayoutDiagram, String>()
        {
            @Override
            public void add(LayoutDiagram page, String name, String id)
            {
                if (Thread.currentThread() != inTheTest) atAPage.run();

                super.add(page, name, id);
            }
        };

        for (String page : pages) inUse.add(model.getLayout(page), page, page);

        Reflect.set(MarklinControlStation.class, model, "layoutDB", inUse);

        final Logger log =
            Logger.getLogger(MarklinControlStation.class.getName());

        final Watched editor = editPage(MAIN, false);

        log.addHandler(tap);

        try
        {
            pickAPageAndClose(editor, pages.get(1), editor.window);

            assertTrue(Components.waitFor(() -> reads.size() == 2 && underWay.get() == 1, 20000), "precondition: the"
                + " first read did not end inside the second; reads: " + reads.size() + ", under way: " + underWay);

            meanwhile.run();

            letGo.countDown();

            assertTrue(Components.waitFor(() -> underWay.get() == 0, 15000), "trains are still held after the reads");

            Components.settle();
        }
        finally
        {
            letGo.countDown();

            log.removeHandler(tap);
        }
    }

    /** Waits at most 15 seconds for `latch`, so a claim that goes wrong ends by itself. */
    private static void await(CountDownLatch latch)
    {
        try
        {
            latch.await(15, TimeUnit.SECONDS);
        }
        catch (InterruptedException stopped)
        {
            Thread.currentThread().interrupt();
        }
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

        List<Integer> exits = closingTrainControl();

        assertEquals(exits, Collections.singletonList(0), "TrainControl did not close");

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

        List<Integer> exits;

        try (Answering answering = answering(CANCEL))
        {
            exits = closingTrainControl();
        }

        assertEquals(exits, Collections.emptyList(), "TrainControl closed although the user canceled");

        editor.wasNeverClosed();

        assertTrue(Components.onTheEventThread(editor.window::canUndo), "Cancel lost the editor's unsaved turn");

        assertTrue(ui.isDisplayable(), "the main window closed");
    }

    /** Every item of a menu, those below its submenus too, by its path. */
    private static void itemsOf(Component part, String at, Map<String, JMenuItem> into)
    {
        String here = part instanceof JMenuItem ? at + " > " + ((JMenuItem) part).getText() : at;

        if (!(part instanceof JMenu) && part instanceof JMenuItem) into.put(here, (JMenuItem) part);

        Component[] below = part instanceof JMenu ? ((JMenu) part).getMenuComponents()
            : part instanceof JPopupMenu ? ((JPopupMenu) part).getComponents() : new Component[0];

        for (Component each : below) itemsOf(each, here, into);
    }

    /** The main window's doors that save the setup or read it again, by name; what one throws is its refusal. */
    private Map<String, Components.Action> setupDoors(TileKey held) throws Exception
    {
        final Map<String, Components.Action> doors = new LinkedHashMap<>();
        final Map<String, JMenuItem> items = new LinkedHashMap<>();
        final AutonomyMenu menu = Components.find(ui.getJMenuBar(), AutonomyMenu.class, each -> true);

        Components.run(() ->
        {
            Reflect.call(AutonomyMenu.class, menu, "rebuild");
            itemsOf(menu, "", items);
        });

        // Lit first: a menu open since before the editor still shows them so, and each door must refuse by itself.  Not
        // the debug export, which writes no setup and opens a folder.
        items.forEach((name, item) ->
        {
            if (!item.getText().equals(I18n.t("autosetup.ui.menuExportRawGraph"))) doors.put(name, () ->
            {
                item.setEnabled(true);
                item.doClick();
            });
        });

        for (String action : new String[] {"switchCSLayout", "initializeLocalLayout", "chooseLocalDataFolder", "downloadCSLayout",
            "duplicateLayout", "renameLayout", "deleteLayout"})
        {
            doors.put(action, () -> MainWindow.call(ui, action + "MenuItemActionPerformed", (Object) null));
        }

        doors.put("Add a Configuration", ui.getAutonomyViewerPanel()::initialize);
        doors.put("Combine Pages", () -> ui.layoutFileActions().combineLinkedPages(null));
        doors.put("Move Page", () -> ui.layoutFileActions().movePage(1, null));
        doors.put("Backup", ui::foldForABackup);
        doors.put("Restore", () -> Components.withText(ui, I18n.t("ui.main.toolbar.restoreData")).doClick());
        doors.put("a Java program's page tick", () -> model.getAutonomySetup().setPageEnabled(held.getPage(), true));
        doors.put("a Java program's save", () -> model.getAutonomySetup().save());

        for (int key : new int[] {KeyEvent.VK_X, KeyEvent.VK_V, KeyEvent.VK_DELETE})
        {
            doors.put(KeyEvent.getKeyText(key) + " over a train", () ->
            {
                ui.diagramLocGestures().setHoveredDiagramTile(held.getPage(), held.getX(), held.getY());
                MainWindow.call(ui, "locomotiveGestureOnDiagram", key, key != KeyEvent.VK_DELETE);
            });
        }

        doors.put("Exit, then Cancel", ui::closeTheEditors);

        return doors;
    }

    /**
     * With a configuration loaded and idle and an edit in memory only in the autonomy editor, no door of the main window
     * that saves the setup or reads it again writes the edit, loses it, clears its unsaved mark, touches the crash note or
     * builds the railway with it; closing still asks after each, and Cancel after them all restores the opening state.
     *
     * MUTATION: make `RunGates.refuseWhileEditorOpen` answer false; or, one at a time, drop the editor test in
     * `DiagramTrainKeys.locomotiveGestureOnDiagram`, `TrainControlUI.foldForABackup` or
     * `WindowSetupHost.whyAnEditHoldsTheSetup`: each fails, naming its doors.
     */
    @Test(timeOut = 240000)
    public void testNoMainWindowDoorSavesOrLosesTheAutonomyEditorsEdit() throws Exception
    {
        final AutonomySession session = ui.getAutonomySession();
        final TileKey held = aTrainStands(session);
        final Watched editor = editPage(MAIN, true);
        final String opened = theSetup();
        final List<String> faults = new ArrayList<>();
        int edit = 60;

        assertTrue(ui.getActiveDiagramConfiguration() != null && !ui.aRunHoldsTheSetup(), "precondition: not loaded and idle");

        for (Map.Entry<String, Components.Action> door : setupDoors(held).entrySet())
        {
            final int priority = ++edit;

            editThePriority(held, priority);

            final Map<String, String> saved = DiskState.setup(sandbox.getFolder());
            final Object setup = theSetup();
            final Object railway = model.getAutoLayout();

            try (Answering answering = answering(CANCEL))
            {
                SwingUtilities.invokeLater(() ->
                {
                    try
                    {
                        door.getValue().run();
                    }
                    catch (Exception refused)
                    {
                        // A Java program's refusal
                    }
                });

                // The exit asks from its own turn, late on a busy computer
                answering.awaitAsked(1, door.getKey().startsWith("Exit") ? 15000 : 400);
                Components.settle();

                final int asked = Collections.frequency(answering.asked(), theQuestion());

                if (Components.onTheEventThread(ui::closeTheEditors)
                    || Collections.frequency(answering.asked(), theQuestion()) != asked + 1)
                {
                    faults.add(door.getKey() + " left closing without its question");
                }
            }

            final Object left = Components.onTheEventThread(() -> ui.getAutonomySession().edits().snapshotSetup().toString());

            if (!DiskState.setup(sandbox.getFolder()).equals(saved)) faults.add(door.getKey() + " wrote the setup");
            if (!left.equals(setup)) faults.add(door.getKey() + " changed the edited setup");
            if (!ui.getAutonomySession().isDirty()) faults.add(door.getKey() + " cleared the unsaved mark");
            if (model.getAutoLayout() != railway) faults.add(door.getKey() + " built the railway again");

            // One that got through leaves nothing to press the rest against
            if (!faults.isEmpty()) break;
        }

        assertEquals(String.join("; ", faults), "", "with an unsaved edit in the autonomy editor");
        editor.wasNeverClosed();

        cancel(editor);
        Components.settle();

        assertEquals(theSetup(), opened,
            "Cancel did not restore the setup as the editor opened it");
    }

    /** Stands a train on a station of the page and saves, so a key over it has one to take; that square. */
    private TileKey aTrainStands(AutonomySession session) throws Exception
    {
        final TileKey square = session.getReducer().getPoints().keySet().stream().filter(tile -> MAIN.equals(tile.getPage())
            && session.getStore().isStation(tile)).findFirst().orElseThrow(() -> new AssertionError("no station on " + MAIN));

        StandingTrain.standOn(model, session, model.getLocList().get(0), square);

        return square;
    }

    /** Waits for the setup's work and the window to come to rest, and answers which trains the setup on disk pauses. */
    private Set<String> pausedOnDisk() throws Exception
    {
        Components.settle();

        return theSetupOnDisk().fold().getPausedLocomotives();
    }

    /** The setup read from its files with the pages, as a start reads it. */
    private AutonomySession theRailwayOnDisk() throws Exception
    {
        AutonomySession disk = new AutonomySession(sandbox.getFolder());

        disk.open(LayoutSandbox.wiredPages(model));

        return disk;
    }

    /** The active configuration as its file has it. */
    private JSONObject theConfigurationOnDisk() throws Exception
    {
        AutonomyCompanionStore disk = theSetupOnDisk().getStore();

        return disk.getConfiguration(disk.getActiveConfiguration());
    }

    private AutonomySession theSetupOnDisk() throws Exception
    {
        AutonomySession disk = new AutonomySession(sandbox.getFolder());
        disk.getStore().load();

        return disk;
    }

    /** The locomotive the setup stands on this square. */
    private Locomotive trainOn(TileKey held)
    {
        return model.getLocByName(ui.getAutonomySession().trains().getLocomotiveNameAt(held));
    }

    /** Closes the editor by its close box, throwing its work away; how many questions that took. */
    private int cancel(Watched editor) throws Exception
    {
        return EditorWindow.closeAnsweringYes(ui, editor.window);
    }

    /** Presses the editor's Save and waits for the editor to close and Edit to be back. */
    private void saveAndClose(Watched editor)
    {
        closeBy(editor.window, "layout.ui.saveChanges");
    }

    private void closeBy(LayoutEditor window, String button)
    {
        SwingUtilities.invokeLater(Components.withText(window, I18n.t(button))::doClick);
        assertTrue(Components.waitFor(() -> !window.isDisplayable()
            && ui.editorWindows().whyLayoutCannotBeEdited() == null, 15000), button + " did not close the editor");
    }

    /** Presses Is Active on Locomotive Settings' Autonomy tab, and Save if asked; else the window stays open, unsaved. */
    private void pressIsActiveInSettings(Locomotive train, boolean save) throws Exception
    {
        assertTrue(SettingsWindow.open(ui, train,
            LocomotiveSettingsWindow.Tab.AUTONOMY, null), "precondition: no Settings window");
        SettingsWindow.awaited();
        SettingsWindow.press(SettingsWindow.part("autonomy.active", JCheckBox.class));

        if (!save) return;

        final boolean was = train.isAutonomyPaused();

        SettingsWindow.press(SettingsWindow.save());
        SettingsWindow.closeIfOpen();
        assertEquals(train.isAutonomyPaused(), !was, "precondition: Save did not write Is Active");
    }

    /** Answers Save to the track editor on an exit that this train's Locomotive Settings, unsaved, then refuses. */
    private void saveOnARefusedExit(Locomotive train) throws Exception
    {
        pressIsActiveInSettings(train, false);

        LocomotiveSettingsWindow.unsavedAnswerForTest = 2;

        try (Answering answering = answering(SAVE))
        {
            List<Integer> exits = closingTrainControl();

            assertEquals(answering.asked().size(), 1, "precondition: the editor did not ask: " + answering.asked());
            assertEquals(exits, Collections.emptyList(), "precondition: the exit was not refused");
        }
        finally
        {
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
            SettingsWindow.closeIfOpen();
        }
    }

    /**
     * Save answered in the track editor on the way out, and the exit then refused by Locomotive Settings: the crash note
     * is what was saved, and Cancel later puts back what is edited after the Save and nothing from before it (OB-654).
     *
     * MUTATION: in `saveBeforeLeaving`'s track branch, call `undoPoint.forget()` in place of `takeTheUndoPoint`.
     */
    @Test(timeOut = 120000)
    public void testCancelAfterASaveOnARefusedExitPutsTheSetupBack() throws Exception
    {
        final AutonomySession session = ui.getAutonomySession();
        final TileKey held = aTrainStands(session);
        final String train = session.trains().getLocomotiveNameAt(held);
        final Watched editor = editPage(MAIN, false);
        final int[] turned = turnASquare(editor);

        // Before the Save, so Cancel must keep it
        editThePriority(held, 77);
        saveOnARefusedExit(model.getLocByName(train));

        assertFalse(Components.onTheEventThread(editor.window::canUndo), "Undo still has what was saved");
        assertTrue(session.edits().snapshotSetup().similar(session.getStore().editNote().unfinishedEdit()),
            "the crash note is not what was saved, so the next start after a crash would undo the Save");

        deleteTheSquare(editor, held);
        assertFalse(session.getStore().isStation(held), "precondition: the station was not deleted");

        cancel(editor);
        Components.settle();

        final AutonomySession after = ui.getAutonomySession();

        assertNotNull(model.getLayout(MAIN).getComponent(held.getX(), held.getY()), "precondition: the track was not put back");
        assertTrue(after.getStore().isStation(held), "Cancel put the track back without its station");
        assertEquals(after.trains().getLocomotiveNameAt(held), train, "Cancel lost the train standing there");
        assertEquals(after.stations().getPointProperty(held, "priority"), (Object) 77, "Cancel undid the setup from before the Save");
        assertEquals(model.getLayout(MAIN).getComponent(turned[0], turned[1]).getOrientation(), turned[2],
            "Cancel undid the turn that was saved");
    }

    /**
     * Is Active saved in Locomotive Settings while the autonomy editor holds an edit is the train's, not the editor's: a
     * pause and a going both outlive its Cancel and its Save, on the train and on disk, and with no configuration loaded
     * the next load has them too (OB-655).
     *
     * MUTATION: leave `keepAPressFromOutside` out of `AutonomyTab.apply`.
     */
    @Test(timeOut = 180000)
    public void testIsActiveSavedInLocomotiveSettingsOutlivesTheAutonomyEditor() throws Exception
    {
        final TileKey held = aTrainStands(ui.getAutonomySession());
        final Locomotive train = trainOn(held);
        final String configuration = ui.getActiveDiagramConfiguration();
        final List<String> faults = new ArrayList<>();
        int edit = 60;

        assertFalse(train.isAutonomyPaused(), "precondition: the train is paused");

        for (String leave : new String[] {"Cancel", "Save", "Cancel, nothing loaded"})
        {
            if (leave.endsWith("loaded")) Components.onTheEventThread(ui.autonomyLifecycle()::unloadAutonomy);

            for (boolean paused : new boolean[] {true, false})
            {
                final int priority = ++edit;
                final Watched editor = editPage(MAIN, true);

                editThePriority(held, priority);
                pressIsActiveInSettings(train, true);

                if (leave.equals("Save")) saveAndClose(editor);
                else cancel(editor);

                String after = (paused ? "a pause" : "a going") + " after " + leave;

                if (pausedOnDisk().contains(train.getName()) != paused) faults.add(after + " is not on disk");
                if (train.isAutonomyPaused() != paused) faults.add(after + " is lost on the train");
            }
        }

        // The last pause, for the load to bring
        final Watched editor = editPage(MAIN, true);

        pressIsActiveInSettings(train, true);
        cancel(editor);
        Components.settle();
        Components.onTheEventThread(() -> ui.loadConfiguration(configuration));
        Components.settle();

        if (!train.isAutonomyPaused()) faults.add("the next load set the paused train going");

        assertEquals(String.join("; ", faults), "", "Is Active saved in Locomotive Settings with the autonomy editor open");
    }

    /**
     * TrainControl ends with the autonomy editor open: the start after it keeps a pause and a going saved in Locomotive
     * Settings, the routing rule chosen and Clear Timetable, each saved at once by the main window, and undoes a pause
     * the editor made.
     *
     * MUTATION: leave the note out of `keepAPressFromOutside`, or out of `setGlobal`; or write the paused trains there
     * too.
     */
    @Test(timeOut = 180000)
    public void testACrashKeepsWhatTheMainWindowSavedWhileTheEditorWasOpen() throws Exception
    {
        final Locomotive train = trainOn(aTrainStands(ui.getAutonomySession()));
        final Locomotive other = model.getLocomotives().stream().filter(each -> each != train).findFirst().get();
        final JComboBox<?> rules = MainWindow.part(ui, "algorithmType");

        for (boolean paused : new boolean[] {true, false})
        {
            final Layout railway = model.getAutoLayout();
            final TimetablePath entry = new TimetablePath(train, Collections.singletonList(railway.getEdges().iterator().next()), 0);

            railway.setTimetable(Collections.singletonList(entry));

            final Watched editor = editPage(MAIN, true);

            pressIsActiveInSettings(train, true);
            Components.select(rules, rules.getItemAt((rules.getSelectedIndex() + 1) % rules.getItemCount()));
            changeTheTimetable("clear");
            Components.run(() -> ui.setLocomotivesActive(ui.getAutonomySession(), Collections.singletonList(other), false));
            Components.settle();

            final AutonomySession next = theRailwayOnDisk();

            assertTrue(next.edits().revertUnfinishedEdit(), "precondition: no crash note was left");
            assertEquals(next.fold().getPausedLocomotives(), paused ? Collections.singleton(train.getName())
                : Collections.emptySet(), "the trains paused after a crash");
            assertEquals(next.fold().getGlobal("pathPreference"), model.getAutoLayout().getPathPreference().name(),
                "the routing rule after a crash");
            assertEquals(next.fold().getGlobal("timetable"), "[]", "the timetable after a crash");

            cancel(editor);
            Components.settle();
        }
    }

    /**
     * With no configuration loaded, so an edit is announced only as unsaved, Is Active saved in Locomotive Settings leaves
     * the autonomy editor's edit marked unsaved (OB-656).
     *
     * MUTATION: in `setGlobal`, save with `saveWithoutReconciling()`.
     */
    @Test(timeOut = 120000)
    public void testIsActiveLeavesTheEditorsEditMarkedUnsaved() throws Exception
    {
        final TileKey held = aTrainStands(ui.getAutonomySession());

        Components.onTheEventThread(ui.autonomyLifecycle()::unloadAutonomy);

        final Watched editor = editPage(MAIN, true);
        final AutonomySession session = ui.getAutonomySession();
        final Locomotive train = trainOn(held);

        pressIsActiveInSettings(train, true);
        assertFalse(session.isDirty(), "Is Active marked a setup with nothing unsaved as unsaved");

        editThePriority(held, 77);
        pressIsActiveInSettings(train, true);
        assertTrue(session.isDirty(), "Is Active cleared the unsaved mark of the editor's edit");

        cancel(editor);
    }

    /**
     * The same of a train turned round and of a preset speed the setup keeps a copy of (OB-658).
     *
     * MUTATION: in `followTheTurn`, then in `recordInTheSetup`, save with `saveWithoutReconciling()`.
     */
    @Test(timeOut = 120000)
    public void testATurnAndASavedSpeedLeaveTheEditorsEditMarkedUnsaved() throws Exception
    {
        final TileKey held = aTrainStands(ui.getAutonomySession());
        final Locomotive train = trainOn(held);
        final List<String> faults = new ArrayList<>();
        int speed = 20;

        Components.onTheEventThread(ui.autonomyLifecycle()::unloadAutonomy);

        final Watched editor = editPage(MAIN, true);
        final AutonomySession session = ui.getAutonomySession();

        for (boolean unsaved : new boolean[] {false, true})
        {
            for (String door : new String[] {"a turn", "a saved speed"})
            {
                final int stored = speed;
                final int saved = speed += 7;

                Components.run(() -> session.stations().setPointProperty(held, "loc",
                    new JSONObject().put("name", train.getName()).put("speed", stored)));
                assertTrue(Components.onTheEventThread(session::saveQuietly), "precondition: the setup was not saved");
                if (unsaved) editThePriority(held, 50 + stored);

                assertNotNull(Components.onTheEventThread(() ->
                {
                    if (door.equals("a turn"))
                        return MainWindow.<Object>call(ui, "followTheTurn", train.getName());

                    train.setPreferredSpeed(saved);
                    ui.recordPresetSpeedInTheSetup(train);

                    return ((JSONObject) session.stations().getPointProperty(held, "loc")).getInt("speed") == saved
                        ? door : null;
                }), "precondition: " + door + " wrote nothing into the setup");

                if (session.isDirty() != unsaved) faults.add(door + (unsaved ? " cleared the mark" : " marked a saved setup"));
            }
        }

        cancel(editor);

        assertEquals(String.join("; ", faults), "", "the unsaved mark of the autonomy editor's edit");
    }

    /**
     * Presses the pause button on the train's card of the Auto tab, in the turn of the event thread that finds it reading
     * as the train is: a card just built does not yet.
     */
    private void pressPauseOnTheCard(Locomotive train, boolean paused)
    {
        final Class<?> type = AutonomyLocomotiveStatus.class;

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
        {
            for (Component card : Components.all(ui, Component.class, type::isInstance))
            {
                if (!train.equals(Reflect.get(type, card, "locomotive"))) continue;

                AbstractButton button = (AbstractButton) Reflect.get(type, card, "pauseButton");

                if (button.isSelected() == paused) return false;

                button.doClick();

                return true;
            }

            return false;
        }), 15000), "precondition: the train has no card to press");
        assertEquals(train.isAutonomyPaused(), paused, "precondition: the card's button did nothing");
    }

    /** Moves each slider and flips each box of the Auto tab, letting it go as the mouse does. */
    private void changeTheAutoTabsSettings() throws Exception
    {
        final Object tab = MainWindow.part(ui, "autonomySettingsTab");

        for (String name : new String[] {"maxDelay", "minDelay", "maxActiveTrains", "defaultLocSpeed", "maxLocInactiveSeconds",
            "preArrivalSpeedReduction", "maximumLatency", "turnOnFunctionsOnDeparture", "turnOffFunctionsOnArrival",
            "toggleSpecifiedRoutes"})
        {
            Components.onTheEventThread(() ->
            {
                JComponent control = MainWindow.part(ui, name);

                if (control instanceof JCheckBox)
                {
                    ((JCheckBox) control).setSelected(!((JCheckBox) control).isSelected());
                }
                else
                {
                    JSlider slider = (JSlider) control;

                    slider.setValue(slider.getValue() + (slider.getValue() < slider.getMaximum() ? 1 : -1));
                }

                return Reflect.call(tab.getClass(), tab, name + "MouseReleased", (Object) null);
            });
        }

        Components.settle();
    }

    /** The railway's settings by key, the timetable apart. */
    private JSONObject settingsOfTheRailway() throws Exception
    {
        JSONObject settings = Components.onTheEventThread(() ->
            RailwayFold.globalsOf(new JSONObject(model.getAutoLayout().toJSON())));

        settings.remove("timetable");

        return settings;
    }

    /** In the track editor, deletes a text of the page, moves it to an empty square, or shifts the rows under the first. */
    private void changeTheSquares(Watched editor, String how) throws Exception
    {
        final LayoutLabel text = Components.find(editor.window,
            LayoutLabel.class, each -> each.getComponent() != null && each.getComponent().isText());

        assertNotNull(text, "precondition: the page has no text left");

        Components.run(() ->
        {
            if (how.equals("deleted")) editor.window.delete(text);
            else if (how.equals("moved"))
            {
                editor.window.initCopy(text, null, true);
                editor.window.executeTool(Components.find(editor.window, LayoutLabel.class, each ->
                    each.getComponent() == null && editor.window.getGridX(each) == 3));
            }
            else
            {
                EditorWindow.setLastHovered(editor.window, EditorWindow.lastHovered(editor.window).x, 1);
                editor.window.shiftDown();
            }
        });

        assertEquals(Reflect.get(AutonomySession.class, ui.getAutonomySession(), "squaresMoved"), true,
            "precondition: no square was " + how);
    }

    /** Leaves by Save, by Cancel, by closing TrainControl ("exit"), or for another page with this answer, then Cancel. */
    private void leaveTheTrackEditor(Watched editor, String leave) throws Exception
    {
        if (leave.equals("Save")) saveAndClose(editor);
        else if (leave.equals("exit"))
        {
            try (Answering answering = answering(DISCARD))
            {
                assertEquals(closingTrainControl(),
                    Collections.singletonList(0), "TrainControl did not close: " + answering.asked());
            }
        }
        else if (leave.startsWith("layout"))
        {
            try (Answering answering = answering(leave))
            {
                SwingUtilities.invokeLater(() -> leaveForAnotherPage(editor));
                assertTrue(Components.waitFor(() -> editor.shows(anotherPage()), 15000), "the other page did not open: "
                    + answering.asked());
            }
        }

        if (editor.window.isDisplayable()) cancel(editor);
    }

    private String anotherPage()
    {
        return model.getLayoutList().stream().filter(page -> !MAIN.equals(page)).findFirst().get();
    }

    private void leaveForAnotherPage(Watched editor)
    {
        EditorWindow.switchTo(editor.window, anotherPage(), false);
    }

    private void goToAnotherPage(Watched editor)
    {
        leaveForAnotherPage(editor);
        assertTrue(Components.waitFor(() -> editor.shows(anotherPage()), 15000), "the other page did not open");
    }

    /** Deletes the track of a square in the track editor. */
    private static void deleteTheSquare(Watched editor, TileKey square)
    {
        Components.run(() -> editor.window.delete(labelAt(editor.window, square.getX(), square.getY())));
    }

    /** The square of a train the railway has standing. */
    private TileKey trainSquare() throws Exception
    {
        return Components.onTheEventThread(() -> AutonomyCompanionStore.parseTileKey(
            ui.whereTheTrainsAre().values().iterator().next()[3]));
    }

    /** Each part of the setup, each square its configuration says something of, and the railway's square of each train. */
    private Set<String> setupAndTrains() throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            final JSONObject setup = ui.getAutonomySession().edits().snapshotSetup();
            final JSONObject shared = setup.getJSONObject("shared");
            final JSONObject points = setup.getJSONObject("configurations").getJSONObject(setup.getString("active"))
                .getJSONObject("points");
            final Set<String> parts = new TreeSet<>();

            shared.toMap().forEach((key, part) -> parts.add(key + "=" + (part instanceof Map ? new TreeMap<>((Map<?, ?>) part)
                : part instanceof List ? new TreeSet<>((List<?>) part) : part)));
            for (String key : points.keySet()) if (points.getJSONObject(key).length() > 0) parts.add(key + "=" + points.get(key));
            ui.whereTheTrainsAre().forEach((train, at) -> parts.add(train + " on " + (at == null ? null : at[3])));

            return parts;
        });
    }

    /** The setup's files, dated so that a later write shows. */
    private List<File> datedSetupFiles()
    {
        final List<File> files = Arrays.asList(new File(sandbox.getFolder(), "config/autonomy").listFiles(
            file -> file.getName().equals("setup.json") || file.getName().startsWith("configuration-")));

        for (File file : files) assertTrue(file.setLastModified(1000000), "precondition: " + file + " would not be dated");

        return files;
    }

    /** Opens the editor on the main page and closes it, by its Save button or its close box. */
    private void visit(boolean autonomy, boolean save) throws Exception
    {
        final Watched editor = editPage(MAIN, autonomy);

        if (save) saveAndClose(editor);
        else cancel(editor);

        assertTrue(Components.waitFor(() -> ui.editorWindows().whyLayoutCannotBeEdited() == null, 15000),
            "Edit did not come back");
        Components.settle();
    }

    @DataProvider
    public Object[][] visits()
    {
        return new Object[][] {{false, false}, {false, true}, {true, false}, {true, true}};
    }

    /**
     * An editor opened and closed with nothing changed writes no file of the setup, and reads no page and builds no
     * railway again; but Save writes the setup, and in the track editor its page, which is read (OB-828).  A file that
     * another program changed or removed meanwhile is written as before.
     *
     * MUTATION: in `EditorWindows.foldWhatChanged`, leave out `sparing`; in `LayoutEditor.isAsOpened`, answer false.
     */
    @Test(dataProvider = "visits", timeOut = 200000)
    public void testAnEditorClosedUntouchedWritesAndReadsNothing(boolean autonomy, boolean save) throws Exception
    {
        aTrainStands(ui.getAutonomySession());
        Components.run(() -> ui.rebuildRunningLayoutFromSetup());

        // The first visit writes what the copied railway lacks
        visit(autonomy, save);

        final List<File> files = datedSetupFiles();
        final LayoutDiagram page = model.getLayout(MAIN);
        final AutonomySession session = ui.autonomySession();
        final Object railway = model.getAutoLayoutIfLoaded();
        final Set<String> trains = setupAndTrains();

        assertTrue(files.size() > 1 && railway != null, "precondition: " + files + ", railway " + railway);

        visit(autonomy, save);

        final List<String> faults = new ArrayList<>();

        for (File file : files) if (file.lastModified() != 1000000 != save) faults.add(file.getName() + ": written " + !save);
        if (autonomy || !save)
        {
            if (model.getLayout(MAIN) != page) faults.add("the pages were read again");
            if (ui.autonomySession() != session) faults.add("the setup was read again");
            if (model.getAutoLayoutIfLoaded() != railway) faults.add("the railway was built again");
        }

        assertEquals(faults, java.util.Collections.emptyList());
        assertFalse(model.getLayout(MAIN).getEdit(), "the page is still in edit mode");
        assertEquals(setupAndTrains(), trains, "the setup or a train changed");

        final Map<File, String> before = new LinkedHashMap<>();

        for (File file : files) before.put(file, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));

        Files.write(files.get(0).toPath(), new byte[] {'{', '}'});
        assertTrue(files.get(1).delete());

        visit(autonomy, save);

        for (File file : files)
        {
            assertEquals(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), before.get(file),
                file.getName() + ", which another program changed or removed, was not written");
        }
    }

    @DataProvider
    public Object[][] eitherEditor()
    {
        return new Object[][] {{false}, {true}};
    }

    /**
     * A pause from a train's card while an editor is open is on disk once the editor closes untouched (OB-828).
     *
     * MUTATION: in `EditorWindows.closedAsOpened`, leave out `foldWhatChanged`.
     */
    @Test(dataProvider = "eitherEditor", timeOut = 200000)
    public void testAPauseMeanwhileIsOnDiskOnceAnUntouchedEditorCloses(boolean autonomy) throws Exception
    {
        final Locomotive train = trainOn(aTrainStands(ui.getAutonomySession()));

        Components.run(() -> ui.rebuildRunningLayoutFromSetup());

        final Watched editor = editPage(MAIN, autonomy);

        pressPauseOnTheCard(train, true);
        assertTrue(Components.onTheEventThread(() -> (Boolean) EditorWindow.call(editor.window, "isAsOpened")),
            "precondition: the pause counts as the editor's edit");
        cancel(editor);

        assertTrue(pausedOnDisk().contains(train.getName()), "the pause is not on disk");
    }

    /**
     * An editor whose edit was saved on an exit then refused has nothing unsaved and is not untouched: closed, the pages
     * are read again and the railway built of them (OB-828).  One closed with a setup newer than the railway builds it.
     *
     * MUTATION: in `LayoutEditorUndo.snapshotLayout`, leave out `edited`; in
     * `EditorWindows.closedAsOpened`, leave out the rebuild.
     */
    @Test(timeOut = 200000)
    public void testASavedEditIsReadAgainAndAWaitingSetupIsBuilt() throws Exception
    {
        final AutonomySession session = ui.getAutonomySession();
        final String train = session.trains().getLocomotiveNameAt(aTrainStands(session));
        final LayoutDiagram page = model.getLayout(MAIN);
        final Watched editor = editPage(MAIN, false);

        turnASquare(editor);
        saveOnARefusedExit(model.getLocByName(train));
        assertFalse(Components.onTheEventThread(editor.window::canUndo), "precondition: the turn is still unsaved");
        cancel(editor);

        assertTrue(Components.waitFor(() -> model.getLayout(MAIN) != page, 15000), "the pages were not read again");
        assertTrue(Components.waitFor(() -> ui.editorWindows().whyLayoutCannotBeEdited() == null, 15000),
            "Edit did not come back");
        Components.settle();

        final Object railway = model.getAutoLayoutIfLoaded();

        assertNotNull(railway, "precondition: no railway runs");
        Components.run(() -> ui.setupNewerThanTheRailway(true));
        visit(true, false);

        assertNotSame(model.getAutoLayoutIfLoaded(), railway, "a setup newer than the railway was not built");
        assertFalse(ui.isSetupNewerThanTheRunningLayout(), "the setup is still waiting");
    }

    /**
     * Another page picked in the track editor and answered Save and Continue writes nothing on the way out: the setup was
     * saved by each edit, and the read of the pages folds the railway into it once (OB-663).  Setup and trains are as
     * saved.  Answered Discard, both halves are back: the track, its station and the train.
     *
     * MUTATION: in `leaveFor`, always call `undoAutonomyEdits`; or never, and Discard keeps the deleted station.
     */
    @Test(timeOut = 200000)
    public void testSaveOnTheWayToAnotherPageWritesTheSetupOnce() throws Exception
    {
        final List<String> faults = new ArrayList<>();
        final TileKey held = aTrainStands(ui.getAutonomySession());

        Components.run(() -> ui.rebuildRunningLayoutFromSetup());

        for (String way : new String[] {DISCARD + ", station", SAVE + ", moved",
            SAVE + ", deleted", SAVE + ", shifted", SAVE + ", station"})
        {
            final boolean discarded = way.contains("Discard");
            final Watched editor = editPage(MAIN, false);
            final Set<String> opened = setupAndTrains();

            final TileKey station = trainSquare();

            if (way.endsWith("station")) deleteTheSquare(editor, station);
            else changeTheSquares(editor, way.split(", ")[1]);

            final Set<String> before = discarded ? opened : setupAndTrains();
            final List<File> files = datedSetupFiles();
            final boolean[] written = {true};

            try (Answering answering = answering(way.split(", ")[0]))
            {
                // Read in the same turn of the event thread, before the pages are read again
                Components.run(() ->
                {
                    leaveForAnotherPage(editor);
                    written[0] = files.stream().anyMatch(file -> file.lastModified() != 1000000);
                });

                assertTrue(Components.waitFor(() -> editor.shows(anotherPage()), 15000), "the other page did not open: "
                    + answering.asked());
                assertEquals(answering.asked().size(), 1, way + ": asked " + answering.asked());
            }

            Components.settle();

            // Off the railway with its square
            if (way.equals(SAVE + ", station")) before.removeIf(part -> part.endsWith(" on " + station));

            if (written[0] != discarded) faults.add(way + ": the setup was " + (discarded ? "not put back" : "written again"));

            final Set<String> after = setupAndTrains();
            final Set<String> lost = new TreeSet<>(before);

            lost.removeAll(after);
            after.removeAll(before);

            if (!lost.isEmpty() || !after.isEmpty()) faults.add(way + ": lost " + lost + ", new " + after);

            cancel(editor);

            if (discarded) assertNotNull(model.getLayout(MAIN).getComponent(held.getX(), held.getY()),
                "Discard did not put the track back");
        }

        assertEquals(String.join("; ", faults), "", "on the way to another page");
    }

    @DataProvider(name = "waysOutOfMoreEditsThanUndoHolds")
    public static Object[][] waysOutOfMoreEditsThanUndoHolds()
    {
        return new Object[][] {{"exit", "Discard"}, {"exit", "Save"}, {"switch", "Discard"}, {"switch", "Save"},
            {"exit", "Save, then refused"}, {"Cancel", "Yes"}};
    }

    /**
     * More edits than the track editor can undo, all of it undone, leave the first edit: the deleted square of a station
     * with a train.  Every way out asks once, stays where told to, and leaves page and setup alike on disk: both with the
     * station, or after a Save both without, and then nothing more to ask (OB-652, OB-664).
     *
     * MUTATION: in `LayoutEditorUndo.snapshotLayout`, leave `stepLetGo` alone, and all fail; keep it in
     * `saveBeforeLeaving`, and "then refused" does; in `arriveAt`, and "switch" does.
     */
    @Test(timeOut = 200000, dataProvider = "waysOutOfMoreEditsThanUndoHolds")
    public void testAnEditPastUndoingIsStillAskedAbout(String way, String answer) throws Exception
    {
        final TileKey held = aTrainStands(ui.getAutonomySession());
        final Watched editor = editPage(MAIN, false);
        final String train = ui.getAutonomySession().trains().getLocomotiveNameAt(held);
        final String track = ".id=0x" + Integer.toHexString(held.getY() * 256 + held.getX()) + "\n";
        assertTrue(textOf(pageFile(MAIN)).contains(track), "precondition: no square " + track + " in the page file");
        deleteTheSquare(editor, held);
        for (int i = 0; i < LayoutEditor.MAX_UNDO_HISTORY; i++) turnASquare(editor);
        for (int i = 0; i < LayoutEditor.MAX_UNDO_HISTORY; i++) Components.run(editor.window::undo);

        assertFalse(Components.onTheEventThread(editor.window::canUndo), "precondition: there is more to undo");
        assertFalse(ui.getAutonomySession().getStore().isStation(held), "precondition: Undo brought the station back");

        // Stay first: the question is the only thing that comes of it
        try (Answering answering = way.equals("Cancel")
            ? answering(I18n.t("layout.ui.confirmExitWithoutSaving"), "ui.no") : answering(CANCEL))
        {
            if (way.equals("exit")) assertEquals(closingTrainControl(),
                Collections.emptyList(), "TrainControl closed: " + answering.asked());
            else if (way.equals("switch")) leaveForAnotherPage(editor);
            else Components.press(Components.withText(editor.window, I18n.t("ui.cancel")));

            answering.awaitAsked(1, 10000);
            Components.settle();
            assertEquals(answering.asked().size(), 1, "asked on the way out: " + answering.asked());
        }

        editor.wasNeverClosed();
        assertTrue(editor.shows(MAIN), "the editor left the page: " + titles());
        assertNull(Components.onTheEventThread(() -> editor.window.getMarklinLayout().getComponent(held.getX(), held.getY())),
            "staying brought the deleted square back");

        if (!way.equals("Cancel")) try (Answering answering = answering("layout.ui.switch" + answer.split(",")[0]))
        {
            if (answer.endsWith("refused")) assertTrue(maySettle(editor), "Save did not let the exit go on");
            else if (way.equals("exit")) assertEquals(closingTrainControl(),
                Collections.singletonList(0), "TrainControl did not close: " + answering.asked());
            else if (way.equals("switch"))
            {
                goToAnotherPage(editor);
            }
        }

        // Closing asks only on the way that has not settled the edit
        if (editor.window.isDisplayable()) assertEquals(cancel(editor),
            way.equals("Cancel") ? 1 : 0, "questions as the editor closed");

        final boolean saved = answer.startsWith("Save");
        final AutonomySession disk = theRailwayOnDisk();

        assertEquals(textOf(pageFile(MAIN)).contains(track), !saved, "the square is in the page file");
        assertEquals(disk.getStore().isStation(held), !saved, "the station is in the setup on disk");
        assertEquals(disk.trains().getLocomotiveNameAt(held), saved ? null : train, "the train there on disk");
    }

    private static String textOf(File file) throws Exception
    {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
            .replace("\r", "");
    }

    /**
     * The last row and column deleted, the page made smaller, and both undone: nothing is asked on any way out, and the
     * page file and the whole setup are as they were on disk, with the caption that stood in that column (OB-670).
     *
     * MUTATION: leave `resize` out of `LayoutEditorUndo.show`.
     */
    @Test(timeOut = 200000)
    public void testASmallerPageUndoneLeavesNothingBehind() throws Exception
    {
        final AutonomySession session = ui.getAutonomySession();
        final TileKey held = aTrainStands(session);
        final int right = model.getLayout(MAIN).getSx() - 1;
        int blank = 0;

        while (model.getLayout(MAIN).getComponent(right, blank) != null) blank++;

        final TileKey caption = new TileKey(MAIN, right, blank);
        Components.run(() -> { session.getStore().setCaption(caption, held); session.saveQuietly(); });

        final String page = textOf(pageFile(MAIN));
        Set<String> setup = null;

        // The first round edits nothing: the setup is then as any visit leaves it
        for (String way : new String[] {"untouched switch", "switch", "Cancel", "exit"})
        {
            final Watched editor = editPage(MAIN, false);

            if (setup != null) Components.run(() ->
            {
                editor.window.selectRow(editor.window.getMarklinLayout().getSy() - 1);
                editor.window.selectColumn(right);
                editor.window.deleteSelection();
                editor.window.shrinkEdges();
            });
            Components.settle();
            if (setup != null) assertEquals(editor.window.getMarklinLayout().getSx(), right, "precondition: the page is no smaller");

            while (Components.onTheEventThread(editor.window::canUndo)) Components.run(editor.window::undo);

            try (Answering answering = onlyListening())
            {
                if (way.endsWith("switch"))
                {
                    goToAnotherPage(editor);
                }

                if (way.equals("exit")) assertEquals(closingTrainControl(),
                    Collections.singletonList(0), "TrainControl did not close: " + answering.asked());
                else cancel(editor);

                assertEquals(answering.asked(), Collections.emptyList(), "asked with everything undone: " + way);
            }

            final AutonomySession disk = theRailwayOnDisk();

            assertEquals(textOf(pageFile(MAIN)), page, "the page file after " + way);
            assertEquals(disk.getStore().getCaptions().get(caption), held, "the caption on disk after " + way);
            if (setup != null) assertEquals(setupAndTrains(), setup, "the setup after " + way);
            setup = setupAndTrains();
        }
    }

    /**
     * A cut station a drag has built over keeps its setup for the paste while another page is shown, which gets it too, and
     * gives it back undone.  Discarded, or with the setup opened between, where its name and train can go to another
     * station, or its page renamed, it is pasted bare: no name and no train is ever in two places, and the setup names no
     * square off the page, even where it is newer than the railway, and none of the page's old name (OB-665).
     *
     * MUTATION: in `LayoutEditorSelection.emptyCutOrigins`, take no square off the page, in `pasteSelection`, clear the
     * group's `cut` at every paste, or leave `waiting` out of `LayoutEditorUndo.snapshots` (fails the first row); in `LayoutEditor.leaveFor`, keep what is waiting (the others but
     * the newer setup's; for the rename, where `pageAction` is set); in `RunningLayoutSync.recordTheTrainsNotPutBack`,
     * record a train off the page too (the newer setup's).
     */
    @Test(dataProvider = "waysToLeaveACutStation", timeOut = 200000)
    public void testACutStationBuiltOverWaitsForItsOwnPage(String answer, String way, boolean carried) throws Exception
    {
        final AutonomySession session = ui.getAutonomySession();
        final AutonomyCompanionStore store = session.getStore();
        final TileKey held = aTrainStands(session);
        final String name = store.getPointName(held), train = session.trains().getLocomotiveNameAt(held);
        final TileKey other = store.getNamedTiles().stream().filter(tile -> !tile.equals(held)).findFirst().get();
        final LayoutDiagramComponent over = model.getLayout(MAIN).getAll().stream().filter(piece -> store.getPointName(
            new TileKey(MAIN, piece.getX(), piece.getY())) == null).findFirst().get();
        final int[] blank = blankOn(MAIN), away = blankOn(anotherPage());
        final String page = way.equals("rename") ? "Another name" : MAIN;

        Components.run(() -> store.setBlockingPoints(other, Arrays.asList(held,
            new TileKey(MAIN, over.getX(), over.getY()))));

        final Watched editor = editPage(MAIN, false);

        try (Answering answering = Answering.start(message -> message.startsWith(theQuestion())
            || message.equals(I18n.t("layout.ui.confirmPageActionWithUnsavedWork")) ? Answering.press(I18n.t(answer))
            : Answering.type(page)))
        {
            Components.run(() ->
            {
                if (way.equals("newer")) ui.setupNewerThanTheRailway(true);
                editor.window.clearSelection();
                editor.window.getSelection().add(held.getX(), held.getY());
                editor.window.cutSelection();
                editor.window.getSelection().add(over.getX(), over.getY());
                editor.window.moveSelection(held.getX() - over.getX(), held.getY() - over.getY());
            });
            assertNull(store.getPointName(held), "precondition: the station was not built over");

            // A new name for the train reaches what is waiting too
            Components.run(() -> model.renameLoc(train, "Renamed"));

            if (way.equals("rename"))
            {
                SwingUtilities.invokeLater(() -> ui.renamePageFromTheEditor(editor.window));
                assertTrue(Components.waitFor(() -> editor.shows(page), 15000), "not renamed: " + answering.asked());
            }
            else if (way.equals("setup"))
            {
                EditorWindow.switchTo(editor.window, MAIN, true);
                assertTrue(Components.waitFor(editor.window::isAutonomyMode, 15000), "the setup did not open");
                Components.run(() ->
                {
                    ui.getAutonomySession().getStore().setPointName(other, name);
                    ui.getAutonomySession().saveQuietly();
                });
            }
            else
            {
                goToAnotherPage(editor);

                Components.settle();
                assertFalse(theSetupSays("\\n:-"), "a square off the page in the setup");
                Components.run(() -> editor.window.pasteSelection(away[0], away[1]));
                assertEquals(ui.getAutonomySession().getStore().getPointName(new TileKey(anotherPage(), away[0], away[1])),
                    carried ? name : null, "the name on another page");
                if (carried) Components.run(editor.window::undo);
            }

            if (page.equals(MAIN)) EditorWindow.switchTo(editor.window, MAIN, false);
            assertTrue(Components.waitFor(() -> editor.shows(page) && !editor.window.isAutonomyMode(), 15000), "no way back");
            Components.run(() -> editor.window.pasteSelection(blank[0], blank[1]));
        }

        final TileKey pasted = new TileKey(page, blank[0], blank[1]);
        final AutonomyCompanionStore now = ui.getAutonomySession().getStore();

        assertNotNull(model.getLayout(page).getComponent(blank[0], blank[1]), "precondition: nothing was pasted");
        assertEquals(now.getPointName(pasted), carried ? name : null, "the name pasted");
        assertEquals(ui.getAutonomySession().trains().getLocomotiveNameAt(pasted), carried ? "Renamed" : null, "the train pasted");
        assertEquals(now.getNamedTiles().stream().filter(tile -> name.equals(now.getPointName(tile))).count(), page.equals(MAIN) ? 1L : 0L,
            "named " + name);
        assertEquals(theSetupSays(MAIN + ":"), page.equals(MAIN), "squares of " + MAIN + " in the setup");
        cancel(editor);
    }

    /** Whether these words are anywhere in the setup in memory, as it would be written. */
    private boolean theSetupSays(String words)
    {
        return Components.onTheEventThread(() -> ui.getAutonomySession().edits().snapshotSetup().toString().contains(words));
    }

    @DataProvider(name = "waysToLeaveACutStation")
    public static Object[][] waysToLeaveACutStation()
    {
        return new Object[][] {{SAVE, "page", true}, {DISCARD, "page", false},
            {SAVE, "setup", false}, {SAVE, "rename", false},
            {SAVE, "newer", true}};
    }

    /** A square of a page with nothing on it. */
    private int[] blankOn(String page)
    {
        for (int y = 0; y < model.getLayout(page).getSy(); y++) for (int x = 0; x < model.getLayout(page).getSx(); x++)
        {
            if (model.getLayout(page).getComponent(x, y) == null) return new int[] {x, y};
        }

        throw new AssertionError("no blank square on " + page);
    }

    /**
     * As many edits as Undo holds can all be undone after a Redo too: the first edit's station is back, and closing the
     * editor asks nothing (OB-664).
     *
     * MUTATION: in `LayoutEditorUndo.step`, let the oldest step go at `MAX_UNDO_HISTORY`, or set `stepLetGo`.
     */
    @Test(timeOut = 200000)
    public void testARedoLosesNoStepToUndo() throws Exception
    {
        final TileKey held = aTrainStands(ui.getAutonomySession());
        final Watched editor = editPage(MAIN, false);

        deleteTheSquare(editor, held);
        for (int i = 1; i < LayoutEditor.MAX_UNDO_HISTORY; i++) turnASquare(editor);

        Components.run(editor.window::undo);
        Components.run(editor.window::redo);
        for (int i = 0; i < LayoutEditor.MAX_UNDO_HISTORY; i++) Components.run(editor.window::undo);

        assertFalse(Components.onTheEventThread(editor.window::canUndo), "there is more to undo");
        assertNotNull(Components.onTheEventThread(() -> editor.window.getMarklinLayout().getComponent(held.getX(), held.getY())),
            "Undo did not reach the first edit");
        assertTrue(ui.getAutonomySession().getStore().isStation(held), "the track is back without its station");
        assertEquals(cancel(editor), 0, "asked with everything undone");
    }

    /**
     * A turn the railway owes a train, written while the autonomy editor holds an edit, leaves the edit marked unsaved, and
     * a saved setup marked saved (OB-660).
     *
     * MUTATION: in `DiagramTrainKeys.writeTheTurns`, save with `saveWithoutReconciling()`.
     */
    @Test(timeOut = 120000)
    public void testATurnOwedLeavesTheEditorsEditMarkedUnsaved() throws Exception
    {
        final TileKey held = aTrainStands(ui.getAutonomySession());
        final String train = trainOn(held).getName();
        final Watched editor = editPage(MAIN, true);
        final AutonomySession session = ui.getAutonomySession();

        for (boolean unsaved : new boolean[] {false, true})
        {
            if (unsaved) editThePriority(held, 77);

            Components.run(() ->
            {
                final Layout railway = model.getAutoLayout();
                final Point at = railway.getLocomotiveLocation(model.getLocByName(train));

                at.setArrivedFrom(session.trains().facingChoices(held).get(0).name());
                railway.journeys().restoreReversalsOnArrival(Collections.singletonMap(train, at.getName()));
                ui.diagramLocGestures().reconcileFacingWhenIdle();
                assertEquals(railway.journeys().takeReversalsOnArrival(), Collections.emptyMap(), "precondition: the turn"
                    + " was not written");
            });

            assertEquals(session.isDirty(), unsaved, "the unsaved mark after a turn owed");
        }

        cancel(editor);
    }

    /** The timetable's entries by delay and by the squares they start and end on, which a move of the track changes. */
    private static List<String> entriesOf(Layout railway)
    {
        final List<String> entries = new ArrayList<>();

        for (TimetablePath entry : railway.getTimetable())
        {
            entries.add(entry.getSecondsToNext() + (entry.isRunnable() ? " " + entry.getStart().getSquare() + " to "
                + entry.getEnd().getSquare() : " cannot run: " + entry.getStartName() + " to " + entry.getEndName()));
        }

        return entries;
    }

    /** Clear Timetable, or Delete Entry or Change Delay on the second row, answered. */
    private void changeTheTimetable(String door) throws Exception
    {
        final JTable table = MainWindow.part(ui, "timetable");

        try (Answering answering = Answering.start(message -> door.equals("delay") ? Answering.type("9")
            : Answering.press(I18n.t("ui.yes"))))
        {
            SwingUtilities.invokeLater(() ->
            {
                final Rectangle row = table.getCellRect(1, 1, true);
                final MouseEvent onIt = new MouseEvent(table,
                    MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, row.x + 1, (int) row.getCenterY(), 1,
                    true, MouseEvent.BUTTON3);

                if (door.equals("clear")) ui.timetableTab().clearTimetable();
                else if (door.equals("delete")) ui.timetableTab().deleteTimetableEntry(onIt);
                else ui.timetableTab().updateTimetableDelay(onIt);
            });

            assertTrue(answering.awaitAsked(1, 10000), "precondition: " + door + " asked nothing");
            assertTrue(Components.waitFor(() -> door.equals("delay")
                ? model.getAutoLayout().getTimetable().get(1).getSecondsToNext() == 9000
                : model.getAutoLayout().getTimetable().size() == (door.equals("clear") ? 0 : 2), 10000),
                "precondition: " + door + " changed nothing");
        }

        Components.settle();
    }

    /**
     * Clear Timetable, Delete Entry and Change Delay on the main window outlive each way out of a track editor that deleted
     * a square or shifted the rows, on the railway and on disk, each entry left between the squares it ran between (OB-659).
     *
     * MUTATION: in `RailwayFold.captureTheRailwaysSettings`, leave the timetable out under `squaresMoved`.
     */
    @Test(timeOut = 280000)
    public void testATimetableChangeOutlivesATrackEditorThatChangedSquares() throws Exception
    {
        final List<String> faults = new ArrayList<>();

        for (String way : new String[] {"Cancel, deleted", "Cancel, shifted", "Save, deleted", "Save, shifted",
            DISCARD + ", deleted", SAVE + ", shifted"})
        {
            for (String door : new String[] {"clear", "delete", "delay"})
            {
                final Layout railway = model.getAutoLayout();
                final List<TimetablePath> entries = new ArrayList<>();

                for (Edge edge : railway.getEdges())
                {
                    // Below the row shifted in, so its track stays whole
                    if (entries.size() == 3 || !belowTheShift(edge.getStart()) || !belowTheShift(edge.getEnd())) continue;

                    entries.add(new TimetablePath(model.getLocByName(model.getLocList().get(0)),
                        Collections.singletonList(edge), 0));
                    entries.get(entries.size() - 1).setSecondsToNext(1000 * entries.size());
                }

                assertEquals(entries.size(), 3, "precondition: too few edges for a timetable");
                railway.setTimetable(entries);
                ui.timetableTab().repaintTimetable();
                assertTrue(Components.waitFor(() -> MainWindow.<JTable>part(ui, "timetable").getRowCount() == 3,
                    10000), "precondition: the tab does not show the timetable");

                final Watched editor = editPage(MAIN, false);
                final boolean first = !way.equals("Cancel, shifted");

                if (first) changeTheSquares(editor, way.split(", ")[1]);
                changeTheTimetable(door);

                // The rows a Cancel shifts back are shifted after this
                final List<String> wanted = entriesOf(railway);

                if (!first) changeTheSquares(editor, way.split(", ")[1]);

                leaveTheTrackEditor(editor, way.split(", ")[0]);
                Components.settle();

                final JSONArray stored = theConfigurationOnDisk().getJSONObject("globals")
                    .getJSONArray("timetable");

                if (!entriesOf(model.getAutoLayout()).equals(wanted)) faults.add(way + ", " + door + ": the railway has "
                    + entriesOf(model.getAutoLayout()) + ", not " + wanted);
                if (!stored.similar(new JSONObject(model.getAutoLayout().toJSON()).getJSONArray("timetable"))
                    || stored.length() != wanted.size()) faults.add(way + ", " + door + ": on disk " + stored);
            }
        }

        assertEquals(String.join("; ", faults), "", "the timetable changed with squares changed in the track editor");
    }

    private static boolean belowTheShift(Point point)
    {
        final TileKey square = point.getSquare() == null ? null
            : AutonomyCompanionStore.parseTileKey(point.getSquare());

        return square != null && MAIN.equals(square.getPage()) && square.getY() > 2;
    }

    /**
     * A pause and a going from a train's card, and every setting moved on the Auto tab, with the track editor open outlive
     * each way out of it after a square was deleted, moved or shifted: on the train, the railway and disk (OB-657).
     *
     * MUTATION: in `RailwayFold.capture`, leave out `captureTheRailwaysSettings` for `squaresMoved`.
     */
    @Test(timeOut = 280000)
    public void testACardsPauseOutlivesATrackEditorThatChangedSquares() throws Exception
    {
        final TileKey held = aTrainStands(ui.getAutonomySession());
        final Locomotive train = trainOn(held);
        final List<String> faults = new ArrayList<>();
        boolean paused = false;

        Components.run(() -> ui.rebuildRunningLayoutFromSetup());

        for (String way : new String[] {"Cancel, deleted", "Cancel, moved", "Cancel, shifted", DISCARD + ", moved",
            SAVE + ", deleted", SAVE + ", shifted", "Save, moved", "Save, deleted", "exit, deleted"})
        {
            final String leave = way.split(", ")[0];

            // After a fault, so that each way is judged alone
            if (train.isAutonomyPaused() != paused) pressIsActiveInSettings(train, true);

            final Watched editor = editPage(MAIN, false);

            changeTheSquares(editor, way.split(", ")[1]);

            paused = !paused;
            pressPauseOnTheCard(train, paused);
            changeTheAutoTabsSettings();

            final JSONObject settings = settingsOfTheRailway();

            leaveTheTrackEditor(editor, leave);

            final Set<String> onDisk = pausedOnDisk();

            if (onDisk.contains(train.getName()) != paused) faults.add(way + ": paused " + paused + " is not on disk");
            if (train.isAutonomyPaused() != paused) faults.add(way + ": paused " + paused + " is lost on the train");

            final JSONObject stored = theConfigurationOnDisk().getJSONObject("globals");
            final JSONObject now = leave.equals("exit") ? settings : settingsOfTheRailway();

            for (String key : settings.keySet())
            {
                String was = settings.get(key).toString();

                if (!was.equals(String.valueOf(stored.opt(key)))) faults.add(way + ": " + key + " is lost on disk");
                if (!was.equals(String.valueOf(now.opt(key)))) faults.add(way + ": " + key + " is lost on the railway");
            }
        }

        assertEquals(String.join("; ", faults), "", "a pause and the settings with squares changed in the track editor");
    }

    /** The layout Shift then Cancel was found on, with trains, homes, guards and a timetable, for the claim that needs them. */
    @Override
    protected File fixtureFor(Method test)
    {
        return Arrays.asList("testATrackEditThrownAwayChangesNothing", "testUnknownElementsFollowUndoAndRedo",
            "testAStationTurnedWithItsTrainAndBackIsAsItWas", "testACutPastedOnAnotherPageBringsItsSettings",
            "testACutStationBuiltOnIsToldOnce", "testACutStationCoveredByADragIsToldOnceLetGoOf",
            "testCancelAfterAShiftSavedOnARefusedExitKeepsThatShift")
                .contains(test.getName()) ? Scenario.folderFor("live-snapshot")
            : super.fixtureFor(test);
    }

    /** Every value of a JSON object by its path, so a claim names what differs. */
    private static void valuesOf(String at, Object value, Map<String, String> into)
    {
        if (!(value instanceof JSONObject)) into.put(at, String.valueOf(value));
        else for (String key : ((JSONObject) value).keySet())
            valuesOf(at + "/" + key, ((JSONObject) value).get(key), into);
    }

    /** The layout's files, the setup, the running railway and each train's place, facing, side and road. */
    private Map<String, String> everything() throws Exception
    {
        final Map<String, String> all = new TreeMap<>();

        for (String folder : new String[] {"config", "config/gleisbilder", "config/autonomy"})
        {
            for (File file : new File(sandbox.getFolder(), folder).listFiles())
            {
                if (!file.isFile() || file.equals(preEditNote()) || file.getName().endsWith(".bak")) continue;
                if (file.getName().endsWith(".json")) valuesOf(file.getName(), new JSONObject(textOf(file)), all);
                else all.put(file.getName(), textOf(file));
            }
        }

        return Components.onTheEventThread(() ->
        {
            valuesOf("setup", ui.getAutonomySession().edits().snapshotSetup(), all);
            valuesOf("railway", new JSONObject(model.getAutoLayout().toJSON()), all);
            ui.whereTheTrainsAre().forEach((train, at) -> all.put(train, Arrays.toString(at)));
            return all;
        });
    }

    /** Each value of `everything` that differs, was and is. */
    private static List<String> whatChanged(Map<String, String> before, Map<String, String> after)
    {
        final List<String> changed = new ArrayList<>();

        for (String part : before.keySet())
        {
            if (!before.get(part).equals(after.get(part))) changed.add(part + ": " + before.get(part) + " is now " + after.get(part));
        }
        for (String part : after.keySet()) if (!before.containsKey(part)) changed.add(part + " is new: " + after.get(part));

        return changed;
    }

    /** Every edit of the track editor that moves, turns or takes away track, by name. */
    private static Map<String, Consumer<LayoutEditor>> trackEdits()
    {
        final Map<String, Consumer<LayoutEditor>> edits = new LinkedHashMap<>();

        for (int[] at : new int[][] {{0, 11}, {0, 3}, {13, 9}})
        {
            final Consumer<LayoutEditor> there = editor -> EditorWindow.setLastHovered(editor, at[0], at[1]);
            final String where = " at " + at[0] + "," + at[1];

            edits.put("shift left" + where, there.andThen(LayoutEditor::shiftLeft));
            edits.put("shift right" + where, there.andThen(LayoutEditor::shiftRight));
            edits.put("shift up" + where, there.andThen(LayoutEditor::shiftUp));
            edits.put("shift down" + where, there.andThen(LayoutEditor::shiftDown));
        }

        final Consumer<LayoutEditor> group = editor ->
        {
            for (int x = 11; x < 16; x++) for (int y = 7; y < 11; y++) editor.getSelection().add(x, y);
        };

        edits.put("larger", LayoutEditor::growEdges);
        edits.put("smaller", editor ->
        {
            editor.selectRow(editor.getMarklinLayout().getSy() - 1);
            editor.selectColumn(editor.getMarklinLayout().getSx() - 1);
            editor.deleteSelection();
            editor.shrinkEdges();
        });
        edits.put("row deleted", editor -> { editor.selectRow(9); editor.deleteSelection(); });
        edits.put("column deleted", editor -> { editor.selectColumn(13); editor.deleteSelection(); });
        edits.put("group cut", group.andThen(LayoutEditor::cutSelection));
        edits.put("group cut and pasted", group.andThen(LayoutEditor::cutSelection).andThen(e -> e.pasteSelection(2, 1)));
        edits.put("group dragged", group.andThen(editor -> editor.moveSelection(1, 2)));
        edits.put("station deleted", editor -> editor.delete(labelAt(editor, 13, 9)));
        edits.put("station turned", editor -> editor.rotate(labelAt(editor, 13, 9)));
        edits.put("turnout turned", editor -> editor.rotate(aTurnoutOn(editor)));
        edits.put("turnout swapped", editor ->
        {
            final LayoutLabel turnout = aTurnoutOn(editor);

            editor.initCopy(null, labelAt(editor, 13, 9).getComponent(), false);
            editor.executeTool(turnout);
        });

        return edits;
    }

    private static LayoutLabel labelAt(LayoutEditor editor, int x, int y)
    {
        return Components.find(editor, LayoutLabel.class, each -> each.getComponent() != null
            && each.getComponent().getX() == x && each.getComponent().getY() == y);
    }

    private static LayoutLabel aTurnoutOn(LayoutEditor editor)
    {
        final LayoutDiagramComponent turnout = editor.getMarklinLayout().getAll().stream()
            .filter(LayoutDiagramComponent::isSwitch).findFirst().get();

        return labelAt(editor, turnout.getX(), turnout.getY());
    }

    /** Throws the track editor's work away by this way out. */
    private void throwAwayBy(String way, Watched editor) throws Exception
    {
        try (Answering answering = Answering.start(message -> message.contains(I18n.t("layout.ui.confirmExitWithoutSaving"))
            ? Answering.press(I18n.t("ui.yes")) : message.contains(theQuestion())
            || message.contains(I18n.t("layout.ui.confirmPageActionWithUnsavedWork")) ? Answering.press(I18n.t(DISCARD)) : null))
        {
            if (way.equals("exit")) assertEquals(closingTrainControl(),
                Collections.singletonList(0), "TrainControl did not close: " + answering.asked());
            else SwingUtilities.invokeLater(() ->
            {
                if (way.equals("Cancel")) Components.withText(editor.window, I18n.t("ui.cancel")).doClick();
                else if (way.equals("X")) editor.window.dispatchEvent(new WindowEvent(editor.window,
                    WindowEvent.WINDOW_CLOSING));
                else if (way.equals("page action")) editor.window.stepOutFor(() -> editor.window.arriveOn(null));
                else EditorWindow.switchTo(editor.window, way.equals("page") ? anotherPage() : MAIN, way.equals("setup"));
            });

            assertTrue(Components.waitFor(() -> way.equals("page") ? editor.shows(anotherPage())
                : way.equals("setup") ? editor.window.isAutonomyMode()
                : way.equals("page action") ? !Components.onTheEventThread(editor.window::canUndo)
                : !editor.window.isDisplayable() && (way.equals("exit")
                    || ui.editorWindows().whyLayoutCannotBeEdited() == null), 15000), "not left by " + way
                + ": " + answering.asked());
            Components.settle();
        }
    }

    @DataProvider(name = "waysToThrowATrackEditAway")
    public static Object[][] waysToThrowATrackEditAway()
    {
        return new Object[][] {{"Cancel", ""}, {"X", "shift left"}, {"page", "shift left"},
            {"page action", "shift left"}, {"setup", "shift left"}, {"exit", "shift left at 0,11"}, {"exit", "shift right at 0,3"}};
    }

    /**
     * A track edit thrown away changes nothing, whatever it moved and whichever way out threw it away: the pages, the
     * setup's files, the railway and its timetable, and each train's place, facing, side and road (OB-678).  Every edit
     * by Cancel, the shifts by the other ways, which share its undo.
     *
     * MUTATION: in `EditorUndoPoint.undoAutonomyEdits`, leave the page as edited (no `putOn`).
     */
    @Test(timeOut = 280000, dataProvider = "waysToThrowATrackEditAway")
    public void testATrackEditThrownAwayChangesNothing(String way, String only) throws Exception
    {
        final List<String> faults = new ArrayList<>();
        Map<String, String> before = null;

        assertNotNull(ui.whereTheTrainsAre().get(TRAIN), "precondition: no train on the railway");

        final Map<String, Consumer<LayoutEditor>> edits = new LinkedHashMap<>();

        // The first round edits nothing: the setup is then as any visit leaves it
        edits.put("nothing", editor -> { });
        edits.putAll(trackEdits());
        edits.keySet().removeIf(edit -> !edit.equals("nothing") && !edit.startsWith(only));

        for (Map.Entry<String, Consumer<LayoutEditor>> edit : edits.entrySet())
        {
            final Watched editor = editPage(MAIN, false);

            Components.run(() -> edit.getValue().accept(editor.window));
            assertEquals(Components.onTheEventThread(editor.window::canUndo).booleanValue(), before != null,
                "precondition: " + edit.getKey() + " made an edit");

            // The window goes with an exit
            throwAwayBy(before == null && way.equals("exit") ? "Cancel" : way, editor);

            final Map<String, String> after = everything();

            if (before != null)
            {
                final List<String> changed = whatChanged(before, after);

                if (!changed.isEmpty()) faults.add(edit.getKey() + " changed " + changed.size() + ": " + changed.subList(0,
                    Math.min(4, changed.size())));
            }

            before = after;
            if (editor.window.isDisplayable()) cancel(editor);
        }

        assertEquals(String.join("\n", faults), "", "after an edit thrown away by " + way);
    }

    /** The squares cut below: with BottomInner, its train and one of two links, without which no railway is built; or not. */
    private static final int[] WITH_A_LINK = {11, 5, 5, 5}, STILL_LOADS = {12, 8, 5, 4};

    private int cutX, cutY, cutWide, cutHigh;

    /** The pages of the steps. */
    private static final Map<String, String> PAGES = new LinkedHashMap<>();

    static
    {
        PAGES.put("A", MAIN);
        PAGES.put("B", "2 - Bottom");
        PAGES.put("C", "4 - Combined");
    }

    /**
     * Track cut on one page and pasted on another brings all its settings, as on one page: names, stations, lengths,
     * directions, labels, closed sides, links, trains, homes and what other squares say of it, and on a page left out of
     * autonomy (C) too.  The setup is compared whole, with the squares cut written where they were pasted; until then they
     * are kept at the squares emptied whoever saves, and once the cut is let go of a save tells what it forgets, once.
     * One Undo and one Redo take both pages' settings; Cancel and Discard put them back, and what was cut on a page saved
     * is then still held.  A copy, and a second paste, bring none (FR-352).
     *
     * Each row: the squares cut, and whether autonomy is unloaded; what is done; where the settings are after it (page and
     * place, or home); where the pieces are.  go and throw show another page by Save and by Discard, setup its setup by
     * Save, add a new page; paste 0 is over a station on B, and in place on A.
     *
     * MUTATION: in `LayoutEditorSelection.emptyCutOrigins`, skip squares of another page (the rows that paste a cut on B or
     * C); in `LayoutEditorUndo.restoreSetup`, leave out the other pages (those that undo); in `LayoutEditor.leaveFor`, leave
     * out `holdAsBeforeTheEdits` (throw C); in `AutonomySession.squaresThere`, leave out the cut's (the rows that load); in
     * `RailwayFold.capture`, ask the graph's squares instead (those pasted in place); in `AutonomyCompanionStore.reconcile`,
     * leave the configurations' points (unloaded, nothing pasted; OB-764).
     */
    @Test(dataProvider = "acrossPages", timeOut = 200000)
    public void testACutPastedOnAnotherPageBringsItsSettings(String cut, String steps, String settings, String pieces) throws Exception
    {
        final int[] box = cut.startsWith("loads") ? STILL_LOADS : WITH_A_LINK;

        cutX = box[0];
        cutY = box[1];
        cutWide = box[2];
        cutHigh = box[3];
        if (cut.endsWith("unloaded")) Components.run(() -> ui.autonomyLifecycle().unloadAutonomy());

        final Map<String, int[]> places = new LinkedHashMap<>();

        // Room for the cut, twice, right of all track
        for (Map.Entry<String, String> page : PAGES.entrySet()) Components.onTheEventThread(() ->
        {
            final LayoutDiagram track = model.getLayout(page.getValue());

            track.resize(44, 20);
            track.addComponent(LayoutDiagramComponent.componentType.STRAIGHT, 42, 18, 0, 0, 0, 0,
                Accessory.accessoryDecoderType.MM2, "");
            track.saveChanges(null, false);
            places.put(page.getKey() + "1", new int[] {33, 2});
            return places.put(page.getKey() + "2", new int[] {33, 9});
        });
        // LowerFrontPre lies in it
        places.put("B0", new int[] {7, 10});
        places.put("A0", new int[] {cutX, cutY});
        places.put("home", places.get("A0"));

        // The first visit edits nothing: the setup is then as any visit leaves it
        cancel(editPage(MAIN, false));
        Components.settle();

        final String setup = theSetup();
        final Set<String> before = allPieces();
        final Watched editor = editPage(MAIN, false);

        for (String step : steps.split(", ")) doStep(editor, step, places);
        Components.settle();

        final String gone = PAGES.values().stream().filter(page -> model.getLayout(page) == null).findFirst().orElse(null);

        if (gone != null)
        {
            final String squares = ".*(" + gone + "|\\b" + (gone.equals(MAIN) ? 5 : 1) + ")[: ]\\d+,\\d+.*|setup/shared/(pages/|version).*";
            final List<String> changed = whatChanged(valuesOf(setupMovedTo(setup, settings.equals("gone") ? "home" : settings,
                places)), valuesOf(theSetup()));

            assertTrue(changed.removeIf(each -> each.matches(squares) && !each.contains("/timetable")), "precondition: nothing of " + gone + " was forgotten");
            assertEquals(String.join("\n", changed), "", "the setup after " + steps);
            assertFalse(theSetup().contains(gone + ":") || theSetupSays("\\n:"), "a square of no page in the setup: " + theSetup());
        }
        else if (!settings.equals("B0")) assertEquals(String.join("\n", whatChanged(valuesOf(setupMovedTo(setup, settings, places)),
            valuesOf(theSetup()))), "", "the setup after " + steps);
        else
        {
            final String said = theSetup();

            assertTrue(said.contains("\"1:9,14\":\"BottomInner\""), "the station did not land");
            assertFalse(said.contains("LowerFrontPre"), "the station built over is still named");
        }

        assertEquals(valuesOf(theSetupOnDisk().edits().snapshotSetup().toString()), valuesOf(theSetup()), "on disk");

        final Set<String> after = new TreeSet<>(before);
        final List<String> group = new ArrayList<>();

        for (String piece : before) if (inTheCut(piece, MAIN, places.get("home"))) group.add(piece);
        assertTrue(group.size() > 5, "precondition: little was cut: " + group);
        after.removeAll(group);
        for (String at : pieces.isEmpty() ? new String[0] : pieces.split(" "))
        {
            final String page = at.equals("home") ? MAIN : PAGES.get(at.substring(0, 1));

            after.removeIf(piece -> inTheCut(piece, page, places.get(at)));
            for (String piece : group) after.add(moved(piece, page, places.get(at)));
        }
        // The arrows of the pages left count them anew
        if (gone != null) after.removeIf(piece -> piece.startsWith(gone));
        assertEquals(gone == null ? allPieces() : withoutAims(allPieces()), gone == null ? after : withoutAims(after),
            "the pieces after " + steps);

        // The program ends with the cut held: the next start's save tells it
        if (pieces.isEmpty() && box == WITH_A_LINK)
        {
            final AutonomySession next = new AutonomySession(sandbox.getFolder());

            next.open(model.getLayoutList().stream().map(model::getLayout).collect(Collectors.toList()));
            assertTrue(next.save().getDroppedTileProperties().contains(MAIN + ":13,9"), "not told at the next start");
            return;
        }

        // The Save loses nothing; forgotten, and told once, is only what no paste took along
        final Map<String, String> landed = valuesOf(theSetup());

        try (Answering answering = onlyListening())
        {
            if (editor.window.isDisplayable()) saveAndClose(editor);
            Components.settle();

            final List<String> told = answering.asked();

            told.add(Components.onTheEventThread(() -> ui.getAutonomySession().save().getDroppedTileProperties().toString()));
            told.removeIf(each -> !each.contains(MAIN + ":13,9"));
            assertEquals(told.size(), pieces.isEmpty() ? 1 : 0, "told after " + steps + ": " + told);
            if (!pieces.isEmpty()) assertEquals(String.join("\n", whatChanged(landed, valuesOf(theSetup()))), "", "saved after " + steps);
            else assertFalse(theSetupSays("\"" + MAIN + ":13,9\""), "kept of a square with no piece: " + theSetup());
        }
    }

    @DataProvider(name = "acrossPages")
    public static Object[][] acrossPages()
    {
        return Stream.of(new String[]
        {
            "link: cut, go B: home: ",
            "loads: cut, go B: home: ",
            "loads, unloaded: cut, go B: home: ",
            "link: cut, go B, paste 1: B1: B1",
            "loads: cut, go B, paste 1: B1: B1",
            "loads, unloaded: cut, go B, paste 1: B1: B1",
            "loads: cut, go B, paste 1, undo: home: ",
            "link: cut, go B, paste 1, undo, redo: B1: B1",
            "link: cut, undo, redo, go B, paste 1: B1: B1",
            "loads: cut, setup A, go B, paste 1: B1: B1",
            "loads, unloaded: cut, setup A, go B, paste 1: B1: B1",
            "link: cut, setup B, go B, paste 1: B1: B1",
            "loads: cut, add, go B, paste 1: B1: B1",
            "loads: cut, go B, move 1, move -1, paste 1: B1: B1",
        }, new String[]
        {
            "link: cut, go B, turn, paste 1, turn, undo, undo, undo: home: ",
            "loads: cut, go B, paste 1, paste 2: B1: B1 B2",
            "link: cut, go B, paste 1, undo, paste 2: B2: B2",
            "link: cut, go B, paste 0: B0: B0",
            "link: cut, go B, paste 0, undo: home: ",
            "link: cut, go B, paste 1, cancel: home: ",
            "loads: cut, go B, paste 1, go C, go B: B1: B1",
            "loads: cut, go B, paste 1, throw C: home: ",
            "link: cut, go B, paste 1, throw C, paste 1: C1: C1",
            "loads: cut, go B, go C, paste 1: C1: C1",
            "loads: cut, go C, paste 1, go A: C1: C1",
            "loads: cut, go B, go A, paste 0: home: home",
            "loads, unloaded: cut, go B, go A, paste 0: home: home",
            "link: cut, go B, go A, paste 1: A1: A1",
            "loads: cut, go B, paste 1, undo, go A, paste 1: A1: A1",
            "loads: cut, go B, paste 1, go A, paste 1: B1: B1 A1",
            "link: cut, throw B, paste 1: home: home B1",
            "loads: copy, go B, paste 1: home: home B1",
        }, new String[]
        {
            // The page renamed (and back) or deleted with the cut held, drop by Discard: the cut keeps its settings, the page's
            // others go (OB-759).  no gives that up at the unsaved work, fail holds a file it needs; gone is nowhere.
            // MUTATION: in `LayoutFileActions`, leave out `followPage` (rename), or call `session.deletePage` alone (delete);
            // in `LayoutEditorUndo.followPage`, keep the page's edits (drop).
            "loads: cut, rename, paste 0: home: home",
            "link: cut, rename, go B, paste 1, undo, redo: B1: B1",
            "loads, unloaded: cut, rename, go B, paste 1: B1: B1",
            "loads: cut, setup A, rename, go B, paste 1: B1: B1",
            "loads: cut, go B, rename, go A, paste 0: home: home",
            "loads: cut, no rename, paste 0: home: home",
            "loads: cut, go B, go A, fail rename, paste 0: home: home",
            "loads: cut, delete, paste 1: B1: B1",
            "link: cut, delete, paste 1, undo, redo: B1: B1",
            "link: cut, delete, go C, go B, paste 1, undo, paste 2: B2: B2",
            // Let go of by the page's move, the timetable says what it said (OB-763).  MUTATION: in `LayoutEditorUndo`, do not
            // use `gone` in `moveTiles` (the rows above), or keep it in `holdInstead` (this one).
            "link: cut, delete, move 1, move -1, paste 1: gone: B1",
            "loads, unloaded: cut, delete, paste 1: B1: B1",
            "loads: cut, delete, go C, go B, paste 1, throw C, paste 1: C1: C1",
            "loads: cut, go B, delete, go A, paste 0: home: home",
            "loads: cut, no delete, undo: home: home",
            "loads: cut, go B, go A, fail delete, paste 0: home: home",
            "loads: cut, go B, paste 1, go A, delete: B1: B1",
            "loads: copy, delete, paste 1: gone: B1",
            "loads: cut, turn, drop, paste 1: gone: B1",
            // Pasted while the page has its new name, on the square it is from (OB-762)
            "loads: cut, paste 0, rename paste 0: home: home",
            "loads: copy, rename paste 0: home: home",
        }).flatMap(Arrays::stream).map(row -> row.split(": ", -1)).toArray(Object[][]::new);
    }

    /**
     * A train whose direction changes while its station is held by a cut, another page on screen, faces the new way once the
     * station is pasted, in the setup and on the railway (OB-728).
     *
     * MUTATION: in `SetupTrains.facingChoices`, leave out the held piece's ways, and the change is lost.
     */
    @Test(timeOut = 200000)
    public void testATrainTurnedWhileItsStationIsHeldFacesTheNewWay() throws Exception
    {
        final TileKey station = stationOf(TRAIN);
        final Object facing = atStation(station, "facing");
        final Map<String, int[]> places = Collections.singletonMap("A0", new int[] {station.getX(), station.getY()});
        final Watched editor = editPage(station.getPage(), false);

        cutTheStation(editor, station);
        doStep(editor, "go B", places);
        Components.run(() -> MainWindow.call(ui, "followTheTurn", TRAIN));
        for (String step : new String[] {"go A", "paste 0"}) doStep(editor, step, places);
        saveAndClose(editor);
        Components.settle();

        assertNotEquals(atStation(station, "facing"), facing, "the change of direction is lost");
        theTrainAsRailwayAndSetupHaveIt(station);
    }

    /**
     * A piece put down or dragged onto the empty square of a station cut takes the station's settings, and that is told
     * once, also after a visit to another page; Undo brings it back (OB-729).
     *
     * MUTATION: in `LayoutEditorUndo.tellTheSetup`, say nothing of the names lost, and this fails.
     */
    @Test(timeOut = 200000, dataProvider = "waysToBuildOnACut")
    public void testACutStationBuiltOnIsToldOnce(boolean dragged, boolean visit) throws Exception
    {
        final Watched editor = editPage(MAIN, false);
        final TileKey station = new TileKey(MAIN, 13, 9);

        cutTheStation(editor, station);
        for (String step : visit ? new String[] {"go B", "go A"} : new String[0]) doStep(editor, step, null);

        try (Answering answering = onlyListening())
        {
            // Off the page, or off the palette, which has no square
            final LayoutLabel piece = Components.find(editor.window,
                LayoutLabel.class, each -> each.getComponent() != null
                && each.getComponent().getType() == LayoutDiagramComponent.componentType.STRAIGHT
                && editor.window.getGridX(each) >= 0 == dragged);

            Components.run(() ->
            {
                editor.window.initCopy(piece, dragged ? null : piece.getComponent(), dragged);
                editor.window.executeTool(EditorWindow.square(editor.window, 13, 9));
            });
            answering.awaitAsked(1, 10000);
            Components.run(editor.window::undo);
            assertTrue(ui.getAutonomySession().getStore().isStation(station), "Undo did not bring the station back: " + answering.asked());
            Components.run(editor.window::redo);
            saveAndClose(editor);
            Components.settle();

            assertEquals(timesTold(answering), 1, "told: " + answering.asked());
        }
    }

    @DataProvider(name = "waysToBuildOnACut")
    public static Object[][] waysToBuildOnACut()
    {
        return new Object[][] {{false, false}, {false, true}, {true, true}};
    }

    /**
     * A selection dragged onto the empty square of a station cut says nothing while a paste or an undo can bring the
     * station back; letting go of the cut, whichever way, tells it once, and never during a press.  Cancel puts the
     * station back, and what other squares keep of it, and says nothing (OB-736).  So with a cut whose page is deleted, but
     * that is not to be put back, and deleted from the setup editor lets go of the cut (OB-759).
     *
     * MUTATION: in `LayoutEditorUndo.namesOnEmptySquares`, leave out the names off the page, and no row is told; in
     * `tellTheSetup`, do not ask for `dragWindow` (press); in `LayoutEditor.dispose`, leave out `holdInstead` (save);
     * in `LayoutEditor.confirmExit`, leave out `holdAsBeforeTheEdits` (cancel); in `LayoutEditorUndo.followPage`, leave out
     * `holdInstead` (deleted, there).
     */
    @Test(timeOut = 200000, dataProvider = "waysToLetGoOfACut")
    public void testACutStationCoveredByADragIsToldOnceLetGoOf(String way, boolean deleted) throws Exception
    {
        final int told = !deleted && Arrays.asList("undo", "paste", "cancel").contains(way) ? 0 : 1;
        final TileKey station = new TileKey(MAIN, 13, 9), blocked = new TileKey("2 - Bottom", 13, 14);

        ui.getAutonomySession().getStore().setBlockingPoints(blocked, Collections.singletonList(station));
        final Watched editor = editPage(MAIN, false);
        final LayoutEditor window = editor.window;

        cutTheStation(editor, station);
        if (way.equals("there")) doStep(editor, "setup A", null);
        else if (deleted) doStep(editor, "delete", null);
        try (Answering answering = Answering.start(message -> message.contains(I18n.t("layout.ui.confirmExitWithoutSaving"))
            ? Answering.press(I18n.t("ui.yes")) : message.startsWith(theQuestion())
            ? Answering.press(I18n.t(SAVE)) : aboutThePage(message, null)))
        {
            if (way.equals("there")) deleteThePage(editor);
            else if (!deleted) Components.run(() ->
            {
                window.getSelection().add(10, 13);
                assertTrue(window.moveSelection(3, -4), "precondition: nothing dragged");
                window.clearSelection();
            });
            letGoOfTheCut(window, way);
            if (way.equals("press"))
            {
                assertFalse(answering.awaitAsked(1, 600), "told under a press");
                Components.run(() -> window.endDrag(null, null));
            }
            if (way.equals("save")) saveAndClose(editor);
            assertTrue(Components.waitFor(() -> timesTold(answering) == told, 10000), "not told: " + answering.asked());
            if (window.isDisplayable()) saveAndClose(editor);
            Components.settle();
            assertFalse(Components.waitFor(() -> timesTold(answering) > told, 600), "told: " + answering.asked());
        }
        if (way.equals("cancel")) assertEquals(ui.getAutonomySession().getStore().getBlockingPoints(blocked),
            deleted ? Collections.emptyList() : Collections.singletonList(station), "what another square keeps of the station");
        assertFalse(theSetupSays("\\n:"), "a square off the page in the setup");
    }

    private static long timesTold(Answering answering)
    {
        return answering.asked().stream().filter(each -> each.contains("BottomInner")).count();
    }

    private void letGoOfTheCut(LayoutEditor window, String way) throws Exception
    {
        if (way.equals("cancel")) closeBy(window, "ui.cancel");
        else if (way.equals("setup"))
        {
            SwingUtilities.invokeLater(() -> EditorWindow.switchTo(window, window.getMarklinLayout().getName(), true));
            assertTrue(Components.waitFor(window::isAutonomyMode, 15000), "the setup did not open");
        }
        else Components.run(() ->
        {
            final LayoutLabel track = aTurnoutOn(window);

            if (way.equals("undo")) for (int i = 0; i < 2; i++) window.undo();
            else if (way.equals("paste")) assertTrue(window.pasteSelection(13, 8), "nothing pasted");
            else if (way.equals("press")) window.beginDrag(new MouseEvent(track,
                MouseEvent.MOUSE_PRESSED, 0, 0, 5, 5, 1, false), track);
            else if (way.equals("copy") || way.equals("cut"))
            {
                window.getSelection().add(10, 12);
                assertTrue(way.equals("cut") ? window.cutSelection() : window.copySelection());
            }
            else if (way.equals("escape")) EditorWindow.escapeNow(window);
        });
    }

    @DataProvider(name = "waysToLetGoOfACut")
    public static Object[][] waysToLetGoOfACut()
    {
        return Stream.of("escape", "save", "setup", "copy", "cut", "press", "undo", "paste", "cancel", "there")
            .flatMap(way -> Arrays.asList("escape", "save", "setup", "copy", "cancel").contains(way)
                ? Stream.of(new Object[] {way, false}, new Object[] {way, true})
                : Stream.of(new Object[][] {{way, way.equals("there")}})).toArray(Object[][]::new);
    }

    private void cutTheStation(Watched editor, TileKey station) throws Exception
    {
        cutX = station.getX();
        cutY = station.getY();
        cutWide = cutHigh = 1;
        doStep(editor, "cut", null);
    }

    private void doStep(Watched editor, String step, Map<String, int[]> places) throws Exception
    {
        final String[] words = step.split(" ");
        final LayoutEditor window = editor.window;

        if (Arrays.asList("go", "throw", "setup").contains(words[0]))
        {
            final String page = PAGES.get(words[1]);
            final boolean setup = words[0].equals("setup");

            try (Answering answering = Answering.start(message -> message.startsWith(theQuestion())
                ? Answering.press(I18n.t(words[0].equals("throw") ? DISCARD : SAVE)) : null))
            {
                SwingUtilities.invokeLater(() -> EditorWindow.switchTo(window, page, setup));
                assertTrue(Components.waitFor(() -> editor.shows(page) && window.isAutonomyMode() == setup, 15000), page + " did not open: " + answering.asked());
            }
            Components.settle();
        }
        else if (words[0].equals("add") || words[0].equals("move"))
        {
            final List<String> were = model.getLayoutList();

            try (Answering answering = Answering.start(message -> message.equals(I18n.t(
                "layout.ui.confirmPageActionWithUnsavedWork")) ? Answering.press(I18n.t(SAVE)) : null))
            {
                SwingUtilities.invokeLater(() ->
                {
                    if (words[0].equals("add")) ui.addBlankPageFromTheEditor(window);
                    else ui.movePage(Integer.parseInt(words[1]), window);
                });
                assertTrue(Components.waitFor(() -> !model.getLayoutList().equals(were) && editor.page() != null
                    && (words[0].equals("move") || !were.contains(editor.page())), 15000), step + ": " + answering.asked());
            }
            Components.settle();
        }
        else if (words[0].equals("cancel")) throwAwayBy("Cancel", editor);
        else if (words[0].equals("rename")) for (String name : new String[] {"Renamed", editor.page()})
        {
            try (Answering answering = Answering.start(message -> aboutThePage(message, name)))
            {
                SwingUtilities.invokeLater(() -> ui.renamePageFromTheEditor(window));
                assertTrue(Components.waitFor(() -> editor.shows(name), 15000), "not renamed: " + answering.asked());
                Components.settle();
                if (words.length > 1 && name.equals("Renamed")) doStep(editor, step.substring(7), places);
                assertFalse(answering.asked().toString().contains(I18n.t("autosetup.ui.infoNamesForgotten")), step + ": " + answering.asked());
            }
        }
        else if (words[0].equals("delete") || words[0].equals("drop"))
        {
            try (Answering answering = Answering.start(message -> words[0].equals("drop") && message.equals(I18n.t(
                "layout.ui.confirmPageActionWithUnsavedWork")) ? Answering.press(I18n.t(DISCARD))
                : aboutThePage(message, null)))
            {
                deleteThePage(editor);
                assertFalse(answering.asked().toString().contains(I18n.t("autosetup.ui.infoNamesForgotten")), step + ": " + answering.asked());
            }
        }
        else if (words[0].equals("no") || words[0].equals("fail"))
        {
            final boolean rename = words[1].equals("rename"), fail = words[0].equals("fail");

            final String page = editor.page();
            final RandomAccessFile[] held = new RandomAccessFile[1];

            try (Closeable letGo = () -> { if (held[0] != null) held[0].close(); };
                Answering answering = Answering.start(message -> message.equals(I18n.t("layout.ui.confirmPageActionWithUnsavedWork"))
                    ? Answering.press(I18n.t(CANCEL)) : aboutThePage(message, "Renamed")))
            {
                SwingUtilities.invokeLater(() ->
                {
                    if (rename) ui.renamePageFromTheEditor(window);
                    else if (fail) window.stepOutFor(() -> ui.layoutFileActions().deleteConfirmedPage(page, window));
                    else ui.deletePageFromTheEditor(window);

                    // A file held open cannot be moved or written: taken once the door has asked for it (OB-777)
                    try
                    {
                        if (fail) held[0] = new RandomAccessFile(rename ? new File(sandbox.getFolder(),
                            "config/gleisbild.cs2") : pageFile(page), "r");
                    }
                    catch (java.io.IOException e)
                    {
                        throw new java.io.UncheckedIOException(e);
                    }
                });
                final int asks = fail && !rename ? 1 : 2;
                assertTrue(answering.awaitAsked(asks, 15000), step + ": " + answering.asked());
                Components.settle();
                assertEquals(answering.asked().get(asks - 1).startsWith(I18n.t("layout.ui.errorSavingLayoutWithMessage").replace("{0}", "")),
                    fail, step + ": " + answering.asked());
                assertTrue(Components.waitFor(() -> !EditorWindow.isSwitching(window), 15000), "the editor did not arrive");
            }
            Components.settle();
        }
        else Components.run(() ->
        {
            final String page = PAGES.entrySet().stream().filter(each -> editor.shows(each.getValue())).findFirst().map(Map.Entry::getKey).orElse("A");
            final int[] at = words.length < 2 ? null : places.get(page + words[1]);

            if (words[0].equals("undo")) window.undo();
            else if (words[0].equals("redo")) window.redo();
            else if (words[0].equals("turn")) window.rotate(aTurnoutOn(window));
            else if (words[0].equals("paste")) assertTrue(window.pasteSelection(at[0], at[1]), "nothing pasted");
            else
            {
                window.getSelection().addRectangle(cutX, cutY, cutX + cutWide - 1, cutY + cutHigh - 1);
                assertTrue(words[0].equals("cut") ? window.cutSelection() : window.copySelection());
            }
        });
    }

    /** Yes to deleting a page, Save to its unsaved work, and this name to a rename; null for any other message. */
    private static Answering.Answer aboutThePage(String message, String name)
    {
        if (message.equals(I18n.t("layout.ui.confirmPageActionWithUnsavedWork"))) return Answering.press(I18n.t(SAVE));
        if (PAGES.values().stream().anyMatch(page -> message.equals(I18n.f("layout.ui.confirmDeleteLayoutPageAreYouSure", page))))
            return Answering.press(I18n.t("ui.yes"));

        return name == null || message.startsWith(I18n.t("layout.ui.errorSavingLayoutWithMessage").replace("{0}", ""))
            ? null : Answering.type(name);
    }

    private void deleteThePage(Watched editor) throws Exception
    {
        final String going = editor.page();

        SwingUtilities.invokeLater(() -> ui.deletePageFromTheEditor(editor.window));
        assertTrue(Components.waitFor(() -> editor.page() != null && !editor.page().equals(going)
            && model.getLayout(going) == null, 15000), going + " was not deleted");
        Components.settle();
    }

    private String theSetup()
    {
        return Components.onTheEventThread(() -> ui.getAutonomySession().edits().snapshotSetup().toString());
    }

    private static Map<String, String> valuesOf(String json)
    {
        final Map<String, String> values = new TreeMap<>();

        valuesOf("setup", new JSONObject(json), values);
        // The page a step adds
        values.remove("setup/shared/pages/6");
        // A list of squares or trains is in no order
        values.replaceAll((at, value) -> !value.startsWith("[\"") ? value
            : new TreeSet<>(new JSONArray(value).toList().stream().map(String::valueOf)
                .collect(Collectors.toList())).toString());

        return values;
    }

    /** The setup with the squares of the cut, and the names made from them, written where they were pasted. */
    private String setupMovedTo(String setup, String settings, Map<String, int[]> places)
    {
        if (settings.equals("home")) return setup;

        // A page by its name, or by its number in the diagrams' list
        final Matcher squares = Pattern.compile("(1 - Main|(?<=\")5)([: ])(\\d+),(\\d+)").matcher(setup);
        final String page = PAGES.get(settings.substring(0, 1)), number = settings.replaceAll("A.", "5").replaceAll("B.", "1")
            .replaceAll("C.", "3");
        final StringBuffer out = new StringBuffer();

        while (squares.find())
        {
            final int x = Integer.parseInt(squares.group(3)) - cutX, y = Integer.parseInt(squares.group(4)) - cutY;
            final int[] to = places.get(settings);

            squares.appendReplacement(out, x < 0 || y < 0 || x >= cutWide || y >= cutHigh ? squares.group()
                : (squares.group(1).equals("5") ? number : page) + squares.group(2) + (to[0] + x) + "," + (to[1] + y));
        }

        return squares.appendTail(out).toString();
    }

    /** Every piece of the three pages as "page|x,y|what", the shown page's as edited. */
    private Set<String> allPieces()
    {
        return Components.onTheEventThread(() ->
        {
            final Set<String> all = new TreeSet<>();

            for (String name : PAGES.values())
            {
                final LayoutEditor open = editorOn(name);

                if (open == null && model.getLayout(name) == null) continue;
                for (LayoutDiagramComponent each : (open != null ? open.getMarklinLayout() : model.getLayout(name)).getAll())
                    all.add(name + "|" + each.getX() + "," + each.getY() + "|" + each.getType() + " " + each.getRawAddress() + " "
                        + each.getOrientation());
            }

            return all;
        });
    }

    private static java.util.Set<String> withoutAims(java.util.Set<String> pieces)
    {
        return pieces.stream().map(piece -> piece.replaceAll("LINK -?\\d+", "LINK")).collect(java.util.stream.Collectors.toSet());
    }

    /** Whether a piece lies in the cut, as it lies at `to` on this page. */
    private boolean inTheCut(String piece, String page, int[] to)
    {
        final String[] at = piece.split("[|,]");
        final int x = Integer.parseInt(at[1]) - to[0], y = Integer.parseInt(at[2]) - to[1];

        return at[0].equals(page) && x >= 0 && y >= 0 && x < cutWide && y < cutHigh;
    }

    private String moved(String piece, String page, int[] to)
    {
        final String[] at = piece.split("[|,]");

        return page + "|" + (Integer.parseInt(at[1]) - cutX + to[0]) + "," + (Integer.parseInt(at[2]) - cutY + to[1]) + "|" + at[3];
    }

    /**
     * A station turned with its train on it, saved, faces the train and closes the side the turned track says, on the
     * railway and with nothing in the log; turned back and saved, everything is as it was.  A train turned on the throttle
     * half way round stays turned, in both, through an undo, a redo and the way back (OB-689).
     *
     * MUTATION: in `AutonomySession.turnTiles`, tell the setup nothing, and the train keeps the side the square no longer
     * has; leave out `turnTheRailway`, or the turns in `SessionEdits.putBack`, and railway and setup disagree; in
     * `SetupStations.facingsFor`, answer the index's always, and the train turned half way round is not.
     */
    @Test(timeOut = 200000)
    public void testAStationTurnedWithItsTrainAndBackIsAsItWas() throws Exception
    {
        final TileKey station = stationOf(TRAIN);
        Map<String, String> before = null;

        for (String visit : new String[] {"nothing", "turned", "back"})
        {
            final Watched editor = editPage(station.getPage(), false);
            final String facing = String.valueOf(atStation(station, "facing"));
            // Turned, the station is off the track, so only the setup has its train on the last visit
            final String standing = visit.equals("back") ? null : theTrainAsRailwayAndSetupHaveIt(station);
            final int turns = visit.equals("nothing") ? 0 : visit.equals("back") ? 4 - turnsOf(editor, station) : 1;

            for (int turn = 0; turn < Math.max(1, turns); turn++) Components.run(() ->
                editor.window.rotate(labelAt(editor.window, station.getX(), station.getY())));
            if (visit.equals("nothing")) Components.run(editor.window::undo);

            // The railway's copy turns with it, and back and forth again with an undo and a redo
            if (visit.equals("turned"))
            {
                final String now = theTrainAsRailwayAndSetupHaveIt(station);

                Components.run(editor.window::undo);
                assertEquals(theTrainAsRailwayAndSetupHaveIt(station), standing, "undone");
                Components.run(editor.window::redo);
                assertEquals(theTrainAsRailwayAndSetupHaveIt(station), now, "redone");
            }

            saveAndClose(editor);
            Components.settle();

            if (visit.equals("turned"))
            {
                assertNotEquals(String.valueOf(atStation(station, "facing")), facing, "the train did not turn with its station");
                assertNotNull(trainOn(station), "the train is gone");
            }
            else if (before == null) before = everything();
            else assertEquals(String.join("\n", whatChanged(before, everything())), "", "turned and back");
        }

        final Watched editor = editPage(station.getPage(), false);
        final Runnable turn = () -> editor.window.rotate(labelAt(editor.window, station.getX(), station.getY()));
        final Object facing = atStation(station, "facing");
        String now = null;

        Components.run(turn::run);
        Components.run(() -> MainWindow.call(ui, "followTheTurn", TRAIN));
        for (Runnable step : new Runnable[] {editor.window::undo, editor.window::redo, turn, turn, turn})
        {
            now = theTrainAsRailwayAndSetupHaveIt(station);
            Components.run(step::run);
        }
        assertNotEquals(theTrainAsRailwayAndSetupHaveIt(station), now, "precondition: the last turn did nothing");
        assertNotEquals(atStation(station, "facing"), facing, "the throttle's turn is lost");
        saveAndClose(editor);
    }

    /** The facing of the train here and the side it came in by, once the railway and the setup agree. */
    private String theTrainAsRailwayAndSetupHaveIt(TileKey station)
    {
        final String[] at = ui.whereTheTrainsAre().get(TRAIN);
        final String there = at[4] + " " + at[1];

        assertEquals(there, atStation(station, "facing") + " " + atStation(station, "arrivedFrom"), "railway and setup");

        return there;
    }

    /** How many turns bring this square's piece back to its first visit's from the one it has. */
    private static int turnsOf(Watched editor, TileKey at)
    {
        final LayoutDiagramComponent piece = editor.window.getMarklinLayout().getComponent(at.getX(), at.getY());

        return piece.getNumOrientations() == 2 ? 3 : 1;
    }

    /**
     * A train deleted with the track editor open leaves nothing at its station once an edit is thrown away: no facing
     * and no side it arrived by for the next train there (OB-682).
     *
     * MUTATION: in `SetupRepairs.repairLocomotiveInPoints`, leave out the facing.
     */
    @Test(timeOut = 120000)
    public void testATrainDeletedBeforeADiscardLeavesNothingAtItsStation() throws Exception
    {
        deleteAndThrowAwayBy("Cancel", TRAIN);
        deleteAndThrowAwayBy("page", "EN57-203");
    }

    private void deleteAndThrowAwayBy(String way, String train) throws Exception
    {
        final TileKey station = stationOf(train);
        final Watched editor = editPage(MAIN, false);

        assertNotNull(atStation(station, "facing"), "precondition: the setup has no facing for " + train);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            SwingUtilities.invokeLater(() -> ui.locomotiveActions().deleteLoc(train, (MouseEvent) null));
            assertTrue(Components.waitFor(() -> model.getLocByName(train) == null, 15000), "not deleted: " + answering.asked());
            Components.settle();
        }

        Components.run(() -> trackEdits().get("shift left at 0,3").accept(editor.window));
        throwAwayBy(way, editor);

        for (String left : new String[] {"loc", "facing", "arrivedFrom", "arrivedAlong"})
            assertEquals(atStation(station, left), null, "the station kept the deleted train's " + left);
    }

    /** The square the railway has this train on. */
    private TileKey stationOf(String train)
    {
        return AutonomyCompanionStore.parseTileKey(ui.whereTheTrainsAre().get(train)[3]);
    }

    private Object atStation(TileKey station, String key)
    {
        return Components.onTheEventThread(() -> ui.getAutonomySession().stations().getPointProperty(station, key));
    }

    /**
     * A shift saved on an exit then refused, and another after it thrown away: the pages and the setup, trains with it,
     * are as the Save left them, for Cancel puts back the page as saved (OB-678).
     *
     * MUTATION: in `EditorUndoPoint.takeTheUndoPoint`, take the page only where none is held yet.
     */
    @Test(timeOut = 200000)
    public void testCancelAfterAShiftSavedOnARefusedExitKeepsThatShift() throws Exception
    {
        final Watched editor = editPage(MAIN, false);

        Components.run(() -> trackEdits().get("shift left at 0,11").accept(editor.window));
        saveOnARefusedExit(model.getLocByName(TRAIN));
        Components.settle();

        final Map<String, String> saved = everything();

        Components.run(() -> trackEdits().get("shift right at 0,3").accept(editor.window));
        throwAwayBy("Cancel", editor);

        final Map<String, String> after = everything();

        // The railway follows the saved page only once the editor closes, so it is no part of what was saved
        for (Map<String, String> each : Arrays.asList(saved, after))
            each.keySet().removeIf(part -> !part.matches(".*\\.cs2|.*\\.json/.*|setup/.*"));

        assertTrue(saved.containsKey(MAIN + ".cs2"), "precondition: the pages were not compared");
        assertEquals(String.join("\n", whatChanged(saved, after)), "", "Cancel changed what was saved");
    }

    /**
     * Elements TrainControl does not know follow the squares through each undo and redo of the edits that move them, and
     * a Save after the undos writes them where they were (OB-681).
     *
     * MUTATION: leave `setUnmodelledElements` out of `LayoutEditorUndo.Step.putOn`.
     */
    @Test(timeOut = 120000)
    public void testUnknownElementsFollowUndoAndRedo() throws Exception
    {
        final Watched editor = editPage(MAIN, false);
        final LayoutDiagram page = editor.window.getMarklinLayout();
        final Map<String, Consumer<LayoutEditor>> edits = trackEdits();
        final List<String> pages = new ArrayList<>();

        edits.keySet().removeIf(edit -> !edit.startsWith("shift") && !edit.equals("larger"));
        edits.put("smaller again", LayoutEditor::shrinkEdges);

        for (String id : new String[] {"0x505", "0xc12", "0x0"})
        {
            final Map<String, String> element = new LinkedHashMap<>();

            element.put("id", id);
            element.put("typ", "neuesding");
            page.addUnmodelledElement(element);
        }

        pages.add(page.exportToCS2TextFormat());

        for (Consumer<LayoutEditor> edit : edits.values())
        {
            Components.run(() -> edit.accept(editor.window));
            pages.add(page.exportToCS2TextFormat());
        }

        final List<String> faults = new ArrayList<>();

        for (int round = 0; round < 3; round++)
        {
            final boolean back = round != 1;

            for (int step = 1; step < pages.size(); step++)
            {
                final int at = back ? pages.size() - 1 - step : step;

                Components.run(back ? editor.window::undo : editor.window::redo);

                if (!pages.get(at).equals(page.exportToCS2TextFormat())) faults.add((back ? "undo of " : "redo of ")
                    + new ArrayList<>(edits.keySet()).get(back ? at : at - 1));
            }
        }

        assertFalse(Components.onTheEventThread(editor.window::canUndo), "precondition: an edit was more than one step");
        assertEquals(faults, Collections.emptyList(), "the page is not as it was");
        saveAndClose(editor);
        assertEquals(textOf(pageFile(MAIN)).split("\\.id=0x505\n \\.typ=neuesding", -1).length, 2,
            "the Save after the undos moved an element");
    }
}
