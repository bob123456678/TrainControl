package ui;

import java.awt.Window;
import java.awt.event.ActionEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Handler;
import java.util.logging.Logger;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.LayoutSandbox;
import support.LogTap;
import support.PageWindowTest;
import support.Reflect;
import support.TestStation;
import support.Trees;

/**
 * A new layout from the sample is refused in a folder that itself holds a layout, at Create New Layout and at the
 * question a start asks, and nothing changes; every other folder gets the sample, and a first launch opens a layout it
 * finds without adding to it.  Each claim starts with A, a copy of the test layout, open.
 */
public class testANewLayoutNeverReplacesOne
{
    private static final String CREATE = "initializeLocalLayoutMenuItem", OPEN = "chooseLocalDataFolderMenuItem";
    private static final List<String> SAMPLE_PAGES = Collections.singletonList("Page 1");

    private LayoutSandbox sandbox;
    private MarklinControlStation model;
    private TrainControlUI ui;
    private File root;
    private String recentWas;
    private String lastLocalWas;

    @BeforeClass
    public void openTheWindow() throws Exception
    {
        support.Display.needed("the doors are menu items of the main window");

        recentWas = Preference.node().get(Preference.RECENT_LAYOUTS.key, null);
        lastLocalWas = Preference.node().get(Preference.LAST_LOCAL_LAYOUT.key, null);
        root = Files.createTempDirectory("tc-new-layout").toFile().getCanonicalFile();
        sandbox = LayoutSandbox.open();
        model = TestStation.simulatedWithWindow();
        ui = (TrainControlUI) model.getGUI();
        Components.settle();
    }

    @AfterClass(alwaysRun = true)
    public void closeTheWindow() throws Exception
    {
        try
        {
            if (ui != null) SwingUtilities.invokeAndWait(ui::dispose);
            if (model != null) model.stop();
            if (root != null) Trees.delete(root);
        }
        finally
        {
            putBack(Preference.RECENT_LAYOUTS, recentWas);
            putBack(Preference.LAST_LOCAL_LAYOUT, lastLocalWas);
            if (sandbox != null) sandbox.close();
        }
    }

    @BeforeMethod
    public void openA() throws Exception
    {
        if (!sandbox.getFolder().getPath().equals(ui.localLayoutPath()))
        {
            SwingUtilities.invokeAndWait(() -> ui.openLayoutFolder(sandbox.getFolder()));
        }

        Components.settle();
        assertEquals(ui.localLayoutPath(), sandbox.getFolder().getPath(), "precondition: A is not open");
    }

    /**
     * Create New Layout on a folder with a layout says so, and leaves its files, the layout open, Recent Layouts and
     * the menu item as they were.
     *
     * MUTATION: leave `refuseOverALayout` out of `LayoutFileActions.initializeLocalLayoutMenuItemActionPerformed`.
     */
    @Test(timeOut = 120000)
    public void testCreateNewLayoutRefusesAFolderWithALayout() throws Exception
    {
        File taken = aLayout("taken");
        List<String> asked = Arrays.asList(I18n.t("layout.ui.infoSelectFolderForNewLayout"), refusal(taken));

        nothingChanges(taken, () ->
        {
            assertEquals(attended(() -> press(CREATE, taken, 2)), asked, "Create New Layout");
            return null;
        });

        assertTrue(((JMenuItem) Reflect.get(TrainControlUI.class, ui, CREATE)).isEnabled(), "the item stays gray");
    }

    /**
     * With nobody there the refusal is logged and not shown, or an unattended run would stop at it.
     *
     * MUTATION: in `LayoutFileActions.refuseOverALayout`, show the message whatever `unattended` says.
     */
    @Test(timeOut = 120000)
    public void testWithNobodyThereTheRefusalIsLogged() throws Exception
    {
        File taken = aLayout("taken with nobody there");
        List<String> logged = Collections.synchronizedList(new ArrayList<>());
        Handler tap = LogTap.messagesInto(logged);
        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);

