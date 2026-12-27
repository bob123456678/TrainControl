package support;

import java.util.ArrayList;
import java.util.List;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;

/** A route that runs and changes nothing, for a claim about what waits while one does. */
public final class RunningRoute
{
    private RunningRoute()
    {
    }

    public static final String PROBE = "setup edit probe route";

    /**
     * Marks the probe route running, as `MarklinRoute.execRoute` marks it, or stops it - making it first.
     *
     * @param ui the window
     * @param runs whether it runs
     */
    public static void aRouteRuns(TrainControlUI ui, boolean runs)
    {
        MarklinControlStation model = (MarklinControlStation) ui.getModel();

        if (model.getRoute(PROBE) == null)
        {
            List<RouteCommand> commands = new ArrayList<>();

            commands.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

            assertTrue(model.newRoute(PROBE, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "precondition: the probe route could not be made");
        }

        if (runs)
        {
            assertTrue(model.getRoute(PROBE).setExecuting(), "precondition: the probe route would not run");
        }
        else
        {
            model.getRoute(PROBE).stopExecuting();
        }

        assertFalse(model.isAutonomyRunning(), "precondition: autonomy is running, so this is not a route alone");
    }
}
