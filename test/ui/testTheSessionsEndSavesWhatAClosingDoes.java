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
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.BackupAction;
import org.traincontrol.marklin.MarklinControlStation;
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

    /** What the hook gives the event thread, and some for a busy computer. */
    private static final long LIMIT_MS = 6000;

    private Restart restart;
    private Thread hook;

    @BeforeMethod
    public void start() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the main window needs a display");

        restart = Restart.open(support.Scenario.folderFor("live-snapshot"));

        assertNull(MainWindow.sessionHook(ui()), "a simulation's window saves at the session's end");

        hook = MainWindow.shownAsWithAStation(ui());
        // Its switches answer as a simulation's again
        Reflect.set(MarklinControlStation.class, model(), "simulation", true);
        assertNotNull(hook, "the window shown put no hook in");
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
     * session's end too, and the closing has saved.
     *
     * MUTATION: in `dispose`, leave out `saveIfTheSessionEnds(false)`; or in `saveIfTheSessionEnds`, leave out either
     * `Runtime` call, or the question about a simulation.
     */
    @Test
    public void testAClosedWindowSavesNoMore() throws Exception
    {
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

        final long began = System.nanoTime();

        try (RandomAccessFile holding = new RandomAccessFile(at(file), "r"))
        {
            assertEquals(theSessionEnds(), Collections.emptyList(), "asked at the session's end");
        }

        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began) < LIMIT_MS, "it waited for " + file);
        assertEquals(changed(before, files()), others, "the files written while " + file + " is held");
        assertTrue(LogTap.logged().contains(file), "the log does not name " + file + ": " + LogTap.logged());
    }

    /**
     * An event thread that does not answer is given up on after the limit, with nothing written; a question on the screen
     * does not keep it from answering.
     *
     * MUTATION: in `saveAsTheSessionEnds`, wait with no limit, and the end never comes.
     */
    @Test(timeOut = 120000)
    public void testAnEventThreadThatDoesNotAnswerIsGivenUpOn() throws Exception
    {
        final Map<String, String> before = files();

        changeEverything();

        final CountDownLatch busy = new CountDownLatch(1);

        SwingUtilities.invokeLater(() ->
        {
            try
            {
                busy.await(60, TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });

        try
        {
            final long began = System.nanoTime();

            hook.run();

            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began) < LIMIT_MS, "the end waited for it");
            assertEquals(changed(before, files()), names(), "written past a busy event thread");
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
        final JSONObject points = DiskState.json(at(PLACES)).getJSONObject("points");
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
