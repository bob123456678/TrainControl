package support;

import java.io.File;
import java.util.List;
import java.util.function.Consumer;
import org.testng.Assert;
import org.testng.SkipException;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.RemoteDeviceCollection;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;

/**
 * The main window shown over a sandboxed copy of a railway, on a simulated station in debug with no station to answer:
 * opened in one call, and closed in one.  `FrozenEditor` is the same railway in a hidden window.
 */
public final class Railway implements AutoCloseable
{
    public final LayoutSandbox sandbox;
    public final MarklinControlStation model;
    public final TrainControlUI ui;

    private Railway(LayoutSandbox sandbox, MarklinControlStation model)
    {
        this.sandbox = sandbox;
        this.model = model;
        this.ui = (TrainControlUI) model.getGUI();

        Assert.assertNotNull(this.ui, "there is no window");
    }

    /** Opens the window on a copy of a railway, a folder under `test/layouts`; skips the claim where there is no display. */
    public static Railway open(String scenario) throws Exception
    {
        return open(scenario, null);
    }

    /** The same, once `inTheSandbox` (null: nothing) has changed the copy, given its folder. */
    public static Railway open(String scenario, Consumer<File> inTheSandbox) throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("these claims need a display");

        LayoutSandbox opened = null;

        try
        {
            opened = LayoutSandbox.open(Scenario.folderFor(scenario));

            if (inTheSandbox != null) inTheSandbox.accept(opened.getFolder());

            MarklinControlStation station = TestStation.simulatedWithWindowInDebug();

            station.setNetworkCommState(false);

            Components.drain(2);

            return new Railway(opened, station);
        }
        catch (Exception | Error failed)
        {
            // Closing puts the layout preference back
            if (opened != null) opened.close();

            throw failed;
        }
    }

    /** The setup's session, or null on a railway without one. */
    public AutonomySession session()
    {
        return ui.getAutonomySession();
    }

    /** Waits until the railway has this many pages and the window has settled; closes it and fails when it does not. */
    public Railway withPages(int count) throws Exception
    {
        try
        {
            Assert.assertTrue(Components.waitFor(() -> model.getLayoutList().size() == count, 20000),
                "precondition: the railway does not have its " + count + " pages: " + model.getLayoutList());

            Components.settle();

            return this;
        }
        catch (Exception | Error failed)
        {
            close();

            throw failed;
        }
    }

    /**
     * Runs a door over a database holding only these locomotives, in memory, and puts the rest back: an empty or a
     * one-train database is a state a door asks about, and no other test shares this model.
     */
    @SuppressWarnings("unchecked")
    public static void withOnlyTheseLocomotives(MarklinControlStation model, List<String> keep, Components.Action door) throws Exception
    {
        final RemoteDeviceCollection<MarklinLocomotive, String> db =
            (RemoteDeviceCollection<MarklinLocomotive, String>) Reflect.get(MarklinControlStation.class, model, "locDB");

        final List<MarklinLocomotive> all = db.getItems();

        for (MarklinLocomotive each : all)
        {
            if (!keep.contains(each.getName())) db.delete(each.getName());
        }

        try
        {
            door.run();
        }
        finally
        {
            for (MarklinLocomotive each : all)
            {
                if (!db.hasName(each.getName())) db.add(each, each.getName(), each.getUID());
            }
        }
    }

    /**
     * Closes the dialogs and editors left open, the window, the station and the sandbox, each whatever failed before; a
     * station left running keeps itself and its window until the JVM ends (OB-590).
     */
    @Override
    public void close() throws Exception
    {
        try
        {
            Questions.closeAll();
            EditorWindow.closeAll();
        }
        finally
        {
            try
            {
                Components.onTheEventThread(() ->
                {
                    ui.dispose();

                    return null;
                });
            }
            finally
            {
                try
                {
                    model.stop();
                    model.shutdown();
                }
                finally
                {
                    sandbox.close();
                }
            }
        }
    }
}
