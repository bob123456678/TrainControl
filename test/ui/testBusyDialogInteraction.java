package ui;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.file.CS2File;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.ProgramConstants;
import support.SandboxedWindow;
import support.StandInStation;
import support.StationRig;
import support.TestStation;
import support.TestStationAddress;

/**
 * The spinner in front of a Central Station sync (TrainControlUI.syncWithCS2's BusyDialog) and the ways it could go
 * wrong:
 *   - the slow work must run OFF the event thread, the finishing work ON it
 *   - run() must not return until the work is done, because every caller reads a result afterwards
 *   - work that THROWS must still dismiss the dialog: it is application modal with no close button
 *   - called off the event thread it must still work
 *
 * Needs a display.  Run through runone-ui.sh, or the battery's automatic retry.
 */
public class testBusyDialogInteraction
{
    /** One model for the class: stop() gives the Central Station's UDP port back too late for a second. */
    private static MarklinControlStation model;

    private static LayoutSandbox sandbox;
    private static String addressWas;

    /** The window of a claim that needs one. */
    private TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("BusyDialog is a window - this needs a display");

        sandbox = LayoutSandbox.open();
        addressWas = TestStationAddress.get();
        model = TestStation.simulatedInDebug();
        model.stop();
    }

    @AfterClass(alwaysRun = true)
    public static void putTheLayoutPreferenceBack()
    {
        if (sandbox != null) sandbox.close();
    }

    /** The address, and the window without its closing handler, which would write the locomotive database. */
    @AfterMethod(alwaysRun = true)
    public void closeWhatIsLeft() throws Exception
    {
        TestStationAddress.set(addressWas);

        if (ui != null) Components.run(ui::dispose);

        ui = null;
    }

    /** The work happens off the event thread, the finishing on it, and run() waits for both. */
    @Test(timeOut = 30000)
    public void testTheWorkIsOffTheEventThreadAndTheFinishingOnIt() throws Exception
    {
        final AtomicBoolean workOnEDT = new AtomicBoolean(true);
        final AtomicBoolean doneOnEDT = new AtomicBoolean(false);

        final AtomicInteger order = new AtomicInteger();
        final AtomicInteger workFinishedAt = new AtomicInteger();
        final AtomicInteger doneRanAt = new AtomicInteger();

        Components.run(() -> BusyDialog.run(null, "working",
            () ->
            {
                workOnEDT.set(SwingUtilities.isEventDispatchThread());

                // Long enough that a run() which did not wait would be caught out
                workFor(300);
                workFinishedAt.set(order.incrementAndGet());
            },
            () ->
            {
                doneOnEDT.set(SwingUtilities.isEventDispatchThread());
                doneRanAt.set(order.incrementAndGet());
            }));

        assertFalse(workOnEDT.get(),
            "the slow half ran on the event thread, which is the freeze this exists to remove");
        assertTrue(doneOnEDT.get(),
            "the finishing half ran off the event thread, where Swing must not be touched");
        assertTrue(workFinishedAt.get() > 0 && doneRanAt.get() > workFinishedAt.get(),
            "the finishing work ran before the slow work had finished");
    }

    /** run() does not return until the work is done, because every caller reads a result afterwards. */
    @Test(timeOut = 30000)
    public void testRunDoesNotReturnBeforeTheWorkHasFinished() throws Exception
    {
        final AtomicReference<String> result = new AtomicReference<>();
        final AtomicReference<String> readAfterwards = new AtomicReference<>();

        Components.run(() ->
        {
            BusyDialog.run(null, "working", () ->
            {
                workFor(200);
                result.set("answered");
            }, null);

            // Read the moment run() returns, which is the same thing the sync wrapper does
            readAfterwards.set(result.get());
        });

        assertEquals(readAfterwards.get(), "answered",
            "run() returned before the work had finished, so every caller that reads a result after it "
            + "- which is all of them - would read nothing");
    }

    private static void workFor(long millis)
    {
        Components.waitFor(() -> false, millis);
    }

    /**
     * Work that throws still dismisses the dialog.
     *
     * The dialog is application-modal with no close button, so a leaked one is a frozen program.  Asserting only that
     * `whenDone` ran would pass with the dialog stripped out of `run` (it schedules both together), so this captures
     * the showing BusyDialog and checks it stopped being displayable.
     */
    @Test(timeOut = 30000)
    public void testWorkThatThrowsStillDismissesTheDialog() throws Exception
    {
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicReference<BusyDialog> captured = new AtomicReference<>();

        Components.run(() -> BusyDialog.run(null, "about to fail",
            () ->
            {
                // Waited for: run() starts this worker before the dialog shows
                Components.waitFor(() -> StationRig.busyWindow() != null, 5000);
                captured.set(StationRig.busyWindow());

                throw new RuntimeException("the station fell over");
            },
            () -> finished.set(true)));

        assertTrue(finished.get(),
            "work that threw left the dialog up - it is undecorated and application modal, so that is "
            + "a frozen program with no way out");

        BusyDialog dialog = captured.get();

        assertNotNull(dialog, "no BusyDialog was showing while the work ran, so this proves nothing "
            + "about whether one was ever dismissed");
        assertFalse(dialog.isDisplayable(),
            "the BusyDialog that was showing while the work ran is still displayable afterwards - "
            + "work that threw left it up, which since it is undecorated and application modal with "
            + "no close button is a frozen program");
    }

    /**
     * Called off the event thread it still works, rather than deadlocking.
     *
     * Off the EDT the dispose can be posted before the dialog is ever shown, which would leave a modal
     * window nothing is left alive to close.  The guard bounces the whole call to the event thread.
     */
    @Test(timeOut = 30000)
    public void testCalledOffTheEventThreadItStillCompletes() throws Exception
    {
        final AtomicBoolean done = new AtomicBoolean(false);

        assertFalse(SwingUtilities.isEventDispatchThread(), "precondition: this test is not on the EDT");

        BusyDialog.run(null, "from a worker", () -> { }, () -> done.set(true));

        // Bounced to the event thread, so it completes there rather than here
        assertTrue(Components.waitFor(done::get, 10000),
            "a call from a worker thread never completed, which off the event thread is a deadlock "
            + "rather than a slow answer");
    }

    /**
     * A Central Station sync inside BusyDialog, in the arrangement `TrainControlUI.syncWithCS2` builds, replaces the
     * databases off the event thread and gives the caller its answer.  It restates the wrapper rather than calling it:
     * `testTheWrapperItselfSyncs` drives the real one.
     */
    @Test(timeOut = 120000)
    public void testASyncRunsInsideTheDialogAndStillAnswers() throws Exception
    {
        try (StandInStation station = servingTheSampleFiles())
        {
            String probe = aLocomotiveOnlyTheStationHas();
            final int[] result = {-1};
            final AtomicBoolean syncOnEDT = new AtomicBoolean(true);

            Components.run(() -> BusyDialog.run(null, "reading from the station",
                () ->
                {
                    syncOnEDT.set(SwingUtilities.isEventDispatchThread());
                    result[0] = model.syncWithCS2();
                }, null));

            assertFalse(syncOnEDT.get(),
                "the sync ran on the event thread, so the interface froze for the whole fetch - which "
                + "is the thing this arrangement exists to prevent");
            assertTrue(result[0] >= 0,
                "the sync reported failure against a station that was answering, got " + result[0]);
            assertTrue(model.getLocList().contains(probe),
                "\"" + probe + "\", one of the fixture's own locomotives just removed above, did not "
                + "come back after the sync - \"the list is not empty\" would have passed whether or "
                + "not the wrapper had done any work at all, since it reads the operator's own, "
                + "already-populated database");
        }
    }

    /**
     * The wrapper itself, off the event thread as the Sync menu item calls it: it syncs, and it does not call itself.
     * Forwarding to itself once made every sync a StackOverflowError, which is an Error, so any Throwable is caught.
     */
    @Test(timeOut = 180000)
    public void testTheWrapperItselfSyncs() throws Exception
    {
        try (StandInStation station = servingTheSampleFiles())
        {
            String probe = aLocomotiveOnlyTheStationHas();
            final int[] answer = {-2};
            final Throwable[] threw = {null};

            openAWindow();

            Thread caller = new Thread(() ->
            {
                try
                {
                    answer[0] = syncThroughTheWindow();
                }
                catch (Throwable t)
                {
                    threw[0] = t;
                }
            });

            caller.start();
            caller.join(120000);

            assertNull(threw[0], "the wrapper threw " + threw[0] + " - a wrapper that forwards to "
                + "itself rather than to the model recurses until the stack runs out");
            assertTrue(answer[0] >= 0,
                "the wrapper reported failure against a station that was answering, got " + answer[0]);
            assertTrue(model.getLocList().contains(probe),
                "\"" + probe + "\", one of the fixture's own locomotives just removed above, did not "
                + "come back - the wrapper returned without the sync having brought anything in");
        }
    }

    /**
     * A second sync while one is running is turned away rather than run alongside it: the busy dialog's nested event loop
     * still runs what was posted, and three call sites reach the wrapper from invokeLater or a thread of their own.
     */
    @Test(timeOut = 180000)
    public void testASecondSyncIsTurnedAway() throws Exception
    {
        try (StandInStation station = new StandInStation((path, n) -> null))
        {
            TestStationAddress.set(station.address());
            openAWindow();
            station.hold("/");

            Thread first = new Thread(this::syncThroughTheWindow);

            first.start();
            assertTrue(station.awaitHeld(), "precondition: the first sync never asked the station");

            final int[] second = {0};
            Thread other = new Thread(() -> second[0] = syncThroughTheWindow());

            other.start();
            other.join(30000);

            // The constant, not a literal: -1 already means "the sync failed" to every caller
            assertEquals(second[0], ProgramConstants.integer(TrainControlUI.class, "SYNC_ALREADY_RUNNING"),
                "a second sync ran while the first was still inside the reconciliation - two workers "
                + "replacing the same databases at once, which the event thread used to make "
                + "impossible");
            assertNotEquals(second[0], -1,
                "a refusal must not look like a failure: every caller reads -1 as one, and the Sync "
                + "menu reports it as such");

            station.release();
            first.join(60000);
        }
    }

    private void openAWindow() throws Exception
    {
        ui = Components.onTheEventThread(() -> new TrainControlUI());
        SandboxedWindow.wire(ui, model);
    }

    private int syncThroughTheWindow()
    {
        return MainWindow.<Integer>call(ui, "syncWithCS2");
    }

    /**
     * Removes one of test/lokomotive.cs2's locomotives from the model, which the claims share, for the sync to bring
     * back; its name.
     */
    private static String aLocomotiveOnlyTheStationHas() throws Exception
    {
        String name = new CS2File(null, null).parseLocomotives(CS2File.parseFile(Files.newBufferedReader(
            Paths.get("test/lokomotive.cs2")))).get(0).getName();

        model.deleteLoc(name);

        assertFalse(model.getLocList().contains(name),
            "precondition: \"" + name + "\" should have just been removed");

        return name;
    }

    /** The station the model syncs with, serving the sample files this suite keeps. */
    private static StandInStation servingTheSampleFiles() throws Exception
    {
        StandInStation station = new StandInStation((path, n) ->
        {
            String name = String.valueOf(Paths.get(path).getFileName());

            return name.matches("(lokomotive|fahrstrassen|magnetartikel)\\.cs2") ? StandInStation.file("test/" + name) : null;
        });

        TestStationAddress.set(station.address());

        return station;
    }
}
