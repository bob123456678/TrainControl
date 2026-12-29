package ui;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JTextArea;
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
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.BackupAction;
import org.traincontrol.gui.app.RestoreAction;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.MarklinSimpleComponent;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.Answering;
import support.ClosingTest;
import support.Components;
import support.DiskState;
import support.FaultWatch;
import support.LayoutSandbox;
import support.LogTap;
import support.MainWindow;
import support.NoExit;
import support.Questions;
import support.Reflect;
import support.SavedData;
import support.SettingsWindow;
import support.StandingTrain;
import support.StationRig;
import support.TestStation;
import support.Trees;

/**
 * File &gt; Restore from Backup puts back what Backup TrainControl Data wrote, keeps a backup of the data it replaces,
 * and closes TrainControl without saving the state from before the restore over the restored files (FR-124).
 *
 * Each claim stands a window up over a sandboxed copy of the test layout and clicks the menu items, answering the real
 * dialogs.  Backups go to the run's own data folder; the exit is refused by a security manager and recorded.  The run's
 * data files are put back after the class, and every archive a claim made is deleted.
 */
public class testRestoreFromBackup extends ClosingTest
{
    private static final String DATABASE = MarklinControlStation.DATA_FILE_NAME;
    private static final String WINDOW_STATE = BackupAction.DATA_FILE_NAME;

    private static final String PROBE = "FR-124 probe route";
    private static final String RUN_TRAIN = "FR-124 run train";
    private static final String OTHER_LAYOUT = "FR-124 another layout";
    private static final String NOTED = "MT-1002 noted locomotive";

    private static final String RESTORE = I18n.t("ui.restoreButton");
    private static final String RETRY = I18n.t("ui.exitSaveRetry");
    private static final String EXIT_WITHOUT_SAVING = I18n.t("ui.exitWithoutSaving");

    /** The question a backup asks when the layout is on the Central Station, as its first line says. */
    private static final String STATION_QUESTION = I18n.t("ui.askBackupIncludeCentralStationLayout").split("\n")[0];

    private static LayoutSandbox sandbox;

    private static SavedData found;
    private static Runnable putTheOpenedLayoutsBack;

    private MarklinControlStation model;
    private TrainControlUI ui;
    private NoExit guard;

    /** This claim's own folder, for the archives it makes up. */
    private File scratch;

    /** The backups there as the claim began, and those that `newBackups` does not count. */
    private Set<String> backupsAtTheStart;
    private Set<String> backupsBefore;

    /** Whether the restore's click was still running once its first question was answered. */
    private boolean stillInTheRestore;

    @BeforeClass
    public void setUpClass() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the main window needs a display");

        if (System.getProperty(Util.DATA_DIR_PROPERTY, "").trim().isEmpty())
        {
            throw new SkipException("a restore writes the data folder, and this run has none of its own"
                + " (one.sh and battery.sh give it one)");
        }

