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
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Questions;
import support.Restart;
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
     * MUTATION: leave `keepUnsaved` out of `LayoutFileActions.refreshAfterAPageEdit`, and the trains are gone after the
     * refresh; leave `unsavedFiles` out of `AutonomyLifecycle.writeRenamesBeforeExit`, and the exit asks nothing; leave
     * the message out of `refreshAfterAPageEdit`, and nothing is said; leave `unsaved.remove` out of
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
     * leave `keepUnsaved` out of `AutonomyLifecycle.resetAutonomySession`, and the length is the old one.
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
            final CountDownLatch read = new CountDownLatch(1);

            Components.run(() ->
            {
                ui().getAutonomySession().getStore().setTileLength(square, 3);
                ui().layoutEditingComplete(read::countDown);
            });

            assertTrue(read.await(30, TimeUnit.SECONDS), "the pages were not read again");
            Components.settle();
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
     * MUTATION: make `refreshAfterAPageEdit` `layoutEditingComplete` in `deleteConfirmedPage`, and the page is back.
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
     * MUTATION: make `refreshAfterAPageEdit` `layoutEditingComplete` in `runPageEdit`, and it is back where it was saved.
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
            assertTheExitNames(asked.get(0), CONFIGURATION);
            assertEquals(Files.readAllBytes(file.toPath()), written, "the write-protected file");
        }
        finally
        {
            file.setWritable(true);
        }
    }

    // ------------------------------------------------------------------------------------------------------------ helpers

    private static void assertTheExitNames(String asked, String file)
    {
        assertTrue(asked.startsWith(I18n.t("ui.exitSetupNotWritten") + "  " + I18n.t("ui.exitCloseThenRetry"))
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
