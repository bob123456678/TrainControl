package ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Display;
import support.LogTap;
import support.Reflect;

/**
 * Autonomy cuts the power when the Central Station's answer time passes the limit set for it (safety, FR-294): trains
 * must not keep running on a link that no longer answers.  The window's latency check is driven with a made-up answer
 * time on a simulated station whose railway is running with a 100 ms limit.
 *
 * MUTATION: invert the limit test in `TrainControlUI.checkAutoLayoutLatency` and the first, third and fourth claims
 * fail; drop its `this.model.stop()` and the first two fail; log or ask whatever the power was and the second fails.
 *
 * @author Adam
 */
public class testTheLatencyLimitCutsThePower
{
    private static final int LIMIT = 100;

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static Layout layout;

    /** What one drive of the check did. */
    private static final class Outcome
    {
        int stops;
        final List<String> logged = Collections.synchronizedList(new ArrayList<>());
        List<String> asked;
    }

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the check belongs to the main window, and a window needs a display");

        // On the plain test layout, which is no scenario, so not through support.Railway
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulatedWithWindowInDebug();
        model.setNetworkCommState(false);

        support.Components.drain(2);

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "there is no window");

        layout = model.getAutoLayout();

        layout.setMaxLatency(LIMIT);

        assertEquals(layout.getMaxLatency(), LIMIT, "precondition: the limit was not set");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (sandbox != null) sandbox.close();
    }

    /** Over the limit, power on: it is cut, logged once, and the user is told once. */
    @Test
    public void testOverTheLimitWithThePowerOnCutsItAndSaysSo() throws Exception
    {
        Outcome out = drive(true, true, LIMIT + 1);

        assertEquals(out.stops, 1, "an answer time over the limit did not cut the power");

        assertEquals(out.logged.size(), 1, "the cut was not logged exactly once: " + out.logged);

        assertEquals(out.asked.size(), 1, "the user was not told once that the power was cut: " + out.asked);

        assertTrue(out.asked.get(0).contains(LIMIT + " ms"), "the dialog does not name the limit: " + out.asked);
    }

    /** Over the limit, power already off: it is still cut, but nothing is logged and nobody is bothered. */
    @Test
    public void testOverTheLimitWithThePowerOffCutsItWithoutAsking() throws Exception
    {
        Outcome out = drive(false, true, LIMIT + 1);

        assertEquals(out.stops, 1, "an answer time over the limit did not cut a power the model believed was off");

        assertEquals(out.logged.size(), 0, "a power that was already off was logged as cut: " + out.logged);

        assertEquals(out.asked.size(), 0, "a power that was already off asked the user: " + out.asked);
    }

    /** At or under the limit nothing happens. */
    @Test
    public void testUnderTheLimitNothingHappens() throws Exception
    {
        for (double latency : new double[] {0, LIMIT - 1, LIMIT})
        {
            Outcome out = drive(true, true, latency);

            assertEquals(out.stops + out.logged.size() + out.asked.size(), 0,
                "an answer time of " + latency + " ms, within the limit, did something: " + out.stops + " stops, "
                + out.logged + ", " + out.asked);
        }
    }

    /** With autonomy not running, a slow answer is nobody's business here. */
    @Test
    public void testNothingHappensWhenAutonomyIsNotRunning() throws Exception
    {
        Outcome out = drive(true, false, LIMIT * 50);

        assertEquals(out.stops + out.logged.size() + out.asked.size(), 0,
            "a slow answer with no autonomy running cut the power");
    }

    /** Runs the window's check once with the power and the run as given, and reports what followed. */
    private static Outcome drive(boolean powerOn, boolean running, double latency) throws Exception
    {
        java.lang.reflect.Field power = Reflect.field(MarklinControlStation.class, "powerState");
        java.lang.reflect.Field run = Reflect.field(Layout.class, "running");

        final boolean powerWas = power.getBoolean(model);
        final Outcome out = new Outcome();

        Logger logger = Logger.getLogger(MarklinControlStation.class.getName());
        Handler tap = LogTap.messagesInto(out.logged);

        model.setSentMessageObserver(m ->
        {
            byte[] data = m == null ? null : m.getData();

            if (m != null && m.getCommand() == CS2Message.CMD_SYSTEM && data != null && data.length > 4
                && data[4] == CS2Message.CMD_SYSSUB_STOP)
            {
                out.stops++;
            }
        });

        logger.addHandler(tap);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.ok"))))
        {
            // Power and run are set directly: the simulation does not echo power, and a real run is out of scope
            power.setBoolean(model, powerOn);
            run.setBoolean(layout, running);

            Reflect.method(TrainControlUI.class, "checkAutoLayoutLatency", double.class).invoke(ui, latency);

            // The dialog is shown later on the event thread, and answered from the watcher
            for (int turn = 0; turn < 3; turn++) SwingUtilities.invokeAndWait(() -> { });

            // A dialog the check queued is open by now (modal, so the turns above ran inside it): count it, let it be answered
            int shown = 0;
            for (java.awt.Window w : java.awt.Window.getWindows()) if (w instanceof java.awt.Dialog && w.isShowing()) shown++;

            answering.awaitAsked(Math.max(shown, powerOn && running && latency > LIMIT ? 1 : 0), 5000);

            for (int turn = 0; turn < 3; turn++) SwingUtilities.invokeAndWait(() -> { });

            for (java.awt.Window w : java.awt.Window.getWindows())
                assertTrue(!(w instanceof java.awt.Dialog) || !w.isShowing(), "a dialog was left open: " + w);

            out.asked = new ArrayList<>(answering.asked());
        }
        finally
        {
            run.setBoolean(layout, false);
            power.setBoolean(model, powerWas);
            logger.removeHandler(tap);
            model.setSentMessageObserver(null);
        }

        out.logged.removeIf(line -> !line.contains("latency exceeded"));

        return out;
    }
}
