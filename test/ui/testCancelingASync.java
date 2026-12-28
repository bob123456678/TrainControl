package ui;

import java.awt.Component;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import javax.swing.text.JTextComponent;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import org.traincontrol.util.Util;
import support.Answering;
import support.Components;
import support.Display;
import support.Keys;
import support.MainWindow;
import support.NoExit;
import support.PageWindow;
import support.Questions;
import support.Scenario;
import support.Settle;
import support.StandInStation;
import support.StationRig;

/**
 * A Central Station sync can be canceled while it waits for the station's first answer (FR-265): the busy window offers
 * Cancel (Escape and closing the window do the same), control comes back at once and nothing changes; once data flows
 * Cancel grays out and the sync runs to its end.  The start-up notice offers no Cancel: closing the window ends the
 * start (OB-541).  The station hangs or drops as `StandInStation.hold` and `dropping` say.
 *
 * @author Adam
 */
public class testCancelingASync
{
    private static final String LOCOS = "/app/api/locos", DEVICE = "/config/geraet.vrs";
    private static final String CANCEL = I18n.t("ui.cancel");
    private static final String NOT_SWITCHED = I18n.t("layout.ui.errorNotSwitchedTryAgain");

    /** How the question after a failed switch begins, which offers Retry. */
    private static final String FAILED = I18n.f("ui.syncFailedRetry", "\u0000").split("\u0000")[0];

    /** A local layout folder of four pages, read from a copy. */
    private static final File SWITCH_FROM = Scenario.folderFor("cs3-main-layout");

