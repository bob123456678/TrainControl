package ui;

import java.awt.event.WindowEvent;
import java.io.File;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.RunGates;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.LogPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.LayoutSandbox;
import support.MainWindow;
import support.Mouse;
import support.Packets;
import support.Questions;
import support.Railway;
import support.Reflect;
import support.RouteListDoors;
import support.StandInStation;
import support.StationRig;
import support.TestStationAddress;

/**
 * A Central Station sync a door runs after its own edit, made while an editor is open, waits for the editor to close and
 * then runs once, saying nothing; a Sync the user presses meanwhile is refused aloud and not run later.  The syncs are
 * counted at a stand-in station, one device-file request each.
 *
 * @author Adam
 */
public class testASyncOwedWaitsForTheEditor
{
    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static JSONObject asOpened;
    private static StandInStation station;
    private static String addressWas;

    private static final String PAGE = "1 - Main";
    private static final String PREFIX = "owed sync ";

    /** The first file every sync asks for. */
    private static final String DEVICE = "/config/geraet.vrs";

    /** Long enough for a sync the door started to reach the station, which on loopback takes milliseconds. */
    private static final long QUIET_MS = 2500;

    /** All that a layout-switch door says when an editor is open or on its way. */
    private static final List<String> EDITOR_OPEN = Collections.singletonList(I18n.t("autosetup.ui.menuEditorOpen"));

    private LayoutEditor editor;

    private final List<String> made = new ArrayList<>();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Railway opened = Railway.open("live-snapshot");

        sandbox = opened.sandbox;
        model = opened.model;
        ui = opened.ui;

        // A Central Station 2 with no routes file: every sync asks for the device file, then fails before importing
        station = new StandInStation((path, n) -> DEVICE.equals(path)
            ? "[geraet]\ngeraet\n .produkt=Central Station 2\n".getBytes(StandardCharsets.UTF_8) : null);

        addressWas = TestStationAddress.get();

        TestStationAddress.set(station.address());

        Components.settle();

        session = ui.getAutonomySession();

        assertNotNull(session, "no autonomy setup on this railway");

        asOpened = Components.onTheEventThread(session.edits()::snapshotSetup);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        TestStationAddress.set(addressWas);

