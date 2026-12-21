package ui;

import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Display;
import support.Keys;
import support.Reflect;
import support.StandInStation;
import support.StationRig;

/**
 * A Central Station sync can be canceled while it waits for the station's first answer (FR-265): the busy window offers
 * Cancel (Escape and closing the window do the same), control comes back at once and nothing changes; once data flows
 * Cancel grays out and the sync runs to its end.  The start-up notice offers no Cancel: closing the window ends the
 * start (OB-541).  The hang hook is this class's `hang`: a stand-in CS3 whose answer to one path waits until released.
 *
 * @author Adam
 */
public class testCancelingASync
{
    private static final String INFO = "{\"softwareVersion\":\"2.6.1 (Build 3)\"}";

    private static final String LOCOS = "/app/api/locos", DEVICE = "/config/geraet.vrs";

    /** The path the stand-in holds its answer to; null for none. */
    private static volatile String hangOn;

    /** The start of the paths the stand-in drops the connection on; null for none. */
    private static volatile String dropping;

    private static volatile CountDownLatch arrived = new CountDownLatch(1), release = new CountDownLatch(0);

    @BeforeClass
    public static void needsADisplay()
    {
        Display.needed("the busy window and the main window need a display");
        org.traincontrol.gui.widgets.ApplicationLook.installLookAndFeel();
    }

    @AfterMethod(alwaysRun = true)
    public static void stopHanging()
    {
        hangOn = null;
        dropping = null;
        release.countDown();
    }

    /** From now, a request for `path` waits until stopHanging. */
    private static void hang(String path)
    {
        release = new CountDownLatch(1);
        arrived = new CountDownLatch(1);
        hangOn = path;
    }

    private static BiFunction<String, Integer, byte[]> hangingCS3()
    {
        BiFunction<String, Integer, byte[]> base = StandInStation.cs3("260", INFO);

        return (path, n) ->
        {
            if (dropping != null && path.startsWith(dropping)) throw new IllegalStateException("dropped");

            if (path.equals(hangOn))
            {
                arrived.countDown();

                try
                {
                    release.await(60, TimeUnit.SECONDS);
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
            }

            return base.apply(path, n);
        };
    }

    /** The locomotive database, routes and layout pages, as one comparable line. */
    private static String state(MarklinControlStation model)
    {
        List<String> locos = new ArrayList<>(), routes = new ArrayList<>();

        for (String name : model.getLocList())
        {
            Locomotive l = model.getLocByName(name);
            locos.add(name + "@" + l.getAddress() + "/" + l.getDecoderTypeLabel());
        }

        for (String name : model.getRouteList()) routes.add(name + "#" + model.getRoute(name).getId());

        Collections.sort(locos);
        Collections.sort(routes);

        return locos + " | " + routes + " | " + model.getLayoutList();
    }

    /** Waits for every read a cancel left behind to finish against the station, so what it would apply has been. */
    private static void readsEnded()
    {
        assertTrue(Components.waitForThreadsNamed("Central Station read", 30000), "a canceled read never ended");
    }

    /** A rig whose first sync took everything the stand-in has, then lost a locomotive, a route and the pages. */
    private static StationRig rigMissingSome(boolean window) throws Exception
    {
        StationRig rig = new StationRig(Files.createTempDirectory("tc-cancel").toFile(), hangingCS3(), window);

        try
        {
            // The window's own start-up work (its demo layout's sync) ends first, so no sync of the claim races it
            if (window) assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded((TrainControlUI)
                rig.model.getGUI()), "precondition: the window's start-up sync never ended");
            assertTrue(rig.model.syncWithCS2() >= 0, "the first sync failed: " + rig.model.getLastSyncError());
            assertFalse(rig.model.getLocList().isEmpty() || rig.model.getRouteList().isEmpty()
                || rig.model.getLayoutList().isEmpty(), "precondition: the first sync took locomotives, routes and pages");

            rig.model.deleteLoc(rig.model.getLocList().get(0));
            rig.model.deleteRoute(rig.model.getRouteList().get(0));

            return rig;
        }
        catch (Exception | Error e)
        {
            rig.close();
            throw e;
        }
    }

    /**
     * Cancel while the station has not answered returns at once and changes nothing, even once the station answers; a
     * sync that then completes applies as before.
     *
     * MUTATION: have MarklinControlStation.cancelSync return false, and the sync waits for the station.
     */
    @Test
    public void testACanceledSyncReturnsAtOnceAndChangesNothing() throws Exception
    {
        try (StationRig rig = rigMissingSome(false))
        {
            rig.model.clearLayouts();
            String before = state(rig.model);
            rig.takeLog();

            hang(DEVICE);
            FutureTask<Integer> sync = new FutureTask<>(rig.model::syncWithCS2);
            new Thread(sync, "claim's sync").start();
            assertTrue(arrived.await(30, TimeUnit.SECONDS), "the sync never asked for the device file");
            assertTrue(rig.model.isSyncWaiting(), "waiting for the first answer");

            long pressed = System.nanoTime();
            assertTrue(rig.model.cancelSync(), "a sync still reading can be canceled");
            int synced = sync.get(1, TimeUnit.SECONDS);
            assertTrue(System.nanoTime() - pressed < TimeUnit.SECONDS.toNanos(1), "control came back within 1 s");
            assertTrue(synced < 0, "a canceled sync is not a success: " + synced);
            assertEquals(rig.model.getLastSyncError(), I18n.t("loc.syncCanceled"));
            assertTrue(rig.takeLog().contains(I18n.t("loc.syncCanceled")), "the log says it was canceled");

            stopHanging();
            readsEnded();
            assertEquals(state(rig.model), before, "the canceled sync changed nothing, not even once the station answered");
            assertFalse(rig.model.cancelSync(), "nothing left to cancel");

            assertTrue(rig.model.syncWithCS2() >= 0, "the next sync failed: " + rig.model.getLastSyncError());
            assertNotEquals(state(rig.model), before, "a sync that completes applies what it read");
            assertFalse(rig.model.getLayoutList().isEmpty(), "and puts the pages back");
        }
    }

    /**
     * The busy window of a sync that can be given up shows a red X Cancel with its tooltip, enabled while offered and
     * grayed once not; pressing it, Escape or closing the window gives the work up; one with nothing to give up shows no
     * Cancel.
     *
     * MUTATION: leave cancelRow out of the BusyDialog constructor, and no Cancel shows; drop its timer, and it never
     * grays out.
     */
    @Test
    public void testTheBusyWindowShowsCancel() throws Exception
    {
        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        BusyDialog.Closer plain = BusyDialog.showUntilClosed(null, I18n.t("ui.busySyncingWithCS"));
        BusyDialog shown = showing();

        try
        {
            assertNull(Components.withText(shown, I18n.t("ui.cancel")), "nothing to give up, no Cancel");
        }
        finally
        {
            plain.close();
        }
        assertTrue(Components.waitFor(() -> shownNow() == null, 5000), "the plain window did not go");

        AtomicBoolean offered = new AtomicBoolean(true);
        BusyDialog.Closer busy = BusyDialog.showUntilClosed(null, I18n.t("ui.busySyncingWithCS"),
            () -> asked.add("asked"), offered::get, I18n.t("ui.busyCancelTip"));

        try
        {
            shown = showing();
            AbstractButton cancel = Components.withText(shown, I18n.t("ui.cancel"));
            assertNotNull(cancel, "the busy window shows Cancel");
            assertEquals(cancel.getToolTipText(), I18n.t("ui.busyCancelTip"));
            assertNotNull(cancel.getIcon(), "the red X");
            assertTrue(cancel.isEnabled(), "enabled while offered");

            Components.press(cancel);
            final BusyDialog dialog = shown;
            SwingUtilities.invokeAndWait(() -> Keys.press(dialog.getRootPane(), KeyEvent.VK_ESCAPE));
            SwingUtilities.invokeAndWait(() -> dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING)));
            Components.drain(2);
            assertEquals(asked.size(), 3, "Cancel, Escape and the window's close each give the work up: " + asked);
            assertTrue(shown.isShowing(), "the work's own end takes the window down, not the press");

