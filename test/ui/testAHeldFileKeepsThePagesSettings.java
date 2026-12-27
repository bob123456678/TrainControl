package ui;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.LogTap;
import support.Questions;
import support.Restart;
import support.Settle;
import support.SetupDump;
import support.StandingTrain;

/**
 * A page edit whose autonomy setup another program takes hold of once the edit's own check has passed (OB-777): the
 * trains and settings stay, through the refresh that reads the setup again, the exit and the next start, and the user is
 * told once.  The refusal before the edit is `ui.testTheLayoutEditorManagesPages`'s.
 *
 * And a close whose save of the trains' places is stopped the same way, which asks (OB-779).
 *
 * On a copy of the frozen railway.  The file is held as a sync client holds one, by a second handle opened on the event
 * thread right after the door: its check is done and its write is not.
 */
public class testAHeldFileKeepsThePagesSettings
{
    private static final String PAGE = "1 - Main";
    private static final String RENAMED = "1 - Lower";
    private static final String CONFIGURATION = "configuration-Main.json";
    private static final String SETUP = "setup.json";

    private Restart restart;

    @BeforeMethod
    public void start() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the main window needs a display");

        // Elsewhere an open file does not stop a write
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new SkipException("only Windows holds a file");

        restart = Restart.open(support.Scenario.folderFor("live-snapshot"));