        try
        {
            if (station != null) station.close();
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    @BeforeMethod
    public void putTheSetupBack() throws Exception
    {
        FrozenEditor.putBack(ui, session, asOpened);

        station.forget();
    }

    @AfterMethod(alwaysRun = true)
    public void closeWhatIsLeft() throws Exception
    {
        FrozenEditor.dispose(editor);

        editor = null;

        Questions.closeAll();

        // A sync owed by a red run would otherwise reach the next claim
        quiet();

        for (String name : made) if (model.getRoute(name) != null) model.deleteRoute(name);

        made.clear();

        Components.run(() -> ui.routeListPanel().refreshRouteList());
    }

    /** An armed route the station carried (locked), so disarming it syncs; listed in the window. */
    private String aStationRoute(String suffix, int sensor, int address) throws Exception
    {
        final String name = PREFIX + suffix;

        model.receiveMessage(Packets.s88(sensor, false));

        assertTrue(Components.waitFor(() -> model.isFeedbackSet(Integer.toString(sensor)), 5000),
            "precondition: sensor " + sensor + " is not known");

        if (model.getRoute(name) != null) model.deleteRoute(name);

        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(address, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(name, commands, sensor, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null),
            "precondition: the route " + name + " was not made");

        made.add(name);

        ((MarklinRoute) model.getRoute(name)).setLocked(true);

        Components.run(() -> ui.routeListPanel().refreshRouteList());

        Components.settle();

        return name;
    }

    /** Disable Automatic Firing from the route's right-click menu, waited out until the route is disarmed. */
    private void disarm(String route) throws Exception
    {
        AbstractButton disable = Components.withText(RouteListDoors.rightClick(ui, route),
            I18n.t("route.ui.menuDisableAutoExecution"));

        assertNotNull(disable, "precondition: the armed route's menu has no Disable Automatic Firing");

        SwingUtilities.invokeLater(disable::doClick);

        assertTrue(Components.waitFor(() -> model.getRoute(route) != null && !model.getRoute(route).isEnabled(), 10000),
            "Disable Automatic Firing with the editor open did not disarm " + route);

        Mouse.closeMenus();
    }

    private void openTheEditor()
    {
        editor = FrozenEditor.editorOn(model, ui, session, PAGE);
    }

    /** How the editor is closed. */
    private enum Closing { SAVE, CANCEL, CLOSE_BOX }

    /** Closes the editor that way, answering Yes to anything asked, and waits until it has gone. */
    private void close(Closing how) throws Exception
    {
        final LayoutEditor closing = editor;

        try (Answering answering = Answering.start(message -> Answering.press(Questions.YES)))
        {
            SwingUtilities.invokeLater(() ->
            {
                if (how == Closing.SAVE) EditorWindow.saveButton(closing).doClick();
                else if (how == Closing.CANCEL) EditorWindow.call(closing, "confirmExit");
                else closing.dispatchEvent(new WindowEvent(closing, WindowEvent.WINDOW_CLOSING));
            });

            assertTrue(Components.waitFor(() -> !closing.isDisplayable(), 20000), how + " did not close the editor");
        }

        editor = null;
    }

    /** Syncs the station has seen since the claim began. */
    private static int syncs()
    {
        return station.requests(DEVICE);
    }

    /** Room for one sync more than there should be to reach the station. */
    private static void quiet()
    {
        Components.waitFor(() -> false, QUIET_MS);
    }

    /** Owes a sync as an edit's door does, and posts what an editor's closing runs. */
    private static void runAnOwedSync()
    {
        owed().set(true);

        SwingUtilities.invokeLater(() -> ui.doSync(null));
    }

    private static AtomicBoolean owed()
    {
        return MainWindow.part(ui, "syncOwed");
    }

    @DataProvider
    public Object[][] closings()
    {
        return new Object[][] {{Closing.SAVE}, {Closing.CANCEL}, {Closing.CLOSE_BOX}};
    }

    /**
     * Disarming a station's route with the editor open is written at once; its sync does not run while the editor is
     * open, says nothing, and runs exactly once after the editor closes, whichever way it is closed.
     *
     * MUTATION: in `TrainControlUI.editorGone`, leave the posted `doSync(null)` out, or in
     * `EditorWindows.editorWindowClosed`, leave out `ui.editorGone()`, and no sync runs after the closing; or in
     * `TrainControlUI.runTheOwedSync`, drop `anEditorIsOpenOrOnItsWay() ||`, and the disarm syncs with the editor open.
     */
    @Test(dataProvider = "closings", timeOut = 120000)
    public void testAnEditsSyncRunsOnceAfterTheEditorCloses(Closing how) throws Exception
    {
        final String route = aStationRoute(how.name().toLowerCase(), 4781, 241);

        openTheEditor();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            disarm(route);

            assertFalse(Components.waitFor(() -> syncs() > 0, QUIET_MS), "the disarm synced with the editor open: "
                + station.log());

            close(how);

            assertTrue(Components.waitFor(() -> syncs() > 0, 20000), "no sync ran after " + how
                + " closed the editor, which the disarm owed; said " + answering.asked());

            quiet();

            assertEquals(syncs(), 1, "the syncs after " + how + ": " + station.log());
            assertEquals(answering.asked(), new ArrayList<String>(), "the disarm or its sync said something");
        }
    }

