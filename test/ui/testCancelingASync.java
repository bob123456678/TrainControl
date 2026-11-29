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
import java.util.logging.Handler;
import java.util.logging.Logger;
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
import support.LogTap;
import support.Reflect;
import support.StandInStation;
import support.StationRig;

/**
 * A Central Station sync can be canceled while it waits for the station's first answer (FR-265): the busy window offers
 * Cancel (Escape and closing the window do the same), control comes back at once and nothing changes; once data flows
 * Cancel grays out and the sync runs to its end; a canceled start-up goes on as if the station had not answered.  The
 * hang hook is this class's `hang`: a stand-in CS3 whose answer to one path waits until released.
 *
 * @author Adam
 */
public class testCancelingASync
{
    private static final String INFO = "{\"softwareVersion\":\"2.6.1 (Build 3)\"}";

    private static final String LOCOS = "/app/api/locos", DEVICE = "/config/geraet.vrs";

    /** The path the stand-in holds its answer to; null for none. */
    private static volatile String hangOn;

    private static volatile CountDownLatch arrived = new CountDownLatch(1), release = new CountDownLatch(0);

    @BeforeClass
    public static void needsADisplay()
    {
        Display.needed("the busy window and the main window need a display");
    }

    @AfterMethod(alwaysRun = true)
    public static void stopHanging()
    {
        hangOn = null;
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
            () -> asked.add("asked"), offered::get);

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
            quick.add(BusyDialog.cancelRow(() -> false, () -> asked.incrementAndGet() > 0, null));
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
                FutureTask<Integer> sync = new FutureTask<>(ui::syncWithCS2);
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
     * rename check; drop the cancel argument of TrainControlUI.syncHolding's busy window, and it has no Cancel.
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
            assertNotNull(Components.withText(busy, I18n.t("ui.cancel")), "with Cancel");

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

    /**
     * Cancel on the start-up notice, while the station hangs, goes on as if the station had not answered (in a
     * simulation, the not-connected notice and no question), with nothing from the sync applied.
     *
     * MUTATION: leave out the constructor's `view.offerToCancelTheSync`, and the notice has no Cancel.
     */
    @Test
    public void testACanceledStartUpGoesOnAsIfTheStationHadNotAnswered() throws Exception
    {
        List<String> logged = Collections.synchronizedList(new ArrayList<>());
        Handler tap = LogTap.messagesInto(logged);
        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);
        File root = Files.createTempDirectory("tc-cancel-start").toFile();
        hang(DEVICE);
        FutureTask<StationRig> starting = new FutureTask<>(() -> new StationRig(root, hangingCS3(), true, true));
        new Thread(starting, "claim's start-up").start();
        StationRig rig = null;

        try
        {
            assertTrue(arrived.await(30, TimeUnit.SECONDS), "the start-up never asked the station");
            AbstractButton[] cancel = new AbstractButton[1];
            assertTrue(Components.waitFor(() ->
            {
                for (Window w : Window.getWindows())
                {
                    if (w instanceof TrainControlUI && w.isShowing())
                        cancel[0] = Components.withText(w, I18n.t("ui.cancel"));
                }
                return cancel[0] != null;
            }, 10000), "the start-up notice shows Cancel");

            Components.press(cancel[0]);
            assertTrue(Components.waitFor(() -> logged.contains(I18n.t("log.csNotConnected")), 1000),
                "the start went on, not connected, within 1 s");
            assertTrue(logged.contains(I18n.t("loc.syncCanceled")), "the log says it was canceled");

            stopHanging();
            rig = starting.get(120, TimeUnit.SECONDS);
            readsEnded();
            assertEquals(state(rig.model), "[] | [] | []", "nothing from the canceled sync was applied");

            TrainControlUI ui = (TrainControlUI) rig.model.getGUI();
            SwingUtilities.invokeAndWait(ui::dispose);
        }
        finally
        {
            stopHanging();
            Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);
            // A start that failed its claim still ends, now released, and its rig is closed
            if (rig == null)
            {
                try
                {
                    rig = starting.get(120, TimeUnit.SECONDS);
                }
                catch (Exception e)
                {
                    rig = null;
                }
            }
            if (rig != null) rig.close();
        }
    }
}
