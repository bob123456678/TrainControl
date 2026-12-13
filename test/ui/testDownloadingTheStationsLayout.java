package ui;

import org.traincontrol.util.Preference;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import javax.swing.event.MenuListener;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutFileActions;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Reflect;
import support.StandInStation;
import support.StationRig;
import support.Trees;

/**
 * Layouts &gt; Download Central Station Layout Files, pressed in a window started on a stand-in CS3's layout (the pages
 * of `test/cs3_v261`): the copy is then the layout in use, as Open Layout would leave it.
 */
public class testDownloadingTheStationsLayout
{
    private File root;
    private StationRig rig;
    private TrainControlUI ui;
    private String recentWas;
    private String lastLocalWas;

    /** While set, the station holds every page request until it is counted down; `pageAsked` says one is held. */
    private volatile CountDownLatch pagesHeld;
    private volatile CountDownLatch pageAsked;

    /** While set, the station holds the device file, which only a sync asks for, until it is counted down. */
    private volatile CountDownLatch deviceHeld;
    private volatile CountDownLatch deviceAsked;

    /** How many page requests from now get a page with a square no parser can place, so the copy will not open. */
    private final java.util.concurrent.atomic.AtomicInteger unreadablePages = new java.util.concurrent.atomic.AtomicInteger();

    /** While set, the page index the station serves in place of its own. */
    private volatile String servedIndex;

    /** While set, the routes the station serves in place of its own. */
    private volatile String servedRoutes;

