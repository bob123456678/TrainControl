package support;

import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * The simulated control station a test starts, one entry point per set-up the suite uses.
 *
 * Each is `MarklinControlStation.init` in simulation with the power left off, run through
 * `TestStationAddress.withNoStation`, so the init's sync goes nowhere and no Central Station is contacted.  Open a
 * `LayoutSandbox` first: init loads whatever layout the preference names.
 */
public final class TestStation
{
    private TestStation()
    {
    }

    /** No window, not in debug. */
    public static MarklinControlStation simulated() throws Exception
    {
        return start(false, false);
    }

    /**
     * No window, in debug: `Layout.setSimulate` refuses outside debug, and an unconnected station logs what it would
     * have sent only in debug.
     */
    public static MarklinControlStation simulatedInDebug() throws Exception
    {
        return start(false, true);
    }

    /** With the application's own window (`getGUI()`), not in debug.  Needs a display. */
    public static MarklinControlStation simulatedWithWindow() throws Exception
    {
        return start(true, false);
    }

    /** With the application's own window (`getGUI()`), in debug.  Needs a display. */
    public static MarklinControlStation simulatedWithWindowInDebug() throws Exception
    {
        return start(true, true);
    }

    private static MarklinControlStation start(boolean showUI, boolean debug) throws Exception
    {
        MarklinControlStation started = TestStationAddress.withNoStation(() -> MarklinControlStation.init(null, true,
            showUI, false, debug));

        // Once the start-up raise has handed Always on Top back (two 400 ms tries on a hidden desktop): a question asked
        // meanwhile stands under the window
        if (showUI && started.getGUI() instanceof TrainControlUI)
        {
            final TrainControlUI ui = (TrainControlUI) started.getGUI();
            final boolean onTop = TrainControlUI.getPrefs().getBoolean(TrainControlUI.ONTOP_SETTING_PREF,
                TrainControlUI.ONTOP_SETTING_DEFAULT);

            if (!Settle.until(() -> Components.onTheEventThread(ui::isAlwaysOnTop) == onTop, 3000))
            {
                System.out.println("TestStation: the start-up raise had not handed Always on Top back after 3 s");
            }
        }

        return started;
    }
}