    @BeforeClass
    public static void needsADisplay()
    {
        Display.needed("the busy window and the main window need a display");

        ApplicationLook.installLookAndFeel();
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
            rig.station.hold(DEVICE);

            FutureTask<Integer> sync = started(rig.model::syncWithCS2);

            assertTrue(rig.station.awaitHeld(), "the sync never asked for the device file");
            assertTrue(rig.model.isSyncWaiting(), "waiting for the first answer");

            long pressed = System.nanoTime();

            assertTrue(rig.model.cancelSync(), "a sync still reading can be canceled");

            int synced = sync.get(1, TimeUnit.SECONDS);

            assertTrue(System.nanoTime() - pressed < TimeUnit.SECONDS.toNanos(1), "control came back within 1 s");
            assertTrue(synced < 0, "a canceled sync is not a success: " + synced);
            assertEquals(rig.model.getLastSyncError(), I18n.t("loc.syncCanceled"));
            assertTrue(rig.takeLog().contains(I18n.t("loc.syncCanceled")), "the log says it was canceled");

            theStationAnswersAgain(rig.station);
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
        BusyDialog.Closer plain = BusyDialog.showUntilClosed(null, I18n.t("ui.busySyncingWithCS"));

        try
        {
            assertNull(cancelIn(theBusyWindow()), "nothing to give up, no Cancel");
        }
        finally
        {
            plain.close();
        }

        assertTrue(Components.waitFor(() -> StationRig.busyWindow() == null, 5000), "the plain window did not go");

        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean offered = new AtomicBoolean(true);
        BusyDialog.Closer busy = BusyDialog.showUntilClosed(null, I18n.t("ui.busySyncingWithCS"),
            () -> asked.add("asked"), offered::get, I18n.t("ui.busyCancelTip"));

        try
        {
            BusyDialog shown = theBusyWindow();
            AbstractButton cancel = cancelIn(shown);

            assertNotNull(cancel, "the busy window shows Cancel");
            assertEquals(cancel.getToolTipText(), I18n.t("ui.busyCancelTip"));
            assertNotNull(cancel.getIcon(), "the red X");
            assertTrue(cancel.isEnabled(), "enabled while offered");

            Components.press(cancel);
            pressEscape(shown);
            pressTheCloseBox(shown);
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
        AtomicInteger asked = new AtomicInteger();

        Components.run(() ->
        {
            JDialog quick = new JDialog();

            quick.add(BusyDialog.cancelRow(() -> false, () -> asked.incrementAndGet() > 0, null, null));
            quick.pack();
            quick.dispose();
        });

        int then = asked.get();

        assertFalse(Components.waitFor(() -> asked.get() > then, 1000),
            "a gone window's Cancel is still asked whether it is offered, so its timer runs for the whole session");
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
        rigMissingSome(true).onItsWindow((rig, ui) ->
        {
            String before = state(rig.model);

            rig.station.hold(LOCOS);

            FutureTask<Integer> sync = started(() -> MainWindow.<Integer>call(ui, "syncWithCS2"));

            assertTrue(rig.station.awaitHeld(), "the sync never asked for the locomotives");
            pressEscape(grayedOnceDataFlows(rig));
            assertFalse(sync.isDone(), "Escape left the sync running");

            rig.station.release();
            assertTrue(sync.get(60, TimeUnit.SECONDS) >= 0, "the sync completed: " + rig.model.getLastSyncError());
            assertNotEquals(state(rig.model), before, "and applied what it read");
        });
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
        rigMissingSome(true).onItsWindow((rig, ui) ->
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                // Connected, so Sync reads the locomotives for its rename check first, behind its own window
                rig.model.setNetworkCommState(true);

                int asked = rig.station.requests(LOCOS);

                rig.station.held = new CountDownLatch(1);
                rig.station.heldAfterHeaders = LOCOS;

                Components.run(syncItem(ui)::doClick);

                assertTrue(Components.waitFor(() -> rig.station.requests(LOCOS) > asked, 30000),
                    "the rename check never asked for the locomotives");
                grayedOnceDataFlows(rig);
            }
            finally
            {
                rig.station.heldAfterHeaders = null;
                rig.station.held.countDown();
                rig.model.setNetworkCommState(false);
            }
        });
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
        rigMissingSome(true).onItsWindow((rig, ui) ->
        {
            try
            {
                // Connected, so Sync reads the locomotives for its rename check first, behind its own window.  First,
                // while the last sync completed: after a canceled one, the check asks the firmware before the list
                rig.model.setNetworkCommState(true);
                giveUpTheMenusSync(rig, ui, LOCOS, testCancelingASync::pressEscape);
                rig.model.setNetworkCommState(false);

                giveUpTheMenusSync(rig, ui, DEVICE, busy -> Components.press(cancelIn(busy)));
                giveUpTheMenusSync(rig, ui, DEVICE, testCancelingASync::pressTheCloseBox);
            }
            finally
            {
                rig.model.setNetworkCommState(false);
            }
        });
    }

    /** Presses the menu's Sync, the station hanging on `path`, and gives it up this way: at once, with nothing changed. */
    private static void giveUpTheMenusSync(StationRig rig, TrainControlUI ui, String path, Consumer<BusyDialog> way)
        throws Exception
    {
        String before = state(rig.model);

        rig.takeLog();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            rig.station.hold(path);

            Components.run(syncItem(ui)::doClick);
            assertTrue(rig.station.awaitHeld(), "the sync never asked for " + path);

            BusyDialog busy = theBusyWindow();

            assertNotNull(busy, "the busy window is up while " + path + " hangs");

            AbstractButton cancel = cancelIn(busy);

            assertNotNull(cancel, "with Cancel");
            assertEquals(cancel.getToolTipText(), I18n.t("ui.busyCancelTip"), "the sync's Cancel says what it gives up");
            // Offered by the window's 100 ms recheck once the read waits; pressed grayed before that, it did nothing
            assertTrue(Components.waitFor(cancel::isEnabled, 10000), "Cancel is offered while " + path + " hangs");

            AtomicBoolean inFlight = MainWindow.part(ui, "syncInFlight");
            long pressed = System.nanoTime();

            way.accept(busy);

            assertTrue(Components.waitFor(() -> !busy.isShowing() && !inFlight.get(), 1000),
                "control came back within 1 s, hanging on " + path);
            assertTrue(System.nanoTime() - pressed < TimeUnit.SECONDS.toNanos(2), "and promptly");

            theStationAnswersAgain(rig.station);
            Components.drain(2);

            assertEquals(state(rig.model), before, "nothing changed, hanging on " + path);
            assertTrue(rig.takeLog().contains(I18n.t("loc.syncCanceled")), "the log says so, hanging on " + path);
            assertTrue(answering.asked().isEmpty(), "nothing is asked after a Cancel: " + answering.asked());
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
        whileStartingUp(ui ->
        {
            // Two turns of the event queue, so a row posted as the sync began is in by now
            Components.drain(2);

            assertNull(cancelIn(ui), "the start-up notice shows no Cancel");
        });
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
        whileStartingUp(ui ->
        {
            NoExit noExit = new NoExit();
            File data = new File(System.getProperty(Util.DATA_DIR_PROPERTY));
            String before = files(data);
            List<Throwable> thrown = new ArrayList<>();

            System.setSecurityManager(noExit);

            try
            {
                pressTheCloseBox(ui);
            }
            catch (RuntimeException e)
            {
                thrown.add(e);
            }
            finally
            {
                System.setSecurityManager(null);
            }

            assertEquals(noExit.exits(), Collections.singletonList(0), "the close ends the application: " + thrown);
            assertNotNull(MainWindow.part(ui, "contentBehindTheNotice"),
                "the exit came before the application's window was built");
            assertEquals(files(data), before, "the close wrote nothing to the data folder");
        });
    }

    private interface OnTheNotice
    {
        void run(TrainControlUI ui) throws Exception;
    }

    /**
     * Runs the claim on the window showing the start-up notice, the start-up's sync held at the station's first answer;
     * then lets the start finish and closes what it built.
     */
    private static void whileStartingUp(OnTheNotice claim) throws Exception
    {
        File root = Files.createTempDirectory("tc-cancel-start").toFile();
        StandInStation station = new StandInStation(cs3());

        station.hold(DEVICE);

        FutureTask<StationRig> starting = started(() -> new StationRig(root, station, true, true, null));

        assertTrue(station.awaitHeld(), "the start-up never asked the station");

        try
        {
            claim.run(theNotice());
        }
        finally
        {
            station.release();

            try (StationRig rig = starting.get(120, TimeUnit.SECONDS))
            {
                readsEnded();
                Components.run(rig.ui()::dispose);
            }
        }
    }

    /** The window showing the start-up notice. */
    private static TrainControlUI theNotice()
    {
        TrainControlUI[] ui = new TrainControlUI[1];

        assertTrue(Components.waitFor(() ->
        {
            for (Window w : Window.getWindows())
                if (w instanceof TrainControlUI && w.isShowing()) ui[0] = (TrainControlUI) w;

            return ui[0] != null;
        }, 10000), "the start-up notice is on screen");

        assertNotNull(MainWindow.part(ui[0], "contentBehindTheNotice"),
            "precondition: the window shows the start-up notice");

        return ui[0];
    }

    /** Every file under `root` with its size and time, one per line. */
    private static String files(File root) throws Exception
    {
        try (Stream<Path> all = Files.walk(root.toPath()))
        {
            return all.filter(Files::isRegularFile).sorted().map(p -> p + " " + p.toFile().length() + ' '
                + p.toFile().lastModified() + '\n').collect(Collectors.joining());
        }
    }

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
        CanceledSwitch seen = cancelTheSwitch(false);

        assertEquals(seen.afterTheCancel, seen.before, "the canceled switch did not keep the layout left");
        assertFalse(String.valueOf(seen.tooltip).contains(I18n.t("ui.main.toolbar.tooltip.alreadyInUse")),
            "the switch item is grayed as already in use: " + seen.tooltip);
        assertEquals(seen.afterTheSync, seen.before,
            "a Sync after the canceled switch does not show the layout's pages");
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
        assertEquals(cancelTheSwitch(false).said, "[" + NOT_SWITCHED + "]", "what a canceled switch says");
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
        String afterCancel = cancelTheSwitch(true).afterTheCancel;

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
        onAFolderWithAPageWindow((rig, ui) ->
        {
            try (Answering answering = failTheSwitch(rig, ui))
            {
                assertTrue(rig.model.syncWithCS2() >= 0, "precondition: the station's sync failed");
                ui.repaintLayout();
                Components.settle();
                assertFalse(rig.model.getLayoutList().isEmpty(), "precondition: the Sync read the station's pages");

                String after = inUse(rig, ui);

                assertTrue(after.contains(" tab false") || !after.contains(" listed []"),
                    "the Track Diagram tab is on over the layout left's grid with no page listed: " + after);
            }
        });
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
        onAFolderWithAPageWindow((rig, ui) ->
        {
            try (Answering answering = failTheSwitch(rig, ui))
            {
                pressSync(ui, answering);
                assertFalse(rig.model.getLayoutList().isEmpty(), "precondition: the Sync read the station's pages");

                String after = inUse(rig, ui);

                assertTrue(after.endsWith(" listed " + rig.model.getLayoutList() + " windows [] tab true"),
                    "the Sync did not list the station's pages with the tab on: " + after);
            }

            String grid = squaresNotOnTheShownPage(rig, ui);

            assertTrue(grid.startsWith("0 of "), "the grid is not the shown page's: " + grid);
        });
    }

    /** How many of the squares drawn are not the shown page's own, as "0 of 40 squares not on the shown page". */
    private static String squaresNotOnTheShownPage(StationRig rig, TrainControlUI ui)
    {
        return Components.onTheEventThread(() ->
        {
            Object shown = MainWindow.<JComboBox<?>>part(ui, "LayoutList").getSelectedItem();
            Set<Object> own = Collections.newSetFromMap(new IdentityHashMap<>());

            own.addAll(rig.model.getLayout(String.valueOf(shown)).getAll());

            List<LayoutLabel> squares = Components.all(MainWindow.control(ui, "InnerLayoutPanel"), LayoutLabel.class,
                l -> l.getComponent() != null);
            long others = squares.stream().filter(l -> !own.contains(l.getComponent())).count();

            return squares.isEmpty() ? "no squares" : others + " of " + squares.size()
                + " squares not on the shown page";
        });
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
        onAFolderWithAPageWindow((rig, ui) ->
        {
            try (Answering answering = failTheSwitch(rig, ui))
            {
                ui.clearLocIcon(rig.model.getLocomotives().get(0));
                assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().isEmpty(), 30000),
                    "precondition: the door's sync did not read the station's pages");

                final String full = " listed " + rig.model.getLayoutList() + " windows [] tab true";

                Components.waitFor(() -> inUse(rig, ui).endsWith(full), 10000);
                Settle.theDiagram(ui);
                assertTrue(inUse(rig, ui).endsWith(full), "the door's sync did not list the station's pages with the"
                    + " tab on: " + inUse(rig, ui));
            }
        });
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
        onAFolderWithAPageWindow((rig, ui) ->
        {
            try (Answering answering = Answering.start(message -> message.startsWith(FAILED)
                ? Answering.press(I18n.t("ui.syncFailedRetryButton")) : Answering.pressAt(0)))
            {
                // The first sync fails before it asks the station; the Retry's waits on the device file
                rig.failTheNextSync();
                rig.station.hold(DEVICE);
                showTheDiagramTab(ui);
                assertTrue(inUse(rig, ui).startsWith("on 1 "), "precondition: the Track Diagram tab is shown");

                pressTheSwitch(ui);
                assertTrue(rig.station.awaitHeld(), "the Retry never asked the station: " + answering.asked());
                pressCancel();
                assertTrue(Components.waitFor(() -> answering.asked().contains(NOT_SWITCHED), 10000),
                    "precondition: the canceled Retry did not say so: " + answering.asked());
                theStationAnswersAgain(rig.station);
                rig.model.debug(false);
                assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().isEmpty(), 10000),
                    "precondition: the folder's pages did not come back");
                Settle.theDiagram(ui);
                assertTrue(inUse(rig, ui).startsWith("on 1 "), "the tab shown: " + inUse(rig, ui));

                PageWindow.open(ui);
                Components.settle();
                pressTheSwitch(ui);
                assertTrue(Components.waitFor(ui::isRemoteLayout, 10000), "precondition: the second switch did not run");
                assertTrue(Settle.syncEnded(ui), "the second switch never ended");
                Components.drain(3);
                Components.settle();

                String after = inUse(rig, ui);

                assertFalse(rig.model.getLayoutList().isEmpty(), "precondition: the second switch read: " + after);
                assertTrue(after.contains(" windows [] "), "the folder's page window is open on the station's layout: "
                    + after);
            }
        });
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
        onAFolderWithAPageWindow((rig, ui) ->
        {
            AtomicBoolean inFlight = MainWindow.part(ui, "syncInFlight");

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                final String before = inUse(rig, ui);
                final List<String> told = Arrays.asList(NOT_SWITCHED, I18n.t("ui.infoSyncAlreadyRunning"));

                // Raised after the door's own check, before its posted half asks for the sync
                Components.run(() ->
                {
                    pressTheSwitch(ui);
                    inFlight.set(true);
                });
                assertTrue(Components.waitFor(() -> answering.asked().containsAll(told), 10000),
                    "the turned-away switch did not say so: " + answering.asked());
                inFlight.set(false);

                Components.waitFor(() -> before.equals(inUse(rig, ui)), 10000);
                Components.settle();
                assertEquals(inUse(rig, ui), before, "the turned-away switch did not put everything back");
                assertEquals(answering.asked().size(), 2, "said more than that: " + answering.asked());
            }
            finally
            {
                inFlight.set(false);
            }
        });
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
        onARailwayWithTrains((rig, ui) ->
        {
            final String before = everythingOf(rig, ui);

            assertTrue(before.startsWith("on 1 ") && before.endsWith(" edit true manage true autonomy true switch true"),
                "precondition: the folder's Track Diagram tab is shown, to edit or switch from: " + before);

            for (String way : new String[] {"Close", "Escape", "X", "Retry, Retry, Close", "pages read, Close"})
            {
                rig.station.dropping = way.startsWith("pages read") ? "/app/api/automatics" : "/";
                pressTheItem(ui);
                for (String press : way.replace("pages read, ", "").split(", ")) answer(syncFailed(), press);

                Components.waitFor(() -> before.equals(everythingOf(rig, ui)), 30000);
                Components.settle();
                Settle.theDiagram(ui);
                assertEquals(everythingOf(rig, ui), before, "after " + way);
                assertEquals(popups(), new ArrayList<String>(), "more was said after " + way);
            }

            rig.station.dropping = null;
            rig.station.hold(DEVICE);
            pressTheItem(ui);
            assertTrue(rig.station.awaitHeld(), "the switch never asked the station");
            pressCancel();
            assertTrue(Components.waitFor(() -> !popups().isEmpty(), 10000), "nothing said after Cancel");
            answer(popupWindows().get(0), "X");
            theStationAnswersAgain(rig.station);
            Components.waitFor(() -> before.equals(everythingOf(rig, ui)), 30000);
            Components.settle();
            assertEquals(everythingOf(rig, ui), before, "after Cancel");

            // The station back: the same item switches
            pressTheItem(ui);
            assertTheStationsPages(rig, ui);
        });
    }

    /**
     * Switch to Central Station Layout with a layout folder open and a station that has no layout says so once, over
     * the folder as it was: its pages, page window, tab, title, loaded setup and standing trains, preferences, Edit and
     * the item itself (FR-348).  With a layout on the station the same item then switches.
     *
     * MUTATION: in `TrainControlUI.fetchTheStationsPages`, leave `none` out of the first condition and the folder is let
     * go; out of the second, and its pages are gone; answer true whatever `folderOpen` says, and nothing here fails:
     * testSwitchToTheStationsLayoutLetsAHeldFolderGo's folder is not open.
     */
    @Test(timeOut = 180000)
    public void testASwitchToAStationWithNoLayoutKeepsTheFolder() throws Exception
    {
        onARailwayWithTrains((rig, ui) ->
        {
            final String before = everythingOf(rig, ui) + theLayoutPreferences();

            rig.station.instead.put("/config/gleisbild.cs2",
                "[gleisbild]\nversion\n .major=1\n".getBytes(StandardCharsets.UTF_8));
            pressTheItem(ui);

            assertTrue(Components.waitFor(() -> !popups().isEmpty(), 60000), "nothing said");
            assertEquals(popups(), Collections.singletonList(I18n.t("layout.ui.errorNoLayoutFromCentralStation")));
            assertEquals(everythingOf(rig, ui) + theLayoutPreferences(), before, "under the message");
            answer(popupWindows().get(0), "X");
            Components.settle();
            Settle.theDiagram(ui);
            assertEquals(everythingOf(rig, ui) + theLayoutPreferences(), before, "after it");
            assertEquals(popups(), new ArrayList<String>(), "more was said");

            rig.station.instead.clear();
            pressTheItem(ui);
            assertTheStationsPages(rig, ui);
        });
    }

    /** What the next start opens, and what Recent Layouts lists. */
    private static String theLayoutPreferences()
    {
        return " next " + Preference.LAYOUT_FOLDER.text() + " last " + Preference.LAST_LOCAL_LAYOUT.text() + " recent "
            + Preference.RECENT_LAYOUTS.text();
    }

    /**
     * That popup waits until the folder is drawn again, so that no Retry clears pages still being read; Retry with an
     * editor on its way says so and leaves the folder in use; Retry once the station answers shows the station's pages,
     * the folder's page window and trains gone, with no other popup (OB-624).
     *
     * MUTATION: in TrainControlUI.fetchTheStationsPages, run `say` before layoutEditingComplete for a failed sync too,
     * and the popup shows while the diagram is drawn; have the Retry call `fetchTheStationsPages(putBack, true, tabWas)`,
     * and an editor on its way does not refuse it; in followThePagesReadAgain, leave out updateLayoutLoaded, and Edit,
     * Manage Pages and the Autonomy menu stay gray.
     */
    @Test(timeOut = 180000)
    public void testARetryAfterAFailedSwitchSwitchesOrLeavesTheFolder() throws Exception
    {
        onARailwayWithTrains((rig, ui) ->
        {
            try
            {
                final String before = everythingOf(rig, ui);
                final CountDownLatch busy = failWithTheDrawingHeld(rig, ui);

                List<String> early = popups();

                busy.countDown();
                assertEquals(early, new ArrayList<String>(), "Retry was offered before the folder was drawn again");

                JDialog failed = syncFailed();

                MainWindow.set(ui, "editorOnItsWay", true);
                answer(failed, "Retry");
                assertTrue(Components.waitFor(() -> !popups().isEmpty(), 10000), "the refused Retry said nothing");
                assertEquals(popups(), Collections.singletonList(I18n.t("autosetup.ui.menuEditorOpen")),
                    "what a Retry with an editor on its way says");
                MainWindow.set(ui, "editorOnItsWay", false);
                answer(popupWindows().get(0), "X");
                assertEquals(everythingOf(rig, ui), before, "the refused Retry changed the layout in use");

                pressTheItem(ui);
                failed = syncFailed();
                rig.station.dropping = null;
                answer(failed, "Retry");
                assertTheStationsPages(rig, ui);
            }
            finally
            {
                MainWindow.set(ui, "editorOnItsWay", false);
            }
        });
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
        onARailwayWithTrains((rig, ui) ->
        {
            final CountDownLatch busy = failWithTheDrawingHeld(rig, ui);

            rig.station.dropping = null;
            pressTheItem(ui);
            assertTrue(Components.waitFor(() -> ui.isRemoteLayout() && !rig.model.getLayoutList().isEmpty(), 30000),
                "precondition: the second press read no pages");
            assertEquals(popups(), new ArrayList<String>(), "precondition: the first press's popup is still to come");
            busy.countDown();

            // Drawn after the first press's popup would come, which is closed so that a failure ends the claim
            Components.waitFor(() -> !popups().isEmpty() || inUse(rig, ui).endsWith(" tab true"), 30000);
            Components.settle();

            List<String> said = popups();

            for (JDialog popup : popupWindows()) answer(popup, "X");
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
        onARailwayWithTrains((rig, ui) ->
        {
            final String before = everythingOf(rig, ui), setup = ui.getActiveDiagramConfiguration();
            final List<String> pages = rig.model.getLayoutList();

            Path index = Paths.get(Preference.LAYOUT_FOLDER.text(), "config", "gleisbild.cs2");
            Path away = index.resolveSibling("away");

            Files.move(index, away);
            rig.station.dropping = "/";
            pressTheItem(ui);
            answer(syncFailed(), "Close");
            Components.settle();

            String gone = everythingOf(rig, ui);

            assertTrue(gone.contains(" [] listed ") && gone.endsWith(" edit false manage false autonomy false switch true"),
                "precondition: no page, so nothing to edit: " + gone);

            Files.move(away, index);
            rig.station.dropping = null;
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(Components.waitFor(() -> !popups().isEmpty(), 60000), "the Sync said nothing");
            answer(popupWindows().get(0), "X");

            final String controls = " listed " + pages + " windows [] tab true";
            final String four = before.substring(before.lastIndexOf(" edit "));

            Components.waitFor(() -> everythingOf(rig, ui).contains(controls) && everythingOf(rig, ui).endsWith(four), 30000);
            Settle.theDiagram(ui);

            String back = everythingOf(rig, ui);

            assertTrue(back.contains(controls) && back.endsWith(four), "after the Sync: " + back + "; before: " + before);

            Components.run(() -> ui.getAutonomyViewerPanel().load(setup, false));
            assertTrue(Components.waitFor(() -> fromTheTitle(before).equals(fromTheTitle(everythingOf(rig, ui))), 30000),
                "the setup did not load again: " + everythingOf(rig, ui) + "; before: " + before);
        });
    }

    // ---------------------------------------------------------------- the station and its window

    private static BiFunction<String, Integer, byte[]> cs3()
    {
        return StandInStation.cs3("260", "{\"softwareVersion\":\"2.6.1 (Build 3)\"}");
    }

    /** A rig whose first sync took everything the stand-in has, then lost a locomotive, a route and the pages. */
    private static StationRig rigMissingSome(boolean window) throws Exception
    {
        StationRig rig = new StationRig(Files.createTempDirectory("tc-cancel").toFile(), cs3(), window);

        try
        {
            // The window's own start-up work (its demo layout's sync) ends first, so no sync of the claim races it
            if (window) assertTrue(Settle.syncEnded(rig.ui()), "precondition: the window's start-up sync never ended");

            assertTrue(rig.model.syncWithCS2() >= 0, "the first sync failed: " + rig.model.getLastSyncError());
            assertFalse(rig.model.getLocList().isEmpty() || rig.model.getRouteList().isEmpty()
                || rig.model.getLayoutList().isEmpty(),
                "precondition: the first sync took locomotives, routes and pages");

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

    /** Runs the claim on a window on a copy of SWITCH_FROM, read and drawn, with a page window open. */
    private static void onAFolderWithAPageWindow(StationRig.OnTheWindow claim) throws Exception
    {
        new StationRig(Files.createTempDirectory("tc-cancel-switch").toFile(), cs3(), true, false, SWITCH_FROM)
            .onItsWindow((rig, ui) ->
            {
                assertTrue(rig.model.syncWithCS2() >= 0, "precondition: the folder's sync failed");
                Components.run(() -> MainWindow.call(ui, "initializeTrackDiagram", false));
                Components.drain(3);
                PageWindow.open(ui);
                Components.settle();
                assertFalse(rig.model.getLayoutList().isEmpty(), "precondition: the folder's pages were read");

                claim.run(rig, ui);
            });
    }

    /**
     * Runs the claim on a connected window on a copy of the frozen railway, its setup loaded and trains standing, a page
     * window open.
     */
    private static void onARailwayWithTrains(StationRig.OnTheWindow claim) throws Exception
    {
        StationRig built = new StationRig(Files.createTempDirectory("tc-failed-switch").toFile(), cs3(), true, true,
            Scenario.folderFor("live-snapshot"));

        // The start-up says which of the setup's trains the database lacks
        try (Answering startUp = Answering.start(message -> Answering.pressAt(0)))
        {
            built.onItsWindow((rig, ui) ->
            {
                // On the wire, which the Switch item asks
                rig.connectAsAUser();
                assertTrue(Settle.syncEnded(ui), "precondition: no sync running");
                assertTrue(Components.waitFor(() -> Components.onTheEventThread(ui::getActiveDiagramConfiguration) != null
                    && !trains(rig).isEmpty(), 30000),
                    "precondition: the frozen railway's setup is loaded, trains standing");

                PageWindow.open(ui);
                showTheDiagramTab(ui);
                ui.repaintPathLabel();
                Components.settle();
                Settle.theDiagram(ui);
                assertEquals(popups(), new ArrayList<String>(), "precondition: no popup of the start-up's");
                startUp.close();

                claim.run(rig, ui);
            });
        }
    }

    /** The held answer goes out, and every read a cancel left behind ends, so what it would apply has been. */
    private static void theStationAnswersAgain(StandInStation station)
    {
        station.release();
        readsEnded();
    }

    private static void readsEnded()
    {
        assertTrue(Components.waitForThreadsNamed("Central Station read", 30000), "a canceled read never ended");
    }

    /** This work started on a thread of its own. */
    private static <T> FutureTask<T> started(Callable<T> work)
    {
        FutureTask<T> task = new FutureTask<>(work);

        new Thread(task, "claim's work").start();

        return task;
    }

    // ---------------------------------------------------------------- the busy window

    /** The busy window on screen, waited for; null when none comes. */
    private static BusyDialog theBusyWindow()
    {
        Components.waitFor(() -> StationRig.busyWindow() != null, 10000);

        return StationRig.busyWindow();
    }

    private static AbstractButton cancelIn(Window window)
    {
        return Components.withText(window, CANCEL);
    }

    private static void pressEscape(BusyDialog busy)
    {
        Components.run(() -> Keys.press(busy.getRootPane(), KeyEvent.VK_ESCAPE));
    }

    private static void pressTheCloseBox(Window window)
    {
        Components.run(() -> window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)));
    }

    /** The busy window up, its Cancel grayed within 1 s as data flows, and nothing to give up; the window. */
    private static BusyDialog grayedOnceDataFlows(StationRig rig)
    {
        BusyDialog busy = theBusyWindow();

        assertNotNull(busy, "the busy window is up");

        AbstractButton cancel = cancelIn(busy);

        assertNotNull(cancel, "with its Cancel");
        assertTrue(Components.waitFor(() -> !cancel.isEnabled(), 1000), "grayed once the station's data flows");
        assertFalse(rig.model.isSyncWaiting());
        assertFalse(rig.model.cancelSync(), "a read whose data flows is not given up");

        return busy;
    }

    /** Presses the sync window's Cancel, the station hanging. */
    private static void pressCancel()
    {
        AbstractButton cancel = cancelIn(theBusyWindow());

        assertTrue(Components.waitFor(cancel::isEnabled, 5000), "precondition: Cancel is offered");
        Components.press(cancel);
    }

    // ---------------------------------------------------------------- Sync and the switch to the station's layout

    private static JMenuItem syncItem(TrainControlUI ui)
    {
        return MainWindow.menuItem(ui, "ui.main.toolbar.locomotives", "ui.main.toolbar.syncDBWithCS");
    }

    /** Presses Sync and waits for it to end and say so. */
    private static void pressSync(TrainControlUI ui, Answering answering) throws Exception
    {
        int said = answering.asked().size();

        SwingUtilities.invokeLater(() -> ui.doSync(ui));
        assertTrue(Components.waitFor(() -> answering.asked().size() > said, 30000), "the Sync said nothing");
        assertTrue(Settle.syncEnded(ui), "the Sync never ended");
        Components.settle();
    }

    /** Presses the menu item itself, which must be enabled; its popups block, so the press is posted. */
    private static void pressTheItem(TrainControlUI ui)
    {
        JMenuItem item = StationRig.switchItem(ui);

        assertTrue(Components.waitFor(item::isEnabled, 10000), "Switch to Central Station Layout is grayed: "
            + item.getToolTipText());
        Components.press(item);
    }

    /** Runs Switch to Central Station Layout's own handler, the item being grayed in a simulation. */
    private static void pressTheSwitch(TrainControlUI ui)
    {
        Components.run(() -> StationRig.fire(StationRig.switchItem(ui)));
    }

    private static void showTheDiagramTab(TrainControlUI ui)
    {
        Components.run(() -> MainWindow.<JTabbedPane>part(ui, "KeyboardTab").setSelectedIndex(1));
    }

    /** Keeps the diagram's renderer busy until the latch answered opens. */
    private static CountDownLatch holdTheRenderer(TrainControlUI ui)
    {
        final CountDownLatch busy = new CountDownLatch(1);

        MainWindow.<ExecutorService>part(ui, "LayoutGridRenderer").submit(() -> busy.await(30, TimeUnit.SECONDS));

        return busy;
    }

    /** What a canceled switch left, as `inUse` tells it, what it said and the switch item's tooltip. */
    private static final class CanceledSwitch
    {
        String before, afterTheCancel, afterTheSync, said, tooltip;
    }

    /**
     * Switches from a folder with a page window to the station's layout while it hangs, cancels, the grid renderer busy
     * until the Cancel's refresh ends, then Syncs with the station answering.  `noPageSelected` empties the page list's
     * selection before the renderer goes on, and skips the Sync.
     */
    private static CanceledSwitch cancelTheSwitch(boolean noPageSelected) throws Exception
    {
        final CanceledSwitch seen = new CanceledSwitch();

        onAFolderWithAPageWindow((rig, ui) ->
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                showTheDiagramTab(ui);
                seen.before = inUse(rig, ui);
                assertTrue(seen.before.startsWith("on 1 "), "precondition: the Track Diagram tab is shown: " + seen.before);

                rig.station.hold(DEVICE);
                pressTheSwitch(ui);
                assertTrue(rig.station.awaitHeld(), "the switch never asked the station");

                // As pictures slow to decode hold it
                final CountDownLatch busy = holdTheRenderer(ui);

                pressCancel();
                assertTrue(Components.waitFor(() -> !answering.asked().isEmpty(), 10000), "nothing said after Cancel");
                theStationAnswersAgain(rig.station);

                AtomicInteger refreshes = MainWindow.part(ui, "refreshesUnderWay");

                assertTrue(Components.waitFor(() -> refreshes.get() == 0, 10000), "the Cancel's refresh never ended");

                if (noPageSelected)
                    Components.run(() -> MainWindow.<JComboBox<?>>part(ui, "LayoutList").setSelectedIndex(-1));

                busy.countDown();
                Settle.theDiagram(ui);

                seen.afterTheCancel = inUse(rig, ui);
                seen.said = answering.asked().toString();
                seen.tooltip = Components.onTheEventThread(StationRig.switchItem(ui)::getToolTipText);

                if (!noPageSelected) pressSync(ui, answering);
                seen.afterTheSync = inUse(rig, ui);
            }
        });

        return seen;
    }

    /**
     * Fails a switch to the station's layout, no layout folder in use, so its Close leaves no page (OB-624), and closes
     * its Retry popup; the answering goes on until closed.
     */
    private static Answering failTheSwitch(StationRig rig, TrainControlUI ui) throws Exception
    {
        Answering answering = Answering.start(message -> message.startsWith(FAILED)
            ? Answering.press(I18n.t("ui.syncFailedCloseButton")) : Answering.pressAt(0));

        try
        {
            StationRig.layoutFolder("");
            rig.failTheNextSync();
            pressTheSwitch(ui);
            assertTrue(Components.waitFor(() -> answering.asked().stream().anyMatch(m -> m.startsWith(FAILED)), 30000),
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

    /** Presses the switch, the station dropping, with the renderer busy: the folder read again, its popup still to come. */
    private static CountDownLatch failWithTheDrawingHeld(StationRig rig, TrainControlUI ui)
    {
        final CountDownLatch busy = holdTheRenderer(ui);

        rig.station.dropping = "/";
        pressTheItem(ui);
        assertTrue(Components.waitFor(() -> !rig.model.getLayoutList().isEmpty()
            && rig.model.getLastSyncError() != null, 30000), "the folder's pages were not read again");
        Components.settle();

        return busy;
    }

    // ---------------------------------------------------------------- the popups

    /** The "Sync failed" popup once it shows, alone. */
    private static JDialog syncFailed()
    {
        assertTrue(Components.waitFor(() -> popupWindows().stream().anyMatch(popup -> I18n.t("ui.syncFailedTitle")
            .equals(popup.getTitle())), 60000), "no Sync failed popup; showing " + popups());
        assertEquals(popupWindows().size(), 1, "Sync failed is not the only popup: " + popups());

        return popupWindows().get(0);
    }

    /** Presses Retry or Close, or Escape or the window's X, on a popup, and waits for it to go. */
    private static void answer(JDialog popup, String press)
    {
        if (press.equals("Escape")) Keys.press(Questions.pane(popup), KeyEvent.VK_ESCAPE);
        else if (press.equals("X")) SwingUtilities.invokeLater(() -> popup.dispatchEvent(new WindowEvent(popup,
            WindowEvent.WINDOW_CLOSING)));
        else Components.press(Components.withText(popup, I18n.t(press.equals("Retry") ? "ui.syncFailedRetryButton"
            : "ui.syncFailedCloseButton")));

        assertTrue(Components.waitFor(() -> !popup.isShowing(), 10000), press + " did not close the popup");
    }

    /** Every message popup showing. */
    private static List<JDialog> popupWindows()
    {
        return Components.onTheEventThread(() -> Arrays.stream(Window.getWindows()).filter(w -> w instanceof JDialog
            && w.isShowing() && Components.find(w, JOptionPane.class, null) != null).map(JDialog.class::cast)
            .collect(Collectors.toList()));
    }

    /** What each says. */
    private static List<String> popups()
    {
        List<String> out = new ArrayList<>();

        for (JDialog popup : popupWindows())
        {
            Object message = Components.find(popup, JOptionPane.class, null).getMessage();

            // A message of components says what its texts say
            out.add(!(message instanceof Component) ? String.valueOf(message) : Components.all(popup,
                JTextComponent.class,
                    null).stream().map(t -> t.getText()).collect(Collectors.joining("\n")));
        }

        return out;
    }

    // ---------------------------------------------------------------- what is in use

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

    private static List<String> trains(StationRig rig)
    {
        return StationRig.standing(rig.model.getAutoLayoutIfLoaded());
    }

    /** The layout in use as the window shows it: tab shown, folder, pages, page list, page windows, diagram tab. */
    private static String inUse(StationRig rig, TrainControlUI ui)
    {
        return Components.onTheEventThread(() ->
        {
            JTabbedPane tabs = MainWindow.part(ui, "KeyboardTab");

            return "on " + tabs.getSelectedIndex() + " " + Preference.LAYOUT_FOLDER.text() + " "
                + rig.model.getLayoutList()
                + " listed " + StationRig.pagesListed(ui) + " windows " + StationRig.pageWindows() + " tab "
                + tabs.isEnabledAt(1);
        });
    }

    /** As `inUse`, then the title, the loaded configuration, the trains, and whether four controls can be pressed. */
    private static String everythingOf(StationRig rig, TrainControlUI ui)
    {
        return inUse(rig, ui) + Components.onTheEventThread(() -> " title " + ui.getTitle() + " setup "
            + ui.getActiveDiagramConfiguration() + " trains " + trains(rig)
            + " edit " + MainWindow.control(ui, "editLayoutButton").isEnabled()
            + " manage " + ui.layoutMenus().managePagesItem().isEnabled()
            + " autonomy " + MainWindow.control(ui, "autonomyMenu").isEnabled() + " switch "
            + StationRig.switchItem(ui).isEnabled());
    }

    /** The part of what `everythingOf` tells from the title on, whatever pages and windows are open. */
    private static String fromTheTitle(String everything)
    {
        return everything.substring(everything.indexOf(" title "));
    }

    /** The switch read: the station's pages listed and drawn, no page window, no train of the folder's, no popup. */
    private static void assertTheStationsPages(StationRig rig, TrainControlUI ui) throws Exception
    {
        assertTrue(Components.waitFor(() -> ui.isRemoteLayout() && !rig.model.getLayoutList().isEmpty()
            && inUse(rig, ui).endsWith(" listed " + rig.model.getLayoutList() + " windows [] tab true"), 60000),
            "the station's pages did not show: " + inUse(rig, ui) + ", popups " + popups());
        assertTrue(Settle.syncEnded(ui), "the switch's sync never ended");
        Settle.theDiagram(ui);
        assertTrue(inUse(rig, ui).startsWith("on 1  " + rig.model.getLayoutList()), "not on the station's diagram: "
            + inUse(rig, ui));
        assertEquals(trains(rig), new ArrayList<String>(), "the folder's trains still stand");
        assertEquals(popups(), new ArrayList<String>(), "more was said");
    }
}
