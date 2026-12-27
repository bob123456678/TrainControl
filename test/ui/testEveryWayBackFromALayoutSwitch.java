package ui;

import java.awt.Window;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.Display;
import support.EditorWindow;
import support.MainWindow;
import support.Mouse;
import support.PageWindow;
import support.StandInStation;
import support.StationRig;
import support.Trees;

/**
 * MT-996's layout switches, each followed by every other way to another layout, in a window started on a stand-in
 * CS3's layout: the layout chosen is the one shown, and no page window of the layout left stays open.  A and B are two
 * copies of the test layout, so their pages share names, the case where a stale page window would find a page.
 */
public class testEveryWayBackFromALayoutSwitch
{
    private File root;
    private StationRig rig;
    private TrainControlUI ui;
    private File a;
    private File b;
    private int made;

    @BeforeMethod
    public void openOnTheStation() throws Exception
    {
        Display.needed("the doors are menu items of the main window");

        root = Files.createTempDirectory("tc-way-back").toFile();
        a = new File(root, "A");
        b = new File(root, "B");
        Trees.copyForTheRun(new File("test/test_layout"), a);
        Trees.copyForTheRun(new File("test/test_layout"), b);

        rig = new StationRig(root, StandInStation.cs3("260", null), true, true);
        ui = rig.ui();

        assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().isEmpty(), 30000),
            "precondition: the window did not read the station's pages");
        recentLayoutsAre(a, b);
        Components.settle();
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws Exception
    {
        try
        {
            EditorWindow.closeAll();
            StationRig.closeThePageWindows();

            if (ui != null) Components.run(ui::dispose);
        }
        finally
        {
            if (rig != null) rig.close();
            Trees.delete(root);
        }
    }

    /**
     * With two page windows open before every switch, each switch of MT-996 (Open Layout, Recent Layouts, Create New
     * Layout, Switch to Central Station Layout, Download) is followed by each way back (Recent Layouts, Open Layout,
     * Create New Layout, Switch to Central Station Layout), and every one lands on the layout chosen.
     *
     * MUTATION: leave out the `initializeTrackDiagram(true)` of `TrainControlUI.openLayoutFolder`'s event-thread half,
     * and the window keeps the station's page box after Open Layout, so the doors that follow fail.
     */
    @Test(timeOut = 360000)
    public void testEverySwitchWithPageWindowsOpenLeavesEveryWayBack() throws Exception
    {
        everySwitchThenEveryWayBack(true);
    }

    /**
     * The same with no page window open.
     *
     * MUTATION: as above.
     */
    @Test(timeOut = 360000)
    public void testEverySwitchLeavesEveryWayBack() throws Exception
    {
        everySwitchThenEveryWayBack(false);
    }

    private void everySwitchThenEveryWayBack(boolean withWindows) throws Exception
    {
        List<String> wrong = new ArrayList<>();

        for (Door first : Door.values())
        {
            for (Door back : new Door[] {Door.RECENT, Door.OPEN, Door.CREATE, Door.STATION})
            {
                if (first == Door.STATION && back == Door.STATION) continue;

                // Download needs the station's layout, every other switch a local one
                if (first == Door.DOWNLOAD && !ui.isRemoteLayout())
                {
                    assertLands(Door.STATION, null, "setting up on the station's layout");
                }
                else if (first != Door.DOWNLOAD && !a.getPath().equals(ui.localLayoutPath()))
                {
                    assertLands(Door.OPEN, a, "setting up on A");
                }

                if (withWindows) twoPageWindows();
                String one = whatIsWrongAfter(first);

                if (withWindows) twoPageWindows();
                String two = whatIsWrongAfter(back);

                if (one != null || two != null) wrong.add(first + " then " + back + ": " + one + " / " + two);
            }
        }

        assertEquals(wrong, new ArrayList<String>(), "a way back did not land on the layout chosen");
    }

    /**
     * Opening a layout while a sync runs is refused on screen, at Recent Layouts, at Create New Layout and at Switch to
     * Central Station Layout, and the layout open stays the one open: the sync it needs would be turned away, reading
     * nothing, while the window took the new folder for the layout and logged it loaded (MT-996).  The log says which
     * folder Recent Layouts was asked for, before any gate, so a choice that seems to do nothing shows whether it arrived.
     *
     * MUTATION: leave out the `refuseWhileASyncRuns()` of `TrainControlUI.openLayoutFolder`, and Recent Layouts says
     * nothing and records B as the layout open over A's pages; leave it out of `createAndApplyEmptyLayout`, and Create
     * New Layout does the same; leave out the log line of `LayoutMenus.openRecentLayout`, and the log does not name B; leave it
     * out of `switchCSLayoutMenuItemActionPerformed`, and Switch to Central Station Layout clears the pages and says nothing.
     */
    @Test(timeOut = 120000)
    public void testOpeningALayoutWhileASyncRunsSaysSoAndChangesNothing() throws Exception
    {
        assertLands(Door.RECENT, a, "setting up on A");

        AtomicBoolean syncing = MainWindow.part(ui, "syncInFlight");
        String running = I18n.t("ui.infoSyncAlreadyRunning");

        syncing.set(true);
        rig.takeLog();

        try
        {
            for (Door door : new Door[] {Door.RECENT, Door.CREATE, Door.STATION})
            {
                File target = door.target(this, b);

                try (Answering answering = Answering.start(message -> Answering.pressAt(0)).choosing(target))
                {
                    press(door, target);
                    assertTrue(answering.awaitAsked(door == Door.CREATE ? 2 : 1, 15000)
                        && answering.asked().contains(running), door + " did not say a sync is running: "
                        + answering.asked());
                    Components.settle();
                }

                assertEquals(String.valueOf(ui.localLayoutPath()), a.getPath(),
                    door + " while a sync runs took another folder for the layout open");

                if (door == Door.RECENT)
                {
                    String asked = I18n.f("ui.main.toolbar.infoOpeningRecentLayout", b.getPath());
                    List<String> log = rig.takeLog();

                    assertTrue(log.stream().anyMatch(line -> line.endsWith(asked)), "the log does not say " + asked
                        + ": " + log);
                }
            }
        }
        finally
        {
            syncing.set(false);
        }

        assertLands(Door.RECENT, b, "Recent Layouts once the sync had ended");
    }

    /**
     * After Recent Layouts says a folder is gone, each other folder it lists still opens from it (MT-996): Adam chose a
     * folder that had been removed, was told so, and from then on nothing happened when he chose another.
     *
     * MUTATION: take the `!` off the `equals` in `LayoutMenus.forgetRecentLayout`, so it keeps the gone folder alone,
     * and Recent Layouts no longer shows B.
     */
    @Test(timeOut = 120000)
    public void testAfterAGoneFolderTheOthersStillOpen() throws Exception
    {
        assertLands(Door.RECENT, a, "setting up on A");

        File gone = new File(root, "gone");

        recentLayoutsAre(a, gone, b);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            chooseFromRecentLayouts(gone);
            assertTrue(answering.awaitAsked(1, 15000), "choosing a folder that is gone said nothing");
            assertEquals(answering.asked().get(0), I18n.f("ui.main.toolbar.errorRecentLayoutGone", gone.getPath()));
            Components.settle();
        }

        assertLands(Door.RECENT, b, "Recent Layouts after a gone folder was said");
        assertLands(Door.RECENT, a, "Recent Layouts a second time after a gone folder was said");
    }

    /**
     * The gray diagram tab, Auto tab, Edit button and Edit/Add Pages... each say in their tooltip why (D537), on the
     * station's layout, on a folder with nothing loaded, on one whose setup will not read, on a station with no diagram
     * and with an editor open; each has its own tooltip back once it can be used.
     *
     * MUTATION: leave `sayWhyTheTabsAreGray` out of `setDiagramTabEnabled` or `setAutoTabEnabled`, drop its isEnabledAt
     * or session questions, or leave the button's tooltip out of `EditorWindows.applyLayoutEditingAvailability`.
     */
    @Test(timeOut = 180000)
    public void testWhatIsGraySaysWhyThroughTheSwitches() throws Exception
    {
        final String diagram = I18n.t("ui.tooltip.Layout"), edit = I18n.t("ui.main.tooltip.editLayout");
        final String none = I18n.t("layout.ui.tooltipNoDiagramYet");
        final String localOnly = I18n.t("layout.ui.errorEditingOnlySupportedForLocalFiles");
        final String needsLoaded = I18n.t("autosetup.ui.tooltipNeedsLoaded");

        assertTooltips("on the station's layout", diagram, I18n.t("autosetup.ui.tooltipNeedsLocalLayout"), localOnly);

        assertLands(Door.OPEN, a, "setting up on A");
        assertTooltips("on a folder with nothing loaded", diagram, needsLoaded, edit);

        Components.press(MainWindow.part(ui, "editLayoutButton"));
        assertTrue(Components.waitFor(() -> !EditorWindow.editors().isEmpty()
            && EditorWindow.editors().get(0).isShowing(), 30000), "precondition: Edit opened no editor");
        assertTooltips("with an editor open", diagram, needsLoaded, I18n.t("autosetup.ui.errorEditorAlreadyOpen"));

        final Window editor = EditorWindow.editors().get(0);

        SwingUtilities.invokeLater(() -> editor.dispatchEvent(new WindowEvent(editor, WindowEvent.WINDOW_CLOSING)));
        assertTooltips("with the editor closed", diagram, needsLoaded, edit);

        // The station has no track diagram stored and no folder is open, as on a first start: an open one would stay
        rig.station.instead.put("/config/gleisbild.cs2",
            "[gleisbild]\nversion\n .major=1\n".getBytes(StandardCharsets.UTF_8));
        StationRig.layoutFolder("");
        go(Door.STATION, null);
        assertTrue(rig.model.getLayoutList().isEmpty(), "precondition: the station still has pages: " + state());
        assertTooltips("with no diagram", none, I18n.t("autosetup.ui.tooltipNoLayout"), none);
        assertFalse(MainWindow.<JTabbedPane>part(ui, "KeyboardTab").isEnabledAt(1),
            "precondition: the diagram tab is not gray");
        assertEquals(plain(Components.onTheEventThread(() ->
        {
            ui.layoutMenus().guardLayoutMenu();

            return ui.layoutMenus().managePagesItem().getToolTipText();
        })), none, "the gray Edit/Add Pages...");

        assertLands(Door.OPEN, b, "a folder again");
        assertTooltips("on a folder again", diagram, needsLoaded, edit);

        assertLands(Door.CREATE, null, "a new layout, with its sample setup");
        assertTooltips("with the sample not loaded", diagram, needsLoaded, edit);
        Components.run(() -> ui.getAutonomyViewerPanel().loadActive());
        assertTooltips("with a configuration loaded", diagram, I18n.t("ui.tooltip.FullAutomation"), edit);

        assertLands(Door.OPEN, a, "away from the loaded one");
        assertTooltips("with it unloaded", diagram, needsLoaded, edit);

        Files.write(new File(b, "config/autonomy/setup.json").toPath(), "{ broken".getBytes(StandardCharsets.UTF_8));
        assertLands(Door.OPEN, b, "a folder whose setup will not read");
        assertTooltips("on a setup that will not read", diagram, I18n.f("autosetup.ui.errorSetupUnreadable",
            ui.whyTheSetupCannotBeRead()), edit);
    }

    /** The tooltips of the diagram tab, the Auto tab and Edit, once they are these. */
    private void assertTooltips(String when, String diagram, String autonomy, String edit)
    {
        final JTabbedPane tabs = MainWindow.part(ui, "KeyboardTab");
        final List<String> wanted = Arrays.asList(plain(diagram), plain(autonomy), plain(edit));
        final Callable<List<String>> now = () -> Arrays.asList(plain(tabs.getToolTipTextAt(1)),
            plain(tabs.getToolTipTextAt(2)), plain(MainWindow.control(ui, "editLayoutButton").getToolTipText()));

        Components.waitFor(() -> wanted.equals(Components.onTheEventThread(now)), 10000);
        assertEquals(Components.onTheEventThread(now), wanted, when);
    }

    /** A tooltip without the page that wraps it. */
    private static String plain(String tip)
    {
        return String.valueOf(tip).replaceAll("<[^>]*>", "").replace("&gt;", ">").replace("&lt;", "<").replace("&amp;", "&")
            .replaceAll("\\s+", " ").trim();
    }

    // ---------------------------------------------------------------- the doors

    /** The doors, as the user presses them: each its menu item's own handler, its questions answered. */
    private enum Door
    {
        OPEN("openLayout"), RECENT(null), CREATE("createLayout"), STATION("switchToCSLayout"),
            DOWNLOAD("downloadCSLayout");

        /** What the Layouts menu calls it, less the start of the bundle key; null for Recent Layouts, a menu. */
        private final String item;

        Door(String item)
        {
            this.item = item;
        }

        /** The folder a press toward `asked` opens: a new one for Create New Layout and Download, none for the station. */
        File target(testEveryWayBackFromALayoutSwitch t, File asked)
        {
            if (this == STATION) return null;

            return this == CREATE || this == DOWNLOAD ? new File(t.root, name() + (++t.made)) : asked;
        }
    }

    private void press(Door door, File folder)
    {
        if (door == Door.RECENT) chooseFromRecentLayouts(folder);
        else
        {
            JMenuItem item = MainWindow.menuItem(ui, "ui.main.toolbar.layouts", "ui.main.toolbar." + door.item);

            SwingUtilities.invokeLater(() -> StationRig.fire(item));
        }
    }

    /** Presses the door toward `asked` and waits for it to settle; null when it landed, else what it left. */
    private String go(Door door, File asked)
    {
        File folder = door.target(this, asked);

        if (door == Door.DOWNLOAD) folder.mkdirs();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)).choosing(folder))
        {
            press(door, folder);

            String where = folder == null ? "" : folder.getPath();
            boolean switched = Components.waitFor(() -> where.equals(ui.isRemoteLayout() ? ""
                : String.valueOf(ui.localLayoutPath())) && !rig.model.getLayoutList().isEmpty(), 20000);

            Components.waitFor(() -> StationRig.busyWindow() != null, 2000);
            Components.waitFor(() -> StationRig.busyWindow() == null, 60000);
            Components.settle();

            return switched ? null : "not on " + (folder == null ? "the station" : folder.getName()) + " but "
                + state() + ", asked " + answering.asked();
        }
    }

    private void assertLands(Door door, File asked, String what)
    {
        assertEquals(go(door, asked), null, what);
    }

    /** Presses the door toward the folder not open: where it landed instead, or a page box or page windows left; or null. */
    private String whatIsWrongAfter(Door door)
    {
        String went = go(door, a.getPath().equals(ui.localLayoutPath()) ? b : a);

        if (went != null) return went;

        List<String> listed = StationRig.pagesListed(ui);
        List<String> pages = rig.model.getLayoutList();

        if (!listed.equals(pages)) return door + " lists " + listed + " for the pages " + pages;

        List<String> windows = StationRig.pageWindows();

        return windows.isEmpty() ? null : door + " left the page windows " + windows;
    }

    private static void recentLayoutsAre(File... folders)
    {
        List<String> paths = new ArrayList<>();

        for (File folder : folders) paths.add(folder.getPath());

        TrainControlUI.getPrefs().put(Preference.RECENT_LAYOUTS.key, String.join("\n", paths));
    }

    /**
     * Chooses the folder from Layouts &gt; Recent Layouts with the mouse, as a person does: a click on Layouts, the
     * pointer onto Recent Layouts until its submenu shows, then a click on the item showing in it.
     */
    private void chooseFromRecentLayouts(File folder)
    {
        final JMenu layouts = MainWindow.menu(ui, "ui.main.toolbar.layouts");
        final JMenu recent = (JMenu) MainWindow.menuItem(ui, "ui.main.toolbar.layouts",
            "ui.main.toolbar.recentLayouts");

        Mouse.click(layouts);
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(layouts::isPopupMenuVisible), 5000),
            "a click on Layouts did not open it");

        Mouse.enter(recent);
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(recent::isPopupMenuVisible), 5000),
            "pointing at Recent Layouts did not open it");

        JMenuItem item = Components.onTheEventThread(() -> Components.find(recent.getPopupMenu(), JMenuItem.class,
            each -> each.isShowing() && each.getToolTipText() != null
                && each.getToolTipText().replaceAll("<[^>]*>", "").trim().equals(folder.getPath())));

        assertTrue(item != null, "Recent Layouts does not show " + folder);
        Mouse.click(item);
    }

    /** S then M on the page shown, as the user opens two page windows. */
    private void twoPageWindows() throws Exception
    {
        PageWindow.open(ui);
        Components.press(MainWindow.part(ui, "mediumButton"));
        assertTrue(Components.waitFor(() -> StationRig.pageWindows().size() == 2, 10000),
            "two page windows did not open: "
            + StationRig.pageWindows());
    }

    private String state()
    {
        return "folder " + ui.localLayoutPath() + ", pages " + rig.model.getLayoutList() + ", page windows "
            + StationRig.pageWindows();
    }
}
