package support;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.QueuedLogHandler;

/**
 * The main window over a sandbox's copy of the live snapshot, opened by each class before a claim and closed after it,
 * with the track editor the claim opened and the route it added as {@link #ROUTE}.
 */
public abstract class LiveSnapshotWindow
{
    protected static final String ROUTE = "OB-324 route";

    protected static final long PATIENCE_MS = 20000;

    protected LayoutSandbox sandbox;
    protected MarklinControlStation model;
    protected TrainControlUI ui;
    protected LayoutEditor editor;

    /** Takes the railway `AskingWindows.openRailway` opened and waits for its five pages. */
    protected void opened(AskingWindows.Railway railway) throws Exception
    {
        sandbox = railway.sandbox;
        model = railway.model;
        ui = railway.ui;

        assertTrue(Components.waitFor(() -> model.getLayoutList().size() == 5, PATIENCE_MS),
            "precondition: the railway does not have its five pages: " + model.getLayoutList());

        Components.settle();
    }

    /** What a class lets go of before anything closes; nothing here. */
    protected void beforeClosing() throws Exception
    {
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheWindow() throws Exception
    {
        try
        {
            beforeClosing();

            AskingWindows.closeEveryDialog();

            if (model != null && model.getRoute(ROUTE) != null) model.deleteRoute(ROUTE);

            if (editor != null)
            {
                final LayoutEditor closing = editor;

                Components.onTheEventThread(() ->
                {
                    closing.dispose();

                    return null;
                });
            }

            if (ui != null)
            {
                final TrainControlUI closing = ui;

                // Each of these would hold the window and its railway for the rest of the class (OB-587): the selector
                // the window packs but never shows stays displayable, and the monitor's timer runs on.
                Components.onTheEventThread(() ->
                {
                    if (closing.getLocSelector() != null) closing.getLocSelector().dispose();
                    if (closing.diagramMonitorDriver != null) closing.diagramMonitorDriver.stop();

                    closing.dispose();

                    return null;
                });
            }

            if (model != null)
            {
                model.stop();
                model.shutdown();
            }
        }
        finally
        {
            // Every station adds a log handler, writing from a thread of its own, that holds it (OB-587)
            Logger log = Logger.getLogger(MarklinControlStation.class.getName());

            for (Handler each : log.getHandlers())
            {
                if (!(each instanceof QueuedLogHandler)) continue;

                log.removeHandler(each);
                each.close();
            }

            editor = null;
            ui = null;
            model = null;

            if (sandbox != null) sandbox.close();

            sandbox = null;
        }
    }

    /** Adds a route with this ID unless there is one. */
    protected void giveARoute(int id)
    {
        if (model.getRoute(id) != null) return;

        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(ROUTE, id, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route was not added");
    }
}
