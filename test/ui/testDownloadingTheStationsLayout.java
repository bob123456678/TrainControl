package ui;

import java.awt.Container;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutFileActions;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.DiskState;
import support.Display;
import support.EditorWindow;
import support.MainWindow;
import support.PageWindow;
import support.Reflect;
import support.Settle;
import support.SettingsWindow;
import support.StandInStation;
import support.StationRig;
import support.Trees;

/**
 * Layouts &gt; Download Central Station Layout Files, pressed in a window started on a stand-in CS3's layout (the pages
 * of `test/cs3_v261`): the copy is then the layout in use, as Open Layout would leave it.  And what a Sync does with
 * that layout, or with a folder of this computer's, when its pages change or will not read.
 */
public class testDownloadingTheStationsLayout
{
    private static final File TEST_LAYOUT = new File("test/test_layout");

    private static final String INDEX = "/config/gleisbild.cs2", PAGES = "/config/gleisbilder/";

    /** A page index before its pages. */
    private static final String INDEX_HEAD = "[gleisbild]\nversion\n .major=1\ngroesse\n .width=28\n";

    private static final String WONT_OPEN = I18n.t("layout.ui.errorInvalidPathOrCorruptData");
    private static final String CHOOSE = I18n.t("layout.ui.infoChooseFolderForCentralStationDownload");
    private static final String NOTHING_DIFFERS = I18n.t("ui.infoSyncNothingDiffers");

    private File root;
    private StationRig rig;
    private TrainControlUI ui;

    /** How many page requests from now get a page with a square no parser can place, so the copy will not open. */
    private final AtomicInteger unreadablePages = new AtomicInteger();