        found = SavedData.take();
        putTheOpenedLayoutsBack = StationRig.layoutsOpenedNow();
        sandbox = closing(LayoutSandbox.open());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (found != null) found.putBack();
        if (putTheOpenedLayoutsBack != null) putTheOpenedLayoutsBack.run();
    }

    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        scratch = Files.createTempDirectory("tc-restore").toFile();
        backupsAtTheStart = backupsThere();
        backupsBefore = new TreeSet<>(backupsAtTheStart);

        start();

        guard = new NoExit();
        System.setSecurityManager(guard);
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheWindow() throws Exception
    {
        System.setSecurityManager(null);

        try
        {
            if (model.getRoute(PROBE) != null)
            {
                model.getRoute(PROBE).stopExecuting();
                model.deleteRoute(PROBE);
            }

            stop();
        }
        finally
        {
            for (String name : backupsThere())
            {
                if (!backupsAtTheStart.contains(name)) Files.deleteIfExists(new File(backupFolder(), name).toPath());
            }

            Trees.delete(scratch);
        }
    }

    private void start() throws Exception
    {
        model = TestStation.simulatedWithWindow();
        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window");
        Components.settle();
    }

    private void stop() throws Exception
    {
        if (ui != null) Components.run(ui::dispose);

        model.stop();
    }

    // ---------------------------------------------------------------- the restore

    /**
     * Restoring a backup puts back the locomotive database, the window state and the layout folder as the archive holds
     * them (a page added since is gone), keeps the data it replaced in a backup named as taken before a restore, names
     * that file, and ends TrainControl without the exit's saves: nothing is written over the restored files afterwards.
     *
     * MUTATION: in `RestoreAction.closeWithoutSaving`, close through the window's close box (dispatch WINDOW_CLOSING)
     * instead of `dispose` and `System.exit`, and the exit's save writes the added locomotive back.
     */
    @Test
    public void testARestorePutsTheBackupBackAndSavesNothingOverIt() throws Exception
    {
        File archive = backUp();
        Map<String, byte[]> held = DiskState.entriesOf(archive);

        File pages = new File(sandbox.getFolder(), "config/gleisbilder");
        File added = new File(pages, "FR-124 added since.cs2");

        model.newMM2Locomotive("FR-124 added since", 77);
        Files.write(added.toPath(), "added".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(pages, "5 - Test.cs2").toPath(), "changed".getBytes(StandardCharsets.UTF_8),
            StandardOpenOption.APPEND);

        List<String> said = restoreAndClose(archive);

        assertFalse(Components.onTheEventThread(ui::isDisplayable), "the window is still open after the restore");

        File shadow = newBeforeRestore();

        assertTrue(said.get(1).contains(shadow.getName()), "the end of the restore does not name the backup taken before"
            + " it: " + said.get(1));

        Components.settle();
        assertRestored(held);

        Map<String, byte[]> before = DiskState.entriesOf(shadow);

        assertTrue(before.containsKey(layout() + "/config/gleisbilder/" + added.getName()),
            "the backup taken before the"
            + " restore does not hold the layout as it was.  Holds: " + before.keySet());
        assertFalse(Arrays.equals(before.get(DATABASE), held.get(DATABASE)),
            "the backup taken before the restore holds the restored locomotive database, not the one replaced");

        List<String> names = new ArrayList<>();

        for (MarklinSimpleComponent c : model.restoreState(Util.dataPath(DATABASE))) names.add(c.getName());

        assertFalse(names.contains("FR-124 added since"), "a locomotive added after the backup is in the restored database");
    }

    /**
     * Windows ends the session while the end of a restore is on the screen: nothing is saved over the restored files
     * (OB-843).
     *
     * MUTATION: in `RestoreAction.restoreFromBackup`, leave out `saveIfTheSessionEnds(false)`.
     */
    @Test
    public void testTheSessionsEndSavesNothingOverARestore() throws Exception
    {
        final Thread sessionEnds = MainWindow.shownAsWithAStation(ui);
        final File archive = backUp();
        final Map<String, byte[]> held = DiskState.entriesOf(archive);
        final String end = startOf("ui.infoRestoreComplete");
        final boolean[] ended = {false};

        model.newMM2Locomotive("OB843 added since", 78);

        try (Answering answering = Answering.start(message ->
        {
            if (message.startsWith(end))
            {
                sessionEnds.run();
                ended[0] = true;
            }

            return message.contains("\u2022") ? Answering.press(RESTORE) : Answering.pressAt(0);
        }).choosing(archive))
        {
            pressInTheFileMenu("restoreData");
            assertTrue(Components.waitFor(() -> guard.exits().contains(0), 120000), "no end: " + answering.asked());
            Components.settle();
            FaultWatch.takeExpected("no exit in a test");
        }

        assertTrue(ended[0], "precondition: the session did not end under the restore's last message");
        assertRestored(held);
    }

    /**
     * An archive that is not a whole, readable TrainControl backup is refused with the reason before anything is asked or
     * written: no backup is taken, the data files stay as they are, and the station's own unreadable-database mark is
     * left as it was.
     *
     * MUTATION: make `Archive.readsAsALocomotiveDatabase` answer true, and the broken database is offered for restore; or
     * leave out the refusal without a gleisbild.cs2, and so is a layout without its list of pages.
     */
    @Test
    public void testABrokenArchiveIsRefusedAndChangesNothing() throws Exception
    {
        boolean markWas = model.isDatabaseLoadFailed();
        byte[] locomotives = onDisk(DATABASE);

        assertRefused(aBrokenDatabase(), I18n.f("ui.errorRestoreUnreadable", "broken-database.zip", DATABASE));

        Map<String, byte[]> outside = new TreeMap<>();

        outside.put(DATABASE, locomotives);
        outside.put("layout/config/../../escaped.txt", new byte[] {1});
        assertRefused(zip("leaves-its-folder.zip", outside), I18n.f("ui.errorRestoreNotABackup",
            "leaves-its-folder.zip"));

        assertRefused(zip("nothing-of-ours.zip", Collections.singletonMap("readme.txt", new byte[] {1})),
            I18n.f("ui.errorRestoreNotABackup", "nothing-of-ours.zip"));

        outside.remove("layout/config/../../escaped.txt");
        outside.put("layout/config/gleisbilder/Main.cs2", new byte[] {1});
        assertRefused(zip("no-page-list.zip", outside), I18n.f("ui.errorRestoreUnreadable", "no-page-list.zip",
            "layout/config/gleisbild.cs2"));

        Components.settle();

        assertEquals(newBackups(), new ArrayList<String>(), "a refused archive took a backup");
        assertTrue(Arrays.equals(onDisk(DATABASE), locomotives), "a refused archive changed the locomotive database");
        assertEquals(model.isDatabaseLoadFailed(), markWas, "checking the archive changed the station's mark for its"
            + " own database, which decides whether the exit keeps a copy of it");
        assertTrue(guard.exits().isEmpty() && Components.onTheEventThread(ui::isDisplayable), "a refused archive"
            + " closed TrainControl");
    }

    private void assertRefused(File archive, String reason) throws Exception
    {
        assertEquals(restore(archive, RESTORE, 1, 2000), Collections.singletonList(reason), archive.getName() + " was not"
            + " refused with its reason before anything was asked");
    }

    /**
     * Before anything is written the question lists every part the archive holds and where its layout goes, and names
     * what it will not put back; Cancel there leaves everything as it was, with no backup taken.
     *
     * MUTATION: treat any answer but Restore as Restore in `restoreFromBackup`, and a backup is taken.
     */
    @Test
    public void testTheQuestionSaysWhatGoesWhereAndCancelChangesNothing() throws Exception
    {
        Map<String, byte[]> elsewhere = underAnotherName(DiskState.entriesOf(backUpFromBefore()), "FR-124 elsewhere");

        elsewhere.put(Util.LOC_ICON_FOLDER + "/crop.png", new byte[] {1});
        elsewhere.put("central-station-layout/config/gleisbild.cs2", new byte[] {1});

        byte[] locomotives = onDisk(DATABASE);
        List<String> said = restore(zip("question.zip", elsewhere), I18n.t("ui.cancel"), 1, 1000);

        assertFalse(stillInTheRestore, "the restore went on after Cancel");
        assertEquals(said.size(), 1, "something was asked after Cancel: " + said);

        String to = new File(Util.dataPath("FR-124 elsewhere")).getAbsolutePath();

        for (String part : new String[] {I18n.t("ui.restorePartLocomotives"), I18n.t("ui.restorePartWindowState"),
            I18n.t("ui.restorePartIcons"), I18n.f("ui.restorePartLayout", "FR-124 elsewhere", to),
            I18n.f("ui.restoreNotRestored", "central-station-layout")})
        {
            assertTrue(said.get(0).contains(part), "the question before a restore does not say \"" + part + "\": "
                + said.get(0));
        }

        Components.settle();

        assertEquals(newBackups(), new ArrayList<String>(), "Cancel took a backup");
        assertTrue(Arrays.equals(onDisk(DATABASE), locomotives), "Cancel changed the locomotive database");
        assertFalse(new File(to).exists(), "Cancel wrote the layout");
        assertTrue(guard.exits().isEmpty(), "Cancel closed TrainControl");
    }

    /**
     * A route editor opened with unsaved typing while the restore's question is up is asked about once Restore is
     * pressed, and No there stops the restore: no backup taken, the locomotive database as it was, TrainControl open.
     *
     * MUTATION: have the window's `closeTheEditors` answer true.
     */
    @Test
    public void testAnEditorOpenedDuringTheQuestionCanStopTheRestore() throws Exception
    {
        File archive = backUpFromBefore();
        byte[] locomotives = onDisk(DATABASE);
        String discard = I18n.t("route.ui.confirmDiscardChanges");

        try (Answering answering = Answering.start(message ->
        {
            if (message.contains(discard)) return Answering.press(I18n.t("ui.no"));
            if (!message.contains("\u2022")) return Answering.pressAt(0);

            // On the watcher thread: the question stays up while the editor opens and is typed into
            Components.run(() -> ui.routeListPanel().addRoute());
            Components.waitFor(() -> Components.onTheEventThread(() -> ui.routeEditorOpen() != null), 10000);
            Components.run(() -> ui.routeEditorOpen().appendCommand("Switch 90,turn"));

            return Answering.press(RESTORE);
        }).choosing(archive))
        {
            pressInTheFileMenu("restoreData");
            assertTrue(answering.awaitAsked(2, 120000), "the restore asked " + answering.asked());
            answering.awaitAsked(3, 1000);
            Components.settle();

            List<String> said = answering.asked();

            assertTrue(said.get(1).contains(discard), "Restore did not ask about the route editor's unsaved typing: "
                + said);
            assertEquals(said.size(), 2, "something was asked after No: " + said);
            assertEquals(newBackups(), new ArrayList<String>(), "the restore took a backup after No");
            assertTrue(Arrays.equals(onDisk(DATABASE), locomotives),
                "the restore changed the locomotive database after No");
            assertTrue(guard.exits().isEmpty(), "the restore closed TrainControl after No");
            assertTrue(Components.onTheEventThread(() -> ui.routeEditorOpen().hasUnsavedWork()),
                "the route editor lost its typing");
        }
        finally
        {
            Components.run(() ->
            {
                if (ui.routeEditorOpen() != null) ui.routeEditorOpen().dispose();
            });
        }
    }

    /**
     * While a route runs the restore refuses with the run's sentence before its chooser opens, as Open Layout does.
     *
     * MUTATION: take `refuseWhileARunHoldsTheSetup` out of the Restore from Backup item's listener.
     */
    @Test
    public void testARestoreWaitsForARun() throws Exception
    {
        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(PROBE, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the probe route could not be made");
        assertTrue(model.getRoute(PROBE).setExecuting(), "precondition: the probe route would not run");

        assertEquals(restore(new File(backupFolder(), "none.zip"), RESTORE, 1, 2000), Collections.singletonList(
            I18n.t("ui.main.errorNoEditsWhileRunning")), "Restore from Backup"
            + " did not refuse, before asking anything, while a route runs");
    }

    /**
     * Restore from Backup while a sync runs says so and asks nothing else: it sets the layout folder, which the sync
     * about to be turned away would not follow (MT-996).  No backup is taken.
     *
     * MUTATION: leave out the `refuseWhileASyncRuns()` of `RestoreAction.restoreFromBackup`, and the restore goes on
     * to its question.
     */
    @Test(timeOut = 180000)
    public void testRestoreWhileASyncRunsSaysSoAndAsksNothingElse() throws Exception
    {
        File taken = backUpFromBefore();
        AtomicBoolean syncing = MainWindow.part(ui, "syncInFlight");

        syncing.set(true);

        try
        {
            assertEquals(restore(taken, RESTORE, 1, 3000),
                Collections.singletonList(I18n.t("ui.infoSyncAlreadyRunning")),
                "Restore while a sync runs did not say so alone");
        }
        finally
        {
            syncing.set(false);
        }
    }

    /**
     * The backup taken before a restore holds where a stopped run left the trains, so undoing the restore does not put
     * a train back on the square it set off from.
     *
     * MUTATION: take `captureRunningLayout()` out of `restoreFromBackup`, and the backup holds the pre-run setup.
     */
    @Test
    public void testTheBackupBeforeARestoreHoldsWhereTheRunLeftTheTrains() throws Exception
    {
        File archive = backUp();
        String[] where = StandingTrain.leaveATrainWhereARunWould(model, ui, RUN_TRAIN);

        restoreAndClose(archive);

        assertEquals(DiskState.trainOn(DiskState.entriesOf(newBeforeRestore()), layout(), where), RUN_TRAIN, "the"
            + " backup taken before the restore does not have " + RUN_TRAIN + " on " + where[1] + ", where the run left"
            + " it");
    }

    /**
     * Checking an archive's locomotive database logs no load, readable or broken: the archive is only inspected.
     *
     * MUTATION: in `Archive.readsAsALocomotiveDatabase`, call `station.restoreState`, and a load is logged.
     */
    @Test
    public void testCheckingAnArchiveLogsNoDatabaseLoad() throws Exception
    {
        File good = backUp();
        final List<String> logged = Collections.synchronizedList(new ArrayList<>());

        try (LogTap listening = LogTap.on(logged))
        {
            restore(aBrokenDatabase(), RESTORE, 1, 2000);
            restore(good, I18n.t("ui.cancel"), 1, 2000);
        }

        for (String key : new String[] {"log.databaseLoadedFromFile", "log.databaseInitDefault", "log.databaseBadDataFile"})
        {
            assertFalse(logged.contains(I18n.t(key)), "checking an archive logged \"" + I18n.t(key) + "\": " + logged);
        }
    }

    /**
     * The backup a restore takes of the current data asks nothing about the Central Station's layout: a restore never
     * changes it, so there is nothing to protect.
     *
     * MUTATION: in `RestoreAction`, call `this.ui.backupData(true)`, and the question is asked.
     */
    @Test
    public void testARestoreDoesNotAskAboutTheStationsLayout() throws Exception
    {
        File archive = backUp();
        List<String> said = onACentralStation(() -> restoreAndClose(archive));

        for (String question : said)
        {
            assertFalse(question.contains(STATION_QUESTION), "the restore asked about the Central Station's layout: " + said);
        }
    }

    /**
     * A restore whose current data cannot be backed up first (the database is locked) writes nothing and says why,
     * naming what could not be saved: no backup is named as taken before a restore, the data stays as it is, and
     * TrainControl does not close.
     *
     * MUTATION: in `RestoreAction.restoreFromBackup`, go on when the backup taken first is incomplete, and the restore
     * runs and closes TrainControl; or leave out `saveIfTheSessionEnds(true)`, and the session's end saves nothing more.
     */
    @Test(timeOut = 180000)
    public void testARestoreWithoutACompleteBackupOfWhatItReplacesWritesNothing() throws Exception
    {
        File archive = backUp();

        MainWindow.shownAsWithAStation(ui);
        noteTypedInTheSettingsWindow();

        byte[] windowState = onDisk(WINDOW_STATE);
        List<String> said;

        try (Closeable held = lockTheDatabase())
        {
            said = restore(archive, RESTORE, 2, 1000);
        }

        assertTrue(said.get(1).startsWith(startOf("ui.errorRestoreNoShadowBackup")) && said.get(1).contains(DATABASE),
            "the restore does not say its own backup failed and what was not saved: " + said.get(1));
        assertTrue(newBackups().stream().noneMatch(name -> name.endsWith(RestoreAction.BEFORE_RESTORE_SUFFIX)), "a backup"
            + " is named as taken before a restore that took none: " + newBackups());
        assertTrue(Arrays.equals(onDisk(WINDOW_STATE), windowState), "the restore changed the window state");
        assertTrue(guard.exits().isEmpty() && Components.onTheEventThread(ui::isDisplayable),
            "TrainControl closed after a restore that wrote nothing");
        assertNotNull(MainWindow.sessionHook(ui), "the end of the Windows session saves nothing after it (OB-843)");
    }

    /**
     * What a save of the setup could not write is written before the backup a restore takes first, as that exit saves
     * nothing: while the file is held it is asked about (OB-777).
     *
     * MUTATION: leave `writeRenamesBeforeExit` out of `RestoreAction.restoreFromBackup`, and nothing is asked.
     */
    @Test(timeOut = 180000)
    public void testARestoreWritesWhatWasKeptFirst() throws Exception
    {
        File archive = backUp(), setup = new File(sandbox.getFolder(), "config/autonomy/setup.json");
        org.traincontrol.automationui.AutonomySession session = Components.onTheEventThread(ui::getAutonomySession);

        Components.run(() -> session.save());

        byte[] written = Files.readAllBytes(setup.toPath());
        RandomAccessFile held = new RandomAccessFile(setup, "r");

        Components.run(() ->
        {
            session.getStore().setTileLength(new org.traincontrol.automationui.TileGraph.TileKey("1 - Main", 2, 1), 9);
            assertFalse(session.saveQuietly(), "precondition: the held setup was saved");
        });

        String notWritten = I18n.t("ui.exitSetupNotWritten");
        int exits = guard.exits().size();

        try (Answering answering = Answering.start(message ->
        {
            if (message.startsWith(notWritten)) closeQuietly(held);

            return message.contains("\u2022") ? Answering.press(RESTORE) : Answering.pressAt(0);
        }).choosing(archive))
        {
            pressInTheFileMenu("restoreData");
            assertTrue(answering.awaitAsked(3, 120000), "the restore asked " + answering.asked());
            assertTrue(answering.asked().get(1).startsWith(notWritten), "before its backup it asked " + answering.asked());
            assertTrue(Components.waitFor(() -> guard.exits().size() > exits, 30000), "TrainControl did not close");

            // Once the refused exit has been thrown
            Components.settle();
            FaultWatch.takeExpected("no exit in a test");
        }

        assertFalse(Arrays.equals(DiskState.entriesOf(newBeforeRestore()).get(layout() + "/config/autonomy/setup.json"),
            written), "the backup taken before the restore holds the setup without what was kept");
    }

    /**
     * A restore that stops part way (an icon cannot be written: the icon folder's name is taken by a file) says so,
     * names the backup of the data from before it, and closes TrainControl, as the data is already part replaced.
     *
     * MUTATION: in `RestoreAction.restoreFromBackup`, report `ui.infoRestoreComplete` from the catch, and the failure
     * is called a success.
     */
    @Test(timeOut = 180000)
    public void testARestoreThatStopsHalfwayNamesTheBackupItKept() throws Exception
    {
        File blocker = Util.locIconFolder().getAbsoluteFile();
        File aside = new File(blocker.getPath() + "-aside");

        // An icon folder another class left is moved aside until the end, so its name is free for the blocker (OB-592)
        if (blocker.exists()) Files.move(blocker.toPath(), aside.toPath());

        try
        {
            Map<String, byte[]> entries = DiskState.entriesOf(backUp());

            entries.put(Util.LOC_ICON_FOLDER + "/sub/crop.png", new byte[] {1});
            assertFalse(blocker.exists(), "precondition: the run's data folder has an icon folder");
            Files.write(blocker.toPath(), new byte[] {1});

            List<String> said = restoreAndClose(zip("halfway.zip", entries));

            assertTrue(said.get(1).startsWith(startOf("ui.errorRestoreStopped")), "the restore did not say it"
                + " stopped partway: " + said.get(1));
            assertTrue(said.get(1).contains(newBeforeRestore().getName()), "the restore does not name the backup of the"
                + " data from before it: " + said.get(1));
        }
        finally
        {
            Files.deleteIfExists(blocker.toPath());

            if (aside.exists()) Files.move(aside.toPath(), blocker.toPath());
        }
    }

    // ---------------------------------------------------------------- the layout's folder

    /**
     * Restoring the backup taken before a restore that moved TrainControl to another layout's folder takes it back to
     * the folder it left, not to a copy of it beside the data files.
     *
     * MUTATION: in `layoutDestination`, ignore the folder the archive names, and the undo ends on a new folder.
     */
    @Test
    public void testUndoingARestoreReturnsToTheLayoutFolderItLeft() throws Exception
    {
        restoreToTheOtherLayoutAndBack("");
    }

    /**
     * The same undo returns to a layout folder whose `config` is a link, the link followed when the folder is checked
     * for the archived layout.
     *
     * MUTATION: in `Archive.isHeldBy`, walk `config` without following it, and the undo ends on a new folder.
     */
    @Test
    public void testUndoingARestoreReturnsToALayoutWhoseConfigIsALink() throws Exception
    {
        Path shared = linkTheConfig();

        try
        {
            restoreToTheOtherLayoutAndBack(", whose config is a link");
            assertTrue(Util.isLink(config().toFile()), "the undo replaced the linked config");
        }
        finally
        {
            unlinkTheConfig(shared);
        }
    }

    /**
     * Restores this layout's backup as another layout's folder, then restores the backup taken before that, checking
     * TrainControl is moved to the other layout and then back to this one; `backEnd` ends the message of the last check.
     */
    private void restoreToTheOtherLayoutAndBack(String backEnd) throws Exception
    {
        String layoutWas = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
        File other = new File(Util.dataPath(OTHER_LAYOUT)).getAbsoluteFile();

        try
        {
            restoreAndClose(zip("other-layout.zip", underAnotherName(DiskState.entriesOf(backUp()), OTHER_LAYOUT)));

            assertEquals(folderInUse(), other,
                "precondition: the restore did not move TrainControl to the other layout");

            File undo = newBeforeRestore();

            stop();
            start();
            restoreAndClose(undo);

            assertEquals(folderInUse(), sandbox.getFolder().getAbsoluteFile(), "restoring the backup taken before the"
                + " restore did not take TrainControl back to the layout folder it left" + backEnd);
        }
        finally
        {
            TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, layoutWas);
            Util.deleteTree(other, 0);

            // Where the undo would have put a copy; never the sandbox itself
            for (String name : new String[] {layout(), layout() + "-restored"})
            {
                File copy = new File(Util.dataPath(name)).getAbsoluteFile();

                if (!copy.equals(sandbox.getFolder().getAbsoluteFile())) Util.deleteTree(copy, 0);
            }
        }
    }

    private static File folderInUse()
    {
        return new File(TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "")).getAbsoluteFile();
    }

    /**
     * Emptying the layout's folder for a restore deletes a folder link in it, not what the link points at.
     *
     * MUTATION: in `Util.deleteTree`, descend into a link as into a folder, and the shared folder's file is deleted.
     */
    @Test
    public void testEmptyingTheLayoutDeletesALinkNotWhatItPointsAt() throws Exception
    {
        File archive = backUp();
        File kept = new File(scratch, "kept.txt");
        Path link = config().resolve("FR-124 linked");

        Files.write(kept.toPath(), "shared".getBytes(StandardCharsets.UTF_8));

        try
        {
            linkTo(link, scratch.toPath());

            restoreAndClose(archive);

            assertTrue(kept.isFile(), "emptying the layout's folder deleted a file in the folder a link there points at");
            assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS), "the link is still in the restored layout");
        }
        finally
        {
            if (Files.exists(link, LinkOption.NOFOLLOW_LINKS)) Files.delete(link);
        }
    }

    /**
     * A layout whose `config` is a link is restored through the link: `config` is still the link afterwards, and the
     * folder it points at holds the backup's files.
     *
     * MUTATION: in `Archive.writeLayout`, `deleteTree` the linked `config` as any other, and the link becomes a folder.
     */
    @Test
    public void testALinkedConfigFolderIsRestoredThroughTheLink() throws Exception
    {
        File archive = backUp();

        // Read now: a backup taken in the same second, as the restore's own can be, is written under its name
        Map<String, byte[]> held = DiskState.entriesOf(archive);
        String page = layout() + "/config/gleisbild.cs2";

        assertNotNull(held.get(page), "precondition: the backup has no " + page + ": " + held.keySet());

        Path shared = linkTheConfig();
        File added = new File(shared.toFile(), "added since the backup.txt");

        try
        {
            Files.write(added.toPath(), "added".getBytes(StandardCharsets.UTF_8));

            restoreAndClose(archive);

            assertTrue(Util.isLink(config().toFile()),
                "the restore replaced the linked config with a folder of its own");
            assertFalse(added.exists(), "a file added to the linked folder since the backup is still there");
            assertTrue(Arrays.equals(Files.readAllBytes(shared.resolve("gleisbild.cs2")), held.get(page)), "the linked"
                + " folder does not hold the backup's gleisbild.cs2");
        }
        finally
        {
            Files.deleteIfExists(added.toPath());
            unlinkTheConfig(shared);
        }
    }

    private static String layout()
    {
        return sandbox.getFolder().getName();
    }

    private static Path config()
    {
        return new File(sandbox.getFolder(), "config").toPath();
    }

    /**
     * Makes the sandbox's `config` a link to a copy of itself; skips, `config` untouched, where no folder link can be
     * made.  Answers the linked folder, for `unlinkTheConfig`.
     */
    private static Path linkTheConfig() throws Exception
    {
        Path shared = Files.createTempDirectory("tc-restore-shared-config");

        Trees.copyForTheRun(config().toFile(), shared.toFile());

        Path probe = sandbox.getFolder().toPath().resolve("config-link-probe");
        String failed = link(probe, shared);

        if (failed != null)
        {
            Util.deleteTree(shared.toFile(), 0);

            throw new SkipException("no folder link can be made here: " + failed);
        }

        Files.delete(probe);

        try
        {
            assertTrue(Util.deleteTree(config().toFile(), 0), "precondition: the layout's config could not be moved");
            linkTo(config(), shared);
        }
        catch (Exception | AssertionError e)
        {
            unlinkTheConfig(shared);

            throw e;
        }

        return shared;
    }

    /**
     * Gives the sandbox a real `config` again, unless it already is a folder holding `gleisbild.cs2`; only then deletes
     * `shared`, which may be the only copy.
     */
    private static void unlinkTheConfig(Path shared) throws Exception
    {
        if (!configIsAFolderOfItsOwn())
        {
            if (Files.exists(config(), LinkOption.NOFOLLOW_LINKS))
            {
                if (Util.isLink(config().toFile())) Files.delete(config());
                else Util.deleteTree(config().toFile(), 0);
            }

            Trees.copyForTheRun(shared.toFile(), config().toFile());
        }

        if (configIsAFolderOfItsOwn()) Util.deleteTree(shared.toFile(), 0);
    }

    private static boolean configIsAFolderOfItsOwn()
    {
        return !Util.isLink(config().toFile()) && Files.isRegularFile(config().resolve("gleisbild.cs2"));
    }

    private static void linkTo(Path link, Path target) throws Exception
    {
        String failed = link(link, target);

        assertTrue(failed == null, "precondition: no junction could be made: " + failed);
    }

    /**
     * Makes a folder link: a junction on Windows, which needs no administrator, else a symbolic link; answers why it
     * could not, or null.
     */
    private static String link(Path link, Path target) throws Exception
    {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows"))
        {
            try
            {
                Files.createSymbolicLink(link, target);

                return null;
            }
            catch (IOException | UnsupportedOperationException e)
            {
                return String.valueOf(e);
            }
        }

        Process made = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
            .redirectErrorStream(true).start();
        String said = new String(DiskState.toBytes(made.getInputStream()), StandardCharsets.UTF_8);

        return made.waitFor() == 0 ? null : said;
    }

    // ---------------------------------------------------------------- the backup

    /**
     * An ordinary Backup on a Central Station layout still asks.
     *
     * MUTATION: in `BackupAction.writeTheBackup`, drop the question, and this fails.
     */
    @Test
    public void testAnOrdinaryBackupStillAsksAboutTheStationsLayout() throws Exception
    {
        assertTrue(backUpOnAStation(false).get(0).contains(STATION_QUESTION), "the backup did not ask about the Central"
            + " Station's layout");
    }

    /**
     * A backup whose Central Station layout cannot be fetched (the user said yes, nothing answers) still writes the
     * archive and says the layout is not in it.
     *
     * MUTATION: in `BackupAction.writeTheBackup`, leave the failed fetch out of `unsaved`, and the backup calls itself
     * complete.
     */
    @Test(timeOut = 180000)
    public void testABackupWhoseStationLayoutCannotBeFetchedSaysSo() throws Exception
    {
        List<String> asked = backUpOnAStation(true);

        assertTrue(asked.get(0).contains(STATION_QUESTION),
            "the backup did not ask about the Central Station's layout: "
            + asked);
        assertTrue(asked.get(1).contains(I18n.t("ui.main.toolbar.headingCentralStationLayout") + ": "), "the backup does"
            + " not say the Central Station's layout is not in it: " + asked);
        assertFalse(inTheNewArchive().stream().anyMatch(name -> name.startsWith("central-station-layout")),
            "the archive holds a Central Station layout that was never fetched");
    }

    /** Backs up on a station layout, answering the question about it no or yes; gives what was asked, the question first. */
    private List<String> backUpOnAStation(boolean includeTheLayout) throws Exception
    {
        return onACentralStation(() ->
        {
            try (Answering answering = Answering.start(message ->
                Answering.pressAt(message.contains(STATION_QUESTION) && !includeTheLayout ? 1 : 0)))
            {
                pressInTheFileMenu("backupData");
                assertTrue(answering.awaitAsked(2, 150000), "the backup did not finish: " + answering.asked());

                return answering.asked();
            }
        });
    }

    /**
     * MT-1002 step 3: File &gt; Back Up TrainControl Data with the locomotive database locked, as another program locks
     * it, so it can be neither saved nor copied: the backup is not called complete, and says in plain words that
     * `LocDB.data` is not in it, without a path or an exception's name.  The archive indeed lacks it.
     *
     * MUTATION: in `BackupAction.writeTheBackup`, leave the not-copied files under `ui.backupHasItAsLastSaved`, and
     * this fails.
     */
    @Test(timeOut = 180000)
    public void testABackupWithTheDatabaseLockedSaysItIsNotInTheBackup() throws Exception
    {
        noteTypedInTheSettingsWindow();

        String said;

        try (Closeable held = lockTheDatabase())
        {
            said = whatTheBackupSays();
        }

        assertFalse(said.startsWith(I18n.f("ui.infoBackupCompleteSavedTo", "").trim()), "the backup called itself"
            + " complete: " + said);
        assertTrue(said.contains(notInTheBackup("ui.reasonInUse")), "the backup does not say plainly that " + DATABASE
            + " is not in it: " + said);
        assertFalse(said.contains(lastSavedLead()) || said.contains("Exception") || said.contains(":" + File.separator),
            "the backup says the file is in it as last saved, or names a path or an exception: " + said);
        assertFalse(inTheNewArchive().contains(DATABASE), "precondition: the archive has the locked file after all");
    }

    /**
     * A database another program holds open but lets others read cannot be saved, yet is copied: the backup still says
     * it has it as last saved, and the archive has it.
     *
     * MUTATION: in `BackupAction.writeTheBackup`, say `ui.backupNotSavedOrCopied` for every file that did not save, and
     * this fails.
     */
    @Test(timeOut = 180000)
    public void testABackupWithTheDatabaseHeldSaysItHasItAsLastSaved() throws Exception
    {
        noteTypedInTheSettingsWindow();

        String said;

        try (Closeable held = holdTheDatabase())
        {
            said = whatTheBackupSays();
        }

        assertTrue(said.contains(lastSavedLead()) && !said.contains(notInTheBackup("ui.reasonInUse")), "the backup does not"
            + " say it has " + DATABASE + " as last saved: " + said);
        assertTrue(inTheNewArchive().contains(DATABASE), "the archive lacks the held file it could read");
    }

    /**
     * A data file that could not be saved and is not on disk either is in no archive, and the backup says so (the
     * data folder is gone, so both saves fail and both files are missing), never "as last saved".
     *
     * MUTATION: in `BackupAction.writeTheBackup`, `continue` when no copy failed whatever is on disk, and the backup
     * says it has the files as last saved.
     */
    @Test(timeOut = 180000)
    public void testAFileNeitherSavedNorOnDiskIsSaidToBeNotInTheBackup() throws Exception
    {
        String dir = System.getProperty(Util.DATA_DIR_PROPERTY);

        noteTypedInTheSettingsWindow();

        File gone = new File(dir, "gone-" + System.nanoTime());

        System.setProperty(Util.DATA_DIR_PROPERTY, gone.getPath());

        try
        {
            String said = whatTheBackupSays();

            assertTrue(said.contains(notInTheBackup("ui.reasonNotWritten")), "the backup does not say " + DATABASE
                + " is not in it: " + said);
            assertFalse(said.contains(lastSavedLead()), "the backup says the missing file is in it as last saved: " + said);
        }
        finally
        {
            System.setProperty(Util.DATA_DIR_PROPERTY, dir);
            Util.deleteTree(gone, 0);
        }
    }

    private static String notInTheBackup(String reason)
    {
        return I18n.f("ui.backupNotSavedOrCopied", DATABASE, I18n.t(reason));
    }

    /** How `ui.backupHasItAsLastSaved` begins for the locomotive database, before its reason. */
    private static String lastSavedLead()
    {
        return Questions.before(I18n.f("ui.backupHasItAsLastSaved", DATABASE, "\n"), "\n");
    }

    /** What the one archive this claim's backup wrote holds. */
    private Set<String> inTheNewArchive() throws Exception
    {
        List<String> zips = newBackups();

        zips.removeIf(name -> !name.endsWith(".zip"));
        assertEquals(zips.size(), 1, "precondition: not one new archive: " + zips);

        return DiskState.entriesOf(new File(backupFolder(), zips.get(0))).keySet();
    }

    // ---------------------------------------------------------------- the exit

    /**
     * An exit whose locomotive database another program holds says which file could not be saved and why, and asks
     * again on Retry while it is still held; once it is free, Retry saves it and TrainControl closes.
     *
     * MUTATION: in `WindowClosed`, leave the save loop without asking, and the exit closes with nothing saved or said.
     */
    @Test(timeOut = 120000)
    public void testAnExitThatCannotSaveAsksUntilTheSaveWorks() throws Exception
    {
        // A mark no save writes: a class's earlier test can leave the file holding what this exit would save
        byte[] before = {1};

        Files.write(new File(Util.dataPath(DATABASE)).toPath(), before);

        List<Answering.Question> asked = closeWhile(holdTheDatabase(), RETRY);

        assertEquals(asked.size(), 2, "the exit did not ask once per failed save");
        assertTrue(asked.get(0).message.contains(DATABASE), "the question does not name the"
            + " file that could not be saved: " + asked.get(0).message);
        assertOffersRetryAndExitWithoutSaving(asked.get(0));
        assertFalse(Arrays.equals(onDisk(DATABASE), before), "Retry did not save the database once it was free");
        assertEquals(guard.exits(), Collections.singletonList(0), "TrainControl did not close once the save worked");
    }

    /**
     * Exit Without Saving closes TrainControl with the held file as it was.
     *
     * MUTATION: in `WindowClosed`, read every answer as Retry, and the question comes again.
     */
    @Test(timeOut = 120000)
    public void testExitWithoutSavingClosesWithTheFileAsItWas() throws Exception
    {
        makeADatabaseIfThereIsNone();

        byte[] before = onDisk(DATABASE);

        assertEquals(closeWhile(holdTheDatabase(), EXIT_WITHOUT_SAVING).size(), 1, "Exit Without Saving was asked again");
        assertEquals(onDisk(DATABASE), before, "the held database changed");
        assertEquals(guard.exits(), Collections.singletonList(0), "Exit Without Saving did not close TrainControl");
    }

    /**
     * MT-1002 steps 1, 2 and 4 to 6: a note saved in Locomotive Settings, the database locked, File &gt; Exit.  The
     * question names `LocDB.data` and offers Retry and Exit Without Saving; Retry while still locked asks again; Retry
     * once unlocked closes TrainControl, and the next start reads the note.
     *
     * MUTATION: in `WindowClosed`, end the save loop on Retry (`== 1` to `== 0`), and the note is lost.
     */
    @Test(timeOut = 180000)
    public void testRetryOnceUnlockedKeepsTheChangeForTheNextStart() throws Exception
    {
        String note = noteTypedInTheSettingsWindow();
        List<Answering.Question> asked = exitWhile(lockTheDatabase(), RETRY);

        assertEquals(asked.size(), 2, "Retry while still locked did not ask again: " + asked.size() + " questions");
        assertTrue(asked.get(0).message.startsWith(startOf("ui.errorExitSaveFailed"))
            && asked.get(0).message.contains(DATABASE), "the question does not say"
            + " TrainControl could not save " + DATABASE + ": " + asked.get(0).message);
        assertOffersRetryAndExitWithoutSaving(asked.get(0));
        assertEquals(guard.exits(), Collections.singletonList(0), "TrainControl did not close once the save worked");
        assertEquals(notesAtTheNextStart(), note, "the note saved before the lock is not there at the next start");
    }

    /**
     * MT-1002 step 7: the same exit answered Exit Without Saving closes at once, the file as it was, and the next start
     * does not have the note.
     *
     * MUTATION: in `WindowClosed`, read every answer as Retry, and the note is saved once the lock goes.
     */
    @Test(timeOut = 180000)
    public void testExitWithoutSavingLosesTheChangeAtTheNextStart() throws Exception
    {
        String note = noteTypedInTheSettingsWindow();
        byte[] before = onDisk(DATABASE);

        assertEquals(exitWhile(lockTheDatabase(), EXIT_WITHOUT_SAVING).size(), 1, "Exit Without Saving was asked again");
        assertEquals(guard.exits(), Collections.singletonList(0), "Exit Without Saving did not close TrainControl");
        assertEquals(onDisk(DATABASE), before, "the locked database changed");
        assertFalse(note.equals(notesAtTheNextStart()), "the note is there at the next start after Exit Without Saving");
    }

    private static void assertOffersRetryAndExitWithoutSaving(Answering.Question question)
    {
        assertEquals(question.buttons, Arrays.asList(RETRY, EXIT_WITHOUT_SAVING),
            "the question does not offer Retry and Exit Without Saving");
    }

    /** Closes the program with the window's close box, through `WindowClosed`. */
    private List<Answering.Question> closeWhile(RandomAccessFile held, String first) throws Exception
    {
        return leaveWhile(held, first, () -> MainWindow.call(ui, "WindowClosed", (Object) null));
    }

    /** Chooses File &gt; Exit. */
    private List<Answering.Question> exitWhile(RandomAccessFile held, String first) throws Exception
    {
        return leaveWhile(held, first, MainWindow.menuItem(ui, "ui.main.toolbar.file",
            "ui.main.toolbar.exit")::doClick);
    }

    /**
     * Leaves the program while `held` keeps the locomotive database from being saved, the first question answered with
     * `first` and any later one by freeing the file and pressing Retry, so an exit that ignores its answer ends rather
     * than hangs.
     */
    private static List<Answering.Question> leaveWhile(RandomAccessFile held, String first, Components.Action leave)
        throws Exception
    {
        int[] answered = {0};

        try (RandomAccessFile holding = held; Answering answering = Answering.start(message ->
        {
            if (answered[0]++ == 0) return Answering.press(first);

            closeQuietly(held);

            return Answering.press(RETRY);
        }))
        {
            try
            {
                Components.run(leave);
            }
            catch (SecurityException refused)
            {
                // The exit `guard` refused
            }

            return answering.questions();
        }
    }

    private static void closeQuietly(Closeable closing)
    {
        try
        {
            closing.close();
        }
        catch (IOException ignored)
        {
            // Closing twice is harmless
        }
    }

    /** Starts again on the run's data files, as the next start does, and gives back the noted locomotive's note. */
    private String notesAtTheNextStart() throws Exception
    {
        stop();
        start();
        assertNotNull(model.getLocByName(NOTED), "precondition: the next start has no " + NOTED);

        return model.getLocByName(NOTED).getStructuredNotes().getNotes();
    }

    /**
     * A locomotive's notes typed on the Notes tab of Locomotive Settings and saved, after the database is saved as it
     * stood, as the MT's copied file is; gives back the text.
     */
    private String noteTypedInTheSettingsWindow() throws Exception
    {
        if (model.getLocByName(NOTED) == null) model.newMM2Locomotive(NOTED, 77);

        assertEquals(model.saveState(false), null, "precondition: the database did not save as it stood");

        Locomotive loc = model.getLocByName(NOTED);
        String note = "MT-1002 note " + System.nanoTime();

        assertTrue(SettingsWindow.open(ui, loc, LocomotiveSettingsWindow.Tab.NOTES, null)
            && SettingsWindow.awaited() != null, "precondition: Locomotive Settings did not open");
        Components.run(() -> SettingsWindow.part("notes.text", JTextArea.class).setText(note));
        SettingsWindow.press(SettingsWindow.save());
        assertTrue(Components.waitFor(() -> note.equals(loc.getStructuredNotes().getNotes()), 10000), "precondition:"
            + " Save did not keep the note");

        return note;
    }

    // ---------------------------------------------------------------- the data files

    private static byte[] onDisk(String dataFile) throws Exception
    {
        return Files.readAllBytes(new File(Util.dataPath(dataFile)).toPath());
    }

    private static void makeADatabaseIfThereIsNone() throws Exception
    {
        File file = new File(Util.dataPath(DATABASE));

        if (!file.exists()) Files.write(file.toPath(), new byte[] {1});
    }

    /** The locomotive database open as a program that lets others read it has it: nothing can replace it. */
    private static RandomAccessFile holdTheDatabase() throws Exception
    {
        return new RandomAccessFile(Util.dataPath(DATABASE), "r");
    }

    /**
     * The locomotive database opened and locked whole, as a program opening it unshared does: nothing can replace it
     * (`java.io` opens without delete sharing, which NIO would give) and nothing can read it (the lock).
     */
    private static RandomAccessFile lockTheDatabase() throws Exception
    {
        makeADatabaseIfThereIsNone();

        RandomAccessFile file = new RandomAccessFile(Util.dataPath(DATABASE), "rw");

        file.getChannel().lock();

        return file;
    }

    /** The data files and the layout's folder hold exactly what the archive does. */
    private static void assertRestored(Map<String, byte[]> held) throws Exception
    {
        assertTrue(Arrays.equals(onDisk(DATABASE), held.get(DATABASE)), "the locomotive database is not the one in the"
            + " backup");
        assertTrue(Arrays.equals(onDisk(WINDOW_STATE), held.get(WINDOW_STATE)), "the window state is not the one in the"
            + " backup");

        Set<String> archived = new TreeSet<>(), there = new TreeSet<>();

        for (String name : held.keySet()) if (name.startsWith(layout() + "/config/")) archived.add(name);
        for (String file : DiskState.fingerprint(config().toFile()).keySet()) there.add(layout() + "/config/" + file);

        assertEquals(there, archived, "the layout folder does not hold the files the backup does");

        for (String name : archived)
        {
            assertTrue(Arrays.equals(Files.readAllBytes(new File(sandbox.getFolder().getParentFile(), name).toPath()),
                held.get(name)), name + " is not as the backup holds it");
        }
    }

    // ---------------------------------------------------------------- the doors

    private void pressInTheFileMenu(String item)
    {
        Components.press(MainWindow.menuItem(ui, "ui.main.toolbar.file", "ui.main.toolbar." + item));
    }

    /**
     * Clicks Restore from Backup, picks `archive`, answers its question with `button`, and the rest with their first.
     * After the questions expected it waits `quietMillis` more, so one asked later (a backup's end) is seen too.
     */
    private List<String> restore(File archive, String button, int questions, long quietMillis) throws Exception
    {
        try (Answering answering = Answering.start(message -> message.contains("\u2022")
            ? Answering.press(button) : Answering.pressAt(0)).choosing(archive))
        {
            pressInTheFileMenu("restoreData");
            assertTrue(answering.awaitAsked(questions, 120000), "the restore asked " + answering.asked());

            // Once the question is gone, the click's handler has either returned or is held in the restore's busy dialog
            Components.waitFor(() -> !aQuestionIsUp(), 5000);
            stillInTheRestore = Components.onTheEventThread(() -> Arrays.stream(Thread.currentThread().getStackTrace())
                .anyMatch(frame -> frame.getClassName().equals(RestoreAction.class.getName())));

            answering.awaitAsked(questions + 1, quietMillis);
            Components.settle();

            return answering.asked();
        }
    }

    private static boolean aQuestionIsUp()
    {
        return Components.onTheEventThread(() -> Arrays.stream(Window.getWindows()).anyMatch(window ->
            window instanceof JDialog && window.isShowing()
                && Components.find(window, JOptionPane.class, null) != null));
    }

    /** Restores `archive` to its end, where TrainControl closes; the question and the end are what was said. */
    private List<String> restoreAndClose(File archive) throws Exception
    {
        int exits = guard.exits().size();
        List<String> said = restore(archive, RESTORE, 2, 1000);
        boolean closed = Components.waitFor(() -> guard.exits().size() > exits && guard.exits().contains(0), 30000);

        Components.settle();

        // `guard` refuses the exit by a throw on the event thread: this fixture's, so taken
        if (closed) FaultWatch.takeExpected("no exit in a test");

        assertTrue(closed, "TrainControl did not close after the restore of " + archive.getName() + ".  Asked: " + said);

        return said;
    }

    /** Clicks Back Up TrainControl Data, answers OK, and gives back what it says at its end. */
    private String whatTheBackupSays()
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            pressInTheFileMenu("backupData");
            assertTrue(answering.awaitAsked(1, 120000), "the backup never finished");

            return answering.asked().get(0);
        }
    }

    /** The archive a press of Back Up TrainControl Data writes. */
    private File backUp() throws Exception
    {
        Set<String> before = backupsThere();

        whatTheBackupSays();

        for (String name : backupsThere())
        {
            if (!before.contains(name) && name.endsWith(".zip"))
            {
                File archive = new File(backupFolder(), name);

                // These come from the working directory, where a restore would write them back: a checkout that holds
                // them (the main one can) skips rather than risk them
                for (String entry : DiskState.entriesOf(archive).keySet())
                {
                    if (entry.startsWith(Util.LOC_ICON_FOLDER + "/") || entry.equals(BackupAction.AUTONOMY_FILE_NAME))
                    {
                        archive.delete();

                        throw new SkipException("the working directory holds " + entry + ", which a restore would write"
                            + " over");
                    }
                }

                return archive;
            }
        }

        throw new AssertionError("the backup wrote no archive into " + backupFolder());
    }

    /** The same, taken before what the claim looks at, so `newBackups` does not count it. */
    private File backUpFromBefore() throws Exception
    {
        File archive = backUp();

        backupsBefore.add(archive.getName());

        return archive;
    }

    private List<String> newBackups()
    {
        List<String> added = new ArrayList<>(backupsThere());

        added.removeAll(backupsBefore);

        return added;
    }

    /** The newest backup named as taken before a restore that this claim made. */
    private File newBeforeRestore()
    {
        File shadow = null;

        for (String name : newBackups())
        {
            File found = new File(backupFolder(), name);

            if (name.endsWith(RestoreAction.BEFORE_RESTORE_SUFFIX)
                && (shadow == null || found.lastModified() > shadow.lastModified())) shadow = found;
        }

        assertNotNull(shadow, "no backup named as taken before a restore is in " + backupFolder());

        return shadow;
    }

    private static Set<String> backupsThere()
    {
        String[] names = backupFolder().list();

        return new TreeSet<>(Arrays.asList(names == null ? new String[0] : names));
    }

    private static File backupFolder()
    {
        return new File(Util.dataPath(Util.BACKUP_FOLDER)).getAbsoluteFile();
    }

    /**
     * Runs `work` with the window believing its layout is on a Central Station that answers: no local layout folder,
     * a real (not simulated) connection.  Put back after.
     */
    private <T> T onACentralStation(Callable<T> work) throws Exception
    {
        // A message counted, so the window's watch for a silent station does not raise its warning mid-claim
        int counted = (Integer) Reflect.get(MarklinControlStation.class, model, "numMessagesProcessed");
        boolean connectedWas = model.getNetworkCommState();
        String layout = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, null);

        try
        {
            TrainControlUI.getPrefs().remove(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF);
            StationRig.simulating(model, false);
            Reflect.set(MarklinControlStation.class, model, "numMessagesProcessed", Math.max(1, counted));
            model.setNetworkCommState(true);

            return work.call();
        }
        finally
        {
            StationRig.simulating(model, true);
            model.setNetworkCommState(connectedWas);
            Reflect.set(MarklinControlStation.class, model, "numMessagesProcessed", counted);
            if (layout != null) StationRig.layoutFolder(layout);
        }
    }

    // ---------------------------------------------------------------- the archives

    /** What a sentence that names a file and its reason says before them. */
    private static String startOf(String key)
    {
        return Questions.before(I18n.f(key, "\u0001", "\u0002"), "\u0001");
    }

    /** A backup's entries, its layout under another folder's name. */
    private static Map<String, byte[]> underAnotherName(Map<String, byte[]> entries, String name)
    {
        Map<String, byte[]> renamed = new TreeMap<>();

        entries.forEach((path, content) -> renamed.put(path.replace(layout() + "/config/", name + "/config/"), content));

        return renamed;
    }

    private File aBrokenDatabase() throws Exception
    {
        return zip("broken-database.zip", Collections.singletonMap(DATABASE,
            "not a database".getBytes(StandardCharsets.UTF_8)));
    }

    private File zip(String name, Map<String, byte[]> entries) throws Exception
    {
        File zip = new File(scratch, name);

        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip)))
        {
            for (Map.Entry<String, byte[]> entry : entries.entrySet())
            {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }

        return zip;
    }
}
