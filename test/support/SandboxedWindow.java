package support;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * One claim's main window over its own sandbox, and the cleanup such a claim ends with.
 *
 * Made where the claim starts, it reads the file chooser's folder then.  Inside the try, hand it the sandbox as
 * `LayoutSandbox.open` returns it and the window as it is built, so each is held before anything else can throw;
 * `close()` in that try's finally puts the folder back, disposes the window on the event thread, shuts its station down
 * and closes the sandbox, in that order, skipping what was never handed over; a step that throws leaves the later ones
 * undone.
 *
 *     final support.SandboxedWindow sandboxed = new support.SandboxedWindow();
 *     try
 *     {
 *         sandboxed.hold(support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"))).simulated();
 *         ui[0] = sandboxed.hold(openTheWindow());
 *         ...
 *     }
 *     finally
 *     {
 *         sandboxed.close();
 *     }
 */
public final class SandboxedWindow
{
    private final String folderWas = TrainControlUI.getPrefs().get(TrainControlUI.LAST_USED_FOLDER, null);

    private LayoutSandbox sandbox;

    private TrainControlUI ui;

    /** What a claim does with its window: the window, or null in a cleanup when it was never built. */
    public interface OnTheWindow
    {
        void run(TrainControlUI ui) throws Exception;
    }

    /** A claim on its own window over a sandboxed copy of the scenario. */
    public static void with(String scenario, OnTheWindow claim) throws Exception
    {
        with(scenario, claim, ui -> { });
    }

    /** The same, with the claim's own cleanup, run before the window and the sandbox are closed whatever it does. */
    public static void with(String scenario, OnTheWindow claim, OnTheWindow cleanup) throws Exception
    {
        open(scenario, copy -> { }, claim, cleanup);
    }

    // Beside `with`: testSwitchingToACentralStationLayout reads there that the sandbox is opened before the window
    private static void open(String scenario, OnTheSandbox prepare, OnTheWindow claim, OnTheWindow cleanup) throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the window needs a display");

        final SandboxedWindow sandboxed = new SandboxedWindow();

        TrainControlUI ui = null;

        try
        {
            prepare.run(sandboxed.hold(LayoutSandbox.open(Scenario.folderFor(scenario))));

            ui = sandboxed.hold(openSettled());

            claim.run(ui);
        }
        finally
        {
            try
            {
                cleanup.run(ui);
            }
            finally
            {
                sandboxed.close();
            }
        }
    }

    /** What a claim changes in its copy of the railway before the window opens on it. */
    public interface OnTheSandbox
    {
        void run(LayoutSandbox copy) throws Exception;
    }

    /** The same, on a copy that `prepare` has changed first. */
    public static void with(String scenario, OnTheSandbox prepare, OnTheWindow claim, OnTheWindow cleanup) throws Exception
    {
        open(scenario, prepare, claim, cleanup);
    }

    /** Runs `claim` on a window of live-snapshot with the power on, a simulation's echo answering; then stops any run. */
    public static void onAPoweredWindow(OnTheWindow claim) throws Exception
    {
        onAPoweredWindow(claim, ui -> { });
    }

    /** The same, with the claim's own cleanup, run once the run is stopped. */
    public static void onAPoweredWindow(OnTheWindow claim, OnTheWindow cleanup) throws Exception
    {
        final boolean echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        try
        {
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
            with("live-snapshot", ui ->
            {
                ui.getModel().go();
                assertTrue(Settle.until(() -> ui.getModel().getPowerState(), 5000), "precondition: the power is not on");
                claim.run(ui);
            }, ui ->
            {
                if (ui != null && ui.getModel().hasAutoLayout()) ui.getModel().getAutoLayout().stopLocomotives();

                cleanup.run(ui);
            });
        }
        finally
        {
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;
        }
    }

    /** The main window over the sandbox opened before this, its tiles drawn; {@link LogTap#logged} has its log from here on. */
    public static TrainControlUI openSettled() throws Exception
    {
        LogTap.listen();

        MarklinControlStation model = TestStation.simulatedInDebug();

        final TrainControlUI[] made = new TrainControlUI[1];

        SwingUtilities.invokeAndWait(() -> made[0] = new TrainControlUI());

        wire(made[0], model);

        final CountDownLatch settled = new CountDownLatch(1);

        made[0].whenTilesSettled(() -> settled.countDown());

        settled.await(30, TimeUnit.SECONDS);

        for (int turn = 0; turn < 4; turn++) SwingUtilities.invokeAndWait(() -> { });

        assertNotNull(made[0].getAutonomyViewerPanel(), "precondition: the window has no autonomy panel to import from");

        return made[0];
    }

    /** Holds the sandbox for {@link #close}, and returns it. */
    public LayoutSandbox hold(LayoutSandbox opened)
    {
        sandbox = opened;

        return opened;
    }

    /** Holds the window for {@link #close}, and returns it. */
    public TrainControlUI hold(TrainControlUI opened)
    {
        ui = opened;

        return opened;
    }

    /** Builds the main window on a station, as every window test does, holds it for {@link #close}, and returns it. */
    public TrainControlUI openWindow(org.traincontrol.marklin.MarklinControlStation station) throws java.io.IOException
    {
        TrainControlUI opened = Components.onTheEventThread(TrainControlUI::new);

        wire(opened, station);

        return hold(opened);
    }

    /**
     * Wires a window to its station on the event thread, as the application does: off it, the build can deadlock
     * against a resize.  Returns once wired, and throws what `setViewListener` threw.
     */
    public static void wire(TrainControlUI ui, org.traincontrol.model.ViewListener station) throws java.io.IOException
    {
        try
        {
            Components.onTheEventThread(() ->
            {
                ui.setViewListener(station, new java.util.concurrent.CountDownLatch(1));

                return null;
            });
        }
        catch (IllegalStateException e)
        {
            if (e.getCause() instanceof java.io.IOException) throw (java.io.IOException) e.getCause();
            if (e.getCause() instanceof Error) throw (Error) e.getCause();

            throw e;
        }
    }

    /** The sandbox held, or null before one is. */
    public LayoutSandbox sandbox()
    {
        return sandbox;
    }

    /**
     * Puts the folder back, then disposes the window held, shuts its station down and closes the sandbox held.  A
     * station left running keeps itself and its window, about 12 MB, until the JVM ends (OB-590).
     */
    public void close() throws Exception
    {
        putTheFolderBack(folderWas);

        if (ui != null)
        {
            final TrainControlUI closing = ui;

            SwingUtilities.invokeAndWait(() -> closing.dispose());

            if (closing.getModel() instanceof MarklinControlStation) ((MarklinControlStation) closing.getModel()).shutdown();
        }

        if (sandbox != null) sandbox.close();
    }

    /**
     * A main window with no model, built on the event thread while a sandbox holds the layout preference (OB-111), so
     * its constructor never reads the operator's railway; the sandbox is closed again before this returns.
     */
    public static TrainControlUI build() throws Exception
    {
        LayoutSandbox sandbox = null;

        final TrainControlUI[] built = new TrainControlUI[1];

        try
        {
            // Inside the try, so nothing between the open and the close can leave the preference behind.
            sandbox = LayoutSandbox.open();

            SwingUtilities.invokeAndWait(() -> built[0] = new TrainControlUI());
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }

        return built[0];
    }

    /** The chooser remembers the folder a file was chosen in; puts the operator's back, unset included. */
    public static void putTheFolderBack(String folderWas)
    {
        if (folderWas == null) TrainControlUI.getPrefs().remove(TrainControlUI.LAST_USED_FOLDER);
        else TrainControlUI.getPrefs().put(TrainControlUI.LAST_USED_FOLDER, folderWas);
    }
}