    /**
     * Two disarms with the editor open owe one sync: one runs after Cancel, not two, and the next editor closing runs
     * none.
     *
     * MUTATION: in `TrainControlUI.syncHolding`, leave out `syncOwed.set(false)`, so the debt is never cleared, and the
     * next Cancel syncs again.
     */
    @Test(timeOut = 120000)
    public void testTwoEditsOweOneSync() throws Exception
    {
        final String first = aStationRoute("first of two", 4782, 242);
        final String second = aStationRoute("second of two", 4783, 243);

        openTheEditor();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            disarm(first);
            disarm(second);

            assertFalse(Components.waitFor(() -> syncs() > 0, QUIET_MS), "a disarm synced with the editor open: "
                + station.log());

            close(Closing.CANCEL);

            assertTrue(Components.waitFor(() -> syncs() > 0, 20000), "no sync ran after Cancel; said " + answering.asked());

            quiet();

            assertEquals(syncs(), 1, "two disarms with the editor open made these syncs after Cancel: " + station.log());

            // Paid once: the next editor closing, with nothing owed, runs none
            openTheEditor();
            close(Closing.CANCEL);

            assertFalse(Components.waitFor(() -> syncs() > 1, QUIET_MS), "the sync paid at the first Cancel ran again at"
                + " the next: " + station.log());
        }
    }

    /**
     * The main window's Sync, pressed with the editor open, is refused with the message and is not run when the editor
     * closes.
     *
     * MUTATION: in `TrainControlUI.doSync`, owe the sync when it refuses (`syncOwed.set(true)` before its `return`), and
     * a sync runs after Cancel.
     */
    @Test(timeOut = 120000)
    public void testAPressedSyncIsRefusedAndNotRunAtClose() throws Exception
    {
        openTheEditor();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            SwingUtilities.invokeLater(() -> ui.doSync(ui));

            assertTrue(answering.awaitAsked(1, 8000), "the Sync pressed with the editor open said nothing");

            assertEquals(answering.asked().get(0), I18n.t("loc.ui.errorEditorOpenNoLinkOrSync"),
                "the Sync pressed with the editor open was not refused for it");

            close(Closing.CANCEL);

            assertFalse(Components.waitFor(() -> syncs() > 0, QUIET_MS * 2), "the refused Sync ran after Cancel: "
                + station.log());
        }
    }

    /**
     * An edit's sync asked for while another sync is running, which may have read the station before the edit, is kept
     * and runs once that sync ends, quietly: a sync that started after the edit is what pays for it.
     *
     * MUTATION: in `TrainControlUI.holdingTheSync`'s `finally`, leave out `if (syncOwed.get()) editorGone();`, and no
     * second sync runs.
     */
    @Test(timeOut = 120000)
    public void testAnEditsSyncIsKeptPastASyncAlreadyRunning() throws Exception
    {
        station.hold("/");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            // A sync from File > Sync's door, held at the station's first file
            new Thread(() -> MainWindow.<Integer>call(ui, "syncWithCS2"), "the sync already running").start();

            assertTrue(Components.waitFor(() -> syncs() == 1, 20000), "precondition: the first sync never reached the"
                + " station: " + station.log());

            // The edit's door, off the event thread as Locomotive Settings' reset is
            Thread door = new Thread(ui::syncAfterAnEdit, "the edit's door");

            door.start();
            door.join(20000);

            station.release();

            assertTrue(Components.waitFor(() -> syncs() > 1, 30000), "the edit's sync was spent on the sync already"
                + " running, which started before the edit; syncs: " + station.log() + ", said " + answering.asked());

            quiet();

            assertEquals(syncs(), 2, "the syncs: " + station.log());
            assertEquals(answering.asked(), new ArrayList<String>(), "the owed sync said something");
        }
        finally
        {
            station.release();
        }
    }

    private static LayoutEditor editorShowing()
    {
        return EditorWindow.editors().stream().filter(LayoutEditor::isShowing).findAny().orElse(null);
    }

    /**
     * A layout-switch door's gate, asked in the same event as Edit, while the editor is on its way and not yet built,
     * refuses.
     *
     * MUTATION: in `RunGates.refuseWhileEditorOpen`, ask `ui.editorWindows().isLayoutEditorOpen()` again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testASwitchDoorIsRefusedWhileAnEditorIsOnItsWay() throws Exception
    {
        final boolean[] out = new boolean[3];

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.run(() ->
            {
                ui.openLayoutEditor(PAGE, Boolean.TRUE, null);

                out[0] = ((RunGates.Main) ui).anEditorIsOpenOrOnItsWay();
                out[1] = ui.editorWindows().isLayoutEditorOpen();
                out[2] = ui.refuseWhileEditorOpen();
            });

            assertTrue(Components.waitFor(() -> editorShowing() != null, 20000), "precondition: the editor never came");

            editor = editorShowing();

            assertTrue(out[0], "precondition: no editor was on its way after Edit");
            assertFalse(out[1], "precondition: the editor was already open in the event that asked for it");
            assertTrue(out[2], "refuseWhileEditorOpen let a layout switch through with an editor on its way; said "
                + answering.asked());
        }
    }

    /**
     * The flag sync threads read to decide whether a sync runs is volatile.
     *
     * MUTATION: drop `volatile` from `TrainControlUI.editorOnItsWay`, and this fails.
     */
    @Test
    public void testTheOnItsWayFlagIsVolatile() throws Exception
    {
        assertTrue(Modifier.isVolatile(Reflect.field(TrainControlUI.class, "editorOnItsWay").getModifiers()),
            "editorOnItsWay is read by sync threads and is not volatile");
    }

    /**
     * A sync owed that a run refuses (the rename-from-station door's tail) is not owed any more: stopping the run and
     * opening and canceling an editor starts no sync.
     *
     * MUTATION: in `doSync`, leave the `syncOwed.set(false)` out of the autonomy refusal, and a sync follows the close.
     */
    @Test(timeOut = 180000)
    public void testASyncARunRefusedIsNotOwedToTheNextEditor() throws Exception
    {
        aRunIsOn(true);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            runAnOwedSync();

            Components.waitFor(() -> !owed().get(), 20000);
            Components.settle();

            aRunIsOn(false);

            assertFalse(owed().get(), "the refused sync is still owed");

            openTheEditor();

            close(Closing.CANCEL);

            assertFalse(Components.waitFor(() -> syncs() > 0, QUIET_MS),
                "a sync a run refused ran at the next editor's close: " + station.log());
        }
        finally
        {
            aRunIsOn(false);
        }
    }

    /** The railway taken for running, with no train moving. */
    private static void aRunIsOn(boolean on) throws Exception
    {
        Reflect.set(Layout.class, model.getAutoLayout(), "running", on);
    }

    /**
     * A sync owed that a run refuses shows no dialog, since nobody pressed Sync and no locomotive is being edited, and
     * the log says it was left for the next Sync.
     *
     * MUTATION: in `doSync`, refuse the owed sync through `refuseWhileAutonomyRunning(c)` as a pressed Sync is, and the
     * "cannot edit locomotives" message shows.
     */
    @Test(timeOut = 120000)
    public void testAnOwedSyncARunRefusesIsLoggedNotShown() throws Exception
    {
        final String left = I18n.t("ui.infoOwedSyncLeftWhileRunning");

        aRunIsOn(true);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            runAnOwedSync();

            assertTrue(Components.waitFor(() -> logText().contains(left), 20000), "the log does not say the owed sync was"
                + " left for the next Sync; said " + answering.asked());

            Components.settle();

            assertEquals(answering.asked(), new ArrayList<String>(), "the run's refusal of an owed sync showed a dialog");
            assertEquals(syncs(), 0, "the refused sync ran: " + station.log());
        }
        finally
        {
            aRunIsOn(false);
        }
    }

    /**
     * With a station rather than a simulation, the sync a door runs after its own edit (Disable Automatic Firing, no
     * editor open) says its failure once, over the main window, as a pressed Sync says it (OB-596).
     *
     * MUTATION: in `TrainControlUI.runTheOwedSync`, leave out the `offerSyncRetry` call, and nothing is said.
     */
    @Test(timeOut = 120000)
    public void testAnEditsSyncThatFailsSaysSoOverTheMainWindow() throws Exception
    {
        final String route = aStationRoute("fails", 4782, 242);

        asAStation(() ->
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
            {
                disarm(route);

                saidTheFailureOnce(answering);
            }
        });
    }

    /**
     * The same for the owed sync an editor's closing runs (`editorGone`'s `doSync(null)`).
     *
     * MUTATION: in `TrainControlUI.runTheOwedSync`, test `synced == -2` for the failure, and nothing is said.
     */
    @Test(timeOut = 120000)
    public void testAnOwedSyncThatFailsSaysSoOverTheMainWindow() throws Exception
    {
        asAStation(() ->
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
            {
                runAnOwedSync();

                saidTheFailureOnce(answering);
            }
        });
    }

    /**
     * A failed sync after an edit says nothing once the main window is closed, as when the application exits.
     *
     * MUTATION: in `TrainControlUI.runTheOwedSync`, drop `!this.disposed`, and the failure is said over a closed window.
     */
    @Test(timeOut = 120000)
    public void testAnOwedSyncThatFailsSaysNothingOnceTheWindowIsGone() throws Exception
    {
        asAStation(() ->
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
            {
                // Only the flag dispose sets: the claims share this window, and a closed one would hold the sync's spinner
                MainWindow.set(ui, "disposed", true);

                // Called here, off the event thread, it returns once the sync is over and its message posted
                ui.syncAfterAnEdit();

                Components.settle();

                assertEquals(syncs(), 1, "the sync did not run once: " + station.log());
                // Settled, a message posted would stand open now, before the answering has seen it
                assertNull(Questions.titled(I18n.t("ui.syncFailedTitle")),
                    "a failed sync spoke with no window to tell");
                assertEquals(answering.asked(), new ArrayList<String>(), "a failed sync spoke with no window to tell");
            }
            finally
            {
                MainWindow.set(ui, "disposed", false);
            }
        });
    }

    /**
     * Retry on a failed owed sync's message runs a pressed Sync, which reads the station's locomotives for the Sync
     * table before it syncs, fails again and says so again over the main window.
     *
     * MUTATION: in `TrainControlUI.runTheOwedSync`, make Retry `() -> { }`, and no second sync runs.
     */
    @Test(timeOut = 120000)
    public void testRetryOnAFailedOwedSyncRunsAPressedSync() throws Exception
    {
        final AtomicInteger owedRead = new AtomicInteger(-1);

        asAStation(() ->
        {
            // Connected for the Retry alone: a pressed Sync reads the station's locomotives only then
            try (Answering answering = Answering.start(message ->
            {
                if (!owedRead.compareAndSet(-1, station.log().size()))
                    return Answering.press(I18n.t("ui.syncFailedCloseButton"));
                model.setNetworkCommState(true);
                return Answering.press(I18n.t("ui.syncFailedRetryButton"));
            }))
            {
                runAnOwedSync();

                assertTrue(answering.awaitAsked(2, 30000), "Retry did not fail and say so again: " + answering.asked()
                    + "; the station saw: " + station.log());

                Components.settle();

                final List<String> log = station.log();

                assertEquals(syncs(), 2, "the syncs: " + log);
                assertEquals(answering.asked(), Arrays.asList(theFailure(), theFailure()),
                    "not the same failure, twice");
                for (Answering.Question q : answering.questions()) assertEquals(q.owner, ui, "not over the main window");
                assertFalse(log.subList(0, owedRead.get()).containsAll(log.subList(owedRead.get(), log.size())),
                    "the Retry read nothing the owed sync did not, so it was not a pressed Sync: " + log);
            }
            finally
            {
                model.setNetworkCommState(false);
            }
        });
    }

    /** Runs `claim` with the session taken for a station's: a simulation's failed syncs are expected and said nowhere. */
    private static void asAStation(Components.Action claim) throws Exception
    {
        StationRig.simulating(model, false);

        try
        {
            claim.run();
        }
        finally
        {
            StationRig.simulating(model, true);
        }
    }

    /** What a failed sync's question says, the last failure's reason in it. */
    private static String theFailure()
    {
        final String why = model.getLastSyncError();

        return I18n.f("ui.syncFailedRetry", why == null ? I18n.t("ui.errorSyncFailedSeeLog") : why);
    }

    /** One failure question, the pressed Sync's own, over the main window, after one sync. */
    private static void saidTheFailureOnce(Answering answering) throws Exception
    {
        assertTrue(answering.awaitAsked(1, 20000), "the failed sync said nothing; the station saw: " + station.log());

        Components.settle();

        assertEquals(syncs(), 1, "the syncs: " + station.log());
        assertEquals(answering.asked(), Collections.singletonList(theFailure()),
            "not the pressed Sync's failure, once");

        final Answering.Question said = answering.questions().get(0);

        assertEquals(said.title, I18n.t("ui.syncFailedTitle"), "not the pressed Sync's title");
        assertEquals(said.owner, ui, "the failure did not hang off the main window");
    }

    /** The main window's log as it shows. */
    private static String logText()
    {
        return Components.onTheEventThread(() -> MainWindow.<LogPanel>part(ui, "logView").text());
    }

    /**
     * Presses a door of the Layouts menu and, in the same event, puts an editor on its way, as an Edit queued behind the
     * click does; lets the door's posted work run, and gives what was said.
     */
    private List<String> pressedWithAnEditorOnItsWay(JMenuItem item) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.run(() ->
            {
                StationRig.fire(item);
                MainWindow.set(ui, "editorOnItsWay", true);
            });

            answering.awaitAsked(1, 20000);
            answering.awaitAsked(2, 2000);
            Components.settle();

            return answering.asked();
        }
        finally
        {
            MainWindow.set(ui, "editorOnItsWay", false);
        }
    }

    private static JMenuItem inTheLayoutsMenu(String key)
    {
        return MainWindow.menuItem(ui, "ui.main.toolbar.layouts", key);
    }

    /**
     * Switch to Central Station Layout with an editor on its way by the time its posted work runs is refused there,
     * with the editor's message alone: the folder and the pages are kept.
     *
     * MUTATION: leave the `refuseWhileEditorOpen()` out of the task `switchCSLayoutMenuItemActionPerformed` posts, and
     * the folder is cleared and the sync refused.
     */
    @Test(timeOut = 120000)
    public void testTheSwitchToTheStationsLayoutAsksAgainInItsPostedWork() throws Exception
    {
        final String folder = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
        final int pages = model.getLayoutList().size();

        assertFalse(folder.isEmpty() || pages == 0, "precondition: no local layout is loaded");

        try
        {
            assertEquals(pressedWithAnEditorOnItsWay(StationRig.switchItem(ui)), EDITOR_OPEN,
                "the switch's posted work went on under an editor on its way");
            assertEquals(model.getLayoutList().size(), pages, "the switch cleared the pages");
            assertEquals(TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, ""), folder,
                "the switch cleared the layout folder");
        }
        finally
        {
            TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, folder);
        }
    }

    /**
     * Create New Layout: the same, before its message and folder chooser.
     *
     * MUTATION: leave the `refuseWhileEditorOpen()` out of the task
     * `LayoutFileActions.initializeLocalLayoutMenuItemActionPerformed` posts, and its message shows.
     */
    @Test(timeOut = 120000)
    public void testCreateNewLayoutAsksAgainInItsPostedWork() throws Exception
    {
        assertEquals(pressedWithAnEditorOnItsWay(inTheLayoutsMenu("ui.main.toolbar.createLayout")), EDITOR_OPEN,
            "Create New Layout's posted work went on under an editor on its way");
    }

    /**
     * Download Central Station Layout, from a station's layout (no folder): the same, before its message and chooser.
     *
     * MUTATION: leave the `refuseWhileEditorOpen()` out of the task `LayoutFileActions.downloadCSLayoutMenuItemActionPerformed`
     * posts, and its message shows.
     */
    @Test(timeOut = 120000)
    public void testDownloadAsksAgainInItsPostedWork() throws Exception
    {
        final String folder = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        // The door downloads only from a station's layout: no folder, pages held
        TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        try
        {
            assertEquals(pressedWithAnEditorOnItsWay(inTheLayoutsMenu("ui.main.toolbar.downloadCSLayout")), EDITOR_OPEN,
                "Download's posted work went on under an editor on its way");
        }
        finally
        {
            TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, folder);
        }
    }

    /**
     * The locomotive CSV import that would change an address is refused with an editor open, with the editor's message,
     * and nothing is written.
     *
     * MUTATION: leave the two `refuseALinkOrSyncWhileEditorOpen` asks out of `LocomotiveCsvImport`, and the address changes.
     */
    @Test(timeOut = 180000)
    public void testTheCsvImportDoesNotReaddressUnderAnEditor() throws Exception
    {
        final String name = "owed sync csv loco";
        final int was = model.newMM2Locomotive(name, 20).getAddress();
        final File file = File.createTempFile("tc-owed", ".csv");

        Files.write(file.toPath(), ("Name,ButtonMappings,DecoderType,Address,PreferredSpeed,TotalRuntime,"
            + "Start Year,End Year,RailwayName,Notes\n" + name + ",,DCC,21,0,0:00:00,0,0,,\n")
            .getBytes(StandardCharsets.UTF_8));

        try
        {
            openTheEditor();

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)).choosing(file))
            {
                final JMenuItem door = MainWindow.menuItem(ui, "ui.main.toolbar.locomotives",
                    "ui.main.toolbar.importFromCSV");

                SwingUtilities.invokeLater(door::doClick);

                assertTrue(answering.awaitAsked(1, 30000), "the import said nothing");

                Components.settle();

                List<String> said = new ArrayList<>(answering.asked());

                assertEquals(said.get(0), I18n.t("loc.ui.errorEditorOpenNoLinkOrSync"), "the import said " + said);
                assertEquals(said.size(), 1, "the import said more than the refusal: " + said);
                assertEquals(model.getLocByName(name).getAddress(), was, "the import re-addressed under an open editor");
            }
        }
        finally
        {
            model.deleteLoc(name);
            file.delete();
        }
    }
}