        try
        {
            nothingChanges(taken, () ->
            {
                assertEquals(press(CREATE, taken, 1).size(), 1, "more was shown than the hint before the chooser");
                return null;
            });
            assertTrue(logged.contains(refusal(taken)), "not logged: " + logged);
        }
        finally
        {
            Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);
        }
    }

    /**
     * Yes to the question a start asks, with no layout folder set and with one that would not read, is refused the
     * same way; Open Layout then opens the folder it named.
     *
     * MUTATION: leave `refuseOverALayout` out of `TrainControlUI.createAndApplyEmptyLayout`.
     */
    @Test(timeOut = 120000)
    public void testTheQuestionAtTheStartRefusesAFolderWithALayout() throws Exception
    {
        File taken = aLayout("taken at the start");
        String unread = new File(root, "unread").getPath();

        try
        {
            for (String folder : new String[] {"", unread})
            {
                Preference.node().put(Preference.LAYOUT_FOLDER.key, folder);

                String question = folder.isEmpty() ? I18n.f("layout.ui.confirmInitializeTrackDiagram", taken.getPath())
                    : I18n.f("layout.ui.confirmDemoLayoutFolderUnread", unread, taken.getPath());

                nothingChanges(taken, () ->
                {
                    assertEquals(attended(() -> during(null, 2, () -> ui.createAndApplyEmptyLayout(taken.getPath(), true))),
                        Arrays.asList(question, refusal(taken)), "the question at the start");
                    return null;
                });
            }

            assertEquals(attended(() -> press(OPEN, taken, 0)), new ArrayList<String>(), "Open Layout right after");
            isOpen(taken, model.getLayoutList());
        }
        finally
        {
            Preference.node().put(Preference.LAYOUT_FOLDER.key, sandbox.getFolder().getPath());
            SwingUtilities.invokeAndWait(() -> ui.openLayoutFolder(sandbox.getFolder()));
        }
    }

    @DataProvider
    public Object[][] foldersWithoutALayoutOfTheirOwn() throws Exception
    {
        File empty = new File(root, "empty"), other = new File(root, "other files");
        assertTrue(empty.mkdirs() && other.mkdirs());
        Files.write(new File(other, "notes.txt").toPath(), "mine".getBytes(StandardCharsets.UTF_8));

        return new Object[][] {{new File(root, "new"), null}, {empty, null}, {other, null},
            {aLayout("parent/layout").getParentFile(), null}, {new File(aLayout("outer"), "inside"), new File(root, "outer")}};
    }

    /**
     * Create New Layout puts the sample in a folder that is new, is empty, has other files, or only contains a layout or
     * sits inside one, and changes no file already there.
     *
     * MUTATION: in `CS2File.holdsALayout`, answer for the parent folder too, or for any subfolder.
     */
    @Test(timeOut = 120000, dataProvider = "foldersWithoutALayoutOfTheirOwn")
    public void testAnyOtherFolderGetsTheSample(File folder, File around) throws Exception
    {
        File watched = around == null ? folder : around;
        Map<String, String> was = watched.exists() ? PageWindowTest.fingerprint(watched) : Collections.emptyMap();

        assertEquals(attended(() -> press(CREATE, folder, 1)).size(), 1, "more than the folder was asked about");
        isOpen(folder, SAMPLE_PAGES);
        assertTrue(PageWindowTest.fingerprint(watched).entrySet().containsAll(was.entrySet()), "a file already there changed");
    }

    /**
     * A sample that could not be unpacked whole leaves no layout behind, so Create New Layout works in that folder once
     * what stopped it is gone.
     *
     * MUTATION: in `LayoutFileActions.unzipFile`, leave the page index in the archive's order.
     */
    @Test(timeOut = 120000)
    public void testATryThatBrokeOffCanBeMadeAgain() throws Exception
    {
        File folder = new File(root, "broken off");
        File inTheWay = new File(folder, "config/gleisbilder");
        assertTrue(inTheWay.getParentFile().mkdirs() && inTheWay.createNewFile());

        assertEquals(attended(() -> press(CREATE, folder, 2)).get(1), I18n.t("layout.ui.errorInitializeDemoLayout"));
        assertTrue(new File(folder, "config/autonomy/setup.json").isFile(), "precondition: nothing was unpacked");

        assertTrue(inTheWay.delete());
        assertEquals(attended(() -> press(CREATE, folder, 1)).size(), 1, "the second try was not let through");
        isOpen(folder, SAMPLE_PAGES);
    }

    /**
     * A first launch, which asks nothing, opens a layout already in its folder and leaves the folder as Open Layout
     * leaves a copy of it, whether or not it has an autonomy setup; a folder that is not there gets the sample.
     *
     * MUTATION: leave the `holdsALayout` line out of `LayoutFileActions.initializeEmptyLayout`, and the sample's page and
     * configuration are added; or refuse there whatever `verify` says, and A stays open.
     */
    @Test(timeOut = 120000)
    public void testAFirstLaunchOpensALayoutItFindsAndAddsNothing() throws Exception
    {
        for (boolean setup : new boolean[] {true, false})
        {
            File found = aLayout("found " + setup), opened = aLayout("opened " + setup);

            if (!setup) for (File each : new File[] {found, opened}) Trees.delete(new File(each, "config/autonomy"));

            press(OPEN, opened, 0);
            List<String> pages = new ArrayList<>(model.getLayoutList());

            assertEquals(attended(() -> firstLaunchIn(found)), new ArrayList<String>(), "a first launch said something");
            isOpen(found, pages);
            assertEquals(PageWindowTest.fingerprint(found), PageWindowTest.fingerprint(opened), "with a setup: " + setup);
        }

        File missing = new File(root, "first launch");
        assertEquals(attended(() -> firstLaunchIn(missing)), new ArrayList<String>(), "a first launch said something");
        isOpen(missing, SAMPLE_PAGES);
    }

    /**
     * A first launch completes a folder with nothing but the sample's page index, left by an older version that stopped
     * while unpacking, and keeps that index; an index of the user's own gets no file.
     *
     * MUTATION: in `LayoutFileActions.initializeEmptyLayout`, ask `holdsALayout` alone, or leave out the page's name.
     */
    @Test(timeOut = 120000)
    public void testAFirstLaunchCompletesASampleThatWasNotUnpackedWhole() throws Exception
    {
        File unfinished = new File(root, "unfinished"), own = new File(root, "own index");
        onlyAnIndex(unfinished, "Page 1");
        Map<String, String> owns = onlyAnIndex(own, "Main");

        assertEquals(attended(() -> firstLaunchIn(unfinished)), new ArrayList<String>(), "the sample was not completed");
        isOpen(unfinished, SAMPLE_PAGES);
        assertTrue(new String(Files.readAllBytes(new File(unfinished, "config/gleisbild.cs2").toPath()), StandardCharsets.UTF_8)
            .contains(".major=7"), "the sample's index replaced the one there");

        assertEquals(attended(() -> during(null, 1, () -> ui.createAndApplyEmptyLayout(own.getPath(), false))),
            Collections.singletonList(I18n.t("layout.ui.errorInitializeDemoLayout")), "over an index of the user's own");
        assertEquals(PageWindowTest.fingerprint(own), owns, "a file was added beside an index of the user's own");
    }

    private static Map<String, String> onlyAnIndex(File folder, String page) throws Exception
    {
        assertTrue(new File(folder, "config").mkdirs());
        Files.write(new File(folder, "config/gleisbild.cs2").toPath(), ("[gleisbild]\r\nVersion\r\n .major=7\r\ngroesse\r\n"
            + "zuletztBenutzt\r\n .name=" + page + "\r\nseite\r\n .name=" + page + "\r\n").getBytes(StandardCharsets.UTF_8));

        return PageWindowTest.fingerprint(folder);
    }

    /** Names of a folder or page that a URL would read as something else, and plain ones. */
    @DataProvider
    public Object[][] namesAURLReadsOtherwise()
    {
        return new Object[][] {{"50% a"}, {"a #1"}, {"a%20b"}, {"a+b [1] {0} ^&"}, {"\u00dcber \u0141\u00f3d\u017a"}};
    }

    /**
     * Whatever its folder and its pages are called, a layout is created, opened again by Open Layout with every page
     * read, and saved in the files it was read from; a route's new ID reaches the page's file too.
     *
     * MUTATION: in `MarklinControlStation.syncLayoutsFromConfiguredSource`, `CS2File.opensAsALayout` or
     * `CS2File.getLayoutURL`, put the name into the URL as it is.
     */
    @Test(timeOut = 120000, dataProvider = "namesAURLReadsOtherwise")
    public void testAnyFolderAndPageNameWorks(String name) throws Exception
    {
        File folder = new File(root, "named/" + name);

        assertEquals(attended(() -> press(CREATE, folder, 1)).size(), 1, "Create New Layout in " + name);
        isOpen(folder, SAMPLE_PAGES);

        SwingUtilities.invokeAndWait(() -> ui.openLayoutFolder(sandbox.getFolder()));
        Components.settle();

        File page = new File(folder, "config/gleisbilder/Page 1.cs2"), second = new File(folder, "config/gleisbilder/" + name + ".cs2");
        Files.copy(page.toPath(), second.toPath());
        Files.write(new File(folder, "config/gleisbild.cs2").toPath(), ("seite\r\n .id=1\r\n .name=" + name + "\r\n")
            .getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.APPEND);

        assertEquals(attended(() -> press(OPEN, folder, 0)), new ArrayList<String>(), "Open Layout of " + name);
        isOpen(folder, Arrays.asList("Page 1", name));
        assertEquals(((CS2File) Reflect.get(MarklinControlStation.class, model, "fileParser")).localLayoutFolder(), folder.getPath(),
             "the folder its pages are read from");

        for (File file : new File[] {page, second})
        {
            LayoutDiagram diagram = model.getLayout(file.getName().replace(".cs2", ""));
            assertTrue(!diagram.isUnreadable(), file + " was not read");
            assertEquals(Reflect.method(MarklinControlStation.class, "pathOf", String.class).invoke(null, diagram.getUrl()),
                file.getPath(), "the page's file, as a route's new ID that could not be written names it");

            Files.write(file.toPath(), new byte[0]);
            diagram.saveChanges(null, false);
            assertTrue(file.length() > 100, file + " was not saved");
        }
    }

    /**
     * A later start with no layout folder set and nobody to ask takes the first launch's answer: the layout found is
     * opened, not refused.
     *
     * MUTATION: in `TrainControlUI.createAndApplyEmptyLayout`, ask `refuseOverALayout` whoever answered.
     */
    @Test(timeOut = 120000)
    public void testAStartWithNobodyThereOpensALayoutItFinds() throws Exception
    {
        File found = aLayout("found with nobody there");
        List<String> pages = new ArrayList<>(model.getLayoutList());

        Preference.node().put(Preference.LAYOUT_FOLDER.key, "");

        assertEquals(during(null, 0, () -> ui.createAndApplyEmptyLayout(found.getPath(), true)), new ArrayList<String>());
        isOpen(found, pages);
    }

    private List<String> firstLaunchIn(File folder) throws Exception
    {
        return during(null, 0, () -> ui.createAndApplyEmptyLayout(folder.getPath(), false));
    }

    /** Presses the menu item, choosing `folder`, and gives back what was asked. */
    private List<String> press(String item, File folder, int questions) throws Exception
    {
        JMenuItem door = (JMenuItem) Reflect.get(TrainControlUI.class, ui, item);

        return during(folder, questions, () -> door.getActionListeners()[0].actionPerformed(
            new ActionEvent(door, ActionEvent.ACTION_PERFORMED, "")));
    }

    /** What is asked, each question answered with its first button, until `questions` were and the window is idle. */
    private List<String> during(File chosen, int questions, Runnable action) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)).choosing(chosen))
        {
            SwingUtilities.invokeAndWait(action);
            assertTrue(answering.awaitAsked(questions, 30000), "asked only " + answering.asked());

            // Twice, as a dialog that closes may post the work that comes next
            assertTrue(Components.waitFor(() -> idle() && idle(), 30000), "never idle, asked " + answering.asked());

            return new ArrayList<>(answering.asked());
        }
    }

    /** Whether no dialog is up and no sync runs, once what is posted has run. */
    private boolean idle()
    {
        Components.settle();

        return Components.onTheEventThread(() -> !((AtomicBoolean) Reflect.get(TrainControlUI.class, ui, "syncInFlight")).get()
            && Arrays.stream(Window.getWindows()).noneMatch(w -> w instanceof JDialog && w.isShowing()));
    }

    /** Runs with somebody there to answer, which a test run says there is not. */
    private static <T> T attended(Callable<T> work) throws Exception
    {
        Reflect.call(TrainControlUI.class, null, "setUnattended", false);

        try
        {
            return work.call();
        }
        finally
        {
            Reflect.call(TrainControlUI.class, null, "setUnattended", true);
        }
    }

    /** The window (`everythingAbout`), and every file of the folder and of A, are the same after the work. */
    private void nothingChanges(File folder, Callable<?> work) throws Exception
    {
        String was = testRecentLayouts.everythingAbout(ui);
        Map<String, String> files = PageWindowTest.fingerprint(folder), open = PageWindowTest.fingerprint(sandbox.getFolder());

        work.call();

        assertEquals(testRecentLayouts.everythingAbout(ui), was, "the window changed");
        assertEquals(PageWindowTest.fingerprint(folder), files, "the folder changed");
        assertEquals(PageWindowTest.fingerprint(sandbox.getFolder()), open, "the layout open changed");
    }

    private void isOpen(File folder, List<String> pages)
    {
        assertEquals(ui.localLayoutPath(), folder.getPath(), "another layout is open");
        assertEquals(model.getLayoutList(), pages, "its pages");
    }

    private static String refusal(File folder)
    {
        return I18n.f("layout.ui.errorFolderHasADiagram", folder.getPath());
    }

    private File aLayout(String name) throws Exception
    {
        File copy = new File(root, name);
        Trees.copyForTheRun(new File("test/test_layout"), copy);

        return copy;
    }

    private static void putBack(Preference preference, String value)
    {
        if (value == null) Preference.node().remove(preference.key);
        else Preference.node().put(preference.key, value);
    }
}
