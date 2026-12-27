package ui;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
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
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.BackupAction;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.Answering;
import support.Components;
import support.DiskState;
import support.EditorWindow;
import support.LogTap;
import support.MainWindow;
import support.Questions;
import support.Reflect;
import support.Restart;
import support.Settle;
import support.StandingTrain;

/**
 * Windows ends the session with TrainControl open: what closing the window saves is saved, with nothing asked (OB-843).
 *
 * On a copy of the frozen railway.  Java runs a shutdown hook then; `theSessionEnds` runs the window's own on the test's
 * thread, which is all Java does with it.
 */
public class testTheSessionsEndSavesWhatAClosingDoes
{
    private static final String DATABASE = MarklinControlStation.DATA_FILE_NAME;
    private static final String WINDOW = BackupAction.DATA_FILE_NAME;
    private static final String PLACES = "configuration-Main.json";
    private static final String SETUP = "setup.json";

    /** The hook's own limit, and some for a busy computer. */
    private static final long LIMIT_MS = 6000;

    private Restart restart;
    private Thread hook;

    /** The hook the window had as a simulation's, before it was shown as with a station. */
    private Thread ofTheSimulation;

    @BeforeMethod
    public void start() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the main window needs a display");

        restart = Restart.open(support.Scenario.folderFor("live-snapshot"));