        assertNotNull(model().getAutoLayout(), "precondition: the frozen railway's setup did not load");
        assertEquals(Components.onTheEventThread(() -> String.valueOf(ui().shownPage())), PAGE, "precondition: the page shown");
    }

    @AfterMethod(alwaysRun = true)
    public void close() throws Exception
    {
        if (restart != null) restart.close();

        restart = null;
    }

    @DataProvider
    public Object[][] files()
    {
        return new Object[][] {{CONFIGURATION}, {SETUP}};
    }

    /**
     * Rename Current Page: the page's trains and settings are on it under its new name once the setup is read again; the
     * exit, the file still held, asks, naming the file, and its Retry once let go writes them for the next start.
     *
     * MUTATION: leave `keepUnsaved` out of `AutonomyLifecycle.resetAutonomySession`, and the trains are gone after the
     * refresh; leave `unsavedFiles` out of `AutonomyLifecycle.writeRenamesBeforeExit`, and the exit asks nothing; leave
     * the message out of `resetAutonomySession`, and nothing is said; leave `unsaved.remove` out of
     * `AutonomyCompanionStore.writeJson`, and the exit names the file it could write.
     */
    @Test(dataProvider = "files")
    public void testARenamedPageKeepsItsTrainsAndSettings(String file) throws Exception
    {
        // What a page edit folds in first, its values as this window writes them
        Components.run(() -> ui().captureRunningLayout());

        final Map<String, String> trains = trains();
        final String expected = setup().replace(PAGE, RENAMED);
        final byte[] written = Files.readAllBytes(inTheSetup(file).toPath());

        assertTrue(trains.size() > 2, "precondition: the railway has few trains: " + trains);

        try (RandomAccessFile held = edited(file, false, () -> ui().layoutFileActions().duplicateOrRenameCurrentLayout(RENAMED,
            true, false, false, null)))
        {
            assertTrue(model().getLayoutList().contains(RENAMED), "the page was not renamed: " + model().getLayoutList());
            assertEquals(Files.readAllBytes(inTheSetup(file).toPath()), written, "precondition: the held file was written");
            assertEquals(trains(), trains, "the trains once the setup was read again");
            assertEquals(setup(), expected, "the setup once it was read again");

            List<String> asked = atExit(held);

            assertEquals(asked.size(), 2, "the exit did not ask while held, and again at the Retry that met it: " + asked);
            assertTheExitNames(asked.get(0), file);
            assertEquals(asked.get(0).contains(SETUP), file.equals(SETUP), "the setup, written first: " + asked.get(0));
        }

        assertEquals(atExit(null), Collections.emptyList(), "the exit asked again once all was written");

        restart.again();

        assertEquals(trains(), trains, "the trains after a restart");
        assertEquals(setup(), expected, "the setup after a restart");
    }

    /**
     * Combine Linked Pages: the combined page stays out of autonomy, whose settings file could not be told so; and a
     * length set later, the file still held, is there when the setup is read again and after a restart.
     *
     * MUTATION: in `AutonomyCompanionStore.load`, read `setup.json` itself whatever is kept, and the page is in autonomy;
     * keep nothing in `resetAutonomySession` while `hasUnsaved`, and the length is the old one.
     */
    @Test
    public void testACombinedPageStaysOutOfAutonomy() throws Exception
    {
        final Map<String, String> trains = trains();

        final TileKey square = new TileKey(PAGE, 2, 1);

        try (RandomAccessFile held = edited(SETUP, false, () -> ui().layoutFileActions().combineLinkedPages(null)))
        {
            assertTrue(excluded().contains(RENAMED), "the combined page is in autonomy once the setup is read again: "
                + excluded());
            assertEquals(length(square), 2, "precondition: the length of " + square);

            // Changes the setup, and has the pages and the setup read again, as an editor's save does
            refreshed(() -> ui().getAutonomySession().getStore().setTileLength(square, 3));
            assertEquals(length(square), 3, "a length set since, once the setup is read again");
        }

        assertEquals(trains(), trains, "the trains after the combine");

        restart.again();

        assertTrue(excluded().contains(RENAMED), "the combined page is in autonomy after a restart: " + excluded());
        assertEquals(length(square), 3, "a length set since, after a restart");
    }

    /**
     * Delete Current Page: the setup forgets the page though its file could not, now and after a restart, and the trains on
     * the other pages stay.
     *
     * MUTATION: keep nothing in `resetAutonomySession`, and the page is back.
     */
    @Test
    public void testADeletedPageStaysForgotten() throws Exception
    {
        final Map<String, String> trains = trains();
        final String page = "3 - Top Parking";

        assertTrue(setup().contains(page), "precondition: the setup says nothing of " + page);

        edited(CONFIGURATION, true, () -> ui().layoutFileActions().deleteConfirmedPage(page, null)).close();

        assertFalse(setup().contains(page), "the setup read again names the deleted page: " + setup());
        assertEquals(trains(), trains, "the trains after the delete");

        restart.again();

        assertFalse(setup().contains(page), "the setup after a restart names the deleted page: " + setup());
        assertEquals(trains(), trains, "the trains after the delete and a restart");
    }

    /**
     * Move Page Down: a train the railway stands elsewhere than the file says, as a run leaves it, stays where it stands.
     *
     * MUTATION: keep nothing in `resetAutonomySession`, and it is back where it was saved.
     */
    @Test
    public void testAMovedPageLeavesTheTrainsWhereTheyStand() throws Exception
    {
        final Map<String, String> saved = trains();

        StandingTrain.aTrainAwayFromHome(ui());

        final Map<String, String> trains = trains();

        assertFalse(trains.equals(saved), "precondition: no train was moved");

        edited(CONFIGURATION, false, () -> ui().movePage(1, null)).close();

        assertEquals(model().getLayoutList().indexOf(PAGE), 1, "the page did not move: " + model().getLayoutList());
        assertEquals(trains(), trains, "the trains once the setup was read again");

        restart.again();

        assertEquals(trains(), trains, "the trains after a restart");
    }

    /**
     * A close that cannot save where a run left the trains asks too, though no page was edited (OB-779): its Retry, the
     * file let go, writes them for the next start, and with all saved nothing is asked.
     *
     * MUTATION: leave `keepUnsaved` out of `AutonomyLifecycle.writeRenamesBeforeExit`, and the exit asks nothing.
     */
    @Test
    public void testACloseAsksAboutTrainsItCouldNotSave() throws Exception
    {
        assertEquals(atExit(null), Collections.emptyList(), "the exit asked with all saved");

        StandingTrain.aTrainAwayFromHome(ui());

        final Map<String, String> trains = trains();

        try (RandomAccessFile held = new RandomAccessFile(inTheSetup(CONFIGURATION), "r"))
        {
            List<String> asked = atExit(held);

            assertEquals(asked.size(), 2, "the exit did not ask while held, and again at the Retry that met it: " + asked);
            assertTheExitNames(asked.get(0), CONFIGURATION);
        }

        restart.again();

        assertEquals(trains(), trains, "the trains after a restart");
    }

    /**
     * A run that ends while the setup is held asks nothing, says so in one line of the log, and the next save writes
     * where its trains stand (OB-795).
     *
     * MUTATION: drop the log in `TrainControlUI.saveWhereTheTrainsStopped`, and nothing says so; show the failure in a
     * message there, and the user is asked in the middle of driving.
     */
    @Test
    public void testARunThatEndsWhileHeldAsksNothing() throws Exception
    {
        final Map<String, String> saved = trains();
        final org.traincontrol.automation.Layout railway = model().getAutoLayout();
        final List<org.traincontrol.automation.Edge> path = StandingTrain.aPathThatAsksNothing(ui());
        final byte[] written;
        final Map<String, String> trains;

        Components.run(() -> ui().captureRunningLayout());
        written = Files.readAllBytes(inTheSetup(CONFIGURATION).toPath());
        final int logged = LogTap.loggedEntries().size();

        support.MainWindow.power(ui(), model(), true);
        Settle.simulate(railway);

        try (RandomAccessFile held = new RandomAccessFile(inTheSetup(CONFIGURATION), "r"))
        {
            try (Answering answering = Answering.start(m -> Answering.pressAt(0)))
            {
                Components.run(() -> ui().sendATrainByHand(railway, path, path.get(0).getStart().getCurrentLocomotive()));
                assertTrue(Settle.until(() -> !ui().aRunHoldsTheSetup(), Settle.PATIENCE_MS), "precondition: the run is not over");
                Components.settle();
                assertEquals(answering.asked().toString(), "[]", "what the end of the run asked");
            }

            trains = trains();
            assertFalse(trains.equals(saved), "precondition: no train moved");
            assertEquals(Files.readAllBytes(inTheSetup(CONFIGURATION).toPath()), written, "precondition: the held file was written");
            assertEquals(LogTap.loggedEntries().stream().skip(logged).filter(line -> line.contains(CONFIGURATION)).count(), 1,
                "lines of the log about the file: " + LogTap.logged());
        }

        assertTrue(Components.onTheEventThread(() -> ui().getAutonomySession().saveQuietly()), "the next save");
        assertEquals(atExit(null), Collections.emptyList(), "the exit asked though all was written");

        restart.again();

        assertEquals(trains(), trains, "the trains after a restart");
    }

    /**
     * A page edit goes ahead, and says nothing, past a file whose reader lets others replace it and past the
     * write-protected file of a page it does not write (OB-777).
     *
     * MUTATION: in `LayoutFileActions.refusedForAHeldFile`, leave out `canWrite`, and the rename is refused.
     */
    @Test
    public void testAFileInNobodysWayStopsNothing() throws Exception
    {
        final File other = new File(restart.getFolder(), "config/gleisbilder/3 - Top Parking.cs2");

        assertTrue(other.setWritable(false), "precondition: the other page could not be write-protected");

        try (java.nio.channels.FileChannel reader = java.nio.channels.FileChannel.open(inTheSetup(CONFIGURATION).toPath(),
            java.nio.file.StandardOpenOption.READ); Answering answering = Answering.start(m -> Answering.pressAt(0)))
        {
            refreshed(() -> ui().layoutFileActions().duplicateOrRenameCurrentLayout(RENAMED, true, false, false, null));

            assertTrue(Components.waitFor(() -> model().getLayoutList().contains(RENAMED), 15000), "the page was not renamed");
            assertEquals(answering.asked(), Collections.emptyList(), "what was said");
        }
        finally
        {
            other.setWritable(true);
        }
    }

    /**
     * The track diagram editor's Save while the setup is held: what its edits changed in the setup, and where a run left
     * the trains, stay; the user is told once, and the exit asks (OB-777).
     *
     * MUTATION: in `resetAutonomySession`, keep only what `hasUnsaved` had, and the length and the train are back.
     */
    @Test
    public void testTheTrackEditorsSaveLosesNothing() throws Exception
    {
        final TileKey square = new TileKey(PAGE, 2, 1);

        StandingTrain.aTrainAwayFromHome(ui());

        final Map<String, String> trains = trains();

        try (RandomAccessFile held = new RandomAccessFile(inTheSetup(CONFIGURATION), "r");
            RandomAccessFile setup = new RandomAccessFile(inTheSetup(SETUP), "r"))
        {
            // As an edit does, and then the editor's hand-over
            assertEquals(refreshed(() ->
            {
                ui().getAutonomySession().getStore().setTileLength(square, 7);
                assertFalse(ui().getAutonomySession().saveQuietly(), "precondition: the held setup was saved");
            }), KEPT, "what was said");

            assertEquals(length(square), 7, "the length once the setup was read again");
            assertEquals(trains(), trains, "the trains once the setup was read again");
            setup.close();
            assertTheExitNames(atExit(held).get(0), CONFIGURATION);
        }

        restart.again();

        assertEquals(length(square), 7, "the length after a restart");
        assertEquals(trains(), trains, "the trains after a restart");
    }

    /**
     * Each door that logs a save it could not make, the file its change is in, and what the user is told at once: the
     * railway built again after an edit from the menu saves too, and says that it could not (FR-361).
     */
    @DataProvider
    public Object[][] doors()
    {
        return new Object[][] {{"speed", CONFIGURATION, 0}, {"length", SETUP, 1}, {"train", CONFIGURATION, 0}};
    }

    /**
     * A train's speed saved, a length set from the diagram's own menu and a train taken off by key, their file held: the
     * change stays when the setup is read again, told once then, and once let go the next save writes it, once.
     *
     * MUTATION: leave `stoppedPartway = true` out of `AutonomyCompanionStore.save`, or answer null without a save in
     * `AutonomySession.saveOrLog`, and nothing is kept.
     */
    @Test(dataProvider = "doors")
    public void testADoorThatOnlyLogsLosesNothing(String door, String file, int told) throws Exception
    {
        Components.run(() -> ui().captureRunningLayout());

        final TileKey square = Components.onTheEventThread(() -> ui().getAutonomySession().trains().tilesWithALocomotive()
            .stream().filter(at -> at.getPage().equals(PAGE)).findFirst().get());

        if (door.equals("speed")) keepASpeedInTheSetup(square);

        final String before = setup();
        final byte[] written = Files.readAllBytes(inTheSetup(file).toPath());
        final String changed;

        try (RandomAccessFile held = new RandomAccessFile(inTheSetup(file), "r"))
        {
            try (Answering answering = Answering.start(m -> Answering.press(I18n.t("ui.ok"))))
            {
                Components.run(() -> press(door, square));
                Components.settle();
                assertEquals(answering.asked().size(), told, "what the door said: " + answering.asked());
            }

            changed = setup();
            assertFalse(changed.equals(before), "precondition: the setup was not changed");
            assertEquals(Files.readAllBytes(inTheSetup(file).toPath()), written, "precondition: the held file was written");
            assertEquals(refreshed(() -> { }), KEPT, "what was said once the setup was read again");
            assertEquals(setup(), changed, "the setup once it was read again");
        }

        assertTrue(Components.onTheEventThread(() -> ui().getAutonomySession().saveQuietly()), "the next save");
        assertEquals(atExit(null), Collections.emptyList(), "the exit asked though all was written");

        restart.again();

        assertEquals(setup(), changed, "the setup after a restart");
    }

    /** The train here with a speed of its own in the setup, as an old one keeps it, with autonomy unloaded: a fold drops it. */
    private void keepASpeedInTheSetup(TileKey square)
    {
        Components.run(() ->
        {
            ui().autonomyLifecycle().unloadAutonomy();
            ui().getAutonomySession().stations().setPointProperty(square, "loc", new JSONObject()
                .put("name", ui().getAutonomySession().trains().getLocomotiveNameAt(square)).put("speed", 20));
            assertTrue(ui().getAutonomySession().saveQuietly(), "precondition: the setup was not saved");
        });
    }

    private void press(String door, TileKey square) throws Exception
    {
        if (door.equals("length"))
        {
            // Builds the live panel, as the right-click menu does
            ui().stationSettingsItem(square);
            support.Reflect.liveSetupPanel(ui()).setRunLength(new TileKey(PAGE, 2, 1), 7);
        }
        else if (door.equals("train"))
        {
            ui().diagramLocGestures().setHoveredDiagramTile(PAGE, square.getX(), square.getY());
            ui().diagramLocGestures().locomotiveGestureOnDiagram(java.awt.event.KeyEvent.VK_DELETE, false);
        }
        else
        {
            org.traincontrol.base.Locomotive train = model().getLocByName(ui().getAutonomySession().trains()
                .getLocomotiveNameAt(square));

            train.setPreferredSpeed(37);
            ui().recordInTheSetup(train, Collections.singletonMap("speed", 37));
        }
    }

    /**
     * Unload Autonomy with the configuration held: told once, and loaded again the trains stand where they stood; the
     * exit asks (OB-777).
     *
     * MUTATION: as above, and a train is back where it was saved.
     */
    @Test
    public void testUnloadLosesNoTrain() throws Exception
    {
        StandingTrain.aTrainAwayFromHome(ui());

        final Map<String, String> trains = trains();

        try (RandomAccessFile held = new RandomAccessFile(inTheSetup(CONFIGURATION), "r"))
        {
            try (Answering answering = Answering.start(m -> Answering.press(I18n.t("ui.ok"))))
            {
                Components.run(() -> ui().autonomyLifecycle().unloadAutonomy());
                Components.settle();
                Questions.awaitAnswered();
                assertEquals(answering.asked(), KEPT, "what was said");

                Components.run(() -> ui().getAutonomyViewerPanel().load("Main", false));
                Components.settle();
                Questions.awaitAnswered();
            }

            assertEquals(trains(), trains, "the trains once autonomy was loaded again");
            assertTheExitNames(atExit(held).get(0), CONFIGURATION);
        }
    }

    /**
     * A file let go before the setup is read again is written then, with no autonomy loaded either, and nothing is said
     * (OB-777).
     *
     * MUTATION: leave `saveQuietly` out of `resetAutonomySession`, and the setup is called not saved.
     */
    @Test
    public void testAFileLetGoAgainIsWrittenUnasked() throws Exception
    {
        final TileKey square = new TileKey(PAGE, 2, 1);

        Components.run(() -> ui().autonomyLifecycle().unloadAutonomy());

        try (RandomAccessFile held = new RandomAccessFile(inTheSetup(SETUP), "r"))
        {
            Components.run(() ->
            {
                ui().getAutonomySession().getStore().setTileLength(square, 7);
                assertFalse(ui().getAutonomySession().saveQuietly(), "precondition: the held setup was saved");
            });
        }

        assertEquals(refreshed(() -> { }), Collections.emptyList(), "what was said");
        assertEquals(atExit(null), Collections.emptyList(), "what the exit asked");

        restart.again();

        assertEquals(length(square), 7, "the length after a restart");
    }

    /**
     * A configuration made while the setup could not be saved is there once the setup is read again, and after a restart
     * (OB-777).
     *
     * MUTATION: in `AutonomyCompanionStore.load`, walk the folder's files alone, and it is gone.
     */
    @Test
    public void testAConfigurationMadeWhileHeldStays() throws Exception
    {
        try (RandomAccessFile held = new RandomAccessFile(inTheSetup(SETUP), "r"))
        {
            assertEquals(refreshed(() ->
            {
                ui().getAutonomySession().getStore().configurationFiles().createConfiguration("Day", "Main");
                assertFalse(ui().getAutonomySession().saveQuietly(), "precondition: the held setup was saved");
            }), KEPT, "what was said");

            assertFalse(inTheSetup("configuration-Day.json").exists(), "precondition: the new configuration has a file");
            assertTrue(configurations().contains("Day"), "gone once the setup was read again: " + configurations());
        }

        restart.again();

        assertTrue(configurations().contains("Day"), "gone after a restart: " + configurations());
    }

    /** Each action of the Autonomy menu that saves, and the configurations it leaves. */
    @DataProvider
    public Object[][] menuActions()
    {
        return java.util.stream.Stream.of("new/[Day, Main]", "rename/[Day]", "delete another/[Main]",
            "delete the one in use/[Day]", "load/[Main]", "import/[Day, Main]").map(row -> row.split("/")).toArray(Object[][]::new);
    }

    /**
     * An action of the Autonomy menu while the setup's file is held: told once, in the program's words, that the change is
     * kept, and it is there once the setup is read again (OB-804); the log names the file.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.save`, show the exception's own message, and all fail; say it in `delete`
     * for the one in use too, and that is told twice; leave out `wasRunning` there, and the deleted one stays in use.  In
     * `AutonomyLifecycle.resetAutonomySession`, log nothing, and the log names no file for that row.
     */
    @Test(dataProvider = "menuActions")
    public void testAMenuActionWhileHeldSaysTheChangeIsKept(String action, String left) throws Exception
    {
        final AutonomyConfigurationsPanel menu = Components.onTheEventThread(() -> ui().getAutonomyViewerPanel());
        final File exported = File.createTempFile("exported", ".json");
        final List<String> said = Collections.synchronizedList(new java.util.ArrayList<>());

        Components.run(() ->
        {
            Files.write(exported.toPath(), ui().getAutonomySession().getStore().bundles().exportBundle("Main").toString()
                .getBytes("UTF-8"));

            if (!action.startsWith("delete")) return;
            ui().getAutonomySession().getStore().configurationFiles().createConfiguration("Day", "Main");
            assertTrue(ui().getAutonomySession().saveQuietly(), "precondition: the second configuration was not saved");
        });

        final String deleted = action.equals("delete another") ? "Day" : "Main";
        final Map<String, Answering.Answer> answers = new TreeMap<>();
        answers.put(I18n.t("autosetup.ui.promptConfigurationName"), Answering.type("Day"));
        answers.put(I18n.t("autosetup.ui.promptImportName"), Answering.type("Day"));
        answers.put(I18n.t("autosetup.ui.promptWhichConfigurationToDelete"), Answering.type(deleted));
        answers.put(I18n.f("autosetup.ui.confirmDeleteConfiguration", deleted), Answering.press(I18n.t("ui.yes")));

        final int logged = LogTap.loggedEntries().size();

        try (RandomAccessFile held = new RandomAccessFile(inTheSetup(SETUP), "r"))
        {
            try (Answering answering = Answering.start(message ->
            {
                if (!answers.containsKey(message)) said.add(message);
                return answers.getOrDefault(message, Answering.press(I18n.t("ui.ok")));
            }).choosing(exported))
            {
                Components.run(() ->
                {
                    if (action.equals("new")) menu.newConfiguration();
                    else if (action.equals("rename")) menu.rename();
                    else if (action.equals("load")) menu.load("Main", true);
                    else if (action.equals("import")) menu.importConfiguration();
                    else menu.delete();
                });
                Components.settle();
                Questions.awaitAnswered();
            }

            assertEquals(said, KEPT, "what was said");
            assertTrue(LogTap.loggedEntries().stream().skip(logged).anyMatch(line -> line.contains(SETUP)), "the log names no file");
            if (action.equals("delete the one in use")) assertNull(ui().getActiveDiagramConfiguration(), "still in use");
            refreshed(() -> { });
            assertEquals(configurations().toString(), left, "once the setup was read again");
        }
        finally
        {
            exported.delete();
        }
    }

    /**
     * A layout's first setup, its folder blocked: said to be kept (OB-804), and there once the setup is read again; the
     * exit asks, and its Retry, the folder free, writes it for the next start (OB-817).
     *
     * MUTATION: in `AutonomyCompanionStore.exists`, ask for the file alone, and it is gone; in
     * `AutonomyConfigurationsPanel.initialize`, show the exception's own message, and what was said fails.
     */
    @Test
    public void testAFirstSetupThatCouldNotBeSavedStays() throws Exception
    {
        final File folder = inTheSetup("");

        refreshed(() ->
        {
            ui().autonomyLifecycle().unloadAutonomy();
            ui().getAutonomySession().getStore().configurationFiles().deleteEverything();
            assertTrue(!folder.exists() && folder.createNewFile(), "precondition: the setup's folder is not blocked");
        });
        assertEquals(configurations(), Collections.emptySet(), "precondition: the layout has a setup");

        // The name offered is taken
        final String first = I18n.f("autosetup.ui.defaultConfigurationName", 1);

        assertEquals(refreshed(() -> ui().getAutonomyViewerPanel().initialize()), java.util.Arrays.asList(
            I18n.t("autosetup.ui.promptConfigurationName"), KEPT.get(0), KEPT.get(0)), "what was said, there and once read again");
        assertEquals(configurations(), Collections.singleton(first), "once the setup was read again");

        final int[] asked = new int[1];

        try (Answering answering = Answering.start(message ->
        {
            if (++asked[0] == 1) assertTrue(folder.delete(), "the folder is still blocked");

            return Answering.press(I18n.t(asked[0] < 3 ? "ui.exitSaveRetry" : "ui.exitAnyway"));
        }))
        {
            Components.run(() -> ui().autonomyLifecycle().writeRenamesBeforeExit(ui(), true));
            Questions.awaitAnswered();
            assertEquals(answering.asked().size(), 1, "the exit asked " + answering.asked());
        }

        // As the next start reads it; a railway with no station does not load in one
        org.traincontrol.automationui.AutonomyCompanionStore next
            = new org.traincontrol.automationui.AutonomyCompanionStore(restart.getFolder());
        next.load();
        assertEquals(next.getConfigurationNames(), Collections.singletonList(first), "what the exit wrote");
    }

    /**
     * Another layout opened, and the first one's configuration then written by another computer: the exit leaves that file
     * as it is and says so once, and no file of either folder is asked about (OB-777).
     *
     * MUTATION: leave `letTheirFilesWin` out of `AutonomyCompanionStore.load`, and the exit writes over the file.
     */
    @Test
    public void testANewerFileIsNotWrittenOver() throws Exception
    {
        final File first = restart.getFolder(), configuration = inTheSetup(CONFIGURATION);

        final File second = Files.createTempDirectory("another-layout").toFile();

        support.Trees.copyForTheRun(support.Scenario.folderFor("live-snapshot"), second);

        // Held until the other layout is open
        try (RandomAccessFile held = edited(CONFIGURATION, false, () -> ui().movePage(1, null)); Answering answering = Answering.start(m -> Answering.press(I18n.t("ui.ok"))))
        {
            Components.run(() -> ui().openLayoutFolder(second));
            assertTrue(Components.waitFor(() -> second.getPath().equals(new File(ui().localLayoutPath()).getPath()), 30000),
                "precondition: the other layout did not open: " + ui().localLayoutPath());
            Components.settle();
            Questions.awaitAnswered();
        }

        JSONObject theirs = new JSONObject(new String(Files.readAllBytes(configuration.toPath()), "UTF-8"));
        theirs.put("fromTheOtherComputer", true);
        Files.write(configuration.toPath(), theirs.toString().getBytes("UTF-8"));

        assertEquals(atExit("ui.ok", null), Collections.singletonList(I18n.f("layout.ui.infoSetupChangedElsewhere",
            first.getPath())), "what the exit said");

        assertTrue(theirs.similar(new JSONObject(new String(Files.readAllBytes(configuration.toPath()), "UTF-8"))),
            "the newer file was written over");
    }

    /** A setup that stays write-protected does not keep TrainControl open: Exit Anyway goes on, asked once (OB-779). */
    @Test
    public void testAWriteProtectedSetupCanBeLeft() throws Exception
    {
        final File file = inTheSetup(CONFIGURATION);
        final byte[] written = Files.readAllBytes(file.toPath());

        StandingTrain.aTrainAwayFromHome(ui());

        assertTrue(file.setWritable(false), "precondition: the file could not be write-protected");

        try
        {
            List<String> asked = atExit("ui.exitAnyway", null);

            assertEquals(asked.size(), 1, "what the exit asked: " + asked);
            assertTheExitNames(asked.get(0), "ui.exitAllowThenRetry", CONFIGURATION);
            assertEquals(Files.readAllBytes(file.toPath()), written, "the write-protected file");
        }
        finally
        {
            file.setWritable(true);
        }
    }

    // ------------------------------------------------------------------------------------------------------------ helpers

    private static final List<String> KEPT = Collections.singletonList(I18n.t("layout.ui.infoSetupKeptUntilSaved"));

    private static void assertTheExitNames(String asked, String file)
    {
        assertTheExitNames(asked, "ui.exitCloseThenRetry", file);
    }

    private static void assertTheExitNames(String asked, String advice, String file)
    {
        assertTrue(asked.startsWith(I18n.t("ui.exitSetupNotWritten") + "  " + I18n.t(advice))
            && asked.contains(file), "the exit's question: " + asked);
    }

    private MarklinControlStation model()
    {
        return restart.getModel();
    }

    private TrainControlUI ui()
    {
        return (TrainControlUI) model().getGUI();
    }

    private File inTheSetup(String file)
    {
        return new File(restart.getFolder(), "config/autonomy/" + file);
    }

    /**
     * Presses a page edit's door and takes hold of `file` once its check has passed, or `first` where the door is past
     * it; returns the hold when the refresh is done, having seen the one message that says the setup is kept.  A question
     * for a name is answered `RENAMED`.
     */
    private RandomAccessFile edited(String file, boolean first, Runnable door) throws Exception
    {
        final RandomAccessFile[] held = new RandomAccessFile[1];
        final String kept = I18n.t("layout.ui.infoSetupKeptUntilSaved"), name = I18n.t("layout.ui.promptCombinedPageName");

        try (Answering answering = Answering.start(message -> message.startsWith(name) ? Answering.type(RENAMED)
            : Answering.press(I18n.t("ui.ok"))))
        {
            Components.run(() ->
            {
                if (first) held[0] = new RandomAccessFile(inTheSetup(file), "r");
                door.run();
                if (!first) held[0] = new RandomAccessFile(inTheSetup(file), "r");
            });

            assertTrue(Components.waitFor(() -> answering.asked().contains(kept), 30000), "the setup could not be saved, and"
                + " the user was told " + answering.asked());

            Questions.awaitAnswered();
            Components.settle();

            assertEquals(answering.asked().stream().filter(message -> !message.startsWith(name)).toArray(),
                new Object[] {kept}, "what was said");
        }

        return held[0];
    }

    /** Runs `edit`, then the editor's hand-over, which reads the pages and the setup again; what was said, each OK'd. */
    private List<String> refreshed(Components.Action edit) throws Exception
    {
        try (Answering answering = Answering.start(m -> Answering.press(I18n.t("ui.ok"))))
        {
            final CountDownLatch read = new CountDownLatch(1);

            Components.run(() ->
            {
                edit.run();
                ui().layoutEditingComplete(read::countDown);
            });

            assertTrue(read.await(30, TimeUnit.SECONDS), "the pages were not read again");
            Components.settle();
            Questions.awaitAnswered();
            Components.settle();

            return answering.asked();
        }
    }

    private Set<String> configurations()
    {
        return Components.onTheEventThread(() -> new java.util.TreeSet<>(ui().getAutonomySession().getStore()
            .getConfigurationNames()));
    }

    /** What the exit asks once it has saved what it could, answered Retry, `held` let go at the second question. */
    private List<String> atExit(RandomAccessFile held) throws Exception
    {
        return atExit("ui.exitSaveRetry", held);
    }

    private List<String> atExit(String answer, RandomAccessFile held) throws Exception
    {
        final int[] asked = new int[1];

        try (Answering answering = Answering.start(message ->
        {
            if (++asked[0] == 2) Components.run(held::close);

            return Answering.press(I18n.t(answer));
        }))
        {
            Components.run(() ->
            {
                // As the window's close box does
                support.Reflect.<String>call(TrainControlUI.class, ui(), "saveState", false);
                ui().autonomyLifecycle().writeRenamesBeforeExit(ui(), true);
            });
            Questions.awaitAnswered();

            return answering.asked();
        }
    }

    /** Which train stands where on the running railway, by name; a page's own name aside, which a rename changes. */
    private Map<String, String> trains()
    {
        return Components.onTheEventThread(() ->
        {
            Map<String, String> trains = new TreeMap<>();

            for (Point point : model().getAutoLayout().getPoints())
            {
                if (point.getCurrentLocomotive() != null) trains.put(point.getCurrentLocomotive().getName(),
                    point.getName().replace(RENAMED, PAGE));
            }

            return trains;
        });
    }

    /** All the window's setup holds. */
    private String setup()
    {
        return Components.onTheEventThread(() ->
        {
            JSONObject setup = ui().getAutonomySession().edits().snapshotSetup();

            return SetupDump.canonical(setup);
        });
    }

    private int length(TileKey square)
    {
        return Components.onTheEventThread(() -> ui().getAutonomySession().getStore().getTileLength(square));
    }

    private Set<String> excluded()
    {
        return Components.onTheEventThread(() -> ui().getAutonomySession().getStore().getExcludedPages());
    }
}