    @BeforeMethod
    public void openOnTheStation() throws Exception
    {
        Display.needed("the door is a menu item of the main window");

        root = Files.createTempDirectory("tc-download-door").toFile();

        BiFunction<String, Integer, byte[]> cs3 = StandInStation.cs3("260", null);

        rig = new StationRig(root, (path, n) ->
        {
            byte[] page = cs3.apply(path, n);

            return page != null && path.startsWith(PAGES) && unreadablePages.getAndDecrement() > 0
                ? bytes(new String(page, StandardCharsets.UTF_8) + "element\n .id=0xZZ\n .typ=gerade\n") : page;
        }, true, true);

        ui = rig.ui();

        assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().isEmpty(), 30000),
            "precondition: the window did not read the station's pages");
        Components.settle();
        assertTrue(ui.isRemoteLayout(), "precondition: the window is not on the station's layout");
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws Exception
    {
        try
        {
            EditorWindow.closeAll();

            if (ui != null) Components.run(ui::dispose);
        }
        finally
        {
            if (rig != null) rig.close();
            Trees.delete(root);
        }
    }

    /**
     * After the download the Autonomy menu offers autonomy on the copy, not "Autonomy needs a layout stored on this
     * computer", which the window said until a restart; and a folder holding no layout is not asked about.
     *
     * MUTATION: put back the door's own sequence (`syncWithCS2`, `repaintLayout`) in place of `openLayoutFolder`, and the
     * menu still says autonomy needs a layout on this computer.
     */
    @Test(timeOut = 120000)
    public void testAfterTheDownloadAutonomyCanBeSetUpOnTheCopy() throws Exception
    {
        final File into = aFolder("copy");

        assertTrue(needsALocalLayout(),
            "precondition: on the station's layout the Autonomy menu does not say it needs a"
            + " local layout: " + MainWindow.autonomyBody(ui));

        try (Answering answering = pressDownload(into, message -> Answering.pressAt(0)))
        {
            awaitComplete(answering, into);
            Components.settle();

            assertTrue(!ui.isRemoteLayout(), "the copy is not the layout in use");
            assertFalse(needsALocalLayout(),
                "after the download the Autonomy menu still says autonomy needs a layout on"
                + " this computer: " + MainWindow.autonomyBody(ui));
            assertTrue(answering.asked().size() == 2, "the download asked more than its two notices: "
                + answering.asked());
        }
    }

    /**
     * While the station is slow to send its pages, the window still answers and shows the busy sign, rather than
     * freezing until the last page arrives; and the copy then opens.
     *
     * MUTATION: run `downloadLayout` on the event thread in `LayoutFileActions.downloadAndOpen` (the work half's body
     * moved into `whenDone`), and the window does not answer while the page is held.
     */
    @Test(timeOut = 120000)
    public void testTheWindowAnswersWhileTheStationIsSlow() throws Exception
    {
        final File into = aFolder("slow");

        rig.station.hold(PAGES);

        try (Answering answering = pressDownload(into, message -> Answering.pressAt(0)))
        {
            boolean answered;
            boolean spinner;

            try
            {
                assertTrue(rig.station.awaitHeld(), "the download never asked the station for a page: "
                    + answering.asked());

                CountDownLatch turn = new CountDownLatch(1);

                SwingUtilities.invokeLater(turn::countDown);
                answered = turn.await(3, TimeUnit.SECONDS);
                spinner = Components.waitFor(() -> StationRig.busyWindow() != null, 3000);
            }
            finally
            {
                rig.station.release();
            }

            awaitComplete(answering, into);
            assertTrue(answered, "the window froze while the station took its time sending a page");
            assertTrue(spinner, "nothing showed the download was under way while the station was slow");
            assertTrue(!ui.isRemoteLayout(), "the copy is not the layout in use after a slow download");
        }
    }

    /**
     * A second press while a download is under way says one is already running, and starts no second download: no
     * second folder chooser, one copy.
     *
     * MUTATION: drop the `downloading.compareAndSet` refusal from `LayoutFileActions.downloadCSLayoutMenuItemActionPerformed`,
     * and the second press asks for a folder again.
     */
    @Test(timeOut = 120000)
    public void testASecondPressWhileOneRunsIsRefused() throws Exception
    {
        final File into = aFolder("twice");
        final String already = I18n.t("layout.ui.infoDownloadAlreadyRunning");

        rig.station.hold(PAGES);

        try (Answering answering = pressDownload(into, message -> Answering.pressAt(0)))
        {
            try
            {
                assertTrue(rig.station.awaitHeld(), "the download never asked the station for a page: "
                    + answering.asked());
                SwingUtilities.invokeLater(this::fireDownload);
                Components.waitFor(() -> answering.asked().contains(already), 5000);
            }
            finally
            {
                rig.station.release();
            }

            awaitComplete(answering, into);

            // Room for a second download to show itself, had one started
            Components.waitFor(() -> Collections.frequency(answering.asked(), CHOOSE) > 1, 2000);

            List<String> asked = answering.asked();

            assertTrue(asked.contains(already), "a second press while a download ran was not told one is under way: "
                + asked);
            assertTrue(Collections.frequency(asked, CHOOSE) <= 1, "a second press while a download ran"
                + " asked for a folder again: " + asked);
        }
    }

    /**
     * A folder that already holds a layout is asked about before anything is fetched or written: Cancel leaves its
     * files and the station's layout in use as they were, and fetches nothing; Replace downloads over it.
     *
     * MUTATION: make `LayoutFileActions.replaceIfAsked` return true at once, and the folder is overwritten unasked.
     */
    @Test(timeOut = 120000)
    public void testAFolderHoldingALayoutIsAskedAboutFirst() throws Exception
    {
        final byte[] mine = bytes("[gleisbild]\nversion\n .major=1\n");
        final File into = StationRig.folderWithTheIndex(new String(mine, StandardCharsets.UTF_8));
        final File index = new File(into, "config/gleisbild.cs2");
        final String question = I18n.f("layout.ui.confirmReplaceLayoutInFolder", into.getAbsolutePath());

        rig.station.forget();

        try (Answering answering = pressDownload(into, message -> question.equals(message)
            ? Answering.press(I18n.t("ui.cancel")) : Answering.pressAt(0)))
        {
            settledOn(answering, question, into);

            assertTrue(answering.asked().contains(question), "a folder holding a layout was not asked about: "
                + answering.asked());
            assertFalse(answering.asked().contains(completeFor(into)), "Cancel still downloaded: " + answering.asked());
            assertTrue(Arrays.equals(Files.readAllBytes(index.toPath()), mine),
                "Cancel left the folder's layout changed");
            assertTrue(rig.station.requests(INDEX) == 0, "the station's layout was fetched though"
                + " the question was answered Cancel: " + rig.station.log());
            assertTrue(ui.isRemoteLayout(), "Cancel left the station's layout");
        }

        try (Answering answering = pressDownload(into, message -> question.equals(message)
            ? Answering.press(I18n.t("layout.ui.replace")) : Answering.pressAt(0)))
        {
            awaitComplete(answering, into);
            assertFalse(Arrays.equals(Files.readAllBytes(index.toPath()), mine),
                "Replace left the folder's old layout");
            assertTrue(!ui.isRemoteLayout(), "the copy is not the layout in use after Replace");
        }
        finally
        {
            Trees.delete(into);
        }
    }

    /**
     * A copy whose opening sync is canceled says that the layout was not switched and where the copy is saved, not
     * "Download complete".
     *
     * MUTATION: in `LayoutFileActions.downloadAndOpen`, call `openLayoutFolder(File)`, and the folder is not named.
     */
    @Test(timeOut = 120000)
    public void testACanceledOpenOfTheCopySaysWhereItIsSaved() throws Exception
    {
        final File into = aFolder("canceled");
        final String said = I18n.f("layout.ui.errorNotSwitchedCopySavedIn", into.getAbsolutePath());

        // Only a sync asks for the device file, so the download itself goes through
        rig.station.hold("/config/geraet.vrs");

        try (Answering answering = pressDownload(into, message -> Answering.pressAt(0)))
        {
            assertTrue(rig.station.awaitHeld(), "the copy's open never asked the station: " + answering.asked());

            assertTrue(Components.waitFor(() -> cancelOnScreen() != null && cancelOnScreen().isEnabled(), 10000),
                "the open's sync offers no Cancel");
            Components.press(cancelOnScreen());
            settledOn(answering, said, into);

            assertTrue(answering.asked().contains(said) && !answering.asked().contains(completeFor(into)),
                "a canceled open did not say where the copy is saved: " + answering.asked());
        }
        finally
        {
            rig.station.release();
        }
    }

    /**
     * A copy that downloads but will not open says why and not "Download complete", and leaves the window as it was:
     * on the station's layout, with the source a later switch compares with unchanged.
     *
     * MUTATION: show "Download complete" in `LayoutFileActions.downloadAndOpen` whatever `openLayoutFolder` answers, and
     * it is said after the failure.
     */
    @Test(timeOut = 120000)
    public void testACopyThatWillNotOpenIsNotCalledComplete() throws Exception
    {
        final File into = aFolder("unreadable");
        final Object sourceWas = MainWindow.<Object>part(ui, "railwaySource");

        // Every page of the download; the station's own pages read well again after it
        unreadablePages.set(rig.model.getLayoutList().size());

        try (Answering answering = pressDownload(into, message -> Answering.pressAt(0)))
        {
            settledOn(answering, WONT_OPEN, into);

            assertTrue(answering.asked().contains(WONT_OPEN), "a copy that would not open was not said to: "
                + answering.asked());
            assertFalse(answering.asked().contains(completeFor(into)),
                "a copy that would not open was called complete: " + answering.asked());
            assertTrue(ui.isRemoteLayout(), "the window left the station's layout for a copy that would not open");
            assertTrue(Objects.equals(MainWindow.<Object>part(ui, "railwaySource"), sourceWas),
                "a copy that would not open became the source a later switch compares with");
        }
        finally
        {
            unreadablePages.set(0);
        }
    }

    /**
     * Download, and Open Layout, from the station's layout with a page window open, of a page index that is empty and
     * of one that is text naming no page: each says the copy or folder will not open and changes nothing
     * (`StationRig.everythingAbout`).
     *
     * MUTATION: in `CS2File.opensAsALayout`, ask `readNoPage` alone again, and the window leaves the station's layout.
     */
    @Test(timeOut = 240000)
    public void testAnIndexNamingNoPageIsRefusedAndNothingChanges() throws Exception
    {
        PageWindow.open(ui);

        for (String index : StationRig.INDEXES_WITH_NO_PAGE)
        {
            final File into = aFolder("index" + index.length());
            final String was = StationRig.everythingAbout(ui);

            rig.station.instead.put(INDEX, bytes(index));

            try (Answering answering = pressDownload(into, message -> Answering.pressAt(0)))
            {
                settledOn(answering, WONT_OPEN, into);
                assertTrue(answering.asked().contains(WONT_OPEN) && !answering.asked().contains(completeFor(into)),
                    "a download of an index of '" + index + "' was not said to fail: " + answering.asked());
            }
            finally
            {
                rig.station.instead.clear();
            }

            assertEquals(StationRig.everythingAbout(ui), was, "a download of an index of '" + index + "' changed it");

            File folder = StationRig.folderWithTheIndex(index);

            try
            {
                assertTrue(StationRig.openLayout(ui, folder).contains(WONT_OPEN), "Open Layout did not refuse"
                    + " an index of '" + index + "'");
                assertEquals(StationRig.everythingAbout(ui), was, "Open Layout on an index of '" + index
                    + "' changed it");
            }
            finally
            {
                Trees.delete(folder);
            }
        }
    }

    /**
     * Open Layout on a folder that then fails in the sync's read, with a station that answers: the layout in use stays,
     * from the station's layout and from a folder of this computer's, with its sensors' states, and the log does not
     * say a Sync would read the folder that failed, also when that folder was read before (FR-245).
     *
     * MUTATION: in `MarklinControlStation.syncLayoutsFromConfiguredSource`, fall back to the station's pages while a
     * layout is in use, and the sensors only the folder draws come back clear; or in
     * `MarklinControlStation.clearLayouts`, leave out clearing `layoutFolderRead`, and the log says it.
     */
    @Test(timeOut = 240000)
    public void testAFolderThatFailsInTheSyncLeavesTheLayoutInUse() throws Exception
    {
        final File local = aCopyOfTheTestLayout("local");
        final File changing = aCopyOfTheTestLayout("changing");
        final String kept = I18n.f("layout.ui.errorFolderUnreadLayoutKept", "\n").split("\n")[1];

        // `changing` read once and left for the station's layout, so its failure below is a switch's all the same
        openTheFolder(changing);
        Components.run(() -> StationRig.fire(StationRig.switchItem(ui)));
        assertTrue(Settle.syncEnded(ui) && ui.isRemoteLayout()
            && rig.model.getLayoutList().contains("Startpackung"), "precondition: not back on the station's layout");

        for (boolean fromLocal : new boolean[] {false, true})
        {
            if (fromLocal) openTheFolder(local);

            final String from = fromLocal ? "from a folder" : "from the station's layout";
            final List<Integer> sensors = everySensorSet();
            final String was = StationRig.everythingAbout(ui);
            final Map<String, String> filesWere = DiskState.fingerprint(local);

            rig.takeLog();

            try (AutoCloseable hook = StationRig.indexGoneWhenTheSyncReads(changing))
            {
                assertEquals(StationRig.openLayout(ui, changing), Collections.singletonList(WONT_OPEN),
                    "a folder that failed in the sync was not said to fail, " + from);
            }

            Components.waitFor(() -> was.equals(StationRig.everythingAbout(ui)), 30000);
            Components.settle();

            assertEquals(StationRig.everythingAbout(ui), was, "a folder that failed in the sync changed it, " + from);
            assertFalse(rig.takeLog().stream().anyMatch(line -> line.contains(kept)), "a folder that failed in the sync"
                + " was logged as if a Sync would read it, " + from);
            assertEquals(DiskState.fingerprint(local), filesWere, "a folder that failed in the sync wrote the folder"
                + " in use, " + from);
            assertSet(sensors, "a folder that failed in the sync cleared the sensor, " + from);

            Files.copy(new File(TEST_LAYOUT, "config/gleisbild.cs2").toPath(),
                new File(changing, "config/gleisbild.cs2").toPath());
        }
    }

    /**
     * Open Layout on a folder that then fails in the sync's read leaves the parser on the pages in use: the Download
     * door then copies the station's pages, not the folder that failed, and from a folder of this computer's the parser
     * reads that folder again (FR-245).
     *
     * MUTATION: in `MarklinControlStation.syncLayoutsFromConfiguredSource`, leave out putting the parser back before the
     * return while a layout is in use, and the download copies the one page of the folder that failed.
     */
    @Test(timeOut = 240000)
    public void testADownloadAfterARefusedOpenCopiesThePagesInUse() throws Exception
    {
        final File local = aCopyOfTheTestLayout("local");
        final File changing = aCopyOfTheTestLayout("changing");
        final File into = aFolder("dl");
        final List<String> expected = new ArrayList<>();

        for (String page : rig.model.getLayoutList()) expected.add(page + ".cs2");

        openAFolderThatFailsWithOnePage(changing);

        try (Answering answering = pressDownload(into, message -> Answering.pressAt(0)))
        {
            awaitComplete(answering, into);
            Components.settle();
        }

        List<String> got = new ArrayList<>(Arrays.asList(new File(into, "config/gleisbilder").list()));

        got.sort(null);
        expected.sort(null);
        assertEquals(got, expected, "after a refused open, the download did not copy the station's pages");

        openTheFolder(local);
        openAFolderThatFailsWithOnePage(changing);

        assertEquals(((CS2File) Reflect.get(MarklinControlStation.class, rig.model, "fileParser")).localLayoutFolder(),
            local.getAbsolutePath(), "from a folder, the parser reads another");
    }

    /** Open Layout refused on a folder that fails in the sync's read; it names one page, so a copy of it shows. */
    private void openAFolderThatFailsWithOnePage(File changing) throws Exception
    {
        final File index = new File(changing, "config/gleisbild.cs2");
        final byte[] onePage = bytes("[gleisbild]\nversion\n .major=1\ngroesse\nseite\n .id=5\n .name=1 - Main\n");

        Files.write(index.toPath(), onePage);

        try (AutoCloseable hook = StationRig.indexGoneWhenTheSyncReads(changing))
        {
            assertEquals(StationRig.openLayout(ui, changing), Collections.singletonList(WONT_OPEN),
                "precondition: the folder that failed in the sync was not refused");
        }

        Components.settle();
        Files.write(index.toPath(), onePage);
    }

    /**
     * A Sync while the layout folder in use will not read keeps the layout, its preference, pages, page window,
     * autonomy and sensors, says so by the folder's name rather than that everything matches, and still syncs the
     * locomotives; once the folder is back, the next Sync reads it (FR-245).
     *
     * MUTATION: in `MarklinControlStation.syncLayoutsFromConfiguredSource`, fall back to the station's pages while a
     * layout is in use, and the Sync switches to the station's layout; or in `ManualSync.saySynced`, show it as
     * information, and it is not a warning.
     */
    @Test(timeOut = 240000)
    public void testASyncWhileTheFolderWillNotReadKeepsTheLayoutAndSaysSo() throws Exception
    {
        final File local = aCopyOfTheTestLayout("local");
        final File away = new File(root, "away");

        openTheFolder(local);
        PageWindow.open(ui);
        Components.settle();

        final String unread = I18n.f("layout.ui.errorFolderUnreadLayoutKept",
            TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, ""));
        final List<Integer> sensors = everySensorSet();
        final String was = StationRig.everythingAbout(ui);
        final Object page = rig.model.getLayout("1 - Main");

        assertTrue(was.contains("page windows: 1 - Main") && ui.getAutonomySession() != null,
            "precondition: no page window, or no autonomy configuration loaded: " + was);
        loseALocomotive();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            assertTrue(local.renameTo(away), "precondition: the folder could not be taken away");

            Answering.Question said = pressSync(answering, 1);

            assertTrue(said.message.contains(unread), "the Sync did not say the folder could not be read: " + said.message);
            assertFalse(said.message.contains(NOTHING_DIFFERS), "the Sync said everything matches: " + said.message);
            assertEquals(said.type, JOptionPane.WARNING_MESSAGE, "not as a warning");
            assertTrue(rig.takeLog().stream().anyMatch(line -> line.contains(unread)), "the Sync did not log the folder"
                + " unread");
            assertEquals(StationRig.everythingAbout(ui), was, "the Sync changed the layout in use");
            assertSet(sensors, "the Sync cleared the sensor");
            assertTheLocomotiveIsBack();

            assertTrue(away.renameTo(local), "precondition: the folder could not be put back");

            Answering.Question then = pressSync(answering, 2);

            assertEquals(then.message, NOTHING_DIFFERS, "the folder back, the Sync says");
            assertEquals(then.type, JOptionPane.INFORMATION_MESSAGE, "the folder back, not as information");
            assertTrue(rig.model.getLayout("1 - Main") != page, "the folder back, the Sync did not read it");
        }
    }

    /**
     * On the station's own layout a Sync reads the station's pages again, as it does a folder's, and an open page
     * window follows: every square it draws is one of the page read again (OB-595).
     *
     * MUTATION: in `MarklinControlStation.syncLayoutsFromConfiguredSource`, read the station's pages only while none is
     * in use, and the Sync leaves the page read at the start.
     */
    @Test(timeOut = 240000)
    public void testASyncOnTheStationsLayoutReadsItsPagesAgainAndThePageWindowFollows() throws Exception
    {
        final LayoutPopupWindow window = PageWindow.open(ui);

        Components.settle();

        final String name = window.getLayoutTitle();
        final Object page = rig.model.getLayout(name);

        assertTrue(page != null, "precondition: the page window's page is not in the model: " + name);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            pressSync(answering, 1);

            assertTrue(ui.isRemoteLayout(), "the Sync left the station's layout");
            assertTrue(rig.model.getLayout(name) != page, "the Sync did not read the station's page " + name + " again");
            assertTrue(Components.waitFor(() -> !window.showsAPageReadAgain(), 20000), "the page window of " + name
                + " did not follow the page read again");
            assertDrawsThePageReadAgain(window, "squares in the page window not on the page read again: ");
        }
        finally
        {
            Components.run(window::dispose);
        }
    }

    /**
     * On the station's layout a door's own sync, which reads the station's pages again, is followed whichever door owed
     * it: after a locomotive's picture is cleared, or its functions are reset in Locomotive Settings, every square on the
     * diagram and in a page window is one of the pages read again.
     *
     * MUTATION: in `TrainControlUI.clearLocIcon`, call `syncAfterAnEdit` in place of `syncAndFollow`, and the diagram
     * keeps the squares of the pages read before.
     */
    @Test(timeOut = 240000)
    public void testAnOwedSyncOnTheStationsLayoutIsFollowedWhicheverLocomotiveDoorOwedIt() throws Exception
    {
        MainWindow.showPage(ui, "Main Layout");

        final LayoutPopupWindow window = PageWindow.open(ui);
        final Locomotive loc = rig.model.getLocomotives().get(0);

        try
        {
            for (String door : new String[] {"clearing a locomotive's picture", "resetting its functions"})
            {
                final Object page = rig.model.getLayout("Main Layout");

                if (door.startsWith("clearing")) ui.clearLocIcon(loc);
                else SettingsWindow.resetTheFunctions(ui, loc);

                assertTrue(Components.waitFor(() -> rig.model.getLayout("Main Layout") != page, 30000), "precondition:"
                    + " the sync after " + door + " did not read the station's pages again");

                for (LayoutPopupWindow drawn : new LayoutPopupWindow[] {null, window})
                {
                    Components.waitFor(() -> notTheModels(drawn).startsWith("0 of "), 20000);
                    assertDrawsThePageReadAgain(drawn, "after " + door + ", squares "
                        + (drawn == null ? "on the diagram" : "in the page window") + " not on the page read again: ");
                }
            }
        }
        finally
        {
            SettingsWindow.closeIfOpen();
            Components.run(window::dispose);
        }
    }

    /**
     * On the station's layout a Sync says how many pages the station added, removed or renamed, never that everything
     * matches, and says no pages for a station whose pages are as they were.
     *
     * MUTATION: in `ManualSync.pressedSync`, leave `answered[6]` at nought, and the dropped pages go unsaid; or count the
     * pages by object rather than by ID and name, and the unchanged pages are said to have changed; or in
     * `ManualSync.changed` count only the pages that went, and the renamed and added pages go unsaid.
     */
    @Test(timeOut = 240000)
    public void testASyncOnTheStationsLayoutSaysWhenItsPagesChanged() throws Exception
    {
        final String unchanged = I18n.t("ui.infoSyncPages").replace("{0}", "");

        assertTrue(rig.model.getLayoutList().containsAll(Arrays.asList("Startpackung", "Something")),
            "precondition: the station's pages are not as in its index: " + rig.model.getLayoutList());

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            String said = pressSync(answering, 1).message;

            assertFalse(said.contains(unchanged), "pages read again as they were are said to have changed: " + said);

            // Startpackung and Something dropped
            rig.station.instead.put(INDEX, bytes(INDEX_HEAD + page(2, "Main") + page(4, "Main Layout")));
            said = pressSync(answering, 2).message;

            assertEquals(rig.model.getLayoutList().size(), 2, "precondition: the Sync did not drop the two pages");
            assertTrue(said.contains(I18n.f("ui.infoSyncPages", 2)), "the Sync did not say two pages changed: " + said);
            assertFalse(said.contains(NOTHING_DIFFERS), "the Sync said everything matches: " + said);

            // The two pages' names swapped: two renamed; then the whole index: two added and the two renamed back
            rig.station.instead.put(INDEX, bytes(INDEX_HEAD + page(2, "Main Layout") + page(4, "Main")));
            said = pressSync(answering, 3).message;
            assertTrue(said.contains(I18n.f("ui.infoSyncPages", 2)), "Sync 3 did not say 2 pages changed: " + said);

            rig.station.instead.clear();
            said = pressSync(answering, 4).message;
            assertTrue(said.contains(I18n.f("ui.infoSyncPages", 4)), "Sync 4 did not say 4 pages changed: " + said);
        }
    }

    /**
     * A Sync that removes or adds a page before the one shown leaves the Track Diagram tab on that page, found by name as
     * a page window finds its own.
     *
     * MUTATION: in `TrainControlUI.followThePagesReadAgain`, select the page list's old index again, and the tab moves
     * to the page that took its place.
     */
    @Test(timeOut = 240000)
    public void testASyncKeepsThePageShownWhenAPageBeforeItComesOrGoes() throws Exception
    {
        MainWindow.showPage(ui, "Something");

        final String index = new String(StandInStation.file("test/cs3_v261/config/gleisbild.cs2"), StandardCharsets.UTF_8)
            .replace("\r", "");
        final String without = index.replace(page(1, "Startpackung"), "");

        assertTrue(!without.equals(index) && index.indexOf("Startpackung") < index.indexOf("Something"), "precondition:"
            + " the index has no page Startpackung before Something");

        for (boolean back : new boolean[] {false, true})
        {
            if (back) rig.station.instead.clear();
            else rig.station.instead.put(INDEX, bytes(without));

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                pressSync(answering, 1);
            }

            assertEquals(rig.model.getLayoutList().contains("Startpackung"), back, "precondition: the Sync did"
                + " not read the page list again: " + rig.model.getLayoutList());
            assertEquals(shownPage(), "Something", "the Track Diagram tab left"
                + " the page shown when a page before it " + (back ? "came back" : "went"));
        }
    }

    /**
     * A sync that renames the page shown while a page before it goes leaves the Track Diagram tab on that page, found by
     * its page ID, whether Sync was pressed or a door's own sync read the pages.
     *
     * MUTATION: in `TrainControlUI.whereThePageIsNow`, leave out the lookup by page ID, and the tab moves to the page
     * that took the old one's place.
     */
    @Test(timeOut = 240000)
    public void testASyncFollowsThePageShownRenamedByItsPageId() throws Exception
    {
        final byte[] renamed = bytes(INDEX_HEAD + page(3, "Startpackung") + page(2, "Main") + page(4, "Main Layout"));
        int asked = 0;

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            for (String door : new String[] {"Sync", "clearing a locomotive's picture"})
            {
                MainWindow.showPage(ui, "Something");
                rig.station.instead.put(INDEX, renamed);

                if (door.equals("Sync")) pressSync(answering, ++asked);
                else ui.clearLocIcon(rig.model.getLocomotives().get(0));

                assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().contains("Something"), 60000),
                    "precondition: the sync after " + door + " did not read the page list again");
                Components.waitFor(() -> "Startpackung".equals(shownPage()), 15000);
                assertEquals(shownPage(), "Startpackung", "after " + door + ", the Track Diagram tab did not follow the"
                    + " page shown, renamed, by its page ID");

                // Every page back, for the next door
                rig.station.instead.clear();
                pressSync(answering, ++asked);
            }
        }
    }

    /**
     * A door's own sync that keeps the pages, as the layout folder will not read, still binds the squares shown to a
     * route the station changed, so the square lights while the route runs.
     *
     * MUTATION: in `TrainControlUI.syncAndFollow`, return when the page shown is still the one shown before, and the
     * square is left off the changed route's tiles.
     */
    @Test(timeOut = 240000)
    public void testADoorsSyncThatKeepsThePagesBindsTheSquaresToARouteChangedOnTheStation() throws Exception
    {
        final File local = aCopyOfTheTestLayout("local");

        openTheFolder(local);
        MainWindow.showPage(ui, "2 - Bottom");

        final JSONArray routes = new JSONArray(new String(StandInStation.cs3("260", null).apply("/app/api/automatics", 0),
            StandardCharsets.UTF_8));
        final Map<Integer, JSONArray> items = new HashMap<>();

        for (int i = 0; i < routes.length(); i++)
            items.put(routes.getJSONObject(i).getInt("id"), routes.getJSONObject(i).getJSONArray("items"));

        final LayoutLabel square = Components.onTheEventThread(() -> Components.find(MainWindow.control(ui,
            "InnerLayoutPanel"),
            LayoutLabel.class, l -> l.getComponent() != null && l.getComponent().isRoute()
            && l.getComponent().getRoute() instanceof MarklinRoute && ((MarklinRoute) l.getComponent().getRoute()).isLocked()
            && items.containsKey(l.getComponent().getRoute().getId())
            && !l.getComponent().getRoute().getRoute().isEmpty()));

        assertTrue(square != null, "precondition: no square on 2 - Bottom shows a route the station carries");

        final String name = square.getComponent().getRoute().getName();
        final Object route = rig.model.getRoute(name);
        final Object page = rig.model.getLayout("2 - Bottom");

        // Every switch the other way
        for (Object item : items.get(square.getComponent().getRoute().getId()))
        {
            if (((JSONObject) item).remove("stellung") == null) ((JSONObject) item).put("stellung", "1");
        }

        rig.station.instead.put("/app/api/automatics", bytes(routes.toString()));

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            assertTrue(local.renameTo(new File(root, "away")), "precondition: the folder could not be taken away");
            ui.clearLocIcon(rig.model.getLocomotives().get(0));
            assertTrue(Components.waitFor(() -> rig.model.getRoute(name) != route, 60000), "precondition: the sync did"
                + " not take the route the station changed");
            Components.settle();
            assertTrue(rig.model.getLayout("2 - Bottom") == page, "precondition: the sync read the pages again");

            Components.waitFor(() -> lights(name, square), 15000);
            assertTrue(lights(name, square), "the square shown is not on the tiles of " + name + " as the"
                + " station changed it");
        }
    }

    /** Whether route `name` lights `square` as it runs. */
    private boolean lights(String name, Object square)
    {
        try
        {
            return ((Set<?>) Reflect.get(MarklinRoute.class, rig.model.getRoute(name), "tiles")).contains(square);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /**
     * On the station's layout a Sync whose page index arrives cut short keeps every page in use, still syncs the
     * locomotives, and warns that part of the data was left as it was, as a folder that will not read does (OB-595).
     *
     * MUTATION: in `MarklinControlStation.syncLayoutsFromConfiguredSource`, rethrow the station read's failure while
     * pages are in use, and the Sync fails without the locomotive.
     */
    @Test(timeOut = 240000)
    public void testASyncOnTheStationsLayoutWhoseIndexIsCutShortKeepsThePagesAndSyncsTheRest() throws Exception
    {
        assertThePagesOutlastASyncWith(INDEX);
    }

    /**
     * On the station's layout a Sync with one page cut short keeps that page's squares, and every other page, rather
     * than putting a blank page in its place, and warns that part of the data was left as it was (OB-595).
     *
     * MUTATION: in `MarklinControlStation.syncLayouts`, leave out the return for a page that would not read on the
     * station's layout, and the blank page replaces Main.
     */
    @Test(timeOut = 240000)
    public void testASyncOnTheStationsLayoutWithAPageCutShortKeepsThatPage() throws Exception
    {
        assertThePagesOutlastASyncWith(PAGES + "Main.cs2");
    }

    /** With `path` cut short at every request, a Sync keeps every page as it was, re-adds a locomotive and warns. */
    private void assertThePagesOutlastASyncWith(String path) throws Exception
    {
        final Map<String, Object> pages = new HashMap<>();

        for (String name : rig.model.getLayoutList()) pages.put(name, rig.model.getLayout(name));

        assertTrue(pages.containsKey("Main"), "precondition: the station has no page Main: " + pages.keySet());
        loseALocomotive();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            rig.station.cutOff = path;

            Answering.Question said = pressSync(answering, 1);

            assertTrue(said.message.contains(I18n.t("ui.infoSyncPartial")),
                "the Sync did not say part of the data was left as it was: " + said.message);
            assertEquals(said.type, JOptionPane.WARNING_MESSAGE, "not as a warning");
            assertTheLocomotiveIsBack();

            for (String name : pages.keySet())
            {
                assertTrue(rig.model.getLayout(name) == pages.get(name), "the Sync replaced the page in use " + name
                    + ", pages now " + rig.model.getLayoutList());
            }
        }
        finally
        {
            rig.station.cutOff = null;
        }
    }

    /**
     * Open Layout on a folder that then fails in the sync's read, while the folder in use has no pages: the station's
     * pages that stood in for it are read away again, so the preference and the empty page list stay (FR-245).  The
     * Autonomy menu and the session follow pages read again, so they are left out.
     *
     * MUTATION: in `LayoutFileActions.switchTo`, leave out the read again after a put-back, and the station's pages
     * stay under the empty folder's name.
     */
    @Test(timeOut = 240000)
    public void testAFolderThatFailsWhileNoPageIsInUseLeavesNoPage() throws Exception
    {
        final File changing = aCopyOfTheTestLayout("changing");
        final File empty = new File(aFolder("empty"), "config");
        final AtomicBoolean read = new AtomicBoolean();

        // An empty index reads as a layout with no pages; Open Layout refuses one, so the preference names it
        assertTrue(empty.mkdirs(), "precondition: no folder for the empty layout");
        Files.write(new File(empty, "gleisbild.cs2").toPath(), new byte[0]);
        LayoutFileActions.layoutFolderIs(empty.getParent());
        Components.run(() -> ui.layoutEditingCompleteThen(() -> read.set(true)));

        assertTrue(Components.waitFor(read::get, 30000) && rig.model.getLayoutList().isEmpty(),
            "precondition: the folder with no pages left pages in use");
        Components.settle();

        final Supplier<String> about = () -> StationRig.everythingAbout(ui).replaceFirst("(?s)\nAutonomy menu: .*", "");
        final String was = about.get();

        try (AutoCloseable hook = StationRig.indexGoneWhenTheSyncReads(changing))
        {
            assertEquals(StationRig.openLayout(ui, changing), Collections.singletonList(WONT_OPEN),
                "a folder that failed in the sync was not said to fail");
        }

        Components.waitFor(() -> was.equals(about.get()), 30000);
        Components.settle();

        assertEquals(about.get(), was, "a folder that failed in the sync changed the layout with no pages");
    }

    /**
     * The page windows remembered are kept through a session with no pages, which could show none of them: the exit's
     * save leaves them for the next start (FR-252).
     *
     * MUTATION: in `TrainControlUI.saveLayoutTitles`, leave out `!this.model.getLayoutList().isEmpty()`, and the exit
     * forgets them.
     */
    @Test(timeOut = 120000)
    public void testASessionWithNoPagesKeepsThePageWindowsRemembered() throws Exception
    {
        final Preferences prefs = TrainControlUI.getPrefs();
        final boolean rememberWas = prefs.getBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);
        final String key = Preference.PAGE_TITLES.key + "_"
            + MainWindow.<Map<String, Integer>>part(ui, "layoutSizes").values().iterator().next();
        final String remembered = rig.model.getLayoutList().get(0);

        prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);
        prefs.put(key, remembered);

        try
        {
            rig.model.clearLayouts();
            Components.run(() -> MainWindow.<String>call(ui, "saveState", false));

            assertEquals(prefs.get(key, null), remembered, "an exit with no pages forgot the page window remembered");
        }
        finally
        {
            prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, rememberWas);
            prefs.remove(key);
            rig.model.refreshLayouts();
        }
    }

    /**
     * Two pages of the station whose names come to one file here show one page in the copy: the download's notice and the
     * log say which two (OB-826).  A backup says it in the log only and is complete, as an update stops on one that is
     * not.  A download without such pages says only that it is complete (every other claim here).
     *
     * MUTATION: drop the call of `CS2File.pagesInOneFile` in LayoutFileActions or CS2File.downloadCS2Layout, or add its
     * lines to what BackupAction could not copy.
     */
    @Test(timeOut = 240000)
    public void testTwoPagesThatComeToOneFileAreSaid() throws Exception
    {
        final String said = I18n.f("layout.warningPagesInOneFile", "Yard/1", "Yard_1");
        final File into = aFolder("copy");

        rig.station.instead.put(INDEX, bytes(INDEX_HEAD + page(1, "Yard/1") + page(2, "Main") + page(3, "Yard_1")));

        for (String name : new String[] {"Yard/1", "Yard_1"})
        {
            rig.station.instead.put(PAGES + name + ".cs2", StandInStation.file("test/cs3_v261/config/gleisbilder/Something.cs2"));
        }

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            pressSync(answering, 1);
            assertEquals(rig.model.getLayoutList(), Arrays.asList("Yard/1", "Main", "Yard_1"), "precondition: the pages");

            // A backup offers the station's layout only outside a simulation
            StationRig.simulating(rig.model, false);
            rig.takeLog();

            try
            {
                Components.press(MainWindow.menuItem(ui, "ui.main.toolbar.file", "ui.main.toolbar.backupData"));
                assertTrue(answering.awaitAsked(3, 60000), "the backup did not finish: " + answering.asked());
            }
            finally
            {
                StationRig.simulating(rig.model, true);
            }

            assertTrue(answering.asked().get(2).startsWith(I18n.f("ui.infoBackupCompleteSavedTo", "")),
                "the backup is not complete: " + answering.asked());
            assertTrue(rig.takeLog().contains(said), "the log does not say it");
        }

        try (Answering answering = pressDownload(into, message -> Answering.pressAt(0)))
        {
            assertTrue(Components.waitFor(() -> answering.asked().contains(completeFor(into) + "\n\n" + said), 60000),
                "the download does not say it: " + answering.asked());
        }
    }

    // ---------------------------------------------------------------- what the station holds

    private static byte[] bytes(String text)
    {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** A page as the station's page index lists it. */
    private static String page(int id, String name)
    {
        return "seite\n .id=" + id + "\n .name=" + name + "\n";
    }

    /** The Cancel of whichever busy window has one, or null. */
    private static AbstractButton cancelOnScreen()
    {
        return StationRig.busyWindows().stream().map(w -> Components.withText(w, I18n.t("ui.cancel")))
            .filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** One of the station's locomotives gone from the database, for the next sync to bring back. */
    private void loseALocomotive()
    {
        assertTrue(rig.model.deleteLoc("ALCO UP"), "precondition: the station's locomotive is not here");
    }

    private void assertTheLocomotiveIsBack()
    {
        assertTrue(rig.model.getLocByName("ALCO UP") != null, "the Sync did not sync the locomotives");
    }

    // ---------------------------------------------------------------- the folders

    /** A new folder under the test's own, to download into. */
    private File aFolder(String name)
    {
        File into = new File(root, name);

        assertTrue(into.mkdirs(), "precondition: no folder to download into");

        return into;
    }

    private File aCopyOfTheTestLayout(String name) throws Exception
    {
        File copy = new File(root, name);

        Trees.copyForTheRun(TEST_LAYOUT, copy);

        return copy;
    }

    /** Layouts &gt; Open Layout's own method on `folder`, once its pages are in. */
    private void openTheFolder(File folder)
    {
        Components.run(() -> ui.openLayoutFolder(folder));
        assertTrue(Components.waitFor(() -> rig.model.getLayoutList().contains("1 - Main"), 60000),
            "precondition: the folder of this computer's did not open");
        Components.settle();
    }

    // ---------------------------------------------------------------- the doors

    /** Presses the door, choosing `into` in its folder chooser and answering each question by `rule`. */
    private Answering pressDownload(File into, Function<String, Answering.Answer> rule)
    {
        Answering answering = Answering.start(rule).choosing(into);

        SwingUtilities.invokeLater(this::fireDownload);

        return answering;
    }

    private void fireDownload()
    {
        StationRig.fire(MainWindow.menuItem(ui, "ui.main.toolbar.layouts", "ui.main.toolbar.downloadCSLayout"));
    }

    private static String completeFor(File into)
    {
        return I18n.f("layout.ui.infoDownloadCompleteLayoutSavedIn", into.getAbsolutePath());
    }

    private static void awaitComplete(Answering answering, File into)
    {
        assertTrue(Components.waitFor(() -> answering.asked().contains(completeFor(into)), 60000),
            "the download did not say it was complete: " + answering.asked());
    }

    /** Waits until `said` or "Download complete" is asked, then a moment more for "Download complete" to follow. */
    private static void settledOn(Answering answering, String said, File into)
    {
        final String complete = completeFor(into);

        Components.waitFor(() -> answering.asked().contains(said) || answering.asked().contains(complete), 60000);
        Components.waitFor(() -> answering.asked().contains(complete), 2000);
        Components.settle();
    }

    /** Presses Sync and gives back what it says, the `nth` thing said to this `answering`. */
    private Answering.Question pressSync(Answering answering, int nth)
    {
        SwingUtilities.invokeLater(() -> ui.doSync(ui));
        assertTrue(answering.awaitAsked(nth, 60000), "Sync said nothing, where it is the thing said number " + nth);
        Components.settle();

        return answering.questions().get(nth - 1);
    }

    // ---------------------------------------------------------------- what the window shows

    /** Whether the Autonomy menu, as the user opens it, says autonomy needs a layout stored on this computer. */
    private boolean needsALocalLayout() throws Exception
    {
        return MainWindow.autonomyBody(ui).stream().anyMatch(item -> item.startsWith(
            I18n.t("autosetup.ui.menuNoSetupPossible")));
    }

    /** The page the Track Diagram tab shows. */
    private String shownPage()
    {
        return Components.onTheEventThread(() -> String.valueOf(MainWindow.<JComboBox<?>>part(ui, "LayoutList")
            .getSelectedItem()));
    }

    private void assertDrawsThePageReadAgain(LayoutPopupWindow window, String failure)
    {
        String count = notTheModels(window);

        assertTrue(count.startsWith("0 of ") && !count.equals("0 of 0"), failure + count);
    }

    /** How many squares drawn in `window` (null: the main diagram) are not on the model's page of that name, "n of all". */
    private String notTheModels(LayoutPopupWindow window)
    {
        return Components.onTheEventThread(() ->
        {
            Container drawn = window;

            if (window == null)
            {
                JPanel inner = MainWindow.part(ui, "InnerLayoutPanel");

                drawn = inner.getComponentCount() == 0 ? inner : (Container) inner.getComponent(0);
            }

            Set<Object> own = Collections.newSetFromMap(new IdentityHashMap<>());

            own.addAll(rig.model.getLayout(window == null ? shownPage() : window.getLayoutTitle()).getAll());

            List<LayoutLabel> squares = Components.all(drawn, LayoutLabel.class, l -> l.getComponent() != null);

            return squares.stream().filter(l -> !own.contains(l.getComponent())).count() + " of " + squares.size();
        });
    }

    /** Sets every sensor the model knows, and gives back their addresses. */
    private List<Integer> everySensorSet()
    {
        List<Integer> sensors = new ArrayList<>(rig.model.knownSensors());

        for (Integer id : sensors) rig.model.setFeedbackState(String.valueOf(id), true);

        return sensors;
    }

    private void assertSet(List<Integer> sensors, String failure)
    {
        for (Integer id : sensors)
        {
            assertTrue(rig.model.knownSensors().contains(id) && rig.model.getFeedbackState(String.valueOf(id)),
                failure + " " + id);
        }
    }
}