        ofTheSimulation = MainWindow.sessionHook(ui());
        hook = MainWindow.shownAsWithAStation(ui());
        // Its switches answer as a simulation's again
        Reflect.set(MarklinControlStation.class, model(), "simulation", true);
    }

    @AfterMethod(alwaysRun = true)
    public void close() throws Exception
    {
        try
        {
            EditorWindow.closeAll();
            Questions.closeAll();
        }
        finally
        {
            if (restart != null) restart.close();

            restart = null;
        }
    }

    /**
     * The locomotives, the keys and the trains' places are written as the close writes them.
     *
     * MUTATION: in `TrainControlUI.saveAsTheSessionEnds`, leave out any one of the three saves.
     */
    @Test
    public void testTheSameIsSavedAsAtAClosing() throws Exception
    {
        final Map<String, String> before = files();

        changeEverything();

        assertEquals(theSessionEnds(), Collections.emptyList(), "asked at the session's end");

        final Map<String, String> saved = files();

        assertEquals(changed(before, saved), names(DATABASE, WINDOW, PLACES), "the files the session's end wrote");
        assertEquals(trainsOnDisk(), trains(), "the trains' places on disk");

        Components.run(() ->
        {
            model().saveState(false);
            MainWindow.call(ui(), "saveState", false);
        });

        assertEquals(changed(saved, files()), names(), "a close writes these otherwise");
    }

    /**
     * Java knows the hook from the window's first showing until it closes, and it then saves nothing: an exit is a
     * session's end too, and the closing has saved.  A simulation's window has none.
     *
     * MUTATION: in `dispose`, leave out `saveIfTheSessionEnds(false)`; or in `saveIfTheSessionEnds`, leave out either
     * `Runtime` call, or the question about a simulation; or in `display`, put none in.
     */
    @Test
    public void testAClosedWindowSavesNoMore() throws Exception
    {
        assertNull(ofTheSimulation, "a simulation's window saves at the session's end");
        assertNotNull(hook, "the window shown put no hook in");
        assertTrue(Runtime.getRuntime().removeShutdownHook(hook), "Java does not know the hook");
        Runtime.getRuntime().addShutdownHook(hook);

        Components.run(ui()::dispose);
        assertFalse(Runtime.getRuntime().removeShutdownHook(hook), "Java still runs a closed window's hook");

        final Map<String, String> before = files();

        model().newMM2Locomotive("OB843 since", 72);
        theSessionEnds();

        assertEquals(changed(before, files()), names(), "written for a closed window");
    }

    /**
     * An editor open with unsaved edits: neither they nor the note that takes them back are touched; the rest is saved.
     *
     * MUTATION: in `saveAsTheSessionEnds`, leave out the question about an editor.
     */
    @Test
    public void testAnOpenEditorsWorkIsNotWritten() throws Exception
    {
        SwingUtilities.invokeLater(() -> ui().editorWindows().openAutonomyEditorOnPage("1 - Main"));
        assertTrue(Components.waitFor(() -> EditorWindow.editorOn("1 - Main") != null
            && EditorWindow.editorOn("1 - Main").isShowing(), 60000), "precondition: the autonomy editor did not open");
        Components.settle();

        final Map<String, String> before = files();

        assertTrue(before.containsKey("setup-before-edit.json"), "precondition: the editor left no note: " + before.keySet());

        Components.run(() -> ui().getAutonomySession().stations().setPointNumber(
            ui().getAutonomySession().trains().placementsAutonomyWillWrite().keySet().iterator().next(), "priority", 77, 0));
        changeEverything();

        assertEquals(theSessionEnds(), Collections.emptyList(), "asked at the session's end");
        assertEquals(changed(before, files()), names(DATABASE, WINDOW), "the files the session's end wrote");
    }

    /**
     * A train under way is written on the last point it is known to have reached, the standing ones where they stand; the
     * railway is sent nothing, and the run goes on.
     *
     * MUTATION: in `saveAsTheSessionEnds`, fold as at a close (`captureRunningLayout()`), and nothing is written.
     */
    @Test
    public void testATrainUnderWayIsWrittenWhereItIsKept() throws Exception
    {
        StandingTrain.aTrainAwayFromHome(ui());

        final Map<String, String> atRest = trains();
        final Layout railway = model().getAutoLayout();
        final List<Object> sent = Collections.synchronizedList(new ArrayList<>());

        assertFalse(atRest.equals(trainsOnDisk()), "precondition: the file has the trains where they stand");

        try
        {
            final String train = (String) StandingTrain.dispatchATrain(ui(), null)[0];

            model().setSentMessageObserver(sent::add);
            assertEquals(theSessionEnds(), Collections.emptyList(), "asked at the session's end");
            model().setSentMessageObserver(null);

            final Point known = railway.standingTrains().getLastPointsReached().get(model().getLocByName(train));

            assertEquals(sent, Collections.emptyList(), "sent to the railway");
            assertTrue(railway.getActiveLocomotives().containsKey(model().getLocByName(train)), train + " was stopped");

            atRest.put(train, known.getSquare());
            assertEquals(trainsOnDisk(), atRest, "the trains' places on disk, " + train + " under way");
        }
        finally
        {
            model().setSentMessageObserver(null);
            railway.stopEveryTrainWhereItIs();
            Settle.idle(railway, 30000);
        }
    }

    /**
     * Another configuration chosen while a program holds the setup file: ended under the message that says so, each
     * configuration's file keeps its own trains.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.loadPrepared`, set the active configuration after the save, and Main's
     * file has Other's trains.
     */
    @Test
    public void testUnderALoadsMessageEachConfigurationKeepsItsTrains() throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new SkipException("only Windows holds a file");

        final AutonomySession session = ui().getAutonomySession();

        Components.run(() ->
        {
            ui().captureRunningLayout();
            session.getStore().configurationFiles().createConfiguration("Other", "Main");
            session.save();
        });

        final Map<String, String> inOther = trains();

        StandingTrain.aTrainAwayFromHome(ui());

        final Map<String, String> inMain = trains();

        try (RandomAccessFile holding = new RandomAccessFile(at(SETUP), "r"))
        {
            SwingUtilities.invokeLater(() -> ui().getAutonomyViewerPanel().load("Other", true));

            final JOptionPane said = Questions.awaitPane(null, 30000);

            assertTrue(said != null && String.valueOf(said.getMessage()).contains(SETUP), "precondition: no message about "
                + SETUP + ": " + (said == null ? null : said.getMessage()));
        }

        hook.run();

        assertEquals(trainsOnDisk(PLACES), inMain, "the trains' places in Main's file");
        assertEquals(trainsOnDisk("configuration-Other.json"), inOther, "the trains' places in Other's file");
    }

    /**
     * An old autonomy.json imported into the configuration in use, ended under the import's summary: the setup stays as
     * the import saved it, not as the railway from before it.
     *
     * MUTATION: in `saveAsTheSessionEnds`, leave out the question about `isImporting`.
     */
    @Test
    public void testAnImportIsNotUndoneUnderItsSummary() throws Exception
    {
        final String imported = I18n.f("autosetup.ui.infoLegacyImportedInto", "Main");
        final AtomicReference<Set<String>> wrote = new AtomicReference<>();

        try (Answering answering = Answering.start(message ->
        {
            if (message.equals(I18n.t("autosetup.ui.promptImportName"))) return Answering.type("Main");

            if (message.contains(imported)) wrote.set(writtenByTheHook());

            return Answering.pressAt(0);
        }).choosing(new File("test/autonomy_formats/autonomy-2.7.4c.json")))
        {
            SwingUtilities.invokeAndWait(() -> ui().getAutonomyViewerPanel().importConfiguration());

            assertNotNull(wrote.get(), "precondition: the import did not say what it did: " + answering.asked());
            assertTrue(Collections.disjoint(wrote.get(), names(PLACES, SETUP)), "the session's end wrote " + wrote.get());
            assertFalse(ui().autonomyLifecycle().run().isImporting(), "an import still under way after its load");
        }
    }

    /**
     * A file imported under another name, ended under "Imported.": the configuration in use has its trains saved.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.importConfiguration`, set `importing` for every import.
     */
    @Test
    public void testTheOneInUseIsSavedUnderAnotherImportsMessage() throws Exception
    {
        final File exported = File.createTempFile("exported", ".json");
        final AtomicReference<Set<String>> wrote = new AtomicReference<>();

        try
        {
            Components.run(() -> Files.write(exported.toPath(), ui().getAutonomySession().getStore().bundles()
                .exportBundle("Main").toString().getBytes("UTF-8")));
            StandingTrain.aTrainAwayFromHome(ui());

            final Map<String, String> places = trains();

            assertFalse(places.equals(trainsOnDisk()), "precondition: the file has the trains where they stand");

            try (Answering answering = Answering.start(message ->
            {
                if (message.equals(I18n.t("autosetup.ui.promptImportName"))) return Answering.type("Other");

                if (LogTap.says(message, "autosetup.ui.infoImported")) wrote.set(writtenByTheHook());

                return Answering.pressAt(0);
            }).choosing(exported))
            {
                SwingUtilities.invokeAndWait(() -> ui().getAutonomyViewerPanel().importConfiguration());

                assertNotNull(wrote.get(), "precondition: the import did not say it was done: " + answering.asked());
            }

            assertTrue(wrote.get().contains(PLACES), "the session's end wrote " + wrote.get());
            assertEquals(trainsOnDisk(), places, "the trains' places in Main's file");
        }
        finally
        {
            exported.delete();
        }
    }

    private Set<String> writtenByTheHook()
    {
        try
        {
            final Map<String, String> before = files();

            hook.run();

            return changed(before, files());
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }

    /**
     * While the pages are read again after an edit, the railway is the one from before it: the setup is left as it is.
     *
     * MUTATION: in `saveAsTheSessionEnds`, leave out the question about `refreshesUnderWay`.
     */
    @Test
    public void testTheSetupIsLeftWhileTheDiagramIsReadAgain() throws Exception
    {
        final Map<String, String> before = files();

        changeEverything();
        Components.run(() -> ui().countRefresh(1));

        try
        {
            assertEquals(theSessionEnds(), Collections.emptyList(), "asked at the session's end");
            assertEquals(changed(before, files()), names(DATABASE, WINDOW), "the files the session's end wrote");
        }
        finally
        {
            Components.run(() -> ui().countRefresh(-1));
        }
    }

    /**
     * A program's priority not saved yet, with a page of the setup not loaded: saved and built, and what that load would
     * show as a message goes to the log.
     *
     * MUTATION: in `saveAsTheSessionEnds`, leave out `setSavingOnTheWayOut(true)`, and it is shown.
     */
    @Test
    public void testAProgramsUnsavedWriteIsSavedWithoutAMessage() throws Exception
    {
        final AutonomySetup.Station station = model().getAutonomySetup().station("BottomMainC");
        final int raised = station.getPriority() + 6;
        @SuppressWarnings("unchecked")
        final Map<String, String> pages = (Map<String, String>) Reflect.get(AutonomyCompanionStore.class,
            ui().getAutonomySession().getStore(), "pageNamesWhenWritten");

        pages.put("OB843", "OB843 page not loaded");
        station.setPriority(raised);
        LogTap.listen();

        assertEquals(theSessionEnds(), Collections.emptyList(), "shown at the session's end");
        assertTrue(LogTap.logged().contains("OB843 page not loaded"), "the log does not name the page: " + LogTap.logged());
        assertTrue(DiskState.text(at(PLACES)).replace(" ", "").contains("\"priority\":" + raised), "the priority is not saved");
    }

    @DataProvider
    public Object[][] held()
    {
        return new Object[][] {{DATABASE, names(WINDOW, PLACES)}, {WINDOW, names(DATABASE, PLACES)},
            {PLACES, names(DATABASE, WINDOW)}, {SETUP, names(DATABASE, WINDOW)}};
    }

    /**
     * A file another program holds is neither waited for nor asked about; it stays whole as it was, the log names it, and
     * the others are written.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, leave out the return for a null `c`, and it is asked about.
     */
    @Test(dataProvider = "held")
    public void testAHeldFileIsPassedBy(String file, Set<String> others) throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new SkipException("only Windows holds a file");

        Components.run(() -> ui().captureRunningLayout());
        Components.run(() ->
        {
            model().saveState(false);
            MainWindow.call(ui(), "saveState", false);
        });

        final Map<String, String> before = files();

        changeEverything();
        LogTap.listen();

        final List<String> asked = new ArrayList<>();

        try (RandomAccessFile holding = new RandomAccessFile(at(file), "r"))
        {
            assertTrue(millis(() -> asked.addAll(theSessionEnds())) < LIMIT_MS, "it waited for " + file);
        }

        assertEquals(asked, Collections.emptyList(), "asked at the session's end");
        assertEquals(changed(before, files()), others, "the files written while " + file + " is held");
        assertTrue(LogTap.logged().contains(file), "the log does not name " + file + ": " + LogTap.logged());
    }

    /**
     * An event thread that does not answer, as one Java's own end caught in a paint, keeps nothing from being saved; nor
     * does a question on the screen.
     *
     * MUTATION: in `saveAsTheSessionEnds`, give up once the event thread has not answered.
     */
    @Test
    public void testABusyEventThreadKeepsNothingFromBeingSaved() throws Exception
    {
        final Map<String, String> before = files();

        changeEverything();

        final CountDownLatch busy = new CountDownLatch(1);

        SwingUtilities.invokeLater(() -> await(busy));

        try
        {
            assertTrue(millis(hook) < LIMIT_MS, "the end waited for it");
            assertEquals(changed(before, files()), names(DATABASE, WINDOW, PLACES), "written past a busy event thread");
        }
        finally
        {
            busy.countDown();
        }

        Components.settle();
        model().newMM2Locomotive("OB843 behind a question", 73);

        final Map<String, String> then = files();

        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(ui(), "OB-843"));
        assertNotNull(Questions.awaitPane(null, 10000), "precondition: no question on the screen");
        hook.run();
        assertEquals(changed(then, files()), names(DATABASE), "written behind a question");
    }

    /**
     * A railway a dispatch holds for long is given up on at the limit: the trains' places stay as they were, the rest is
     * saved.
     *
     * MUTATION: in `saveAsTheSessionEnds`, wait for the save with no limit.
     */
    @Test
    public void testTheEndIsNotHeldPastTheLimit() throws Exception
    {
        final Map<String, String> before = files();

        changeEverything();

        final Layout railway = model().getAutoLayout();
        final CountDownLatch held = new CountDownLatch(1), over = new CountDownLatch(1);
        final Thread holder = new Thread(() ->
        {
            synchronized (railway)
            {
                held.countDown();
                await(over);
            }
        });

        holder.start();
        await(held);

        try
        {
            assertTrue(millis(hook) < LIMIT_MS, "the end waited for the railway");
            assertEquals(changed(before, files()), names(DATABASE, WINDOW), "written while the railway is held");
        }
        finally
        {
            over.countDown();
            holder.join(10000);
        }
    }

    /** Waits, a while at most. */
    private static void await(CountDownLatch latch)
    {
        try
        {
            latch.await(20, TimeUnit.SECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /** How long this took, run here. */
    private static long millis(Runnable run)
    {
        final long began = System.nanoTime();

        run.run();

        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began);
    }

    /** A new locomotive, another name for a page of keys, and a train on another station. */
    private void changeEverything() throws Exception
    {
        model().newMM2Locomotive("OB843 new", 71);
        MainWindow.nameThePage(ui(), 1, "OB843 keys");
        StandingTrain.aTrainAwayFromHome(ui());
    }

    /** Runs the hook as Java does, and gives what was asked meanwhile. */
    private List<String> theSessionEnds()
    {
        try (Answering answering = Answering.start(m -> Answering.pressAt(1)))
        {
            hook.run();
            Components.settle();

            return answering.asked();
        }
    }

    /** What a close writes, by name: the two data files and the setup. */
    private Map<String, String> files() throws Exception
    {
        final Map<String, String> files = new TreeMap<>(DiskState.setup(restart.getFolder()));

        for (String name : new String[] {DATABASE, WINDOW})
        {
            if (at(name).isFile()) files.put(name, Base64.getEncoder().encodeToString(Files.readAllBytes(at(name).toPath())));
        }

        return files;
    }

    private File at(String file)
    {
        return file.endsWith(".json") ? new File(restart.getFolder(), "config/autonomy/" + file) : new File(Util.dataPath(file));
    }

    private static Set<String> changed(Map<String, String> before, Map<String, String> after)
    {
        final Set<String> changed = new TreeSet<>(before.keySet());

        changed.addAll(after.keySet());
        changed.removeIf(file -> String.valueOf(before.get(file)).equals(after.get(file)));

        return changed;
    }

    private static Set<String> names(String... files)
    {
        return new TreeSet<>(java.util.Arrays.asList(files));
    }

    /** Where each train stands on the railway, by name. */
    private Map<String, String> trains()
    {
        return Components.onTheEventThread(() ->
        {
            final Map<String, String> trains = new TreeMap<>();

            for (Point point : model().getAutoLayout().getPoints())
            {
                final Locomotive train = point.getCurrentLocomotive();

                if (train != null) trains.put(train.getName(), point.getSquare());
            }

            return trains;
        });
    }

    private Map<String, String> trainsOnDisk() throws Exception
    {
        return trainsOnDisk(PLACES);
    }

    private Map<String, String> trainsOnDisk(String file) throws Exception
    {
        final JSONObject points = DiskState.json(at(file)).getJSONObject("points");
        final Map<String, String> trains = new TreeMap<>();

        for (String square : points.keySet())
        {
            if (points.getJSONObject(square).has("loc"))
                trains.put(points.getJSONObject(square).getJSONObject("loc").getString("name"), square);
        }

        return trains;
    }

    private MarklinControlStation model()
    {
        return restart.getModel();
    }

    private TrainControlUI ui()
    {
        return (TrainControlUI) restart.getModel().getGUI();
    }
}
