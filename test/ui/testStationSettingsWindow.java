package ui;

import java.awt.Color;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.automation.StandingRules;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.automationui.StationPreset;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.SegmentedControl;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.widgets.PillButton;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.gui.util.ControlHints;
import support.Answering;
import support.Components;
import support.Narrowed;
import support.Reflect;
import support.StationDoors;

/**
 * The Station Settings window (FR-111, FR-176), pressed as the user presses it on the frozen railway: what it reads, what
 * each control writes, what it grays, and that looking at a square changes nothing.
 *
 * @author Adam
 */
public class testStationSettingsWindow
{
    private static support.FrozenEditor frozen;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static org.json.JSONObject asOpened;

    private static final String PAGE = "1 - Main";

    private LayoutEditor editor;
    private AutonomyEditorPanel panel;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        frozen = support.FrozenEditor.open();
        model = frozen.model;
        ui = frozen.ui;
        session = frozen.session;
        asOpened = frozen.asOpened;
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (frozen != null) frozen.close();
    }

    @BeforeMethod
    public void openTheEditor() throws Exception
    {
        if (frozen == null) throw new SkipException("the class did not set up");

        frozen.putBack();

        editor = frozen.editorOn(PAGE);

        panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
    }

    /** Save closed the editor: an editor on what it wrote, as the next one opened reads. */
    private void reopenOn(AutonomySession saved)
    {
        editor = support.FrozenEditor.editorOn(model, ui, saved, PAGE);

        panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        support.FrozenEditor.dispose(editor);

        editor = null;

        support.AskingWindows.closeEveryDialog();
    }

    // -------------------------------------------------------------------------------------------- looking changes nothing

    /**
     * An untouched station opened, unfolded and closed changes no setup, dirties nothing, and writes no file.
     *
     * MUTATION: have `StationWindowBase.reload` call the panel's `refresh()`, or have closing commit a field unasked by
     * dropping the "unchanged" check in `commit`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAnUntouchedStationOpenedAndClosedChangesNothing() throws Exception
    {
        TileKey square = aStation();

        assertFalse(panel.isDirty(), "precondition: the editor opened dirty");

        String before = setup();
        Map<String, Long> files = filesWritten();

        StationSettingsWindow window = StationDoors.open(panel, square);

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        StationDoors.current(window);

        StationDoors.close(window);

        assertEquals(setup(), before, "looking at a station changed the setup");

        assertFalse(panel.isDirty(), "looking at a station dirtied the setup");

        assertEquals(filesWritten(), files, "looking at a station wrote a file");
    }

    /**
     * A key step in Home or May depart only shows a choice: an arrow asks nothing and changes no setup, and Escape puts
     * the list back with the window still open.  Enter applies what Home shows.
     *
     * MUTATION: have `StationWindowBase.Choice.fireActionEvent` ignore `quiet`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAKeyStepInHomeOrMayDepartChangesNothing() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStationWhereMayDepart());

        for (String name : new String[] {"station.home", "station.depart.0"})
        {
            javax.swing.JComboBox<?> list = StationDoors.part(window, name, javax.swing.JComboBox.class);

            assertTrue(StationDoors.live(window, name) && Components.onTheEventThread(list::getItemCount) > 1,
                "precondition: " + name + " offers no choice");

            Object was = Components.onTheEventThread(list::getSelectedItem);
            int key = Components.onTheEventThread(() -> list.getSelectedIndex() < list.getItemCount() - 1)
                ? java.awt.event.KeyEvent.VK_DOWN : java.awt.event.KeyEvent.VK_UP;

            String before = setup();

            try (Answering answering = Answering.start(message -> null))
            {
                support.Keys.press(list, key);

                assertNotEquals(Components.onTheEventThread(list::getSelectedItem), was, "precondition: the arrow did not step "
                    + name);
                assertEquals(answering.asked(), java.util.Collections.emptyList(), "an arrow in " + name + " asked");
                assertEquals(setup(), before, "an arrow in " + name + " changed the setup");

                support.Keys.press(list, java.awt.event.KeyEvent.VK_ESCAPE);
            }

            assertEquals(Components.onTheEventThread(list::getSelectedItem), was, "Escape did not put " + name + " back");
            assertTrue(Components.onTheEventThread(window::isShowing), "Escape on a stepped " + name + " closed the window");
        }

        String before = setup();
        Object was = stepHome(window);

        try (Answering answering = Answering.start(message -> null))
        {
            support.Keys.press(StationDoors.part(window, "station.home", javax.swing.JComboBox.class),
                java.awt.event.KeyEvent.VK_ENTER);
        }

        assertNotEquals(setup(), before, "Enter on Home changed nothing");
        assertNotEquals(homeShows(window), was, "Enter on Home did not keep the choice");

        StationDoors.close(window);
    }

    /**
     * A choice stepped to in Home is put back, applying nothing, when another window is clicked: the click there
     * is not held up by this window, and the editor's Save saves what the list then shows.
     *
     * MUTATION: have the window's focus listener settle the lists (`commitFields` alone), and this fails.
     */
    @Test(timeOut = 120000)
    public void testAChoiceShownIsPutBackWhenAnotherWindowIsClicked() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        String before = setup();
        Object was = stepHome(window);

        assertEquals(setup(), before, "precondition: the arrow changed the setup");

        StationDoors.toAnotherWindow(window, StationDoors.part(window, "station.home", javax.swing.JComboBox.class));

        assertEquals(homeShows(window), was, "another window clicked left Home showing a choice not made");

        StationDoors.close(window);

        assertEquals(setup(), before, "another window clicked applied the choice shown in Home");
    }

    /**
     * A run starting while May depart shows a stepped choice builds the lists again; the old list's choice is dropped,
     * not applied, so no "no edits while running" message comes up over the run.
     *
     * MUTATION: let `StationWindowBase.Choice.settle` act for a list no longer on screen, and this fails.
     */
    @Test(timeOut = 180000)
    public void testARunStartingWhileAChoiceIsSteppedAsksNothing() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStationWhereMayDepart());

        javax.swing.JComboBox<?> stepped = StationDoors.part(window, "station.depart.0", javax.swing.JComboBox.class);

        Object was = StationDoors.step(stepped);

        assertNotEquals(Components.onTheEventThread(stepped::getSelectedItem), was, "precondition: the arrow did not step May depart");

        String before = setup();

        try (Answering answering = Answering.start(message -> null))
        {
            regression.testNoSetupEditWhileARouteRuns.aRouteRuns(ui, true);

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> !stepped.isDisplayable()), 5000),
                "precondition: the run did not build May depart again");

            // The list taken away had the keyboard, and loses it for good
            StationDoors.loseKeyboard(stepped, false, null);

            assertEquals(answering.asked(), java.util.Collections.emptyList(), "a run starting with May depart stepped asked");
        }
        finally
        {
            regression.testNoSetupEditWhileARouteRuns.aRouteRuns(ui, false);
        }

        assertEquals(setup(), before, "a run starting with May depart stepped wrote the choice");

        StationDoors.close(window);
    }

    /** Steps the Home list; what it showed before. */
    private static Object stepHome(StationSettingsWindow window)
    {
        Object was = StationDoors.step(StationDoors.part(window, "station.home", javax.swing.JComboBox.class));

        assertNotEquals(homeShows(window), was, "precondition: the arrow did not step Home");

        return was;
    }

    /** What the Home list shows now. */
    private static Object homeShows(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() -> StationDoors.part(window, "station.home", javax.swing.JComboBox.class)
            .getSelectedItem());
    }

    /**
     * Every kind of square reads the same way: opened and closed, a sensor with no settings stays as it was too.
     *
     * MUTATION: have `fillHome`'s `setSelectedItem` run outside `reading`, so `pressHome` writes, and this fails.
     */
    @Test(timeOut = 180000)
    public void testNoSquareOnThePageChangesByBeingLookedAt() throws Exception
    {
        String before = setup();

        int looked = 0;

        StationSettingsWindow window = null;

        for (TileKey each : session.getReducer().getPoints().keySet())
        {
            if (!PAGE.equals(each.getPage()) || looked >= 25) continue;

            final TileKey square = each;

            window = Components.onTheEventThread(() -> panel.openStationSettings(square));

            looked++;
        }

        assertTrue(looked > 0, "precondition: no sensor squares on " + PAGE);

        StationDoors.current(window);

        StationDoors.close(window);

        assertEquals(setup(), before, "looking at the sensors of a page changed the setup");

        assertFalse(panel.isDirty(), "looking at the sensors of a page dirtied the setup");
    }

    /**
     * On the track diagram the window writes nothing when looked at, and saves a change at once, as there is no Save.
     *
     * MUTATION: drop the `placementChanged` from `act`, and the change is not saved and this fails.
     */
    @Test(timeOut = 120000)
    public void testOnTheDiagramAChangeIsSavedAtOnceAndLookingWritesNothing() throws Exception
    {
        closeTheEditor();

        TileKey square = aStation();

        Map<String, Long> files = filesWritten();

        StationSettingsWindow window = openedFromTheDiagramsMenu(square);

        StationDoors.current(window);

        assertEquals(filesWritten(), files, "looking from the diagram wrote a file");

        boolean was = session.stations().isAutoDestination(square);

        StationDoors.press(window, "station.fullAutonomy");

        StationDoors.current(window);

        AutonomySession reread = new AutonomySession(frozen.sandbox.getFolder());

        reread.open(support.LayoutSandbox.wiredPages(model));

        assertEquals(reread.stations().isAutoDestination(square), !was, "the change from the diagram did not reach the file");

        StationDoors.close(window);

        frozen.putBack();
    }

    /**
     * Opened from the track diagram, either guard's pencil opens the editor on the station with its own Station Settings
     * and the guard window on top, so Click It on the Diagram picks in the editor at once (Adam: "it should just open
     * the popup, and the editor, so it flows organically.").
     *
     * MUTATION: have `StationSettingsWindow.pressGuard` only jump to the editor (`needsTheGrid`), and this fails.
     */
    @Test(timeOut = 180000)
    public void testATrackDiagramGuardPencilOpensTheEditorWithTheGuardWindow() throws Exception
    {
        closeTheEditor();

        TileKey square = aStation();

        for (boolean entry : new boolean[] {false, true})
        {
            // The editors here are put away with a bare dispose, which does not give Edit back as closing one does
            javax.swing.SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));

            StationSettingsWindow window = openedFromTheDiagramsMenu(square);

            try
            {
                Components.press(StationDoors.part(window, entry ? "station.entryGuardChange" : "station.exitGuardChange",
                    AbstractButton.class));

                assertTrue(Components.waitFor(() -> StationDoors.guardWindow() != null, 10000),
                    "the guard window did not open from the track diagram");

                javax.swing.JDialog guard = StationDoors.guardWindow();
                java.awt.Window settings = guard.getOwner();

                assertEquals(guard.getTitle(), I18n.t(entry ? "autosetup.ui.menuPairEntrySignal"
                    : "autosetup.ui.menuPairSignal"), "the pencil opened the other guard's window");
                assertTrue(settings instanceof StationSettingsWindow && settings != window
                    && settings.getOwner() instanceof LayoutEditor, "the guard window is not over the editor's Station Settings");

                LayoutEditor opened = (LayoutEditor) settings.getOwner();
                AutonomyEditorPanel own = Components.onTheEventThread(() -> AutonomyEditorPanel.of(opened));

                Components.press(Components.withText(guard, I18n.t(entry ? "autosetup.ui.optionSignalsDone"
                    : "autosetup.ui.optionClickSignal")));

                assertTrue(Components.waitFor(() -> StationDoors.guardWindow() == null, 10000), "the guard window stayed open");
                assertEquals((boolean) Components.onTheEventThread(own::isFocusedOnSignals), !entry,
                    "Click It on the Diagram did not wait for a signal in the editor, or Done did");
            }
            finally
            {
                support.AskingWindows.closeEveryDialog();
                support.FrozenEditor.dispose((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
                StationDoors.close(window);
            }
        }
    }

    /**
     * Two quick presses on the guard pencils (a double-click) from the track diagram open the editor once and show no
     * message: no modal dialog but the guard window opens, not even one closed with the track diagram's Station Settings.
     *
     * MUTATION: drop the `handedOver` test from `StationSettingsWindow.pressPencil`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTwoQuickGuardPencilPressesLeaveNoMessage() throws Exception
    {
        closeTheEditor();
        TileKey square = aStation();
        javax.swing.SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));
        StationSettingsWindow window = openedFromTheDiagramsMenu(square);
        try (ModalsOpened modals = new ModalsOpened())
        {
            Components.press(StationDoors.part(window, "station.exitGuardChange", AbstractButton.class));
            Components.press(StationDoors.part(window, "station.entryGuardChange", AbstractButton.class));
            assertTrue(Components.waitFor(() -> StationDoors.guardWindow() != null, 15000), "the guard window did not open");
            Components.settle();

            modals.titles.remove(I18n.t("autosetup.ui.menuPairSignal"));
            assertEquals(modals.titles.toString(), "[]", "the second press showed a message");
        }
        finally
        {
            support.AskingWindows.closeEveryDialog();
            support.FrozenEditor.dispose((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
            StationDoors.close(window);
        }
    }

    /**
     * During a run the track diagram's guard pencils stay gray, and a press says why and opens neither the editor nor
     * the guard window: no setup edit and no editor while trains run (OB-047).
     *
     * MUTATION: drop `|| editor.refusedWhileRunning()` from `StationWindowBase.refused` and the run check before the
     * posted build in `EditorWindows.openLayoutEditor`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testATrackDiagramGuardPencilOpensNothingDuringARun() throws Exception
    {
        closeTheEditor();
        // The editors here are put away with a bare dispose, which does not give Edit back as closing one does
        javax.swing.SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));

        final Reflect.RunField staging = Reflect.runField("stagingFlowActive");
        TileKey square = aStation();

        Components.onTheEventThread(() -> { staging.set(ui, true); return null; });

        StationSettingsWindow window = null;

        try
        {
            window = openedFromTheDiagramsMenu(square);

            for (String pencil : new String[] {"station.exitGuardChange", "station.entryGuardChange", "station.unavailableChoose"})
            {
                StationDoors.current(window);

                assertFalse(StationDoors.live(window, pencil), pencil + " is live during a run");

                List<String> said = StationDoors.pressThoughGrayed(StationDoors.part(window, pencil, AbstractButton.class));

                Components.settle();

                assertTrue(said.contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)),
                    pencil + " did not say why during a run: " + said);
                assertNull(StationDoors.guardWindow(), pencil + " opened the guard window during a run");
                assertNull(dialogTitled(BLOCKERS), pencil + " opened the Unavailable while list during a run");
                assertFalse(Components.onTheEventThread(() -> ui.editorWindows().isLayoutEditorOpen()),
                    pencil + " opened the editor during a run");
            }
        }
        finally
        {
            Components.onTheEventThread(() -> { staging.set(ui, false); return null; });
            support.AskingWindows.closeEveryDialog();
            support.FrozenEditor.dispose((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
            if (window != null) StationDoors.close(window);
        }
    }

    private static final String BLOCKERS = "autosetup.ui.menuBlockedByPointsTitle";

    /** The titles of the modal dialogs opened while it is open, also one closed again with its owner. */
    private static final class ModalsOpened implements AutoCloseable
    {
        final List<String> titles = new java.util.concurrent.CopyOnWriteArrayList<>();

        private final java.awt.event.AWTEventListener seen = event ->
        {
            Object source = event.getSource();
            if (event.getID() == java.awt.event.WindowEvent.WINDOW_OPENED && source instanceof javax.swing.JDialog
                && ((javax.swing.JDialog) source).isModal()) titles.add(String.valueOf(((javax.swing.JDialog) source).getTitle()));
        };

        ModalsOpened()
        {
            java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(seen, java.awt.AWTEvent.WINDOW_EVENT_MASK);
        }

        @Override
        public void close()
        {
            java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(seen);
        }
    }

    /** Station Settings through the track diagram's menu, with no editor open. */
    private StationSettingsWindow fromTheDiagramWithNoEditor() throws Exception
    {
        closeTheEditor();
        // The editors here are put away with a bare dispose, which does not give Edit back as closing one does
        javax.swing.SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));
        return openedFromTheDiagramsMenu(aStation());
    }

    /** The editor a hand-over opened, once its panel has a pick waiting for a click on its grid; else null. */
    private static AutonomyEditorPanel awaitingAPick() throws Exception
    {
        final java.lang.reflect.Field open = Reflect.field(TrainControlUI.class, "openEditor");
        final AutonomyEditorPanel[] waiting = new AutonomyEditorPanel[1];
        Components.waitFor(() -> (waiting[0] = Components.onTheEventThread(() ->
        {
            LayoutEditor opened = (LayoutEditor) open.get(ui);
            return opened != null && Narrowed.awaitsAPick(AutonomyEditorPanel.of(opened)) ? AutonomyEditorPanel.of(opened) : null;
        })) != null, 15000);
        return waiting[0];
    }

    /**
     * Opened from the track diagram, Unavailable while's Pick on the Diagram goes on in the editor: it opens on the
     * station with its Station Settings and waits for the click there, after which the list comes back over that Station
     * Settings with the square ticked; the track diagram's Station Settings closes (Adam: "finish it for the other
     * flows").
     *
     * MUTATION: have `AutonomyEditorPanel.armBlockerPick` only jump to the editor (`needsTheGrid`), and this fails.
     */
    @Test(timeOut = 180000)
    public void testATrackDiagramUnavailableWhilePickGoesOnInTheEditor() throws Exception
    {
        closeTheEditor();
        TileKey square = aStation();
        TileKey other = aSecondStation(square);
        javax.swing.SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));
        StationSettingsWindow window = openedFromTheDiagramsMenu(square);
        final java.util.concurrent.atomic.AtomicInteger lists = new java.util.concurrent.atomic.AtomicInteger();

        try (Answering answering = Answering.start(message -> lists.getAndIncrement() == 0
            ? Answering.press(I18n.t("autosetup.ui.optionPickBlockerOnDiagram"))
            : Answering.press(javax.swing.UIManager.getString("OptionPane.cancelButtonText"))))
        {
            Components.press(StationDoors.part(window, "station.unavailableChoose", AbstractButton.class));
            AutonomyEditorPanel own = awaitingAPick();

            assertNotNull(own, "Pick on the Diagram from the track diagram left no pick waiting in an editor");
            assertFalse(Components.onTheEventThread(() -> own.isFocusedOnSignals()), "the editor waits for a signal instead");
            assertFalse(Components.onTheEventThread(() -> window.isDisplayable()), "the track diagram's Station Settings stayed open");

            javax.swing.SwingUtilities.invokeLater(() -> own.tileClicked(other, session.getGraph().getTiles().get(other), false));

            assertTrue(answering.awaitAsked(2, 10000), "the list did not come back after the pick: " + answering.asked());
            java.awt.Window over = answering.questions().get(1).owner;
            assertTrue(over instanceof StationSettingsWindow && over.getOwner() instanceof LayoutEditor,
                "the list came back over " + over + ", not the editor's Station Settings");
            assertTrue(Components.onTheEventThread(() -> ui.getAutonomySession().getStore().getBlockingPoints(square).contains(other)),
                "the click in the editor did not tick the square");
        }
        finally
        {
            support.AskingWindows.closeEveryDialog();
            support.FrozenEditor.dispose((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
            StationDoors.close(window);
            frozen.putBack();
        }
    }

    /**
     * Unavailable while's Pick on the Diagram from the track diagram: the editor shows before the main window redraws
     * its diagram for the answer, which it still does, behind the editor.
     *
     * MUTATION: in `EditorPrompts.promptBlockingPoints`, run `placementChanged` before the hand-over, and this fails.
     */
    @Test(timeOut = 180000)
    public void testATrackDiagramUnavailableWhilePickShowsTheEditorFirst() throws Exception
    {
        StationSettingsWindow window = fromTheDiagramWithNoEditor();
        final javax.swing.JPanel diagram = (javax.swing.JPanel) support.WindowField.of(ui, "InnerLayoutPanel");
        final java.util.concurrent.atomic.AtomicReference<Boolean> editorFirst = new java.util.concurrent.atomic.AtomicReference<>();
        final java.awt.event.ContainerListener redrawn = new java.awt.event.ContainerAdapter()
        {
            @Override
            public void componentAdded(java.awt.event.ContainerEvent e)
            {
                LayoutEditor shown = (LayoutEditor) support.WindowField.of(ui, "openEditor");
                editorFirst.compareAndSet(null, shown != null && shown.isShowing());
            }
        };
        javax.swing.SwingUtilities.invokeAndWait(() -> diagram.addContainerListener(redrawn));

        try
        {
            assertNotNull(pickedFromTheTrackDiagram(window, null), "Pick on the Diagram left no pick waiting in an editor");
            assertTrue(Components.waitFor(() -> editorFirst.get() != null, 15000),
                "the main window did not redraw its diagram for the answer");
            assertTrue(editorFirst.get(), "the main window redrew its diagram before the editor showed");
        }
        finally
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> diagram.removeContainerListener(redrawn));
            putAwayAHandOver(window);
            frozen.putBack();
        }
    }

    /**
     * The ticks Unavailable while's Pick on the Diagram carries from the track diagram are in the setup the editor opens
     * on, so the editor's Cancel keeps them.
     *
     * MUTATION: in `EditorPrompts.promptBlockingPoints`, store the ticks with the posted redraws, and this fails.
     */
    @Test(timeOut = 180000)
    public void testATrackDiagramUnavailableWhilePickOpensTheEditorOnTheTicks() throws Exception
    {
        StationSettingsWindow window = fromTheDiagramWithNoEditor();
        TileKey square = aStation();
        // Named, as the list offers only named squares
        TileKey other = Components.onTheEventThread(() -> session.getStore().getNamedTiles().stream()
            .filter(each -> session.getStore().isStation(each) && !each.equals(square)).findFirst().orElse(null));
        assertNotNull(other, "precondition: only one named station");
        assertFalse(Components.onTheEventThread(() -> session.getStore().getBlockingPoints(square).contains(other)),
            "precondition: the square is already ticked");

        try
        {
            assertNotNull(pickedFromTheTrackDiagram(window, Components.onTheEventThread(() -> session.stations().describeTile(other))),
                "Pick on the Diagram left no pick waiting in an editor");
            support.AskingWindows.cancelTheEditor((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
            assertTrue(Components.onTheEventThread(() -> session.getStore().getBlockingPoints(square).contains(other)),
                "the editor's Cancel dropped a tick given before it opened");
        }
        finally
        {
            putAwayAHandOver(window);
            frozen.putBack();
        }
    }

    /** Unavailable while's pencil, `tick` (or null) ticked, then Pick on the Diagram; nothing else may be asked. */
    private static AutonomyEditorPanel pickedFromTheTrackDiagram(StationSettingsWindow window, String tick) throws Exception
    {
        final java.util.concurrent.atomic.AtomicInteger lists = new java.util.concurrent.atomic.AtomicInteger();

        try (Answering answering = Answering.start(message ->
        {
            String cancel = javax.swing.UIManager.getString("OptionPane.cancelButtonText");

            if (lists.getAndIncrement() > 0) return Answering.press(cancel);

            if (tick != null) Components.onTheEventThread(() ->
            {
                for (java.awt.Window each : java.awt.Window.getWindows())
                {
                    javax.swing.JCheckBox box = each instanceof javax.swing.JDialog && each.isShowing() ? Components.inside(
                        (javax.swing.JDialog) each, javax.swing.JCheckBox.class, b -> tick.equals(b.getText())) : null;
                    if (box != null && !box.isSelected()) box.doClick();
                }
                return null;
            });
            return Answering.press(I18n.t("autosetup.ui.optionPickBlockerOnDiagram"));
        }))
        {
            Components.press(StationDoors.part(window, "station.unavailableChoose", AbstractButton.class));
            AutonomyEditorPanel waiting = awaitingAPick();
            assertEquals(answering.asked().size(), 1, "the hand-over asked more than the list: " + answering.asked());
            return waiting;
        }
    }

    /**
     * A pencil handing over to the editor closes the track diagram's Station Settings, so only the editor's shows (Adam:
     * "3 yes").
     *
     * MUTATION: drop the posted `closeStationWindows()` from `EditorWindows.openLayoutEditor`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAHandOverClosesTheTrackDiagramsStationSettings() throws Exception
    {
        closeTheEditor();
        javax.swing.SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));
        StationSettingsWindow window = openedFromTheDiagramsMenu(aStation());

        try
        {
            Components.press(StationDoors.part(window, "station.exitGuardChange", AbstractButton.class));
            assertTrue(Components.waitFor(() -> StationDoors.guardWindow() != null, 15000), "the guard window did not open");
            assertNotSame(StationDoors.guardWindow().getOwner(), window, "the guard window is over the track diagram's Station Settings");
            assertFalse(Components.onTheEventThread(() -> window.isDisplayable()), "the track diagram's Station Settings stayed open");
        }
        finally
        {
            support.AskingWindows.closeEveryDialog();
            support.FrozenEditor.dispose((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
            StationDoors.close(window);
        }
    }

    /**
     * Open the Full Editor... in the track diagram's menu closes the track diagram's Station Settings once the editor
     * shows, so only the editor's own can show (Adam: "Every way of opening the editor closes the track diagram's Station
     * Settings first, as the pencils do").
     *
     * MUTATION: drop the posted `closeStationWindows()` from `EditorWindows.openLayoutEditor`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testOpenTheFullEditorClosesTheTrackDiagramsStationSettings() throws Exception
    {
        aDoorClosesTheTrackDiagramsStationSettings(doorsIntoTheEditor(aStation()).get(0));
    }

    /** The same through Edit on the Layout tab. */
    @Test(timeOut = 180000)
    public void testTheLayoutTabsEditClosesTheTrackDiagramsStationSettings() throws Exception
    {
        aDoorClosesTheTrackDiagramsStationSettings(doorsIntoTheEditor(aStation()).get(1));
    }

    /** The same through the Autonomy menu's page under Edit Autonomy, and the Autonomy tab's Edit. */
    @Test(timeOut = 180000)
    public void testTheAutonomyDoorsCloseTheTrackDiagramsStationSettings() throws Exception
    {
        aDoorClosesTheTrackDiagramsStationSettings(doorsIntoTheEditor(aStation()).get(2));
        aDoorClosesTheTrackDiagramsStationSettings(doorsIntoTheEditor(aStation()).get(3));
    }

    /**
     * A refused value typed in the track diagram's Station Settings stops every door into the editor, as it stops a
     * pencil: the window stays, says why, and the value is not stored.
     *
     * MUTATION: drop the `stationSettingsLetGo` check from `EditorWindows.openLayoutEditor`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testARefusedValueStopsEveryDoorIntoTheEditor() throws Exception
    {
        TileKey square = aStation();
        Object had = Components.onTheEventThread(() -> session.stations().getPointProperty(square, "maxTrainLength"));
        StationSettingsWindow window = fromTheDiagramWithNoEditor();
        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        try
        {
            StationDoors.unfilter(window, "station.maxLength");
            for (java.util.function.Supplier<Runnable> door : doorsIntoTheEditor(square))
            {
                Runnable press = door.get();
                Components.onTheEventThread(() -> { field.setText("99999999999"); press.run(); return null; });
                Components.settle();

                assertFalse(Components.onTheEventThread(() -> ui.editorWindows().isLayoutEditorOpen()),
                    "a door opened the editor over a refused value");
                assertTrue(Components.onTheEventThread(() -> window.isDisplayable()), "the window closed over a refused value");
                assertTrue(visible(window, "station.maxLengthProblem"), "the window did not say why");
            }
            assertEquals(Components.onTheEventThread(() -> session.stations().getPointProperty(square, "maxTrainLength")), had,
                "the refused length was written");
        }
        finally
        {
            putAwayAHandOver(window);
        }
    }

    /**
     * A valid value typed in the track diagram's Station Settings, not yet applied, is stored by each door into the
     * editor and stays stored after the editor's Cancel: the door's fold of the railway does not put the old one back.
     *
     * MUTATION: move `ui.captureRunningLayout()` in `EditorWindows.openLayoutEditor` back below the settle, and this
     * fails.
     */
    @Test(timeOut = 240000)
    public void testAValidValueTypedIsKeptByEveryDoorIntoTheEditor() throws Exception
    {
        TileKey square = aStation();
        List<java.util.function.Supplier<Runnable>> doors = doorsIntoTheEditor(square);
        final java.lang.reflect.Field open = Reflect.field(TrainControlUI.class, "openEditor");
        String opensAutonomy = org.traincontrol.util.Preference.EDIT_OPENS_AUTONOMY.key;
        boolean had = TrainControlUI.getPrefs().getBoolean(opensAutonomy, false);

        // Edit opens the autonomy editor here: the track editor's Cancel loads a new setup under the class's session
        TrainControlUI.getPrefs().putBoolean(opensAutonomy, true);

        try
        {
            for (int i = 0; i < doors.size(); i++)
            {
                String typed = String.valueOf(40 + i);
                StationSettingsWindow window = fromTheDiagramWithNoEditor();

                try (Answering answering = Answering.start(message -> null))
                {
                    StationDoors.unfilter(window, "station.maxLength");
                    JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);
                    Runnable press = doors.get(i).get();
                    Components.onTheEventThread(() -> { field.setText(typed); press.run(); return null; });
                    assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
                        open.get(ui) != null && ((LayoutEditor) open.get(ui)).isShowing()), 15000), "door " + i + " opened no editor");
                    Components.settle();
                    assertEquals(numberOf(session.stations().getPointProperty(square, "maxTrainLength")), 40.0 + i,
                        "door " + i + " lost the length typed");

                    LayoutEditor opened = (LayoutEditor) Components.onTheEventThread(() -> open.get(ui));
                    Reflect.pressLater(LayoutEditor.class, opened, "cancelButtonActionPerformed");
                    assertTrue(Components.waitFor(() -> !opened.isDisplayable(), 15000), "Cancel did not close the editor");
                    Components.settle();
                    assertEquals(numberOf(session.stations().getPointProperty(square, "maxTrainLength")), 40.0 + i,
                        "the editor's Cancel after door " + i + " lost the length typed");
                }
                finally
                {
                    putAwayAHandOver(window);
                }
            }
        }
        finally
        {
            TrainControlUI.getPrefs().putBoolean(opensAutonomy, had);
        }
    }

    /** Opens the editor by `door` over the track diagram's Station Settings: once it shows, only its own can show. */
    private void aDoorClosesTheTrackDiagramsStationSettings(java.util.function.Supplier<Runnable> door) throws Exception
    {
        TileKey square = aStation();
        StationSettingsWindow window = fromTheDiagramWithNoEditor();
        final java.lang.reflect.Field open = Reflect.field(TrainControlUI.class, "openEditor");

        try
        {
            javax.swing.SwingUtilities.invokeLater(door.get());
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
                open.get(ui) != null && ((LayoutEditor) open.get(ui)).isShowing()), 15000), "the door opened no editor");
            Components.settle();
            assertFalse(Components.onTheEventThread(() -> window.isDisplayable()), "the track diagram's Station Settings stayed open");

            AutonomyEditorPanel own = Components.onTheEventThread(() -> AutonomyEditorPanel.of(((LayoutEditor) open.get(ui))));
            if (own != null) StationDoors.open(own, square);
            List<java.awt.Window> showing = Components.onTheEventThread(() ->
            {
                List<java.awt.Window> out = new java.util.ArrayList<>();
                for (java.awt.Window each : java.awt.Window.getWindows())
                {
                    if (each instanceof StationSettingsWindow && each.isShowing()) out.add(each);
                }
                return out;
            });
            assertEquals(showing.size(), own == null ? 0 : 1, "Station Settings windows showing: " + showing);
            if (own != null) assertTrue(showing.get(0).getOwner() instanceof LayoutEditor, "the one showing is not the editor's");
        }
        finally
        {
            putAwayAHandOver(window);
        }
    }

    /**
     * The doors into the editor from the main window, each pressed as the user does: the track diagram's Open the Full
     * Editor..., the Layout tab's Edit, the Autonomy menu's page under Edit Autonomy, and the Autonomy tab's Edit.
     */
    private static List<java.util.function.Supplier<Runnable>> doorsIntoTheEditor(TileKey square)
    {
        return Arrays.asList(
            () -> found(Components.withText(diagramMenu(square), I18n.t("autosetup.ui.menuOpenFullEditor"))),
            () -> Reflect.press(TrainControlUI.class, ui, "editLayoutButtonActionPerformed"),
            () -> found(Components.withText(Components.withText(theAutonomyMenu(),
                I18n.t("autosetup.ui.menuEditAutonomy")), PAGE)),
            () -> Reflect.press(TrainControlUI.class, ui, "editAutonomyFromSettingsActionPerformed"));
    }

    private static javax.swing.JPopupMenu diagramMenu(TileKey square)
    {
        try
        {
            return StationDoors.diagramMenu(ui, square);
        }
        catch (Exception e)
        {
            throw new AssertionError(e);
        }
    }

    /** The press of a door found, to run on the event thread. */
    private static Runnable found(AbstractButton item)
    {
        assertNotNull(item, "precondition: the door is not there");
        return item::doClick;
    }

    /** The Autonomy menu of the main window's menu bar, opened as the user opens it, so its items are built. */
    private static javax.swing.JMenu theAutonomyMenu()
    {
        return Components.onTheEventThread(() ->
        {
            javax.swing.JMenuBar bar = (javax.swing.JMenuBar) Reflect.get(TrainControlUI.class, ui, "mainMenuBar");
            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                javax.swing.JMenu menu = bar.getMenu(i);
                if (menu == null || !I18n.t("autosetup.ui.menuAutonomy").equals(menu.getText())) continue;
                for (javax.swing.event.MenuListener listener : menu.getMenuListeners()) listener.menuSelected(null);
                return menu;
            }
            throw new AssertionError("precondition: the menu bar has no Autonomy menu");
        });
    }

    /**
     * A run that begins inside the editor's posted build refuses the track diagram's hand-over and keeps the window; once
     * the run ends, the same pencil hands over.
     *
     * MUTATION: drop `!editor.parentWindow().anEditorIsOpenOrOnItsWay()` from `StationSettingsWindow.pressPencil`, and
     * this fails.
     */
    @Test(timeOut = 180000)
    public void testARunBegunInsideTheHandOversBuildLeavesThePencilWorking() throws Exception
    {
        final Reflect.RunField staging = Reflect.runField("stagingFlowActive");
        final StationSettingsWindow window = fromTheDiagramWithNoEditor();
        final AbstractButton pencil = StationDoors.part(window, "station.exitGuardChange", AbstractButton.class);

        try
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                Components.onTheEventThread(() ->
                {
                    pencil.doClick();
                    staging.set(ui, true);
                    return null;
                });
                assertTrue(answering.awaitAsked(1, 15000), "the refusal said nothing");
                Components.settle();
                assertFalse(Components.onTheEventThread(() -> ui.editorWindows().isLayoutEditorOpen()), "the editor opened");
                assertTrue(answering.asked().get(0).contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)),
                    "the refusal did not say why: " + answering.asked());
                assertNull(StationDoors.guardWindow(), "the guard window opened during a run");
                assertTrue(Components.onTheEventThread(() -> window.isDisplayable()), "the window closed on a refusal");
            }
            Components.onTheEventThread(() ->
            {
                staging.set(ui, false);
                return null;
            });
            Components.settle();
            Components.press(pencil);
            assertTrue(Components.waitFor(() -> StationDoors.guardWindow() != null, 15000),
                "after the run, the pencil of a refused hand-over did nothing");
            assertFalse(Components.onTheEventThread(() -> window.isDisplayable()), "the track diagram's window stayed");
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                staging.set(ui, false);
                return null;
            });
            putAwayAHandOver(window);
        }
    }

    /**
     * An editor closed after it shows but before the hand-over's posted callback runs gets no Station Settings or guard
     * window over it, and the track diagram's Station Settings stays.
     *
     * MUTATION: drop `editor.isDisplayable() && ui.openEditor == editor` from the callback in
     * `EditorWindows.openLayoutEditor`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAnEditorClosedBeforeTheHandOverEndsGetsNoWindow() throws Exception
    {
        final StationSettingsWindow window = fromTheDiagramWithNoEditor();
        final AbstractButton pencil = StationDoors.part(window, "station.exitGuardChange", AbstractButton.class);
        final java.util.concurrent.atomic.AtomicReference<LayoutEditor> closed = new java.util.concurrent.atomic.AtomicReference<>();

        try
        {
            // Closed after the editor shows, ahead of its doubly posted reveal, as a close click queued while it builds
            Components.onTheEventThread(() ->
            {
                pencil.doClick();
                javax.swing.SwingUtilities.invokeLater(() -> javax.swing.SwingUtilities.invokeLater(() ->
                {
                    try
                    {
                        closed.set((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
                    }
                    catch (ReflectiveOperationException e)
                    {
                        throw new AssertionError(e);
                    }
                    if (closed.get() != null) closed.get().dispatchEvent(new java.awt.event.WindowEvent(closed.get(), java.awt.event.WindowEvent.WINDOW_CLOSING));
                }));
                return null;
            });
            Components.waitFor(() -> StationDoors.guardWindow() != null, 5000);
            Components.settle();
            assertNotNull(closed.get(), "no editor was built to close");
            assertFalse(Components.onTheEventThread(() -> closed.get().isDisplayable() && closed.get().isVisible()), "the editor did not close");
            javax.swing.JDialog guard = StationDoors.guardWindow();
            assertNull(guard, "a guard window opened over the closed editor, owner " + (guard == null ? null : guard.getOwner()));
            assertTrue(Components.onTheEventThread(() -> window.isDisplayable()), "the track diagram's window closed though the editor is gone");
        }
        finally
        {
            if (closed.get() != null) support.FrozenEditor.dispose(closed.get());
            putAwayAHandOver(window);
        }
    }

    /**
     * A second press on Unavailable while's pencil while its pick has the editor on its way from the track diagram does
     * nothing, leaving no message behind the editor.
     *
     * MUTATION: have the Unavailable while pencil call `actAlone` rather than `pressPencil`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testASecondUnavailableWhilePressDuringTheHandOverLeavesNoMessage() throws Exception
    {
        closeTheEditor();
        javax.swing.SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));
        StationSettingsWindow window = openedFromTheDiagramsMenu(aStation());
        AbstractButton pencil = StationDoors.part(window, "station.unavailableChoose", AbstractButton.class);

        try
        {
            Components.press(pencil);
            assertTrue(Components.waitFor(() -> dialogTitled(BLOCKERS) != null, 10000), "the list did not open");
            javax.swing.JDialog list = dialogTitled(BLOCKERS);

            try (ModalsOpened modals = new ModalsOpened())
            {
                // Pressed again before the editor's posted build runs: queued while the list's own press is still going
                Components.onTheEventThread(() ->
                {
                    Components.withText(list, I18n.t("autosetup.ui.optionPickBlockerOnDiagram")).doClick();
                    javax.swing.SwingUtilities.invokeLater(pencil::doClick);
                    return null;
                });
                assertNotNull(awaitingAPick(), "the pick did not go on in the editor");
                Components.settle();
                assertEquals(modals.titles.toString(), "[]", "the second press showed a message");
            }
        }
        finally
        {
            support.AskingWindows.closeEveryDialog();
            support.FrozenEditor.dispose((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
            StationDoors.close(window);
            frozen.putBack();
        }
    }

    /**
     * A run begun while the track diagram's Unavailable while list is open: Pick on the Diagram stores none of the ticks,
     * opens no editor and says why, and the track diagram's Station Settings stays (OB-047; Adam: "it should never be
     * possible to edit during a run or start a run while editing").  OK stores none of them either.
     *
     * MUTATION: drop the run check after the list closes in `EditorPrompts.promptBlockingPoints`, or ask it of the editor
     * rather than Station Settings, and this fails.
     */
    @Test(timeOut = 180000)
    public void testATrackDiagramUnavailableWhilePickOpensNoEditorOnceARunBegins() throws Exception
    {
        unavailableWhileStoresNothingOnceARunBegins(true);
    }

    /** The same through OK. */
    @Test(timeOut = 180000)
    public void testATrackDiagramUnavailableWhileOkStoresNothingOnceARunBegins() throws Exception
    {
        unavailableWhileStoresNothingOnceARunBegins(false);
    }

    private void unavailableWhileStoresNothingOnceARunBegins(boolean pick) throws Exception
    {
        StationSettingsWindow window = fromTheDiagramWithNoEditor();
        final java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();

        try (Answering answering = Answering.start(message -> asked.getAndIncrement() == 0 && pick
            ? Answering.press(I18n.t("autosetup.ui.optionPickBlockerOnDiagram")) : Answering.pressAt(0)))
        {
            // The run begins while the list is up, a square ticked, before the answer is pressed
            answering.looking(dialog ->
            {
                if (!I18n.t(BLOCKERS).equals(dialog.getTitle())) return;
                aRunHolds(true);
                Components.inside(dialog.getContentPane(), javax.swing.JCheckBox.class).setSelected(true);
            });
            Components.press(StationDoors.part(window, "station.unavailableChoose", AbstractButton.class));

            assertTrue(answering.awaitAsked(2, 15000), (pick ? "Pick on the Diagram" : "OK") + " during a run said nothing: "
                + answering.asked());
            Components.settle();
            assertTrue(answering.asked().get(1).contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)),
                "the refusal did not say why: " + answering.asked());
            assertSame(answering.questions().get(1).owner, window, "the refusal does not hang off Station Settings");
            assertEquals(Components.onTheEventThread(() -> ui.getAutonomySession().getStore().getBlockingPoints(aStation())),
                new java.util.ArrayList<TileKey>(), "a square ticked while the run began was stored");
            assertFalse(Components.onTheEventThread(() -> ui.editorWindows().isLayoutEditorOpen()), "the editor opened during a run");
            assertTrue(Components.onTheEventThread(() -> window.isDisplayable()), "the track diagram's Station Settings closed");
        }
        finally
        {
            aRunHolds(false);
            support.AskingWindows.closeEveryDialog();
            support.FrozenEditor.dispose((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
            StationDoors.close(window);
            frozen.putBack();
        }
    }

    // ---------------------------------------------------------------------------------------------------- the two boxes

    /**
     * An old station reads both on; an old closed square both off; a sensor that was no station, Stop off and Running
     * through on.
     *
     * MUTATION: have `StationBoxes.of` ignore `active`, and the closed square reads on and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheBoxesReadWhatAnOldSetupMeant() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertTrue(StationDoors.on(window, "station.stops"), "an old station has Stop off");
        assertTrue(StationDoors.on(window, "station.runsThrough"), "an old station has Running through off");

        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "active", Boolean.FALSE); return null; });

        Components.onTheEventThread(() -> panel.openStationSettings(square));

        StationDoors.current(window);

        assertFalse(StationDoors.on(window, "station.stops"), "an old closed square has Stop on");
        assertFalse(StationDoors.on(window, "station.runsThrough"), "an old closed square has Running through on");

        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "active", null); return null; });

        Components.onTheEventThread(() -> { session.stations().setStation(square, false); return null; });

        Components.onTheEventThread(() -> panel.openStationSettings(square));

        StationDoors.current(window);

        assertFalse(StationDoors.on(window, "station.stops"), "a plain sensor has Stop on");
        assertTrue(StationDoors.on(window, "station.runsThrough"), "a plain sensor has Running through off");
    }

    /**
     * The boxes write what the railway's rule reads: both on is a plain station, Running through off stops every train,
     * Stop off is a sensor, and both off takes it out of service.  Every step is back in the box after Save.
     *
     * MUTATION: have `setStopsAndRunsThrough` leave `active` set after turning a square back on, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheBoxesWriteWhatTheRuleReads() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        assertTrue(session.getStore().isStation(square), "Running through off is no longer a station");
        assertTrue(session.stations().isStopOnly(square), "Running through off lets trains through");

        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        assertEquals(session.stations().getPointProperty(square, "active"), Boolean.FALSE, "both off is not out of service");

        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        assertNull(session.stations().getPointProperty(square, "active"), "Stop on leaves the square out of service");
        assertTrue(session.getStore().isStation(square), "Stop on is not a station");
        assertTrue(session.stations().isStopOnly(square), "Stop on alone lets trains through");

        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        assertFalse(session.stations().isStopOnly(square), "both on still stops every train");

        // Both on again is what an untouched station stores, so an edit undone by hand leaves no mark
        assertTrue(session.edits().snapshotSetup().similar(asOpened), "both on again left a mark in the setup");

        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        assertFalse(session.getStore().isStation(square), "Stop off is still a station");
        assertFalse(session.stations().isStopOnly(square), "Stop off stops every train");
        assertNull(session.stations().getPointProperty(square, "active"), "Stop off is out of service");
    }

    /**
     * Stop off grays that section, Full Autonomy and the guards' signals included, and leaves May Depart and Changing
     * Direction; both off grays those too and says nothing can pass.  A grayed field still shows its value.
     *
     * MUTATION: have `fill` enable `throughSection` on Running Through alone, and this fails with Stop on and Running
     * through off, where they stay live; leave a guard's signals out of `stopSection` in `guardRow`, and it fails too.
     */
    @Test(timeOut = 120000)
    public void testAnOffSectionGraysItsSettings() throws Exception
    {
        TileKey square = aStation();

        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "maxTrainLength", 30); return null; });

        StationSettingsWindow window = StationDoors.open(panel, square);

        String[] stopParts = {"station.fullAutonomy", "station.maxLength", "station.exitGuardChange",
            "station.entryGuardChange", "station.home", "station.exitGuard", "station.entryGuard"};

        for (String part : stopParts) assertTrue(StationDoors.live(window, part), part + " is gray on a station");

        assertTrue(StationDoors.live(window, "station.turnMay"), "precondition: Changing Direction is gray on a station");

        assertFalse(visible(window, "station.closedLine"), "a station says nothing can pass");

        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        for (String part : stopParts) assertTrue(StationDoors.live(window, part), part + " grays with Running Through");

        assertTrue(StationDoors.live(window, "station.turnMay"), "Changing Direction grays with Running Through alone");

        StationDoors.press(window, "station.runsThrough");
        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        for (String part : stopParts) assertFalse(StationDoors.live(window, part), part + " stays live with Stop off");

        assertEquals(StationDoors.text(window, "station.maxLength"), "30", "a grayed field lost its value");

        assertTrue(StationDoors.live(window, "station.turnMay"), "Changing Direction grays with Stop alone");

        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        assertFalse(StationDoors.live(window, "station.turnMay"), "Changing Direction stays live with both off");

        assertTrue(visible(window, "station.closedLine"), "both off does not say nothing can pass");
    }

    /**
     * A square no track leads onto (ParkingTrack12, whose May arrive from says "(none)") is taken out of service and back
     * with the two boxes, as any square is.
     * While a run holds the setup the boxes are gray, and a press says why and changes nothing.
     *
     * MUTATION: have `fill` gray "Trains can pass through" on a square with no way in, and this fails.
     */
    @Test(timeOut = 180000)
    public void testASquareWithNoWayInIsTakenOutOfServiceAndBack() throws Exception
    {
        TileKey parking = Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getStore().getNamedTiles())
            {
                if ("ParkingTrack12".equals(session.getStore().getPointName(each))) return each;
            }

            return null;
        });

        assertNotNull(parking, "precondition: the snapshot has no ParkingTrack12");
        assertTrue(Components.onTheEventThread(() -> session.stations().arrivalSides(parking).isEmpty()),
            "precondition: a track leads onto ParkingTrack12");

        LayoutEditor page = frozen.editorOn(parking.getPage());

        final Reflect.RunField staging = Reflect.runField("stagingFlowActive");

        try
        {
            AutonomyEditorPanel own = Components.onTheEventThread(() -> AutonomyEditorPanel.of(page));

            StationSettingsWindow window = StationDoors.open(own, parking);

            StationDoors.current(window);

            for (String box : new String[] {"station.stops", "station.runsThrough"})
            {
                if (StationDoors.on(window, box)) StationDoors.press(window, box);
            }

            StationDoors.current(window);

            assertEquals(session.stations().getPointProperty(parking, "active"), Boolean.FALSE, "both boxes off is not out of service");
            assertTrue(visible(window, "station.closedLine"), "out of service does not say nothing can pass");

            StationDoors.press(window, "station.runsThrough");
            StationDoors.current(window);

            assertNull(session.stations().getPointProperty(parking, "active"), "ticking a box left it out of service");
            assertFalse(visible(window, "station.closedLine"), "back in service still says nothing can pass");

            StationDoors.press(window, "station.runsThrough");
            StationDoors.current(window);

            assertEquals(session.stations().getPointProperty(parking, "active"), Boolean.FALSE, "unticking it again is not out of service");

            StationDoors.close(window);

            Components.onTheEventThread(() -> { staging.set(ui, true); return null; });

            StationSettingsWindow held = StationDoors.open(own, parking);

            StationDoors.current(held);

            assertTrue(held.isReadOnly(), "precondition: the window is not read-only during a run");
            assertFalse(StationDoors.live(held, "station.runsThrough"), "a box is live during a run");

            String before = setup();

            List<String> said = StationDoors.pressThoughGrayed(StationDoors.part(held, "station.runsThrough",
                AbstractButton.class));

            assertTrue(said.contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)), "a press during a run"
                + " did not say why: " + said);
            assertEquals(setup(), before, "a press during a run changed the setup");

            StationDoors.close(held);
        }
        finally
        {
            Components.onTheEventThread(() -> { staging.set(ui, false); return null; });

            support.FrozenEditor.dispose(page);
        }
    }

    /**
     * On a station, the (i) of "Trains can pass through" says that unticking it means every train must stop there first
     * (the stop-only rule); on a sensor that is not a station it does not, as there unticking it closes the square.
     *
     * MUTATION: have `StationFlyovers.through` give a station the sensor's "If you change it" line, and this fails.
     */
    @Test(timeOut = 120000)
    public void testPassThroughOnAStationSaysTrainsMustStopFirst() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.current(window);

        String station = Components.onTheEventThread(() -> window.flyoverForTest("runsThrough"));

        assertTrue(station.contains("every train must stop here first"), "a station's pass-through (i) does not say"
            + " unticking it makes every train stop here first: " + station);

        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        String sensor = Components.onTheEventThread(() -> window.flyoverForTest("runsThrough"));

        assertFalse(sensor.contains("must stop here first"), "a sensor's pass-through (i) says trains stop there: " + sensor);

        StationDoors.close(window);
    }

    /**
     * A nameless sensor made a station asks its name first; Cancel changes nothing, and the box goes back.
     *
     * MUTATION: have `setUsage` carry on after a Cancel, and this fails.
     */
    @Test(timeOut = 120000)
    public void testANamelessSensorAsksItsNameAndCancelChangesNothing() throws Exception
    {
        TileKey square = aNamelessSensor();

        String before = setup();

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertFalse(StationDoors.on(window, "station.stops"), "precondition: the sensor has Stop on");

        List<String> asked = StationDoors.press(window, "station.stops", message -> Answering.pressAt(1));

        assertEquals(asked.size(), 1, "making it a station did not ask its name: " + asked);

        StationDoors.current(window);

        assertFalse(StationDoors.on(window, "station.stops"), "after Cancel the box stays on");

        assertEquals(setup(), before, "Cancel wrote something");
    }

    // ---------------------------------------------------------------------------------------------------------- fields

    /**
     * Station Settings needs neither of Locomotive Settings' fixes of MT-940: it is a modeless dialog of the editor's
     * window, with no taskbar button to be minimized to, and typing applies without Save, so closing with the window's
     * own X asks nothing and keeps what was typed.
     *
     * MUTATION: build `StationWindowBase` with no owner, or have `closeWindow` ask before it closes, and this fails.
     */
    @Test(timeOut = 120000)
    public void testItNeitherHidesInTheTaskbarNorAsksOnClosing() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        java.awt.Window editorWindow = Components.onTheEventThread(() -> javax.swing.SwingUtilities.getWindowAncestor(panel));

        assertSame(Components.onTheEventThread(window::getOwner), editorWindow,
            "Station Settings is not owned by the editor's window, so it has a taskbar button of its own");
        assertEquals(Components.onTheEventThread(window::getModalityType), java.awt.Dialog.ModalityType.MODELESS,
            "Station Settings blocks another window");

        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        try (Answering answering = Answering.start(message -> null))
        {
            Components.onTheEventThread(() ->
            {
                field.setText("37");
                window.dispatchEvent(new java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING));

                return null;
            });

            Components.settle();

            assertEquals(answering.asked(), java.util.Collections.emptyList(), "closing Station Settings asked");
        }

        assertFalse(Components.onTheEventThread(window::isDisplayable), "the X did not close Station Settings");
        assertEquals(numberOf(session.stations().getPointProperty(square, "maxTrainLength")), 37.0, "closing lost what was typed");
    }

    /**
     * Enter applies a field, Escape puts back what it held, and what Enter applied is what Save writes.
     *
     * MUTATION: have the field's Escape action skip `setText(stored)`, or drop the root pane's, and this fails.
     */
    @Test(timeOut = 120000)
    public void testEnterAppliesAFieldAndEscapePutsItBack() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.typeAndEnter(window, "station.maxLength", "42");

        assertEquals(numberOf(session.stations().getPointProperty(square, "maxTrainLength")), 42.0, "Enter did not apply the length");

        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        Components.onTheEventThread(() ->
        {
            field.setText("99");

            field.getActionForKeyStroke(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0))
                .actionPerformed(new java.awt.event.ActionEvent(field, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));

            return null;
        });

        assertEquals(StationDoors.text(window, "station.maxLength"), "42", "Escape did not put the field back");

        assertEquals(numberOf(session.stations().getPointProperty(square, "maxTrainLength")), 42.0, "Escape changed the setup");

        // Escape anywhere else closes the window
        pressEscapeOn(window);

        assertFalse(window.isShowing(), "Escape did not close the window");
    }

    /**
     * A refused value still showing does not follow the window to another square (OB-415): the new square's own value
     * shows, the refusal goes, and closing writes nothing to either square.
     *
     * MUTATION: have `StationSettingsWindow.aimAt` keep a refusal when the square changes, and this fails.
     */
    @Test(timeOut = 120000)
    public void testARefusedValueStaysWithItsSquare() throws Exception
    {
        TileKey first = aStation();
        TileKey second = aSecondStation(first);

        Components.onTheEventThread(() -> { session.stations().setPointProperty(second, "maxTrainLength", 30); return null; });

        Object firstHad = Components.onTheEventThread(() -> session.stations().getPointProperty(first, "maxTrainLength"));

        StationSettingsWindow window = StationDoors.open(panel, first);

        StationDoors.unfilter(window, "station.maxLength");
        StationDoors.typeAndEnter(window, "station.maxLength", "99999999999");

        assertTrue(visible(window, "station.maxLengthProblem"), "precondition: a length past the largest number was not refused");

        Components.onTheEventThread(() -> panel.openStationSettings(second));

        StationDoors.current(window);

        assertEquals(StationDoors.text(window, "station.maxLength"), "30", "the other square shows the refused value");

        assertFalse(visible(window, "station.maxLengthProblem"), "the other square shows the first one's refusal");

        StationDoors.close(window);

        assertEquals(numberOf(session.stations().getPointProperty(second, "maxTrainLength")), 30.0, "closing changed the other square");

        assertEquals(Components.onTheEventThread(() -> session.stations().getPointProperty(first, "maxTrainLength")), firstHad,
            "closing changed the square the value was refused for");
    }

    /**
     * Done with a refused value typed stays open, showing why, so the user knows nothing was stored; Escape still closes
     * the window, storing nothing.
     *
     * MUTATION: have Done close whatever `commitFields` refused, and the window goes with nothing said.
     */
    @Test(timeOut = 120000)
    public void testDoneWithARefusedValueStaysOpenAndSaysWhy() throws Exception
    {
        TileKey square = aStation();

        Object had = Components.onTheEventThread(() -> session.stations().getPointProperty(square, "maxTrainLength"));

        StationSettingsWindow window = StationDoors.open(panel, square);

        refuseALength(window);

        assertTrue(visible(window, "station.maxLengthProblem"), "Done did not say why the length was refused");

        assertEquals(Components.onTheEventThread(() -> session.stations().getPointProperty(square, "maxTrainLength")), had,
            "the refused length was written");

        pressEscapeOn(window);

        assertFalse(Components.onTheEventThread(() -> window.isShowing()), "Escape did not close the window");

        assertEquals(Components.onTheEventThread(() -> session.stations().getPointProperty(square, "maxTrainLength")), had,
            "Escape wrote the refused length");
    }

    /**
     * A refusal on a field grayed since (Max Length, once Stops Here is unticked) no longer holds Done shut: nothing can
     * fix or store it there, so Done would do nothing at all.
     *
     * MUTATION: have `refusesAValue` count every visible refusal line, grayed field or not, and this fails.
     */
    @Test(timeOut = 120000)
    public void testDoneClosesOverARefusalOnAFieldGrayedSince() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        JTextField field = refuseALength(window);
        AbstractButton stops = StationDoors.part(window, "station.stops", AbstractButton.class);

        assertTrue(Components.onTheEventThread(() -> stops.isSelected() && field.isEnabled()),
            "precondition: the station does not stop, or Max Length is grayed");

        Components.onTheEventThread(() -> { stops.doClick(); return null; });

        Components.settle();

        assertFalse(Components.onTheEventThread(() -> field.isEnabled()), "precondition: unticking Stops did not gray Max Length");

        StationDoors.close(window);

        Components.settle();

        boolean stillOpen = Components.onTheEventThread(() -> window.isShowing());

        if (stillOpen) pressEscapeOn(window);

        assertFalse(stillOpen, "Done did nothing: a refusal on a grayed field it cannot commit holds the window open");
    }

    /** Types a Max Length past the largest number and presses Done, which must stay open over it; returns the field. */
    private static JTextField refuseALength(StationSettingsWindow window) throws Exception
    {
        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        StationDoors.unfilter(window, "station.maxLength");
        Components.onTheEventThread(() -> { field.setText("99999999999"); return null; });

        StationDoors.close(window);

        assertTrue(Components.onTheEventThread(() -> window.isShowing()), "Done closed the window over a refused length");

        return field;
    }

    /**
     * One station's tabs run edge to edge, under the banners, while the several-squares view keeps its margin (OB-461).
     *
     * MUTATION: have `StationSettingsForm.showForHowMany` leave `StationWindowBase.CONTENT_MARGIN` on `middle` for one
     * station, and the tabs start `PAD` in from the edge and this fails.
     */
    @Test(timeOut = 120000)
    public void testOneStationsTabsRunEdgeToEdgeAndSeveralKeepTheirMargin() throws Exception
    {
        TileKey first = aStation();
        StationSettingsWindow window = StationDoors.open(panel, first);
        javax.swing.JTabbedPane tabs = StationDoors.part(window, "station.tabs", javax.swing.JTabbedPane.class);

        int[] box = Components.onTheEventThread(() -> edges(window, tabs));

        assertEquals(box[0], 0, "the tabs do not reach the window's left edge");
        assertEquals(box[1], box[2], "the tabs do not reach the window's right edge");
        assertEquals(box[3], 0, "the tabs sit under a gap below the banners");

        Components.onTheEventThread(() ->
        {
            try
            {
                Reflect.method(StationSettingsWindow.class, "aimAt", List.class)
                    .invoke(window, Arrays.asList(first, aSecondStation(first)));
            }
            catch (ReflectiveOperationException e)
            {
                throw new AssertionError(e);
            }

            return null;
        });

        Components.settle();

        assertTrue(Components.onTheEventThread(() -> tabs.getParent() == null), "precondition: the window is not about several");

        javax.swing.JComponent columns = (javax.swing.JComponent) Reflect.get(StationSettingsWindow.class, window, "columns");
        int[] several = Components.onTheEventThread(() -> edges(window, columns));

        assertEquals(several[0], 10, "the several-squares view lost its margin on the left");
        assertEquals(several[2] - several[1], 10, "the several-squares view lost its margin on the right");

        StationDoors.close(window);
    }

    /** The part's left and right edges, the content's width, and the part's top below the middle's top, in the content's frame. */
    private static int[] edges(StationSettingsWindow window, java.awt.Component part)
    {
        java.awt.Container root = window.getContentPane();
        java.awt.Point at = javax.swing.SwingUtilities.convertPoint(part, 0, 0, root);
        java.awt.Component middle = root.getComponent(1);

        return new int[] {at.x, at.x + part.getWidth(), root.getWidth(), at.y - middle.getY()};
    }

    /**
     * A drag stops at the layout's least height (D262): the window's minimum is set, so Windows holds it, and it follows
     * Advanced opened and closed and a line on the strip that brings no pack.  Different per side is ticked first, so the
     * form, not the table's column, sets the least height on Java 8 and 21 alike.
     *
     * MUTATION: have `StationSettingsWindow.createRootPane` return a plain JRootPane, or drop the `holdTheHeight` call
     * in `pack` (the stale least height holds the window tall), and this fails.
     */
    @Test(timeOut = 120000)
    public void testADragStopsAtTheLeastHeight() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStationWithTwoWaysIn());
        StationDoors.press(window, "station.whichPerSide");
        StationDoors.current(window);
        int opened = heldAtItsLeast(window, "with Different per side ticked");
        int high = Components.onTheEventThread(window::getHeight);

        StationDoors.press(window, "station.advanced");
        StationDoors.current(window);
        assertTrue(heldAtItsLeast(window, "with Advanced open") > opened, "precondition: Advanced open is no taller at its least");
        // Read in the click's own turn, before any later fit could hide a stale least height
        AbstractButton advanced = StationDoors.part(window, "station.advanced", AbstractButton.class);
        int closed = Components.onTheEventThread(() -> { advanced.doClick(); return window.getHeight(); });
        StationDoors.current(window);
        assertEquals(heldAtItsLeast(window, "with Advanced closed again"), opened, "closing Advanced kept its least height");
        assertEquals(closed, high, "closing Advanced kept the window's height");

        // Taller than it asks, so the strip's line brings no pack
        Components.onTheEventThread(() ->
        {
            window.setSize(window.getWidth(), window.getHeight() + 300);
            try
            {
                Reflect.method(StationSettingsWindow.class.getSuperclass(), "sayOnTheStrip", String.class).invoke(window, "A note");
            }
            catch (ReflectiveOperationException e)
            {
                throw new AssertionError(e);
            }
            return null;
        });
        Components.settle();
        assertTrue(heldAtItsLeast(window, "with a line on the strip") > opened, "precondition: the strip's line added no height");

        StationDoors.close(window);
    }

    /** The window's set minimum height, asserted to be the layout's least; returns it. */
    private static int heldAtItsLeast(StationSettingsWindow window, String state)
    {
        int[] heights = Components.onTheEventThread(() -> new int[] {window.isMinimumSizeSet() ? window.getMinimumSize().height
            : -1, window.getLayout().minimumLayoutSize(window).height, AutonomyEditorPanel.screenOf(window).height,
            window.getMinimumSize().width});

        assertTrue(heights[1] <= heights[2], "precondition: " + state + ", the least height passes the screen's");
        assertEquals(heights[0], heights[1], state + ": the minimum height a drag stops at (-1 for none)");
        assertTrue(heights[3] > 0, state + ": no least width (D400)");

        return heights[0];
    }

    /**
     * Sized below its least height, the window is held there; a fit re-measures it first, so a stale one cannot hold
     * the window taller than it asks; a shorter screen lowers it to the screen's usable height, so the window fits.
     *
     * MUTATION: drop the `holdTheHeight` call in `StationSettingsWindow.pack`, or have `holdTheHeight` leave out
     * `usable.height`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheLeastHeightHoldsASizeButNotAFitOrTheScreen() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        int[] sizes = Components.onTheEventThread(() ->
        {
            int least = window.getLayout().minimumLayoutSize(window).height;

            window.setSize(window.getWidth(), least - 100);

            int raised = window.getHeight();

            // As one left by a taller state
            window.setMinimumSize(new java.awt.Dimension(0, window.getPreferredSize().height + 100));
            window.pack();

            int fitted = window.getHeight() - window.getPreferredSize().height;

            try
            {
                Reflect.method(StationSettingsWindow.class, "holdTheHeight", java.awt.Rectangle.class)
                    .invoke(window, new java.awt.Rectangle(0, 0, 1000, least - 200));
            }
            catch (ReflectiveOperationException e)
            {
                throw new AssertionError(e);
            }

            return new int[] {least, raised, window.getMinimumSize().height, fitted};
        });

        assertEquals(sizes[1], sizes[0], "a height 100 px below the least was not raised to it");
        assertEquals(sizes[3], 0, "a fit under a stale least height left the window this much taller than it asks");
        assertEquals(sizes[2], sizes[0] - 200, "on a screen 200 px shorter than the least height, the minimum is not the screen's");

        StationDoors.close(window);
    }

    /**
     * Done pressed on the Train tab while the Settings tab holds a refused value brings the Settings tab forward, so the
     * reason the window stays open is on screen.
     *
     * MUTATION: have `StationWindowBase.done` skip `showTheRefusal`, and the reason stays on the hidden tab.
     */
    @Test(timeOut = 120000)
    public void testDoneOnTheTrainTabShowsTheRefusedValuesTab() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);
        javax.swing.JTabbedPane tabs = StationDoors.part(window, "station.tabs", javax.swing.JTabbedPane.class);

        StationDoors.unfilter(window, "station.maxLength");
        Components.onTheEventThread(() -> { field.setText("99999999999"); tabs.setSelectedIndex(tabs.getTabCount() - 1); return null; });

        Components.settle();

        assertFalse(Components.onTheEventThread(() -> field.isShowing()), "precondition: the Train tab is not in front");

        StationDoors.close(window);

        Components.settle();

        assertTrue(Components.onTheEventThread(() -> window.isShowing()), "precondition: Done closed over a refusal");

        assertTrue(Components.onTheEventThread(() ->
            Components.named(window, "station.maxLengthProblem", JComponent.class).isShowing()),
            "Done on the Train tab left the window open with its reason on the hidden Settings tab");

        pressEscapeOn(window);
    }

    /**
     * Leaving a field applies it, as Close does.  Nothing is applied per keystroke, as each change rebuilds the railway.
     *
     * MUTATION: drop the focus listener in `commitsOnLeaving`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testLeavingAFieldAppliesIt() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        Object before = session.stations().getPointProperty(square, "maxTrainLength");

        Components.onTheEventThread(() -> { field.setText("37"); return null; });

        assertEquals(session.stations().getPointProperty(square, "maxTrainLength"), before, "typing applied the length before leaving");

        StationDoors.loseKeyboard(field, false, null);

        assertEquals(numberOf(session.stations().getPointProperty(square, "maxTrainLength")), 37.0, "leaving did not apply the length");

        StationDoors.part(window, "station.maxLength", JTextField.class);

        Components.onTheEventThread(() -> { field.setText("38"); return null; });

        StationDoors.close(window);

        assertEquals(numberOf(session.stations().getPointProperty(square, "maxTrainLength")), 38.0, "Close did not apply the length");
    }

    /**
     * The length box shows Any for 0, no limit, whether the station has none, 0 is typed or the down arrow reaches it
     * (FR-234).
     *
     * MUTATION: have `EditorPrompts.lengthShown` show 0 as a blank, and this fails.
     */
    @Test(timeOut = 120000)
    public void testNoLimitShowsAnyHoweverItIsReached() throws Exception
    {
        TileKey square = aStation();
        String any = I18n.t("autosetup.ui.stationLengthAny");
        StationSettingsWindow window = openAtALength(square, null);

        assertEquals(StationDoors.text(window, "station.maxLength"), any, "a station with no limit does not show Any");

        StationDoors.typeAndEnter(window, "station.maxLength", "0");

        assertEquals(StationDoors.text(window, "station.maxLength"), any, "a typed 0 does not show Any");

        StationDoors.typeAndEnter(window, "station.maxLength", "1");
        lengthArrow(window, false);

        assertEquals(StationDoors.text(window, "station.maxLength"), any, "the down arrow to 0 does not show Any");

        StationDoors.close(window);

        assertEquals(lengthOf(square), 0, "Any, stepped to, was not stored as no limit");
    }

    /**
     * Any typed in any case, or a cleared box, stores 0, no limit (FR-234).
     *
     * MUTATION: have `EditorPrompts.lengthTyped` take only a blank as 0, and "aNY" is refused as not a number.
     */
    @Test(timeOut = 120000)
    public void testAnyInAnyCaseOrABlankStoresNoLimit() throws Exception
    {
        TileKey square = aStation();
        StationSettingsWindow window = openAtALength(square, 30);

        StationDoors.typeAndEnter(window, "station.maxLength", "aNY");

        assertFalse(visible(window, "station.maxLengthProblem"), "Any typed in another case was refused");
        assertEquals(lengthOf(square), 0, "Any typed in another case did not store no limit");

        StationDoors.typeAndEnter(window, "station.maxLength", "30");

        assertEquals(lengthOf(square), 30, "precondition: 30 was not stored");

        StationDoors.typeAndEnter(window, "station.maxLength", "");

        assertEquals(lengthOf(square), 0, "a cleared box did not store no limit");

        StationDoors.close(window);
    }

    /**
     * The arrows step what the box shows, one a click and never under Any, and apply as typing does, on Enter or leaving:
     * a run of clicks is one change, not one each (FR-234).
     *
     * MUTATION: drop the arrows from the exception in `StationSettingsWindow.pressAway`, and each click after the first
     * writes the length as it presses, before Enter or leaving.
     */
    @Test(timeOut = 120000)
    public void testTheArrowsStepAndApplyAsTypingDoes() throws Exception
    {
        TileKey square = aStation();
        StationSettingsWindow window = openAtALength(square, 120);
        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        lengthArrow(window, true);
        lengthArrow(window, true);

        assertEquals(lengthOf(square), 120, "a click on an arrow wrote the length before Enter or leaving");
        assertEquals(StationDoors.text(window, "station.maxLength"), "122", "two clicks on the up arrow did not step twice");

        Components.onTheEventThread(() -> { field.postActionEvent(); return null; });
        StationDoors.current(window);

        assertEquals(lengthOf(square), 122, "Enter did not apply what the arrows stepped to");

        StationDoors.typeAndEnter(window, "station.maxLength", "1");
        lengthArrow(window, false);
        lengthArrow(window, false);

        assertEquals(StationDoors.text(window, "station.maxLength"), I18n.t("autosetup.ui.stationLengthAny"),
            "the down arrow went under Any");

        StationDoors.close(window);

        assertEquals(lengthOf(square), 0, "Close did not apply what the arrows stepped to");
    }

    /**
     * Stations picked together whose lengths differ show a blank with the triangle, and nothing is written until the box
     * is changed: not by Enter on the blank, a press away, nor an arrow's click alone; the change then goes to each.  An
     * arrow either way steps the blank to Any, so a stray press never proposes 1 (FR-234).
     *
     * MUTATION: drop the unchanged check at the top of `StationSettingsWindow.commit`, and Enter on the blank writes.
     */
    @Test(timeOut = 120000)
    public void testLengthsThatDifferWriteNothingUntilChanged() throws Exception
    {
        TileKey first = aStation();
        TileKey second = aSecondStation(first);

        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(first, "maxTrainLength", 11);
            session.stations().setPointProperty(second, "maxTrainLength", 12);

            return null;
        });

        StationDoors.press(panel, "autonomy.pickStations");

        for (TileKey each : Arrays.asList(first, second))
        {
            Components.onTheEventThread(() -> { panel.tileClicked(each, session.getGraph().getTiles().get(each), false); return null; });
        }

        StationSettingsWindow window = StationDoors.showing(StationSettingsWindow.class);

        assertNotNull(window, "picking two stations opened no window");

        StationDoors.current(window);

        assertTrue(StationDoors.live(window, "station.maxLengthArrows"), "precondition: the length box is grayed");
        assertEquals(StationDoors.text(window, "station.maxLength"), "", "lengths that differ show a value");
        assertTrue(visible(window, "station.maxLengthMixed"), "lengths that differ do not say so");

        String before = setup();

        StationDoors.typeAndEnter(window, "station.maxLength", "");
        support.Mouse.press(StationDoors.part(window, "station.several", javax.swing.JLabel.class),
            java.awt.event.MouseEvent.BUTTON1);
        StationDoors.current(window);

        assertEquals(setup(), before, "Enter on the blank, or a press away from it, wrote to the stations");

        lengthArrow(window, true);

        assertEquals(StationDoors.text(window, "station.maxLength"), I18n.t("autosetup.ui.stationLengthAny"),
            "the up arrow from the blank did not step to Any");
        assertEquals(setup(), before, "a click on an arrow wrote before the box was left");

        StationDoors.close(window);

        assertEquals(lengthOf(first), 0, "the change did not go to the first station");
        assertEquals(lengthOf(second), 0, "the change did not go to the second station");
    }

    /**
     * The up arrow stops at the largest length the box holds, 5 digits (FR-234, MT-1178), rather than going past it.
     *
     * MUTATION: drop the 5-digit cap from `TypedText.digitsOnlyDocument`, and the step goes on to 100000.
     */
    @Test(timeOut = 120000)
    public void testTheUpArrowStopsAtTheLargestLength() throws Exception
    {
        String largest = String.valueOf(99999);
        StationSettingsWindow window = openAtALength(aStation(), 99999);

        lengthArrow(window, true);

        assertEquals(StationDoors.text(window, "station.maxLength"), largest, "the up arrow went past the largest length");

        StationDoors.close(window);
    }

    /**
     * A stored length the box would not take typed, over 5 digits or negative (from 3.1.5, the API or the file), shows
     * as stored in the window that last showed another station; Enter in the untouched box and closing keep it, and
     * Escape puts it back over what was typed.
     *
     * MUTATION: have `StationSettingsForm.keepTyping`, or its Escape, write with `setText` again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testALengthTheBoxWouldNotTakeTypedIsShownAndKept() throws Exception
    {
        TileKey first = aStation();
        TileKey second = aSecondStation(first);

        for (int stored : new int[] { 123456, -5 })
        {
            openAtALength(first, 50);
            StationSettingsWindow window = openAtALength(second, stored);
            JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

            assertEquals(StationDoors.text(window, "station.maxLength"), String.valueOf(stored), "the box does not show "
                + stored + " after another station's 50");

            Components.onTheEventThread(() -> { field.postActionEvent(); return null; });
            StationDoors.current(window);

            assertEquals(lengthOf(second), stored, "Enter in the untouched box changed " + stored);

            Components.onTheEventThread(() ->
            {
                field.selectAll();
                field.replaceSelection("7");
                field.getActionForKeyStroke(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0))
                    .actionPerformed(new java.awt.event.ActionEvent(field, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
                return null;
            });

            assertEquals(StationDoors.text(window, "station.maxLength"), String.valueOf(stored), "Escape did not put "
                + stored + " back");

            StationDoors.close(window);

            assertEquals(lengthOf(second), stored, "closing changed " + stored);
            assertEquals(lengthOf(first), 50, "the other station's length changed");
        }
    }

    /**
     * The English Any is taken whatever language the window is in, as well as the language's own word (FR-234).
     *
     * MUTATION: have `EditorPrompts.lengthTyped` take only `I18n.t(ANY)`, and "any" is refused in German.
     */
    @Test(timeOut = 120000)
    public void testTheEnglishAnyIsTakenInEveryLanguage() throws Exception
    {
        java.util.Locale was = I18n.getLocale();
        TileKey square = aStation();

        try
        {
            I18n.setLocale(java.util.Locale.GERMAN);

            StationSettingsWindow window = openAtALength(square, 30);

            assertEquals(StationDoors.text(window, "station.maxLength"), "30", "precondition: the length is not shown");

            StationDoors.typeAndEnter(window, "station.maxLength", "any");

            assertFalse(visible(window, "station.maxLengthProblem"), "the English Any was refused in German");
            assertEquals(lengthOf(square), 0, "the English Any did not store no limit in German");

            StationDoors.close(window);
        }
        finally
        {
            I18n.setLocale(was);
        }
    }

    /**
     * On a station with no limit, a cleared box, 0 or Any writes nothing: each means the limit it already has.  Opened
     * from the track diagram, where every write is saved at once, so a write shows as a file written (FR-234).
     *
     * MUTATION: have `StationSettingsWindow.commit` compare the length's text rather than the number it means, and
     * the setup file is written.
     */
    @Test(timeOut = 120000)
    public void testNoLimitRetypedWritesNothing() throws Exception
    {
        closeTheEditor();

        TileKey square = aStation();

        try
        {
            Components.onTheEventThread(() ->
            {
                session.stations().setPointProperty(square, "maxTrainLength", null);

                return session.saveQuietly();
            });

            StationSettingsWindow window = openedFromTheDiagramsMenu(square);
            Map<String, Long> files = filesWritten();

            for (String typed : new String[] {"", "0", "any"})
            {
                StationDoors.typeAndEnter(window, "station.maxLength", typed);
                StationDoors.current(window);

                assertEquals(filesWritten(), files, "\"" + typed + "\" on a station with no limit wrote the setup");
            }

            StationDoors.close(window);
        }
        finally
        {
            frozen.putBack();

            Components.onTheEventThread(() -> session.saveQuietly());
        }
    }

    /**
     * The length box lines up with the Name box above it, as Adam asked for its "correct inset": the same left edge,
     * the same height, and its number as far in from that edge as the name (FR-234, OB-442).
     *
     * MUTATION: take the left inset off the length field's border in `StationSettingsForm.lengthArrows`, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testTheLengthBoxHasTheNamesInset() throws Exception
    {
        StationSettingsWindow window = openAtALength(aStation(), 120);
        JTextField name = StationDoors.part(window, "station.name", JTextField.class);
        JTextField length = StationDoors.part(window, "station.maxLength", JTextField.class);
        javax.swing.JSpinner box = StationDoors.part(window, "station.maxLengthArrows", javax.swing.JSpinner.class);

        int[] got = Components.onTheEventThread(() ->
        {
            try
            {
                name.setCaretPosition(0);
                length.setCaretPosition(0);

                return new int[] {
                    javax.swing.SwingUtilities.convertPoint(name, 0, 0, window).x,
                    javax.swing.SwingUtilities.convertPoint(box, 0, 0, window).x,
                    name.getHeight(), box.getHeight(),
                    javax.swing.SwingUtilities.convertPoint(name, name.modelToView(0).x, 0, window).x,
                    javax.swing.SwingUtilities.convertPoint(length, length.modelToView(0).x, 0, window).x};
            }
            catch (javax.swing.text.BadLocationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        assertEquals(got[1], got[0], "the length box's left edge is not the name box's");
        assertEquals(got[3], got[2], "the length box is not as tall as the name box");
        assertTrue(got[4] > got[0], "precondition: the name's text starts at its box's edge");
        assertEquals(got[5] - got[1], got[4] - got[0], "the length's number is not as far in as the name's text");

        StationDoors.close(window);
    }

    /** Station Settings of this station, its maximum train length set first; null for no limit. */
    private StationSettingsWindow openAtALength(TileKey square, Integer length) throws Exception
    {
        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "maxTrainLength", length); return null; });

        return StationDoors.open(panel, square);
    }

    /** Clicks the length box's up or down arrow. */
    private static void lengthArrow(StationSettingsWindow window, boolean up)
    {
        javax.swing.JSpinner arrows = StationDoors.part(window, "station.maxLengthArrows", javax.swing.JSpinner.class);

        support.Mouse.click(StationDoors.part(arrows, up ? "Spinner.nextButton" : "Spinner.previousButton",
            javax.swing.JButton.class));
    }

    /** A station's maximum train length, 0 for no limit. */
    private static int lengthOf(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            Object stored = session.stations().getPointProperty(square, "maxTrainLength");

            return stored instanceof Number ? ((Number) stored).intValue() : 0;
        });
    }

    /**
     * A name another station has is refused beside the field and says it is taken (OB-376), with what was typed still
     * there to fix; fixing it clears the reason.
     *
     * MUTATION: have `commit` put the stored value back after a refusal, or ask `SetupStations.whyNotAPointName` instead
     * of `whyNotNamed`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testARefusedNameKeepsWhatWasTyped() throws Exception
    {
        TileKey square = aStation();

        String mine = session.getStore().getPointName(square);
        String other = anotherSquaresName(square);

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.typeAndEnter(window, "station.name", other);

        assertEquals(session.getStore().getPointName(square), mine, "the taken name was written");

        assertEquals(StationDoors.text(window, "station.name"), other, "the refusal took back what was typed");

        assertTrue(visible(window, "station.nameProblem"), "the refusal gives no reason");

        String reason = Components.onTheEventThread(() ->
            StationDoors.part(window, "station.nameProblem", javax.swing.JLabel.class).getText());

        assertTrue(reason.contains(I18n.f("autosetup.ui.errorPointNameTaken", other.trim())), "the reason does not say the"
            + " name is taken: " + reason);

        StationDoors.typeAndEnter(window, "station.name", "A Name Nobody Has");

        assertEquals(session.getStore().getPointName(square), "A Name Nobody Has", "the new name was not written");

        assertFalse(visible(window, "station.nameProblem"), "the reason stayed after the fix");
    }

    /**
     * Closing the window with a refused name still in its field applies a choice stepped in Home too: the lists
     * are settled before the typed fields try again and read the setup back.
     *
     * MUTATION: settle the lists after the typed fields in `StationSettingsWindow.commitFields`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testClosingWithARefusedNameAppliesAChoiceStepped() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.typeAndEnter(window, "station.name", anotherSquaresName(square));

        assertTrue(visible(window, "station.nameProblem"), "precondition: the taken name was not refused");

        String before = setup();

        stepHome(window);
        StationDoors.close(window);

        assertNotEquals(setup(), before, "closing with a refused name showing dropped the choice stepped in Home");
    }

    /** The name of a named square other than this one. */
    private static String anotherSquaresName(TileKey square)
    {
        String other = null;

        for (TileKey each : session.getStore().getNamedTiles())
        {
            if (!each.equals(square)) other = session.getStore().getPointName(each);
        }

        assertNotNull(other, "precondition: no other named square");

        return other;
    }

    // ------------------------------------------------------------------------------------------------------ Which Trains

    /**
     * Whitelist with nothing on the list opens the list; Cancel leaves All and no list; a pick is the list.
     *
     * MUTATION: have `pressWhich` set the mode with no list asked for, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAListPickedWithNothingOnItOpensTheList() throws Exception
    {
        TileKey square = aStation();

        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", null); return null; });

        String train = model.getLocList().get(0);

        StationSettingsWindow window = StationDoors.open(panel, square);

        Components.onTheEventThread(() -> panel.openStationSettings(square));

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "precondition: the square has a list");

        List<String> asked = StationDoors.press(window, "station.whichWhite", message -> Answering.pressAt(1));

        assertEquals(asked.size(), 1, "Whitelist on an empty list did not open the list: " + asked);

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "Cancel left a list in force");

        assertTrue(StationDoors.on(window, "station.whichAll"), "after Cancel the radio is not back on All");

        StationDoors.press(window, "station.whichWhite", message -> StationDoors.choosing(train));

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.WHITELIST, "the pick did not put the list in force");

        assertEquals(session.stations().getTrainList(square), Arrays.asList(train), "the pick is not the list");
    }

    /**
     * The list of trains is the locomotive picker (OB-574) over the Station Settings that asked: check boxes, the
     * layout's trains first under their heading, then the rest; Find narrows it, and OK stores what is ticked.
     *
     * MUTATION: open the list over `editor.ownerWindow()` alone, or drop its layout group, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheListOfTrainsIsThePickerOverTheWindow() throws Exception
    {
        TileKey square = aStation();
        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", null); return null; });
        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "precondition: the square has a list");
        StationSettingsWindow window = StationDoors.open(panel, square);
        List<String> placed = placedTrains();
        assertFalse(placed.isEmpty(), "precondition: no train on the layout");

        javax.swing.JDialog dialog = pressFor(window, "station.whichBlack", "autosetup.ui.labelLocomotiveExclusions");
        try
        {
            assertSame(dialog.getOwner(), window, "the list hangs off another window than the Station Settings that asked");
            assertEquals(dialog.getModalityType(), java.awt.Dialog.ModalityType.APPLICATION_MODAL, "the picker leaves the"
                + " main window usable, where a rename would leave it a stale name (V317-C B1)");
            @SuppressWarnings("unchecked")
            java.util.function.Function<java.awt.Dimension, java.awt.Point> over =
                (java.util.function.Function<java.awt.Dimension, java.awt.Point>) Reflect.method(Class.forName(StationDoors.PICKER), "over",
                java.awt.Window.class).invoke(null, window);
            assertEquals(dialog.getLocation(), Components.onTheEventThread(() -> over.apply(dialog.getSize())),
                "the list is not centered over the Station Settings that asked");

            List<String> rows = rowsOf(dialog);
            List<String> layoutFirst = new java.util.ArrayList<>(placed);
            layoutFirst.sort(org.traincontrol.util.Util::compareAsRead);
            layoutFirst.add(0, "# " + I18n.t("autosetup.ui.trainsForPlaced"));
            layoutFirst.add("# " + I18n.t("autosetup.ui.trainsForOthers"));
            assertEquals(rows.subList(0, layoutFirst.size()), layoutFirst, "the layout's trains are not first, as read");
            assertSame(Components.onTheEventThread(() -> tabFrom(dialog)), Components.onTheEventThread(() ->
                Components.named(dialog, "trains.ok", AbstractButton.class)), "Tab from the list does not reach OK");
            assertTrue(Components.onTheEventThread(() -> Components.named(dialog, "trains.train." + placed.get(0),
                AbstractButton.class)) instanceof javax.swing.JCheckBox, "the list's rows are not check boxes");

            Components.onTheEventThread(() ->
            {
                Components.named(dialog, "trains.find", JTextField.class).setText(placed.get(0));
                return null;
            });
            for (String row : rowsOf(dialog))
            {
                assertTrue(row.startsWith("# ") || row.toLowerCase().contains(placed.get(0).toLowerCase()),
                    "Find left " + row + " in the list");
            }

            Components.onTheEventThread(() ->
            {
                Components.named(dialog, "trains.train." + placed.get(0), AbstractButton.class).doClick();
                Components.named(dialog, "trains.ok", AbstractButton.class).doClick();
                return null;
            });
            Components.settle();

            assertEquals(session.stations().getWhichTrains(square), WhichTrains.BLACKLIST, "OK did not put the list in force");
            assertEquals(session.stations().getTrainList(square), Arrays.asList(placed.get(0)), "OK did not store the tick");
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                if (dialog.isShowing()) dialog.dispose();
                session.stations().setWhichTrains(square, WhichTrains.ALL, java.util.Collections.<String>emptyList());
                return null;
            });
            StationDoors.close(window);
        }
    }

    /**
     * Control+H over a station opens its Station Settings with Home dropped open and the keyboard in it, asking
     * nothing first (FR-337, D438 A): Down shows a choice and sets nothing, Enter makes it the home, and the window
     * stays open with the list closed and the keyboard on Home.
     *
     * MUTATION: have `promptHomeFor` open Station Settings without `dropHomeOpen`, or leave the focus request out of
     * `dropHomeOpen`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheHomeKeyOpensStationSettingsWithHomeDroppedOpen() throws Exception
    {
        TileKey square = aStation();
        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", null); return null; });
        StationSettingsWindow window = homeKeyPressed(square, "Station Settings", false);

        try
        {
            javax.swing.JComboBox<?> list = homeList(window);
            assertSame(Components.onTheEventThread(window::getMostRecentFocusOwner), list, "Control+H left the keyboard"
                + " off the Home list");
            assertEquals(Components.onTheEventThread(list::getSelectedItem), I18n.t("autosetup.ui.labelNone"),
                "precondition: Home does not show None for a station with no home");
            String next = Components.onTheEventThread(() -> String.valueOf(list.getItemAt(1)));
            assertNotEquals(next, I18n.t("autosetup.ui.trainsForAnother"), "precondition: no train placed to choose");

            support.Keys.press(list, java.awt.event.KeyEvent.VK_DOWN);
            assertTrue(Components.onTheEventThread(list::isPopupVisible), "Down closed the Home list");
            assertNull(session.stations().getHome(square), "Down alone set a home");

            try (Answering yes = Answering.start(message -> Answering.pressAt(0)))
            {
                support.Keys.press(list, java.awt.event.KeyEvent.VK_ENTER);
                assertTrue(Components.waitFor(() -> next.equals(session.stations().getHome(square)), 10000), "Down and Enter set "
                    + session.stations().getHome(square) + ", not " + next + "; asked " + yes.asked());
            }

            assertFalse(Components.onTheEventThread(list::isPopupVisible), "the Home list stayed open after Enter");
            assertTrue(Components.onTheEventThread(window::isShowing), "Enter in Home closed Station Settings");
            assertSame(Components.onTheEventThread(window::getMostRecentFocusOwner), homeList(window),
                "the keyboard left Home after a pick");
        }
        finally
        {
            noHomeAndClosed(square);
        }
    }

    /**
     * Home ends with Another Locomotive... (FR-338, as D415 B's Train list): Enter on it opens the picker over Station
     * Settings with Find, every train on the layout and the rest of the roster, the home chosen, and Use current and
     * Use active for the train standing there and the one being driven (D438 A), in line with the list (MT-1213).
     * Cancel keeps the home, OK on it asks nothing and leaves the setup clean; Use current, then Use active, set theirs.
     *
     * MUTATION: drop `endWithAnother` from `fillHome`, leave `allLocomotives` out of `homeOffered`, drop either
     * `.shortcut(` from `pickHome`, drop the border from `LocomotivePicker.shortcutRow`, apply the picker's Cancel as
     * None, or apply a pick of the current home, and this fails.
     */
    @Test(timeOut = 120000)
    public void testHomesAnotherLocomotiveIsThePicker() throws Exception
    {
        TileKey square = Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(each.getPage()) && session.getStore().isStation(each)
                    && session.trains().getLocomotiveNameAt(each) != null) return each;
            }
            throw new AssertionError("precondition: no station with a train on " + PAGE);
        });
        String standing = Components.onTheEventThread(() -> session.trains().getLocomotiveNameAt(square));
        List<String> placed = placedTrains();
        String home = placed.stream().filter(name -> !name.equals(standing)).findFirst().get();
        String driven = model.getLocList().stream().filter(name -> !placed.contains(name)).findFirst().get();
        java.lang.reflect.Field active = TrainControlUI.class.getDeclaredField("activeLoc");
        active.setAccessible(true);
        Object wasActive = active.get(ui);
        active.set(ui, model.getLocByName(driven));
        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", home); return null; });

        try
        {
            // CANCEL: the home kept, and the list back on it
            javax.swing.JDialog picker = anotherForHome(square);
            StationSettingsWindow window = panel.stationSettingsWindow();
            assertSame(picker.getOwner(), window, "the picker does not hang off Station Settings");
            assertNotNull(Components.onTheEventThread(() -> Components.named(picker, "home.find", JTextField.class)),
                "the picker has no Find");
            Set<String> roster = new java.util.TreeSet<>(model.getLocList());
            roster.addAll(placed);
            assertEquals(new java.util.TreeSet<>(rowsOf(picker)), roster, "the picker does not offer the layout's trains"
                + " and the rest of the roster");
            assertTrue(Components.onTheEventThread(() -> Components.named(picker, "home.train." + home,
                AbstractButton.class).isSelected()), "the picker did not open with the home " + home + " chosen");
            for (String train : new String[] {standing, driven})
            {
                assertNotNull(Components.onTheEventThread(() -> Components.named(picker, "home.use." + train,
                    AbstractButton.class)), "the picker has no shortcut for " + train);
            }
            int[] lefts = Components.onTheEventThread(() -> new int[] {
                javax.swing.SwingUtilities.convertPoint(Components.named(picker, "home.use." + standing,
                    AbstractButton.class), 0, 0, picker).x,
                javax.swing.SwingUtilities.convertPoint(Components.find(picker, javax.swing.JScrollPane.class, null), 0, 0,
                    picker).x});
            assertEquals(lefts[0], lefts[1], "Use current does not start in line with the list");
            Components.press(Components.onTheEventThread(() -> Components.named(picker, "home.cancel", AbstractButton.class)));
            assertTrue(Components.waitFor(() -> !picker.isShowing(), 10000), "Cancel left the picker open");
            Components.settle();
            assertEquals(session.stations().getHome(square), home, "Cancel in the picker changed the home");
            assertEquals(Components.onTheEventThread(homeList(window)::getSelectedItem), home, "Cancel in the picker did"
                + " not put Home back");

            // OK ON THE HOME ALREADY SET: nothing asked, and the setup left clean (the fixture's own write dirtied it)
            javax.swing.JDialog again = anotherForHome(square);
            java.lang.reflect.Field dirty = Reflect.field(AutonomySession.class, "dirty");
            Components.onTheEventThread(() -> { dirty.setBoolean(session, false); return null; });
            Components.press(Components.onTheEventThread(() -> Components.named(again, "home.ok",
                AbstractButton.class)));
            assertTrue(Components.waitFor(() -> !again.isShowing(), 10000), "OK left the picker open");
            Components.settle();
            assertNull(aQuestion(), "OK on the home already set asked");
            assertFalse(panel.isDirty(), "OK on the home already set wrote it again");

            // USE CURRENT, THEN USE ACTIVE: each at once
            for (String train : new String[] {standing, driven}) pressForHome(anotherForHome(square), "home.use." + train,
                square, train);
        }
        finally
        {
            active.set(ui, wasActive);
            noHomeAndClosed(square);
        }
    }

    /**
     * MT-1187 through the key itself with the track power off (OB-582): Control+H on the editor opens Station Settings
     * and asks nothing first, as a home edits the setup, not the railway; in Another Locomotive..., part of a name in
     * Find, Down and OK make the first match the home.
     *
     * MUTATION: ask `refusedToSendATrain(false)` at the top of `promptHomeFor`, or drop Find's Down binding, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testTheHomeKeyWithThePowerOffFindsInAnotherLocomotive() throws Exception
    {
        TileKey square = aStation();
        boolean wasOn = model.getPowerState();
        support.SettingsWindow.power(ui, model, false);
        try
        {
            javax.swing.JDialog finding = anotherForHome(square);
            List<String> rows = rowsOf(finding);
            String typed = rows.get(rows.size() - 1);
            JTextField find = Components.onTheEventThread(() -> Components.named(finding, "home.find",
                JTextField.class));
            Components.onTheEventThread(() -> { find.setText(typed.substring(0, typed.length() - 1)); return null; });
            String first = rowsOf(finding).get(0);
            support.Keys.press(find, java.awt.event.KeyEvent.VK_DOWN);
            row(finding, first, "Down from a typed Find");
            pressForHome(finding, "home.ok", square, first);
        }
        finally
        {
            support.SettingsWindow.power(ui, model, wasOn);
            noHomeAndClosed(square);
        }
    }

    /**
     * With no home set, Another Locomotive... opens its picker with no row chosen and OK gray, so OK cannot make the
     * first row the home by accident; a row pressed lights OK, which makes it the home (OB-599).
     *
     * MUTATION: drop `showTicks`'s `ok.setEnabled`, or the nothing-set exception from `LocomotivePicker.fill`, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testHomesPickerWithNoHomeChoosesNothingUntilARowIs() throws Exception
    {
        TileKey square = aStation();
        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", null); return null; });

        try
        {
            javax.swing.JDialog picker = anotherForHome(square);
            AbstractButton ok = Components.onTheEventThread(() -> Components.named(picker, "home.ok", AbstractButton.class));
            List<AbstractButton> rows = Components.onTheEventThread(() -> Components.all(picker, AbstractButton.class,
                b -> b.getName() != null && b.getName().startsWith("home.train.")));
            assertFalse(rows.isEmpty(), "precondition: the picker offers no row");
            assertFalse(Components.onTheEventThread(() -> rows.stream().anyMatch(AbstractButton::isSelected)),
                "the picker opened with a row chosen though no home is set");
            assertFalse(Components.onTheEventThread(ok::isEnabled), "OK is not gray with no row chosen");

            String first = rowsOf(picker).get(0);
            Components.onTheEventThread(() ->
            {
                Components.named(picker, "home.train." + first, AbstractButton.class).doClick();
                return null;
            });
            assertTrue(Components.onTheEventThread(ok::isEnabled), "OK stayed gray after a row was chosen");
            pressForHome(picker, "home.ok", square, first);
        }
        finally
        {
            noHomeAndClosed(square);
        }
    }

    /**
     * The picker holds a least size: asked smaller, it keeps its prompt whole, Find, every button and about three rows
     * (OB-600).
     *
     * MUTATION: drop the `setMinimumSize` from `LocomotivePicker.ask`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheLocomotivePickerHoldsItsLeastSize() throws Exception
    {
        TileKey square = aStation();

        try
        {
            javax.swing.JDialog picker = anotherForHome(square);
            List<String> cut = cutWhenSmall(picker, Components.onTheEventThread(() -> Components.find(picker,
                AbstractButton.class, b -> b.getName() != null && b.getName().startsWith("home.train.")).getHeight()));
            assertTrue(cut.isEmpty(), "the picker made small cuts its parts: " + cut);
            Components.press(Components.onTheEventThread(() -> Components.named(picker, "home.cancel", AbstractButton.class)));
            assertTrue(Components.waitFor(() -> !picker.isShowing(), 10000), "Cancel left the picker open");
        }
        finally
        {
            noHomeAndClosed(square);
        }
    }

    /**
     * Home's picker opens with a home far down the list in sight, not at the list's top with no row chosen in view.
     *
     * MUTATION: drop `showChosen()` from `LocomotivePicker.ask`'s `windowOpened`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testHomesPickerOpensWithAFarHomeInSight() throws Exception
    {
        TileKey square = aStation();

        try
        {
            String[] home = new String[1];
            javax.swing.JDialog picker = withAFarHome(square, home);
            AbstractButton row = row(picker, home[0], "opening on a far home");
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> ((JComponent) row.getParent())
                .getVisibleRect().contains(row.getBounds())), 5000), "the picker opened with the home " + home[0]
                + " out of sight");
            Components.press(Components.onTheEventThread(() -> Components.named(picker, "home.cancel", AbstractButton.class)));
        }
        finally
        {
            noHomeAndClosed(square);
        }
    }

    /**
     * OK is gray while Find shows no row, the home included, as OK would then answer nothing; it lights again once
     * Find shows the home.
     *
     * MUTATION: drop `chosenShown()` from `LocomotivePicker.showTicks`'s `ok.setEnabled`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testHomesPickerGraysOkWhileFindShowsNoRow() throws Exception
    {
        TileKey square = aStation();

        try
        {
            javax.swing.JDialog picker = withAFarHome(square, new String[1]);
            AbstractButton ok = Components.onTheEventThread(() -> Components.named(picker, "home.ok", AbstractButton.class));
            JTextField find = Components.onTheEventThread(() -> Components.named(picker, "home.find", JTextField.class));
            assertTrue(Components.onTheEventThread(ok::isEnabled), "precondition: OK is gray on the home");
            Components.onTheEventThread(() -> { find.setText("zzzq"); return null; });
            assertTrue(rowsOf(picker).isEmpty(), "precondition: Find matching nothing shows rows");
            assertFalse(Components.onTheEventThread(ok::isEnabled), "OK is lit while Find shows no row");
            Components.onTheEventThread(() -> { find.setText(""); return null; });
            assertTrue(Components.onTheEventThread(ok::isEnabled), "OK stayed gray once Find showed the home again");
            Components.press(Components.onTheEventThread(() -> Components.named(picker, "home.cancel", AbstractButton.class)));
        }
        finally
        {
            noHomeAndClosed(square);
        }
    }

    /**
     * Home's picker made larger gives the list most of the extra height, rather than a gray band over OK and Cancel.
     *
     * MUTATION: cap the scroll pane's height in `LocomotivePicker.fill` again, or let the other parts in `laidOut` grow,
     * and this fails.
     */
    @Test(timeOut = 120000)
    public void testHomesPickerListGrowsWithTheWindow() throws Exception
    {
        TileKey square = aStation();

        try
        {
            javax.swing.JDialog picker = withAFarHome(square, new String[1]);
            int[] tall = Components.onTheEventThread(() ->
            {
                javax.swing.JScrollPane scroll = Components.inside(picker.getContentPane(), javax.swing.JScrollPane.class);
                int window = picker.getHeight(), list = scroll.getHeight();
                picker.setSize(900, 800);
                picker.validate();
                return new int[] {window, list, picker.getHeight(), scroll.getHeight()};
            });
            assertTrue(tall[2] - tall[0] > 100, "precondition: the picker did not grow: " + Arrays.toString(tall));
            assertTrue(tall[3] - tall[1] >= (tall[2] - tall[0]) * 3 / 4, "the list took " + (tall[3] - tall[1])
                + " px of the " + (tall[2] - tall[0]) + " px the window grew");
            Components.press(Components.onTheEventThread(() -> Components.named(picker, "home.cancel", AbstractButton.class)));
        }
        finally
        {
            noHomeAndClosed(square);
        }
    }

    /** Home's picker over the square, its home set to a train two thirds down the list (into `home`), past the first rows. */
    private javax.swing.JDialog withAFarHome(TileKey square, String[] home) throws Exception
    {
        javax.swing.JDialog first = anotherForHome(square);
        List<String> rows = rowsOf(first);
        Components.press(Components.onTheEventThread(() -> Components.named(first, "home.cancel", AbstractButton.class)));
        assertTrue(Components.waitFor(() -> !first.isShowing(), 10000), "Cancel left the picker open");
        int at = rows.size() * 2 / 3;
        while (rows.get(at).startsWith("# ")) at++;
        assertTrue(at > 20, "precondition: the list has too few rows to scroll: " + rows.size());
        home[0] = rows.get(at);
        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", home[0]); return null; });
        return anotherForHome(square);
    }

    /**
     * Information For's Another... list (FR-325) holds the same least size: asked smaller, its words, Find, both
     * buttons and about three rows stay whole (OB-600).
     *
     * MUTATION: drop the `holdAtLeast` from `LocomotivePicker.several`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testInformationForsAnotherListHoldsItsLeastSize() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());
        javax.swing.JDialog popup = pressFor(window, "station.trainsForPick", "autosetup.ui.trainsForTitle");
        javax.swing.JDialog another = pressFor(popup, "trainsFor.another", "autosetup.ui.trainsForAnotherTitle");

        try
        {
            List<String> cut = cutWhenSmall(another, Components.onTheEventThread(() ->
                Components.named(another, "trainsFor.anotherList", JList.class).getCellBounds(0, 0).height));
            assertTrue(cut.isEmpty(), "the Another... list made small cuts its parts: " + cut);
        }
        finally
        {
            for (javax.swing.JDialog each : new javax.swing.JDialog[] {another, popup})
            {
                Components.onTheEventThread(() ->
                {
                    Components.named(each, "trainsFor.cancel", AbstractButton.class).doClick();
                    return null;
                });
                assertTrue(Components.waitFor(() -> !each.isShowing(), 10000), "Cancel left " + each.getTitle() + " open");
            }
            StationDoors.close(window);
        }
    }

    /**
     * What a picker asked for 200x150 cuts: a size other than its least, a button, Find or words outside its list, or a
     * list under about three rows of `row` px.
     */
    private static List<String> cutWhenSmall(javax.swing.JDialog picker, int row)
    {
        return Components.onTheEventThread(() ->
        {
            java.awt.Dimension least = picker.getMinimumSize();
            picker.setSize(200, 150);
            picker.validate();
            List<String> out = new java.util.ArrayList<>();
            if (!picker.getSize().equals(least)) out.add("asked 200x150, it is " + picker.getSize() + ", least " + least);
            for (JComponent part : Components.all(picker, JComponent.class, c -> (c instanceof javax.swing.JButton
                && !(c.getParent() instanceof javax.swing.JScrollBar)) || c instanceof JTextField
                || (c instanceof javax.swing.JLabel && c.isVisible()
                && javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, c) == null)))
            {
                if (!part.isShowing() || part.getVisibleRect().width < part.getPreferredSize().width
                    || part.getVisibleRect().height < part.getHeight())
                {
                    out.add(part.getName() + " cut: " + part.getVisibleRect() + " of " + part.getPreferredSize());
                }
            }
            javax.swing.JScrollPane scroll = Components.inside(picker.getContentPane(), javax.swing.JScrollPane.class);
            if (scroll.getViewport().getHeight() < 3 * row - 2)
            {
                out.add("the list shows " + scroll.getViewport().getHeight() + " px, rows of " + row);
            }
            return out;
        });
    }

    /**
     * The Exit and Entry guard rows keep their pencils and Xs in one column, whatever the signals' widths: 81 against
     * 107, against None, and against three signals (OB-601).
     *
     * MUTATION: drop the wider of the two from `fillGuard`'s caller, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheGuardRowsPencilsAndXsLineUp() throws Exception
    {
        TileKey square = aStation();
        Components.onTheEventThread(() ->
        {
            assertNull(session.guards().addGuard(square, false, new org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal(
                81, null, null)), "precondition: exit guard 81 refused");
            assertNull(session.guards().addGuard(square, true, new org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal(
                107, null, null)), "precondition: entry guard 107 refused");
            return null;
        });
        StationSettingsWindow window = StationDoors.open(panel, square);

        try
        {
            assertEquals(guardColumns(window), Arrays.asList(0, 0), "the Entry row's pencil and X against the Exit row's,"
                + " 81 and 107");
            Components.onTheEventThread(() ->
            {
                session.guards().setEntrySignals(square, java.util.Collections.emptyList());
                panel.refresh();
                return null;
            });
            Components.settle();
            StationDoors.current(window);
            assertEquals(StationDoors.text(window, "station.entryGuard"), I18n.t("autosetup.ui.labelNone"),
                "precondition: the Entry guard row does not show None");
            assertEquals(guardColumns(window), Arrays.asList(0, 0), "the Entry row's pencil and X against the Exit row's,"
                + " 81 and None");
            Components.onTheEventThread(() ->
            {
                for (int address : new int[] {107, 200, 300})
                {
                    assertNull(session.guards().addGuard(square, true, new org.traincontrol.automationui.AutonomyCompanionStore
                        .GuardSignal(address, null, null)), "precondition: entry guard " + address + " refused");
                }
                panel.refresh();
                return null;
            });
            Components.settle();
            StationDoors.current(window);
            assertEquals(guardColumns(window), Arrays.asList(0, 0), "the Entry row's pencil and X against the Exit row's,"
                + " 81 and three signals " + StationDoors.text(window, "station.entryGuard"));
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                session.guards().setProtectingSignals(square, java.util.Collections.emptyList());
                session.guards().setEntrySignals(square, java.util.Collections.emptyList());
                return null;
            });
            StationDoors.close(window);
        }
    }

    /**
     * In one open window, both guard rows' pencils and Xs stay where they are as the Exit signal changes from 81 to None
     * to 2047 DCC, the widest one address, beside an Entry row at None (OB-601).
     *
     * MUTATION: drop the widths from `fillGuard`'s loop, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheGuardRowsPencilsHoldStillAsTheSignalsChange() throws Exception
    {
        TileKey square = aStation();
        exitGuardAt(square, 81, null);
        StationSettingsWindow window = StationDoors.open(panel, square);

        try
        {
            List<Integer> at81 = guardSpots(window);
            for (Integer address : new Integer[] {null, Accessory.MAX_DCC_ADDRESS})
            {
                exitGuardAt(square, address, Accessory.accessoryDecoderType.DCC);
                Components.onTheEventThread(() ->
                {
                    panel.refresh();
                    return null;
                });
                Components.settle();
                StationDoors.current(window);
                String shown = StationDoors.text(window, "station.exitGuard");

                assertEquals(shown, address == null ? I18n.t("autosetup.ui.labelNone") : address + " DCC",
                    "precondition: the Exit guard row's signal");
                assertEquals(guardSpots(window), at81, "[Exit pencil, Entry pencil, Exit X, Entry X] moved from 81 to "
                    + shown);
            }
        }
        finally
        {
            exitGuardAt(square, null, null);
            StationDoors.close(window);
        }
    }

    /** The Exit guard row at the one signal `address` on `protocol`, or none when it is null; the Entry row at none. */
    private static void exitGuardAt(TileKey square, Integer address, Accessory.accessoryDecoderType protocol)
    {
        Components.onTheEventThread(() ->
        {
            session.guards().setProtectingSignals(square, java.util.Collections.emptyList());
            session.guards().setEntrySignals(square, java.util.Collections.emptyList());
            if (address != null) assertNull(session.guards().addGuard(square, false, new AutonomyCompanionStore.GuardSignal(
                address, protocol, null)), "precondition: exit guard " + address + " refused");
            return null;
        });
    }

    /** Where the Exit and Entry rows' pencils and Xs (their room, which a hidden X keeps) sit across the window. */
    private static List<Integer> guardSpots(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() ->
        {
            List<Integer> out = new java.util.ArrayList<>();
            for (String part : new String[] {"exitGuardChange", "entryGuardChange", "exitGuardReset", "entryGuardReset"})
            {
                java.awt.Component shown = Components.named(window, "station." + part, JComponent.class);
                if (part.endsWith("Reset")) shown = shown.getParent();
                out.add(javax.swing.SwingUtilities.convertPoint(shown, 0, 0, window).x);
            }
            return out;
        });
    }

    /** How far the Entry row's pencil and X (its room, which a hidden X keeps) sit right of the Exit row's. */
    private static List<Integer> guardColumns(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() ->
        {
            List<Integer> out = new java.util.ArrayList<>();
            for (String part : new String[] {"GuardChange", "GuardReset"})
            {
                java.awt.Component exit = Components.named(window, "station.exit" + part, JComponent.class);
                java.awt.Component entry = Components.named(window, "station.entry" + part, JComponent.class);
                if (part.endsWith("Reset"))
                {
                    exit = exit.getParent();
                    entry = entry.getParent();
                }
                out.add(javax.swing.SwingUtilities.convertPoint(entry, 0, 0, window).x
                    - javax.swing.SwingUtilities.convertPoint(exit, 0, 0, window).x);
            }
            return out;
        });
    }

    /**
     * Control+A's twin in the autonomy editor: Control+H over a station showing its tooltip opens Station Settings
     * with no tooltip left over it (OB-584).
     *
     * MUTATION: drop the hierarchy listener from `HoverTooltips.install`, and the station's tooltip stays over the
     * window.
     */
    @Test(timeOut = 120000)
    public void testTheHomeKeyClosesTheSquaresTooltip() throws Exception
    {
        StationSettingsWindow window = homeKeyPressed(aStation(), "Station Settings over a tooltip", true);
        // Under the 4 s after which Swing takes a tooltip off by itself
        assertTrue(Components.waitFor(() -> !support.Mouse.aTooltipShows(), 1000), "the station's tooltip stayed over"
            + " Station Settings");
        StationDoors.close(window);
    }

    /**
     * Control+H with no locomotive in the database and none placed says so, as before FR-337, and opens no Station
     * Settings (D443 A).
     *
     * MUTATION: drop the no-locomotive check from `promptHomeFor`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheHomeKeyWithNoLocomotiveAnywhereSaysSoAndOpensNothing() throws Exception
    {
        TileKey square = aStation();
        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(square, "home", null);
            for (TileKey each : session.getReducer().getPoints().keySet()) session.trains().placeLocomotive(each, null);
            return null;
        });

        support.AskingWindows.withOnlyTheseLocomotives(model, java.util.Collections.<String>emptyList(), () ->
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                pressControlH(square, false);
                assertTrue(answering.awaitAsked(1, 10000), "Control+H with no locomotive said nothing");
                Components.settle();
                assertEquals(answering.asked(), Arrays.asList(I18n.t("error.noLocs")), "Control+H with no locomotive"
                    + " did not say so");
            }
            assertNull(panel.stationSettingsWindow(), "Control+H with no locomotive opened Station Settings");
        });
    }

    /**
     * Control+H pressed on the editor over this square, its tooltip showing first where asked; the Station Settings it
     * opens with Home dropped open, with nothing asked before it.
     */
    private StationSettingsWindow homeKeyPressed(TileKey square, String what, boolean tip) throws Exception
    {
        pressControlH(square, tip);
        assertTrue(Components.waitFor(() -> aQuestion() != null || Components.onTheEventThread(() ->
            panel.stationSettingsWindow() != null && homeList(panel.stationSettingsWindow()).isPopupVisible()), 10000),
            "Control+H did not open " + what + " with Home dropped open; the window: " + panel.stationSettingsWindow()
            + ", the square under the pointer: " + Components.onTheEventThread(editor::hoveredSquare));
        assertNull(aQuestion(), "Control+H asked before " + what);
        return panel.stationSettingsWindow();
    }

    /** Control+H pressed on the editor over this square, after its tooltip where asked. */
    private void pressControlH(TileKey square, boolean tip) throws Exception
    {
        if (tip) assertTrue(support.Mouse.restForItsTooltip(pointAt(square)), "precondition: the station shows no tooltip");

        // Found, pointed at and pressed over in one step, as a redraw between them leaves the pointer on no square; the
        // editor asks for the square a turn later still
        Components.onTheEventThread(() ->
        {
            pointAt(square);
            support.Keys.press(editor, java.awt.event.KeyEvent.VK_H, java.awt.event.InputEvent.CTRL_DOWN_MASK);
            return null;
        });
        Components.settle();
    }

    /** Puts the pointer on the square as the page draws it now, and gives that label. */
    private org.traincontrol.gui.layout.LayoutLabel pointAt(TileKey square) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            org.traincontrol.gui.layout.LayoutLabel label = squareOn(square);
            editor.receiveMoveEvent(new java.awt.event.MouseEvent(label, java.awt.event.MouseEvent.MOUSE_MOVED, 0L, 0,
                1, 1, 0, false, java.awt.event.MouseEvent.NOBUTTON), label);
            return label;
        });
    }

    /** Control+H over the square, Down to Home's last row, Another Locomotive..., and Enter: its picker once showing. */
    private javax.swing.JDialog anotherForHome(TileKey square) throws Exception
    {
        // A home set reads an open Station Settings again, which closes a list dropped before that
        Components.settle();
        javax.swing.JComboBox<?> list = homeList(homeKeyPressed(square, "Station Settings", false));
        int steps = Components.onTheEventThread(() -> list.getItemCount() - 1 - list.getSelectedIndex());
        for (int i = 0; i < steps; i++) support.Keys.press(list, java.awt.event.KeyEvent.VK_DOWN);
        assertEquals(Components.onTheEventThread(list::getSelectedItem), I18n.t("autosetup.ui.trainsForAnother"),
            "Home does not end with Another Locomotive...");
        support.Keys.press(list, java.awt.event.KeyEvent.VK_ENTER);
        assertTrue(Components.waitFor(() -> dialogTitled("autosetup.ui.trainsForAnotherTitle") != null, 10000),
            "Enter on Another Locomotive... opened no picker");
        return dialogTitled("autosetup.ui.trainsForAnotherTitle");
    }

    /** Takes the square's home away and closes Station Settings, after a claim on the home. */
    private void noHomeAndClosed(TileKey square) throws Exception
    {
        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", null); return null; });
        if (panel.stationSettingsWindow() != null) StationDoors.close(panel.stationSettingsWindow());
    }

    /** Presses a picker's button, answers yes to what a home asks, and waits for `train` to be the square's home. */
    private static void pressForHome(javax.swing.JDialog picker, String button, TileKey square, String train)
    {
        Components.press(Components.onTheEventThread(() -> Components.named(picker, button, AbstractButton.class)));
        try (Answering yes = Answering.start(message -> Answering.pressAt(0)))
        {
            assertTrue(Components.waitFor(() -> train.equals(session.stations().getHome(square)), 10000), button + " set "
                + session.stations().getHome(square) + ", not " + train + "; asked " + yes.asked());
        }
    }

    private static javax.swing.JComboBox<?> homeList(StationSettingsWindow window)
    {
        return StationDoors.part(window, "station.home", javax.swing.JComboBox.class);
    }

    /** What a question showing now says, or null. */
    private static String aQuestion()
    {
        return Components.onTheEventThread(() ->
        {
            for (java.awt.Window each : java.awt.Window.getWindows())
            {
                if (!each.isShowing() || !(each instanceof javax.swing.JDialog)) continue;
                javax.swing.JOptionPane pane = Components.inside(((javax.swing.JDialog) each).getContentPane(),
                    javax.swing.JOptionPane.class);
                if (pane != null) return String.valueOf(pane.getMessage());
            }
            return null;
        });
    }

    /** The picker's row for this train, asserted chosen. */
    private static AbstractButton row(javax.swing.JDialog dialog, String train, String after)
    {
        AbstractButton row = Components.onTheEventThread(() -> Components.named(dialog, "home.train." + train,
            AbstractButton.class));
        assertTrue(Components.onTheEventThread(row::isSelected), after + " did not choose " + train);
        return row;
    }

    /** Where Tab on the picker's first row sends the keyboard, read off its focus hook; on the event thread. */
    @SuppressWarnings("unchecked")
    private static java.awt.Component tabFrom(javax.swing.JDialog dialog) throws Exception
    {
        java.awt.Container picker = StationDoors.picker(dialog.getContentPane());
        java.lang.reflect.Field focus = Class.forName(StationDoors.PICKER).getDeclaredField("focus");
        focus.setAccessible(true);
        Object was = focus.get(picker);
        List<java.awt.Component> sent = new java.util.ArrayList<>();
        focus.set(picker, (java.util.function.Consumer<java.awt.Component>) sent::add);
        AbstractButton row = Components.find(picker, AbstractButton.class,
            b -> b.getName() != null && b.getName().contains(".train."));
        row.getActionMap().get("picker.TAB").actionPerformed(null);
        focus.set(picker, was);
        return sent.isEmpty() ? null : sent.get(0);
    }

    /** The trains on the layout, as the editor lists them. */
    @SuppressWarnings("unchecked")
    private List<String> placedTrains()
    {
        return Components.onTheEventThread(() -> (List<String>) Reflect.method(AutonomyEditorPanel.class,
            "placedLocomotives").invoke(panel));
    }

    /** A picker window's list as shown: each heading as "# heading", each row its text. */
    private static List<String> rowsOf(javax.swing.JDialog dialog)
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new java.util.ArrayList<>();
            javax.swing.JScrollPane scroll = Components.inside(StationDoors.picker(dialog.getContentPane()),
                javax.swing.JScrollPane.class);
            for (java.awt.Component each : ((java.awt.Container) scroll.getViewport().getView()).getComponents())
            {
                if (each instanceof AbstractButton) out.add(((AbstractButton) each).getText());
                else if (each instanceof javax.swing.JLabel) out.add("# " + ((javax.swing.JLabel) each).getText());
            }
            return out;
        });
    }

    /**
     * The two share one list, and All keeps it: Blacklist after All asks nothing and finds the same names.
     *
     * MUTATION: have `setWhichTrains(ALL)` clear the list, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAllKeepsTheListAndTheTwoShareIt() throws Exception
    {
        TileKey square = aStation();

        String train = model.getLocList().get(0);

        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(square, "home", null);
            session.stations().setWhichTrains(square, WhichTrains.WHITELIST, Arrays.asList(train));

            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertTrue(StationDoors.live(window, "station.whichChoose"), "the list cannot be changed under Whitelist");

        StationDoors.press(window, "station.whichAll", message -> { throw new AssertionError("All asked: " + message); });

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "All did not take");
        assertEquals(session.stations().getTrainList(square), Arrays.asList(train), "All threw the list away");
        assertFalse(StationDoors.live(window, "station.whichChoose"), "the list can be changed under All");

        StationDoors.press(window, "station.whichBlack", message -> { throw new AssertionError("Blacklist asked: " + message); });

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.BLACKLIST, "Blacklist did not take");
        assertEquals(session.stations().getTrainList(square), Arrays.asList(train), "the blacklist is not the same list");
    }

    /**
     * The list of trains is titled by what it does: Whitelist's, from its radio on an empty list and from Choose, as the
     * trains let in; Blacklist's, from Choose, as the trains kept out.
     *
     * MUTATION: title `EditorPrompts.promptTrainList`'s list "Locomotive Exclusions" whatever `which` is, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheListOfTrainsIsTitledByWhatItDoes() throws Exception
    {
        final TileKey square = aStation();
        final List<String> one = Arrays.asList(model.getLocList().get(0));

        // No home, which a list could shut out and so ask about first
        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", null); return null; });

        assertTitled(titlesAsked(StationDoors.open(panel, square), "station.whichWhite"), WhichTrains.WHITELIST,
            "Whitelist on an empty list");

        for (WhichTrains which : new WhichTrains[] {WhichTrains.WHITELIST, WhichTrains.BLACKLIST})
        {
            Components.onTheEventThread(() -> { session.stations().setWhichTrains(square, which, one); return null; });

            assertTitled(titlesAsked(StationDoors.open(panel, square), "station.whichChoose"), which, "Choose under "
                + which);
        }
    }

    /** The titles of the questions a control's click asks, each answered Cancel. */
    private static List<String> titlesAsked(StationSettingsWindow window, String control) throws Exception
    {
        final AbstractButton button = StationDoors.part(window, control, AbstractButton.class);
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);

        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            javax.swing.SwingUtilities.invokeLater(() ->
            {
                try
                {
                    button.doClick();
                }
                finally
                {
                    done.countDown();
                }
            });

            assertTrue(done.await(30, java.util.concurrent.TimeUnit.SECONDS), control + " did not finish");

            Components.settle();

            List<String> titles = new java.util.ArrayList<>();

            for (Answering.Question each : answering.questions()) titles.add(each.title);

            return titles;
        }
    }

    private static void assertTitled(List<String> titles, WhichTrains which, String door)
    {
        String expected = I18n.t(which == WhichTrains.WHITELIST ? "autosetup.ui.labelLocomotivesAllowed"
            : "autosetup.ui.labelLocomotiveExclusions");

        assertEquals(titles.size(), 1, "precondition: " + door + " did not open the list once: " + titles);
        assertTrue(titles.get(0).startsWith(expected), door + " opened the list of trains titled \"" + titles.get(0)
            + "\", not \"" + expected + "\"");
    }

    // ------------------------------------------------------------------------------------------ closed stays closed

    /**
     * A window closed while its matrix question is still being answered stays closed: the answer's paint made it
     * displayable again, its pointer watch registered again until the editor closed.
     *
     * MUTATION: drop `|| tile == null` from the posted paint in `StationSettingsWindow.askTheRailway`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAWindowClosedBeforeItsMatrixAnswersStaysClosed() throws Exception
    {
        TileKey square = aStation();

        final java.util.concurrent.ThreadPoolExecutor worker = (java.util.concurrent.ThreadPoolExecutor)
            Reflect.get(AutonomyEditorPanel.class, panel, "WhyRenderer");
        final StationSettingsWindow[] window = new StationSettingsWindow[1];

        // Held so the window closes before the answer comes
        final java.util.concurrent.CountDownLatch held = holdTheMatrixWorker();

        try
        {
            window[0] = Components.onTheEventThread(() -> panel.openStationSettings(square));

            Components.settle();

            assertFalse(window[0].matrixIsCurrent(), "precondition: the matrix answered while its worker was held");

            pressEscapeOn(window[0]);

            assertFalse(Components.onTheEventThread(() -> window[0].isDisplayable()), "precondition: Escape did not"
                + " close the window");
        }
        finally
        {
            held.countDown();
        }

        assertTrue(Components.waitFor(() -> worker.getActiveCount() == 0 && worker.getQueue().isEmpty(), 30000),
            "precondition: the matrix question was never answered");

        Components.settle();

        assertFalse(Components.onTheEventThread(() -> window[0].isDisplayable()), "the matrix answer arriving after"
            + " the window closed made it displayable again");
    }

    /** Holds the one worker the matrix question goes to until the latch is counted down. */
    private java.util.concurrent.CountDownLatch holdTheMatrixWorker() throws Exception
    {
        java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);

        ((java.util.concurrent.ExecutorService) Reflect.get(AutonomyEditorPanel.class, panel, "WhyRenderer")).execute(() ->
        {
            try
            {
                held.await(60, java.util.concurrent.TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });

        return held;
    }

    /**
     * Station Settings is up at its final height before its matrix answers, and does not grow when the answer lands:
     * the matrix's rows stand blank until then, and nothing on the event thread waits for the answer (OB-563).
     *
     * MUTATION: drop the blank `show` from the `StationMatrixPanel` constructor, and the window grows as the answer
     * lands; or wait for the answer in `StationSettingsWindow.askTheRailway`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheWindowOpensAtItsFinalHeightBeforeItsMatrixAnswers() throws Exception
    {
        assertFalse(support.SourceOf.withoutComments(support.SourceOf.body("void askTheRailway()"))
            .matches("(?s).*(TimeUnit|wait[(]|sleep[(]|join[(]).*"),
            "the event thread still waits for the matrix's answer");

        TileKey square = aStation();
        final StationSettingsWindow[] window = new StationSettingsWindow[1];
        final java.util.concurrent.CountDownLatch held = holdTheMatrixWorker();
        int before;

        try
        {
            window[0] = Components.onTheEventThread(() -> panel.openStationSettings(square));
            Components.settle();

            assertTrue(Components.onTheEventThread(() -> window[0].isShowing() && !window[0].matrixIsCurrent()),
                "precondition: the window is not up with its matrix question held");
            before = Components.onTheEventThread(window[0]::getHeight);
        }
        finally
        {
            held.countDown();
        }

        assertTrue(Components.waitFor(() -> window[0].matrixIsCurrent(), 30000), "precondition: the matrix never answered");
        Components.settle();

        assertEquals((int) Components.onTheEventThread(window[0]::getHeight), before,
            "Station Settings grew when its matrix answered");
    }

    /**
     * Station Settings keeps its height as its table's answers change (D367): a row whose two sides may answer
     * differently keeps room for a line per side from the blank table on, so Yes on one side and Some trains on the
     * other, for any train or for the trains chosen, moves neither the table nor the window; a station of one copy,
     * whose sides always agree, keeps no such room.
     *
     * MUTATION: drop the `keepRoomFor` call from `askTheRailway`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheTableKeepsItsHeightWhenTheSidesAnswerDifferently() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();
        List<org.traincontrol.base.Locomotive> two = twoPlaced();
        final StationSettingsWindow[] window = new StationSettingsWindow[1];
        List<Integer> blank;

        // Only the first train may stop arriving by one side, and the other side has no limit
        StationSettingsWindow listing = StationDoors.open(panel, noLimits(square));
        listToStop(listing, square, 1, two.get(0).getName());
        StationDoors.close(listing);

        final java.util.concurrent.CountDownLatch held = holdTheMatrixWorker();

        try
        {
            window[0] = Components.onTheEventThread(() -> panel.openStationSettings(square));
            Components.settle();
            blank = heights(window[0]);
        }
        finally
        {
            held.countDown();
        }

        StationDoors.current(window[0]);
        assertTrue(splitCells(window[0]) > 0, "precondition: no cell answers differently by side for any train");
        assertEquals(heights(window[0]), blank, "table and window, blank and then answered for any train");

        pick(window[0], two.get(1).getName());

        assertEquals(splitCells(window[0]), 0, "precondition: a cell answers differently by side for the train not listed");
        assertEquals(heights(window[0]), blank, "table and window, for the train not listed");

        pick(window[0], two.get(0).getName(), two.get(1).getName());

        assertTrue(splitCells(window[0]) > 0, "precondition: no cell answers differently by side for both trains");
        assertEquals(heights(window[0]), blank, "table and window, for both trains");

        StationDoors.close(window[0]);

        TileKey one = Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(each.getPage()) && session.getStore().isStation(each) && copiesOf(each) == 1) return each;
            }
            throw new AssertionError("precondition: no station of one copy on " + PAGE);
        });
        StationSettingsWindow single = StationDoors.open(panel, one);

        assertEquals(keptRoom(single).get(1), java.util.Collections.emptyList(),
            "rows kept two lines tall on a station whose sides always agree");

        StationDoors.close(single);
    }

    /**
     * Station Settings keeps room for a second line only in a row whose two sides may answer differently, read from the
     * copies' settings (D367): a stop list on one side of a station with a copy per side keeps it in Sent Here alone, the
     * one row that list can split, so the table is one line taller, not four; the same list on both sides keeps none.
     *
     * MUTATION: in `LayoutStandingRules.lines`, keep a line per side wherever two sides may say other than No; or note
     * each cell rather than its limits in `may`; and this fails.
     */
    @Test(timeOut = 180000)
    public void testARowKeepsRoomOnlyWhereItsSidesCanDiffer() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();
        String first = twoPlaced().get(0).getName();
        StationSettingsWindow window = StationDoors.open(panel, noLimits(square));
        List<Object> none = keptRoom(window);

        assertEquals(none.get(1), java.util.Collections.emptyList(), "precondition: rows kept tall with no list");

        listToStop(window, square, 1, first);
        List<Object> one = keptRoom(window);

        assertEquals(one.get(1), Arrays.asList("SENT_HERE"), "the rows kept two lines tall, a list on one side");
        assertEquals((int) one.get(0) - (int) none.get(0), none.get(2), "the table grew by other than one line");

        listToStop(window, square, 2, first);
        List<Object> both = keptRoom(window);

        assertEquals(both.get(1), java.util.Collections.emptyList(), "rows kept two lines tall, the same list on both sides");
        assertEquals(both.get(0), none.get(0), "the table's height with the same list on both sides");
        StationDoors.close(window);
    }

    /** A station with a copy per side, with no length limit and every train allowed. */
    private static TileKey noLimits(TileKey square)
    {
        assertTrue(copiesOf(square) > 1, "precondition: the station has no copy per side");
        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(square, "maxTrainLength", null);
            session.stations().setWhichTrains(square, WhichTrains.ALL, java.util.Collections.emptyList());
            return null;
        });
        return square;
    }

    /** Lists this train alone to stop by each of the first `sides` sides, through the window's lists per side. */
    private static void listToStop(StationSettingsWindow window, TileKey square, int sides, String train) throws Exception
    {
        if (!Components.onTheEventThread(() -> Components.named(window, "station.whichPerSide", AbstractButton.class)
            .isSelected())) StationDoors.press(window, "station.whichPerSide");
        for (int i = 0; i < sides; i++)
        {
            final int at = i;
            StationDoors.pickAndAnswer(window, "station.which." + Components.onTheEventThread(() ->
                session.stations().arrivalSides(square).get(at).name()) + ".stop", I18n.t("autosetup.ui.stationWhichWhite"),
                message -> StationDoors.choosing(train));
        }
    }

    private static List<Object> keptRoom(StationSettingsWindow window)
    {
        StationDoors.current(window);

        return Components.onTheEventThread(() ->
        {
            List<String> tall = new java.util.ArrayList<>();
            int line = 0;
            for (StandingRules.Row row : StandingRules.Row.values())
            {
                JComponent cell = Components.named(window, "station.cell." + row + ".hand", JComponent.class);
                line = cell.getComponent(0).getPreferredSize().height;
                if (cell.getHeight() >= 2 * line) tall.add(row.name());
            }
            return Arrays.<Object>asList(Components.named(window, "station.matrix", JComponent.class).getPreferredSize()
                .height, tall, line);
        });
    }

    private static int copiesOf(TileKey square)
    {
        return session.getStationIndex().pointNamesAt(square).size();
    }

    /** The table's height and the window's. */
    private static List<Integer> heights(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() -> Arrays.asList(Components.named(window, "station.matrix",
            JComponent.class).getHeight(), window.getHeight()));
    }

    /** How many cells draw a line per side: two sides saying different answers, neither of them No. */
    private static int splitCells(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() ->
        {
            int out = 0;
            for (StandingRules.Row row : StandingRules.Row.values())
            {
                for (String tier : new String[] {"auto", "hand"})
                {
                    Set<StandingRules.Answer> said = new LinkedHashSet<>(window.drawnForTest(row, tier).values());
                    said.remove(StandingRules.Answer.NO);
                    if (said.size() > 1) out++;
                }
            }
            return out;
        });
    }

    /**
     * A window aimed at a square that is no Point closes, and stays closed: `aim` went on to `pack()` after the reload
     * had closed it.
     *
     * MUTATION: drop the `tile == null` return after `reload()` in `StationWindowBase.aim`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAWindowAimedAtASquareThatIsNoPointStaysClosed() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        TileKey plain = Components.onTheEventThread(() ->
        {
            org.traincontrol.base.LayoutDiagram diagram = model.getLayout(PAGE);

            for (int x = 0; x < diagram.getSx(); x++)
            {
                for (int y = 0; y < diagram.getSy(); y++)
                {
                    TileKey each = new TileKey(PAGE, x, y);

                    if (diagram.getComponent(x, y) != null && !session.getReducer().getPoints().containsKey(each))
                        return each;
                }
            }

            throw new AssertionError("precondition: no square of " + PAGE + " that is no Point");
        });

        final java.lang.reflect.Method aimAt = Reflect.method(StationSettingsWindow.class, "aimAt", List.class);

        Components.onTheEventThread(() -> aimAt.invoke(window, java.util.Collections.singletonList(plain)));

        Components.settle();

        assertFalse(Components.onTheEventThread(() -> window.isDisplayable()), "Station Settings aimed at " + plain
            + ", which is no Point, closed and was made displayable again");
    }

    /**
     * Turning on a kept list that shuts out the station's home locomotive warns, as choosing the list does (OB-022): No
     * leaves All in force.
     *
     * MUTATION: drop the `homeMayBeBroken` call from `AutonomyEditorPanel.setWhichTrains`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAModeThatShutsOutTheHomeWarns() throws Exception
    {
        TileKey square = aStation();

        String train = model.getLocList().get(0);

        Components.onTheEventThread(() ->
        {
            session.trains().setHome(square, train);
            session.stations().setWhichTrains(square, WhichTrains.ALL, Arrays.asList(train));

            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        String warned = I18n.f("autolayout.ui.confirmExcludingHome", train, session.stations().describeTile(square));

        List<String> asked = StationDoors.press(window, "station.whichBlack",
            message -> Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1])));

        assertEquals(asked, Arrays.asList(warned), "Blacklist over a kept list naming the home did not warn");

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "No put the list in force");

        assertTrue(StationDoors.on(window, "station.whichAll"), "after No the radio is not back on All");
    }

    /**
     * What is being typed applies when the window loses the keyboard, so the editor's Save has it; and the editor's Cancel
     * throws it away with the rest: nothing is committed over what Cancel put back.
     *
     * MUTATION: have `StationWindows.closeAll` call `closeWindow`, which commits, and the typed value survives Cancel and this
     * fails.  Drop the window focus listener, and the first half fails.
     */
    @Test(timeOut = 120000)
    public void testWhatIsTypedAppliesOnLeavingTheWindowAndCancelThrowsItAway() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        Components.onTheEventThread(() ->
        {
            field.setText("61");

            for (java.awt.event.WindowFocusListener each : window.getWindowFocusListeners())
            {
                each.windowLostFocus(new java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_LOST_FOCUS));
            }

            return null;
        });

        assertEquals(numberOf(session.stations().getPointProperty(square, "maxTrainLength")), 61.0, "losing the keyboard did not apply it");

        Components.onTheEventThread(() -> { field.setText("62"); return null; });

        AbstractButton cancel = Components.withText(editor, I18n.t("ui.cancel"));

        assertNotNull(cancel, "precondition: the editor has no Cancel");

        StationDoors.pressAndAnswer(cancel, message -> Answering.pressAt(0));

        editor = null;

        Components.settle();

        assertTrue(session.edits().snapshotSetup().similar(asOpened), "something typed was committed over what Cancel put back");

        assertNull(StationDoors.showing(StationSettingsWindow.class), "the window outlived the editor it hung off");
    }

    /**
     * The window's questions hang off the window that asked (OB-324), not the editor behind it.
     *
     * MUTATION: have `pressedFrom` skip setting `askingWindow`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAQuestionHangsOffTheWindow() throws Exception
    {
        TileKey square = aStation();

        Components.onTheEventThread(() -> { session.stations().setPointProperty(square, "home", null); return null; });

        StationSettingsWindow window = StationDoors.open(panel, square);

        Answering.Question[] question = new Answering.Question[1];

        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            Components.press(StationDoors.part(window, "station.whichWhite", AbstractButton.class));

            assertTrue(answering.awaitAsked(1, 15000), "Whitelist asked nothing");

            question[0] = answering.questions().get(0);
        }

        assertSame(question[0].owner, window, "the question hangs off another window");
    }

    // ----------------------------------------------------------------------------------------------------------- presets

    /**
     * Each preset leaves the setup a user setting its settings by hand leaves, from a station and from a closed square.
     *
     * MUTATION: have Parking leave Full Autonomy as it was, or have `applyPreset` skip `setUsage`, and this fails.
     */
    @Test(timeOut = 240000)
    public void testAPresetGivesWhatSettingItByHandGives() throws Exception
    {
        TileKey square = aStation();

        for (boolean closed : new boolean[] {false, true})
        {
            for (StationPreset preset : StationPreset.values())
            {
                startFrom(square, closed);

                StationSettingsWindow window = StationDoors.open(panel, square);

                StationDoors.press(window, "station.preset." + preset.name());
                StationDoors.current(window);

                org.json.JSONObject byButton = Components.onTheEventThread(() -> session.edits().snapshotSetup());

                startFrom(square, closed);

                StationDoors.open(panel, square);

                setByHand(window, preset);
                StationDoors.current(window);

                org.json.JSONObject byHand = Components.onTheEventThread(() -> session.edits().snapshotSetup());

                assertTrue(byButton.similar(byHand), preset + (closed ? " from a closed square" : "")
                    + " differs from setting it by hand");

                assertEquals(window.litPresetForTest(), preset, preset + " does not light after it is set by hand");
            }
        }
    }

    /**
     * A preset changes its four settings and nothing else.
     *
     * MUTATION: have `applyPreset` clear the arrival sides, or reset the priority, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAPresetLeavesEveryOtherSettingAlone() throws Exception
    {
        TileKey square = aStation();

        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(square, "maxTrainLength", 30);
            session.stations().setPointProperty(square, "priority", 5);
            session.stations().setPointProperty(square, "speedMultiplier", 1.5);

            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        Map<String, String> others = otherSettings(square);

        for (StationPreset preset : StationPreset.values())
        {
            StationDoors.press(window, "station.preset." + preset.name());

            Map<String, String> now = otherSettings(square);

            // A square no station has no ways in to bar and no guards: they are kept, unread, for a station again
            for (String stationOnly : preset == StationPreset.OFF ? new String[] {"barred", "exit", "entry"} : new String[0])
            {
                now.put(stationOnly, others.get(stationOnly));
            }

            assertEquals(now, others, preset + " changed another setting");
        }
    }

    /**
     * The editor's Cancel undoes a preset, as it undoes every other edit.
     *
     * MUTATION: have a preset write around the session so the opening snapshot does not see it, and this fails.
     */
    @Test(timeOut = 120000)
    public void testCancelUndoesAPreset() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.press(window, "station.preset.TERMINUS");
        StationDoors.current(window);

        assertFalse(session.edits().snapshotSetup().similar(asOpened), "precondition: the preset changed nothing");

        AbstractButton cancel = Components.withText(editor, I18n.t("ui.cancel"));

        assertNotNull(cancel, "precondition: the editor has no Cancel");

        StationDoors.pressAndAnswer(cancel, message -> Answering.pressAt(0));

        editor = null;

        Components.settle();

        assertTrue(session.edits().snapshotSetup().similar(asOpened), "Cancel did not put the setup back");
    }

    /**
     * A button lights whenever the four match its row, however they got there; none lights when nothing matches.
     *
     * MUTATION: have `fill` light the last button pressed rather than asking `StationPreset.matching`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAButtonLightsHoweverTheSettingsGotThere() throws Exception
    {
        TileKey square = aStation();

        Components.onTheEventThread(() ->
        {
            session.stations().setAutoDestination(square, true);
            session.stations().setStopsAndRunsThrough(square, true, true);

            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        // A setup written by an older build, or by any other door
        for (StationPreset preset : StationPreset.values())
        {
            setByHand(window, preset);
            StationDoors.current(window);

            assertEquals(window.litPresetForTest(), preset, "the settings of " + preset + " do not light it");
        }

        // No row has stop only with May
        StationDoors.press(window, "station.preset.PARKING");
        StationDoors.press(window, "station.turnMay");
        StationDoors.current(window);

        assertNull(window.litPresetForTest(), "a button lit though nothing matches");

        StationDoors.press(window, "station.preset.STATION");
        StationDoors.press(window, "station.stops");
        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        assertNull(window.litPresetForTest(), "a button lit with both boxes off, out of service");
    }

    /**
     * Off makes the square an s88 that is no station: trains run over it and none stops (Adam, MT-917: "we need an
     * "off" preset that is the equivalent to an s88 that is not a station"); it lights for a station unticked by hand.
     *
     * MUTATION: have `applyPreset` leave Trains can stop here ticked for Off, and this fails.
     */
    @Test(timeOut = 120000)
    public void testOffMakesTheSquareNoStation() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.press(window, "station.preset.OFF");
        StationDoors.current(window);

        assertFalse(Components.onTheEventThread(() -> session.getStore().isStation(square)),
            "Off left the square a station");
        assertFalse(Components.onTheEventThread(() -> session.stations().isStopOnly(square)),
            "Off stopped trains running over the square");
        assertEquals(window.litPresetForTest(), StationPreset.OFF, "Off does not light once pressed");

        StationDoors.press(window, "station.preset.STATION");
        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        assertEquals(window.litPresetForTest(), StationPreset.OFF, "a station unticked by hand does not light Off");
    }

    /**
     * Terminus and Parking make a station trains must stop at, Station, Reversing and Off one they run through (Adam,
     * MT-1017: "the "may pass through" should be default for a station"), and each lights once pressed; an old station,
     * which trains run through, is left as it is by being looked at, and lights Station.  Saved and read back, a
     * station trains must stop at stays one.
     *
     * MUTATION: have PARKING leave "Trains can pass through" ticked, or put back `matching`'s early return for a station
     * trains cannot pass through, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheStopPresetsMakeAStationTrainsMustStopAt() throws Exception
    {
        TileKey square = aStation();

        assertFalse(Components.onTheEventThread(() -> session.stations().isStopOnly(square)), "precondition: a stop-only station");

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.current(window);

        assertFalse(Components.onTheEventThread(() -> session.stations().isStopOnly(square)), "looking at an old station changed it");
        assertEquals(window.litPresetForTest(), StationPreset.STATION, "an old station does not light Station");

        for (StationPreset preset : StationPreset.values())
        {
            StationDoors.press(window, "station.preset." + preset.name());
            StationDoors.current(window);

            boolean stopOnly = preset == StationPreset.TERMINUS || preset == StationPreset.PARKING;

            assertEquals((boolean) Components.onTheEventThread(() -> session.stations().isStopOnly(square)), stopOnly,
                preset + " left the wrong answer to whether trains must stop");
            assertEquals(StationDoors.on(window, "station.runsThrough"), !stopOnly,
                preset + " left Trains can pass through " + (stopOnly ? "ticked" : "unticked"));
            assertEquals(window.litPresetForTest(), preset, preset + " does not light once pressed");
        }

        // Saved and read back, a station trains must stop at stays one
        try
        {
            StationDoors.press(window, "station.preset.PARKING");
            StationDoors.current(window);
            StationDoors.close(window);

            AutonomySession saved = frozen.saveAndReadBack(editor);

            assertTrue(saved.stations().isStopOnly(square), "Save did not keep the Parking preset's Trains can pass through");

            reopenOn(saved);

            StationSettingsWindow again = StationDoors.open(panel, square);

            assertEquals(again.litPresetForTest(), StationPreset.PARKING, "Parking does not light when opened again");

            StationDoors.close(again);
        }
        finally
        {
            frozen.putBack();

            Components.onTheEventThread(() -> session.saveQuietly());
        }
    }

    /**
     * Parking is a Terminus that full autonomy never chooses (FR-235): pressing it ticks Every train must turn around and
     * unticks May choose this station, and the window reads it back as Parking, not Terminus.
     *
     * MUTATION: put PARKING's `must` back to false in `StationPreset`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testParkingIsATerminusFullAutonomyNeverChooses() throws Exception
    {
        TileKey square = aStation();
        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.press(window, "station.preset.PARKING");
        StationDoors.current(window);

        assertTrue(Components.onTheEventThread(() -> session.stations().isMustTurnAround(square)),
            "Parking did not make every train turn around");
        assertFalse(Components.onTheEventThread(() -> session.stations().isAutoDestination(square)),
            "Parking left full autonomy able to choose the station");
        assertTrue(StationDoors.on(window, "station.turnMust"), "Parking did not tick Must in the window");
        assertEquals(window.litPresetForTest(), StationPreset.PARKING, "Parking does not light once pressed");

        StationDoors.press(window, "station.preset.TERMINUS");
        StationDoors.current(window);

        assertEquals(window.litPresetForTest(), StationPreset.TERMINUS, "Terminus does not light once pressed");
    }

    /**
     * A station trains must stop at wears a white dot in its icon wherever it is drawn: the track diagram, the editor and
     * Station Settings' picture (MT-1017, Adam: "white dot if they have to stop, no dot if they behave as today").  It
     * comes with unticking Trains can pass through or pressing Parking, goes with ticking it again or pressing Station,
     * and the editor's Cancel takes it off the track diagram.
     *
     * MUTATION: build the editor's badge (`badgeFor`) without `isStopOnly`, or leave `stopOnly` out of `Badge.equals`,
     * and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheDotShowsWhereverTheStationIsDrawn() throws Exception
    {
        // No train standing on it, whose mark covers the icon; on a straight, where the icon is in the middle
        TileKey square = Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                org.traincontrol.automationui.TilePorts.Route road = session.directions().stationRoad(each);

                if (PAGE.equals(each.getPage()) && session.getStore().isStation(each) && !session.stations().isTurnAround(each)
                    && session.getStore().getPointName(each) != null && session.stations().isAutoDestination(each)
                    && !session.trains().placementsAutonomyWillWrite().containsKey(each)
                    && !session.trains().homesToPlace().containsKey(each) && road != null && road.getA().opposite() == road.getB())
                {
                    return each;
                }
            }

            throw new AssertionError("precondition: no plain station on a straight without a train on " + PAGE);
        });

        assertFalse(Components.onTheEventThread(() -> session.stations().isStopOnly(square)), "precondition: a stop-only station");

        org.traincontrol.gui.layout.LayoutLabel onTheDiagram = Components.onTheEventThread(() ->
        {
            org.traincontrol.gui.layout.LayoutLabel label = new org.traincontrol.gui.layout.LayoutLabel(
                session.getGraph().getTiles().get(square), new javax.swing.JPanel(), 30, ui, false);

            label.setSquare(square);
            label.setSize(30, 30);

            ui.getDiagramTileRegistry().register(square, label);
            ui.showStaticAutonomyLayer(true);

            return label;
        });

        try
        {
            StationSettingsWindow window = StationDoors.open(panel, square);

            StationDoors.current(window);

            dotsAre(false, "an old station", window, onTheDiagram, square);

            StationDoors.press(window, "station.runsThrough");
            StationDoors.current(window);

            dotsAre(true, "Trains can pass through unticked", window, onTheDiagram, square);

            StationDoors.press(window, "station.runsThrough");
            StationDoors.current(window);

            dotsAre(false, "Trains can pass through ticked again", window, onTheDiagram, square);

            StationDoors.press(window, "station.preset.PARKING");
            StationDoors.current(window);

            dotsAre(true, "the Parking preset", window, onTheDiagram, square);

            StationDoors.press(window, "station.preset.STATION");
            StationDoors.current(window);

            dotsAre(false, "the Station preset", window, onTheDiagram, square);

            StationDoors.press(window, "station.preset.PARKING");
            StationDoors.current(window);

            AbstractButton cancel = Components.withText(editor, I18n.t("ui.cancel"));

            assertNotNull(cancel, "precondition: the editor has no Cancel");

            StationDoors.pressAndAnswer(cancel, message -> Answering.pressAt(0));

            editor = null;

            Components.settle();

            assertFalse(PURE_WHITE.test(atTheIcon(onTheDiagram)), "the track diagram keeps the dot after Cancel");
        }
        finally
        {
            Components.onTheEventThread(() -> { ui.getDiagramTileRegistry().reset(); return null; });
        }
    }

    private static final java.util.function.IntPredicate PURE_WHITE =
        rgb -> ((rgb >> 16) & 0xFF) >= 245 && ((rgb >> 8) & 0xFF) >= 245 && (rgb & 0xFF) >= 245;

    /** The stations' blue, as the classic filled icon has it. */
    private static final java.util.function.IntPredicate STATION_BLUE =
        rgb -> (rgb & 0xFF) > 150 && ((rgb >> 16) & 0xFF) < 90 && ((rgb >> 8) & 0xFF) < 90;

    /** The middle of the station's icon in each of the three places: white where the dot is, the icon's blue elsewhere. */
    private void dotsAre(boolean dot, String what, StationSettingsWindow window,
        org.traincontrol.gui.layout.LayoutLabel onTheDiagram, TileKey square) throws Exception
    {
        // Asked each time: an edit builds the editor's grid again
        org.traincontrol.gui.layout.LayoutLabel inTheEditor = squareOn(square);

        org.traincontrol.gui.layout.LayoutLabel inThePicture = (org.traincontrol.gui.layout.LayoutLabel) Reflect.get(
            Class.forName("org.traincontrol.gui.autonomyeditor.StationPicture"),
            Reflect.get(StationSettingsWindow.class, window, "picture"), "square");

        assertNotNull(inThePicture, "precondition: the picture draws no station square");

        String[] places = {"the track diagram", "the editor", "Station Settings' picture"};
        org.traincontrol.gui.layout.LayoutLabel[] labels = {onTheDiagram, inTheEditor, inThePicture};

        for (int i = 0; i < labels.length; i++)
        {
            int rgb = atTheIcon(labels[i]);

            assertTrue((dot ? PURE_WHITE : STATION_BLUE).test(rgb), what + ": the middle of the icon on " + places[i]
                + " is " + new Color(rgb) + ", " + (dot ? "not the white dot" : "not the icon's blue, so a dot is drawn"));
        }
    }

    /** The color a square paints at the middle of its station's icon. */
    private static int atTheIcon(org.traincontrol.gui.layout.LayoutLabel label) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            org.traincontrol.automationui.TileAnnotation annotation = worn(label);

            assertNotNull(annotation, "precondition: the square wears no annotation");

            BufferedImage image = new BufferedImage(label.getWidth(), label.getHeight(), BufferedImage.TYPE_INT_RGB);

            java.awt.Graphics2D g = image.createGraphics();

            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());

            label.paint(g);

            g.dispose();

            int[] centre = annotation.trackCentre(label.getWidth(), label.getHeight());

            return image.getRGB(centre[0], centre[1]);
        });
    }

    private static org.traincontrol.automationui.TileAnnotation worn(org.traincontrol.gui.layout.LayoutLabel label)
    {
        try
        {
            return (org.traincontrol.automationui.TileAnnotation) Reflect.get(org.traincontrol.gui.layout.LayoutLabel.class, label,
                "autonomyAnnotation");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }

    // ------------------------------------------------------------------------------------------------------------ matrix

    /**
     * Hovering Some trains names each condition that decides which trains, by the setting it comes from (Adam, FR-226:
     * "hovering "some trains" should give an explanation of what the conditions are"): Maximum train length and Allowed
     * trains on a station, and Changing direction too on a terminus, which only a train that can reverse may use.
     *
     * MUTATION: give a Some trains cell the plain tooltip again in `StationMatrixPanel.cell`, or have `limited` return a
     * Some trains cell without the length and the list, and this fails.
     */
    @Test(timeOut = 180000)
    public void testHoveringSomeTrainsNamesEachCondition() throws Exception
    {
        TileKey square = aStation();

        String train = upTo30AndOneTrain(square);

        StationSettingsWindow window = StationDoors.open(panel, square);

        for (StationPreset preset : new StationPreset[] {StationPreset.STATION, StationPreset.TERMINUS})
        {
            StationDoors.press(window, "station.preset." + preset.name(), message -> Answering.pressAt(0));
            StationDoors.current(window);

            List<String> hovers = someTrainsHovers(window);

            assertFalse(hovers.isEmpty(), preset + ": no cell says Some trains");

            String all = String.join(" / ", hovers);

            String length = I18n.f("autosetup.ui.stationCellSide", "<b>" + I18n.t("autosetup.ui.stationMaxLength") + "</b>",
                I18n.f("autolayout.rules.limitLength", 30));
            String list = I18n.f("autosetup.ui.stationCellSide", "<b>" + I18n.t("autosetup.ui.stationWhich") + "</b>",
                I18n.f("autolayout.rules.limitWhitelist", train));

            assertTrue(all.contains(I18n.t("autosetup.ui.stationSomeTrains")), preset + ": the hover does not say a train"
                + " must meet each condition: " + all);
            assertTrue(all.contains(length), preset + ": the hover does not name Maximum train length: " + all);
            assertTrue(all.contains(list), preset + ": the hover does not name Allowed trains: " + all);

            assertEquals(all.contains("<b>" + I18n.t("autosetup.ui.stationTurning") + "</b>"),
                preset == StationPreset.TERMINUS, preset + ": the hover " + (preset == StationPreset.TERMINUS
                    ? "does not name" : "names") + " Changing direction: " + all);
        }
    }

    /**
     * The notice under the picture is only for an error (Adam, FR-226: "This replaces the inline text unless there is
     * an error"): a station limited by its length and its list says nothing there, while Must with two sides open
     * still says why.
     *
     * MUTATION: put the line of what a cell cannot say back under the picture, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheNoticeUnderThePictureIsOnlyForAnError() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();

        String train = upTo30AndOneTrain(square);

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.current(window);

        assertFalse(someTrainsHovers(window).isEmpty(), "precondition: no cell says Some trains");
        assertEquals(noticesShown(window), Arrays.asList(), "the notices under the picture say something with no error");

        StationDoors.press(window, "station.turnMust");
        StationDoors.current(window);

        assertTrue(visible(window, "station.matrixProblem"), "precondition: Must with two sides open is no error");
        assertEquals(noticesShown(window).size(), 1, "the error is not the one notice: " + noticesShown(window));
    }

    /** Limits a station to trains up to 30 long and a whitelist of one train, whose name it gives. */
    private static String upTo30AndOneTrain(TileKey square)
    {
        String train = model.getLocList().get(0);

        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(square, "maxTrainLength", 30);
            session.stations().setWhichTrains(square, WhichTrains.WHITELIST, Arrays.asList(train));

            return null;
        });

        return train;
    }

    /** The hover of every cell of the table that says Some trains, for any side. */
    private static List<String> someTrainsHovers(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new java.util.ArrayList<>();

            for (StandingRules.Row row : StandingRules.Row.values())
            {
                for (String tier : new String[] {"auto", "hand"})
                {
                    if (!window.drawnForTest(row, tier).containsValue(StandingRules.Answer.SOME)) continue;

                    out.add(Components.named(window, "station.cell." + row + "." + tier, JComponent.class).getToolTipText());
                }
            }

            return out;
        });
    }

    // ------------------------------------------------------------------------------------------- information for (FR-325)

    /** The lengths `openListing` changed, which `putBackLengths` puts back. */
    private static final Map<org.traincontrol.base.Locomotive, Integer> lengthsWere = new LinkedHashMap<>();

    /**
     * Station Settings on a station up to 30 long that lists the first two trains on the layout, made 45 and 20 long, as
     * a plain station.
     */
    private StationSettingsWindow openListing(TileKey square, List<org.traincontrol.base.Locomotive> two) throws Exception
    {
        for (org.traincontrol.base.Locomotive each : two) lengthsWere.put(each, each.getTrainLength());
        two.get(0).setTrainLength(45);
        two.get(1).setTrainLength(20);
        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(square, "maxTrainLength", 30);
            session.stations().setWhichTrains(square, WhichTrains.WHITELIST, Arrays.asList(two.get(0).getName(), two.get(1).getName()));
            return null;
        });
        StationSettingsWindow window = StationDoors.open(panel, square);
        StationDoors.press(window, "station.preset." + StationPreset.STATION.name(), message -> Answering.pressAt(0));
        StationDoors.current(window);
        return window;
    }

    private static List<org.traincontrol.base.Locomotive> twoPlaced()
    {
        List<String> placed = new java.util.ArrayList<>(new LinkedHashSet<>(session.lengths().trainsWhereTheyStand().values()));
        return Arrays.asList(model.getLocByName(placed.get(0)), model.getLocByName(placed.get(1)));
    }

    private static void putBackLengths()
    {
        for (Map.Entry<org.traincontrol.base.Locomotive, Integer> each : lengthsWere.entrySet())
        {
            each.getKey().setTrainLength(each.getValue());
        }
        lengthsWere.clear();
    }

    /** The window showing with this title (a bundle key), or null. */
    private static javax.swing.JDialog dialogTitled(String key)
    {
        return Components.onTheEventThread(() ->
        {
            for (java.awt.Window each : java.awt.Window.getWindows())
            {
                if (each.isShowing() && each instanceof javax.swing.JDialog
                    && I18n.t(key).equals(((javax.swing.JDialog) each).getTitle()))
                {
                    return (javax.swing.JDialog) each;
                }
            }
            return null;
        });
    }

    /** Presses a button of a window that opens another with this title, which comes back once showing. */
    private static javax.swing.JDialog pressFor(java.awt.Window window, String button, String titleKey)
    {
        javax.swing.SwingUtilities.invokeLater(() -> Components.named(window, button, AbstractButton.class).doClick());
        assertTrue(Components.waitFor(() -> dialogTitled(titleKey) != null, 10000), button + " opened no " + titleKey);
        return dialogTitled(titleKey);
    }

    /** Presses the pencil, sets the ticks to these trains alone, presses OK and waits for the table; where it opened. */
    private static java.awt.Rectangle pick(StationSettingsWindow window, String... trains)
    {
        javax.swing.JDialog dialog = pressFor(window, "station.trainsForPick", "autosetup.ui.trainsForTitle");
        java.awt.Rectangle shown = Components.onTheEventThread(() ->
        {
            java.awt.Rectangle at = dialog.getBounds();
            // Information For blocks only its own windows: it writes no setup
            assertEquals(dialog.getModalityType(), java.awt.Dialog.ModalityType.DOCUMENT_MODAL, "Information For's"
                + " modality");
            assertSame(tabFrom(dialog), Components.named(dialog, "trainsFor.another", AbstractButton.class),
                "Tab from the list skips Another Locomotive...");
            Components.named(dialog, "trainsFor.none", AbstractButton.class).doClick();
            for (String train : trains) Components.named(dialog, "trainsFor.train." + train, AbstractButton.class).doClick();
            Components.named(dialog, "trainsFor.ok", AbstractButton.class).doClick();
            return at;
        });
        String expected = trains.length == 1 ? trains[0] : I18n.f("autosetup.ui.stationInfoTrains", trains.length);
        assertTrue(Components.waitFor(() -> expected.equals(StationDoors.text(window, "station.trainsFor")), 10000),
            "the line does not read " + expected + ": " + StationDoors.text(window, "station.trainsFor"));
        StationDoors.current(window);
        return shown;
    }

    /** The hover of the Information for line; null for none. */
    private static String lineHover(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() -> Components.named(window, "station.trainsFor", JComponent.class)
            .getToolTipText());
    }

    /** What Sent Here, Automatically, says on a side. */
    private static StandingRules.Answer sentHere(StationSettingsWindow window, String side)
    {
        return Components.onTheEventThread(() -> window.drawnForTest(StandingRules.Row.SENT_HERE, "auto").get(side));
    }

    /** The side Sent Here, Automatically, says this on, or null. */
    private static String sideSaying(StationSettingsWindow window, StandingRules.Answer answer)
    {
        Map<String, StandingRules.Answer> drawn = Components.onTheEventThread(() ->
            window.drawnForTest(StandingRules.Row.SENT_HERE, "auto"));
        for (Map.Entry<String, StandingRules.Answer> each : drawn.entrySet())
        {
            if (each.getValue() == answer) return each.getKey();
        }
        return null;
    }

    /**
     * Information for (FR-325): the pencil opens a window left of the table, level with the line, and the trains ticked
     * there settle Some trains: the short listed one alone says Yes; with the 45-long one too, Some trains, naming it and
     * how many may.  The line names one train, or says how many, and never asks for width (D337: "Be sure to manage the
     * width").
     *
     * MUTATION: have `askTheRailway` ask for no train, place the window at the line's right in `besideTheTable`, or make
     * the line's choice a plain `JLabel`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testInformationForAnswersForTheTrainsPicked() throws Exception
    {
        List<org.traincontrol.base.Locomotive> two = twoPlaced();

        try
        {
            StationSettingsWindow window = openListing(aStation(), two);
            String side = sideSaying(window, StandingRules.Answer.SOME);

            assertNotNull(side, "Sent here says Some trains on no side for any train");
            assertEquals(StationDoors.text(window, "station.trainsFor"), I18n.t("autosetup.ui.stationInfoGeneral"),
                "the line at first");
            assertNull(lineHover(window), "General has a hover");

            int wide = Components.onTheEventThread(() -> window.getWidth());
            java.awt.Rectangle shown = pick(window, two.get(1).getName());
            java.awt.Rectangle[] parts = Components.onTheEventThread(() ->
            {
                JComponent table = Components.named(window, "station.matrix", JComponent.class);
                JComponent line = (JComponent) Components.named(window, "station.trainsFor", JComponent.class).getParent();
                return new java.awt.Rectangle[] {new java.awt.Rectangle(table.getLocationOnScreen(), table.getSize()),
                    new java.awt.Rectangle(line.getLocationOnScreen(), line.getSize()),
                    window.getGraphicsConfiguration().getBounds()};
            });

            assertTrue(shown.x + shown.width <= parts[0].x || shown.x == parts[2].x, "Information For covers the table: "
                + shown + " over " + parts[0]);
            assertEquals(shown.y, parts[1].y, "Information For is not level with the line");
            assertEquals(sentHere(window, side), StandingRules.Answer.YES, "the short listed train alone");
            assertEquals(lineHover(window), two.get(1).getName(), "the hover names the one train");

            pick(window, two.get(0).getName(), two.get(1).getName());

            assertEquals(sentHere(window, side), StandingRules.Answer.SOME, "one of the two too long");

            String a = two.get(0).getName();
            String b = two.get(1).getName();

            assertTrue(Arrays.asList(I18n.andJoined(Arrays.asList(a, b)), I18n.andJoined(Arrays.asList(b, a)))
                .contains(lineHover(window)), "the hover names both, joined with 'and': " + lineHover(window));

            String line = StationDoors.text(window, "station.trainsFor");
            String hovered = lineHover(window);

            javax.swing.JDialog dialog = pressFor(window, "station.trainsForPick", "autosetup.ui.trainsForTitle");

            Components.onTheEventThread(() ->
            {
                Components.named(dialog, "trainsFor.none", AbstractButton.class).doClick();
                Components.named(dialog, "trainsFor.cancel", AbstractButton.class).doClick();
                return null;
            });

            assertTrue(Components.waitFor(() -> dialogTitled("autosetup.ui.trainsForTitle") == null, 10000),
                "Cancel left the picker open");
            StationDoors.current(window);

            assertEquals(StationDoors.text(window, "station.trainsFor"), line, "Cancel changed the line");
            assertEquals(lineHover(window), hovered, "Cancel changed the hover");
            assertEquals(sentHere(window, side), StandingRules.Answer.SOME, "Cancel changed the table");

            String hover = String.join(" / ", someTrainsHovers(window));

            assertTrue(hover.contains(I18n.f("autolayout.rules.trainTooLong", two.get(0).getName(), 45, 30))
                && hover.contains(I18n.t("autolayout.rules.othersMayOne")), "the hover: " + hover);
            assertTrue(Components.onTheEventThread(() -> Components.named(window, "station.trainsFor", JComponent.class)
                .getPreferredSize().width) <= 1, "the line asks for the width of its words");
            assertEquals((int) Components.onTheEventThread(() -> window.getWidth()), wide, "the window's width");
        }
        finally
        {
            putBackLengths();
        }
    }

    /**
     * The Information for line's pencil and X are padded and spaced as the Exit guard row's (MT-1164), and the last one
     * showing ends at the table's right edge: the pencil with General, the X with a train, the pencil 10 px before it
     * (OB-623).
     *
     * MUTATION: give the line's pencil and X their own margins again in the `StationMatrixPanel` constructor, keep the
     * X's room in `tools` while the X is hidden, or leave `backGap` hidden in `choose`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheInformationLinesPencilAndXMatchTheGuardRows() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        try
        {
            Object matrix = support.Reflect.get(StationSettingsWindow.class, window, "matrix");
            java.lang.reflect.Method choose = matrix.getClass().getDeclaredMethod("choose", List.class);
            choose.setAccessible(true);
            JComponent pick = StationDoors.part(window, "station.trainsForPick", JComponent.class);
            JComponent back = StationDoors.part(window, "station.trainsForBack", JComponent.class);
            JComponent table = StationDoors.part(window, "station.matrix", JComponent.class);
            // In the window: the pencil's right edge, the X's right edge, the table's right edge, the X's left edge
            java.util.concurrent.Callable<int[]> edges = () -> new int[] {
                javax.swing.SwingUtilities.convertPoint(pick, pick.getWidth(), 0, window).x,
                javax.swing.SwingUtilities.convertPoint(back, back.getWidth(), 0, window).x,
                javax.swing.SwingUtilities.convertPoint(table, table.getWidth(), 0, window).x,
                javax.swing.SwingUtilities.convertPoint(back, 0, 0, window).x};
            int[] general = Components.onTheEventThread(edges);

            assertEquals(general[0], general[2], "with General the pencil does not end at the table's right edge");

            // A train chosen, so the X shows
            List<String> measured = Components.onTheEventThread(() ->
            {
                choose.invoke(matrix, java.util.Collections.singletonList("A"));
                window.validate();
                List<String> out = new java.util.ArrayList<>();
                for (String[] pair : new String[][] {{"station.trainsForPick", "station.trainsForBack"},
                    {"station.exitGuardChange", "station.exitGuardReset"}})
                {
                    JComponent pencil = Components.named(window, pair[0], JComponent.class);
                    JComponent x = Components.named(window, pair[1], JComponent.class);
                    int gap = javax.swing.SwingUtilities.convertPoint(x, 0, 0, pencil).x - pencil.getWidth();
                    out.add(pencil.getInsets() + " " + x.getInsets() + " gap " + gap);
                }
                return out;
            });

            int[] chosen = Components.onTheEventThread(edges);

            assertEquals(chosen[1], chosen[2], "with a train the X does not end at the table's right edge");
            assertEquals(chosen[3] - chosen[0], 10, "with a train the pencil is not 10 px before the X");
            assertEquals(measured.get(0), measured.get(1), "the Information for line against the Exit guard row");
        }
        finally
        {
            StationDoors.close(window);
        }
    }

    /**
     * The station's picture always shows what any train may do (D339), the X puts the table back to General, and so
     * does closing the window (D338).
     *
     * MUTATION: give the picture the table's answers in `askTheRailway`, have the X keep the trains, or keep the choice
     * in a static field of `StationMatrixPanel`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testThePictureAndAReopenedWindowShowGeneral() throws Exception
    {
        List<org.traincontrol.base.Locomotive> two = twoPlaced();
        TileKey square = aStation();

        try
        {
            StationSettingsWindow window = openListing(square, two);
            String side = sideSaying(window, StandingRules.Answer.SOME);
            Set<String> ways = Components.onTheEventThread(() -> window.pictureWaysInForTest());

            assertTrue(ways.contains(side), "the picture has no way in to stop where Sent here says Some trains");

            pick(window, two.get(0).getName());

            assertEquals(Components.onTheEventThread(() ->
                window.drawnForTest(StandingRules.Row.SENT_HERE, "hand").get(side)), StandingRules.Answer.NO,
                "the 45-long train sent here by hand");
            assertEquals(Components.onTheEventThread(() -> window.pictureWaysInForTest()), ways,
                "the picture follows the train chosen");
            assertTrue(Components.onTheEventThread(() -> Components.named(window, "station.trainsForBack",
                JComponent.class).isVisible()), "no X with a train chosen");

            StationDoors.press(window, "station.trainsForBack");
            StationDoors.current(window);

            assertEquals(StationDoors.text(window, "station.trainsFor"), I18n.t("autosetup.ui.stationInfoGeneral"),
                "the line after the X");
            assertNull(lineHover(window), "the hover after the X");
            assertEquals(sentHere(window, side), StandingRules.Answer.SOME, "the table after the X");
            assertFalse(Components.onTheEventThread(() -> Components.named(window, "station.trainsForBack",
                JComponent.class).isVisible()), "the X shows with General");

            pick(window, two.get(0).getName());
            StationDoors.close(window);

            StationSettingsWindow again = StationDoors.open(panel, square);

            assertEquals(StationDoors.text(again, "station.trainsFor"), I18n.t("autosetup.ui.stationInfoGeneral"),
                "the line once the window opens again");
            assertEquals(sentHere(again, side), StandingRules.Answer.SOME, "the table once the window opens again");
        }
        finally
        {
            putBackLengths();
        }
    }

    /**
     * With 45 trains on the layout the pencil's window shows a scrolling list, and OK and Cancel stay inside the usable
     * screen (FR-325).
     *
     * MUTATION: size the list pane to the whole list in `LocomotivePicker.fill`, as before the cap, and this fails.
     */
    @Test(timeOut = 120000)
    public void testALongListScrollsAndKeepsOkOnTheScreen() throws Exception
    {
        List<String> roster = model.getLocList();

        assertTrue(roster.size() >= 45, "precondition: this data has " + roster.size() + " locomotives");

        Components.onTheEventThread(() ->
        {
            java.util.Iterator<TileKey> squares = session.getReducer().getPoints().keySet().iterator();

            for (String each : roster.subList(0, 45))
            {
                TileKey square = squares.next();

                while (session.trains().getLocomotiveNameAt(square) != null && squares.hasNext()) square = squares.next();
                session.trains().placeLocomotive(square, each);
            }
            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, aStation());
        javax.swing.JDialog dialog = pressFor(window, "station.trainsForPick", "autosetup.ui.trainsForTitle");
        String said = Components.onTheEventThread(() ->
        {
            java.awt.GraphicsConfiguration screen = dialog.getGraphicsConfiguration();
            int usable = screen.getBounds().y + screen.getBounds().height
                - java.awt.Toolkit.getDefaultToolkit().getScreenInsets(screen).bottom;
            int low = 0;

            for (String button : new String[] {"trainsFor.ok", "trainsFor.cancel"})
            {
                AbstractButton each = Components.named(dialog, button, AbstractButton.class);

                low = Math.max(low, each.getLocationOnScreen().y + each.getHeight());
            }
            javax.swing.JScrollPane scroller = Components.inside(dialog.getContentPane(), javax.swing.JScrollPane.class);
            boolean scrolls = scroller.getVerticalScrollBar().isVisible();

            return (scrolls && low <= usable ? "FITS " : "CUT ") + "scrolls=" + scrolls + " dialog=" + dialog.getBounds()
                + " lowest button bottom=" + low + " usable bottom=" + usable;
        });

        Components.onTheEventThread(() ->
        {
            Components.named(dialog, "trainsFor.cancel", AbstractButton.class).doClick();
            return null;
        });
        assertTrue(said.startsWith("FITS"), said);
    }

    /**
     * Another Locomotive... (FR-325) lists the roster less the layout's trains, Find narrowing it; a pick comes back
     * ticked under Other locomotives, and OK makes the table answer for it.
     *
     * MUTATION: have `LocomotivePicker.several` return nothing on OK, list the layout's trains too (`pickTrains`), or lose
     * the selection when Find changes, or drop either window's `applyWindowIcon`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAnotherLocomotiveAddsATrainOffTheLayout() throws Exception
    {
        List<String> off = new java.util.ArrayList<>(model.getLocList());

        off.removeAll(session.lengths().trainsWhereTheyStand().values());

        String pick = off.get(off.size() - 1);
        String first = off.get(0);

        assertFalse(first.toLowerCase().contains(pick.toLowerCase()), "precondition: Find for the pick also shows " + first);
        StationSettingsWindow window = StationDoors.open(panel, aStation());
        javax.swing.JDialog popup = pressFor(window, "station.trainsForPick", "autosetup.ui.trainsForTitle");
        javax.swing.JDialog another = pressFor(popup, "trainsFor.another", "autosetup.ui.trainsForAnotherTitle");
        assertFalse(Components.onTheEventThread(() -> popup.getIconImages().isEmpty()
            || another.getIconImages().isEmpty()), "a locomotive picker opens with Java's icon, not the application's");

        List<String> offered = Components.onTheEventThread(() ->
        {
            @SuppressWarnings("unchecked")
            JList<String> list = Components.named(another, "trainsFor.anotherList", JList.class);
            List<String> all = new java.util.ArrayList<>();
            for (int i = 0; i < list.getModel().getSize(); i++) all.add(list.getModel().getElementAt(i));
            list.setSelectedValue(first, false);
            Components.named(another, "trainsFor.anotherFind", JTextField.class).setText(pick);
            for (int i = 0; i < list.getModel().getSize(); i++)
            {
                if (list.getModel().getElementAt(i).equals(pick)) list.addSelectionInterval(i, i);
            }
            Components.named(another, "trainsFor.ok", AbstractButton.class).doClick();
            return all;
        });

        assertEquals(offered, off, "Another Locomotive... offers other than the roster less the layout's trains");
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
        {
            AbstractButton box = Components.named(popup, "trainsFor.train." + pick, AbstractButton.class);
            return box != null && box.isSelected();
        }), 10000), "the pick is not ticked in Information For");
        assertTrue(Components.onTheEventThread(() -> Components.named(popup, "trainsFor.train." + first,
            AbstractButton.class).isSelected()), "a train picked before Find changed lost its tick");

        Components.onTheEventThread(() ->
        {
            Components.named(popup, "trainsFor.ok", AbstractButton.class).doClick();
            return null;
        });

        String both = I18n.f("autosetup.ui.stationInfoTrains", 2);

        assertTrue(Components.waitFor(() -> both.equals(StationDoors.text(window, "station.trainsFor")), 10000),
            "the line does not count both picks: " + StationDoors.text(window, "station.trainsFor"));
    }

    /** What the lines under the picture show. */
    private static List<String> noticesShown(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new java.util.ArrayList<>();

            for (java.awt.Component each : Components.named(window, "station.notices", JComponent.class).getComponents())
            {
                if (each.isVisible() && each instanceof javax.swing.JLabel) out.add(((javax.swing.JLabel) each).getText());
            }

            return out;
        });
    }

    /**
     * The matrix follows the settings: untick Full Autonomy and automatic runs no longer choose the square.
     *
     * MUTATION: have `changed` skip the reload, and the matrix stands still and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheMatrixFollowsAChange() throws Exception
    {
        TileKey square = aStation();

        Components.onTheEventThread(() ->
        {
            session.stations().setAutoDestination(square, true);

            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        Map<String, StandingRules.Answer> before = window.drawnForTest(StandingRules.Row.SENT_HERE, "auto");

        StationDoors.press(window, "station.fullAutonomy");
        StationDoors.current(window);

        Map<String, StandingRules.Answer> after = window.drawnForTest(StandingRules.Row.SENT_HERE, "auto");

        assertFalse(after.equals(before), "the matrix said the same after Full Autonomy changed: " + before);

        StationDoors.press(window, "station.runsThrough");
        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        // Closed, nothing comes here or through; a train already here may still be sent away by hand
        for (StandingRules.Row row : new StandingRules.Row[] {StandingRules.Row.SENT_HERE, StandingRules.Row.TURNED_ROUND})
        {
            for (String tier : new String[] {"auto", "hand"})
            {
                assertFalse(window.drawnForTest(row, tier).containsValue(StandingRules.Answer.YES), row + " " + tier
                    + " still says yes with both off");
            }
        }

        for (String tier : new String[] {"auto", "hand"})
        {
            assertFalse(window.drawnForTest(StandingRules.Row.SENT_THROUGH, tier).containsValue(StandingRules.Answer.YES),
                "both off still shows a way through");
        }
    }

    /**
     * A terminus on one side only is built as a single copy with no facing, and a train standing on it is still sent away:
     * the way out is real, so Sent From Here says yes.
     *
     * MUTATION: have `LayoutStandingRules.leaving` skip a copy with no facing, and it says the way out is closed and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testATerminusStillSendsItsTrainsAway() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, support.AskingWindows.stationNamed(session, "BottomMainB"));

        StationDoors.press(window, "station.preset.TERMINUS");
        StationDoors.current(window);

        for (String tier : new String[] {"auto", "hand"})
        {
            assertTrue(window.drawnForTest(StandingRules.Row.SENT_FROM, tier).containsValue(StandingRules.Answer.YES),
                "a terminus says no train can be sent from it, " + tier + ": "
                + window.drawnForTest(StandingRules.Row.SENT_FROM, tier));
        }
    }

    /**
     * Must with two sides open stops autonomy, and the matrix says so instead of a table of answers; barring a side
     * brings it back, and the setup was never refused.
     *
     * MUTATION: have `askTheRailway` ignore `whyTheSetupStopsThisSquare`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testMustWithTwoSidesOpenSaysWhy() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.press(window, "station.turnMust");
        StationDoors.current(window);

        assertTrue(session.stations().isMustTurnAround(square), "Must was refused");

        assertTrue(visible(window, "station.matrixProblem"), "the matrix does not say why");

        assertTrue(StationDoors.text(window, "station.matrixProblem").contains(
            I18n.t("autosetup.ui.stationMatrixMustTwoSides").substring(0, 10)), "the matrix says something else");

        assertEveryCellSaysNo(window);
    }

    /**
     * May arrive from's boxes stand side by side, as close as the Never / May / Must radio row's (D294): the second
     * starts within that row's gap of the first's end, not halfway across the column.
     *
     * MUTATION: give `StationSettingsWindow.arrivals` a `GridLayout(0, 2)` again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testMayArriveFromBoxesStandClose() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStationWithTwoWaysIn());

        StationDoors.current(window);

        javax.swing.JPanel arrivals = StationDoors.part(window, "station.arrivals", javax.swing.JPanel.class);
        AbstractButton never = StationDoors.part(window, "station.turnNever", AbstractButton.class);
        AbstractButton may = StationDoors.part(window, "station.turnMay", AbstractButton.class);

        int[] gaps = Components.onTheEventThread(() ->
        {
            java.awt.Component first = arrivals.getComponent(0), second = arrivals.getComponent(1);

            // Where each box's own text ends, not its cell: a grid stretches a box across its half of the column
            return new int[] {second.getX() - first.getX() - first.getPreferredSize().width,
                may.getX() - never.getX() - never.getPreferredSize().width};
        });

        assertTrue(gaps[0] >= 0 && gaps[0] <= gaps[1], "the second box is " + gaps[0] + " px after the first; the radio"
            + " row's gap is " + gaps[1]);

        StationDoors.close(window);
    }

    /**
     * A preset that brings the matrix's problem, and one that clears it, moves neither the table nor the picture (Adam:
     * "the error below 'on the track diagram' so that the table and diagram don't move when changing presets"): the
     * problem stands under the picture.
     *
     * MUTATION: put `problem` back in the lines under the table in `StationMatrixPanel`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAPresetsProblemMovesNeitherTheTableNorThePicture() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStationWithTwoWaysIn());

        StationDoors.press(window, "station.preset.STATION", message -> support.Answering.pressAt(0));
        StationDoors.current(window);

        assertFalse(visible(window, "station.matrixProblem"), "precondition: the matrix has a problem as a Station");

        String before = whereAre(window, "station.matrix", "station.picture");

        StationDoors.press(window, "station.preset.TERMINUS", message -> support.Answering.pressAt(0));
        StationDoors.current(window);

        assertTrue(visible(window, "station.matrixProblem"), "precondition: a Terminus with two sides open has no problem");

        assertEquals(whereAre(window, "station.matrix", "station.picture"), before, "the problem moved the table or picture");

        assertTrue(Components.onTheEventThread(() ->
        {
            java.awt.Component picture = Components.named(window, "station.picture", JComponent.class);
            java.awt.Component problem = Components.named(window, "station.matrixProblem", JComponent.class);

            return problem.getLocationOnScreen().y >= picture.getLocationOnScreen().y + picture.getHeight();
        }), "the problem is not under the picture");

        StationDoors.press(window, "station.preset.STATION", message -> support.Answering.pressAt(0));
        StationDoors.current(window);

        assertEquals(whereAre(window, "station.matrix", "station.picture"), before, "clearing the problem moved the table"
            + " or picture");

        StationDoors.close(window);
    }

    /** Where each named part stands on the screen. */
    private static String whereAre(java.awt.Component window, String... names)
    {
        return Components.onTheEventThread(() ->
        {
            StringBuilder out = new StringBuilder();

            for (String name : names)
            {
                out.append(name).append(Components.named(window, name, JComponent.class).getLocationOnScreen()).append(' ');
            }

            return out.toString();
        });
    }

    // -------------------------------------------------------------------------------------------------- following squares

    /**
     * Right-clicking another sensor moves the window there, with no second window; a square that is not a sensor leaves it.
     *
     * MUTATION: have `rightClicked` skip the `offersStationSettings` check, and this fails on plain track.
     */
    @Test(timeOut = 120000)
    public void testARightClickSwitchesTheWindow() throws Exception
    {
        TileKey first = aStation();
        TileKey second = aSecondStation(first);

        StationSettingsWindow window = StationDoors.open(panel, first);

        Components.onTheEventThread(() -> { panel.stationWindowsFollow(second); return null; });

        assertEquals(window.squareForTest(), second, "the right-click did not move the window");

        assertSame(Components.onTheEventThread(() -> panel.stationSettingsWindow()), window, "a second window opened");

        Components.onTheEventThread(() -> { panel.stationWindowsFollow(new TileKey(PAGE, 9999, 9999)); return null; });

        assertEquals(window.squareForTest(), second, "a square with no settings moved the window");
    }

    /**
     * The editor outlines the square and its guard signals while the window is open, and not after.
     *
     * MUTATION: have `closed` skip `outline()`, and the mark stays and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheEditorOutlinesTheSquare() throws Exception
    {
        TileKey square = aStation();

        assertFalse(Components.onTheEventThread(() -> panel.isOutlined(square)), "precondition: outlined with no window");

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertTrue(Components.onTheEventThread(() -> panel.isOutlined(square)), "the open window outlines nothing");

        StationDoors.close(window);

        assertFalse(Components.onTheEventThread(() -> panel.isOutlined(square)), "the closed window left its outline");
    }

    /**
     * Double-clicking a finding opens Station Settings on its square, where a single click stays as it was.
     *
     * MUTATION: drop the click count check from the findings' listener, and a single click opens it.  Read the list's
     * selection in `openStationSettingsForTheFinding`, which going to the finding has already cleared, and neither door
     * opens anything, and this fails.
     */
    @Test(timeOut = 120000)
    public void testDoubleClickingAFindingOpensItsSquare() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();

        int row = aFindingAbout(square);

        clickTheFinding(row, 1);

        assertNull(Components.onTheEventThread(() -> panel.stationSettingsWindow()), "a single click opened the window");

        clickTheFinding(row, 2);

        StationSettingsWindow window = Components.onTheEventThread(() -> panel.stationSettingsWindow());

        assertNotNull(window, "a double click did not open the window");

        assertEquals(window.squareForTest(), square, "the window opened on another square");

        // Control+O with the pointer off the diagram: the same door, after the list has refreshed
        Components.onTheEventThread(() -> { panel.closeStationWindows(); panel.refresh(); return null; });

        StationSettingsWindow again = Components.onTheEventThread(() -> panel.openStationSettingsForTheFinding());

        assertNotNull(again, "the key opened nothing on the finding chosen");

        assertEquals(again.squareForTest(), square, "the key opened another square's window");
    }

    /**
     * A finding chosen and then gone from the list (here, filtered out) leaves Control+O with the pointer off the
     * diagram no finding to open Station Settings on (FR-072).
     *
     * MUTATION: leave out `showFindings`' clearing of `chosenFinding`, and the key opens the gone finding's square.
     */
    @Test(timeOut = 120000)
    public void testAFindingNoLongerListedLeavesControlONothingToOpen() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();

        int row = aFindingAbout(square);

        JList<?> list = Components.onTheEventThread(() -> (JList<?>) panel.getFindingsPanel().getViewport().getView());

        Components.onTheEventThread(() -> { list.setSelectedIndex(row); return null; });

        Components.settle();

        // The Filter box, typed so nothing matches: the list is rebuilt without the finding
        Components.onTheEventThread(() -> { panel.setFindingFilter("qx no finding says this"); return null; });

        Components.settle();

        assertFalse(rowOf(square) >= 0,
            "precondition: the finding about " + square + " is still listed");

        StationSettingsWindow opened = Components.onTheEventThread(() ->
        {
            StationSettingsWindow w = panel.openStationSettingsForTheFinding();

            if (w != null) w.dispose();

            return w;
        });

        Components.onTheEventThread(() -> { panel.setFindingFilter(""); return null; });

        assertNull(opened, "Control+O opened Station Settings for a finding that is no longer listed");
    }

    // -------------------------------------------------------------------------------------------------------------- look

    /**
     * The form reads Changing direction first, over both sections, which are named "Trains can stop here" and "Trains can
     * pass through"; the table says "Turned around here"; the Home locomotive row has its (i), saying what a home is for.
     *
     * MUTATION: put the Changing direction row back under "Trains can pass through", or the old section names or "Turned
     * round here" in the bundle, or drop the home row's mark, and this fails.
     */
    @Test(timeOut = 120000)
    public void testChangingDirectionHeadsBothSectionsAndTheWordsAreNew() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        StationDoors.current(window);

        javax.swing.JCheckBox stops = StationDoors.part(window, "station.stops", javax.swing.JCheckBox.class);
        javax.swing.JCheckBox through = StationDoors.part(window, "station.runsThrough", javax.swing.JCheckBox.class);

        assertEquals(stops.getText(), "Trains can stop here");
        assertEquals(through.getText(), "Trains can pass through");

        javax.swing.JPanel form = StationDoors.part(window, "station.form", javax.swing.JPanel.class);

        int turning = cornerIn(form, labelSaying(window, I18n.t("autosetup.ui.stationTurning"))).y;

        assertTrue(turning < cornerIn(form, stops).y && cornerIn(form, stops).y < cornerIn(form, through).y,
            "Changing direction is not above both sections");

        assertNotNull(labelSaying(window, "Turned around here"), "the table does not say Turned around here");

        assertTrue(Components.onTheEventThread(() -> window.flyoverForTest("home")).contains("Return Home sends it back here"),
            "the Home locomotive row has no (i) saying what a home is for");

        StationDoors.close(window);
    }

    /**
     * The Importance row's (i) says which way the number counts, in both states: at the default (a station whose importance
     * is unset, so the text read is `flyPriorityNoneNow`) and with a number typed (`flyPriorityNow`).
     *
     * Each also says a negative number makes a last choice, not "ranks after 0" (MT-1102).
     *
     * MUTATION: drop the negative sentence or the Routing Logic name from `flyPriorityChange`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testThePriorityMarkSaysAHigherImportanceIsPreferred() throws Exception
    {
        TileKey unset = stationsOn(PAGE).stream().filter(each -> Components.onTheEventThread(() ->
            session.stations().getPointProperty(each, "priority") == null)).findFirst()
            .orElseThrow(() -> new AssertionError("precondition: every station has an importance set"));
        StationSettingsWindow window = StationDoors.open(panel, unset);

        StationDoors.current(window);

        String said = "A higher number makes autonomy prefer this station";
        String negative = "a negative one makes it a last choice";
        String logic = "Routing Logic";
        String atDefault = Components.onTheEventThread(() -> window.flyoverForTest("priority"));

        assertTrue(atDefault.contains("the default") && atDefault.contains(said) && atDefault.contains(negative) && atDefault.contains(logic),
            "the Importance (i) at the default does not say which way the number counts and what a negative one does");

        StationDoors.typeAndEnter(window, "station.priority", "4");

        String typed = Components.onTheEventThread(() -> window.flyoverForTest("priority"));

        assertTrue(typed.contains("4.") && !typed.contains("the default") && typed.contains(said) && typed.contains(negative) && typed.contains(logic),
            "the Importance (i) with a number typed does not say which way the number counts and what a negative one does");

        StationDoors.close(window);
    }

    /**
     * A click on a station opens its Station Settings and changes no arrow, even one an older version's setup left on it
     * (Adam: "have may depart just control the arrows on the station", OB-472); May depart shows that arrow, live.
     *
     * MUTATION: have `EditorClicks.cycle` step an s88 square's arrows as plain track, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAClickOnAStationOpensItsSettingsAndChangesNoArrow() throws Exception
    {
        TileKey square = aStationWhereMayDepart();

        restrictAsAFileWould(square, Direction.TOWARD_A);

        String before = setup();

        support.Mouse.click(squareOn(square));
        Components.drain(8);

        StationSettingsWindow window = StationDoors.showing(StationSettingsWindow.class);

        assertNotNull(window, "a click on a station with an arrow opened no Station Settings");
        assertEquals(Components.onTheEventThread(window::squareForTest), square, "Station Settings opened on another square");
        assertEquals(setup(), before, "a click on a station changed its arrows");
        assertTrue(StationDoors.live(window, "station.depart.0"), "May depart is gray on a station with an old arrow");
        assertEquals(departShows(window), towardA(square), "May depart does not show the station's old arrow");

        StationDoors.close(window);
    }

    /**
     * A double-click on a station opens its Station Settings, once, and changes nothing (OB-472: "double clicks on
     * autonomy stations (in the autonomy editor) don't work").
     *
     * MUTATION: have `EditorClicks.cycle` step an s88 square's arrows in place of opening the window, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testADoubleClickOnAStationOpensItsSettingsOnce() throws Exception
    {
        TileKey square = aStation();

        String before = setup();

        support.Mouse.click(squareOn(square), java.awt.event.MouseEvent.BUTTON1, 2, 0);
        Components.drain(8);

        List<java.awt.Window> open = Components.onTheEventThread(() ->
        {
            List<java.awt.Window> out = new java.util.ArrayList<>();

            for (java.awt.Window each : java.awt.Window.getWindows())
            {
                if (each instanceof StationSettingsWindow && each.isShowing()) out.add(each);
            }

            return out;
        });

        assertEquals(open.size(), 1, "a double-click opened " + open.size() + " Station Settings windows");
        assertEquals(Components.onTheEventThread(((StationSettingsWindow) open.get(0))::squareForTest), square,
            "Station Settings opened on another square");
        assertEquals(setup(), before, "a double-click on a station changed the setup");

        StationDoors.close(open.get(0));
    }

    /**
     * With Test a Path armed, a click on a station is the tool's, and Station Settings stays shut (OB-472).
     *
     * MUTATION: have `tileClicked` hand an armed Test a Path's click to `cycle`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAnArmedToolStillTakesTheClick() throws Exception
    {
        TileKey square = aStation();

        javax.swing.JToggleButton test = (javax.swing.JToggleButton) Reflect.get(AutonomyEditorPanel.class, panel,
            "testButton");

        Components.onTheEventThread(() -> { test.doClick(); return null; });

        try
        {
            assertEquals(panel.getTool(), AutonomyEditorPanel.Tool.TEST, "precondition: pressing Test did not arm it");

            support.Mouse.click(squareOn(square));
            Components.drain(8);

            assertNull(StationDoors.showing(StationSettingsWindow.class), "a click with Test armed opened Station Settings");
            assertEquals(panel.getTool(), AutonomyEditorPanel.Tool.TEST, "the click put Test a Path down");
        }
        finally
        {
            Components.onTheEventThread(() -> panel.putToolsDown());
        }
    }

    /** Gives a station's road a direction, as a setup file from an older version can. */
    private static void restrictAsAFileWould(TileKey square, Direction way)
    {
        Components.onTheEventThread(() ->
        {
            session.getStore().setTileDirection(square, session.directions().getRoutes(square).keySet().iterator().next(), way);
            session.rebuild();

            return null;
        });
    }

    /**
     * While a run holds the setup, a click on a station still opens its Station Settings, read-only, as its other doors
     * do, `Per side...` and Unavailable while's signals grayed (FR-260).
     *
     * MUTATION: have `tileClicked` ask `heldByARun` before every click again, and no window opens; leave `Per side...`
     * live in `fill`, or Unavailable while's signals out of `otherControls`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAClickDuringARunOpensStationSettingsReadOnly() throws Exception
    {
        TileKey square = aStation();

        final Reflect.RunField staging = Reflect.runField("stagingFlowActive");

        try
        {
            Components.onTheEventThread(() -> { staging.set(ui, true); return null; });

            String before = setup();

            support.Mouse.click(squareOn(square));
            Components.drain(8);

            StationSettingsWindow window = StationDoors.showing(StationSettingsWindow.class);

            assertNotNull(window, "a click during a run opened no Station Settings");
            assertTrue(Components.onTheEventThread(window::isReadOnly),
                "Station Settings opened editable during a run");
            for (String part : new String[] {"station.whichPerSide", "station.unavailable"})
            {
                assertFalse(StationDoors.live(window, part), part + " is live during a run");
            }
            assertEquals(setup(), before, "a click during a run changed the setup");

            StationDoors.close(window);
        }
        finally
        {
            Components.onTheEventThread(() -> { staging.set(ui, false); return null; });
        }
    }

    /**
     * May depart sets the station's own square and nothing else, on every station of the page where it is live, for
     * each way it offers (Adam: "have may depart just control the arrows on the station").
     *
     * MUTATION: have the May depart lists set the station's whole run with `setRunDirection` on the track beside, and
     * this fails.
     */
    @Test(timeOut = 120000)
    public void testMayDepartSetsOnlyTheStationsSquare() throws Exception
    {
        int picks = 0;

        for (TileKey square : stationsOn(PAGE))
        {
            List<RouteId> roads = Components.onTheEventThread(() -> new java.util.ArrayList<>(session.directions().getRoutes(square)
                .keySet()));

            StationSettingsWindow window = StationDoors.open(panel, square);

            for (int y = 0; y < roads.size(); y++)
            {
                if (!StationDoors.live(window, "station.depart." + y)) continue;

                javax.swing.JComboBox<?> list = StationDoors.part(window, "station.depart." + y, javax.swing.JComboBox.class);
                RouteId road = roads.get(y);

                for (int at = 0; at < Components.onTheEventThread(list::getItemCount); at++)
                {
                    Map<String, Direction> before = directionsBesides(square);
                    final int pick = at;

                    Object said = Components.onTheEventThread(() -> { list.setSelectedIndex(pick); return list.getSelectedItem(); });
                    StationDoors.current(window);

                    assertEquals(directionsBesides(square), before, "May depart's " + said + " on " + square
                        + " changed another square");
                    assertEquals(directionsOf(square).get(square + "/" + road), meant(square, road, said),
                        "May depart's " + said + " on " + square + " did not set the station");

                    picks++;
                }
            }

            StationDoors.close(window);
        }

        assertTrue(picks > 6, "precondition: May depart was live on few stations of " + PAGE + ": " + picks + " picks");
    }

    /**
     * May depart is grayed at a drawn track end only, on every station of the frozen railway (Adam: "can be set except
     * when a one direction run is forced, such as a terminus"): live too where the railway leads trains out one way
     * alone, and where an old arrow shuts the one way out, so it can be changed.
     *
     * MUTATION: gray May depart wherever the railway sends trains out by one side only, and this fails.
     */
    @Test(timeOut = 300000)
    public void testMayDepartIsLiveEverywhereButATrackEnd() throws Exception
    {
        List<String> wrong = new java.util.ArrayList<>();
        int forced = 0, oneWayOut = 0;

        for (String page : new String[] {PAGE, "2 - Bottom"})
        {
            if (!PAGE.equals(page))
            {
                support.FrozenEditor.dispose(editor);

                editor = frozen.editorOn(page);
                panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
            }

            for (TileKey square : stationsOn(page))
            {
                if (Components.onTheEventThread(() -> session.directions().getRoutes(square).size()) != 1) continue;

                // At a track end, the One Way out: grayed there unless an old arrow shuts it
                Direction only = Components.onTheEventThread(() ->
                {
                    org.traincontrol.automationui.TilePorts.Side end = session.directions().deadEndSide(square);

                    return end == null ? null : end == session.directions().getRoutes(square).values().iterator().next().getA()
                        ? Direction.TOWARD_B : Direction.TOWARD_A;
                });
                Direction now = wayOf(square, onlyRoad(square));
                boolean gray = only != null && (now == Direction.BOTH || now == only);

                StationSettingsWindow window = StationDoors.open(panel, square);

                if (StationDoors.live(window, "station.depart.0") == gray) wrong.add(square + " live " + gray + ", " + now);

                if (gray) forced++;
                else if (Components.onTheEventThread(() -> railwayWaysOut(square).size()) == 1) oneWayOut++;

                StationDoors.close(window);
            }
        }

        assertEquals(wrong, new java.util.ArrayList<>(), "May depart is gray away from a track end, or live at one");
        assertTrue(forced > 3, "precondition: only " + forced + " stations are at a track end");
        assertTrue(oneWayOut > 0, "precondition: no live station has one way out");
    }

    /**
     * May depart's One Way toward TopMainR2Inter's north side leaves a train there no way to another station: the setup
     * check says so, and the notice under the picture says no train can leave.
     *
     * MUTATION: drop `STATION_REACHES_NOTHING` from `AutonomyChecks.checkStations`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAMayDepartPickThatStrandsTrainsIsSaid() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "TopMainR2Inter"));

        assertFalse(Components.onTheEventThread(() -> strands(square)), "precondition: TopMainR2Inter already strands trains");

        StationSettingsWindow window = StationDoors.open(panel, square);

        chooseDepartTowardA(window, square, onlyRoad(square));

        assertTrue(Components.onTheEventThread(() -> strands(square)), "the setup check does not say the pick strands trains");
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> StationDoors.part(window, "station.matrixProblem",
            javax.swing.JLabel.class).isShowing()), 10000), "no notice says no train can leave");

        StationDoors.close(window);
    }

    /** Whether the setup check says no train can leave a station for another; on the event thread. */
    private static boolean strands(TileKey square)
    {
        return session.checks().check().stream().anyMatch(f -> "autosetup.ui.checkStationReachesNothing".equals(f.getMessageKey())
            && square.equals(f.getTile()));
    }

    /**
     * The table follows a May depart pick: it answers from the railway built again, so a side the pick shuts is no
     * longer one trains are sent from.
     *
     * MUTATION: drop the `stationWindows.changed()` after the rebuild in `rebuildRunningLayoutSoon`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheTableFollowsAMayDepartPick() throws Exception
    {
        TileKey square = aStationWhereMayDepart();
        RouteId road = onlyRoad(square);
        String shut = Components.onTheEventThread(() -> String.valueOf(session.directions().getRoutes(square).get(road).getB()));

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.current(window);

        assertEquals(window.drawnForTest(StandingRules.Row.SENT_FROM, "hand").get(shut), StandingRules.Answer.YES,
            "precondition: trains are not sent from here to the " + shut);

        chooseDepartTowardA(window, square, road);

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> window.drawnForTest(StandingRules.Row.SENT_FROM,
            "hand").get(shut) != StandingRules.Answer.YES), 10000), "the table still sends trains out by the side May depart shut");

        StationDoors.close(window);
    }

    /**
     * A can't-leave notice under the picture takes the window's spare room, so the window opens as tall with it as
     * without (Adam, MT-961: "that way, the height of the window doesn't change"): TopMainR2Inter one way toward its
     * north side leaves no train a way out.
     *
     * MUTATION: have the spare room under the picture ignore `noticesOverflow`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testACantLeaveNoticeKeepsTheWindowsHeight() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "TopMainR2Inter"));

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.current(window);

        int height = Components.onTheEventThread(window::getHeight);

        StationDoors.close(window);

        restrictAsAFileWould(square, Direction.TOWARD_A);

        StationSettingsWindow shut = StationDoors.open(panel, square);

        StationDoors.current(shut);

        assertTrue(Components.onTheEventThread(() -> StationDoors.part(shut, "station.matrixProblem", javax.swing.JLabel.class)
            .isShowing()), "precondition: no notice says no train can leave");
        assertEquals(Components.onTheEventThread(shut::getHeight), Integer.valueOf(height), "the notice changed the window's height");

        StationDoors.close(shut);
    }

    /**
     * May depart's pick is the station's own direction: Save writes it, and the window opened again shows it.
     *
     * MUTATION: have the May depart lists set the track beside the station rather than the station, and this fails.
     */
    @Test(timeOut = 120000)
    public void testMayDepartSetsTheStationAndSaveKeepsIt() throws Exception
    {
        TileKey square = aStationWhereMayDepart();
        RouteId road = onlyRoad(square);

        try
        {
            StationSettingsWindow window = StationDoors.open(panel, square);

            chooseDepartTowardA(window, square, road);

            StationDoors.close(window);

            AutonomySession saved = frozen.saveAndReadBack(editor);

            assertEquals(saved.getGraph().getDirection(square, road), Direction.TOWARD_A, "Save did not keep May depart");

            reopenOn(saved);

            StationSettingsWindow again = StationDoors.open(panel, square);

            assertEquals(departShows(again), towardA(square), "May depart opened again does not show what it set");

            StationDoors.close(again);
        }
        finally
        {
            frozen.putBack();

            Components.onTheEventThread(() -> session.saveQuietly());
        }
    }

    /**
     * The editor's Cancel undoes what May depart set, as it undoes every other edit: the pick goes only into the setup
     * Cancel puts back.
     *
     * MUTATION: have `EditorUndoPoint.discardAutonomyWork` skip `restoreSetup`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testCancelUndoesMayDepart() throws Exception
    {
        TileKey square = aStationWhereMayDepart();

        chooseDepartTowardA(StationDoors.open(panel, square), square, onlyRoad(square));

        assertFalse(session.edits().snapshotSetup().similar(asOpened), "precondition: May depart changed nothing");

        StationDoors.pressAndAnswer(Components.withText(editor, I18n.t("ui.cancel")), message -> Answering.pressAt(0));

        editor = null;

        Components.settle();

        assertTrue(session.edits().snapshotSetup().similar(asOpened), "Cancel did not put May depart back");
    }

    /**
     * The editor's undo puts May depart back as it was at the undo point, as it does the page's other settings, and the
     * window open on the station shows it (OB-533).
     *
     * MUTATION: have the May depart lists set the track beside the station rather than the station, or drop
     * `setupPutBack` from `LayoutEditorUndo.show`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testUndoPutsMayDepartBack() throws Exception
    {
        TileKey square = aStationWhereMayDepart();

        StationDoors.close(departChosenThenUndone(square, onlyRoad(square)));
    }

    /** May depart set toward A after the undo point every track diagram edit takes first, then undone; still open. */
    private StationSettingsWindow departChosenThenUndone(TileKey square, RouteId road) throws Exception
    {
        java.lang.reflect.Method snapshot = Reflect.method(LayoutEditor.class, "snapshotLayout");

        Components.onTheEventThread(() -> snapshot.invoke(editor));

        StationSettingsWindow window = StationDoors.open(panel, square);
        Object was = departShows(window);

        chooseDepartTowardA(window, square, road);

        Components.onTheEventThread(() -> { editor.undo(); return null; });
        Components.settle();
        StationDoors.current(window);

        assertEquals(wayOf(square, road), Direction.BOTH, "the undo did not put May depart back");
        assertEquals(departShows(window), was, "the window still shows the undone May depart");

        return window;
    }

    /**
     * And the editor's redo brings the edit back: the page's setup as it was before the undo, not as the undo left it.
     *
     * MUTATION: swap the arguments of redo's `swapCaptions` in LayoutEditorUndo, and this fails.
     */
    @Test(timeOut = 120000)
    public void testRedoBringsMayDepartBack() throws Exception
    {
        TileKey square = aStationWhereMayDepart();
        RouteId road = onlyRoad(square);

        StationSettingsWindow window = departChosenThenUndone(square, road);

        Components.onTheEventThread(() -> { editor.redo(); return null; });
        Components.settle();
        StationDoors.current(window);

        assertEquals(wayOf(square, road), Direction.TOWARD_A, "the redo did not bring the May depart choice back");
        assertEquals(departShows(window), towardA(square), "the window does not show the redone May depart");

        StationDoors.close(window);
    }

    /**
     * Where the track on one side of a station runs out, trains can only leave the other way, so May depart is grayed,
     * shows that way and says why (Adam: "can be set except when a one direction run is forced, such as a terminus").
     * An old arrow shutting that one way leaves it live, so the arrow can be changed.
     *
     * MUTATION: have `AutonomySession.departForced` return null, and this fails.
     */
    @Test(timeOut = 120000)
    public void testMayDepartIsGrayAtATrackEndAndShowsTheOnlyWayOut() throws Exception
    {
        TileKey square = aPlainStationWhere(each -> session.directions().deadEndSide(each) != null
            && leavesBothWays(each),
            "at the end of a line");

        // {the side trains leave by, the side where the track runs out}
        org.traincontrol.automationui.TilePorts.Side[] sides = Components.onTheEventThread(() ->
        {
            org.traincontrol.automationui.TilePorts.Route route = session.directions().getRoutes(square).values().iterator().next();
            org.traincontrol.automationui.TilePorts.Side end = session.directions().deadEndSide(square);

            return new org.traincontrol.automationui.TilePorts.Side[] {route.getA() == end ? route.getB() : route.getA(),
                end};
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertFalse(StationDoors.live(window, "station.depart.0"), "May depart is live where only one way out leads anywhere");
        assertEquals(departShows(window), I18n.f("autosetup.ui.menuRouteToward", String.valueOf(sides[0])),
            "May depart does not show the only way out");
        assertTrue(Components.onTheEventThread(() -> window.flyoverForTest("depart")).contains(
            I18n.f("autosetup.ui.flyDepartForced", I18n.t("autosetup.ui.side" + sides[1]))),
            "the (i) does not say the track runs out on that side");

        StationDoors.close(window);

        restrictAsAFileWould(square, Components.onTheEventThread(() ->
            session.directions().getRoutes(square).values().iterator().next().getA() == sides[1] ? Direction.TOWARD_A : Direction.TOWARD_B));

        StationSettingsWindow shut = StationDoors.open(panel, square);

        assertTrue(StationDoors.live(shut, "station.depart.0"), "May depart is gray with an old arrow shutting the only way out");

        StationDoors.close(shut);
    }

    /**
     * A station saved as Closed by an older version keeps its closed road, which May depart no longer offers (D144): it
     * shows no pick, says no train leaves, and stays live, so a pick opens it.
     *
     * MUTATION: have `fillDepart` gray a road it has no answer for, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAStationClosedByAnOlderVersionShowsNoPick() throws Exception
    {
        TileKey square = aStationWhereMayDepart();
        RouteId road = onlyRoad(square);

        restrictAsAFileWould(square, Direction.NONE);

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertEquals(Components.onTheEventThread(() -> StationDoors.part(window, "station.depart.0",
            javax.swing.JComboBox.class).getSelectedIndex()), Integer.valueOf(-1), "May depart shows a pick for Closed");
        assertTrue(Components.onTheEventThread(() -> window.flyoverForTest("depart")).contains(
            I18n.f("autosetup.ui.flyDepartNow", I18n.t("autosetup.ui.labelNone"))), "the (i) does not say no train leaves");

        chooseDepartTowardA(window, square, road);

        StationDoors.close(window);
    }

    /** The first station of the page with one road that `wanted` accepts, read on the event thread. */
    private static TileKey aPlainStationWhere(java.util.function.Predicate<TileKey> wanted, String what)
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(each.getPage()) && session.getStore().isStation(each)
                    && session.directions().getRoutes(each).size() == 1 && wanted.test(each)) return each;
            }

            throw new AssertionError("precondition: no station on " + PAGE + " " + what);
        });
    }

    /**
     * May depart only says which way trains leave: Both Ways and One Way toward each side, and no "Closed - No Trains"
     * (D144: "A: Drop Closed"), as stopping or closing a station is the boxes' and the Off preset's.
     *
     * MUTATION: put Closed back on the May depart lists, and this fails.
     */
    @Test(timeOut = 120000)
    public void testMayDepartOffersNoClosed() throws Exception
    {
        TileKey square = aStationWhereMayDepart();
        RouteId road = onlyRoad(square);

        StationSettingsWindow window = StationDoors.open(panel, square);

        java.util.List<String> offered = departOffers(window);

        org.traincontrol.automationui.TilePorts.Route route = Components.onTheEventThread(() ->
            session.directions().getRoutes(square).get(road));

        assertEquals(offered, java.util.Arrays.asList(I18n.t("autosetup.ui.menuRouteBoth"),
            I18n.f("autosetup.ui.menuRouteToward", String.valueOf(route.getA())),
            I18n.f("autosetup.ui.menuRouteToward", String.valueOf(route.getB()))), "May depart offers more than its ways");

        StationDoors.close(window);
    }

    /**
     * The Allowed trains (i) says what the list does to a train kept out, for the square it is on (OB-483, Adam: "for
     * non-stations, blocked locomotives can never pass.  but for stations, they just can't stop there, but can still
     * pass through"), as the railway's path check has it.
     *
     * MUTATION: have `StationFlyovers.whichTrains` say the station's line on every square, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAllowedTrainsInfoSaysWhetherAKeptOutTrainCanPass() throws Exception
    {
        String station = I18n.t("autosetup.ui.flyWhichStation"), track = I18n.t("autosetup.ui.flyWhichTrack");

        for (TileKey square : new TileKey[] {aStation(), aNamelessSensor()})
        {
            boolean stops = Components.onTheEventThread(() -> session.getStore().isStation(square));

            StationSettingsWindow window = StationDoors.open(panel, square);

            String said = Components.onTheEventThread(() -> window.flyoverForTest("which"));

            assertTrue(said.contains(stops ? station : track), square + "'s (i) does not say what a train kept out may do: "
                + said);
            assertFalse(said.contains(stops ? track : station), square + "'s (i) says the other kind of square's: " + said);

            StationDoors.close(window);
        }
    }

    /**
     * A Terminus lets no train run through, so its Allowed trains (i) says the list only decides who stops, and never
     * that a train kept out can still run through (OB-483).
     *
     * MUTATION: have `StationFlyovers.keptOut` give every station the run-through line, and this fails.
     */
    @Test(timeOut = 120000)
    public void testATerminusSaysNoTrainKeptOutRunsThrough() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        StationDoors.press(window, "station.preset.TERMINUS", message -> support.Answering.pressAt(0));
        StationDoors.current(window);

        String said = Components.onTheEventThread(() -> window.flyoverForTest("which"));

        assertTrue(said.contains(I18n.t("autosetup.ui.flyWhichStop")), "a Terminus's (i) does not say the list only "
            + "decides who stops: " + said);
        assertFalse(said.contains(I18n.t("autosetup.ui.flyWhichStation")), "a Terminus's (i) says a train kept out can "
            + "run through: " + said);

        StationDoors.close(window);
    }

    /**
     * May depart names its ways in the language on show: Swedish says One Way toward V or \u00d6, never W or E.
     *
     * MUTATION: pass `String.valueOf(route.getA())` to menuRouteToward in StationSettingsWindow again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testMayDepartNamesItsWaysInTheLanguageOnShow() throws Exception
    {
        TileKey square = aPlainStationWhere(each -> session.directions().getRoutes(each).values().iterator().next()
            .touches(org.traincontrol.automationui.TilePorts.Side.W), "with a way west");
        java.util.Locale was = I18n.getLocale();
        java.util.List<String> offered;
        java.util.List<String> expected = new java.util.ArrayList<>();
        org.traincontrol.automationui.TilePorts.Route route = Components.onTheEventThread(() ->
            session.directions().getRoutes(square).values().iterator().next());
        java.util.Map<String, String> swedish = new java.util.HashMap<>();
        swedish.put("N", "N");
        swedish.put("E", String.valueOf((char) 0xD6));
        swedish.put("S", "S");
        swedish.put("W", "V");

        try
        {
            I18n.setLocale(new java.util.Locale("sv"));
            StationSettingsWindow window = StationDoors.open(panel, square);
            offered = departOffers(window);
            StationDoors.close(window);
            expected.add(I18n.t("autosetup.ui.menuRouteBoth"));
            expected.add(I18n.f("autosetup.ui.menuRouteToward", swedish.get(String.valueOf(route.getA()))));
            expected.add(I18n.f("autosetup.ui.menuRouteToward", swedish.get(String.valueOf(route.getB()))));
        }
        finally
        {
            I18n.setLocale(was);
        }

        assertEquals(offered, expected, "May depart names its ways in English letters while the window speaks Swedish");
    }

    /** The answers May depart offers, as shown. */
    private static java.util.List<String> departOffers(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() ->
        {
            javax.swing.JComboBox<?> list = StationDoors.part(window, "station.depart.0", javax.swing.JComboBox.class);
            java.util.List<String> out = new java.util.ArrayList<>();

            for (int i = 0; i < list.getItemCount(); i++) out.add(String.valueOf(list.getItemAt(i)));

            return out;
        });
    }

    /** A plain station of the page with one road, running both ways, that the railway sends trains out of both ways. */
    private static TileKey aStationWhereMayDepart()
    {
        return aPlainStationWhere(each -> leavesBothWays(each) && railwayWaysOut(each).size() == 2,
            "with two ways out");
    }

    /** The sides the railway as built sends a train out of a station by (the window's table); on the event thread. */
    private static Set<String> railwayWaysOut(TileKey square)
    {
        return model.getAutoLayoutIfLoaded().explanations().standingRulesAt(new java.util.ArrayList<>(session.getStationIndex()
            .pointNamesAt(square))).waysOut();
    }

    /** A station road's direction, read on the event thread. */
    private static Direction wayOf(TileKey square, RouteId road)
    {
        return Components.onTheEventThread(() -> session.getGraph().getDirection(square, road));
    }

    /** Whether a station's one road runs both ways. */
    private static boolean leavesBothWays(TileKey each)
    {
        return session.getGraph().getDirection(each, session.directions().getRoutes(each).keySet().iterator().next()) == Direction.BOTH;
    }

    /** What May depart's first list shows. */
    private static Object departShows(StationSettingsWindow window)
    {
        return Components.onTheEventThread(() -> StationDoors.part(window, "station.depart.0", javax.swing.JComboBox.class)
            .getSelectedItem());
    }

    /** May depart's One Way toward the side A of a station's one road, as its list words it. */
    private static String towardA(TileKey square)
    {
        return Components.onTheEventThread(() -> I18n.f("autosetup.ui.menuRouteToward",
            String.valueOf(session.directions().getRoutes(square).values().iterator().next().getA())));
    }

    /** Every road's direction on the frozen railway but this square's, by square and road. */
    private static Map<String, Direction> directionsBesides(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            Map<String, Direction> out = new java.util.TreeMap<>();

            for (TileKey each : session.getGraph().getTiles().keySet())
            {
                if (!each.equals(square)) out.putAll(directionsOf(each));
            }

            return out;
        });
    }

    /** The direction a May depart label names on a station's road. */
    private static Direction meant(TileKey square, RouteId road, Object said)
    {
        return Components.onTheEventThread(() ->
        {
            org.traincontrol.automationui.TilePorts.Route route = session.directions().getRoutes(square).get(road);

            return I18n.t("autosetup.ui.menuRouteBoth").equals(said) ? Direction.BOTH
                : I18n.f("autosetup.ui.menuRouteToward", String.valueOf(route.getA())).equals(said) ? Direction.TOWARD_A
                : Direction.TOWARD_B;
        });
    }

    /** One square's roads' directions, by square and road. */
    private static Map<String, Direction> directionsOf(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            Map<String, Direction> out = new java.util.TreeMap<>();

            for (RouteId road : session.directions().getRoutes(square).keySet())
            {
                out.put(square + "/" + road, session.getGraph().getDirection(square, road));
            }

            return out;
        });
    }

    private static RouteId onlyRoad(TileKey square)
    {
        return Components.onTheEventThread(() -> session.directions().getRoutes(square).keySet().iterator().next());
    }

    /** May depart set to One Way, toward the road's side A, as a pick from its list: the station runs so. */
    private static void chooseDepartTowardA(StationSettingsWindow window, TileKey square, RouteId road)
    {
        javax.swing.JComboBox<?> depart = StationDoors.part(window, "station.depart.0", javax.swing.JComboBox.class);
        String said = towardA(square);

        assertTrue(StationDoors.live(window, "station.depart.0"), "precondition: May depart is gray");

        Components.onTheEventThread(() -> { depart.setSelectedItem(said); return null; });
        StationDoors.current(window);

        assertEquals(wayOf(square, road), Direction.TOWARD_A, "May depart did not set the station");
    }

    /** The editor's drawn square for a tile of its page. */
    private org.traincontrol.gui.layout.LayoutLabel squareOn(TileKey square) throws Exception
    {
        org.traincontrol.gui.layout.LayoutGrid grid = (org.traincontrol.gui.layout.LayoutGrid) Reflect.get(LayoutEditor.class, editor, "grid");

        return Components.onTheEventThread(() -> grid.getValueAt(square.getX(), square.getY()));
    }

    /**
     * May depart sits under Changing direction, above both sections, as it belongs to neither box (Adam, FR-182); it
     * stays live while either box is ticked, and grays with both off.
     *
     * MUTATION: put the May depart row back under "Trains can pass through", and this fails.
     */
    @Test(timeOut = 120000)
    public void testMayDepartHeadsBothSectionsUnderChangingDirection() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStationWhereMayDepart());

        StationDoors.current(window);

        javax.swing.JPanel form = StationDoors.part(window, "station.form", javax.swing.JPanel.class);

        int turning = cornerIn(form, labelSaying(window, I18n.t("autosetup.ui.stationTurning"))).y;
        int depart = cornerIn(form, labelSaying(window, I18n.t("autosetup.ui.stationDepart"))).y;
        int stops = cornerIn(form, StationDoors.part(window, "station.stops", javax.swing.JCheckBox.class)).y;

        assertTrue(turning < depart && depart < stops, "May depart (at " + depart + ") is not between Changing direction (at "
            + turning + ") and Trains can stop here (at " + stops + ")");

        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        assertTrue(StationDoors.live(window, "station.depart.0"), "May depart grays with Trains can stop here alone off");

        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        assertFalse(StationDoors.live(window, "station.depart.0"), "May depart is live with both boxes off");

        StationDoors.close(window);
    }

    /**
     * May arrive from is never blank (Adam, FR-182): on a square no track leads a train onto, as some on his "2 - Bottom"
     * page are (a closed one, and pass-through ones fed only by track leading away), it says "(none)", grayed with its
     * section as the boxes are, and its (i) says there is no side to choose rather than describing a single side that is
     * not shown.
     *
     * MUTATION: drop the "(none)" label from `fillArrivals`, or the empty case from `StationFlyovers.arrivals`, or the
     * label's `setEnabled`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testMayArriveFromIsNeverBlank() throws Exception
    {
        LayoutEditor bottom = frozen.editorOn("2 - Bottom");

        try
        {
            AutonomyEditorPanel lower = Components.onTheEventThread(() -> AutonomyEditorPanel.of(bottom));

            List<TileKey> noWayIn = Components.onTheEventThread(() ->
            {
                List<TileKey> out = new java.util.ArrayList<>();

                for (TileKey each : session.getGraph().getTiles().keySet())
                {
                    if ("2 - Bottom".equals(each.getPage()) && lower.offersStationSettings(each)
                        && session.stations().arrivalSides(each).isEmpty()) out.add(each);
                }

                return out;
            });

            assertFalse(noWayIn.isEmpty(), "precondition: every square on 2 - Bottom has a way in");

            for (TileKey square : noWayIn)
            {
                StationSettingsWindow window = StationDoors.open(lower, square);

                StationDoors.current(window);

                javax.swing.JPanel arrivals = StationDoors.part(window, "station.arrivals", javax.swing.JPanel.class);

                List<String> shown = Components.onTheEventThread(() ->
                {
                    List<String> out = new java.util.ArrayList<>();

                    for (java.awt.Component each : arrivals.getComponents())
                    {
                        if (each instanceof javax.swing.JLabel) out.add(((javax.swing.JLabel) each).getText());
                        if (each instanceof AbstractButton) out.add(((AbstractButton) each).getText());
                    }

                    return out;
                });

                assertEquals(shown, Arrays.asList(I18n.t("autosetup.ui.labelNone")), square + ": May arrive from shows " + shown);

                boolean stops = StationDoors.on(window, "station.stops");

                assertEquals(StationDoors.live(window, "station.arriveNone"), stops, square + ": \"(none)\" is "
                    + (stops ? "grayed" : "not grayed") + " with Trains can stop here " + (stops ? "on" : "off"));

                String flyover = Components.onTheEventThread(() -> window.flyoverForTest("arrivals"));

                assertTrue(flyover.contains(I18n.t("autosetup.ui.flyArriveNoneNow")), square + ": the (i) does not say no track"
                    + " leads in: " + flyover);

                StationDoors.close(window);
            }
        }
        finally
        {
            support.FrozenEditor.dispose(bottom);
        }
    }

    /**
     * A square no track leads onto has no rows per side, so with Different per side ticked Trains can pass through still
     * has no hairline over Advanced (FR-256).
     *
     * MUTATION: show `throughLine` whenever Different per side is ticked, rows or not, and this fails.
     */
    @Test(timeOut = 120000)
    public void testNoWayInLeavesPassThroughWithoutAHairline() throws Exception
    {
        LayoutEditor bottom = frozen.editorOn("2 - Bottom");

        try
        {
            AutonomyEditorPanel lower = Components.onTheEventThread(() -> AutonomyEditorPanel.of(bottom));
            TileKey square = Components.onTheEventThread(() -> session.getGraph().getTiles().keySet().stream()
                .filter(each -> "2 - Bottom".equals(each.getPage()) && lower.offersStationSettings(each)
                    && session.stations().arrivalSides(each).isEmpty()).findFirst().orElse(null));

            assertTrue(square != null, "precondition: every square on 2 - Bottom has a way in");

            StationSettingsWindow window = StationDoors.open(lower, square);

            Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });
            StationDoors.current(window);
            StationDoors.press(window, "station.whichPerSide");
            StationDoors.current(window);

            assertTrue(StationDoors.on(window, "station.whichPerSide"), "precondition: Different per side did not tick");
            assertTrue(lineShows(window, "station.advancedLine"), "precondition: open Advanced has no hairline");
            assertFalse(lineShows(window, "station.runsThroughLine"), square
                + ": Trains can pass through has a hairline over no rows");

            StationDoors.close(window);
        }
        finally
        {
            support.FrozenEditor.dispose(bottom);
        }
    }

    private static boolean lineShows(StationSettingsWindow window, String name)
    {
        return Components.onTheEventThread(() ->
        {
            java.awt.Component line = Components.named(window, name, java.awt.Component.class);

            return line != null && line.isShowing();
        });
    }

    /**
     * The row choosing All, Blacklist or Whitelist under Advanced is labeled "Allowed trains" (Adam, FR-182).
     *
     * MUTATION: put "Which trains" back in the bundle, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheTrainListRowSaysAllowedTrains() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        StationDoors.current(window);

        assertTrue(Components.onTheEventThread(labelSaying(window, "Allowed trains")::isShowing), "the row is not showing");

        StationDoors.close(window);
    }

    /**
     * The picture's box hugs the rows it draws, with 10 px of white above and 10 px below, on a one-row station and on
     * a three-row one (MT-961, Adam: "reduce the top and bottom padding inside the 'on the track diagram' area, so that
     * it takes up less vertical space (aim for 20px total)").  Every mark and square lies inside it, and the line under
     * it stands as far below it as the picture stands below the table ("reduce the gap ... to match other
     * components").
     *
     * MUTATION: draw the box three rows tall whatever it shows, or put the 6 px back above the line under it, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testThePictureIsPaddedTightlyAndNothingIsCut() throws Exception
    {
        TileKey oneRow = aOneRowStation();

        Components.onTheEventThread(() -> { session.stations().setPointProperty(oneRow, "maxTrainLength", 30); return null; });

        StationSettingsWindow window = StationDoors.open(panel, oneRow);

        JComponent block = StationDoors.part(window, "station.picture.ways", JComponent.class);

        int[] one = whiteAround(window, block);

        assertEquals(one[0], 10, "the white above a one-row picture");
        assertEquals(one[1], 10, "the white below a one-row picture");

        Components.onTheEventThread(() ->
        {
            java.awt.Component table = Components.named(window, "station.matrix", JComponent.class);
            java.awt.Component picture = Components.named(window, "station.picture", JComponent.class);
            JComponent notices = Components.named(window, "station.notices", JComponent.class);

            int underTable = picture.getLocationOnScreen().y - table.getLocationOnScreen().y - table.getHeight();
            int underPicture = notices.getLocationOnScreen().y + notices.getInsets().top - block.getLocationOnScreen().y
                - block.getHeight();

            assertEquals(underPicture, underTable, "the line under the picture is not as far below it as the picture is "
                + "below the table");

            return null;
        });

        assertSame(StationDoors.open(panel, aThreeRowStation()), window, "precondition: another window opened");

        int[] three = whiteAround(window, block);

        assertEquals(three[0], 10, "the white above a three-row picture");
        assertEquals(three[1], 10, "the white below a three-row picture");

        StationDoors.close(window);
    }

    /**
     * Station Settings keeps its height when it is aimed from a station whose picture is one row to one whose picture is
     * three (MT-961, Adam: "that way, the height of the window doesn't change"), so Done Editing stays put: the room a
     * taller picture would take stays under the right column.
     *
     * MUTATION: have `StationPicture.spareHeight` keep no room, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheWindowKeepsItsHeightWhenAimedAtATallerPicture() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aOneRowStation());

        int height = Components.onTheEventThread(window::getHeight);

        assertSame(StationDoors.open(panel, aThreeRowStation()), window, "precondition: another window opened");

        assertEquals((int) Components.onTheEventThread(window::getHeight), height,
            "the window changed height when aimed at a station with track above and below");

        StationDoors.close(window);
    }

    /** The white above and below the squares the picture draws, less its 1 px gray line; every mark lies inside it. */
    private static int[] whiteAround(StationSettingsWindow window, JComponent block)
    {
        return Components.onTheEventThread(() ->
        {
            Map<String, java.awt.Shape> marks = window.pictureMarksForTest();

            int top = Integer.MAX_VALUE, bottom = 0;

            for (Map.Entry<String, java.awt.Shape> each : marks.entrySet())
            {
                if (!each.getKey().startsWith("SQUARE")) continue;

                top = Math.min(top, each.getValue().getBounds().y);
                bottom = Math.max(bottom, each.getValue().getBounds().y + each.getValue().getBounds().height);
            }

            assertEquals(block.getHeight(), block.getPreferredSize().height, "the picture is not drawn at its own height");

            java.awt.Rectangle inside = new java.awt.Rectangle(1, 1, block.getWidth() - 2, block.getHeight() - 2);

            for (Map.Entry<String, java.awt.Shape> each : marks.entrySet())
            {
                // By its corners, as a straight axis is a box of no height, which `contains` never holds
                java.awt.geom.Rectangle2D at = each.getValue().getBounds2D();

                assertTrue(at.getMinX() >= inside.getMinX() && at.getMinY() >= inside.getMinY()
                    && at.getMaxX() <= inside.getMaxX() && at.getMaxY() <= inside.getMaxY(), each.getKey() + " at " + at
                    + " is cut by the picture's edge " + inside);
            }

            return new int[] {top - 1, block.getHeight() - 1 - bottom};
        });
    }

    /** A plain station of the page whose road runs east and west, so its picture is one row. */
    private static TileKey aOneRowStation()
    {
        return aPlainStationWhere(each ->
        {
            org.traincontrol.automationui.TilePorts.Route road = session.directions().getRoutes(each).values().iterator().next();

            return java.util.EnumSet.of(road.getA(), road.getB()).equals(java.util.EnumSet.of(
                org.traincontrol.automationui.TilePorts.Side.E, org.traincontrol.automationui.TilePorts.Side.W));
        }, "running east and west");
    }

    /** A plain station of the page whose road runs north and south with track on both sides, so its picture is three rows. */
    private static TileKey aThreeRowStation()
    {
        return aPlainStationWhere(each ->
        {
            org.traincontrol.automationui.TilePorts.Route road = session.directions().getRoutes(each).values().iterator().next();

            return java.util.EnumSet.of(road.getA(), road.getB()).equals(java.util.EnumSet.of(
                org.traincontrol.automationui.TilePorts.Side.N, org.traincontrol.automationui.TilePorts.Side.S))
                && session.getGraph().landing(each, road.getA()) != null && session.getGraph().landing(each, road.getB()) != null;
        }, "running north and south with track on both sides");
    }

    /**
     * Blue is for the section headings alone (Adam: "it looks very blue"), Presets among them; every other label is black
     * Semibold 13 (docs/UI-standards.md), and a label in an off section still grays.
     *
     * MUTATION: build a row's label with `UiStyle.heading`, or a section heading (Presets) with `UiStyle.label`, and this
     * fails naming it.
     */
    @Test(timeOut = 120000)
    public void testOnlyTheSectionHeadingsAreBlue() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        StationDoors.current(window);

        java.util.Set<String> blue = new java.util.TreeSet<>();

        for (javax.swing.JLabel each : Components.all(window, javax.swing.JLabel.class, null))
        {
            if (UiStyle.BLUE.equals(each.getForeground())) blue.add(each.getText());
        }

        // The Advanced heading as it reads without its * (FR-226)
        for (AbstractButton each : Components.all(window, AbstractButton.class, null))
        {
            if (UiStyle.BLUE.equals(each.getForeground())) blue.add(each.getText().replace(" *", ""));
        }

        assertEquals(blue, new java.util.TreeSet<>(Arrays.asList(I18n.t("autosetup.ui.stationSectionStop"),
            I18n.t("autosetup.ui.stationSectionThrough"), I18n.t("autosetup.ui.stationSectionAdvanced"),
            I18n.t("autosetup.ui.stationMatrixHeading"), I18n.t("autosetup.ui.stationPictureHeading"),
            I18n.t("autosetup.ui.stationPresets"))),
            "what is blue is not the section headings");

        for (String key : new String[] {"autosetup.ui.stationMaxLength", "autosetup.ui.menuAutoDestination",
            "autosetup.ui.stationHome", "autosetup.ui.stationMatrixTrainsCanBe", "autosetup.ui.stationMatrixAutomatically",
            "autosetup.ui.stationMatrixManually", "autosetup.ui.stationRowSentHere", "autosetup.ui.stationRowTurned"})
        {
            javax.swing.JLabel label = labelSaying(window, I18n.t(key));

            assertEquals(label.getForeground(), java.awt.Color.BLACK, key + " is not black");
            assertEquals(label.getFont(), UiStyle.LABEL_FONT, key + " is not Semibold 13");
        }

        assertEquals(UiStyle.heading("any").getForeground(), UiStyle.BLUE, "UiStyle.heading changed, for every window using it");
        assertEquals(UiStyle.label("any").getForeground(), java.awt.Color.BLACK, "UiStyle.label changed, for every window using it");

        StationDoors.press(window, "station.stops");
        StationDoors.current(window);

        assertFalse(labelSaying(window, I18n.t("autosetup.ui.stationMaxLength")).isEnabled(),
            "a row's label does not gray with its section");
    }

    /**
     * The presets look like pills, not text: drawn as pills, Bold 12, at the top of the right column under a "Presets"
     * section heading drawn as "What's allowed here" is, which they start under, above that heading; and the lit one can be
     * told from the others.  The heading and the right column are Adam's (FR-182), for room beside the picture.
     *
     * MUTATION: put `JButton.buttonType` `toolBarButton` back on them, make them plain `JToggleButton`s, or a gap before
     * the first, or put them back in the form beside a black label, and this fails.
     */
    @Test(timeOut = 120000)
    public void testThePresetsLookLikeButtons() throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        Components.settle();

        Components.onTheEventThread(() ->
        {
            for (StationPreset preset : StationPreset.values())
            {
                javax.swing.JToggleButton button = StationDoors.part(window, "station.preset." + preset.name(),
                    javax.swing.JToggleButton.class);

                assertNull(button.getClientProperty("JButton.buttonType"), preset + " is a flat toolbar button");
                assertTrue(button instanceof org.traincontrol.gui.widgets.PillButton, preset + " is not a pill");
                assertEquals(button.getFont(), new java.awt.Font("Segoe UI", java.awt.Font.BOLD, 12), preset + " is not Bold 12");
            }

            java.awt.Container content = window.getContentPane();

            javax.swing.JPanel form = StationDoors.part(window, "station.form", javax.swing.JPanel.class);

            javax.swing.JToggleButton first = StationDoors.part(window, "station.preset.STATION", javax.swing.JToggleButton.class);
            javax.swing.JLabel presets = labelSaying(window, I18n.t("autosetup.ui.stationPresets"));
            javax.swing.JLabel allowed = labelSaying(window, I18n.t("autosetup.ui.stationMatrixHeading"));

            assertEquals(presets.getForeground(), allowed.getForeground(), "the Presets heading is not drawn as What's allowed here is");
            assertEquals(presets.getFont(), allowed.getFont(), "the Presets heading is not in What's allowed here's font");

            assertFalse(javax.swing.SwingUtilities.isDescendingFrom(first, form), "the presets are still in the form");
            assertTrue(cornerIn(content, presets).x >= cornerIn(content, form).x + form.getWidth(),
                "the Presets heading is not in the right column");

            assertEquals(cornerIn(content, first).x, cornerIn(content, presets).x, "the presets do not start under their heading");
            assertTrue(cornerIn(content, presets).y + presets.getHeight() <= cornerIn(content, first).y,
                "the presets are not under their heading");
            assertTrue(cornerIn(content, first).y + first.getHeight() < cornerIn(content, allowed).y,
                "the presets are not above What's allowed here");

            javax.swing.JToggleButton last = StationDoors.part(window, "station.preset.OFF",
                javax.swing.JToggleButton.class);

            assertTrue(javax.swing.SwingUtilities.convertRectangle(last.getParent(), last.getBounds(), content).getMaxX()
                <= content.getWidth(), "the last button runs off the window");

            return null;
        });

        javax.swing.JToggleButton station = StationDoors.part(window, "station.preset.STATION", javax.swing.JToggleButton.class);

        Components.onTheEventThread(() ->
        {
            boolean was = station.isSelected();

            station.setSelected(false);

            java.awt.image.BufferedImage off = drawnOn(station);

            station.setSelected(true);

            java.awt.image.BufferedImage on = drawnOn(station);

            station.setSelected(was);

            assertTrue(difference(off, on, 0) > 0, "the lit preset cannot be told from the others");

            return null;
        });
    }

    /**
     * Advanced opened differs from Advanced closed by its arrow alone, with no band behind it, hovered or pressed.
     *
     * MUTATION: make it a selected toggle, or leave its content area filled so hover draws one, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAnOpenAdvancedHeadingDiffersOnlyInItsArrow() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        AbstractButton heading = StationDoors.part(window, "station.advanced", AbstractButton.class);

        Components.onTheEventThread(() ->
        {
            int arrow = heading.getIcon().getIconWidth() + heading.getIconTextGap();

            java.awt.image.BufferedImage closed = drawnOn(heading);

            window.openAdvancedForTest();

            window.validate();

            java.awt.image.BufferedImage open = drawnOn(heading);

            assertEquals(difference(closed, open, arrow + heading.getInsets().left), 0, "beyond its arrow, the open heading"
                + " is drawn differently from the closed one");

            heading.getModel().setRollover(true);

            java.awt.image.BufferedImage hovered = drawnOn(heading);

            heading.getModel().setRollover(false);
            heading.getModel().setArmed(true);
            heading.getModel().setPressed(true);

            java.awt.image.BufferedImage pressed = drawnOn(heading);

            heading.getModel().setPressed(false);
            heading.getModel().setArmed(false);

            assertEquals(difference(open, hovered, 0), 0, "hovering draws a band behind the heading");
            assertEquals(difference(open, pressed, 0), 0, "pressing draws a band behind the heading");

            return null;
        });
    }

    /** Where a part's top left corner is, in the form's pixels. */
    private static java.awt.Point cornerIn(java.awt.Component form, java.awt.Component part)
    {
        return Components.onTheEventThread(() -> javax.swing.SwingUtilities.convertPoint(part, 0, 0, form));
    }

    private static javax.swing.JLabel labelSaying(java.awt.Component window, String text)
    {
        javax.swing.JLabel found = Components.find(window, javax.swing.JLabel.class, each -> text.equals(each.getText()));

        assertNotNull(found, "the window has no label saying \"" + text + "\"");

        return found;
    }

    /**
     * The window keeps its width while open, whatever is edited (Adam: "we don't want it to get wider as station edits
     * change"), in English, German and Polish at 100% and 150%, with nothing cut off: the form and the table still fit,
     * and a long list leaves its pencil and X in sight.
     *
     * MUTATION: drop `lockTheWidth`'s columns, or have `pack` take the width it asks for, and this fails on the edit that
     * moves it; drop `StationSettingsWindow.setting`'s minimum width, and it fails on the long lists.
     */
    @Test(timeOut = 420000)
    public void testTheWidthNeverChanges() throws Exception
    {
        try
        {
            for (java.util.Locale locale : new java.util.Locale[] {java.util.Locale.ENGLISH, java.util.Locale.GERMAN,
                new java.util.Locale("pl")})
            {
                for (float zoom : new float[] {1f, 1.5f})
                {
                    Components.onTheEventThread(() ->
                    {
                        I18n.setLocale(locale);

                        com.formdev.flatlaf.util.UIScale.setZoomFactor(zoom);

                        panel.closeStationWindows();

                        return null;
                    });

                    frozen.putBack();

                    everyEditKeepsTheWidth(locale + " at " + zoom);
                }
            }
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                I18n.setLocale(java.util.Locale.ENGLISH);

                com.formdev.flatlaf.util.UIScale.setZoomFactor(1f);

                return null;
            });
        }
    }

    private void everyEditKeepsTheWidth(String where) throws Exception
    {
        TileKey square = aStation();

        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.current(window);

        int width = Components.onTheEventThread(window::getWidth);

        String[] pressed = {"station.advanced", "station.preset.TERMINUS", "station.preset.PARKING", "station.runsThrough",
            "station.stops", "station.stops", "station.runsThrough", "station.preset.REVERSING_POINT",
            "station.preset.STATION"};

        for (String each : pressed)
        {
            StationDoors.press(window, each);
            StationDoors.current(window);

            assertTheWidthHolds(window, width, where + ", " + each);
        }

        // A refusal under a field, in both fields that can refuse
        StationDoors.typeAndEnter(window, "station.maxLength", "not a number at all, and long enough to run on and on");
        assertTheWidthHolds(window, width, where + ", a refused length");

        StationDoors.typeAndEnter(window, "station.maxLength", "4");

        String other = Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getStore().getNamedTiles())
            {
                if (!each.equals(square)) return session.getStore().getPointName(each);
            }

            return null;
        });

        StationDoors.typeAndEnter(window, "station.name", other);
        assertTheWidthHolds(window, width, where + ", a refused name");

        // A long name, which the title and the field show
        StationDoors.typeAndEnter(window, "station.name", "A station with a very long name indeed which goes on and on and on");
        StationDoors.current(window);
        assertTheWidthHolds(window, width, where + ", a long name");

        // Long lists in every value that shows one, and the sentence under the table
        Components.onTheEventThread(() ->
        {
            List<TileKey> everySignal = new java.util.ArrayList<>();
            List<TileKey> everyPoint = new java.util.ArrayList<>(session.getStore().getNamedTiles());

            everyPoint.remove(square);

            for (Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> each : session.getGraph().getTiles().entrySet())
            {
                if (each.getValue() != null && each.getValue().isSignal()) everySignal.add(each.getKey());
            }

            session.guards().setProtectingSignals(square, everySignal);
            session.guards().setEntrySignals(square, everySignal);
            session.getStore().setBlockingPoints(square, everyPoint);
            session.stations().setWhichTrains(square, AutonomySession.WhichTrains.BLACKLIST, Arrays.asList("A train", "Another train"));

            return null;
        });

        StationDoors.press(window, "station.fullAutonomy");
        StationDoors.current(window);
        assertTheWidthHolds(window, width, where + ", long lists");

        // A long list gives way, so its pencil and X stay in sight right after it (OB-555)
        Components.onTheEventThread(() ->
        {
            java.awt.Component form = Components.named(window, "station.form", java.awt.Component.class);

            for (String each : new String[] {"station.exitGuardChange", "station.exitGuardReset", "station.entryGuardChange",
                "station.unavailableChoose", "station.unavailableReset"})
            {
                java.awt.Component x = Components.named(window, each, java.awt.Component.class);
                java.awt.Rectangle at = javax.swing.SwingUtilities.convertRectangle(x.getParent(), x.getBounds(), form);

                assertTrue(x.isShowing() && at.x + at.width <= form.getWidth(), each + " is cut off by a long list at " + at
                    + " in a form " + form.getWidth() + " wide, after: " + where);
            }

            return null;
        });

        // Folded again, and on to another square, which may have other sides
        StationDoors.press(window, "station.advanced");
        StationDoors.current(window);
        assertTheWidthHolds(window, width, where + ", Advanced folded");

        StationDoors.open(panel, aSecondStation(square));
        StationDoors.current(window);
        assertTheWidthHolds(window, width, where + ", another square");

        Components.onTheEventThread(() -> { panel.closeStationWindows(); return null; });
    }

    private static void assertTheWidthHolds(StationSettingsWindow window, int width, String after) throws Exception
    {
        Components.settle();

        Components.onTheEventThread(() ->
        {
            assertEquals(window.getWidth(), width, "the window changed width after: " + after);

            window.validate();

            for (String each : new String[] {"station.form", "station.matrix"})
            {
                javax.swing.JPanel part = StationDoors.part(window, each, javax.swing.JPanel.class);

                assertTrue(part.getWidth() >= part.getPreferredSize().width, each + " is " + part.getWidth() + " wide and"
                    + " wants " + part.getPreferredSize().width + ", so it is cut off, after: " + after);
            }

            return null;
        });
    }

    /**
     * The picture's station wears the badge the track diagram's own pass puts on this square (with its two arrow options
     * on), through a plain station, a terminus and a closed one, and its marks follow each change at once.
     *
     * MUTATION: have `fill` skip `picture.show`, and it stands still; have `StationPicture.show` wear no badge, and it
     * differs from the diagram; and this fails.
     */
    @Test(timeOut = 180000)
    public void testThePictureWearsWhatTheDiagramDoes() throws Exception
    {
        TileKey square = aStation();

        java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();

        String restricted = prefs.get(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, null);
        String allowed = prefs.get(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, null);

        try
        {
            prefs.putBoolean(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, true);
            prefs.putBoolean(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, true);

            org.traincontrol.gui.layout.LayoutLabel onTheDiagram = Components.onTheEventThread(() ->
            {
                org.traincontrol.gui.layout.LayoutLabel label = new org.traincontrol.gui.layout.LayoutLabel(
                    session.getGraph().getTiles().get(square), new javax.swing.JPanel(), 30, ui, false);

                label.setSquare(square);

                ui.getDiagramTileRegistry().register(square, label);

                return label;
            });

            StationSettingsWindow window = StationDoors.open(panel, square);

            StationDoors.current(window);

            String plain = theSameOnBoth(window, onTheDiagram, "a plain station");

            StationDoors.press(window, "station.preset.TERMINUS");
            StationDoors.current(window);

            String terminus = theSameOnBoth(window, onTheDiagram, "a terminus");

            assertFalse(terminus.equals(plain), "a terminus is drawn as a station");

            // Terminus leaves Trains can pass through off (MT-1017)
            StationDoors.press(window, "station.stops");
            StationDoors.current(window);

            assertFalse(theSameOnBoth(window, onTheDiagram, "a closed station").equals(terminus), "a closed station is drawn as an"
                + " open one");
        }
        finally
        {
            if (restricted == null) prefs.remove(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key);
            else prefs.put(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, restricted);

            if (allowed == null) prefs.remove(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key);
            else prefs.put(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, allowed);

            Components.onTheEventThread(() -> { ui.getDiagramTileRegistry().reset(); return null; });
        }
    }

    /**
     * Whatever the diagram's options, the picture draws a green arrow on the station's square at each side trains may
     * leave by and a red one only at a side May depart shuts (MT-1106): TopMainR1, allowing its one way in, wears no way
     * in (OB-494); open both ways it draws green at both sides, one way toward its side A green at A and red at B.
     *
     * MUTATION: have `StationPicture.show` give the station no marks, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAOneWayStationShowsOnlyTheWayTrainsGo() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "TopMainR1"));

        StationSettingsWindow window = StationDoors.open(panel, square);

        String[] road = Components.onTheEventThread(() -> new String[] {
            String.valueOf(session.directions().getRoutes(square).values().iterator().next().getA()),
            String.valueOf(session.directions().getRoutes(square).values().iterator().next().getB())});

        assertWays(window, set());
        assertEquals(sidesDrawnIn(window, ONE_WAY_GREEN), set(road), "a station leaving both ways lacks a green arrow");
        assertEquals(sidesDrawnIn(window, CLOSED_RED), set(), "a station leaving both ways wears a red arrow");

        StationDoors.close(window);

        restrictAsAFileWould(square, Direction.TOWARD_A);

        window = StationDoors.open(panel, square);

        assertEquals(sidesDrawnIn(window, ONE_WAY_GREEN), set(road[0]), "a one-way station's green arrow is not at the side"
            + " it leaves by");
        assertEquals(sidesDrawnIn(window, CLOSED_RED), set(road[1]), "a one-way station's red arrow is not at the side it"
            + " shuts");

        StationDoors.close(window);
    }

    /**
     * The picture draws every red and green arrow, square for square, under each choice of the diagram's two arrow options
     * (MT-1106): the station's own, a next square's every arm.  A one-way station, a next switch
     * with an arm off the station's road, and one with a red there.  A next square wears its greens whatever the options,
     * as the picture's controls, and one that follows its run is left out: the diagram draws that on the run's first square.
     *
     * MUTATION: have `StationPicture.show` draw the station's square with no green, or keep only a next square's roads that
     * meet the station, and this fails.
     */
    @Test(timeOut = 180000)
    public void testThePictureDrawsEveryArrowWhateverTheOptions() throws Exception
    {
        java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();

        String restricted = prefs.get(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, null);
        String allowed = prefs.get(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, null);

        restrictAsAFileWould(Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "TopMainR1")),
            Direction.TOWARD_A);

        try
        {
            for (boolean[] options : new boolean[][] {{true, false}, {true, true}, {false, true}, {false, false}})
            {
                prefs.putBoolean(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, options[0]);
                prefs.putBoolean(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, options[1]);

                for (String name : new String[] {"TopMainR1", "TopR1ParkLong", "BottomSecondary"})
                {
                    TileKey station = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, name));

                    StationSettingsWindow window = StationDoors.open(panel, station);

                    try
                    {
                        assertEquals(arrowsIn(window, station, true), arrowsIn(window, station, false), name + "'s picture"
                            + " leaves out arrows, with restrictions " + options[0] + " and allowed " + options[1]);
                    }
                    finally
                    {
                        StationDoors.close(window);
                    }
                }
            }
        }
        finally
        {
            if (restricted == null) prefs.remove(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key);
            else prefs.put(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, restricted);

            if (allowed == null) prefs.remove(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key);
            else prefs.put(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, allowed);
        }
    }

    /**
     * With Display Allowed Directions ticked, a station that lets trains leave every way draws its green arrows in the
     * picture, as on the diagram (MT-1106); a click on its square steps May depart, with the hand and the tooltip; one
     * with a way shut keeps its greens beside the red.
     *
     * MUTATION: have `SetupDirections.staticAnnotations` leave out an open station's greens, or key the click on the painted
     * arrows, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAnOpenStationDrawsItsGreenInThePictureAndTakesTheClick() throws Exception
    {
        java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();

        String[] keys = {org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key};
        String[] kept = {prefs.get(keys[0], null), prefs.get(keys[1], null)};

        TileKey square = aStationWhereMayDepart();

        prefs.putBoolean(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, true);
        prefs.putBoolean(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, true);

        StationSettingsWindow window = StationDoors.open(panel, square);
        StationSettingsWindow second = null;

        try
        {
            assertFalse(arrowsIn(window, square, true).get("SQUARE").startsWith("G[] "), "an open station's picture draws no"
                + " green: " + arrowsIn(window, square, true).get("SQUARE"));

            String[] hover = new String[3];
            int first = Components.onTheEventThread(() -> departList(window).getSelectedIndex());

            routedClick(window, "DEPART", hover);
            StationDoors.current(window);

            assertNotEquals((int) Components.onTheEventThread(() -> departList(window).getSelectedIndex()), first,
                "a click on the station did not step May depart");
            assertTrue(hover[2] != null && hover[2].contains(I18n.t("autosetup.ui.stationPicDepart")), "the station's tooltip"
                + " is " + hover[2]);
            assertTrue(Components.onTheEventThread(() -> HandPointer.isHand(StationDoors.part(window, "station.picture.ways",
                javax.swing.JComponent.class).getCursor())), "no hand over the station");
        }
        finally
        {
            StationDoors.close(window);
        }

        try
        {
            restrictAsAFileWould(square, Direction.TOWARD_A);

            second = StationDoors.open(panel, square);

            assertFalse(arrowsIn(second, square, true).get("SQUARE").startsWith("G[] "), "a restricted station's picture lost"
                + " its green arrows");
            assertEquals(arrowsIn(second, square, true), arrowsIn(second, square, false), "the picture draws other arrows"
                + " than the diagram on a restricted station");
        }
        finally
        {
            if (second != null) StationDoors.close(second);

            for (int key = 0; key < keys.length; key++)
            {
                if (kept[key] == null) prefs.remove(keys[key]);
                else prefs.put(keys[key], kept[key]);
            }
        }
    }

    /**
     * With both of the diagram's arrow options off, the picture's station still draws its green and red arrows (MT-1106).
     *
     * MUTATION: have `StationPicture.drawStation` ask the diagram's two options again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testThePictureDrawsTheStationsArrowsWithTheOptionsOff() throws Exception
    {
        java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();

        String restricted = prefs.get(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, null);
        String allowed = prefs.get(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, null);

        TileKey station = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "TopMainR1"));

        restrictAsAFileWould(station, Direction.TOWARD_A);

        prefs.putBoolean(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, false);
        prefs.putBoolean(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, false);

        StationSettingsWindow window = StationDoors.open(panel, station);

        try
        {
            String drawn = arrowsIn(window, station, true).get("SQUARE");

            assertTrue(!drawn.startsWith("G[] ") && !drawn.endsWith("R[]"), "with both options off the picture's station"
                + " lacks a green or a red arrow: " + drawn);
        }
        finally
        {
            StationDoors.close(window);

            if (restricted == null) prefs.remove(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key);
            else prefs.put(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, restricted);

            if (allowed == null) prefs.remove(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key);
            else prefs.put(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, allowed);
        }
    }

    /**
     * A click on the station in the picture steps May depart to its list's next answer, through the list, round every
     * answer and back to the first, and the picture's red arrow follows each step (OB-511; Adam: "when clicking the
     * arrows on the station in the station editor, can we get it to cycle the "can depart" dropdown options?").  The
     * pointer over it is the hand, and its tooltip says what the click does.
     *
     * MUTATION: have `StationSettingsWindow.departNext` leave the list alone, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAClickOnTheStationStepsMayDepart() throws Exception
    {
        TileKey square = aStationWhereMayDepart();
        RouteId road = onlyRoad(square);

        org.traincontrol.automationui.TilePorts.Route route = Components.onTheEventThread(() -> session.directions().getRoutes(square).get(road));

        StationSettingsWindow window = StationDoors.open(panel, square);

        try
        {
            javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

            int answers = Components.onTheEventThread(() -> departList(window).getItemCount());
            int first = Components.onTheEventThread(() -> departList(window).getSelectedIndex());

            assertTrue(answers >= 3, "precondition: May depart offers " + answers + " answers");

            for (int step = 1; step <= answers; step++)
            {
                String[] hover = new String[3];

                routedClick(window, "DEPART", hover);
                StationDoors.current(window);

                assertTrue(hover[2] != null && hover[2].contains(I18n.t("autosetup.ui.stationPicDepart")), "the station's tooltip"
                    + " is " + hover[2]);
                assertTrue(Components.onTheEventThread(() -> HandPointer.isHand(block.getCursor())), "no hand over the station");

                int now = (first + step) % answers;

                assertEquals((int) Components.onTheEventThread(() -> departList(window).getSelectedIndex()), now, "click "
                    + step + " did not step May depart to its next answer");

                Direction way = wayOf(square, road);

                assertEquals(way, meant(square, road, departShows(window)), "the station does not run as May depart says");

                Set<String> shut = way == Direction.BOTH ? set() : set(String.valueOf(way == Direction.TOWARD_A ? route.getB()
                    : route.getA()));

                assertEquals(sidesDrawnIn(window, CLOSED_RED), shut, "the picture's red arrow after click " + step);
            }
        }
        finally
        {
            StationDoors.close(window);
        }
    }

    /**
     * Where May depart is grayed, at a track end, a click on the station changes neither the list nor the setup, and its
     * tooltip gives the (i)'s reason (OB-511).
     *
     * MUTATION: have `StationSettingsWindow.departNext` step a grayed list too, and this fails on the tooltip: the grayed list puts a step back before the click returns, so only the tooltip shows it.
     */
    @Test(timeOut = 120000)
    public void testAGrayedMayDepartIsNotSteppedByAClick() throws Exception
    {
        TileKey square = aPlainStationWhere(each -> session.directions().deadEndSide(each) != null && leavesBothWays(each),
            "at the end of a line");

        String end = Components.onTheEventThread(() -> String.valueOf(session.directions().deadEndSide(square)));

        StationSettingsWindow window = StationDoors.open(panel, square);

        try
        {
            assertFalse(StationDoors.live(window, "station.depart.0"), "precondition: May depart is live at a track end");

            Object shown = departShows(window);
            String before = setup();
            String[] hover = new String[3];

            routedClick(window, "DEPART", hover);

            StationDoors.current(window);

            assertEquals(departShows(window), shown, "a click stepped a grayed May depart");
            assertEquals(setup(), before, "a click on a station with May depart grayed changed the setup");
            assertTrue(hover[2] != null && hover[2].contains(I18n.f("autosetup.ui.flyDepartForced", I18n.t("autosetup.ui.side"
                + end))), "the tooltip does not say why: " + hover[2]);
        }
        finally
        {
            StationDoors.close(window);
        }
    }

    /** May depart's first list. */
    private static javax.swing.JComboBox<?> departList(StationSettingsWindow window)
    {
        return Components.named(window, "station.depart.0", javax.swing.JComboBox.class);
    }

    /** Each picture square's arrows by side, as the picture draws them or as the diagram's pass does; a follower left out. */
    private static Map<String, String> arrowsIn(StationSettingsWindow window, TileKey station, boolean picture) throws Exception
    {
        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        return Components.onTheEventThread(() ->
        {
            BufferedImage drawn = drawnOn(block);

            Map<String, String> out = new java.util.TreeMap<>();

            for (Map.Entry<String, java.awt.Shape> each : window.pictureMarksForTest().entrySet())
            {
                if (!each.getKey().startsWith("SQUARE")) continue;

                boolean own = each.getKey().equals("SQUARE");

                TileKey square = own ? station
                    : station.beside(org.traincontrol.automationui.TilePorts.Side.valueOf(each.getKey().substring(7)));

                if (session.directions().followsItsRun(square)) continue;

                if (picture)
                {
                    out.put(each.getKey(), arrowSides(drawn, (java.awt.Rectangle) each.getValue()));

                    continue;
                }

                org.traincontrol.automationui.TileAnnotation diagram = session.directions().staticAnnotations(
                    java.util.Collections.singleton(square), true, true).get(square);

                BufferedImage alone = new BufferedImage(60, 60, BufferedImage.TYPE_INT_RGB);

                java.awt.Graphics2D g = alone.createGraphics();

                g.setColor(Color.WHITE);
                g.fillRect(0, 0, alone.getWidth(), alone.getHeight());

                if (diagram != null) diagram.paint(g, alone.getWidth(), alone.getHeight());

                g.dispose();

                out.put(each.getKey(), arrowSides(alone, new java.awt.Rectangle(0, 0, alone.getWidth(), alone.getHeight())));
            }

            return out;
        });
    }

    /** The sides of a square that green and red arrow pixels lie nearest to, as "G[..] R[..]". */
    private static String arrowSides(BufferedImage image, java.awt.Rectangle at)
    {
        return "G" + sidesIn(image, at, ONE_WAY_GREEN) + " R" + sidesIn(image, at, CLOSED_RED);
    }

    /**
     * A way in trains may take, grown to the barred chevron's size, covers no more of the track's outline than it did
     * (OB-607): on TopMainR1Inter and TopMainR2Inter, whose curves run beside it, on the track diagram at 30 and 60
     * pixels and in Station Settings' picture.  The old mark is drawn here as it was, the triangle filled and edged
     * with a span/22 stroke, where the unchanged barred chevron is drawn.
     *
     * MUTATION: in `TileAnnotation.paintArrival`, leave the allowed mark where the barred one is, and this fails.
     */
    @Test(timeOut = 240000)
    public void testAWayInCoversNoMoreTrackThanItDid() throws Exception
    {
        List<String> more = new java.util.ArrayList<>();

        for (String name : new String[] {"TopMainR1Inter", "TopMainR2Inter"})
        {
            TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, name));

            List<TileAnnotation.Mark> roads = new java.util.ArrayList<>();
            List<TilePorts.Side> sides = Components.onTheEventThread(() ->
            {
                for (TilePorts.Route road : session.directions().getRoutes(square).values())
                {
                    roads.add(new TileAnnotation.Mark(road.getA(), road.getB(), Direction.BOTH));
                }

                return session.stations().arrivalSides(square);
            });

            for (int size : new int[] {30, 60})
            {
                BufferedImage art = trackArt(square, size);

                for (TilePorts.Side side : sides)
                {
                    Path2D head = whereTheBarredOneIs(roads, side, size);

                    more.add(newlyCovered(art, arrivalOn(roads, side, true, size), oldWayIn(head, size, size, size),
                        name + " at " + size + " pixels, side " + side));
                }
            }

            Components.onTheEventThread(() ->
            {
                session.stations().setBarredArrivals(square, java.util.EnumSet.of(sides.get(0)));
                return null;
            });

            StationSettingsWindow window = StationDoors.open(panel, square);
            JComponent block = StationDoors.part(window, "station.picture.ways", JComponent.class);
            Class<?> type = Class.forName("org.traincontrol.gui.autonomyeditor.StationPicture");
            Object picture = Reflect.get(StationSettingsWindow.class, window, "picture");

            more.add(Components.onTheEventThread(() ->
            {
                // the art alone: the picture draws no way in without the rules
                Object rules = Reflect.get(type, picture, "rules");
                Reflect.set(type, picture, "rules", null);
                BufferedImage art = drawnOn(block);
                Reflect.set(type, picture, "rules", rules);

                StringBuilder each = new StringBuilder();
                int ways = 0;

                for (Map.Entry<String, java.awt.Shape> mark : window.pictureMarksForTest().entrySet())
                {
                    if (!mark.getKey().startsWith("IN.")) continue;

                    Path2D head = (Path2D) mark.getValue();
                    BufferedImage drawn = painted(art.getWidth(), art.getHeight(),
                        g -> TileAnnotation.paintArrival(g, new Path2D.Double(head), true, 52));

                    each.append(newlyCovered(art, drawn, oldWayIn(head, 52, art.getWidth(), art.getHeight()),
                        name + "'s picture, " + mark.getKey()));
                    ways++;
                }

                assertTrue(ways > 0, "precondition: " + name + "'s picture draws no way in");
                return each.toString();
            }));

            StationDoors.close(window);
        }

        assertEquals(String.join("", more), "", "an open way in, grown to the barred one's size, now covers more of the"
            + " track's outline - Adam: \"B: As built, off the track\"");
    }

    /** The station's track art on the diagram at this size, nothing drawn over it. */
    private static BufferedImage trackArt(TileKey square, int size) throws Exception
    {
        LayoutLabel tile = Components.onTheEventThread(() ->
        {
            org.traincontrol.base.LayoutDiagramComponent c = session.getGraph().getTiles().get(square);
            LayoutLabel.imageCache().putIfAbsent(c.getImageKey(size, false), c.getImage(size, false));
            LayoutLabel label = new LayoutLabel(c, null, size, ui, false);
            label.setBounds(0, 0, size, size);
            return label;
        });

        // its picture is set in an invokeLater
        return Components.onTheEventThread(() -> painted(size, size, g ->
        {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, size, size);
            tile.paint(g);
        }));
    }

    /**
     * The head the diagram puts the barred chevron of this side on, from the places `paintArrivals` may: 5/16 of the
     * square along the edge (a fifth where two share a corner), to either side; the one drawn as the diagram does.
     */
    private static Path2D whereTheBarredOneIs(List<TileAnnotation.Mark> roads, TilePorts.Side side, int size)
    {
        BufferedImage barred = arrivalOn(roads, side, false, size);

        int[] at = TileAnnotation.midpoint(side, size, size);
        double[] in = {Math.signum(size / 2.0 - at[0]), Math.signum(size / 2.0 - at[1])};

        Path2D best = null;
        int fewest = Integer.MAX_VALUE;

        for (double along : new double[] {size * 5 / 16.0, -size * 5 / 16.0, size / 5.0, -size / 5.0})
        {
            double[] aside = {-in[1] * Math.signum(along), in[0] * Math.signum(along)};
            Path2D head = TileAnnotation.arrivalShape(at[0] + in[0] * 1.5 + aside[0] * Math.abs(along),
                at[1] + in[1] * 1.5 + aside[1] * Math.abs(along), in, aside, size);

            BufferedImage here = painted(size, size,
                g -> TileAnnotation.paintArrival(g, new Path2D.Double(head), false, size));

            int differ = 0;

            for (int x = 0; x < size; x++)
            {
                for (int y = 0; y < size; y++) if (barred.getRGB(x, y) != here.getRGB(x, y)) differ++;
            }

            if (differ < fewest)
            {
                fewest = differ;
                best = head;
            }
        }

        assertEquals(fewest, 0, "precondition: nowhere draws side " + side + "'s barred chevron at " + size);
        return best;
    }

    /** An open way in as it was drawn before OB-607: the triangle filled and edged with a span/22 stroke. */
    private static BufferedImage oldWayIn(Path2D head, int span, int width, int height)
    {
        Path2D closed = new Path2D.Double(head);

        closed.closePath();

        return painted(width, height, g ->
        {
            g.fill(closed);
            g.setStroke(new java.awt.BasicStroke(Math.max(1.2f, span / 22f), java.awt.BasicStroke.CAP_ROUND,
                java.awt.BasicStroke.JOIN_ROUND));
            g.draw(closed);
        });
    }

    /** Only this arrival's mark on a square of these roads, as the diagram draws it. */
    private static BufferedImage arrivalOn(List<TileAnnotation.Mark> roads, TilePorts.Side side, boolean allowed,
        int size)
    {
        return painted(size, size, g -> new TileAnnotation(roads, -1, false, null, false, true, false, null, true,
            Arrays.asList(new TileAnnotation.Arrival(side, allowed))).paint(g, size, size));
    }

    /** How much more of a pixel a way in may cover than it did, an eighth: smoothing alone, 16 of 255 at most here. */
    private static final int MORE = 32;

    /** The outline's dark pixels a mark now covers more of than the old one did, by more than `MORE`, or "". */
    private static String newlyCovered(BufferedImage art, BufferedImage drawn, BufferedImage old, String where)
    {
        StringBuilder at = new StringBuilder();

        for (int x = 0; x < art.getWidth(); x++)
        {
            for (int y = 0; y < art.getHeight(); y++)
            {
                int rgb = art.getRGB(x, y);
                boolean outline = Math.max((rgb >> 16) & 0xFF, Math.max((rgb >> 8) & 0xFF, rgb & 0xFF)) < 80;

                int was = old.getRGB(x, y) >>> 24, is = drawn.getRGB(x, y) >>> 24;

                if (outline && is > was + MORE) at.append(" (" + x + "," + y + ") " + was + " to " + is + " of 255");
            }
        }

        return at.length() == 0 ? "" : "\n  " + where + ":" + at;
    }

    /** A clear picture of this size, painted with the diagram's smoothing on. */
    private static BufferedImage painted(int width, int height,
        java.util.function.Consumer<java.awt.Graphics2D> painting)
    {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = image.createGraphics();

        try
        {
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            painting.accept(g);
        }
        finally
        {
            g.dispose();
        }

        return image;
    }

    /**
     * TopR1ParkLong's track runs on to its east side and stops there: with its way in from the west barred, so the ways
     * are drawn (OB-494), the picture draws that way in at the west and no mark at the east.
     *
     * MUTATION: have `StationPicture.wayIn` draw a way in at every side the station's track meets, and this fails.
     */
    @Test(timeOut = 120000)
    public void testADeadEndSideShowsNoWay() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "TopR1ParkLong"));

        assertTrue(Components.onTheEventThread(() ->
        {
            for (org.traincontrol.automationui.TilePorts.Route route : session.directions().getRoutes(square).values())
            {
                if (route.getA() == org.traincontrol.automationui.TilePorts.Side.E
                    || route.getB() == org.traincontrol.automationui.TilePorts.Side.E) return true;
            }

            return false;
        }), "precondition: the station's track reaches its east side");

        Components.onTheEventThread(() ->
        {
            session.stations().setBarredArrivals(square, java.util.EnumSet.of(org.traincontrol.automationui.TilePorts.Side.W));

            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertEquals(waysInDrawn(window), set("W"), "the ways in");

        for (int mark : new int[] {CLOSED_RED, ARRIVAL_YELLOW})
        {
            assertFalse(sidesDrawnIn(window, mark).contains("E"), "a mark at the dead end, in " + Integer.toHexString(mark));
        }

        assertFalse(Components.onTheEventThread(window::pictureMarksForTest).containsKey("IN.E"), "a way in at the dead end");

        StationDoors.close(window);
    }

    /**
     * Every station on the frozen railway, on every page: the ways in drawn open are the sides where Sent Here or Turned
     * Round of `LayoutExplanations.standingRulesAt` is not No.  One side of each station with two is barred first, so its ways are
     * drawn (OB-494); a station with one way in bars none and wears none.
     *
     * MUTATION: have `StationPicture.wayIn` draw every way in open, and this fails.
     */
    @Test(timeOut = 600000)
    public void testTheWaysAgreeWithWhatIsAllowed() throws Exception
    {
        barOneSideOfEach();

        assertNotNull(model.getAutoLayoutIfLoaded(), "precondition: the frozen setup is built");

        List<String> differ = new java.util.ArrayList<>();

        int asked = 0;

        for (String page : Components.onTheEventThread(() -> new java.util.TreeSet<>(model.getLayoutList())))
        {
            List<TileKey> stations = stationsOn(page);

            if (stations.isEmpty()) continue;

            LayoutEditor on = PAGE.equals(page) ? editor : frozen.editorOn(page);

            try
            {
                AutonomyEditorPanel onPanel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(on));

                for (TileKey square : stations)
                {
                    List<String> copies = Components.onTheEventThread(() ->
                        new java.util.ArrayList<>(session.getStationIndex().pointNamesAt(square)));

                    StationSettingsWindow window = StationDoors.open(onPanel, square);

                    // The railway the window asked
                    StandingRules rules = model.getAutoLayoutIfLoaded().explanations().standingRulesAt(copies);

                    assertNotNull(rules, square + ": precondition: its copies are on the railway");

                    Set<String> in = new java.util.TreeSet<>();

                    for (StandingRules.Row row : new StandingRules.Row[] {StandingRules.Row.SENT_HERE,
                        StandingRules.Row.TURNED_ROUND})
                    {
                        for (boolean byHand : new boolean[] {false, true})
                        {
                            for (Map.Entry<String, StandingRules.Cell> each : rules.cells(row, byHand).entrySet())
                            {
                                if (each.getValue().getAnswer() != StandingRules.Answer.NO) in.add(each.getKey());
                            }
                        }
                    }

                    if (Components.onTheEventThread(() -> session.stations().getBarredArrivals(square).isEmpty())) in.clear();

                    Set<String> drawnIn = Components.onTheEventThread(window::pictureWaysInForTest);

                    if (!drawnIn.equals(in)) differ.add(square + ": in " + drawnIn + ", allowed " + in);

                    asked++;

                    StationDoors.close(window);
                }
            }
            finally
            {
                if (on != editor) support.FrozenEditor.dispose(on);
            }
        }

        assertTrue(asked >= 30, "precondition: only " + asked + " stations were asked about");

        assertTrue(differ.isEmpty(), "the picture's ways differ from what is allowed: " + differ);
    }

    /**
     * Running through is the form's box and the table's row, and has no mark: BottomMainA, which trains run through both
     * ways, wears no tested-path line, and none of that line's yellow or orange is drawn.
     *
     * MUTATION: have `StationPicture.show` give the station a trace for each side trains may run through from, as the
     * mockup did, and this fails.
     */
    @Test(timeOut = 120000)
    public void testNoRunThroughMarkIsDrawn() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "BottomMainA"));

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertTrue(Components.onTheEventThread(() -> window.drawnForTest(StandingRules.Row.SENT_THROUGH, "hand"))
            .containsValue(StandingRules.Answer.YES), "precondition: trains run through it");

        assertTrue(Components.onTheEventThread(() -> window.pictureForTest().getTraces().isEmpty()),
            "the station wears a run-through line");

        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        int line = Components.onTheEventThread(() -> pixels(drawnOn(block), new java.awt.Rectangle(block.getSize()),
            rgb -> rgb == TRACE_YELLOW || rgb == TRACE_ORANGE));

        assertEquals(line, 0, "pixels of a run-through line are drawn");

        StationDoors.close(window);
    }

    /**
     * Nothing in the picture but a signal is grayed (MT-1037), and nothing is faded (Adam: "Grey color is fine, just
     * don't fade anything out."): no next square wears the yellow flash of a change, and each that is no signal is
     * drawn as it draws itself, without the arrows' wash, apart from under the picture's marks.  The frozen railway's track
     * has no color, so graying it would draw the same pixels; the station's own color is checked by the next claim.
     *
     * MUTATION: give the next squares' arrows the wash, or drop `!sensorsFree` from `LayoutLabel`'s accessory highlight,
     * and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheNextSquaresAreDrawnInTheirOwnColors() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "BottomMainA"));

        StationSettingsWindow window = StationDoors.open(panel, square);

        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        Components.onTheEventThread(() ->
        {
            Map<String, java.awt.Shape> marks = window.pictureMarksForTest();
            java.awt.image.BufferedImage picture = drawnOn(block);
            java.awt.geom.Area marked = marked(marks);

            int squares = 0, accessories = 0;

            // The art lives in the first child, out of the pointer's way
            for (java.awt.Component each : ((java.awt.Container) block.getComponent(0)).getComponents())
            {
                if (each.getBounds().equals(marks.get("SQUARE"))) continue;

                java.awt.Rectangle at = each.getBounds();
                org.traincontrol.base.LayoutDiagramComponent art = ((org.traincontrol.gui.layout.LayoutLabel) each).getComponent();

                assertFalse(((org.traincontrol.gui.layout.LayoutLabel) each).isAccessoryHighlightOutstanding(), "the picture's"
                    + " next square at " + at.x + "," + at.y + " wears the yellow wash of a change");

                if (art.isSignal() || art.isSwitch()) accessories++;

                // A signal's pixels are the next claim's
                if (art.isSignal()) continue;

                java.awt.image.BufferedImage own = ownArt(each, block.getBackground());

                squares++;

                for (int y = 0; y < at.height; y++)
                {
                    for (int x = 0; x < at.width; x++)
                    {
                        java.awt.Point p = new java.awt.Point(at.x + x, at.y + y);

                        if (marked.contains(p)) continue;

                        assertEquals(new java.awt.Color(picture.getRGB(p.x, p.y)), new java.awt.Color(own.getRGB(x, y)),
                            "the picture's next square at " + at.x + "," + at.y + " is not drawn as it draws itself, at "
                            + x + "," + y);
                    }
                }
            }

            assertTrue(squares > 0, "precondition: the picture draws no next square that is no signal");
            assertTrue(accessories > 0, "precondition: the picture draws no signal or switch beside the station");

            return null;
        });

        StationDoors.close(window);
    }

    /**
     * A signal beside the station is drawn without color, as the editor draws its signals, so its green lamp is not
     * read as the station's arrows; at full strength, not faded (Adam: "Grey color is fine, just don't fade anything
     * out."): each of its pixels is its own art's brightness.  The station keeps its own color.
     *
     * MUTATION: paint the next squares as they draw themselves, with no `ImageUtil.inGray`, or with an alpha composite,
     * and this fails.
     */
    @Test(timeOut = 120000)
    public void testANeighborsSignalIsDrawnInGrayNotFaded() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "BottomMainA"));

        assertTrue(Components.onTheEventThread(() -> session.getGraph().getTiles()
            .get(square.beside(org.traincontrol.automationui.TilePorts.Side.E)).isSignal()),
            "precondition: the square east of the station is a signal");

        StationSettingsWindow window = StationDoors.open(panel, square);

        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        Components.onTheEventThread(() ->
        {
            Map<String, java.awt.Shape> marks = window.pictureMarksForTest();
            java.awt.image.BufferedImage picture = drawnOn(block);
            java.awt.geom.Area marked = marked(marks);

            java.awt.Rectangle at = marks.get("SQUARE.E").getBounds();
            java.awt.image.BufferedImage own = null;

            for (java.awt.Component each : ((java.awt.Container) block.getComponent(0)).getComponents())
            {
                if (each.getBounds().equals(at)) own = ownArt(each, block.getBackground());
            }

            assertNotNull(own, "precondition: the picture draws no signal east of the station");

            assertTrue(pixels(own, new java.awt.Rectangle(at.getSize()), COLORED) > 0, "precondition: the signal's own art"
                + " has no color");

            assertTrue(pixels(picture, marks.get("SQUARE").getBounds(), COLORED) > 0, "the station is drawn without color");

            int compared = 0;

            for (int y = 0; y < at.height; y++)
            {
                for (int x = 0; x < at.width; x++)
                {
                    if (marked.contains(at.x + x, at.y + y)) continue;

                    int drawn = picture.getRGB(at.x + x, at.y + y) & 0xffffff;
                    int mine = own.getRGB(x, y);
                    int light = ((mine >> 16 & 0xff) * 299 + (mine >> 8 & 0xff) * 587 + (mine & 0xff) * 114) / 1000;

                    compared++;

                    assertEquals(Integer.toHexString(drawn), Integer.toHexString(light * 0x010101), "the picture's signal at "
                        + x + "," + y + " is not its own art in gray at full strength");
                }
            }

            assertTrue(compared > at.width * at.height / 2, "precondition: only " + compared + " of the signal's pixels"
                + " lie clear of the marks");

            return null;
        });

        StationDoors.close(window);
    }

    /** Pixels with color in them: a lamp's red or green, the station's blue. */
    private static final java.util.function.IntPredicate COLORED = rgb -> Math.max(rgb >> 16 & 0xff,
        Math.max(rgb >> 8 & 0xff, rgb & 0xff)) - Math.min(rgb >> 16 & 0xff, Math.min(rgb >> 8 & 0xff, rgb & 0xff)) > 60;

    /** Where the picture's ways in and the next squares' arrows are drawn, with a margin: the rest is the squares' art. */
    private static java.awt.geom.Area marked(Map<String, java.awt.Shape> marks)
    {
        java.awt.geom.Area out = new java.awt.geom.Area();

        for (Map.Entry<String, java.awt.Shape> mark : marks.entrySet())
        {
            if (!mark.getKey().startsWith("IN.") && !mark.getKey().startsWith("NEXT.")) continue;

            out.add(new java.awt.geom.Area(mark.getValue()));
            out.add(new java.awt.geom.Area(new java.awt.BasicStroke(12).createStrokedShape(mark.getValue())));
        }

        return out;
    }

    /** A square of the picture as it draws itself, on this background. */
    private static java.awt.image.BufferedImage ownArt(java.awt.Component square, Color background)
    {
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(square.getWidth(), square.getHeight(),
            java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = out.createGraphics();

        g.setColor(background);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        square.paint(g);
        g.dispose();

        return out;
    }

    /**
     * A signal beside the station is drawn at rest, whatever it shows on the railway, as a sensor is (OB-485): the
     * picture shows the setup, and its squares hear of no change after it is built.
     *
     * MUTATION: have `LayoutLabel.ignoresState` leave a picture's signals and switches live again, and this fails.
     */
    @Test(timeOut = 180000)
    public void testANeighborsSignalIsDrawnAtRestWhateverItShows() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "BottomMainA"));

        org.traincontrol.base.Accessory signal = Components.onTheEventThread(() -> session.getGraph().getTiles()
            .get(square.beside(org.traincontrol.automationui.TilePorts.Side.E)).getAccessory());

        assertNotNull(signal, "precondition: the square east of the station is no signal");

        boolean was = signal.isSwitched();

        try
        {
            signal.setSwitched(false);

            java.awt.image.BufferedImage one = pictureOf(square);

            signal.setSwitched(true);

            java.awt.image.BufferedImage other = pictureOf(square);

            assertEquals(difference(one, other, 0), 0, "pixels of the picture that differ with the signal switched");
        }
        finally
        {
            signal.setSwitched(was);
        }
    }

    /**
     * The picture shows the setup, not the railway (OB-485): a station whose sensor is occupied is drawn exactly as it
     * is while free, while the main window's and the autonomy editor's tiles for that square still show it occupied.
     *
     * MUTATION: have `StationPicture.label` make its squares with `new LayoutLabel(art, block, SQUARE, main, false)`,
     * and this fails.
     */
    @Test(timeOut = 180000)
    public void testAnOccupiedSensorIsDrawnFreeInThePicture() throws Exception
    {
        TileKey square = aStation();

        org.traincontrol.base.LayoutDiagramComponent art = Components.onTheEventThread(() -> session.getGraph().getTiles().get(square));

        org.traincontrol.base.Feedback sensor = art.getFeedback();

        assertNotNull(sensor, "precondition: the station's square has no sensor");

        // The main window's own tile, registered for the sensor's changes as its grid registers it
        org.traincontrol.gui.layout.LayoutLabel onTheDiagram = Components.onTheEventThread(() ->
        {
            javax.swing.JPanel shown = new javax.swing.JPanel();

            shown.setVisible(true);

            org.traincontrol.gui.layout.LayoutLabel label = new org.traincontrol.gui.layout.LayoutLabel(art, shown, 30, ui, false);

            sensor.addTile(label);

            return label;
        });

        org.traincontrol.gui.layout.LayoutLabel inTheEditor = Components.onTheEventThread(() -> Components.find(editor,
            org.traincontrol.gui.layout.LayoutLabel.class, each -> each.getComponent() == art));

        assertNotNull(inTheEditor, "precondition: the editor draws no tile for the station");

        boolean was = sensor.isSet();

        try
        {
            sensor.setState(false);
            Components.drain(3);

            java.awt.image.BufferedImage free = pictureOf(square);
            Object diagramFree = drawnIcon(onTheDiagram);
            Object editorFree = drawnIcon(inTheEditor);

            sensor.setState(true);
            Components.drain(3);

            java.awt.image.BufferedImage occupied = pictureOf(square);

            assertFalse(drawnIcon(onTheDiagram) == diagramFree, "the main diagram's tile no longer shows the sensor occupied");

            assertFalse(drawnIcon(inTheEditor) == editorFree, "the autonomy editor's tile no longer shows the sensor occupied");

            assertEquals(occupied.getWidth() + "x" + occupied.getHeight(), free.getWidth() + "x" + free.getHeight(),
                "the picture's size");

            assertEquals(difference(free, occupied, 0), 0, "pixels of the picture that differ with the station's sensor"
                + " occupied");
        }
        finally
        {
            sensor.setState(was);
            Components.drain(3);
        }
    }

    /** The picture's block as Station Settings draws it, opened on this square and closed again. */
    private java.awt.image.BufferedImage pictureOf(TileKey square) throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, square);

        StationDoors.current(window);

        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        java.awt.image.BufferedImage out = Components.onTheEventThread(() -> drawnOn(block));

        StationDoors.close(window);

        return out;
    }

    private static Object drawnIcon(org.traincontrol.gui.layout.LayoutLabel label)
    {
        return Components.onTheEventThread(() -> label.getIcon() instanceof javax.swing.ImageIcon
            ? ((javax.swing.ImageIcon) label.getIcon()).getImage() : label.getIcon());
    }

    /**
     * A click on a mark changes what the form's control for it changes, and the table follows, at BottomMainA: the barred
     * way in from the east opens as May Arrive From East does; the arrow on the square west of it closes that way as that
     * square's right-click Trains May Depart does.
     *
     * MUTATION: have `nextSquare` toggle the arm opposite the one clicked, and this fails.
     */
    @Test(timeOut = 180000)
    public void testEachClickChangesWhatItsControlDoes() throws Exception
    {
        final org.traincontrol.automationui.TilePorts.Side east = org.traincontrol.automationui.TilePorts.Side.E;
        final org.traincontrol.automationui.TilePorts.Side westSide = org.traincontrol.automationui.TilePorts.Side.W;

        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "BottomMainA"));
        TileKey west = square.beside(westSide);

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertFalse(StationDoors.on(window, "station.arrive.E"), "precondition: arrivals from the east are closed");

        // The way in from the east
        clickOn(window, "IN.E");
        StationDoors.current(window);

        assertTrue(StationDoors.on(window, "station.arrive.E"), "the click did not tick May Arrive From East");
        assertFalse(Components.onTheEventThread(() -> session.stations().getBarredArrivals(square).contains(east)),
            "the setup still bars arrivals from the east");
        // Some trains rather than Yes, as BottomMainA has a Maximum train length (OB-440)
        assertEquals(Components.onTheEventThread(() -> window.drawnForTest(StandingRules.Row.SENT_HERE, "hand")).get("E"),
            StandingRules.Answer.SOME, "the table did not follow the way in");
        // Every side allowed now, so no way in is drawn, as on the track diagram (OB-494)
        assertEquals(waysInDrawn(window), set(), "the picture did not follow the way in");

        // The square to the west, its arrow at its own west side
        clickOn(window, "NEXT.W.W");
        StationDoors.current(window);

        assertEquals(Components.onTheEventThread(() ->
        {
            Map.Entry<org.traincontrol.automationui.TileGraph.RouteId, org.traincontrol.automationui.TilePorts.Route> only =
                session.directions().getRoutes(west).entrySet().iterator().next();

            org.traincontrol.automationui.TilePorts.Route road = only.getValue();

            org.traincontrol.automationui.TileGraph.Direction now = org.traincontrol.automationui.TileGraph.inForce(
                session.directions().directionAsDrawn(west, only.getKey()), road);

            return now == (road.getA() == east ? org.traincontrol.automationui.TileGraph.Direction.TOWARD_A
                : org.traincontrol.automationui.TileGraph.Direction.TOWARD_B);
        }), Boolean.TRUE, "the square west of the station does not now run eastward only");
        assertTrue(Components.onTheEventThread(window::pictureStateForTest).contains("NEIGHBOR.W " + west + ":false"),
            "the picture did not follow the next square: " + Components.onTheEventThread(window::pictureStateForTest));

        StationDoors.close(window);
    }

    /**
     * A next square that follows its run wears the run's way, though the track diagram draws that arrow on the run's
     * first square alone (MT-1061, Adam: "I would like to see the effective, computed arrows from he nearest tile with
     * arrows"): each of its arms open as trains may leave by it.
     *
     * MUTATION: have `StationPicture.show` take the next squares' marks from `staticAnnotations` again, and this fails.
     */
    @Test(timeOut = 180000)
    public void testANextSquareWearsItsRunsWayFromItsFirstSquare() throws Exception
    {
        TileKey[] found = aStationBesideAFollowingSquare();

        runAwayFrom(found[1], sideBetween(found[0], found[1]).opposite());

        assertNull(Components.onTheEventThread(() -> session.directions().staticAnnotations(java.util.Collections.singleton(found[1]), true,
            true).get(found[1])), "precondition: the diagram draws an arrow on the square that follows its run");

        StationSettingsWindow window = StationDoors.open(panel, found[0]);

        assertEquals(nextSquareState(window, found[1]), armsInForce(found[1]), "the picture does not wear the run's way");

        StationDoors.close(window);
    }

    /**
     * A click on such an inherited arrow sets the whole run, as the right-click menu does on any of its squares: its
     * tooltip reads true, the arm flips, the picture follows, and the run's first square draws the new way.  The run
     * starts one way away from the station, as a click that only narrowed it would pass with the square set alone.
     *
     * MUTATION: have `SetupDirections.setRunDirection` look the run up by its first square only again, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAClickOnAnInheritedArrowSetsTheRun() throws Exception
    {
        TileKey[] found = aStationBesideAFollowingSquare();

        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);
        String arm = "NEIGHBOR." + side.opposite() + " " + found[1] + ":";

        runAwayFrom(found[1], side.opposite());

        TileKey leader = Components.onTheEventThread(() -> session.directions().runLeaders().get(found[1]));
        RouteId road = onlyRoad(leader);
        Direction was = Components.onTheEventThread(() -> session.directions().directionAsDrawn(leader, road));

        StationSettingsWindow window = StationDoors.open(panel, found[0]);

        assertTrue(nextSquareState(window, found[1]).contains(arm + false), "precondition: the arrow at the station is not drawn shut");

        opensTheShutArrowAtTheStation(window, found);
        assertEquals(nextSquareState(window, found[1]), armsInForce(found[1]), "the picture and the square disagree");
        assertNotEquals(Components.onTheEventThread(() -> session.directions().directionAsDrawn(leader, road)), was,
            "the run's first square still draws the old way: the click set the square alone");

        StationDoors.close(window);
    }

    /**
     * Opened from the track diagram, a click that lets trains leave the station along its next square carries on past
     * the plain sensor at that run's end as the session's rule does (MT-1068), after a notice owned by Station
     * Settings, with every square past the run held lit on the track diagram while it asks and put out after; Carry
     * On sets them (D194).
     *
     * MUTATION: have `AutonomyEditorPanel.light` leave the track diagram's squares unlit, or have `nextSquare` pass
     * `offer` false, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAClickOnANextSquareCarriesOnAlongTheLine() throws Exception
    {
        closeTheEditor();

        TileKey[] found = aLineThatCarriesOn();
        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);
        org.json.JSONObject start = Components.onTheEventThread(() -> session.edits().snapshotSetup());
        Set<TileKey> further = Components.onTheEventThread(() ->
            session.directions().alongTheLine(found[1], onlyRoad(found[1]), Direction.BOTH).keySet());

        assertTrue(further.contains(found[2]), "precondition: opening the run carries on to nothing past the sensor");

        Map<TileKey, Set<String>> wanted = new LinkedHashMap<>();

        Components.onTheEventThread(() -> session.directions().setRunDirection(found[1], onlyRoad(found[1]), Direction.BOTH, true));
        for (TileKey each : further) wanted.put(each, armsInForce(each));
        Components.onTheEventThread(() -> session.edits().restoreSetup(start));

        StationSettingsWindow window = openedFromTheDiagramsMenu(found[0]);
        Set<TileKey> lit = new LinkedHashSet<>();

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("autosetup.ui.buttonCarryOn")))
            .looking(dialog ->
        {
            for (TileKey each : further)
            {
                if (ui.getDiagramTileRegistry().labelsFor(each).stream().anyMatch(label -> label.isFlashOutstanding()))
                {
                    lit.add(each);
                }
            }
        }))
        {
            clickOn(window, "NEXT." + side + "." + side);
            StationDoors.current(window);

            assertEquals(answering.questions().size(), 1, "the click did not ask about the squares past the run");
            assertSame(answering.questions().get(0).owner, window, "the notice is not owned by Station Settings");
        }

        assertEquals(lit, further, "the squares past the run were not lit on the track diagram while it asked");
        assertFalse(Components.onTheEventThread(() -> ui.getDiagramTileRegistry().labelsFor(found[2]).stream()
            .anyMatch(label -> label.isFlashOutstanding())), "the track diagram stayed lit after the notice");

        for (TileKey each : further)
        {
            assertEquals(armsInForce(each), wanted.get(each), each + " was set otherwise than the rule");
        }

        StationDoors.close(window);
    }

    /**
     * In the autonomy editor the picture's notice outlines the run and every square past it to change, and offers Carry
     * On, This Run Alone and Cancel: Cancel changes nothing, and This Run Alone sets the run and nothing past it (D194).
     *
     * MUTATION: have `EditorAnnotations.alongTheLine` answer This Run Alone as Carry On, and this fails.
     */
    @Test(timeOut = 180000)
    public void testThePicturesNoticeOffersThisRunAloneAndCancel() throws Exception
    {
        TileKey[] found = aLineThatCarriesOn();
        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);
        Set<TileKey> run = Components.onTheEventThread(() ->
            new LinkedHashSet<>(session.getGraph().runOf(found[1]).getTiles()));
        Set<TileKey> lit = new LinkedHashSet<>(run);
        lit.addAll(Components.onTheEventThread(() ->
            session.directions().alongTheLine(found[1], onlyRoad(found[1]), Direction.BOTH).keySet()));
        Map<TileKey, Set<String>> before = new LinkedHashMap<>();
        for (TileKey each : lit) before.put(each, armsInForce(each));

        StationSettingsWindow window = StationDoors.open(panel, found[0]);
        Set<TileKey> outlined = new LinkedHashSet<>();
        List<Answering.Question> asked = new java.util.ArrayList<>();

        for (String answer : new String[] {I18n.t("ui.cancel"), I18n.t("autosetup.ui.buttonThisRunAlone")})
        {
            try (Answering answering = Answering.start(message -> Answering.press(answer)).looking(dialog ->
            {
                for (TileKey each : lit) if (panel.isOutlined(each)) outlined.add(each);
            }))
            {
                clickOn(window, "NEXT." + side + "." + side);
                StationDoors.current(window);
                asked.addAll(answering.questions());
            }

            for (TileKey each : lit)
            {
                boolean set = answer.equals(I18n.t("autosetup.ui.buttonThisRunAlone")) && run.contains(each);
                assertEquals(!armsInForce(each).equals(before.get(each)), set, each + " changed or not after " + answer);
            }
        }

        assertEquals(asked.size(), 2, "the picture did not ask each time");
        assertEquals(asked.get(0).message, I18n.t("autosetup.ui.alongTheLine"), "the notice's words");
        assertEquals(asked.get(0).buttons, Arrays.asList(I18n.t("autosetup.ui.buttonCarryOn"),
            I18n.t("autosetup.ui.buttonThisRunAlone"), I18n.t("ui.cancel")), "the notice's answers");
        assertEquals(outlined, lit, "the squares to change were not all outlined in the editor while it asked");
        assertFalse(Components.onTheEventThread(() -> panel.isOutlined(found[2])), "the outline outlived the notice");

        StationDoors.close(window);
    }

    /**
     * A station with a following square whose run ends, away from the station, at a sensor that is no station with a
     * run past it, both runs set one way toward the station: {station, square, the square past the sensor, the sensor}.
     */
    private static TileKey[] aLineThatCarriesOn()
    {
        TileKey[] found = Components.onTheEventThread(() ->
        {
            org.traincontrol.automationui.TileGraph graph = session.getGraph();

            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (!PAGE.equals(each.getPage()) || !session.getStore().isStation(each)) continue;

                for (org.traincontrol.automationui.TilePorts.Side side : SIDES)
                {
                    org.traincontrol.automationui.TileGraph.Run run = graph.runOf(each.beside(side));

                    if (run == null || !touches(each, side) || !touches(each.beside(side), side.opposite())) continue;

                    TileKey far = each.equals(run.getStart()) ? run.getEnd()
                        : each.equals(run.getEnd()) ? run.getStart() : null;

                    if (far == null || far.equals(each) || session.getStore().isStation(far)
                        || !graph.getTiles().get(far).isFeedback()) continue;

                    for (org.traincontrol.automationui.TilePorts.Side out : SIDES)
                    {
                        TileKey past = far.beside(out);

                        if (graph.runOf(past) != null && graph.runOf(past) != run && touches(far, out)
                            && touches(past, out.opposite()))
                        {
                            return new TileKey[] {each, each.beside(side), past, far};
                        }
                    }
                }
            }

            throw new AssertionError("precondition: no station on " + PAGE + " whose next run ends at a plain sensor with"
                + " a run past it");
        });

        runAwayFrom(found[1], sideBetween(found[0], found[1]));
        Components.onTheEventThread(() ->
        {
            org.traincontrol.automationui.TilePorts.Route theirs = session.directions().getRoutes(found[2]).get(onlyRoad(found[2]));
            boolean aIsTheSensor = theirs.getA() == session.getGraph().sideTowardNeighbour(found[2], found[3]);

            return session.directions().setRunDirection(found[2], onlyRoad(found[2]),
                aIsTheSensor ? Direction.TOWARD_A : Direction.TOWARD_B);
        });

        return found;
    }

    private static final org.traincontrol.automationui.TilePorts.Side[] SIDES =
        org.traincontrol.automationui.TilePorts.Side.values();

    /**
     * From an open run, a click on either arm of a following square shuts that arm on the whole run: the square leaves
     * by the other, the picture agrees, and the run's first square is no longer open both ways, with no opposite-ways
     * warning.
     *
     * MUTATION: have `nextSquare` open the arm clicked instead of shutting it, and this fails.
     */
    @Test(timeOut = 180000)
    public void testNarrowingAnOpenRunFromAFollowingSquareSetsItTheWayClicked() throws Exception
    {
        TileKey[] found = aStationBesideAFollowingSquare();

        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);
        org.traincontrol.automationui.TilePorts.Side near = side.opposite();
        org.traincontrol.automationui.TilePorts.Side far = Components.onTheEventThread(() ->
            session.directions().getRoutes(found[1]).values().iterator().next().other(near));

        TileKey leader = Components.onTheEventThread(() -> session.directions().runLeaders().get(found[1]));
        RouteId road = onlyRoad(leader);

        for (org.traincontrol.automationui.TilePorts.Side clicked : new org.traincontrol.automationui.TilePorts.Side[] {near, far})
        {
            Components.onTheEventThread(() -> session.directions().setRunDirection(leader, road, Direction.BOTH));

            StationSettingsWindow window = StationDoors.open(panel, found[0]);

            assertEquals(armsInForce(found[1]), set("NEIGHBOR." + near + " " + found[1] + ":true",
                "NEIGHBOR." + far + " " + found[1] + ":true"), "precondition: open both ways");

            routedClick(window, "NEXT." + side + "." + clicked, null);
            StationDoors.current(window);

            org.traincontrol.automationui.TilePorts.Side other = clicked == near ? far : near;

            assertEquals(armsInForce(found[1]), set("NEIGHBOR." + clicked + " " + found[1] + ":false",
                "NEIGHBOR." + other + " " + found[1] + ":true"), "the following square is not set the way clicked (" + clicked
                + ")");
            assertEquals(nextSquareState(window, found[1]), armsInForce(found[1]), "the picture and the square disagree");
            assertNotEquals(Components.onTheEventThread(() -> session.directions().directionAsDrawn(leader, road)), Direction.BOTH,
                "the run's first square is still open both ways after " + clicked);
            assertFalse(pointsOppositeWays(), "the run points opposite ways after " + clicked);

            StationDoors.close(window);
        }
    }

    /**
     * A run pointing opposite ways, as a file or an older version can leave it, is drawn closed at its first square, so
     * a following square beside the station is shown closed too, and its tooltip says so; a click opens the arm clicked
     * on the whole run, and the warning goes.
     *
     * MUTATION: have `StationPicture.show` draw a following square by its own stored way, and this fails.
     */
    @Test(timeOut = 180000)
    public void testARunPointingOppositeWaysIsShownClosed() throws Exception
    {
        TileKey[] found = aStationBesideAFollowingSquare();

        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);

        opposeTheRun(found, true);

        assertTrue(pointsOppositeWays(), "precondition: the run does not point opposite ways");

        StationSettingsWindow window = StationDoors.open(panel, found[0]);

        assertEquals(nextSquareState(window, found[1]), set("NEIGHBOR." + side.opposite() + " " + found[1] + ":false",
            "NEIGHBOR." + side + " " + found[1] + ":false"),
            "the picture does not show the run closed, as the diagram draws it");

        opensTheShutArrowAtTheStation(window, found);
        assertFalse(pointsOppositeWays(), "the run still points opposite ways after the click");

        StationDoors.close(window);
    }

    /**
     * A run pointing opposite ways is drawn closed on both arms of a square beside the station, though that square's own
     * stored way leaves the station.  A click on the shut arm toward the station opens that arm alone: the far arm,
     * which the picture showed shut, stays shut.
     *
     * MUTATION: have `nextSquare` start from the square's stored arms on a run drawn closed, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAClickOnAShutArmOfAnOppositeWaysRunOpensThatArmAlone() throws Exception
    {
        TileKey[] found = aStationBesideAFollowingSquare();
        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);

        opposeTheRun(found, false);

        assertTrue(pointsOppositeWays(), "precondition: the run does not point opposite ways");

        StationSettingsWindow window = StationDoors.open(panel, found[0]);

        opensTheShutArrowAtTheStation(window, found);
        assertTrue(nextSquareState(window, found[1]).contains("NEIGHBOR." + side + " " + found[1] + ":false"),
            "the click opened the far arm too, which the picture showed shut: " + nextSquareState(window, found[1]));

        StationDoors.close(window);
    }

    /**
     * The moment a run starts, before the window has read it, a hover on a following square's arrow already says nothing
     * can be changed.
     *
     * MUTATION: have `pictureClick` read the window's cached hold again, and this fails.
     */
    @Test(timeOut = 180000)
    public void testThePictureKnowsARunHasStartedAtOnce() throws Exception
    {
        TileKey[] found = aStationBesideAFollowingSquare();
        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);

        final Reflect.RunField staging = Reflect.runField("stagingFlowActive");

        StationSettingsWindow window = StationDoors.open(panel, found[0]);
        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        Components.settle();

        try
        {
            String tip = Components.onTheEventThread(() ->
            {
                staging.set(ui, true);

                double[] middle = middleOf(window.pictureMarksForTest().get("NEXT." + side + "." + side.opposite()));

                return block.getToolTipText(new java.awt.event.MouseEvent(block, java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0,
                    (int) Math.round(middle[0]), (int) Math.round(middle[1]), 0, false));
            });

            assertTrue(tip.contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)),
                "the tooltip offers the edit as a run starts: " + tip);
        }
        finally
        {
            Components.onTheEventThread(() -> { staging.set(ui, false); return null; });

            StationDoors.close(window);
        }
    }

    /**
     * A click on a following square's arrow in the turn a run begins, before the window has read it, changes neither
     * the run's way nor the setup (MT-1068).
     *
     * MUTATION: have `pictureClick` press whatever `whyHeld` says and `actAlone` run its door without `refused()`, and
     * this fails.
     */
    @Test(timeOut = 180000)
    public void testAClickOnAFollowingSquaresArrowAsARunBeginsChangesNothing() throws Exception
    {
        TileKey[] found = aStationBesideAFollowingSquare();
        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);
        TileKey leader = Components.onTheEventThread(() -> session.directions().runLeaders().get(found[1]));
        RouteId road = onlyRoad(leader);

        Components.onTheEventThread(() -> session.directions().setRunDirection(leader, road, Direction.BOTH));

        final Reflect.RunField staging = Reflect.runField("stagingFlowActive");

        StationSettingsWindow window = StationDoors.open(panel, found[0]);
        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        Components.settle();

        Set<String> before = armsInForce(found[1]);
        String setupBefore = setup();

        try (Answering answering = Answering.start(message -> null))
        {
            // Pressed, released and clicked in the one event-thread turn the run starts in
            Components.onTheEventThread(() ->
            {
                staging.set(ui, true);

                double[] middle = middleOf(window.pictureMarksForTest().get("NEXT." + side + "." + side.opposite()));
                java.awt.Point at = javax.swing.SwingUtilities.convertPoint(block, (int) Math.round(middle[0]),
                    (int) Math.round(middle[1]), window);

                click(window, at);

                return null;
            });

            Components.settle();

            assertEquals(armsInForce(found[1]), before, "a click as a run began changed the run's direction");
            assertEquals(setup(), setupBefore, "a click as a run began changed the setup");
        }
        finally
        {
            Components.onTheEventThread(() -> { staging.set(ui, false); return null; });

            StationDoors.close(window);
        }
    }

    /** Sets the square beside the station one way, toward the station or away, and its run's first square the other. */
    private static void opposeTheRun(TileKey[] found, boolean towardStation)
    {
        TileKey leader = Components.onTheEventThread(() -> session.directions().runLeaders().get(found[1]));
        RouteId road = onlyRoad(leader);
        org.traincontrol.automationui.TilePorts.Side near = sideBetween(found[0], found[1]).opposite();

        for (Direction first : new Direction[] {Direction.TOWARD_A, Direction.TOWARD_B})
        {
            Components.onTheEventThread(() ->
            {
                session.directions().setRunDirection(leader, road, Direction.BOTH);

                boolean aIsNear = session.directions().getRoutes(found[1]).values().iterator().next().getA() == near;

                session.directions().setDirection(found[1], onlyRoad(found[1]), aIsNear == towardStation ? Direction.TOWARD_A : Direction.TOWARD_B);
                session.directions().setDirection(leader, road, first);

                return null;
            });

            if (pointsOppositeWays()) return;
        }
    }

    /** Clicks a following square's arrow at the station, drawn shut: its tooltip says so, and the click opens it. */
    private static void opensTheShutArrowAtTheStation(StationSettingsWindow window, TileKey[] found) throws Exception
    {
        org.traincontrol.automationui.TilePorts.Side side = sideBetween(found[0], found[1]);

        String[] hover = new String[3];

        routedClick(window, "NEXT." + side + "." + side.opposite(), hover);
        StationDoors.current(window);

        assertTrue(hover[2].contains(I18n.f("autosetup.ui.stationPicMeansNextShut", "")), "the tooltip does not say the"
            + " arrow is shut: " + hover[2]);
        assertTrue(nextSquareState(window, found[1]).contains("NEIGHBOR." + side.opposite() + " " + found[1] + ":true"),
            "the click did not open the arm clicked: " + nextSquareState(window, found[1]));
    }

    private static boolean pointsOppositeWays()
    {
        return Components.onTheEventThread(() -> session.checks().check().stream().anyMatch(finding ->
            org.traincontrol.automationui.AutonomyChecks.RUN_POINTS_OPPOSITE_WAYS.equals(finding.getMessageKey())));
    }

    /** A station on the page with a square that follows its run beside it, their tracks meeting: {station, square}. */
    private static TileKey[] aStationBesideAFollowingSquare()
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (!PAGE.equals(each.getPage()) || !session.getStore().isStation(each)) continue;

                for (org.traincontrol.automationui.TilePorts.Side side : org.traincontrol.automationui.TilePorts.Side.values())
                {
                    TileKey beside = each.beside(side);

                    if (session.directions().followsItsRun(beside) && touches(each, side) && touches(beside, side.opposite()))
                    {
                        return new TileKey[] {each, beside};
                    }
                }
            }

            throw new AssertionError("precondition: no station on " + PAGE + " beside a square that follows its run");
        });
    }

    private static boolean touches(TileKey square, org.traincontrol.automationui.TilePorts.Side side)
    {
        return session.directions().getRoutes(square).values().stream().anyMatch(road -> road.getA() == side || road.getB() == side);
    }

    private static org.traincontrol.automationui.TilePorts.Side sideBetween(TileKey station, TileKey square)
    {
        for (org.traincontrol.automationui.TilePorts.Side side : org.traincontrol.automationui.TilePorts.Side.values())
        {
            if (station.beside(side).equals(square)) return side;
        }

        throw new AssertionError(square + " is not beside " + station);
    }

    /** Sets a square's run one way through its first square, the way that shuts the square's arm at `arm`. */
    private static void runAwayFrom(TileKey square, org.traincontrol.automationui.TilePorts.Side arm)
    {
        Components.onTheEventThread(() ->
        {
            TileKey leader = session.directions().runLeaders().get(square);

            for (Direction way : new Direction[] {Direction.TOWARD_A, Direction.TOWARD_B})
            {
                session.directions().setRunDirection(leader, session.directions().getRoutes(leader).keySet().iterator().next(), way);

                if (armsInForce(square).contains("NEIGHBOR." + arm + " " + square + ":false")
                    && armsInForce(square).contains("NEIGHBOR." + arm.opposite() + " " + square + ":true")) return null;
            }

            throw new AssertionError("precondition: the run of " + square + " cannot be set one way away from " + arm);
        });
    }

    /** The picture's marks on one next square, as `pictureStateForTest` words them. */
    private static Set<String> nextSquareState(StationSettingsWindow window, TileKey square)
    {
        Set<String> out = new java.util.TreeSet<>();

        for (String each : Components.onTheEventThread(window::pictureStateForTest))
        {
            if (each.startsWith("NEIGHBOR.") && each.contains(" " + square + ":")) out.add(each);
        }

        return out;
    }

    /** Each arm of a square with whether trains may leave by it, as Station Settings' click asks, in the same words. */
    private static Set<String> armsInForce(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            Set<String> out = new java.util.TreeSet<>();

            Map<RouteId, org.traincontrol.automationui.TilePorts.Route> routes = session.directions().getRoutes(square);
            List<org.traincontrol.automationui.TilePorts.Side> arms = org.traincontrol.automationui.TileGraph.armsOf(
                routes.values());

            int mask = session.getGraph().armMask(square, routes, arms);

            for (int i = 0; i < arms.size(); i++) out.add("NEIGHBOR." + arms.get(i) + " " + square + ":" + ((mask & 1 << i) != 0));

            return out;
        });
    }

    /**
     * The picture draws the ways in by the track diagram's rule (OB-494): at BottomMainA, with arrivals from the east
     * barred, a way in at each of its two sides; with May Arrive From East ticked, so every side is allowed, none, as
     * the diagram then draws none; unticked again, both back.
     *
     * MUTATION: have `StationPicture.wayIn` ask `arrivalMarks` for every arrival side however few are barred, and this
     * fails.
     */
    @Test(timeOut = 180000)
    public void testAStationAllowingEverySideWearsNoWaysIn() throws Exception
    {
        TileKey square = Components.onTheEventThread(() -> support.AskingWindows.stationNamed(session, "BottomMainA"));

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertFalse(StationDoors.on(window, "station.arrive.E"), "precondition: arrivals from the east are closed");
        assertEquals(waysInDrawn(window), set("E", "W"), "with the east barred, the picture's ways in");

        StationDoors.press(window, "station.arrive.E");
        StationDoors.current(window);

        assertTrue(Components.onTheEventThread(() -> session.stations().getBarredArrivals(square).isEmpty()),
            "precondition: the setup still bars a side");
        assertEquals(Components.onTheEventThread(() -> session.directions().staticAnnotations(java.util.Collections.singleton(square),
            true, true).get(square).getArrivals()), java.util.Collections.emptyList(),
            "precondition: the track diagram draws an arrival mark on a station allowing every side");
        assertEquals(waysInDrawn(window), set(), "a station allowing every side wears ways in - Adam: \"No arrows should"
            + " be shown if all is allowed.\"");

        StationDoors.press(window, "station.arrive.E");
        StationDoors.current(window);

        assertEquals(waysInDrawn(window), set("E", "W"), "barred again, the picture's ways in");

        StationDoors.close(window);
    }

    /**
     * The Advanced heading wears a * while a setting under it is not its default, and says so when hovered (FR-226;
     * Adam: "If any advanced settings are set, add a * next to it so the users know to look there."): a plain station's
     * reads Advanced; a priority or a speed typed, Blacklist pressed, or a square made to stop it from another door each
     * star it as it is set, and each put back clears it.
     *
     * MUTATION: leave the speed out of `altered` in `StationSettingsForm.fill`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAdvancedWearsAStarWhileASettingUnderItIsSet() throws Exception
    {
        // A station with nothing under Advanced set: no priority, speed, list in force or Unavailable while
        TileKey square = stationsOn(PAGE).stream().filter(each -> Components.onTheEventThread(() ->
            session.stations().getPointProperty(each, "priority") == null && session.stations().getPointProperty(each, "speedMultiplier") == null
            && session.stations().getWhichTrains(each) == WhichTrains.ALL && session.getStore().getBlockingPoints(each).isEmpty()))
            .findFirst().orElseThrow(() -> new AssertionError("precondition: every station has a setting under Advanced"));
        TileKey other = stationsOn(PAGE).stream().filter(each -> !each.equals(square)).findFirst().get();
        String train = model.getLocList().get(0);

        Components.onTheEventThread(() ->
        {
            // A list on file, so Blacklist sets it without asking for one
            session.stations().setTrainList(square, java.util.Collections.singletonList(train));

            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        assertAdvanced(window, false, "a plain station");

        StationDoors.typeAndEnter(window, "station.priority", "4");
        assertAdvanced(window, true, "a priority typed");
        StationDoors.typeAndEnter(window, "station.priority", "0");
        assertAdvanced(window, false, "the priority put back");

        StationDoors.typeAndEnter(window, "station.speed", "80");
        assertAdvanced(window, true, "a speed typed");
        StationDoors.typeAndEnter(window, "station.speed", "100");
        assertAdvanced(window, false, "the speed put back");

        StationDoors.press(window, "station.whichBlack");
        StationDoors.current(window);
        assertAdvanced(window, true, "Blacklist pressed");
        StationDoors.press(window, "station.whichAll");
        StationDoors.current(window);
        assertAdvanced(window, false, "All trains pressed again");

        for (List<TileKey> blockers : java.util.Arrays.asList(java.util.Collections.singletonList(other),
            java.util.Collections.<TileKey>emptyList()))
        {
            Components.onTheEventThread(() ->
            {
                session.getStore().setBlockingPoints(square, blockers);
                panel.refresh();

                return null;
            });

            Components.settle();
            StationDoors.current(window);
            assertAdvanced(window, !blockers.isEmpty(), "Unavailable while set to " + blockers);
        }

        StationDoors.close(window);
    }

    /** The Advanced heading reads Advanced with a * and its tooltip, or plain with none. */
    private static void assertAdvanced(StationSettingsWindow window, boolean starred, String what) throws Exception
    {
        AbstractButton heading = StationDoors.part(window, "station.advanced", AbstractButton.class);
        String plain = I18n.t("autosetup.ui.stationSectionAdvanced");

        assertEquals(Components.onTheEventThread(heading::getText), starred ? plain + " *" : plain, what + ": the heading");
        assertEquals(Components.onTheEventThread(heading::getToolTipText), starred
            ? TooltipText.wrapped(I18n.t("autosetup.ui.stationAdvancedSet")) : null, what + ": the heading's tooltip");
    }

    /** The sides the picture draws a station's way in at, open or shut. */
    private static Set<String> waysInDrawn(StationSettingsWindow window) throws Exception
    {
        Set<String> sides = new java.util.TreeSet<>();

        for (String mark : Components.onTheEventThread(window::pictureStateForTest))
        {
            if (mark.startsWith("IN.")) sides.add(mark.substring(3, 4));
        }

        return sides;
    }

    /**
     * On every station of the page each side's way in stands beside that side's axis, pointing in, off the axis and the
     * station's art (Adam: "the yellow/grey egress arrows should be offset from the station"); inside the station's
     * square and clear of every next square.  A curve keeps its ways in each plainly nearer its own side (Adam: "I7 put
     * the arrows elsewhere just for the popup").
     *
     * MUTATION: draw a straight side's way in on the axis again (`apartChevron` without `ALONGSIDE`), or a quarter square
     * along the edge, where the diagram puts its arrival chevrons, and this fails.
     */
    @Test(timeOut = 300000)
    public void testTheMarksOfASideLineUp() throws Exception
    {
        List<TileKey> stations = stationsOn(PAGE);

        List<String> wrong = new java.util.ArrayList<>();

        int sides = 0;

        for (TileKey square : stations)
        {
            // One side barred, so every way in is drawn (OB-494)
            Components.onTheEventThread(() ->
            {
                if (!session.stations().arrivalSides(square).isEmpty())
                {
                    session.stations().setBarredArrivals(square, java.util.EnumSet.of(session.stations().arrivalSides(square).get(0)));
                }

                return null;
            });

            StationSettingsWindow window = StationDoors.open(panel, square);

            Map<String, java.awt.Shape> marks = Components.onTheEventThread(window::pictureMarksForTest);

            java.awt.Rectangle at = (java.awt.Rectangle) marks.get("SQUARE");

            java.awt.Rectangle inside = new java.awt.Rectangle(at);

            inside.grow(1, 1);

            boolean bent = Components.onTheEventThread(() -> isCurve(square));

            for (String side : new String[] {"N", "E", "S", "W"})
            {
                java.awt.geom.Line2D axis = (java.awt.geom.Line2D) marks.get("AXIS." + side);

                if (axis == null || !marks.containsKey("IN." + side)) continue;

                sides++;

                for (String kind : new String[] {"IN."})
                {
                    java.awt.Shape mark = marks.get(kind + side);

                    if (mark == null) continue;

                    double[] middle = middleOf(mark);

                    double off = axis.ptLineDist(middle[0], middle[1]);

                    // "I7 put the arrows elsewhere just for the popup": a curve's two ways in leave the axis, kept by their own edge
                    if (kind.equals("IN.") && bent)
                    {
                        double[] own = edgeMiddle(at, side);
                        double ownGap = Math.hypot(middle[0] - own[0], middle[1] - own[1]);

                        for (String other : new String[] {"N", "E", "S", "W"})
                        {
                            double[] there = edgeMiddle(at, other);

                            if (!other.equals(side) && Math.hypot(middle[0] - there[0], middle[1] - there[1]) <= ownGap)
                            {
                                wrong.add(square + " IN." + side + " is not plainly near its own side");
                            }
                        }
                    }
                    else if (off < 12.0) wrong.add(square + " IN." + side + " sits " + off + " from the axis, on the station");

                    if (!inside.contains(mark.getBounds2D())) wrong.add(square + " " + kind + side + " leaves the station's square");

                    for (Map.Entry<String, java.awt.Shape> next : marks.entrySet())
                    {
                        if (next.getKey().startsWith("SQUARE.") && next.getValue().intersects(mark.getBounds2D()))
                        {
                            wrong.add(square + " " + kind + side + " is over " + next.getKey());
                        }
                    }
                }
            }

            StationDoors.close(window);
        }

        assertTrue(sides >= 20, "precondition: only " + sides + " sides were looked at");

        assertTrue(wrong.isEmpty(), "ways in on their axis or off their square: " + wrong);
    }

    /** Whether the station is a curve. */
    private static boolean isCurve(TileKey square)
    {
        for (org.traincontrol.automationui.TilePorts.Route road : session.directions().getRoutes(square).values())
        {
            if (road.getA().opposite() != road.getB() && road.getA() != road.getB()) return true;
        }

        return false;
    }

    private static double[] edgeMiddle(java.awt.Rectangle at, String side)
    {
        switch (side)
        {
            case "N": return new double[] {at.getCenterX(), at.y};
            case "S": return new double[] {at.getCenterX(), at.y + at.height};
            case "E": return new double[] {at.x + at.width, at.getCenterY()};
            default: return new double[] {at.x, at.getCenterY()};
        }
    }

    /**
     * Every mark of every station on every page is pressed by a click at its middle, though on a curve two marks lie
     * close.  Nothing is let off, the two ways in of a curve included.
     *
     * MUTATION: have `StationPicture.Mark.hit` test the shape's bounds grown by 3 pixels, taking the first mark that
     * holds the point, or put `apartChevron`'s chevron back on the chord, and this fails.
     */
    @Test(timeOut = 300000)
    public void testEveryMarkIsPressedByAClickAtItsMiddle() throws Exception
    {
        List<String> wrong = new java.util.ArrayList<>();
        int[] marks = {0};

        eachStation(square -> true, (square, window) ->
            marks[0] += Components.onTheEventThread(() -> pressedWrong(window, wrong)));

        assertTrue(marks[0] > 100, "precondition: only " + marks[0] + " marks were clicked");

        assertTrue(wrong.isEmpty(), "a click at a mark's middle presses another: " + wrong);
    }

    /**
     * A real click, routed through the window as AWT routes one, presses every mark of the curved stations and of a
     * straight one (or is refused with the reason its tooltip gives), and hovering shows the mark's own tooltip: the station art under the marks never takes the pointer.
     *
     * MUTATION: have `StationPicture.label` add each art label to `block` instead of the hidden `art` panel, and this
     * fails (the click lands on the LayoutLabel).
     */
    @Test(timeOut = 600000)
    public void testARoutedClickPressesEveryMarkAndHoverShowsItsTip() throws Exception
    {
        // So every station with two ways in wears them (OB-494)
        barOneSideOfEach();

        List<String> wrong = new java.util.ArrayList<>();
        int[] done = {0, 0, 0};

        eachStation(square -> isCurved(square) || "BottomMainA".equals(
            Components.onTheEventThread(() -> session.getStore().getPointName(square))), (square, window) ->
        {
            String name = String.valueOf(Components.onTheEventThread(() -> session.getStore().getPointName(square)));

            List<String> keys = new java.util.ArrayList<>(Components.onTheEventThread(() -> window.pictureMarksForTest().keySet()));

            keys.removeIf(key -> key.startsWith("SQUARE") || key.startsWith("AXIS"));

            if (isCurved(square)) done[0]++;

            for (String key : keys)
            {
                // A press that leaves every side allowed takes the ways in away (OB-494)
                if (!Components.onTheEventThread(() -> window.pictureMarksForTest().containsKey(key))) continue;

                Set<String> before = Components.onTheEventThread(window::pictureStateForTest);
                String setupBefore = setup();

                String[] hover = new String[3];

                routedClick(window, key, hover);
                StationDoors.current(window);

                if (!"block".equals(hover[0])) wrong.add(name + " " + key + ": the pointer is over " + hover[0]);
                else if (hover[2] == null || !hover[2].equals(hover[1])) wrong.add(name + " " + key + ": the tooltip is " + hover[1]);

                if (!before.equals(Components.onTheEventThread(window::pictureStateForTest)) || !setupBefore.equals(setup())) done[2]++;
                else if (!refusal(hover[2], key))
                {
                    wrong.add(name + " " + key + ": the click changed nothing, the tip says " + hover[2]);
                }

                done[1]++;
            }
        });

        assertTrue(done[0] >= 3, "precondition: only " + done[0] + " curved stations were found");
        assertTrue(done[1] >= 15, "precondition: only " + done[1] + " marks were pressed");
        assertTrue(done[2] > 10, "precondition: only " + done[2] + " presses changed anything");

        assertTrue(wrong.isEmpty(), "a routed click or hover missed its mark: " + wrong);
    }

    /** The pixel counts of the bright green blobs of a picture: the arrows' fill, which their dark outline sets apart. */
    private static List<Integer> greenAreas(BufferedImage img)
    {
        List<Integer> out = new java.util.ArrayList<>();
        boolean[][] seen = new boolean[img.getWidth()][img.getHeight()];

        for (int x = 0; x < img.getWidth(); x++)
        {
            for (int y = 0; y < img.getHeight(); y++)
            {
                if (seen[x][y] || !isArrowGreen(img.getRGB(x, y))) continue;

                int n = 0;
                java.util.ArrayDeque<int[]> todo = new java.util.ArrayDeque<>();

                todo.add(new int[] {x, y});
                seen[x][y] = true;

                while (!todo.isEmpty())
                {
                    int[] at = todo.poll();

                    n++;

                    for (int side = 0; side < 4; side++)
                    {
                        int nx = at[0] + (side < 2 ? 2 * side - 1 : 0);
                        int ny = at[1] + (side < 2 ? 0 : 2 * side - 5);

                        if (nx >= 0 && ny >= 0 && nx < img.getWidth() && ny < img.getHeight() && !seen[nx][ny]
                            && isArrowGreen(img.getRGB(nx, ny)))
                        {
                            seen[nx][ny] = true;
                            todo.add(new int[] {nx, ny});
                        }
                    }
                }

                if (n >= 30) out.add(n);
            }
        }

        return out;
    }

    private static boolean isArrowGreen(int rgb)
    {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;

        return g > 150 && r < 130 && b < 150 && g - r > 60;
    }

    /**
     * On a straight station every green arrow, the next squares', has one size as painted.  On a curved one the
     * station's icon is whole: its blue circle is at least 20 pixels across and 250 pixels of it show.
     *
     * MUTATION: in `StationPicture.show` pass `0.6f` for a curved station's icon, and this fails.
     */
    @Test(timeOut = 600000)
    public void testAStraightStationsArrowsAreOneSizeAndACurvedStationKeepsItsIcon() throws Exception
    {
        int[] done = {0, 0};
        int[] compared = {0};
        List<String> wrong = new java.util.ArrayList<>();

        eachStation(square -> isCurved(square) ? done[0] < 3 : done[1] < 3, (square, window) ->
        {
            boolean curved = isCurved(square);

            if (curved) done[0]++;
            else done[1]++;

            JComponent block = StationDoors.part(window, "station.picture.ways", JComponent.class);
            Map<String, java.awt.Shape> marks = Components.onTheEventThread(window::pictureMarksForTest);

            BufferedImage img = new BufferedImage(block.getWidth(), block.getHeight(), BufferedImage.TYPE_INT_RGB);

            Components.onTheEventThread(() ->
            {
                java.awt.Graphics2D g = img.createGraphics();

                g.setColor(Color.WHITE);
                g.fillRect(0, 0, img.getWidth(), img.getHeight());
                block.paint(g);
                g.dispose();

                return null;
            });

            // As painted, on a straight station every green arrow has the same area
            List<Integer> areas = greenAreas(img);

            if (!curved && areas.size() >= 2) compared[0]++;

            if (!curved && areas.size() >= 2 && java.util.Collections.max(areas) > 1.3 * java.util.Collections.min(areas))
            {
                wrong.add(square + ": green arrows of " + areas + " pixels");
            }

            if (!curved) return;

            java.awt.Rectangle at = (java.awt.Rectangle) marks.get("SQUARE");
            int left = Integer.MAX_VALUE;
            int right = -1;
            int blue = 0;

            for (int y = at.y; y < at.y + at.height; y++)
            {
                for (int x = at.x; x < at.x + at.width; x++)
                {
                    int rgb = img.getRGB(x, y);

                    if ((rgb & 0xff) > 120 && ((rgb >> 16) & 0xff) < 60 && ((rgb >> 8) & 0xff) < 60)
                    {
                        left = Math.min(left, x);
                        right = Math.max(right, x);
                        blue++;
                    }
                }
            }

            if (right < 0) wrong.add(square + ": no blue circle painted");
            else if (right - left + 1 < 20 || blue < 250)
            {
                wrong.add(square + ": the circle is " + (right - left + 1) + " px across, " + blue + " px showing");
            }
        });

        assertTrue(done[0] >= 3 && done[1] >= 2, "precondition: " + done[0] + " curved and " + done[1] + " straight stations");
        assertTrue(compared[0] >= 2, "precondition: only " + compared[0] + " straight pictures with two green arrows");
        assertTrue(wrong.isEmpty(), "arrows or icon off: " + wrong);
    }

    /** Whether a mark's tooltip gives the reason its click can change nothing. */
    private static boolean refusal(String tip, String key)
    {
        List<String> reasons = new java.util.ArrayList<>(Arrays.asList(I18n.t("autosetup.ui.stationPicInKept"),
            I18n.t("autosetup.ui.stationPicCannot")));

        // A mark at a side: the station's own ("DEPART") has none
        if (key.contains(".")) reasons.add(I18n.f("autosetup.ui.hintOneWayIn",
            I18n.t("autosetup.ui.side" + key.substring(key.length() - 1))));

        for (String reason : reasons)
        {
            if (tip != null && tip.contains(reason)) return true;
        }

        return false;
    }

    /** What a claim does with one station's open window. */
    private interface Visit
    {
        void at(TileKey square, StationSettingsWindow window) throws Exception;
    }

    /** Opens Station Settings on each station of the railway that `which` takes, hands it to `visit`, and closes it. */
    private void eachStation(java.util.function.Predicate<TileKey> which, Visit visit) throws Exception
    {
        Set<String> pages = Components.onTheEventThread(() ->
        {
            Set<String> out = new java.util.TreeSet<>();

            for (TileKey each : session.getReducer().getPoints().keySet()) out.add(each.getPage());

            return out;
        });

        for (String page : pages)
        {
            LayoutEditor on = PAGE.equals(page) ? editor : frozen.editorOn(page);

            AutonomyEditorPanel onPanel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(on));

            try
            {
                for (TileKey square : stationsOn(page))
                {
                    if (!which.test(square)) continue;

                    StationSettingsWindow window = StationDoors.open(onPanel, square);

                    visit.at(square, window);

                    StationDoors.close(window);
                }
            }
            finally
            {
                if (on != editor) support.FrozenEditor.dispose(on);
            }
        }
    }

    /** Each of the window's marks asked what a click at its middle presses; one line in `wrong` per other answer. */
    private static int pressedWrong(StationSettingsWindow window, List<String> wrong)
    {
        int asked = 0;

        Map<String, java.awt.Shape> marks = new LinkedHashMap<>(window.pictureMarksForTest());

        marks.keySet().removeIf(key -> key.startsWith("SQUARE") || key.startsWith("AXIS"));

        List<String> keys = new java.util.ArrayList<>(marks.keySet());

        for (int i = 0; i < keys.size(); i++)
        {
            for (int j = i + 1; j < keys.size(); j++)
            {
                java.awt.geom.Area both = new java.awt.geom.Area(marks.get(keys.get(i)));

                both.intersect(new java.awt.geom.Area(marks.get(keys.get(j))));

                if (!both.isEmpty()) wrong.add(window.squareForTest() + " " + keys.get(i) + " overlaps " + keys.get(j));
            }
        }

        for (Map.Entry<String, java.awt.Shape> each : marks.entrySet())
        {
            double[] middle = middleOf(each.getValue());

            String pressed = window.pictureMarkAtForTest(new java.awt.Point((int) Math.round(middle[0]),
                (int) Math.round(middle[1])));

            if (!each.getKey().equals(pressed)) wrong.add(window.squareForTest() + " " + each.getKey() + " presses " + pressed);

            asked++;
        }

        return asked;
    }

    /** The diagram's colors, as 0xRRGGBB: a way out, a shut one, a way in, and a tested path's two lines. */
    private static final int ONE_WAY_GREEN = 0x46cd5a;
    private static final int CLOSED_RED = 0xc80000;
    private static final int ARRIVAL_YELLOW = 0xffcd00;
    private static final int TRACE_YELLOW = 0xffd600;
    private static final int TRACE_ORANGE = 0xff9628;

    /** The open ways in the picture's station shows. */
    private static void assertWays(StationSettingsWindow window, Set<String> in) throws Exception
    {
        assertEquals(Components.onTheEventThread(window::pictureWaysInForTest), in, "the ways in");
    }

    /** The sides of the picture's station square that pixels of exactly this color lie nearest to. */
    private static Set<String> sidesDrawnIn(StationSettingsWindow window, int color) throws Exception
    {
        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        return Components.onTheEventThread(() ->
            sidesIn(drawnOn(block), (java.awt.Rectangle) window.pictureMarksForTest().get("SQUARE"), color));
    }

    /** The sides of a square of an image that pixels of exactly this color lie nearest to. */
    private static Set<String> sidesIn(java.awt.image.BufferedImage image, java.awt.Rectangle at, int color)
    {
        Set<String> out = new java.util.TreeSet<>();

        for (int y = at.y; y < at.y + at.height; y++)
        {
            for (int x = at.x; x < at.x + at.width; x++)
            {
                if ((image.getRGB(x, y) & 0xffffff) != color) continue;

                int[] to = {y - at.y, at.x + at.width - 1 - x, at.y + at.height - 1 - y, x - at.x};

                int nearest = 0;

                for (int i = 1; i < 4; i++) if (to[i] < to[nearest]) nearest = i;

                out.add(new String[] {"N", "E", "S", "W"}[nearest]);
            }
        }

        return out;
    }

    /** A strongly red pixel, as a signal's lamp is and no arrow of a next square is. */
    private static final java.util.function.IntPredicate RED = rgb ->
        (rgb >> 16 & 0xff) > 150 && (rgb >> 16 & 0xff) - (rgb >> 8 & 0xff) > 70 && (rgb >> 16 & 0xff) - (rgb & 0xff) > 70;

    /** How many pixels of an image inside this rectangle are of this kind, read as 0xRRGGBB. */
    private static int pixels(java.awt.image.BufferedImage image, java.awt.Rectangle within,
        java.util.function.IntPredicate kind)
    {
        int found = 0;

        for (int y = within.y; y < within.y + within.height; y++)
        {
            for (int x = within.x; x < within.x + within.width; x++)
            {
                if (kind.test(image.getRGB(x, y) & 0xffffff)) found++;
            }
        }

        return found;
    }

    /** The stations of one page of the frozen railway. */
    private static List<TileKey> stationsOn(String page)
    {
        return Components.onTheEventThread(() ->
        {
            List<TileKey> out = new java.util.ArrayList<>();

            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (page.equals(each.getPage()) && session.getStore().isStation(each)) out.add(each);
            }

            return out;
        });
    }

    /** The middle of a mark's corners, which lies on a symmetric mark's axis. */
    private static double[] middleOf(java.awt.Shape shape)
    {
        double x = 0;
        double y = 0;
        int n = 0;

        double[] at = new double[6];

        for (java.awt.geom.PathIterator each = shape.getPathIterator(null); !each.isDone(); each.next())
        {
            int kind = each.currentSegment(at);

            // A curved outline (a next square's round mark) has no corners to average: its middle is its box's
            if (kind == java.awt.geom.PathIterator.SEG_CUBICTO || kind == java.awt.geom.PathIterator.SEG_QUADTO)
            {
                return new double[] {shape.getBounds2D().getCenterX(), shape.getBounds2D().getCenterY()};
            }

            if (kind == java.awt.geom.PathIterator.SEG_MOVETO || kind == java.awt.geom.PathIterator.SEG_LINETO)
            {
                x += at[0];
                y += at[1];
                n++;
            }
        }

        return n == 0 ? new double[] {shape.getBounds2D().getCenterX(), shape.getBounds2D().getCenterY()}
            : new double[] {x / n, y / n};
    }

    /**
     * A left click on the middle of one of the picture's marks, routed through the window as AWT routes a real click, so
     * it goes to the deepest component under the pointer.
     */
    private static void clickOn(StationSettingsWindow window, String mark) throws Exception
    {
        routedClick(window, mark, null);
    }

    /**
     * Presses a mark through the window.  When `hover` is given it gets the pointer's tooltip over the mark and the
     * component under it first.
     */
    private static void routedClick(StationSettingsWindow window, String mark, String[] hover) throws Exception
    {
        javax.swing.JComponent block = StationDoors.part(window, "station.picture.ways", javax.swing.JComponent.class);

        Components.settle();

        Components.onTheEventThread(() ->
        {
            java.awt.Shape shape = window.pictureMarksForTest().get(mark);

            assertNotNull(shape, "the picture has no " + mark);

            double[] middle = middleOf(shape);

            java.awt.Point at = javax.swing.SwingUtilities.convertPoint(block, (int) Math.round(middle[0]),
                (int) Math.round(middle[1]), window);

            if (hover != null)
            {
                java.awt.Component under = javax.swing.SwingUtilities.getDeepestComponentAt(window, at.x, at.y);

                hover[0] = String.valueOf(under == block ? "block" : under == null ? null : under.getClass().getSimpleName());

                java.awt.Point inBlock = javax.swing.SwingUtilities.convertPoint(window, at, under);

                hover[1] = under instanceof javax.swing.JComponent ? ((javax.swing.JComponent) under).getToolTipText(
                    new java.awt.event.MouseEvent(under, java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, inBlock.x, inBlock.y, 0,
                        false)) : null;

                hover[2] = block.getToolTipText(new java.awt.event.MouseEvent(block, java.awt.event.MouseEvent.MOUSE_MOVED, 0,
                    0, (int) Math.round(middle[0]), (int) Math.round(middle[1]), 0, false));
            }

            window.dispatchEvent(new java.awt.event.MouseEvent(window, java.awt.event.MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, at.x, at.y, 0, false, java.awt.event.MouseEvent.NOBUTTON));

            click(window, at);

            return null;
        });
    }

    /** A left button pressed, released and clicked at `at` in `window`, on the event thread. */
    private static void click(java.awt.Window window, java.awt.Point at)
    {
        for (int id : new int[] {java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED,
            java.awt.event.MouseEvent.MOUSE_CLICKED})
        {
            window.dispatchEvent(new java.awt.event.MouseEvent(window, id, System.currentTimeMillis(),
                id == java.awt.event.MouseEvent.MOUSE_PRESSED ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK : 0,
                at.x, at.y, 1, false, java.awt.event.MouseEvent.BUTTON1));
        }
    }

    /** Bars the first way in of every station with two or more, on every page, and rebuilds the railway from that. */
    private static void barOneSideOfEach()
    {
        Components.onTheEventThread(() ->
        {
            for (TileKey each : new java.util.ArrayList<>(session.getReducer().getPoints().keySet()))
            {
                List<org.traincontrol.automationui.TilePorts.Side> sides = session.stations().arrivalSides(each);

                if (session.getStore().isStation(each) && sides.size() > 1)
                {
                    session.stations().setBarredArrivals(each, java.util.EnumSet.of(sides.get(0)));
                }
            }

            Set<String> trains = new LinkedHashSet<>(session.trains().placementsAutonomyWillWrite().values());

            trains.addAll(session.trains().homesToPlace().values());

            ui.rebuildRunningLayoutFromSetup(false, trains);

            return null;
        });

        Components.settle();
    }

    /** Whether any road of the station is a curve: its two arms are not opposite sides. */
    private static boolean isCurved(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            for (org.traincontrol.automationui.TilePorts.Route road : session.directions().getRoutes(square).values())
            {
                if (road.getA() != road.getB() && road.getA().opposite() != road.getB()) return true;
            }

            return false;
        });
    }

    private static Set<String> set(String... sides)
    {
        return new java.util.TreeSet<>(Arrays.asList(sides));
    }

    /** The diagram's real pass, its square's badge against the picture's, and what the picture then shows. */
    private static String theSameOnBoth(StationSettingsWindow window,
        org.traincontrol.gui.layout.LayoutLabel onTheDiagram, String what) throws Exception
    {
        java.lang.reflect.Field worn = Reflect.field(org.traincontrol.gui.layout.LayoutLabel.class, "autonomyAnnotation");

        return Components.onTheEventThread(() ->
        {
            ui.showStaticAutonomyLayer(true);

            try
            {
                Object diagram = worn.get(onTheDiagram);

                assertNotNull(diagram, what + ": the diagram's pass put nothing on the square");

                assertEquals(window.pictureForTest().getBadge(), ((org.traincontrol.automationui.TileAnnotation) diagram).getBadge(),
                    what + ": the picture's badge differs from the diagram's");
            }
            catch (IllegalAccessException e)
            {
                throw new AssertionError(e);
            }

            return window.pictureForTest().getBadge() + " in " + window.pictureWaysInForTest() + " "
                + window.pictureMarksForTest().keySet();
        });
    }

    /** A component drawn on its parent's background. */
    private static java.awt.image.BufferedImage drawnOn(javax.swing.JComponent part)
    {
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(Math.max(1, part.getWidth()),
            Math.max(1, part.getHeight()), java.awt.image.BufferedImage.TYPE_INT_RGB);

        java.awt.Graphics2D g = out.createGraphics();

        g.setColor(part.getParent().getBackground());
        g.fillRect(0, 0, out.getWidth(), out.getHeight());

        part.paint(g);

        g.dispose();

        return out;
    }

    /** How many pixels differ, from this column on, over the width both share. */
    private static int difference(java.awt.image.BufferedImage one, java.awt.image.BufferedImage other, int fromColumn)
    {
        int differ = 0;

        for (int y = 0; y < Math.min(one.getHeight(), other.getHeight()); y++)
        {
            for (int x = fromColumn; x < Math.min(one.getWidth(), other.getWidth()); x++)
            {
                if (one.getRGB(x, y) != other.getRGB(x, y)) differ++;
            }
        }

        return differ;
    }

    // ----------------------------------------------------------------------------------------------------------- wording

    /**
     * Every language's refusal names Running Through in the window's own words, so the user can find the box.
     *
     * MUTATION: put another word for it in a bundle's refusal, and this fails.
     */
    @Test
    public void testTheRefusalNamesTheWindowsBox() throws Exception
    {
        for (String lang : new String[] {"", "_da", "_de", "_es", "_fr", "_it", "_nl", "_pl"})
        {
            java.util.Properties bundle = new java.util.Properties();

            try (java.io.InputStream in = new java.io.FileInputStream("src/org/traincontrol/resources/messages" + lang + ".properties"))
            {
                bundle.load(in);
            }

            String label = bundle.getProperty("autosetup.ui.stationSectionThrough");

            assertNotNull(label, "no label in messages" + lang);

            assertTrue(bundle.getProperty("autolayout.errorThroughStopOnlyStation").contains(label),
                "messages" + lang + ": the refusal does not say \"" + label + "\": "
                + bundle.getProperty("autolayout.errorThroughStopOnlyStation"));
        }
    }

    // ------------------------------------------------------------------------------------------------------------ doors

    /** Selects a row of the editor's findings and clicks it `times` times, as each press selects it again. */
    private void clickTheFinding(int row, int times) throws Exception
    {
        @SuppressWarnings("unchecked")
        JList<String> list = (JList<String>) Reflect.get(AutonomyEditorPanel.class, panel, "findings");

        support.OwnClipboard.take();

        try
        {
            Components.onTheEventThread(() ->
            {
                list.setSelectedIndex(row);

                java.awt.event.MouseEvent click = new java.awt.event.MouseEvent(list,
                    java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 5, 5, times, false,
                    java.awt.event.MouseEvent.BUTTON1);

                for (java.awt.event.MouseListener each : list.getMouseListeners()) each.mouseClicked(click);

                return null;
            });

            Components.settle();
        }
        finally
        {
            support.OwnClipboard.giveBack();
        }
    }

    private static void assertEveryCellSaysNo(StationSettingsWindow window)
    {
        Components.onTheEventThread(() ->
        {
            for (StandingRules.Row row : StandingRules.Row.values())
            {
                for (String tier : new String[] {"auto", "hand"})
                {
                    for (StandingRules.Answer answer : window.drawnForTest(row, tier).values())
                    {
                        assertEquals(answer, StandingRules.Answer.NO, row + " " + tier + " still shows an answer");
                    }
                }
            }

            return null;
        });
    }

    /** A square's Allowed trains as stored: each key of its one list, and its lists per side. */
    private static String trainsOf(TileKey square)
    {
        return Components.onTheEventThread(() -> Arrays.asList("excludedLocs", org.traincontrol.automation.Point.EXCLUDED_LOCS_MODE,
            org.traincontrol.automationui.AutonomyBuilder.REMEMBERED_LOCS, org.traincontrol.automation.Point.TRAINS_BY_SIDE)
            .stream().map(key -> String.valueOf(session.stations().getPointProperty(square, key))).collect(java.util.stream.Collectors.joining("; ")));
    }

    private static String setup()
    {
        return Components.onTheEventThread(() -> session.edits().snapshotSetup().toString());
    }

    /** Every file in the sandbox and when it last changed. */
    private static Map<String, Long> filesWritten() throws Exception
    {
        Components.settle();

        Map<String, Long> out = new LinkedHashMap<>();

        try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(frozen.sandbox.getFolder().toPath()))
        {
            walk.filter(Files::isRegularFile).sorted().forEach(p -> out.put(p.toString(), p.toFile().lastModified()));
        }

        return out;
    }

    private static boolean visible(java.awt.Component window, String name)
    {
        return Components.onTheEventThread(() -> Components.named(window, name, JComponent.class).isVisible());
    }

    private static double numberOf(Object stored)
    {
        return Double.parseDouble(String.valueOf(stored));
    }

    /**
     * The lit pill is filled with the theme's accent and the others are not.
     *
     * MUTATION: make `PillButton.fillColor` ignore `isSelected()`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheLitPillIsFilledWithTheBlue() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        StationDoors.press(window, "station.preset.TERMINUS");
        StationDoors.current(window);

        Color blue = Components.onTheEventThread(SegmentedControl::accent);

        for (StationPreset preset : StationPreset.values())
        {
            PillButton pill = StationDoors.part(window, "station.preset." + preset.name(), PillButton.class);
            Color inside = Components.onTheEventThread(() -> middleLeft(drawn(pill), pill));

            if (preset == StationPreset.TERMINUS) assertEquals(inside, blue, "the lit pill is not filled with the blue");
            else assertNotEquals(inside, blue, preset + " is filled with the blue though it is not lit");
        }
    }

    /**
     * The ends are round: each corner shows the background, the middle of the left end does not.
     *
     * MUTATION: make `PillButton.paintComponent` fill a plain rectangle, and this fails.
     */
    @Test(timeOut = 120000)
    public void testThePillsHaveRoundEnds() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        StationDoors.press(window, "station.preset.PARKING");
        StationDoors.current(window);

        for (StationPreset preset : StationPreset.values())
        {
            PillButton pill = StationDoors.part(window, "station.preset." + preset.name(), PillButton.class);
            BufferedImage shot = Components.onTheEventThread(() -> drawn(pill));
            int w = shot.getWidth() - 1;
            int h = shot.getHeight() - 1;

            for (int[] corner : new int[][] {{0, 0}, {w, 0}, {0, h}, {w, h}})
            {
                assertEquals(shot.getRGB(corner[0], corner[1]) & 0xffffff, BACKGROUND.getRGB() & 0xffffff,
                    preset + " has a square corner");
            }

            assertNotEquals(shot.getRGB(1, h / 2) & 0xffffff, BACKGROUND.getRGB() & 0xffffff,
                preset + " has no body at the middle of its end");
        }
    }

    /**
     * Pressing a pill still sets its preset and lights it, a read-only pill stays legible and a lit one still reads as
     * lit, and an enabled pill shows the hand cursor.
     *
     * MUTATION: have `pressPreset` apply nothing, `PillButton.fillColor` use a gray fill when not enabled, or drop
     * `setCursor` from the constructor, and this fails.
     */
    @Test(timeOut = 120000)
    public void testThePillsStillPressAndReadWhenReadOnly() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        for (StationPreset preset : StationPreset.values())
        {
            StationDoors.press(window, "station.preset." + preset.name());
            StationDoors.current(window);

            assertEquals(window.litPresetForTest(), preset, preset + " did not light when pressed");
        }

        PillButton lit = StationDoors.part(window, "station.preset.OFF", PillButton.class);
        PillButton unlit = StationDoors.part(window, "station.preset.STATION", PillButton.class);

        assertTrue(HandPointer.isHand(toolkitCursor(lit)), "no hand cursor on an enabled pill");

        // A pill nobody has enabled or disabled: the constructor alone sets the hand
        assertTrue(HandPointer.isHand(toolkitCursor(Components.onTheEventThread(() -> new PillButton("fresh")))),
            "a new pill has no hand cursor");

        Components.onTheEventThread(() -> { lit.setEnabled(false); unlit.setEnabled(false); return null; });

        Color blue = Components.onTheEventThread(SegmentedControl::accent);

        assertEquals(Components.onTheEventThread(() -> middleLeft(drawn(lit), lit)), blue, "a read-only lit pill no longer reads as lit");

        for (PillButton pill : new PillButton[] {lit, unlit})
        {
            BufferedImage shot = Components.onTheEventThread(() -> drawn(pill));
            Color fill = new Color(shot.getRGB(6, shot.getHeight() / 2));

            assertTrue(strongestContrast(shot, fill) > 0.45, "the text of a read-only " + pill.getName() + " is hard to read");
        }
    }

    // ----------------------------------------------------------------------------------------- the X beside each pencil

    /** Each pencil beside its X: the two guards, Allowed trains' list and Unavailable while (FR-263). */
    private static final String[][] RESETS = {{"station.exitGuardChange", "station.exitGuardReset"},
        {"station.entryGuardChange", "station.entryGuardReset"}, {"station.whichChoose", "station.whichReset"},
        {"station.unavailableChoose", "station.unavailableReset"}};

    /**
     * Each pencil's X shows only while its choice is not the default, with the pencil's hand and its kind of tooltip
     * (FR-263): none on a station with every choice at its default; each once set.  Lists per side have no X on their
     * rows (D243), only the one on the line set per side, which stands for them all.  Each grays with its pencil while
     * a route runs, the line's X included, and the guards' with stopping off.
     *
     * MUTATION: have `fillGuard` show the X whatever the signals, or leave the X out of its section in `withReset`, or
     * leave the line's X out of `otherControls`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testEachXShowsOnlyWhileItsChoiceIsNotTheDefault() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();
        StationSettingsWindow window = atTheDefaults(square);

        for (String[] each : RESETS) assertFalse(shows(window, each[1]), each[1] + " shows at the default");

        awayFromTheDefaults(window, square);

        for (String[] each : RESETS)
        {
            assertTrue(shows(window, each[1]), each[1] + " is hidden off the default");

            for (String part : each)
            {
                AbstractButton button = StationDoors.part(window, part, AbstractButton.class);

                assertTrue(HandPointer.isHand(toolkitCursor(button)), part + " has no hand pointer");
            }

            assertEquals(Components.onTheEventThread(() -> StationDoors.part(window, each[1], AbstractButton.class)
                .getToolTipText()), I18n.t("autosetup.ui.stationReset"), each[1] + "'s tooltip");
        }

        List<String> rowXs = new java.util.ArrayList<>();

        for (String[] each : RESETS) rowXs.add(each[1]);

        allGrayWhileARouteRuns(window, rowXs);

        String side = cellsSet(window, square);

        assertTrue(shows(window, "station.which." + side + ".stop") && shows(window, "station.which." + side + ".through"),
            "precondition: the lists per side do not show");

        for (String kind : new String[] {".stop", ".through"})
        {
            String part = "station.which." + side + kind;

            assertNull(Components.onTheEventThread(() -> Components.named(window, part + ".reset", JComponent.class)),
                part + " has an X");
        }

        assertTrue(shows(window, "station.whichSidesReset"), "the line set per side has no X");
        assertFalse(shows(window, "station.whichReset"), "the one list's X shows over the lists per side");
        allGrayWhileARouteRuns(window, Arrays.asList("station.whichSidesReset", "station.exitGuardReset",
            "station.unavailableReset"));

        Components.onTheEventThread(() ->
        {
            session.stations().setStopsAndRunsThrough(square, false, true);
            panel.refresh();
            return null;
        });
        Components.settle();
        StationDoors.current(window);

        for (String each : new String[] {"station.exitGuardReset", "station.entryGuardReset"})
        {
            // A square that no longer stops reads no entry guard, so its X may be gone rather than gray
            assertFalse(shows(window, each) && StationDoors.live(window, each), each + " takes clicks with stopping off");
        }

        StationDoors.close(window);
    }

    /** While a route runs, every one of these Xs is grayed; after it, every one takes clicks again. */
    private static void allGrayWhileARouteRuns(StationSettingsWindow window, List<String> xs) throws Exception
    {
        try
        {
            regression.testNoSetupEditWhileARouteRuns.aRouteRuns(ui, true);

            assertTrue(Components.waitFor(() -> !StationDoors.live(window, "station.whichPerSide"), 8000),
                "precondition: the window did not go read-only for the run");

            for (String each : xs)
            {
                assertTrue(shows(window, each), "precondition: " + each + " hidden during the run");
                assertFalse(StationDoors.live(window, each), each + " takes clicks while a route runs");
            }
        }
        finally
        {
            regression.testNoSetupEditWhileARouteRuns.aRouteRuns(ui, false);
        }

        assertTrue(Components.waitFor(() -> StationDoors.live(window, xs.get(0)), 8000), xs.get(0) + " stays gray after the run");
    }

    /**
     * No at an X's question changes nothing: the question names the row, what it holds and the default, starts on No and
     * hangs off the window; the setup and the X stay as they were.
     *
     * MUTATION: have `asked` answer Yes whatever the answer, and this fails.
     */
    @Test(timeOut = 120000)
    public void testNoAtAnXsQuestionChangesNothing() throws Exception
    {
        TileKey square = aStation();
        StationSettingsWindow window = atTheDefaults(square);
        String train = awayFromTheDefaults(window, square);
        String before = setup();
        String[] asks = {I18n.f("autosetup.ui.stationClearExitGuard", StationDoors.text(window, "station.exitGuard")),
            I18n.f("autosetup.ui.stationClearEntryGuard", StationDoors.text(window, "station.entryGuard")),
            I18n.f("autosetup.ui.stationResetAsk", I18n.t("autosetup.ui.stationWhich"),
                I18n.t("autosetup.ui.stationWhichBlack") + " (" + train + ")", I18n.t("autosetup.ui.stationWhichAll")),
            I18n.f("autosetup.ui.stationClearUnavailable", StationDoors.text(window, "station.unavailable"))};

        for (int i = 0; i < RESETS.length; i++)
        {
            Answering.Question asked = resetAnswered(window, RESETS[i][1], I18n.t("ui.no"));

            assertEquals(asked.message.replace("\n", " ").trim(), asks[i].replace("\n", " ").trim(),
                RESETS[i][1] + "'s question");
            assertEquals(asked.startsOn, I18n.t("ui.no"), RESETS[i][1] + "'s question does not start on No");
            assertSame(asked.owner, window, RESETS[i][1] + "'s question does not hang off the window");
            assertEquals(setup(), before, "No at " + RESETS[i][1] + " changed the setup");
            assertTrue(shows(window, RESETS[i][1]), "No at " + RESETS[i][1] + " hid it");
        }

        // A long list is named by its first four and how many more, so the question stays short
        List<String> trains = model.getLocList();

        assertTrue(trains.size() > 5, "precondition: fewer than six locomotives");
        Components.onTheEventThread(() ->
        {
            session.stations().setWhichTrains(square, WhichTrains.WHITELIST, trains);
            panel.refresh();
            return null;
        });
        Components.settle();
        StationDoors.current(window);

        assertEquals(resetAnswered(window, "station.whichReset", I18n.t("ui.no")).message.replace("\n", " ").trim(),
            I18n.f("autosetup.ui.stationResetAsk", I18n.t("autosetup.ui.stationWhich"), I18n.t("autosetup.ui.stationWhichWhite")
            + " (" + I18n.f("autolayout.ui.routeNamesAndMore", String.join(", ", trains.subList(0, 4)), trains.size() - 4)
            + ")", I18n.t("autosetup.ui.stationWhichAll")).replace("\n", " ").trim(), "a long list's question");

        StationDoors.close(window);
    }

    /**
     * A route starting while an X asks: Yes then resets nothing, as the window is read-only by then.
     *
     * MUTATION: drop `refused()` after the answer in `asked`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testARunStartingWhileAnXAsksResetsNothing() throws Exception
    {
        TileKey square = aStation();
        StationSettingsWindow window = atTheDefaults(square);

        awayFromTheDefaults(window, square);

        String set = choices(square);
        AbstractButton x = StationDoors.part(window, "station.exitGuardReset", AbstractButton.class);
        String question = I18n.f("autosetup.ui.stationClearExitGuard", StationDoors.text(window, "station.exitGuard"));

        try
        {
            StationDoors.pressAndAnswer(x, message ->
            {
                if (!message.replace("\n", " ").trim().equals(question.replace("\n", " ").trim())) return null;

                regression.testNoSetupEditWhileARouteRuns.aRouteRuns(ui, true);
                return Answering.press(I18n.t("ui.yes"));
            });

            assertEquals(choices(square), set, "Yes after a route started reset the exit guard");
        }
        finally
        {
            regression.testNoSetupEditWhileARouteRuns.aRouteRuns(ui, false);
        }

        StationDoors.close(window);
    }

    /**
     * Yes at an X's question resets that choice to the default the model reads for a new square, and the X hides: no
     * guard signals, Unavailable while none, Allowed trains All with no list.  The X of the line set per side, asking
     * first with No chosen, sets every side back to one list of All, stored exactly as before any list, and unticks.
     *
     * MUTATION: have an X's door in `StationSettingsForm.build` skip its write, or the line's keep the lists per side, and this fails.
     */
    @Test(timeOut = 120000)
    public void testYesResetsEachChoiceToItsDefaultAndHidesItsX() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();
        StationSettingsWindow window = atTheDefaults(square);

        awayFromTheDefaults(window, square);

        for (String[] each : RESETS)
        {
            resetAnswered(window, each[1], I18n.t("ui.yes"));
            StationDoors.current(window);

            assertFalse(shows(window, each[1]), each[1] + " still shows after its reset");
        }

        assertAtTheDefaults(session, square, "after Yes at every X");

        for (String each : new String[] {"station.exitGuard", "station.entryGuard", "station.unavailable"})
        {
            assertEquals(StationDoors.text(window, each), I18n.t("autosetup.ui.labelNone"), each + " after its reset");
        }

        String never = setup();

        cellsSet(window, square);

        Answering.Question asked = resetAnswered(window, "station.whichSidesReset", I18n.t("ui.yes"));

        StationDoors.current(window);

        java.lang.reflect.Method named = Reflect.method(AutonomyEditorPanel.class, "describeTile", TileKey.class);

        assertEquals(asked.message, I18n.f("autosetup.ui.stationWhichOneList", Components.onTheEventThread(() ->
            named.invoke(panel, square)), I18n.t("autosetup.ui.stationWhichAll")), "the line's X asks otherwise");
        assertEquals(asked.startsOn, I18n.t("ui.no"), "the line's X does not start on No");
        assertEquals(setup(), never, "the line's X did not store what a square never set has");
        assertFalse(StationDoors.on(window, "station.whichPerSide"), "Different per side stays ticked after the line's X");
        assertFalse(shows(window, "station.whichSidesReset"), "the line's X still shows after its reset");

        StationDoors.close(window);
    }

    /**
     * The editor's undo puts Allowed trains back as they were at the undo point, after Different per side ticked (which
     * writes nothing), after a list per side set, and after unticking replaced the lists per side by one list of All.
     *
     * MUTATION: have `pressPerSide` untick without asking or writing, and this fails.
     */
    @Test(timeOut = 120000)
    public void testUndoPutsTheListsPerSideBack() throws Exception
    {
        TileKey square = aStationWithTwoWaysIn();
        StationSettingsWindow window = atTheDefaults(square);
        String side = Components.onTheEventThread(() -> session.stations().arrivalSides(square).get(0).name());
        String train = model.getLocList().get(0);
        java.lang.reflect.Method snapshot = Reflect.method(LayoutEditor.class, "snapshotLayout");
        String before = trainsOf(square);
        String unticked = setup();

        Components.onTheEventThread(() -> snapshot.invoke(editor));
        StationDoors.press(window, "station.whichPerSide");

        assertEquals(setup(), unticked, "ticking Different per side wrote");

        StationDoors.pickAndAnswer(window, "station.which." + side + ".through", I18n.t("autosetup.ui.stationWhichWhite"),
            message -> StationDoors.choosing(train));

        assertTrue(Components.onTheEventThread(() -> session.stations().hasTrainsBySide(square)), "precondition: the list per side wrote nothing");

        String perSide = trainsOf(square);

        Components.onTheEventThread(() -> { editor.undo(); return null; });
        Components.settle();

        assertEquals(trainsOf(square), before, "the undo did not take back the list per side");

        Components.onTheEventThread(() -> { editor.redo(); return null; });
        Components.settle();

        assertEquals(trainsOf(square), perSide, "precondition: the redo did not bring the list per side back");

        Components.onTheEventThread(() -> snapshot.invoke(editor));
        StationDoors.press(window, "station.whichPerSide", message -> Answering.press(I18n.t("ui.yes")));

        assertFalse(Components.onTheEventThread(() -> session.stations().hasTrainsBySide(square)), "precondition: unticking kept the lists per side");

        Components.onTheEventThread(() -> { editor.undo(); return null; });
        Components.settle();

        assertEquals(trainsOf(square), perSide, "the undo did not bring the lists per side back after unticking");

        StationDoors.close(window);
    }

    /**
     * The editor's undo brings back what an X reset, as it does any edit: the reset goes into the setup the undo point
     * keeps, and the window open on the square shows it.
     *
     * MUTATION: drop `setupPutBack` from `LayoutEditorUndo.show`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testUndoBringsAResetChoiceBack() throws Exception
    {
        TileKey square = aStation();
        StationSettingsWindow window = atTheDefaults(square);

        awayFromTheDefaults(window, square);

        String set = choices(square);
        java.lang.reflect.Method snapshot = Reflect.method(LayoutEditor.class, "snapshotLayout");

        Components.onTheEventThread(() -> snapshot.invoke(editor));

        for (String[] each : RESETS) resetAnswered(window, each[1], I18n.t("ui.yes"));

        assertAtTheDefaults(session, square, "precondition: the resets");

        Components.onTheEventThread(() -> { editor.undo(); return null; });
        Components.settle();
        StationDoors.current(window);

        assertEquals(choices(square), set, "the undo did not bring the reset choices back");

        // And the window open on the square shows them (OB-533)
        for (String[] each : RESETS) assertTrue(shows(window, each[1]), each[1] + " hidden after the undo");

        for (String each : new String[] {"station.exitGuard", "station.entryGuard", "station.unavailable"})
        {
            assertNotEquals(StationDoors.text(window, each), I18n.t("autosetup.ui.labelNone"),
                each + " reads None after the undo");
        }

        StationDoors.close(window);
    }

    /**
     * What an X reset is what Save Changes writes.
     *
     * MUTATION: have an X's door in `StationSettingsForm.build` skip its write, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAResetReachesTheSavedSetup() throws Exception
    {
        TileKey square = aStation();

        try
        {
            StationSettingsWindow window = atTheDefaults(square);

            awayFromTheDefaults(window, square);

            for (String[] each : RESETS) resetAnswered(window, each[1], I18n.t("ui.yes"));

            StationDoors.close(window);

            assertAtTheDefaults(frozen.saveAndReadBack(editor), square, "the saved setup");
        }
        finally
        {
            frozen.putBack();

            Components.onTheEventThread(() -> session.saveQuietly());
        }
    }

    /** Station Settings on a square with every pencil's choice at its default, Advanced open. */
    private StationSettingsWindow atTheDefaults(TileKey square) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(square, "home", null);
            session.guards().setProtectingSignals(square, java.util.Collections.emptyList());
            session.guards().setEntrySignals(square, java.util.Collections.emptyList());
            session.getStore().setBlockingPoints(square, java.util.Collections.emptyList());
            session.stations().setPointProperty(square, org.traincontrol.automation.Point.TRAINS_BY_SIDE, null);
            session.stations().setWhichTrains(square, WhichTrains.ALL, java.util.Collections.emptyList());
            return null;
        });

        StationSettingsWindow window = StationDoors.open(panel, square);

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });
        StationDoors.current(window);

        return window;
    }

    /** Sets both guards, Unavailable while and a blacklist of one train, as their pencils would; the train. */
    private String awayFromTheDefaults(StationSettingsWindow window, TileKey square) throws Exception
    {
        TileKey blocker = aSecondStation(square);
        String train = model.getLocList().get(0);

        Components.onTheEventThread(() ->
        {
            List<TileKey> signals = new java.util.ArrayList<>();

            for (Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> each : session.getGraph().getTiles().entrySet())
            {
                if (each.getValue() != null && each.getValue().isSignal()) signals.add(each.getKey());
            }

            assertTrue(signals.size() >= 2, "precondition: fewer than two signals");

            session.guards().setProtectingSignals(square, signals.subList(0, 1));
            session.guards().setEntrySignals(square, signals.subList(1, 2));
            session.getStore().setBlockingPoints(square, java.util.Collections.singletonList(blocker));
            session.stations().setWhichTrains(square, WhichTrains.BLACKLIST, java.util.Collections.singletonList(train));
            panel.refresh();
            return null;
        });

        Components.settle();
        StationDoors.current(window);

        return train;
    }

    /** A whitelist on the first side's Stop cell and a blacklist on its Run through cell, the grid shown; that side. */
    private String cellsSet(StationSettingsWindow window, TileKey square) throws Exception
    {
        String train = model.getLocList().get(0);
        TilePorts.Side side = Components.onTheEventThread(() ->
        {
            TilePorts.Side first = session.stations().arrivalSides(square).get(0);

            session.stations().setWhichTrains(square, first, false, WhichTrains.WHITELIST, java.util.Collections.singletonList(train));
            session.stations().setWhichTrains(square, first, true, WhichTrains.BLACKLIST, java.util.Collections.singletonList(train));
            panel.refresh();
            return first;
        });

        Components.settle();
        StationDoors.current(window);

        return side.name();
    }

    private static void assertAtTheDefaults(AutonomySession in, TileKey square, String where)
    {
        Components.onTheEventThread(() ->
        {
            assertTrue(in.guards().getProtectingSignals(square).isEmpty(), where + ": an exit guard is left");
            assertTrue(in.guards().getEntrySignals(square).isEmpty(), where + ": an entry guard is left");
            assertTrue(in.getStore().getBlockingPoints(square).isEmpty(), where + ": Unavailable while is left");
            assertEquals(in.stations().getWhichTrains(square), WhichTrains.ALL, where + ": a list is in force");
            assertTrue(in.stations().getTrainList(square).isEmpty(), where + ": the list is kept");
            return null;
        });
    }

    /** What each pencil's choice holds on a square. */
    private static String choices(TileKey square)
    {
        return Components.onTheEventThread(() -> Arrays.asList(session.guards().getProtectingSignals(square),
            session.guards().getEntrySignals(square), session.getStore().getBlockingPoints(square), session.stations().getWhichTrains(square),
            session.stations().getTrainList(square)).toString());
    }

    /** Presses an X and answers its question with this button; the question. */
    static Answering.Question resetAnswered(StationSettingsWindow window, String name, String button) throws Exception
    {
        AbstractButton x = StationDoors.part(window, name, AbstractButton.class);
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);

        try (Answering answering = Answering.start(message -> Answering.press(button)))
        {
            javax.swing.SwingUtilities.invokeLater(() ->
            {
                try
                {
                    x.doClick();
                }
                finally
                {
                    done.countDown();
                }
            });

            assertTrue(done.await(30, java.util.concurrent.TimeUnit.SECONDS), name + " did not finish");
            Components.settle();
            assertEquals(answering.questions().size(), 1, name + " asked " + answering.asked());

            return answering.questions().get(0);
        }
    }

    private static boolean shows(java.awt.Component window, String name)
    {
        return Components.onTheEventThread(() -> Components.named(window, name, JComponent.class).isShowing());
    }

    /** The cursor the toolkit shows: the component's own field, not what an override of getCursor answers. */
    private static java.awt.Cursor toolkitCursor(java.awt.Component c) throws Exception
    {
        return (java.awt.Cursor) Reflect.get(java.awt.Component.class, c, "cursor");
    }

    private static final Color BACKGROUND = new Color(250, 0, 250);

    private static BufferedImage drawn(JComponent part)
    {
        return drawn(part, BACKGROUND);
    }

    /** The component painted over a flat background, off screen. */
    private static BufferedImage drawn(JComponent part, Color background)
    {
        BufferedImage out = new BufferedImage(Math.max(1, part.getWidth()), Math.max(1, part.getHeight()),
            BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = out.createGraphics();

        g.setColor(background);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        part.paint(g);
        g.dispose();

        return out;
    }

    private static Color middleLeft(BufferedImage shot, JComponent part)
    {
        return new Color(shot.getRGB(6, shot.getHeight() / 2) & 0xffffff);
    }

    /** The largest luminance gap, 0 to 1, between the fill and any pixel inside the pill's middle band. */
    private static double strongestContrast(BufferedImage shot, Color fill)
    {
        double best = 0;

        for (int y = 3; y < shot.getHeight() - 3; y++)
        {
            for (int x = shot.getWidth() / 4; x < 3 * shot.getWidth() / 4; x++)
            {
                best = Math.max(best, Math.abs(luma(new Color(shot.getRGB(x, y))) - luma(fill)));
            }
        }

        return best;
    }

    private static double luma(Color c)
    {
        return (0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue()) / 255;
    }

    private static TileKey aStation()
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(each.getPage()) && session.getStore().isStation(each) && !session.stations().isTurnAround(each)
                    && session.getStore().getPointName(each) != null) return each;
            }

            throw new AssertionError("precondition: no plain station on " + PAGE);
        });
    }

    private static TileKey aSecondStation(TileKey notThis)
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(each.getPage()) && session.getStore().isStation(each) && !each.equals(notThis)) return each;
            }

            throw new AssertionError("precondition: only one station on " + PAGE);
        });
    }

    /** Makes the station one that must reverse, which the findings list then names; its row there. */
    private int aFindingAbout(TileKey square) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(square, org.traincontrol.automationui.AutonomyBuilder.MUST_REVERSE, Boolean.TRUE);
            panel.refresh();

            return null;
        });

        Components.settle();

        int row = rowOf(square);

        assertTrue(row >= 0, "precondition: no finding about " + square);

        return row;
    }

    /** The findings list's row about this square, or -1. */
    private int rowOf(TileKey square)
    {
        return Components.onTheEventThread(() ->
            ((List<?>) Reflect.get(AutonomyEditorPanel.class, panel, "findingTiles")).indexOf(square));
    }

    /** Escape on the window, away from any field: the root pane's action. */
    private static void pressEscapeOn(java.awt.Window window)
    {
        Components.onTheEventThread(() ->
        {
            ((javax.swing.RootPaneContainer) window).getRootPane().getActionForKeyStroke(KeyStroke.getKeyStroke(
                java.awt.event.KeyEvent.VK_ESCAPE, 0)).actionPerformed(new java.awt.event.ActionEvent(window,
                java.awt.event.ActionEvent.ACTION_PERFORMED, ""));

            return null;
        });
    }

    private static TileKey aStationWithTwoWaysIn()
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(each.getPage()) && session.getStore().isStation(each) && session.stations().arrivalSides(each).size() > 1
                    && !session.stations().isMustTurnAround(each))
                {
                    // Every side open, whatever the frozen setup bars
                    session.stations().setBarredArrivals(each, java.util.Collections.emptySet());

                    return each;
                }
            }

            throw new AssertionError("precondition: no station with two ways in on " + PAGE);
        });
    }

    private static TileKey aNamelessSensor()
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                String name = session.getStore().getPointName(each);

                if (PAGE.equals(each.getPage()) && !session.getStore().isStation(each) && (name == null || name.isEmpty())) return each;
            }

            throw new AssertionError("precondition: no nameless sensor on " + PAGE);
        });
    }

    /**
     * A run begun while the editor's guard window is open: its red X and Enter Its Address... change no guard, and the
     * X says why over the guard window (Adam: "it should never be possible to edit during a run or start a run while
     * editing").
     *
     * MUTATION: drop the run check from the guard window's remove, or from `EditorSignals.pairSignalsByAddress`, and
     * this fails.
     */
    @Test(timeOut = 180000)
    public void testTheGuardWindowStoresNothingOnceARunBegins() throws Exception
    {
        TileKey square = aStation();
        Components.onTheEventThread(() -> session.guards().addGuard(square, false, session.guards().typedGuard(97, null)));
        final int guards = Components.onTheEventThread(() -> session.guards().getGuards(square, false).size());
        StationSettingsWindow settings = Components.onTheEventThread(() -> panel.openStationSettings(square));
        String why = I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING);

        try (Answering answering = Answering.start(message -> message.equals(I18n.t("autosetup.ui.promptSignalAddress"))
            ? Answering.type("98") : Answering.pressAt(0)))
        {
            Components.press(StationDoors.part(settings, "station.exitGuardChange", AbstractButton.class));
            assertTrue(Components.waitFor(() -> StationDoors.guardWindow() != null, 15000), "the guard window did not open");
            javax.swing.JDialog window = StationDoors.guardWindow();
            aRunHolds(true);

            // The X from the keyboard, on the chosen row, as a click on it does
            JList<?> list = Components.onTheEventThread(() -> Components.inside(window.getContentPane(), JList.class));
            javax.swing.SwingUtilities.invokeLater(() ->
            {
                list.setSelectedIndex(0);
                list.getActionMap().get("removeChosen").actionPerformed(null);
            });
            assertTrue(answering.awaitAsked(1, 10000), "the X during a run said nothing");
            Components.press(Components.onTheEventThread(() ->
                Components.withText(window, I18n.t("autosetup.ui.optionSignalAddress"))));
            assertTrue(answering.awaitAsked(3, 10000), "Enter Its Address... during a run said nothing: " + answering.asked());
            Components.settle();

            assertEquals(answering.asked().get(0), why, "the X during a run did not say why");
            assertSame(answering.questions().get(0).owner, window, "the X's refusal does not hang off the guard window");
            assertEquals(answering.asked().get(2), why, "Enter Its Address... during a run did not say why");
            assertEquals(Components.onTheEventThread(() -> session.guards().getGuards(square, false).size()), Integer.valueOf(guards),
                "a guard was added or removed during a run");
        }
        finally
        {
            aRunHolds(false);
            support.AskingWindows.closeEveryDialog();
            frozen.putBack();
        }
    }

    /**
     * A guard added or removed in the guard window is said on Station Settings' strip too, "also guards" and all, since the
     * window covers the editor's line unless the editor is maximized (D399).  By address and the X here; a pick on the
     * diagram says it through the same `EditorSignals.addGuardSignal`.
     *
     * MUTATION: drop the strip's line from `EditorSignals.sayAbout`, or the square check in `StationWindows.openOn`, and
     * this fails.
     */
    @Test(timeOut = 180000)
    public void testAGuardsNoticeShowsInStationSettings() throws Exception
    {
        TileKey square = aStation();
        TileKey other = Components.onTheEventThread(() -> session.getReducer().getPoints().keySet().stream().filter(k ->
            !k.equals(square) && session.getStore().isStation(k) && session.getStore().getPointName(k) != null).findFirst().get());
        Components.onTheEventThread(() -> session.guards().addGuard(other, false, session.guards().typedGuard(97, null)));
        StationSettingsWindow settings = Components.onTheEventThread(() -> panel.openStationSettings(square));
        String also = Components.onTheEventThread(() -> I18n.f("autosetup.ui.signalAlsoGuards",
            session.guards().typedGuard(97, null).label(), session.stations().describeTile(other)));

        try (Answering answering = Answering.start(message -> Answering.type("97")))
        {
            // One added for another station is not said here
            Object pairing = Reflect.get(AutonomyEditorPanel.class, panel, "signalPairing");
            Class<?> guard = Class.forName(AutonomyEditorPanel.class.getName() + "$Guard");
            Components.onTheEventThread(() -> Reflect.method(pairing.getClass(), "addGuardSignal", guard, TileKey.class,
                session.guards().typedGuard(96, null).getClass(), boolean.class).invoke(pairing, guard.getEnumConstants()[0], other,
                session.guards().typedGuard(96, null), true));
            assertEquals(StationDoors.said(settings, "station.strip"), "", "the strip after another station's add");

            Components.press(StationDoors.part(settings, "station.exitGuardChange", AbstractButton.class));
            assertTrue(Components.waitFor(() -> StationDoors.guardWindow() != null, 15000), "the guard window did not open");
            javax.swing.JDialog window = StationDoors.guardWindow();
            Components.press(Components.onTheEventThread(() ->
                Components.withText(window, I18n.t("autosetup.ui.optionSignalAddress"))));
            assertTrue(answering.awaitAsked(1, 10000), "Enter Its Address... asked nothing");
            Components.settle();
            String added = StationDoors.said(settings, "station.strip");

            assertTrue(added.endsWith(also), "the strip after the add by address: " + added);

            JList<?> list = Components.onTheEventThread(() -> Components.inside(window.getContentPane(), JList.class));
            javax.swing.SwingUtilities.invokeLater(() ->
            {
                for (int i = 0; i < list.getModel().getSize(); i++)
                {
                    if (String.valueOf(list.getModel().getElementAt(i)).contains("97")) list.setSelectedIndex(i);
                }
                list.getActionMap().get("removeChosen").actionPerformed(null);
            });
            assertTrue(Components.waitFor(() -> !added.equals(StationDoors.said(settings, "station.strip")), 10000),
                "the strip did not follow the X");
            assertTrue(StationDoors.said(settings, "station.strip").contains(session.stations().describeTile(square)),
                "the strip after the X: " + StationDoors.said(settings, "station.strip"));
            assertTrue(Components.onTheEventThread(() -> Components.named(settings, "station.strip", JComponent.class)
                .isShowing()), "the strip is not on show");
        }
        finally
        {
            support.AskingWindows.closeEveryDialog();
            frozen.putBack();
        }
    }

    /**
     * A pencil grayed by a run says why on its hover, the strip's words (FR-111), and its own once the run ends; one
     * grayed by All trains keeps its own.
     *
     * MUTATION: drop the `getToolTipText` override in `StationSettingsWindow.flat`, or its `held == null`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAGrayedPencilSaysWhyOnItsHover() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());
        AbstractButton pencil = StationDoors.part(window, "station.exitGuardChange", AbstractButton.class);
        String why = I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING);
        AbstractButton choose = StationDoors.part(window, "station.whichChoose", AbstractButton.class);

        try
        {
            assertFalse(Components.onTheEventThread(choose::isEnabled), "precondition: All trains does not gray Choose...");
            assertEquals(Components.onTheEventThread(() -> choose.getToolTipText()), I18n.t("autosetup.ui.stationChoose"),
                "the hover of a pencil grayed by All trains");
            aRunHolds(true);
            assertTrue(Components.waitFor(() -> !Components.onTheEventThread(pencil::isEnabled), 10000), "precondition: not gray");
            assertEquals(Components.onTheEventThread(() -> pencil.getToolTipText()), why, "a grayed pencil's hover");
            aRunHolds(false);
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(pencil::isEnabled), 10000), "still gray");
            assertEquals(Components.onTheEventThread(() -> pencil.getToolTipText()), I18n.t("autosetup.ui.stationChange"),
                "the pencil's hover after the run");
        }
        finally
        {
            aRunHolds(false);
            StationDoors.close(window);
        }
    }

    /**
     * A narrowed window stops at the width it fitted at, so the form keeps its values in view (D400).
     *
     * MUTATION: leave the width out of `StationSettingsWindow.holdTheHeight`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testANarrowedWindowKeepsTheWidthItFitted() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, aStation());

        try
        {
            int[] widths = Components.onTheEventThread(() ->
            {
                int fitted = window.getWidth();
                window.setSize(fitted - 300, window.getHeight());
                return new int[] {fitted, window.getWidth(), window.getLayout().preferredLayoutSize(window).width};
            });

            assertEquals(widths[1], widths[0], "narrowed by 300 px");
            assertEquals(widths[0], widths[2], "the width it fitted at is not the width it asks");
        }
        finally
        {
            StationDoors.close(window);
        }
    }

    /**
     * Locomotives picked under Information for and then renamed leave the line, one at a time, so the line and its hover
     * do not name a train the table no longer answers for.
     *
     * MUTATION: drop the `matrix.choose(named)` line in `StationSettingsWindow.askTheRailway`, or run it only once every
     * pick is gone, and this fails.
     */
    @Test(timeOut = 180000)
    public void testARenamedLocomotiveLeavesInformationFor() throws Exception
    {
        List<org.traincontrol.base.Locomotive> two = twoPlaced();
        String kept = two.get(0).getName();
        String name = two.get(1).getName();

        try
        {
            StationSettingsWindow window = openListing(aStation(), two);
            pick(window, kept, name);

            for (String each : new String[] {name, kept})
            {
                assertTrue(Components.onTheEventThread(() -> model.renameLoc(each, each + " renamed")),
                    "precondition: no rename");
                StationDoors.press(window, "station.preset." + StationPreset.STATION.name(), message -> Answering.pressAt(0));
                StationDoors.current(window);
                assertEquals(StationDoors.text(window, "station.trainsFor"), each.equals(name) ? kept
                    : I18n.t("autosetup.ui.stationInfoGeneral"), "the line after renaming " + each);
            }
            assertNull(lineHover(window), "the hover after the renames");
            StationDoors.close(window);
        }
        finally
        {
            for (String each : new String[] {name, kept})
            {
                Components.onTheEventThread(() -> model.renameLoc(each + " renamed", each));
            }
            putBackLengths();
        }
    }

    /**
     * A run begun while a Kept out list of the track diagram's Station Settings is open, or while the home warning after
     * it is: the list keeps as it was, and a refusal says why.
     *
     * MUTATION: drop the run check after the list closes in `EditorPrompts.promptTrainList`, or the one after the home
     * warning, and this fails.
     */
    @Test(timeOut = 180000)
    public void testATrainListStoresNothingOnceARunBegins() throws Exception
    {
        trainListStoresNothingOnceARunBegins(false);
        trainListStoresNothingOnceARunBegins(true);
    }

    private void trainListStoresNothingOnceARunBegins(boolean atTheHomeWarning) throws Exception
    {
        TileKey square = aStation();
        final String home = model.getLocList().get(0);
        final List<String> kept = java.util.Collections.singletonList(model.getLocList().get(1));
        Components.onTheEventThread(() ->
        {
            ui.getAutonomySession().trains().setHome(square, home);
            ui.getAutonomySession().stations().setWhichTrains(square, WhichTrains.BLACKLIST, kept);
            return null;
        });
        StationSettingsWindow window = fromTheDiagramWithNoEditor();

        // Every locomotive chosen; the run begins while the list is up, or while the home warning is
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)).looking(dialog ->
        {
            java.awt.Component names = StationDoors.picker(dialog.getContentPane());
            if (names != null) StationDoors.tickRows(names, train -> true);
            if (names != null != atTheHomeWarning) aRunHolds(true);
        }))
        {
            Components.press(StationDoors.part(window, "station.whichChoose", AbstractButton.class));

            assertTrue(answering.awaitAsked(2, 15000), "OK during a run said nothing: " + answering.asked());
            Components.settle();
            assertTrue(answering.asked().contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)) || atTheHomeWarning,
                "OK during a run did not say why: " + answering.asked());
            assertEquals(Components.onTheEventThread(() -> ui.getAutonomySession().stations().getTrainList(square)), kept,
                "the list chosen while the run began was stored; asked " + answering.asked());
        }
        finally
        {
            aRunHolds(false);
            putAwayAHandOver(window);
            Components.onTheEventThread(() ->
            {
                ui.getAutonomySession().trains().setHome(square, null);
                return null;
            });
            frozen.putBack();
        }
    }

    /**
     * No run starts while the track diagram's Station Settings is open (Adam: "it should never be possible to edit
     * during a run or start a run while editing"): Start Autonomous Operation, Execute Timetable and Return Home each
     * say to close it, as does the look Start takes again once its worker comes back.
     *
     * MUTATION: drop the Station Settings half of `RunGates.whyEditingHoldsARun`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testNoRunStartsWhileTheTrackDiagramsStationSettingsIsOpen() throws Exception
    {
        StationSettingsWindow window = fromTheDiagramWithNoEditor();
        String close = I18n.t("autosetup.ui.errorStationSettingsOpen");

        try
        {
            assertEquals(support.AskingWindows.whatTheStartDoorsSay(ui, window), Arrays.asList(close, close, close, close),
                "a start door did not say why");
            assertFalse(Components.onTheEventThread(() -> model.getAutoLayout().isRunning()), "a run began");
        }
        finally
        {
            putAwayAHandOver(window);
        }
    }

    /** A run holding the setup, or none, as a timetable starting does (`stagingFlowActive`). */
    private static void aRunHolds(boolean holds)
    {
        try
        {
            Reflect.runField("stagingFlowActive").set(ui, holds);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }

    /** Closes what a hand-over from the track diagram may have left open: dialogs, the editor and this window. */
    private static void putAwayAHandOver(StationSettingsWindow window) throws Exception
    {
        support.AskingWindows.closeEveryDialog();
        support.FrozenEditor.dispose((LayoutEditor) Reflect.get(TrainControlUI.class, ui, "openEditor"));
        StationDoors.close(window);
    }

    /** The window through the Station Settings... item of the menu the diagram builds. */
    private static StationSettingsWindow openedFromTheDiagramsMenu(TileKey square) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            Components.withText(ui.buildAutonomyTileMenu(square), I18n.t("autosetup.ui.menuStationSettings")).doClick();

            return null;
        });

        StationSettingsWindow opened = StationDoors.showing(StationSettingsWindow.class);

        assertNotNull(opened, "Station Settings did not open from the diagram");

        StationDoors.current(opened);

        return opened;
    }

    /** The setup as it opened, with this square closed if asked. */
    private void startFrom(TileKey square, boolean closed) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            session.edits().restoreSetup(asOpened);

            if (closed) session.stations().setPointProperty(square, "active", Boolean.FALSE);

            return null;
        });

        Components.settle();
    }

    /** Sets the settings of a preset with the window's own boxes and radios; Off leaves the grayed May choose alone. */
    private static void setByHand(StationSettingsWindow window, StationPreset preset) throws Exception
    {
        boolean stops = preset != StationPreset.OFF;
        boolean through = preset == StationPreset.STATION || preset == StationPreset.REVERSING_POINT
            || preset == StationPreset.OFF;

        // Ticks before unticks: both boxes off at once is out of service
        if (stops && !StationDoors.on(window, "station.stops")) StationDoors.press(window, "station.stops");

        if (through && !StationDoors.on(window, "station.runsThrough")) StationDoors.press(window, "station.runsThrough");

        if (!stops && StationDoors.on(window, "station.stops")) StationDoors.press(window, "station.stops");

        if (!through && StationDoors.on(window, "station.runsThrough")) StationDoors.press(window, "station.runsThrough");

        boolean wantsAuto = preset == StationPreset.STATION || preset == StationPreset.TERMINUS;

        if (stops && StationDoors.on(window, "station.fullAutonomy") != wantsAuto)
        {
            StationDoors.press(window, "station.fullAutonomy");
        }

        String turn = preset == StationPreset.TERMINUS || preset == StationPreset.PARKING ? "station.turnMust"
            : preset == StationPreset.REVERSING_POINT ? "station.turnMay" : "station.turnNever";

        if (!StationDoors.on(window, turn)) StationDoors.press(window, turn);
    }

    private static Map<String, String> otherSettings(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            Map<String, String> out = new LinkedHashMap<>();

            for (String key : new String[] {"maxTrainLength", "priority", "speedMultiplier", "home", "excludedLocs",
                "allowedLocs", "blockedBy"})
            {
                out.put(key, String.valueOf(session.stations().getPointProperty(square, key)));
            }

            out.put("name", session.getStore().getPointName(square));
            out.put("barred", String.valueOf(session.stations().getBarredArrivals(square)));
            out.put("exit", String.valueOf(session.guards().getProtectingSignals(square)));
            out.put("entry", String.valueOf(session.guards().getEntrySignals(square)));

            return out;
        });
    }
}
