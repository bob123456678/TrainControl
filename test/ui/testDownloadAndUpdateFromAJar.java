package ui;

import java.awt.GraphicsEnvironment;
import java.awt.event.WindowEvent;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.UpdateFlow;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import org.traincontrol.util.SelfUpdate;
import org.traincontrol.util.Util;
import support.Answering;
import support.Components;
import support.DiskState;
import support.EditorWindow;
import support.LayoutSandbox;
import support.MainWindow;
import support.Menus;
import support.NoExit;
import support.SavedData;
import support.StandInStation;
import support.StandingTrain;
import support.TestStation;
import support.Trees;

/**
 * Help > Download Update > Download & Update, from a jar it can replace: each way it stops short of the exit says why
 * and leaves the jar as it was (FR-125).  A test runs from a folder of classes, where Download & Update is not offered,
 * so each claim points `SelfUpdate.runningJarForTests` at a throwaway jar of its own and answers the real dialogs
 * through `support.Answering`.
 *
 * Nothing is fetched from the internet and nothing real is replaced: the update check is off, the new version comes
 * from a server on this computer under a version no release will have, and the backup goes into the run's own data
 * folder.  A security manager refuses, and records, any process started and any exit while a claim runs.  The census in
 * `regression.testSwitchingToACentralStationLayout` does not count this class: it takes the window `init` builds.
 *
 * MUTATIONS, each seen red: `downloadTheUpdate` not asking `whyThisUpdateMustWait` (the refused-while-running claim);
 * `closeNowForTheUpdate` not asking it again (the run-started-meanwhile claim); `installTheDownload` not stopping on
 * `whyNotAWholeJar` (the not-a-jar claim); `installTheDownload` taking an incomplete backup as complete (the backup
 * claim); `downloadTheUpdate` going on when `updateHandOver.begin()` refuses (the already-under-way claim).  FR-303: the
 * damaged-download check skipped, the worker's catch narrowed to Error, and the backup's catch not setting a reason.
 */
public class testDownloadAndUpdateFromAJar
{
    /** A version no release will ever have, so the download's file name is ours alone. */
    private static final String VERSION = "99.0.2";

    /** The new version on the server. */
    private static final String RELEASE = "/TrainControl.jar";

    private static final String REFUSED_WHILE_RUNNING = I18n.t("ui.update.refusedWhileRunning");

    /** The update rewrites the run's saved data, which the next classes in the lane read. */
    private static final SavedData FOUND = SavedData.take();

    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AbstractButton item;

    private static StandInStation server;

    /** What the server sends. */
    private static volatile byte[] served;

    /** A whole jar, as a release is: a manifest naming its main class. */
    private static final byte[] WHOLE = jar("NewVersion");

    private static boolean checkedWas;
    private static String latestWas;
    private static String urlWas;
    private static long sizeWas;
    private static String digestWas;

    /** The claim's own folder, with the throwaway jar the program pretends to run from. */
    private File folder;
    private File running;
    private byte[] runningBytes;

    private Set<String> archivesBefore;
    private NoExit guard;

    /** The train a claim's stopped run left standing, and where, as `StandingTrain.leaveATrainWhereARunWould` answers. */
    private String train;
    private String[] where;

    /** A dialog the user has open, which holds the update's exit. */
    private volatile JDialog usersOwn;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the main window needs a display");

        // The update's backup goes into the data folder; only the runners give a test run one of its own
        if (System.getProperty(Util.DATA_DIR_PROPERTY, "").trim().isEmpty())
        {
            throw new SkipException("Download & Update backs up into the data folder, and this run has none of its own"
                + " (one.sh and battery.sh give it one)");
        }

        sandbox = LayoutSandbox.open();
        server = new StandInStation((path, n) -> served);

        // No check against the internet: off before the window is built, in this run's preferences, and put back
        checkedWas = TrainControlUI.getPrefs().getBoolean(Preference.CHECK_FOR_UPDATES.key, true);
        TrainControlUI.getPrefs().putBoolean(Preference.CHECK_FOR_UPDATES.key, false);

        latestWas = UpdateFlow.LATEST_VERSION;
        urlWas = UpdateFlow.LATEST_DOWNLOAD_URL;
        sizeWas = UpdateFlow.LATEST_DOWNLOAD_SIZE;
        digestWas = UpdateFlow.LATEST_DOWNLOAD_DIGEST;