            offered.set(false);
            assertTrue(Components.waitFor(() -> !cancel.isEnabled(), 1000), "grayed once no longer offered");
        }
        finally
        {
            busy.close();
        }
    }

    /**
     * A Cancel whose window goes before the row's first look at whether Cancel is offered stops looking; built, packed
     * and disposed in one event-thread step, so the window is always gone before that first look.
     *
     * MUTATION: stop the row's timer only on a tick after one that saw the row displayable, and this fails.
     */
    @Test
    public void testACancelGoneAtOnceStopsAsking() throws Exception
    {
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        SwingUtilities.invokeAndWait(() ->
        {
            javax.swing.JDialog quick = new javax.swing.JDialog();
            quick.add(BusyDialog.cancelRow(() -> false, () -> asked.incrementAndGet() > 0, null, null));
            quick.pack();
            quick.dispose();
        });

        int then = asked.get();
        assertFalse(Components.waitFor(() -> asked.get() > then, 1000),
            "a gone window's Cancel is still asked whether it is offered, so its timer runs for the whole session");
    }

    /** The busy window on screen, waited for. */
    private static BusyDialog showing()
    {
        Components.waitFor(() -> shownNow() != null, 10000);

        return shownNow();
    }

    /** The busy window on screen now, or null. */
    private static BusyDialog shownNow()
    {
        for (Window w : Window.getWindows())
        {
            if (w instanceof BusyDialog && w.isShowing()) return (BusyDialog) w;
        }

        return null;
    }

    /**
     * Once the station has answered, the sync window's Cancel grays out, Escape does nothing, and the sync runs to its
     * end and applies what it read as before.
     *
     * MUTATION: have MarklinControlStation.isSyncWaiting always answer true, and Cancel stays enabled.
     */
    @Test
    public void testCancelGraysOutOnceDataFlows() throws Exception
    {
        try (StationRig rig = rigMissingSome(true))
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try
            {
                assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui), "precondition: no sync running");
                String before = state(rig.model);

                hang(LOCOS);
                FutureTask<Integer> sync = new FutureTask<>(() -> Reflect.<Integer>call(TrainControlUI.class, ui, "syncWithCS2"));
                new Thread(sync, "claim's sync").start();
                assertTrue(arrived.await(30, TimeUnit.SECONDS), "the sync never asked for the locomotives");

                BusyDialog busy = grayedOnceDataFlows(rig);
                SwingUtilities.invokeAndWait(() -> Keys.press(busy.getRootPane(), KeyEvent.VK_ESCAPE));
                assertFalse(sync.isDone(), "Escape left the sync running");

                stopHanging();
                assertTrue(sync.get(60, TimeUnit.SECONDS) >= 0, "the sync completed: " + rig.model.getLastSyncError());
                assertNotEquals(state(rig.model), before, "and applied what it read");
            }
            finally
            {
                stopHanging();
                testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui);
                SwingUtilities.invokeAndWait(ui::dispose);
            }
        }
    }

    /**
     * Sync's rename check, once the locomotive list starts arriving (its headers in, the rest held back): its Cancel
     * grays out and cancelSync gives nothing up; the check and the sync then run to their end.
     *
     * MUTATION: drop the `WHEN_ANSWERED` call from CS2File.readBody, and Cancel stays enabled while the list arrives.
     */
    @Test
    public void testTheRenameChecksCancelGraysOutOnceTheListArrives() throws Exception
    {
        try (StationRig rig = rigMissingSome(true))
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui), "precondition: no sync running");

                // Connected, so Sync reads the locomotives for its rename check first, behind its own window
                rig.model.setNetworkCommState(true);
                int asked = rig.station.requests(LOCOS);
                rig.station.held = new CountDownLatch(1);
                rig.station.heldAfterHeaders = LOCOS;

                JMenuItem item = (JMenuItem) Reflect.get(TrainControlUI.class, ui, "syncMenuItem");
                SwingUtilities.invokeAndWait(item::doClick);
                assertTrue(Components.waitFor(() -> rig.station.requests(LOCOS) > asked, 30000),
                    "the rename check never asked for the locomotives");

                grayedOnceDataFlows(rig);
            }
            finally
            {
                rig.station.heldAfterHeaders = null;
                rig.station.held.countDown();
                rig.model.setNetworkCommState(false);
                testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui);
                SwingUtilities.invokeAndWait(ui::dispose);
            }
        }
    }

    /** The busy window up, its Cancel grayed within 1 s as data flows, and nothing to give up; the window. */
    private static BusyDialog grayedOnceDataFlows(StationRig rig)
    {
        BusyDialog busy = showing();
        assertNotNull(busy, "the busy window is up");
        AbstractButton cancel = Components.withText(busy, I18n.t("ui.cancel"));
        assertNotNull(cancel, "with its Cancel");
        assertTrue(Components.waitFor(() -> !cancel.isEnabled(), 1000), "grayed once the station's data flows");
        assertFalse(rig.model.isSyncWaiting());
        assertFalse(rig.model.cancelSync(), "a read whose data flows is not given up");
        return busy;
    }

    /** How each door test gives the sync up, on its busy window. */
    private interface GivingUp
    {
        void on(BusyDialog busy) throws Exception;
    }

    /**
     * Locomotives > Sync Database w/ Central Station, with the station hanging: the busy window's Cancel (or Escape, or
     * closing it) gives control back within 1 s, says so in the log, asks nothing, and changes nothing.  The device
     * file hangs in the sync's own window; connected, the locomotives hang first, in the rename check's.
     *
     * MUTATION: in ManualSync.askAndApply, drop the CancellationException catch, and the sync runs after a canceled
     * rename check; drop the cancel argument of TrainControlUI.syncHolding's busy window, and it has no Cancel; join
     * the read in MarklinControlStation.firstAnswer once canceled, and control does not come back.
     */
    @Test
    public void testTheMenusSyncCanBeCanceledEachWay() throws Exception
    {
        try (StationRig rig = rigMissingSome(true))
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try
            {
                assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui), "precondition: no sync running");

                // Connected, so Sync reads the locomotives for its rename check first, behind its own window.  First,
                // while the last sync completed: after a canceled one, the check asks the firmware before the list
                rig.model.setNetworkCommState(true);
                door(rig, ui, LOCOS, busy -> SwingUtilities.invokeAndWait(() ->
                    Keys.press(busy.getRootPane(), KeyEvent.VK_ESCAPE)));
                rig.model.setNetworkCommState(false);
                door(rig, ui, DEVICE, busy -> Components.press(Components.withText(busy, I18n.t("ui.cancel"))));
                door(rig, ui, DEVICE, busy -> SwingUtilities.invokeAndWait(() ->
                    busy.dispatchEvent(new WindowEvent(busy, WindowEvent.WINDOW_CLOSING))));
            }
            finally
            {
                rig.model.setNetworkCommState(false);
                stopHanging();
                testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui);
                SwingUtilities.invokeAndWait(ui::dispose);
            }
        }
    }

    private static void door(StationRig rig, TrainControlUI ui, String path, GivingUp way) throws Exception
    {
        String before = state(rig.model);
        rig.takeLog();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            hang(path);
            JMenuItem item = (JMenuItem) Reflect.get(TrainControlUI.class, ui, "syncMenuItem");
            assertEquals(item.getText(), I18n.t("ui.main.toolbar.syncDBWithCS"));
            SwingUtilities.invokeAndWait(item::doClick);
            assertTrue(arrived.await(30, TimeUnit.SECONDS), "the sync never asked for " + path);

            BusyDialog busy = showing();
            assertNotNull(busy, "the busy window is up while " + path + " hangs");
            AbstractButton cancel = Components.withText(busy, I18n.t("ui.cancel"));
            assertNotNull(cancel, "with Cancel");
            assertEquals(cancel.getToolTipText(), I18n.t("ui.busyCancelTip"), "the sync's Cancel says what it gives up");
            // Offered by the window's 100 ms recheck once the read waits; pressed grayed before that, it did nothing
            assertTrue(Components.waitFor(cancel::isEnabled, 10000), "Cancel is offered while " + path + " hangs");

            long pressed = System.nanoTime();
            way.on(busy);
            AtomicBoolean inFlight = (AtomicBoolean) Reflect.field(TrainControlUI.class, "syncInFlight").get(ui);
            assertTrue(Components.waitFor(() -> !busy.isShowing() && !inFlight.get(), 1000),
                "control came back within 1 s, hanging on " + path);
            assertTrue(System.nanoTime() - pressed < TimeUnit.SECONDS.toNanos(2), "and promptly");

            stopHanging();
            readsEnded();
            Components.drain(2);
            assertEquals(state(rig.model), before, "nothing changed, hanging on " + path);
            assertTrue(rig.takeLog().contains(I18n.t("loc.syncCanceled")), "the log says so, hanging on " + path);
            assertTrue(answering.asked().isEmpty(), "nothing is asked after a Cancel: " + answering.asked());
        }
    }

    /** The application starting with its window, its start-up sync held at the station's first answer. */
    private static FutureTask<StationRig> startingUp() throws Exception
    {
        File root = Files.createTempDirectory("tc-cancel-start").toFile();
        hang(DEVICE);
        FutureTask<StationRig> starting = new FutureTask<>(() -> new StationRig(root, hangingCS3(), true, true));
        new Thread(starting, "claim's start-up").start();
        assertTrue(arrived.await(30, TimeUnit.SECONDS), "the start-up never asked the station");
        return starting;
    }

    /** The window showing the start-up notice. */
    private static TrainControlUI theNotice() throws Exception
    {
        TrainControlUI[] ui = new TrainControlUI[1];
        assertTrue(Components.waitFor(() ->
        {
            for (Window w : Window.getWindows())
                if (w instanceof TrainControlUI && w.isShowing()) ui[0] = (TrainControlUI) w;
            return ui[0] != null;
        }, 10000), "the start-up notice is on screen");
        assertNotNull(Reflect.field(TrainControlUI.class, "contentBehindTheNotice").get(ui[0]),
            "precondition: the window shows the start-up notice");
        return ui[0];
    }

    /** Releases the start, lets it finish and closes what it built. */
    private static void startEnded(FutureTask<StationRig> starting) throws Exception
    {
        stopHanging();
        StationRig rig = starting.get(120, TimeUnit.SECONDS);

        try
        {
            readsEnded();
            SwingUtilities.invokeAndWait(((TrainControlUI) rig.model.getGUI())::dispose);
        }
        finally
        {
            rig.close();
        }
    }

    /** Every file under `root` with its size and time, one per line. */
    private static String files(File root) throws Exception
    {
        try (java.util.stream.Stream<java.nio.file.Path> all = Files.walk(root.toPath()))
        {
            StringBuilder out = new StringBuilder();
            all.filter(Files::isRegularFile).sorted().forEach(p -> out.append(p).append(' ')
                .append(p.toFile().length()).append(' ').append(p.toFile().lastModified()).append('\n'));
            return out.toString();
        }
    }

    /**
     * The start-up notice offers no Cancel while the station hangs, as closing the window ends the start (OB-541).
     *
     * MUTATION: put `BusyDialog.cancelRow` under the notice's spinner again, and the notice shows Cancel.
     */
    @Test
    public void testTheStartUpNoticeOffersNoCancel() throws Exception
    {
        FutureTask<StationRig> starting = startingUp();

        try
        {
            TrainControlUI ui = theNotice();
            // Two turns of the event queue, so a row posted as the sync began is in by now
            SwingUtilities.invokeAndWait(() -> { });
            SwingUtilities.invokeAndWait(() -> { });
            assertNull(Components.withText(ui, I18n.t("ui.cancel")), "the start-up notice shows no Cancel");
        }
        finally
        {
            startEnded(starting);
        }
    }

    /**
     * Closing the window while the start-up waits for the station's first answer ends the application at once, before
     * any window is built, with nothing written to the data folder (OB-541).
     *
     * MUTATION: drop the notice check at the top of `TrainControlUI.WindowClosed`, and the close meets a window with no
     * model yet and nothing ends.
     */
    @Test
    public void testClosingTheWindowWhileStartingEndsTheApplication() throws Exception
    {
        FutureTask<StationRig> starting = startingUp();
        support.NoExit noExit = new support.NoExit();

        try
        {
            TrainControlUI ui = theNotice();
            File data = new File(System.getProperty(org.traincontrol.util.Util.DATA_DIR_PROPERTY));
            String before = files(data);
            List<Throwable> thrown = Collections.synchronizedList(new ArrayList<>());
            System.setSecurityManager(noExit);
            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    ui.dispatchEvent(new WindowEvent(ui, WindowEvent.WINDOW_CLOSING));
                }
                catch (RuntimeException e)
                {
                    thrown.add(e);
                }
            });
            System.setSecurityManager(null);

            assertEquals(noExit.exits(), Collections.singletonList(0), "the close ends the application: " + thrown);
            assertNotNull(Reflect.field(TrainControlUI.class, "contentBehindTheNotice").get(ui),
                "the exit came before the application's window was built");
            assertEquals(files(data), before, "the close wrote nothing to the data folder");
        }
        finally
        {
            System.setSecurityManager(null);
            startEnded(starting);
        }
    }

    /** A local layout folder of four pages, read from a copy. */
    private static final File SWITCH_FROM = support.Scenario.folderFor("cs3-main-layout");

    /**
     * Switch to Central Station Layout canceled while the station hangs keeps the layout left in use with its pages,
     * page list, page window, diagram and the Track Diagram tab shown, and the switch item not grayed as already in
     * use; a Sync after it still shows them (FR-265, OB-535).
     *
     * MUTATION: in TrainControlUI.fetchTheStationsPages, run initializeTrackDiagram for a canceled sync too, and the
     * layout, its pages and its page window are gone, and stay gone after the Sync; pass null to layoutEditingComplete
     * there, and the Locomotive Control tab is shown; post its selection without queuing it behind LayoutGridRenderer,
     * and so it is with the renderer busy.
     */
    @Test
    public void testACanceledSwitchToTheStationsLayoutKeepsTheLayoutLeft() throws Exception
    {
        String[] seen = cancelTheSwitch(false);

        assertEquals(seen[1], seen[0], "the canceled switch did not keep the layout left");
        assertFalse(String.valueOf(seen[4]).contains(I18n.t("ui.main.toolbar.tooltip.alreadyInUse")),
            "the switch item is grayed as already in use: " + seen[4]);
        assertEquals(seen[2], seen[0], "a Sync after the canceled switch does not show the layout's pages");
    }

    /**
     * The same Cancel says the layout was not switched, as Open Layout's does, never that the station has no track
     * diagram (OB-535).
     *
     * MUTATION: in TrainControlUI.fetchTheStationsPages, run initializeTrackDiagram for a canceled sync too, and it says
     * no track diagram could be read.
     */
    @Test
    public void testACanceledSwitchToTheStationsLayoutSaysItWasNotSwitched() throws Exception
    {
        assertEquals(cancelTheSwitch(false)[3], "[" + I18n.t("layout.ui.errorNotSwitchedTryAgain") + "]",
            "what a canceled switch says");
    }

    /**
     * The same Cancel, its repaint finding no page selected (the list not yet following, OB-536), leaves the Track
     * Diagram tab grayed and not shown (OB-535).
     *
     * MUTATION: in TrainControlUI.fetchTheStationsPages, select the tab `tabWas` without asking whether it is enabled,
     * and the grayed tab is shown.
     */
    @Test
    public void testACanceledSwitchShowsNoGrayedTab() throws Exception
    {
        String afterCancel = cancelTheSwitch(true)[1];

        assertTrue(afterCancel.startsWith("on 0 ") && afterCancel.endsWith(" tab false"),
            "the tab shown: " + afterCancel);
    }

    /**
     * After a switch to the station's layout that failed and whose Retry was closed, a repaint after the station's
     * pages are read, before the page list follows them, does not turn the Track Diagram tab back on over the layout
     * left's grid with no page listed (OB-536).
     *
     * MUTATION: in TrainControlUI.repaintLayout, enable the tab before the check for a selected page, and it is enabled
     * with the page list empty.
     */
    @Test
    public void testAFailedSwitchDoesNotShowTheLayoutLeftAfterASync() throws Exception
    {
        try (StationRig rig = onAFolderWithAPageWindow())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try
            {
                String after = failTheSwitchThenSync(rig, ui, false);

                assertTrue(after.contains(" tab false") || !after.contains(" listed []"),
                    "the Track Diagram tab is on over the layout left's grid with no page listed: " + after);
            }
            finally
            {
                closeTheWindows(ui);
            }
        }
    }

    /**
     * The same Sync lists the station's pages and draws the first, with the tab enabled over that page's own squares,
     * not the layout left's (OB-536).
     *
     * MUTATION: in TrainControlUI.followIfReadAgain, follow only where a page was shown, and the page list stays empty;
     * in followThePagesReadAgain, keep the selected index of -1, and no page is drawn.
     */
    @Test
    public void testASyncAfterAFailedSwitchShowsTheStationsPages() throws Exception
    {
        try (StationRig rig = onAFolderWithAPageWindow())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try
            {
                String after = failTheSwitchThenSync(rig, ui, true);

                assertTrue(after.endsWith(" listed " + rig.model.getLayoutList() + " windows [] tab true"),
                    "the Sync did not list the station's pages with the tab on: " + after);
                String grid = Components.onTheEventThread(() ->
                {
                    Object shown = ((javax.swing.JComboBox<?>) Reflect.get(TrainControlUI.class, ui, "LayoutList"))
                        .getSelectedItem();
                    java.util.Set<Object> own = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                    own.addAll(rig.model.getLayout(String.valueOf(shown)).getAll());
                    int squares = 0, others = 0;

                    for (org.traincontrol.gui.layout.LayoutLabel l : labelsIn((java.awt.Container) Reflect.get(
                        TrainControlUI.class, ui, "InnerLayoutPanel")))
                    {
                        if (l.getComponent() == null) continue;
                        squares++;
                        if (!own.contains(l.getComponent())) others++;
                    }

                    return squares > 0 ? others + " of " + squares + " squares not on the shown page" : "no squares";
                });

                assertTrue(grid.startsWith("0 of "), "the grid is not the shown page's: " + grid);
            }
            finally
            {
                closeTheWindows(ui);
            }
        }
    }

    /**
     * After a failed switch left no page, a door's own sync that reads the station's pages lists them and draws the
     * first, as a pressed Sync does (OB-536).
     *
     * MUTATION: in TrainControlUI.syncAndFollow, return when no page is shown after the sync either, and the page list
     * stays empty.
     */
    @Test
    public void testADoorsSyncAfterAFailedSwitchShowsTheStationsPages() throws Exception
    {
        try (StationRig rig = onAFolderWithAPageWindow())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try (Answering answering = failTheSwitch(rig, ui))
            {
                ui.clearLocIcon(rig.model.getLocomotives().get(0));
                assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().isEmpty(), 30000),
                    "precondition: the door's sync did not read the station's pages");
                final String full = " listed " + rig.model.getLayoutList() + " windows [] tab true";
                Components.waitFor(() -> inUse(rig, ui).endsWith(full), 10000);
                support.Settle.theDiagram(ui);

                assertTrue(inUse(rig, ui).endsWith(full), "the door's sync did not list the station's pages with the"
                    + " tab on: " + inUse(rig, ui));
            }
            finally
            {
                closeTheWindows(ui);
            }
        }
    }

    /** Every tile under `c`. */
    private static List<org.traincontrol.gui.layout.LayoutLabel> labelsIn(java.awt.Container c)
    {
        List<org.traincontrol.gui.layout.LayoutLabel> labels = new ArrayList<>();

        for (java.awt.Component k : c.getComponents())
        {
            if (k instanceof org.traincontrol.gui.layout.LayoutLabel) labels.add((org.traincontrol.gui.layout.LayoutLabel) k);
            else if (k instanceof java.awt.Container) labels.addAll(labelsIn((java.awt.Container) k));
        }

        return labels;
    }

    /**
     * A switch that failed, then a Retry canceled, puts the folder back as the railway in use, so a switch that reads
     * afterwards forgets it: the page window opened meanwhile closes (OB-363, OB-535).  The Cancel puts the Track
     * Diagram tab back.
     *
     * MUTATION: in TrainControlUI.initializeTrackDiagram, drop the sourceIsNow, and the folder's page window stays open
     * on the station's layout; in fetchTheStationsPages, leave out selecting the tab `tabWas`, and the Locomotive
     * Control tab is shown.
     */
    @Test
    public void testASwitchAfterARetryCanceledForgetsTheFolder() throws Exception
    {
        try (StationRig rig = onAFolderWithAPageWindow())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();
            final String retry = I18n.f("ui.syncFailedRetry", "\u0000").split("\u0000")[0];
            final String notSwitched = I18n.t("layout.ui.errorNotSwitchedTryAgain");

            try (Answering answering = Answering.start(message -> message.startsWith(retry)
                ? Answering.press(I18n.t("ui.syncFailedRetryButton")) : Answering.pressAt(0)))
            {
                // The first sync fails before it asks the station; the Retry's waits on the device file
                rig.model.debug(true);
                ((java.util.concurrent.atomic.AtomicInteger) Reflect.get(MarklinControlStation.class, rig.model,
                    "failFirstSyncsLeft")).set(1);
                hang(DEVICE);
                javax.swing.JTabbedPane tabs = (javax.swing.JTabbedPane) Reflect.get(TrainControlUI.class, ui,
                    "KeyboardTab");
                SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(1));
                assertTrue(inUse(rig, ui).startsWith("on 1 "), "precondition: the Track Diagram tab is shown");
                pressTheSwitch(ui, null);
                assertTrue(arrived.await(30, TimeUnit.SECONDS), "the Retry never asked the station: " + answering.asked());

                pressCancel();
                assertTrue(Components.waitFor(() -> answering.asked().contains(notSwitched), 10000),
                    "precondition: the canceled Retry did not say so: " + answering.asked());
                stopHanging();
                readsEnded();
                rig.model.debug(false);
                assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().isEmpty(), 10000),
                    "precondition: the folder's pages did not come back");
                support.Settle.theDiagram(ui);
                assertTrue(inUse(rig, ui).startsWith("on 1 "), "the tab shown: " + inUse(rig, ui));

                support.AskingWindows.openThePage(ui);
                Components.settle();
                pressTheSwitch(ui, null);
                assertTrue(Components.waitFor(ui::isRemoteLayout, 10000), "precondition: the second switch did not run");
                assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui), "the second switch never ended");
                Components.drain(3);
                Components.settle();

                String after = inUse(rig, ui);
                assertFalse(rig.model.getLayoutList().isEmpty(), "precondition: the second switch read: " + after);
                assertTrue(after.contains(" windows [] "), "the folder's page window is open on the station's layout: "
                    + after);
            }
            finally
            {
                closeTheWindows(ui);
            }
        }
    }

    /**
     * Switch to Central Station Layout turned away because another sync is running puts everything back, as a Cancel
     * does, and says both that the layout was not switched and that a sync is already running (OB-535).
     *
     * MUTATION: in TrainControlUI.fetchTheStationsPages, take the canceled branch for SYNC_REFUSED alone, and the folder,
     * its pages and its page window are gone.
     */
    @Test
    public void testASwitchWhileASyncRunsPutsEverythingBack() throws Exception
    {
        try (StationRig rig = onAFolderWithAPageWindow())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();
            AtomicBoolean inFlight = (AtomicBoolean) Reflect.field(TrainControlUI.class, "syncInFlight").get(ui);

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                final String before = inUse(rig, ui);
                final List<String> told = java.util.Arrays.asList(I18n.t("layout.ui.errorNotSwitchedTryAgain"),
                    I18n.t("ui.infoSyncAlreadyRunning"));

                // Raised after the door's own check, before its posted half asks for the sync
                pressTheSwitch(ui, () -> inFlight.set(true));
                assertTrue(Components.waitFor(() -> answering.asked().containsAll(told), 10000),
                    "the turned-away switch did not say so: " + answering.asked());
                inFlight.set(false);
                Components.waitFor(() ->
                {
                    try
                    {
                        return before.equals(inUse(rig, ui));
                    }
                    catch (Exception e)
                    {
                        return false;
                    }
                }, 10000);
                Components.settle();

                assertEquals(inUse(rig, ui), before, "the turned-away switch did not put everything back");
                assertEquals(answering.asked().size(), 2, "said more than that: " + answering.asked());
            }
            finally
            {
                inFlight.set(false);
                closeTheWindows(ui);
            }
        }
    }

    /**
     * Switch to Central Station Layout with a layout folder open and the station not answering, then Close on "Sync
     * failed", Escape, the popup's X, Close after two failed Retries, or Close when the station gave its pages and then
     * failed: each brings the folder back, with its pages, page window, tab, title, loaded autonomy setup and standing
     * trains, Edit, Manage Pages and the Autonomy menu, and Switch to Central Station Layout ready to press; nothing more
     * is said (OB-624).  So does a Cancel, after its own message.
     *
     * MUTATION: in TrainControlUI.fetchTheStationsPages, take the branch that reads the folder again for a sync turned
     * away alone, and after Close the folder, its pages, its page window and the setup are gone; leave out its
     * `putBack.run()`, and the folder is gone; say "not switched" for a failed sync too, and a second popup shows.
     */
    @Test(timeOut = 280000)
    public void testCloseAfterAFailedSwitchBringsTheFolderBack() throws Exception
    {
        try (StationRig rig = onARailwayWithTrains())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try
            {
                final String before = everythingOf(rig, ui);
                assertTrue(before.startsWith("on 1 ") && before.endsWith(" edit true manage true autonomy true switch true"),
                    "precondition: the folder's Track Diagram tab is shown, to edit or switch from: " + before);

                for (String way : new String[] {"Close", "Escape", "X", "Retry, Retry, Close", "pages read, Close"})
                {
                    dropping = way.startsWith("pages read") ? "/app/api/automatics" : "/";
                    pressTheItem(ui);

                    for (String press : way.replace("pages read, ", "").split(", ")) answer(syncFailed(), press);

                    Components.waitFor(() -> before.equals(everythingOf(rig, ui)), 30000);
                    Components.settle();
                    support.Settle.theDiagram(ui);

                    assertEquals(everythingOf(rig, ui), before, "after " + way);
                    assertEquals(popups(), new ArrayList<String>(), "more was said after " + way);
                }

                hang(DEVICE);
                pressTheItem(ui);
                assertTrue(arrived.await(30, TimeUnit.SECONDS), "the switch never asked the station");
                pressCancel();
                assertTrue(Components.waitFor(() -> !popups().isEmpty(), 10000), "nothing said after Cancel");
                answer((javax.swing.JDialog) popupWindows().get(0), "X");
                stopHanging();
                readsEnded();
                Components.waitFor(() -> before.equals(everythingOf(rig, ui)), 30000);
                Components.settle();
                assertEquals(everythingOf(rig, ui), before, "after Cancel");

                // The station back: the same item switches
                dropping = null;
                pressTheItem(ui);
                assertTheStationsPages(rig, ui);
            }
            finally
            {
                closeTheWindows(ui);
            }
        }
    }

    /**
     * That popup waits until the folder is drawn again, so that no Retry clears pages still being read; Retry with an
     * editor on its way says so and leaves the folder in use; Retry once the station answers shows the station's pages,
     * the folder's page window and trains gone, with no other popup (OB-624).
     *
     * MUTATION: in TrainControlUI.fetchTheStationsPages, run `say` before layoutEditingComplete for a failed sync too,
     * and the popup shows while the diagram is drawn; have the Retry call `fetchTheStationsPages(putBack, tabWas)`,
     * and an editor on its way does not refuse it; in followThePagesReadAgain, leave out updateLayoutLoaded, and Edit,
     * Manage Pages and the Autonomy menu stay gray.
     */
    @Test(timeOut = 180000)
    public void testARetryAfterAFailedSwitchSwitchesOrLeavesTheFolder() throws Exception
    {
        try (StationRig rig = onARailwayWithTrains())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();
            java.lang.reflect.Field onItsWay = Reflect.field(TrainControlUI.class, "editorOnItsWay");

            try
            {
                final String before = everythingOf(rig, ui);

                final CountDownLatch busy = failWithTheDrawingHeld(rig, ui);
                List<String> early = popups();
                busy.countDown();
                assertEquals(early, new ArrayList<String>(), "Retry was offered before the folder was drawn again");
                javax.swing.JDialog failed = syncFailed();
                onItsWay.setBoolean(ui, true);
                answer(failed, "Retry");
                assertTrue(Components.waitFor(() -> !popups().isEmpty(), 10000), "the refused Retry said nothing");
                assertEquals(popups(), Collections.singletonList(I18n.t("autosetup.ui.menuEditorOpen")),
                    "what a Retry with an editor on its way says");
                onItsWay.setBoolean(ui, false);
                answer((javax.swing.JDialog) popupWindows().get(0), "X");
                assertEquals(everythingOf(rig, ui), before, "the refused Retry changed the layout in use");

                pressTheItem(ui);
                failed = syncFailed();
                dropping = null;
                answer(failed, "Retry");
                assertTheStationsPages(rig, ui);
            }
            finally
            {
                onItsWay.setBoolean(ui, false);
                closeTheWindows(ui);
            }
        }
    }

    /**
     * The switch pressed again before that popup shows, the station back by then: the station's layout stays, and the
     * first press's "Sync failed" does not come up over it (OB-624).
     *
     * MUTATION: in TrainControlUI.fetchTheStationsPages, run `say` whatever LAYOUT_FOLDER holds, and it does.
     */
    @Test(timeOut = 180000)
    public void testASwitchPressedAgainBeforeThePopupThatWorksSaysNothing() throws Exception
    {
        withTrains((rig, ui) ->
        {
            final CountDownLatch busy = failWithTheDrawingHeld(rig, ui);
            dropping = null;
            pressTheItem(ui);
            assertTrue(Components.waitFor(() -> ui.isRemoteLayout() && !rig.model.getLayoutList().isEmpty(), 30000),
                "precondition: the second press read no pages");
            assertEquals(popups(), new ArrayList<String>(), "precondition: the first press's popup is still to come");
            busy.countDown();
            // Drawn after the first press's popup would come, which is closed so that a failure ends the claim
            Components.waitFor(() -> !popups().isEmpty() || inUse(rig, ui).endsWith(" tab true"), 30000);
            Components.settle();
            List<String> said = popups();
            for (Window w : popupWindows()) answer((javax.swing.JDialog) w, "X");
            assertEquals(said, new ArrayList<String>(), "the first press's failure is said over the station's layout");
            assertTheStationsPages(rig, ui);
        });
    }

    /**
     * The station failing while the folder cannot be read either, a USB stick pulled out: once the folder is back, a Sync
     * lists its pages, Edit, Manage Pages and the Autonomy menu can be pressed, and the setup loads again (OB-624).
     *
     * MUTATION: in TrainControlUI.followThePagesReadAgain, keep the page list when no page was read, or leave out
     * updateLayoutLoaded, and they stay gray.
     */
    @Test(timeOut = 180000)
    public void testTheControlsComeBackWithAFolderThatCouldNotBeRead() throws Exception
    {
        withTrains((rig, ui) ->
        {
            final String before = everythingOf(rig, ui), setup = ui.getActiveDiagramConfiguration();
            final List<String> pages = rig.model.getLayoutList();
            java.nio.file.Path index = java.nio.file.Paths.get(org.traincontrol.util.Preference.LAYOUT_FOLDER.text(),
                "config", "gleisbild.cs2");
            java.nio.file.Path away = index.resolveSibling("away");
            Files.move(index, away);
            dropping = "/";
            pressTheItem(ui);
            answer(syncFailed(), "Close");
            Components.settle();
            String gone = everythingOf(rig, ui);
            assertTrue(gone.contains(" [] listed ") && gone.endsWith(" edit false manage false autonomy false switch true"),
                "precondition: no page, so nothing to edit: " + gone);

            Files.move(away, index);
            dropping = null;
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(Components.waitFor(() -> !popups().isEmpty(), 60000), "the Sync said nothing");
            answer((javax.swing.JDialog) popupWindows().get(0), "X");
            final String controls = " listed " + pages + " windows [] tab true", four = before.substring(before
                .lastIndexOf(" edit "));
            Components.waitFor(() -> everythingOf(rig, ui).contains(controls) && everythingOf(rig, ui).endsWith(four), 30000);
            support.Settle.theDiagram(ui);
            String back = everythingOf(rig, ui);
            assertTrue(back.contains(controls) && back.endsWith(four), "after the Sync: " + back + "; before: " + before);

            SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(setup, false));
            assertTrue(Components.waitFor(() -> before.substring(before.indexOf(" title ")).equals(everythingOf(rig, ui)
                .substring(everythingOf(rig, ui).indexOf(" title "))), 30000), "the setup did not load again: "
                + everythingOf(rig, ui) + "; before: " + before);
        });
    }

    /** Runs `claim` on `onARailwayWithTrains`. */
    private static void withTrains(testTheSyncSaysWhenPartOfTheDataWasNotRead.OnTheWindow claim) throws Exception
    {
        try (StationRig rig = onARailwayWithTrains())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try
            {
                claim.run(rig, ui);
            }
            finally
            {
                closeTheWindows(ui);
            }
        }
    }

    /** Presses the switch, the station dropping, with the renderer busy: the folder read again, its popup still to come. */
    private static CountDownLatch failWithTheDrawingHeld(StationRig rig, TrainControlUI ui) throws Exception
    {
        final CountDownLatch busy = holdTheRenderer(ui);

        dropping = "/";
        pressTheItem(ui);
        assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().isEmpty()
            && rig.model.getLastSyncError() != null, 30000), "the folder's pages were not read again");
        Components.settle();

        return busy;
    }

    /** Presses the sync window's Cancel, the station hanging. */
    private static void pressCancel()
    {
        AbstractButton cancel = Components.withText(showing(), I18n.t("ui.cancel"));

        assertTrue(Components.waitFor(cancel::isEnabled, 5000), "precondition: Cancel is offered");
        Components.press(cancel);
    }

    /** Keeps the diagram's renderer busy until the latch answered opens. */
    private static CountDownLatch holdTheRenderer(TrainControlUI ui) throws Exception
    {
        final CountDownLatch busy = new CountDownLatch(1);

        ((java.util.concurrent.ExecutorService) Reflect.get(TrainControlUI.class, ui, "LayoutGridRenderer"))
            .submit(() -> busy.await(30, TimeUnit.SECONDS));

        return busy;
    }

    /** The switch read: the station's pages listed and drawn, no page window, no train of the folder's, no popup. */
    private static void assertTheStationsPages(StationRig rig, TrainControlUI ui) throws Exception
    {
        assertTrue(Components.waitFor(() -> ui.isRemoteLayout() && !rig.model.getLayoutList().isEmpty()
            && inUse(rig, ui).endsWith(" listed " + rig.model.getLayoutList() + " windows [] tab true"), 60000),
            "the station's pages did not show: " + inUse(rig, ui) + ", popups " + popups());
        assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui), "the switch's sync never ended");
        support.Settle.theDiagram(ui);

        assertTrue(inUse(rig, ui).startsWith("on 1  " + rig.model.getLayoutList()), "not on the station's diagram: "
            + inUse(rig, ui));
        assertEquals(trains(rig), new ArrayList<String>(), "the folder's trains still stand");
        assertEquals(popups(), new ArrayList<String>(), "more was said");
    }

    /** A connected window on a copy of the frozen railway, its setup loaded and trains standing, a page window open. */
    private static StationRig onARailwayWithTrains() throws Exception
    {
        StationRig rig = new StationRig(Files.createTempDirectory("tc-failed-switch").toFile(), hangingCS3(), true,
            true, support.Scenario.folderFor("live-snapshot"));

        // The start-up says which of the setup's trains the database lacks
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            // On the wire as a connected user is, which the Switch item asks
            Reflect.set(MarklinControlStation.class, rig.model, "simulation", false);
            rig.model.setNetworkCommState(true);
            assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui), "precondition: no sync running");
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(ui::getActiveDiagramConfiguration) != null
                && !trains(rig).isEmpty(), 30000), "precondition: the frozen railway's setup is loaded, trains standing");
            support.AskingWindows.openThePage(ui);
            javax.swing.JTabbedPane tabs = support.WindowField.of(ui, "KeyboardTab");
            SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(1));
            ui.repaintPathLabel();
            Components.settle();
            support.Settle.theDiagram(ui);
            assertEquals(popups(), new ArrayList<String>(), "precondition: no popup of the start-up's");

            return rig;
        }
        catch (Exception | Error e)
        {
            rig.close();
            throw e;
        }
    }

    private static List<String> trains(StationRig rig)
    {
        return testOpenLayoutLeavesTheOldTrainsBehind.standing(rig.model.getAutoLayoutIfLoaded());
    }

    /** As `inUse`, then the title, the loaded configuration, the trains, and whether four controls can be pressed. */
    private static String everythingOf(StationRig rig, TrainControlUI ui)
    {
        return inUse(rig, ui) + Components.onTheEventThread(() -> " title " + ui.getTitle() + " setup "
            + ui.getActiveDiagramConfiguration() + " trains " + trains(rig) + " edit " + ((AbstractButton) Reflect.get(
            TrainControlUI.class, ui, "editLayoutButton")).isEnabled() + " manage "
            + ui.layoutMenus().managePagesItem().isEnabled() + " autonomy " + ((java.awt.Component) Reflect.get(
            TrainControlUI.class, ui, "autonomyMenu")).isEnabled() + " switch " + switchItem(ui).isEnabled());
    }

    private static JMenuItem switchItem(TrainControlUI ui) throws Exception
    {
        return (JMenuItem) Reflect.get(TrainControlUI.class, ui, "switchCSLayoutMenuItem");
    }

    /** Presses the menu item itself, which must be enabled; its popups block, so the press is posted. */
    private static void pressTheItem(TrainControlUI ui) throws Exception
    {
        JMenuItem item = switchItem(ui);

        assertTrue(Components.waitFor(item::isEnabled, 10000), "Switch to Central Station Layout is grayed: "
            + item.getToolTipText());
        Components.press(item);
    }

    /** The "Sync failed" popup once it shows, alone. */
    private static javax.swing.JDialog syncFailed()
    {
        final String title = I18n.t("ui.syncFailedTitle");

        assertTrue(Components.waitFor(() -> popupWindows().stream().anyMatch(w -> title.equals(((javax.swing.JDialog) w)
            .getTitle())), 60000), "no Sync failed popup; showing " + popups());
        assertEquals(popupWindows().size(), 1, "Sync failed is not the only popup: " + popups());

        return (javax.swing.JDialog) popupWindows().get(0);
    }

    /** Presses Retry or Close, or Escape or the window's X, on a popup, and waits for it to go. */
    private static void answer(javax.swing.JDialog popup, String press) throws Exception
    {
        if (press.equals("Escape")) Keys.press(Components.find(popup, javax.swing.JOptionPane.class, null),
            KeyEvent.VK_ESCAPE);
        else if (press.equals("X")) SwingUtilities.invokeLater(() -> popup.dispatchEvent(new WindowEvent(popup,
            WindowEvent.WINDOW_CLOSING)));
        else Components.press((AbstractButton) Components.withText(popup, I18n.t(press.equals("Retry")
            ? "ui.syncFailedRetryButton" : "ui.syncFailedCloseButton")));

        assertTrue(Components.waitFor(() -> !popup.isShowing(), 10000), press + " did not close the popup");
    }

    /** Every message popup showing. */
    private static List<Window> popupWindows()
    {
        return Components.onTheEventThread(() ->
        {
            List<Window> out = new ArrayList<>();

            for (Window w : Window.getWindows()) if (w instanceof javax.swing.JDialog && w.isShowing()
                && Components.find(w, javax.swing.JOptionPane.class, null) != null) out.add(w);

            return out;
        });
    }

    /** What each says. */
    private static List<String> popups()
    {
        List<String> out = new ArrayList<>();

        for (Window w : popupWindows())
        {
            Object message = Components.find(w, javax.swing.JOptionPane.class, null).getMessage();

            // A message of components says what its texts say
            out.add(!(message instanceof java.awt.Component) ? String.valueOf(message) : Components.all(w,
                javax.swing.text.JTextComponent.class, null).stream().map(t -> t.getText()).collect(
                java.util.stream.Collectors.joining("\n")));
        }

        return out;
    }

    /** A window on a copy of SWITCH_FROM, read and drawn, with a page window open. */
    private static StationRig onAFolderWithAPageWindow() throws Exception
    {
        StationRig rig = new StationRig(Files.createTempDirectory("tc-cancel-switch").toFile(), hangingCS3(), true,
            false, SWITCH_FROM);

        try
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();
            assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui), "precondition: no sync running");
            assertTrue(rig.model.syncWithCS2() >= 0, "precondition: the folder's sync failed");
            SwingUtilities.invokeAndWait(() -> Reflect.call(TrainControlUI.class, ui, "initializeTrackDiagram", false));
            Components.drain(3);
            support.AskingWindows.openThePage(ui);
            Components.settle();
            assertFalse(rig.model.getLayoutList().isEmpty(), "precondition: the folder's pages were read");

            return rig;
        }
        catch (Exception | Error e)
        {
            rig.close();
            throw e;
        }
    }

    private static void closeTheWindows(TrainControlUI ui) throws Exception
    {
        stopHanging();
        testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui);
        SwingUtilities.invokeAndWait(() ->
        {
            for (Window w : Window.getWindows()) if (w instanceof org.traincontrol.gui.layout.LayoutPopupWindow) w.dispose();
            ui.dispose();
        });
    }

    /** The layout in use as the window shows it: tab shown, folder, pages, page list, page windows, diagram tab. */
    private static String inUse(StationRig rig, TrainControlUI ui)
    {
        return Components.onTheEventThread(() ->
        {
            javax.swing.JComboBox<?> list = (javax.swing.JComboBox<?>) Reflect.get(TrainControlUI.class, ui, "LayoutList");
            List<String> listed = new ArrayList<>(), windows = new ArrayList<>();

            for (int i = 0; i < list.getItemCount(); i++) listed.add(String.valueOf(list.getItemAt(i)));

            for (Window w : Window.getWindows())
            {
                if (w instanceof org.traincontrol.gui.layout.LayoutPopupWindow && w.isShowing())
                    windows.add(((org.traincontrol.gui.layout.LayoutPopupWindow) w).getLayoutTitle());
            }

            return "on " + ((javax.swing.JTabbedPane) Reflect.get(TrainControlUI.class, ui, "KeyboardTab")).getSelectedIndex()
                + " " + org.traincontrol.util.Preference.LAYOUT_FOLDER.text() + " " + rig.model.getLayoutList() + " listed "
                + listed + " windows " + windows + " tab "
                + ((javax.swing.JTabbedPane) Reflect.get(TrainControlUI.class, ui, "KeyboardTab")).isEnabledAt(1);
        });
    }

    /**
     * Runs Switch to Central Station Layout's own handler, the item being grayed in a simulation, then `then` (null for
     * nothing) in the same event-thread turn, before the handler's posted half.
     */
    private static void pressTheSwitch(TrainControlUI ui, Runnable then) throws Exception
    {
        java.lang.reflect.Method door = TrainControlUI.class.getDeclaredMethod("switchCSLayoutMenuItemActionPerformed",
            java.awt.event.ActionEvent.class);
        door.setAccessible(true);
        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                door.invoke(ui, (Object) null);
                if (then != null) then.run();
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });
    }

    /** Presses Sync and waits for it to end and say so. */
    private static void sync(TrainControlUI ui, Answering answering) throws Exception
    {
        int said = answering.asked().size();

        SwingUtilities.invokeLater(() -> ui.doSync(ui));
        assertTrue(Components.waitFor(() -> answering.asked().size() > said, 30000), "the Sync said nothing");
        assertTrue(testTheSyncSaysWhenPartOfTheDataWasNotRead.syncEnded(ui), "the Sync never ended");
        Components.settle();
    }

    /**
     * Switches from a folder with a page window to the station's layout while it hangs, cancels, the grid renderer busy
     * until the Cancel's refresh ends, then Syncs with the station answering: the layout before, after the Cancel,
     * after the Sync, what the Cancel said, the item's tooltip.  `noPageSelected` empties the page list's selection
     * before the renderer goes on, and skips the Sync.
     */
    private static String[] cancelTheSwitch(boolean noPageSelected) throws Exception
    {
        try (StationRig rig = onAFolderWithAPageWindow())
        {
            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                javax.swing.JTabbedPane tabs = (javax.swing.JTabbedPane) Reflect.get(TrainControlUI.class, ui,
                    "KeyboardTab");
                SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(1));
                final String before = inUse(rig, ui);
                assertTrue(before.startsWith("on 1 "), "precondition: the Track Diagram tab is shown: " + before);

                hang(DEVICE);
                pressTheSwitch(ui, null);
                assertTrue(arrived.await(30, TimeUnit.SECONDS), "the switch never asked the station");

                // As pictures slow to decode hold it
                final CountDownLatch busy = holdTheRenderer(ui);
                pressCancel();
                assertTrue(Components.waitFor(() -> !answering.asked().isEmpty(), 10000), "nothing said after Cancel");
                stopHanging();
                readsEnded();
                java.util.concurrent.atomic.AtomicInteger refreshes = (java.util.concurrent.atomic.AtomicInteger)
                    Reflect.get(TrainControlUI.class, ui, "refreshesUnderWay");
                assertTrue(Components.waitFor(() -> refreshes.get() == 0, 10000), "the Cancel's refresh never ended");
                javax.swing.JComboBox<?> list = (javax.swing.JComboBox<?>) Reflect.get(TrainControlUI.class, ui,
                    "LayoutList");
                if (noPageSelected) SwingUtilities.invokeAndWait(() -> list.setSelectedIndex(-1));
                busy.countDown();
                support.Settle.theDiagram(ui);

                String afterCancel = inUse(rig, ui), asked = answering.asked().toString();
                String tip = Components.onTheEventThread(() -> ((JMenuItem) Reflect.get(TrainControlUI.class, ui,
                    "switchCSLayoutMenuItem")).getToolTipText());

                if (!noPageSelected) sync(ui, answering);

                return new String[] {before, afterCancel, inUse(rig, ui), asked, tip};
            }
            finally
            {
                closeTheWindows(ui);
            }
        }
    }

    /**
     * Fails a switch to the station's layout, closes its Retry popup, then presses Sync, or reads the station through
     * the model and repaints: the layout the window shows then.
     */
    private static String failTheSwitchThenSync(StationRig rig, TrainControlUI ui, boolean pressSync) throws Exception
    {
        try (Answering answering = failTheSwitch(rig, ui))
        {
            if (pressSync) sync(ui, answering);
            else
            {
                assertTrue(rig.model.syncWithCS2() >= 0, "precondition: the station's sync failed");
                ui.repaintLayout();
                Components.settle();
            }
            assertFalse(rig.model.getLayoutList().isEmpty(), "precondition: the Sync read the station's pages");

            return inUse(rig, ui);
        }
    }

    /**
     * Fails a switch to the station's layout, no layout folder in use, so its Close leaves no page (OB-624), and closes
     * its Retry popup; the answering goes on until closed.
     */
    private static Answering failTheSwitch(StationRig rig, TrainControlUI ui) throws Exception
    {
        final String retry = I18n.f("ui.syncFailedRetry", "\u0000").split("\u0000")[0];
        final String close = I18n.t("ui.syncFailedCloseButton");
        Answering answering = Answering.start(message -> message.startsWith(retry) ? Answering.press(close)
            : Answering.pressAt(0));

        try
        {
            StationRig.layoutFolder("");
            rig.model.debug(true);
            ((java.util.concurrent.atomic.AtomicInteger) Reflect.get(MarklinControlStation.class, rig.model,
                "failFirstSyncsLeft")).set(1);

            pressTheSwitch(ui, null);
            assertTrue(Components.waitFor(() -> answering.asked().stream().anyMatch(m -> m.startsWith(retry)), 30000),
                "precondition: the switch did not fail with Retry: " + answering.asked());
            Components.settle();
            rig.model.debug(false);
            assertTrue(inUse(rig, ui).endsWith(" listed [] windows [] tab false"), "precondition: the failed switch "
                + "left no page: " + inUse(rig, ui));

            return answering;
        }
        catch (Exception | Error e)
        {
            answering.close();
            throw e;
        }
    }
}