    @BeforeMethod
    public void openOnTheStation() throws Exception
    {
        support.Display.needed("the door is a menu item of the main window");

        recentWas = TrainControlUI.getPrefs().get(org.traincontrol.util.Preference.RECENT_LAYOUTS.key, null);
        lastLocalWas = TrainControlUI.getPrefs().get(TrainControlUI.LAST_LOCAL_LAYOUT_PREF, null);
        root = Files.createTempDirectory("tc-download-door").toFile();

        BiFunction<String, Integer, byte[]> cs3 = StandInStation.cs3("260", null);

        rig = new StationRig(root, (path, n) ->
        {
            CountDownLatch held = pagesHeld, device = deviceHeld;
            String index = servedIndex, routes = servedRoutes;

            if (routes != null && "/app/api/automatics".equals(path)) return routes.getBytes(StandardCharsets.UTF_8);

            if (device != null && "/config/geraet.vrs".equals(path))
            {
                deviceAsked.countDown();

                try
                {
                    device.await(20, TimeUnit.SECONDS);
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
            }

            if (index != null && "/config/gleisbild.cs2".equals(path)) return index.getBytes(StandardCharsets.UTF_8);

            if (held != null && path.startsWith("/config/gleisbilder/"))
            {
                pageAsked.countDown();

                try
                {
                    held.await(20, TimeUnit.SECONDS);
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
            }

            byte[] page = cs3.apply(path, n);

            if (page != null && path.startsWith("/config/gleisbilder/") && unreadablePages.getAndDecrement() > 0)
            {
                return (new String(page, java.nio.charset.StandardCharsets.UTF_8) + "element\n .id=0xZZ\n .typ=gerade\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }

            return page;
        }, true, true);
        ui = (TrainControlUI) rig.model.getGUI();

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
            support.EditorsOpen.closeAll();

            if (ui != null)
            {
                final TrainControlUI closing = ui;

                SwingUtilities.invokeAndWait(closing::dispose);
            }
        }
        finally
        {
            if (rig != null) rig.close();

            putBack(org.traincontrol.util.Preference.RECENT_LAYOUTS.key, recentWas);
            putBack(TrainControlUI.LAST_LOCAL_LAYOUT_PREF, lastLocalWas);

            Trees.delete(root);
        }
    }

    private static void putBack(String key, String was)
    {
        if (was == null) TrainControlUI.getPrefs().remove(key);
        else TrainControlUI.getPrefs().put(key, was);
    }

    /** A new folder under the test's own, to download into. */
    private File aFolder(String name)
    {
        File into = new File(root, name);

        assertTrue(into.mkdirs(), "precondition: no folder to download into");

        return into;
    }

    private static String completeFor(File into)
    {
        return I18n.f("layout.ui.infoDownloadCompleteLayoutSavedIn", into.getAbsolutePath());
    }

    /** Waits until `said` or "Download complete" is asked, then a moment more for "Download complete" to follow. */
    private static void settledOn(Answering answering, String said, String complete)
    {
        Components.waitFor(() -> answering.asked().contains(said) || answering.asked().contains(complete), 60000);
        Components.waitFor(() -> answering.asked().contains(complete), 2000);
        Components.settle();
    }

    /** Presses the door, choosing `into` in its folder chooser and answering each question by `rule`. */
    private Answering press(File into, java.util.function.Function<String, Answering.Answer> rule) throws Exception
    {
        Answering answering = Answering.start(rule).choosing(into);

        SwingUtilities.invokeLater(this::pressTheDoor);

        return answering;
    }

    /** The menu item's own handler: the item is grayed in simulation, which no station on the wire means. */
    private void pressTheDoor()
    {
        try
        {
            JMenuItem door = (JMenuItem) Reflect.get(TrainControlUI.class, ui, "downloadCSLayoutMenuItem");

            for (java.awt.event.ActionListener listener : door.getActionListeners())
            {
                listener.actionPerformed(new java.awt.event.ActionEvent(door, java.awt.event.ActionEvent.ACTION_PERFORMED,
                    door.getActionCommand()));
            }
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** The Autonomy menu's items as the user opens it. */
    private List<String> autonomyMenu() throws Exception
    {
        final List<String> items = new ArrayList<>();

        SwingUtilities.invokeAndWait(() ->
        {
            JMenuBar bar = ui.getJMenuBar();
            String heading = I18n.t("autosetup.ui.menuAutonomy");

            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                JMenu menu = bar.getMenu(i);

                if (menu == null || !heading.equals(menu.getText())) continue;

                for (MenuListener listener : menu.getMenuListeners()) listener.menuSelected(null);

                for (int at = 0; at < menu.getItemCount(); at++)
                {
                    if (menu.getItem(at) != null) items.add(menu.getItem(at).getText());
                }
            }
        });

        return items;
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
        final String needsALocalLayout = I18n.t("autosetup.ui.menuNoSetupPossible");
        final File into = new File(root, "copy");

        assertTrue(into.mkdirs(), "precondition: no folder to download into");
        assertTrue(autonomyMenu().contains(needsALocalLayout),
            "precondition: on the station's layout the Autonomy menu does not say it needs a local layout: "
            + autonomyMenu());

        final String complete = I18n.f("layout.ui.infoDownloadCompleteLayoutSavedIn", into.getAbsolutePath());

        try (Answering answering = press(into, message -> Answering.pressAt(0)))
        {
            assertTrue(Components.waitFor(() -> answering.asked().contains(complete), 60000),
                "the download did not say it was complete: " + answering.asked());

            Components.settle();

            assertTrue(!ui.isRemoteLayout(), "the copy is not the layout in use");
            assertFalse(autonomyMenu().contains(needsALocalLayout),
                "after the download the Autonomy menu still says autonomy needs a layout on this computer: "
                + autonomyMenu());
            assertTrue(answering.asked().size() == 2, "the download asked more than its two notices: "
                + answering.asked());
        }
    }

    /** Whether the busy sign is on screen; asked off the event thread, which may be the one held. */
    private static boolean busyShowing()
    {
        for (java.awt.Window window : java.awt.Window.getWindows())
        {
            if (window instanceof BusyDialog && window.isShowing()) return true;
        }

        return false;
    }

    /** Holds the station's page requests from now until `release`. */
    private void holdThePages()
    {
        pageAsked = new CountDownLatch(1);
        pagesHeld = new CountDownLatch(1);
    }

    private void release()
    {
        CountDownLatch held = pagesHeld;

        pagesHeld = null;

        if (held != null) held.countDown();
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
        final String complete = completeFor(into);

        holdThePages();

        try (Answering answering = press(into, message -> Answering.pressAt(0)))
        {
            boolean answered;
            boolean spinner;

            try
            {
                assertTrue(pageAsked.await(30, TimeUnit.SECONDS), "the download never asked the station for a page: "
                    + answering.asked());

                CountDownLatch turn = new CountDownLatch(1);

                SwingUtilities.invokeLater(turn::countDown);

                answered = turn.await(3, TimeUnit.SECONDS);
                spinner = Components.waitFor(testDownloadingTheStationsLayout::busyShowing, 3000);
            }
            finally
            {
                release();
            }

            assertTrue(Components.waitFor(() -> answering.asked().contains(complete), 60000),
                "the download did not say it was complete: " + answering.asked());

            assertTrue(answered, "the window froze while the station took its time sending a page");
            assertTrue(spinner, "nothing showed the download was under way while the station was slow");
            assertTrue(!ui.isRemoteLayout(), "the copy is not the layout in use after a slow download");
        }
        finally
        {
            release();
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
        final String complete = completeFor(into);
        final String already = I18n.t("layout.ui.infoDownloadAlreadyRunning");
        final String choose = I18n.t("layout.ui.infoChooseFolderForCentralStationDownload");

        holdThePages();

        try (Answering answering = press(into, message -> Answering.pressAt(0)))
        {
            try
            {
                assertTrue(pageAsked.await(30, TimeUnit.SECONDS), "the download never asked the station for a page: "
                    + answering.asked());

                SwingUtilities.invokeLater(this::pressTheDoor);

                Components.waitFor(() -> answering.asked().contains(already), 5000);
            }
            finally
            {
                release();
            }

            assertTrue(Components.waitFor(() -> answering.asked().contains(complete), 60000),
                "the download did not say it was complete: " + answering.asked());

            // Room for a second download to show itself, had one started
            Components.waitFor(() -> answering.asked().indexOf(choose) != answering.asked().lastIndexOf(choose), 2000);

            List<String> asked = answering.asked();

            assertTrue(asked.contains(already), "a second press while a download ran was not told one is under way: "
                + asked);
            assertTrue(asked.indexOf(choose) == asked.lastIndexOf(choose), "a second press while a download ran"
                + " asked for a folder again: " + asked);
        }
        finally
        {
            release();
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
        final File into = new File(root, "mine");
        final File index = new File(into, "config/gleisbild.cs2");

        assertTrue(index.getParentFile().mkdirs(), "precondition: no folder to download into");

        final byte[] mine = "[gleisbild]\nversion\n .major=1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        Files.write(index.toPath(), mine);

        final String question = I18n.f("layout.ui.confirmReplaceLayoutInFolder", into.getAbsolutePath());
        final String complete = I18n.f("layout.ui.infoDownloadCompleteLayoutSavedIn", into.getAbsolutePath());

        rig.station.forget();

        try (Answering answering = press(into, message -> question.equals(message)
            ? Answering.press(I18n.t("ui.cancel")) : Answering.pressAt(0)))
        {
            settledOn(answering, question, complete);

            assertTrue(answering.asked().contains(question), "a folder holding a layout was not asked about: "
                + answering.asked());
            assertFalse(answering.asked().contains(complete), "Cancel still downloaded: " + answering.asked());
            assertTrue(java.util.Arrays.equals(Files.readAllBytes(index.toPath()), mine),
                "Cancel left the folder's layout changed");
            assertTrue(rig.station.requests("/config/gleisbild.cs2") == 0, "the station's layout was fetched though"
                + " the question was answered Cancel: " + rig.station.log());
            assertTrue(ui.isRemoteLayout(), "Cancel left the station's layout");
        }

        try (Answering answering = press(into, message -> question.equals(message)
            ? Answering.press(I18n.t("layout.ui.replace")) : Answering.pressAt(0)))
        {
            assertTrue(Components.waitFor(() -> answering.asked().contains(complete), 60000),
                "Replace did not download: " + answering.asked());

            assertFalse(java.util.Arrays.equals(Files.readAllBytes(index.toPath()), mine),
                "Replace left the folder's old layout");
            assertTrue(!ui.isRemoteLayout(), "the copy is not the layout in use after Replace");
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

        deviceAsked = new CountDownLatch(1);
        deviceHeld = new CountDownLatch(1);

        try (Answering answering = press(into, message -> Answering.pressAt(0)))
        {
            assertTrue(deviceAsked.await(60, TimeUnit.SECONDS), "the copy's open never asked the station: "
                + answering.asked());

            final javax.swing.AbstractButton[] cancel = new javax.swing.AbstractButton[1];

            assertTrue(Components.waitFor(() ->
            {
                for (java.awt.Window w : java.awt.Window.getWindows())
                {
                    if (w instanceof BusyDialog && w.isShowing() && cancel[0] == null)
                        cancel[0] = Components.withText(w, I18n.t("ui.cancel"));
                }

                return cancel[0] != null && cancel[0].isEnabled();
            }, 10000), "the open's sync offers no Cancel");

            Components.press(cancel[0]);
            settledOn(answering, said, completeFor(into));

            assertTrue(answering.asked().contains(said) && !answering.asked().contains(completeFor(into)),
                "a canceled open did not say where the copy is saved: " + answering.asked());
        }
        finally
        {
            CountDownLatch held = deviceHeld;

            deviceHeld = null;

            if (held != null) held.countDown();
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
        final String complete = completeFor(into);
        final String wontOpen = I18n.t("layout.ui.errorInvalidPathOrCorruptData");
        final Object sourceWas = Reflect.get(TrainControlUI.class, ui, "railwaySource");

        // Every page of the download; the station's own pages read well again after it
        unreadablePages.set(rig.model.getLayoutList().size());

        try (Answering answering = press(into, message -> Answering.pressAt(0)))
        {
            settledOn(answering, wontOpen, complete);

            assertTrue(answering.asked().contains(wontOpen), "a copy that would not open was not said to: "
                + answering.asked());
            assertFalse(answering.asked().contains(complete), "a copy that would not open was called complete: "
                + answering.asked());
            assertTrue(ui.isRemoteLayout(), "the window left the station's layout for a copy that would not open");
            assertTrue(java.util.Objects.equals(Reflect.get(TrainControlUI.class, ui, "railwaySource"), sourceWas),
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
     * (`testRecentLayouts.everythingAbout`).
     *
     * MUTATION: in `CS2File.opensAsALayout`, ask `readNoPage` alone again, and the window leaves the station's layout.
     */
    @Test(timeOut = 240000)
    public void testAnIndexNamingNoPageIsRefusedAndNothingChanges() throws Exception
    {
        final String wontOpen = I18n.t("layout.ui.errorInvalidPathOrCorruptData");

        support.AskingWindows.openThePage(ui);

        for (String index : testRecentLayouts.NO_PAGE_INDEXES)
        {
            final File into = aFolder("index" + index.length());
            final String was = testRecentLayouts.everythingAbout(ui);

            servedIndex = index;

            try (Answering answering = press(into, message -> Answering.pressAt(0)))
            {
                settledOn(answering, wontOpen, completeFor(into));

                assertTrue(answering.asked().contains(wontOpen) && !answering.asked().contains(completeFor(into)),
                    "a download of an index of '" + index + "' was not said to fail: " + answering.asked());
            }
            finally
            {
                servedIndex = null;
            }

            assertEquals(testRecentLayouts.everythingAbout(ui), was, "a download of an index of '" + index
                + "' changed it");

            File folder = testRecentLayouts.withTheIndex(index);

            try
            {
                assertTrue(testRecentLayouts.openLayout(ui, folder).contains(wontOpen), "Open Layout did not refuse"
                    + " an index of '" + index + "'");
                assertEquals(testRecentLayouts.everythingAbout(ui), was, "Open Layout on an index of '" + index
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
        final File local = new File(root, "local");
        final File changing = new File(root, "changing");

        Trees.copyForTheRun(new File("test/test_layout"), local);
        Trees.copyForTheRun(new File("test/test_layout"), changing);

        // `changing` read once and left for the station's layout, so its failure below is a switch's all the same
        final JMenuItem toTheStation = (JMenuItem) Reflect.get(TrainControlUI.class, ui, "switchCSLayoutMenuItem");
        final String kept = I18n.f("layout.ui.errorFolderUnreadLayoutKept", "\n").split("\n")[1];

        openTheFolder(changing);
        SwingUtilities.invokeAndWait(() -> toTheStation.getActionListeners()[0].actionPerformed(null));
        assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui) && ui.isRemoteLayout()
            && rig.model.getLayoutList().contains("Startpackung"), "precondition: not back on the station's layout");

        for (boolean fromLocal : new boolean[] {false, true})
        {
            if (fromLocal) openTheFolder(local);

            final String from = fromLocal ? "from a folder" : "from the station's layout";
            final List<Integer> sensors = everySensorSet();
            final String was = testRecentLayouts.everythingAbout(ui);
            final String filesWere = testRecentLayouts.filesIn(local);

            rig.takeLog();

            try (AutoCloseable hook = testRecentLayouts.indexGoneWhenTheSyncReads(changing))
            {
                assertEquals(testRecentLayouts.openLayout(ui, changing), testRecentLayouts.REFUSED,
                    "a folder that failed in the sync was not said to fail, " + from);
            }

            Components.waitFor(() -> was.equals(testRecentLayouts.everythingAbout(ui)), 30000);
            Components.settle();

            assertEquals(testRecentLayouts.everythingAbout(ui), was, "a folder that failed in the sync changed it, "
                + from);
            assertFalse(rig.takeLog().stream().anyMatch(line -> line.contains(kept)), "a folder that failed in the sync"
                + " was logged as if a Sync would read it, " + from);
            assertEquals(testRecentLayouts.filesIn(local), filesWere, "a folder that failed in the sync wrote the folder"
                + " in use, " + from);
            assertSet(sensors, "a folder that failed in the sync cleared the sensor, " + from);

            Files.copy(new File("test/test_layout/config/gleisbild.cs2").toPath(),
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
        final File local = new File(root, "local");
        final File changing = new File(root, "changing");
        final File into = aFolder("dl");
        final byte[] onePage = "[gleisbild]\nversion\n .major=1\ngroesse\nseite\n .id=5\n .name=1 - Main\n"
            .getBytes(StandardCharsets.UTF_8);
        final List<String> expected = new ArrayList<>();

        for (String page : rig.model.getLayoutList()) expected.add(page + ".cs2");

        Trees.copyForTheRun(new File("test/test_layout"), local);
        Trees.copyForTheRun(new File("test/test_layout"), changing);

        for (boolean fromLocal : new boolean[] {false, true})
        {
            if (fromLocal) openTheFolder(local);

            // The folder that fails names one page, so a copy of it shows
            Files.write(new File(changing, "config/gleisbild.cs2").toPath(), onePage);

            try (AutoCloseable hook = testRecentLayouts.indexGoneWhenTheSyncReads(changing))
            {
                assertEquals(testRecentLayouts.openLayout(ui, changing), testRecentLayouts.REFUSED,
                    "precondition: the folder that failed in the sync was not refused");
            }

            Components.settle();
            Files.write(new File(changing, "config/gleisbild.cs2").toPath(), onePage);

            if (fromLocal)
            {
                String master = ((org.traincontrol.marklin.file.CS2File) Reflect.get(
                    org.traincontrol.marklin.MarklinControlStation.class, rig.model, "fileParser")).getLayoutMasterURL();

                assertTrue(master.contains(local.getAbsolutePath()), "from a folder, the parser reads " + master);
                continue;
            }

            try (Answering answering = press(into, message -> Answering.pressAt(0)))
            {
                assertTrue(Components.waitFor(() -> answering.asked().contains(completeFor(into)), 60000),
                    "the download did not complete: " + answering.asked());
                Components.settle();
            }

            List<String> got = new ArrayList<>(java.util.Arrays.asList(new File(into, "config/gleisbilder").list()));

            got.sort(null);
            expected.sort(null);
            assertEquals(got, expected, "after a refused open, the download did not copy the station's pages");
        }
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
        final File local = new File(root, "local");
        final File away = new File(root, "away");

        Trees.copyForTheRun(new File("test/test_layout"), local);
        openTheFolder(local);
        support.AskingWindows.openThePage(ui);
        Components.settle();

        final String folder = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
        final List<Integer> sensors = everySensorSet();
        final String was = testRecentLayouts.everythingAbout(ui);
        final Object page = rig.model.getLayout("1 - Main");

        assertTrue(was.contains("page windows: 1 - Main") && ui.getAutonomySession() != null,
            "precondition: no page window, or no autonomy configuration loaded: " + was);
        assertTrue(rig.model.deleteLoc("ALCO UP"), "precondition: the station's locomotive is not here");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            assertTrue(local.renameTo(away), "precondition: the folder could not be taken away");
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(answering.awaitAsked(1, 60000), "the Sync said nothing");
            Components.settle();

            String said = answering.asked().get(0);

            assertTrue(said.contains(I18n.f("layout.ui.errorFolderUnreadLayoutKept", folder)), "the Sync did not say the"
                + " folder could not be read: " + said);
            assertFalse(said.contains(I18n.t("ui.infoSyncNothingDiffers")), "the Sync said everything matches: " + said);
            assertEquals(answering.questions().get(0).type, javax.swing.JOptionPane.WARNING_MESSAGE,
                "not as a warning");
            assertTrue(rig.takeLog().stream().anyMatch(line -> line.contains(
                I18n.f("layout.ui.errorFolderUnreadLayoutKept", folder))), "the Sync did not log the folder unread");
            assertEquals(testRecentLayouts.everythingAbout(ui), was, "the Sync changed the layout in use");
            assertSet(sensors, "the Sync cleared the sensor");
            assertTrue(rig.model.getLocByName("ALCO UP") != null, "the Sync did not sync the locomotives");

            assertTrue(away.renameTo(local), "precondition: the folder could not be put back");
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(answering.awaitAsked(2, 60000), "the second Sync said nothing");

            assertEquals(answering.asked().get(1), I18n.t("ui.infoSyncNothingDiffers"), "the folder back, the Sync says");
            assertEquals(answering.questions().get(1).type, javax.swing.JOptionPane.INFORMATION_MESSAGE,
                "the folder back, not as information");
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
        final org.traincontrol.gui.layout.LayoutPopupWindow window = support.AskingWindows.openThePage(ui);
        Components.settle();
        final String name = window.getLayoutTitle();
        final Object page = rig.model.getLayout(name);

        assertTrue(page != null, "precondition: the page window's page is not in the model: " + name);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(answering.awaitAsked(1, 60000), "the Sync said nothing");
            Components.settle();

            assertTrue(ui.isRemoteLayout(), "the Sync left the station's layout");
            assertTrue(rig.model.getLayout(name) != page, "the Sync did not read the station's page " + name + " again");
            assertTrue(Components.waitFor(() -> !window.showsAPageReadAgain(), 20000), "the page window of " + name
                + " did not follow the page read again");

            String drawn = Components.onTheEventThread(() ->
            {
                java.util.Set<Object> own = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                own.addAll(rig.model.getLayout(name).getAll());
                List<org.traincontrol.gui.layout.LayoutLabel> squares = Components.all(window,
                    org.traincontrol.gui.layout.LayoutLabel.class, l -> l.getComponent() != null);

                return squares.stream().filter(l -> !own.contains(l.getComponent())).count() + " of " + squares.size();
            });

            assertTrue(drawn.startsWith("0 of ") && !drawn.equals("0 of 0"), "squares in the page window not on the"
                + " page read again: " + drawn);
        }
        finally
        {
            SwingUtilities.invokeAndWait(window::dispose);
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
        showThePage("Main Layout");
        final org.traincontrol.gui.layout.LayoutPopupWindow window = support.AskingWindows.openThePage(ui);
        final org.traincontrol.base.Locomotive loc = rig.model.getLocomotives().get(0);

        try
        {
            for (String door : new String[] {"clearing a locomotive's picture", "resetting its functions"})
            {
                final Object page = rig.model.getLayout("Main Layout");

                if (door.startsWith("clearing")) ui.clearLocIcon(loc);
                else support.SettingsWindow.resetTheFunctions(ui, loc);

                assertTrue(Components.waitFor(() -> rig.model.getLayout("Main Layout") != page, 30000), "precondition:"
                    + " the sync after " + door + " did not read the station's pages again");

                for (java.awt.Container drawn : new java.awt.Container[] {null, window})
                {
                    Components.waitFor(() -> notTheModels(drawn).startsWith("0 of "), 20000);
                    String count = notTheModels(drawn);
                    assertTrue(count.startsWith("0 of ") && !count.equals("0 of 0"), "after " + door + ", squares "
                        + (drawn == null ? "on the diagram" : "in the page window") + " not on the page read again: " + count);
                }
            }
        }
        finally
        {
            support.SettingsWindow.closeIfOpen();
            SwingUtilities.invokeAndWait(window::dispose);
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

        assertTrue(rig.model.getLayoutList().containsAll(java.util.Arrays.asList("Startpackung", "Something")),
            "precondition: the station's pages are not as in its index: " + rig.model.getLayoutList());

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(answering.awaitAsked(1, 60000), "the Sync said nothing");
            Components.settle();

            assertFalse(answering.asked().get(0).contains(unchanged), "pages read again as they were are said to have"
                + " changed: " + answering.asked().get(0));

            // Startpackung and Something dropped
            servedIndex = "[gleisbild]\nversion\n .major=1\ngroesse\n .width=28\nseite\n .id=2\n .name=Main\nseite\n"
                + " .id=4\n .name=Main Layout\n";
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(answering.awaitAsked(2, 60000), "the second Sync said nothing");
            Components.settle();

            String said = answering.asked().get(1);

            assertEquals(rig.model.getLayoutList().size(), 2, "precondition: the Sync did not drop the two pages");
            assertTrue(said.contains(I18n.f("ui.infoSyncPages", 2)), "the Sync did not say two pages changed: " + said);
            assertFalse(said.contains(I18n.t("ui.infoSyncNothingDiffers")), "the Sync said everything matches: " + said);

            // The two pages' names swapped: two renamed; then the whole index: two added and the two renamed back
            servedIndex = "[gleisbild]\nversion\n .major=1\ngroesse\n .width=28\nseite\n .id=2\n .name=Main Layout\n"
                + "seite\n .id=4\n .name=Main\n";
            int asked = 2;
            for (int pages : new int[] {2, 4})
            {
                SwingUtilities.invokeLater(() -> ui.doSync(ui));
                assertTrue(answering.awaitAsked(++asked, 60000), "Sync " + asked + " said nothing");
                Components.settle();
                servedIndex = null;

                said = answering.asked().get(asked - 1);
                assertTrue(said.contains(I18n.f("ui.infoSyncPages", pages)), "Sync " + asked + " did not say " + pages
                    + " pages changed: " + said);
            }
        }
        finally
        {
            servedIndex = null;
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
        showThePage("Something");
        final String index = new String(StandInStation.file("test/cs3_v261/config/gleisbild.cs2"), StandardCharsets.UTF_8)
            .replace("\r", "");
        final String without = index.replace("seite\n .id=1\n .name=Startpackung\n", "");

        assertTrue(!without.equals(index) && index.indexOf("Startpackung") < index.indexOf("Something"), "precondition:"
            + " the index has no page Startpackung before Something");

        for (String served : new String[] {without, null})
        {
            servedIndex = served;

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                SwingUtilities.invokeLater(() -> ui.doSync(ui));
                assertTrue(answering.awaitAsked(1, 60000), "the Sync said nothing");
                Components.settle();
            }
            finally
            {
                servedIndex = null;
            }

            assertEquals(rig.model.getLayoutList().contains("Startpackung"), served == null, "precondition: the Sync did"
                + " not read the page list again: " + rig.model.getLayoutList());
            assertEquals(shownTab(), "Something", "the Track Diagram tab left"
                + " the page shown when a page before it " + (served == null ? "came back" : "went"));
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
        final String renamed = "[gleisbild]\nversion\n .major=1\ngroesse\n .width=28\nseite\n .id=3\n .name=Startpackung\n"
            + "seite\n .id=2\n .name=Main\nseite\n .id=4\n .name=Main Layout\n";
        int asked = 0;

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            for (String door : new String[] {"Sync", "clearing a locomotive's picture"})
            {
                showThePage("Something");
                servedIndex = renamed;

                if (door.equals("Sync")) SwingUtilities.invokeLater(() -> ui.doSync(ui));
                else ui.clearLocIcon(rig.model.getLocomotives().get(0));

                if (door.equals("Sync")) assertTrue(answering.awaitAsked(++asked, 60000), "the Sync said nothing");
                assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().contains("Something"), 60000),
                    "precondition: the sync after " + door + " did not read the page list again");
                Components.waitFor(() -> "Startpackung".equals(shownTab()), 15000);
                assertEquals(shownTab(), "Startpackung", "after " + door + ", the Track Diagram tab did not follow the"
                    + " page shown, renamed, by its page ID");

                // Every page back, for the next door
                servedIndex = null;
                SwingUtilities.invokeLater(() -> ui.doSync(ui));
                assertTrue(answering.awaitAsked(++asked, 60000), "the Sync putting the pages back said nothing");
                Components.settle();
            }
        }
        finally
        {
            servedIndex = null;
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
        final File local = new File(root, "local");
        Trees.copyForTheRun(new File("test/test_layout"), local);
        openTheFolder(local);
        showThePage("2 - Bottom");

        final org.json.JSONArray routes = new org.json.JSONArray(new String(StandInStation.cs3("260", null).apply(
            "/app/api/automatics", 0), StandardCharsets.UTF_8));
        final java.util.Map<Integer, org.json.JSONArray> items = new java.util.HashMap<>();
        for (int i = 0; i < routes.length(); i++)
            items.put(routes.getJSONObject(i).getInt("id"), routes.getJSONObject(i).getJSONArray("items"));

        final org.traincontrol.gui.layout.LayoutLabel square = Components.onTheEventThread(() -> Components.find(
            (java.awt.Container) support.WindowField.of(ui, "InnerLayoutPanel"),
            org.traincontrol.gui.layout.LayoutLabel.class, l -> l.getComponent() != null && l.getComponent().isRoute()
            && l.getComponent().getRoute() instanceof org.traincontrol.marklin.MarklinRoute
            && ((org.traincontrol.marklin.MarklinRoute) l.getComponent().getRoute()).isLocked()
            && items.containsKey(l.getComponent().getRoute().getId())
            && !l.getComponent().getRoute().getRoute().isEmpty()));
        assertTrue(square != null, "precondition: no square on 2 - Bottom shows a route the station carries");

        final String name = square.getComponent().getRoute().getName();
        final Object route = rig.model.getRoute(name);
        final Object page = rig.model.getLayout("2 - Bottom");
        // Every switch the other way
        for (Object item : items.get(square.getComponent().getRoute().getId()))
        {
            if (((org.json.JSONObject) item).remove("stellung") == null) ((org.json.JSONObject) item).put("stellung", "1");
        }
        servedRoutes = routes.toString();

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
        finally
        {
            servedRoutes = null;
        }
    }

    /** Whether route `name` lights `square` as it runs. */
    private boolean lights(String name, Object square)
    {
        try
        {
            return ((java.util.Set<?>) Reflect.get(org.traincontrol.marklin.MarklinRoute.class,
                rig.model.getRoute(name), "tiles")).contains(square);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** Shows a page in the Track Diagram tab and waits for it to be drawn. */
    private void showThePage(String name) throws Exception
    {
        Components.select((javax.swing.JComboBox<?>) support.WindowField.of(ui, "LayoutList"), name);
        support.Settle.theDiagram(ui);
    }

    /** The page the Track Diagram tab shows. */
    private String shownTab()
    {
        return Components.onTheEventThread(() -> String.valueOf(((javax.swing.JComboBox<?>)
            support.WindowField.of(ui, "LayoutList")).getSelectedItem()));
    }

    /** How many squares drawn in `in` (null: the main diagram) are not on the model's page of that name, "n of all". */
    private String notTheModels(java.awt.Container in)
    {
        return Components.onTheEventThread(() ->
        {
            java.awt.Container drawn = in;
            String page = in instanceof org.traincontrol.gui.layout.LayoutPopupWindow
                ? ((org.traincontrol.gui.layout.LayoutPopupWindow) in).getLayoutTitle()
                : String.valueOf(((javax.swing.JComboBox<?>) support.WindowField.of(ui, "LayoutList")).getSelectedItem());

            if (drawn == null)
            {
                javax.swing.JPanel inner = (javax.swing.JPanel) support.WindowField.of(ui, "InnerLayoutPanel");
                drawn = inner.getComponentCount() == 0 ? inner : (java.awt.Container) inner.getComponent(0);
            }

            java.util.Set<Object> own = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            own.addAll(rig.model.getLayout(page).getAll());
            List<org.traincontrol.gui.layout.LayoutLabel> squares = Components.all(drawn,
                org.traincontrol.gui.layout.LayoutLabel.class, l -> l.getComponent() != null);

            return squares.stream().filter(l -> !own.contains(l.getComponent())).count() + " of " + squares.size();
        });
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
        assertThePagesOutlastASyncWith("/config/gleisbild.cs2");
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
        assertThePagesOutlastASyncWith("/config/gleisbilder/Main.cs2");
    }

    /** With `path` cut short at every request, a Sync keeps every page as it was, re-adds a locomotive and warns. */
    private void assertThePagesOutlastASyncWith(String path) throws Exception
    {
        final java.util.Map<String, Object> pages = new java.util.HashMap<>();

        for (String name : rig.model.getLayoutList()) pages.put(name, rig.model.getLayout(name));

        assertTrue(pages.containsKey("Main"), "precondition: the station has no page Main: " + pages.keySet());
        assertTrue(rig.model.deleteLoc("ALCO UP"), "precondition: the station's locomotive is not here");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            rig.station.cutOff = path;
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(answering.awaitAsked(1, 60000), "the Sync said nothing");
            Components.settle();

            String said = answering.asked().get(0);

            assertTrue(said.contains(I18n.t("ui.infoSyncPartial")), "the Sync did not say part of the data was left"
                + " as it was: " + said);
            assertEquals(answering.questions().get(0).type, javax.swing.JOptionPane.WARNING_MESSAGE, "not as a warning");
            assertTrue(rig.model.getLocByName("ALCO UP") != null, "the Sync did not sync the locomotives");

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
        final File empty = new File(root, "empty");
        final File changing = new File(root, "changing");

        // An empty index reads as a layout with no pages; Open Layout refuses one, so the preference names it
        assertTrue(new File(empty, "config").mkdirs(), "precondition: no folder for the empty layout");
        Files.write(new File(empty, "config/gleisbild.cs2").toPath(), new byte[0]);
        Trees.copyForTheRun(new File("test/test_layout"), changing);
        LayoutFileActions.layoutFolderIs(empty.getPath());

        final CountDownLatch read = new CountDownLatch(1);

        SwingUtilities.invokeAndWait(() -> ui.layoutEditingCompleteThen(read::countDown));
        assertTrue(read.await(30, TimeUnit.SECONDS) && rig.model.getLayoutList().isEmpty(),
            "precondition: the folder with no pages left pages in use");
        Components.settle();

        final java.util.function.Supplier<String> about = () -> testRecentLayouts.everythingAbout(ui)
            .replaceFirst("(?s)\nAutonomy menu: .*", "");
        final String was = about.get();

        try (AutoCloseable hook = testRecentLayouts.indexGoneWhenTheSyncReads(changing))
        {
            List<String> said = testRecentLayouts.openLayout(ui, changing);

            assertEquals(said, testRecentLayouts.REFUSED, "a folder that failed in the sync was not said to fail: "
                + said);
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
    @SuppressWarnings("unchecked")
    public void testASessionWithNoPagesKeepsThePageWindowsRemembered() throws Exception
    {
        final java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();
        final boolean rememberWas = prefs.getBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);
        final String key = Preference.PAGE_TITLES.key + "_"
            + ((java.util.Map<String, Integer>) Reflect.get(TrainControlUI.class, ui, "layoutSizes")).values().iterator().next();
        final String remembered = rig.model.getLayoutList().get(0);

        prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);
        prefs.put(key, remembered);

        try
        {
            rig.model.clearLayouts();
            SwingUtilities.invokeAndWait(() -> Reflect.<String>call(TrainControlUI.class, ui, "saveState", false));

            assertEquals(prefs.get(key, null), remembered, "an exit with no pages forgot the page window remembered");
        }
        finally
        {
            prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, rememberWas);
            prefs.remove(key);
            rig.model.refreshLayouts();
        }
    }

    /** Layouts &gt; Open Layout's own method on `folder`, once its pages are in. */
    private void openTheFolder(File folder) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> ui.openLayoutFolder(folder));

        assertTrue(Components.waitFor(() -> rig.model.getLayoutList().contains("1 - Main"), 60000),
            "precondition: the folder of this computer's did not open");

        Components.settle();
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