        model = TestStation.simulatedWithWindow();
        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window");
        Components.settle();
        assertNotNull(model.getAutoLayout(), "precondition: the sandboxed layout has no autonomy layout to run");

        item = Components.withText(ui, I18n.t("ui.main.downloadUpdate"));
        assertNotNull(item, "the window has no Download Update");

        // What the update check sets when a newer release is found; a release that gives no size or checksum, so the
        // jar check alone decides whether a download is whole
        UpdateFlow.LATEST_VERSION = VERSION;
        UpdateFlow.LATEST_DOWNLOAD_URL = "http://" + server.address() + RELEASE;
        UpdateFlow.LATEST_DOWNLOAD_SIZE = -1;
        UpdateFlow.LATEST_DOWNLOAD_DIGEST = null;
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (server != null)
            {
                UpdateFlow.LATEST_VERSION = latestWas;
                UpdateFlow.LATEST_DOWNLOAD_URL = urlWas;
                UpdateFlow.LATEST_DOWNLOAD_SIZE = sizeWas;
                UpdateFlow.LATEST_DOWNLOAD_DIGEST = digestWas;
                TrainControlUI.getPrefs().putBoolean(Preference.CHECK_FOR_UPDATES.key, checkedWas);
            }

            if (ui != null) Components.run(ui::dispose);
            if (model != null) model.stop();
            if (server != null) server.close();
        }
        finally
        {
            try
            {
                if (sandbox != null) sandbox.close();
            }
            finally
            {
                FOUND.putBack();
            }
        }
    }

    @BeforeMethod
    public void setUp() throws Exception
    {
        served = WHOLE;
        server.forget();

        folder = Files.createTempDirectory("tc-update-from-a-jar").toFile();
        running = new File(folder, "TrainControl.jar");
        runningBytes = jar("OldVersion");
        Files.write(running.toPath(), runningBytes);

        archivesBefore = archives();

        assertTrue(isItself(), "precondition: Download Update is not itself: \"" + item.getText() + "\"");

        SelfUpdate.runningJarForTests(running);
        guard = new NoExit(true);
        System.setSecurityManager(guard);
    }

    @AfterMethod(alwaysRun = true)
    public void tidy() throws Exception
    {
        try
        {
            if (server != null) server.release();
            if (model == null || item == null) return;

            closeTheUsersDialog();
            model.getAutoLayout().setStagingInProgress(false);

            // Whatever the claim left under way finishes before the next starts
            Components.waitFor(testDownloadAndUpdateFromAJar::isItself, 30000);
            Components.settle();

            if (train != null) StandingTrain.takeTheTrainAway(model, train);

            train = null;
        }
        finally
        {
            System.setSecurityManager(null);
            SelfUpdate.runningJarForTests(null);

            for (String made : archives())
            {
                if (archivesBefore != null && !archivesBefore.contains(made))
                {
                    Files.deleteIfExists(new File(backupFolder(), made).toPath());
                }
            }

            Trees.delete(folder);
        }
    }

    /**
     * Refused before anything is fetched while a run is going: pressing Download & Update says autonomy, a timetable,
     * Return Home or a route must stop first.  The server is never asked and the jar's folder is as it was.
     */
    @Test
    public void testItIsRefusedBeforeTheDownloadWhileARunIsGoing() throws Exception
    {
        startARun();

        final List<String> said = clickAndAnswer(2);

        assertEquals(said.get(0), question() + "\n\n" + I18n.t("ui.update.explainInstall"), "the question does"
            + " not name the new version and this one, or does not explain Download & Update: " + said);
        assertEquals(said.get(1), REFUSED_WHILE_RUNNING, "Download & Update was not refused while a"
            + " run is going: " + said);
        assertEquals(said.size(), 2, "more was said than the refusal: " + said);

        assertEquals(server.requests(RELEASE), 0, "the new version was downloaded for an update that was refused");
        assertEquals(namesIn(folder), Collections.singleton(running.getName()), "a refused update left files beside the"
            + " jar");
        assertTheJarAndTheProgramAreAsTheyWere();
    }

    /**
     * A run started while the download was under way stops the update at its exit (asked again there, since the
     * download and the backup take time): the refusal is said, the new version stays beside the jar unused, and the
     * update is over.
     */
    @Test
    public void testARunStartedDuringTheDownloadStopsItAtTheExit() throws Exception
    {
        final List<String> said = clickHoldingTheDownload(testDownloadAndUpdateFromAJar::startARun);

        assertEquals(said.get(1), REFUSED_WHILE_RUNNING, "the update did not stop at its exit for"
            + " a run started during its download: " + said);
        assertEquals(said.size(), 2, "more was said than the refusal: " + said);

        assertEquals(server.requests(RELEASE), 1, "the new version was not downloaded exactly once");
        assertEquals(namesIn(folder), new HashSet<>(Arrays.asList(running.getName(), download().getName())),
            "the jar's folder is not the jar and the download beside it");
        assertTrue(Arrays.equals(Files.readAllBytes(download().toPath()), WHOLE), "the download is not what was served");
        assertTheJarAndTheProgramAreAsTheyWere();

        // The update is over: asked again, it is the run that refuses, not one update already under way
        final List<String> again = clickAndAnswer(2);

        assertEquals(again.get(1), REFUSED_WHILE_RUNNING, "the stopped update is still under way: "
            + again);
        assertEquals(server.requests(RELEASE), 1, "the second, refused, update downloaded");
    }

    /**
     * A download that is not a whole TrainControl jar (a page of text where the jar should be) is said to be so;
     * nothing is backed up, started or replaced.
     */
    @Test
    public void testADownloadThatIsNotAJarIsRefused() throws Exception
    {
        served = "<html>Not Found</html>".getBytes(StandardCharsets.UTF_8);

        final List<String> said = clickAndAnswer(2);

        assertEquals(said.get(1), I18n.f("ui.update.errorNotWhole", I18n.t("ui.update.notWholeNotAJar")), "a download"
            + " that is not a jar was not refused as one: " + said);
        assertEquals(said.size(), 2, "more was said than the refusal: " + said);

        assertEquals(archives(), archivesBefore, "a backup was taken for a download that was refused");
        assertTheJarAndTheProgramAreAsTheyWere();
    }

    /**
     * A backup that does not finish stops the update (Adam: the update goes no further without it), naming what could
     * not be saved; nothing is started or replaced.
     */
    @Test
    public void testAnUnfinishedBackupStopsIt() throws Exception
    {
        final File held = new File(sandbox.getFolder(), "config/held-by-the-update-test.txt");

        Files.write(held.toPath(), "locked while the backup reads it".getBytes(StandardCharsets.UTF_8));

        List<String> said;

        try (RandomAccessFile file = new RandomAccessFile(held, "rw"); FileChannel channel = file.getChannel();
            FileLock lock = channel.lock())
        {
            said = clickAndAnswer(2);
        }
        finally
        {
            Files.deleteIfExists(held.toPath());
        }

        final String[] around = I18n.f("ui.update.errorBackup", "\u0000").split("\u0000");

        assertTrue(said.get(1).startsWith(around[0]) && said.get(1).endsWith(around[1])
            && said.get(1).contains(held.getName()), "an unfinished backup did not stop the update, naming the file it"
            + " could not save: " + said);
        assertEquals(said.size(), 2, "more was said than the refusal: " + said);

        assertTheJarAndTheProgramAreAsTheyWere();
    }

    /**
     * A second Download & Update while the first is still under way (downloaded and backed up, its exit waiting for a
     * dialog the user had open) is refused with "An update is already under way."  Only one download was made and no
     * updater started.
     */
    @Test
    public void testASecondUpdateWhileOneIsUnderWayIsRefused() throws Exception
    {
        List<String> said;

        try (Answering answering = Answering.start(rule()))
        {
            clickAndHoldTheDownload(answering);
            assertFalse(Components.onTheEventThread(item::isEnabled), "precondition: Download Update can be clicked"
                + " while the download runs");

            openAUsersDialog();
            server.release();
            awaitTheExit(answering);
            Components.settle();
            assertEquals(answering.asked().size(), 1, "precondition: the first update said something before its exit: "
                + answering.asked());

            // The first update stops at its exit rather than closing the program
            startARun();

            // The user closes the dialog and asks again
            SwingUtilities.invokeLater(() ->
            {
                usersOwn.dispose();
                item.doClick();
            });

            assertTrue(answering.awaitAsked(4, 30000), "the second update and the first's exit did not both answer: "
                + answering.asked());
            Components.settle();

            said = answering.asked();
        }

        assertTrue(said.get(1).startsWith(question()), "the second request did not ask the question: " + said);
        assertEquals(said.get(2), I18n.t("ui.update.alreadyUnderWay"), "a second Download & Update while one was under"
            + " way was not refused as one: " + said);
        assertEquals(said.get(3), REFUSED_WHILE_RUNNING, "the first update did not stop at its exit"
            + " for the run: " + said);
        assertEquals(said.size(), 4, "more was said: " + said);

        assertEquals(server.requests(RELEASE), 1, "two updates downloaded the new version");
        assertTheJarAndTheProgramAreAsTheyWere();
    }

    /**
     * The update's backup holds where a stopped run left the trains.  The exit is held by a dialog of the user's while
     * a run is started, so it stops there.
     *
     * MUTATION: take the fold out of `installTheDownload`, and the archive holds the setup as the run found it.
     */
    @Test
    public void testTheBackupHoldsWhereAStoppedRunLeftTheTrains() throws Exception
    {
        aStoppedRunLeaves("Update run train");

        try (Answering answering = Answering.start(rule()))
        {
            clickAndHoldTheDownload(answering);
            openAUsersDialog();
            server.release();
            stopItAtTheExit(answering);
        }

        assertEquals(DiskState.trainOn(theUpdatesBackup(), layout(), where), train, "the update's"
            + " backup does not have " + train + " on " + where[1] + ", where the run left it");
    }

    /**
     * A stopped run whose fold into the setup cannot be written stops the update as an incomplete backup does, and the
     * reason names the file.
     *
     * MUTATION: in `installTheDownload`, ignore what `foldTheStoppedRun` answers, and the update goes on to its exit.
     */
    @Test
    public void testAFoldThatCannotBeWrittenStopsTheUpdate() throws Exception
    {
        aStoppedRunLeaves("Update fold train");

        final File setup = setup();
        List<String> said;

        try
        {
            // Read-only, so the fold's write fails while the backup can still read it
            assertTrue(setup.isFile() && setup.setReadOnly(), "precondition: " + setup + " could not be made read-only");

            // An update that goes on is stopped at its exit, for a run started since
            said = clickHoldingTheDownload(testDownloadAndUpdateFromAJar::startARun);
        }
        finally
        {
            setup.setWritable(true);
        }

        assertTrue(said.get(1).contains(setup.getName()) && !said.get(1).equals(REFUSED_WHILE_RUNNING),
            "the update did not stop at its backup for a run that could not be written into " + setup.getName() + ": "
            + said);
        assertEquals(guard.refused(), Collections.emptyList(), "the update went past where it should have stopped");
    }

    /**
     * Download & Update's fold, reaching the event thread between an autonomy editor's Save and the rebuild that Save
     * posts, does not fold the railway from before the edit over the saved setup: a train the editor took off stays
     * off.  The edit and Save are one event, made once the update has posted its fold.  The exit is held by a dialog of
     * the user's while a run is started, so it stops there.
     *
     * MUTATION: in `foldTheStoppedRun`, skip only while an editor window is open, and the archive and the setup have
     * the train back.
     */
    @Test
    public void testTheUpdatesFoldDoesNotUndoAnEditorsSave() throws Exception
    {
        aStoppedRunLeaves("Update edit train");

        try (Answering answering = Answering.start(rule()))
        {
            final TileKey square = squareOfTheTrain();
            final LayoutEditor editor = openTheAutonomyEditor(square.getPage());

            final JMenuItem remove = Components.onTheEventThread(() -> Menus.find(AutonomyEditorPanel.of(editor)
                .buildTileMenu(square, null), I18n.f("layout.ui.menuRemoveLocomotive", train)));

            assertNotNull(remove, "precondition: the editor's setup does not have " + train + " on " + where[1]);

            clickAndHoldTheDownload(answering);

            final int asked = answering.asked().size();
            final boolean[] posted = new boolean[1];
            final boolean[] closed = new boolean[1];

            // One event: the update posts its fold while this holds the event thread, then the edit and its Save
            SwingUtilities.invokeLater(() ->
            {
                server.release();
                posted[0] = Components.waitFor(() -> theWaitingUpdateThread() != null, 60000);

                if (!posted[0]) return;

                remove.doClick();
                EditorWindow.saveButton(editor).doClick();
                closed[0] = !editor.isDisplayable();

                SwingUtilities.invokeLater(this::showAUsersDialog);
            });

            assertTrue(Components.waitFor(() -> usersOwn != null && usersOwn.isShowing(), 90000),
                "precondition: the user's"
                + " dialog did not open; the update waited on the event thread for its fold: " + posted[0]);
            assertTrue(closed[0], "precondition: Save did not close the editor");
            assertEquals(answering.asked().size(), asked, "precondition: the edit or Save asked something, which lets"
                + " the fold run with the editor open: " + answering.asked());

            stopItAtTheExit(answering);
        }
        finally
        {
            closeTheUsersDialog();
            closeTheEditorDiscarding();
        }

        assertEquals(DiskState.trainOn(theUpdatesBackup(), layout(), where), null, "the update's"
            + " backup has " + train + " back on " + where[1] + ", which the editor's Save took off");
        assertEquals(DiskState.trainOn(Collections.singletonMap(layout() + "/config/autonomy/" + setup().getName(),
            Files.readAllBytes(setup().toPath())), layout(), where), null, "the setup has "
            + train + " back on " + where[1] + ", which the editor's Save took off");
    }

    /**
     * An earlier download of this version that is not the whole release (cut short, or a page saved in its place) is
     * fetched again, not installed: the new version is requested once, and what lies beside the jar is the whole jar.
     */
    @Test
    public void testADamagedEarlierDownloadIsFetchedAgain() throws Exception
    {
        Files.write(download().toPath(), "cut sho".getBytes(StandardCharsets.UTF_8));

        // Stopped at its exit, so the claim ends with the download
        final List<String> said = clickHoldingTheDownload(testDownloadAndUpdateFromAJar::startARun);

        assertEquals(said.get(1), REFUSED_WHILE_RUNNING, said.toString());
        assertEquals(server.requests(RELEASE), 1, "the new version was not fetched exactly once");
        assertTrue(Arrays.equals(Files.readAllBytes(download().toPath()), WHOLE), "the damaged file is still beside the jar");
        assertTheJarAndTheProgramAreAsTheyWere();
    }

    /**
     * An update whose worker fails outside the download itself (no version name to download) says so, and ends: the
     * menu item is itself again and a later update is not refused as under way.
     */
    @Test
    public void testAnUpdateThatFailsUnexpectedlySaysSo() throws Exception
    {
        UpdateFlow.updateQuestionForTests((choices, initial) ->
        {
            UpdateFlow.LATEST_VERSION = null;

            return 1;
        });

        List<String> said;

        try
        {
            said = clickAndAnswer(1);
        }
        finally
        {
            UpdateFlow.updateQuestionForTests(null);
            UpdateFlow.LATEST_VERSION = VERSION;
        }

        // Java 14 and later word the exception after its name ("...NullPointerException: Cannot invoke ..."); the
        // program's message is as it was, so on Java 9+ the worded one passes too
        String[] around = I18n.f("ui.update.errorFailed", "java.lang.NullPointerException\u0001").split("\u0001");
        boolean worded = !System.getProperty("java.specification.version").startsWith("1.") && said.size() == 1
            && said.get(0).startsWith(around[0] + ": ") && said.get(0).endsWith(around[1]);

        if (!worded) assertEquals(said, Collections.singletonList(around[0] + around[1]));

        assertEquals(server.requests(RELEASE), 0, "something was downloaded");
        assertTheJarAndTheProgramAreAsTheyWere();

        final SelfUpdate.HandOver handOver = MainWindow.<UpdateFlow>part(ui, "updateFlow").updateHandOver;

        assertTrue(handOver.begin(), "the failed update is still under way, which refuses the next one");
        handOver.end();
    }

    /**
     * A backup interrupted while the update waits for the event thread counts as failed: the reason is said and
     * nothing is started or replaced.
     */
    @Test
    public void testABackupThatIsInterruptedStopsTheUpdate() throws Exception
    {
        final boolean[] interrupted = new boolean[1];

        // One event: while it holds the event thread the worker waits there for its fold, and is interrupted
        final List<String> said = clickHoldingTheDownload(() -> SwingUtilities.invokeLater(() ->
            interrupted[0] = Components.waitFor(() ->
            {
                Thread worker = theWaitingUpdateThread();

                if (worker != null) worker.interrupt();

                return worker != null;
            }, 60000)));

        assertTrue(interrupted[0], "precondition: the update never waited on the event thread");
        assertEquals(said.get(1), I18n.f("ui.update.errorBackup", "java.lang.InterruptedException"), said.toString());
        assertEquals(archives(), archivesBefore, "a backup was taken for an update that was interrupted");
        assertTheJarAndTheProgramAreAsTheyWere();
    }

    // ---------------------------------------------------------------- the update

    /** Download Update as it is with no update under way. */
    private static boolean isItself()
    {
        return item.isEnabled() && I18n.t("ui.main.downloadUpdate").equals(item.getText());
    }

    /** Clicks Download Update, presses Download & Update and OK on what follows, until this many were asked. */
    private static List<String> clickAndAnswer(int count)
    {
        try (Answering answering = Answering.start(rule()))
        {
            SwingUtilities.invokeLater(item::doClick);

            return whatIsSaid(answering, count);
        }
    }

    /**
     * Clicks Download Update with the server holding the download; `meanwhile` runs once it has been asked for, then
     * the download is let go and what the update says is returned, up to two things.
     */
    private static List<String> clickHoldingTheDownload(Runnable meanwhile) throws Exception
    {
        try (Answering answering = Answering.start(rule()))
        {
            clickAndHoldTheDownload(answering);
            meanwhile.run();
            server.release();

            return whatIsSaid(answering, 2);
        }
    }

    private static void clickAndHoldTheDownload(Answering answering) throws Exception
    {
        server.hold(RELEASE);
        SwingUtilities.invokeLater(item::doClick);
        assertTrue(server.awaitHeld(), "the download never started: " + answering.asked());
    }

    private static List<String> whatIsSaid(Answering answering, int count)
    {
        assertTrue(answering.awaitAsked(count, 90000), "Download & Update said too little: " + answering.asked());
        Components.settle();

        return answering.asked();
    }

    /** Waits until the update has downloaded and backed up, and waits at its exit for the user's dialog. */
    private static void awaitTheExit(Answering answering)
    {
        assertTrue(Components.waitFor(testDownloadAndUpdateFromAJar::isItself, 90000), "the update did not reach its"
            + " exit: " + answering.asked());
    }

    /** At its exit, held by the user's dialog, the update meets a run started since, and stops there. */
    private void stopItAtTheExit(Answering answering)
    {
        final int asked = answering.asked().size();

        awaitTheExit(answering);
        startARun();
        closeTheUsersDialog();
        assertTrue(answering.awaitAsked(asked + 1, 30000), "the exit did not stop for the run: " + answering.asked());
        Components.settle();
    }

    /** The update's worker, when it is waiting in `installTheDownload` for the event thread; else null. */
    private static Thread theWaitingUpdateThread()
    {
        for (Map.Entry<Thread, StackTraceElement[]> thread : Thread.getAllStackTraces().entrySet())
        {
            boolean waits = false;

            for (StackTraceElement frame : thread.getValue())
            {
                if (frame.getMethodName().equals("invokeAndWait")) waits = true;

                if (waits && frame.getMethodName().equals("installTheDownload"))
                {
                    return thread.getKey().getState() == Thread.State.WAITING ? thread.getKey() : null;
                }
            }
        }

        return null;
    }

    /** Download & Update for the question, OK for everything after it. */
    private static Function<String, Answering.Answer> rule()
    {
        return message -> message.startsWith(question())
            ? Answering.press(I18n.t("ui.update.downloadAndUpdate")) : Answering.press(I18n.t("ui.ok"));
    }

    /** The question's first sentence. */
    private static String question()
    {
        return I18n.f("ui.update.available", VERSION, MarklinControlStation.RAW_VERSION);
    }

    /** No updater started, no exit asked for, the jar itself unchanged and no copy of it beside it. */
    private void assertTheJarAndTheProgramAreAsTheyWere() throws Exception
    {
        assertEquals(guard.refused(), Collections.emptyList(), "the update went past where it should have stopped");
        assertTrue(Arrays.equals(Files.readAllBytes(running.toPath()), runningBytes), "the running jar was changed");

        for (String name : namesIn(folder))
        {
            assertFalse(name.startsWith(SelfUpdate.UPDATER_COPY_PREFIX), "an updater's copy was made: " + name);
        }

        assertTrue(Components.waitFor(testDownloadAndUpdateFromAJar::isItself, 10000),
            "Download Update is not itself again: \"" + item.getText() + "\"");
    }

    // ---------------------------------------------------------------- the railway and the user

    /** A Return Home run, as the window marks it on the railway. */
    private static void startARun()
    {
        model.getAutoLayout().setStagingInProgress(true);
    }

    private void aStoppedRunLeaves(String name) throws Exception
    {
        train = name;
        where = StandingTrain.leaveATrainWhereARunWould(model, ui, name);
    }

    private void openAUsersDialog()
    {
        SwingUtilities.invokeLater(this::showAUsersDialog);
        assertTrue(Components.waitFor(() -> usersOwn != null && usersOwn.isShowing(), 10000), "precondition: the user's"
            + " dialog did not open");
    }

    private void showAUsersDialog()
    {
        usersOwn = new JDialog(ui, "the user's own dialog", true);
        usersOwn.setSize(200, 100);
        usersOwn.setVisible(true);
    }

    private void closeTheUsersDialog()
    {
        if (usersOwn != null) SwingUtilities.invokeLater(usersOwn::dispose);
    }

    private TileKey squareOfTheTrain()
    {
        final TileKey square = Components.onTheEventThread(() ->
        {
            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.isOccupied() && train.equals(point.getCurrentLocomotive().getName()))
                    return ui.getAutonomySession().stations().tileForPointName(point.getName());
            }

            return null;
        });

        assertNotNull(square, "precondition: " + train + " stands on no square of the railway");

        return square;
    }

    private static LayoutEditor openTheAutonomyEditor(String page)
    {
        SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(page));
        assertTrue(Components.waitFor(() -> EditorWindow.editors().stream().anyMatch(LayoutEditor::isShowing), 60000),
            "the autonomy editor did not open on " + page);
        Components.settle();

        return EditorWindow.editors().get(0);
    }

    /** Closes an editor the claim left open, giving up its edits. */
    private static void closeTheEditorDiscarding()
    {
        for (LayoutEditor left : EditorWindow.editors())
        {
            try (Answering leaving = Answering.start(message -> Answering.pressAt(0)))
            {
                SwingUtilities.invokeLater(() -> left.dispatchEvent(new WindowEvent(left, WindowEvent.WINDOW_CLOSING)));
                Components.waitFor(() -> !left.isDisplayable(), 15000);
            }
        }
    }

    // ---------------------------------------------------------------- the files

    private static String layout()
    {
        return sandbox.getFolder().getName();
    }

    /** The setup file that names the square the run left its train on. */
    private File setup()
    {
        return new File(sandbox.getFolder(), "config/autonomy/configuration-" + where[0] + ".json");
    }

    /** Where the new version goes, beside the throwaway jar. */
    private File download()
    {
        return SelfUpdate.downloadTarget(running, VERSION);
    }

    private static Set<String> namesIn(File dir)
    {
        return new HashSet<>(Arrays.asList(dir.list()));
    }

    /** The run's own backup folder. */
    private static File backupFolder()
    {
        return new File(Util.getBackupPath("x")).getAbsoluteFile().getParentFile();
    }

    private static Set<String> archives()
    {
        String[] names = backupFolder().list();

        return names == null ? new TreeSet<>() : new TreeSet<>(Arrays.asList(names));
    }

    /** What the one backup the update wrote holds. */
    private Map<String, byte[]> theUpdatesBackup() throws Exception
    {
        Set<String> made = archives();

        made.removeAll(archivesBefore);
        made.removeIf(name -> !name.endsWith(".zip"));

        assertEquals(made.size(), 1, "the update did not write one backup: " + made);

        return DiskState.entriesOf(new File(backupFolder(), made.iterator().next()));
    }

    /** A small runnable-looking jar: a manifest naming a main class, and one entry. */
    private static byte[] jar(String main)
    {
        try
        {
            Manifest manifest = new Manifest();

            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, main);

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();

            try (JarOutputStream out = new JarOutputStream(bytes, manifest))
            {
                out.putNextEntry(new JarEntry(main + ".txt"));
                out.write(main.getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }

            return bytes.toByteArray();
        }
        catch (IOException e)
        {
            throw new IllegalStateException(e);
        }
    }
}
