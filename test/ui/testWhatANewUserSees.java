package ui;

import support.Reflect;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.prefs.Preferences;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.Components;
import support.Display;

/**
 * The window a new user first sees (FR-272): started as `MarklinControlStation.init` starts it (the connecting notice,
 * the model, then `display`), on a preference node
 * emptied for the claim, so every setting is at its `Preference` default.  Always on Top stays on here (Adam's ruling),
 * so `support.WindowsNotOnTop` leaves the window alone.
 */
public class testWhatANewUserSees
{
    /**
     * Centered on the screen, Always on Top on, power On at start-up and QWERTY ticked (Adam: "Always on top by default
     * - yes. power turning on at startup - yes. qwerty - yes"), and every other Preferences item at its default.
     *
     * MUTATION: drop `TrainControlUI.loadWindowBounds`'s `setLocationRelativeTo(null)` and the window opens in the
     * top-left corner; start `Preference.PAGE_TABS` on, or `KEYBOARD_LAYOUT` at 1, and its row of
     * `testTheMenuBarIsWired.preferences()`, which holds the defaults as literals, fails.
     */
    @Test(timeOut = 180000)
    public void testTheFirstWindowIsCenteredAtTheDefaults() throws Exception
    {
        Display.needed("the first window is a window");

        String run = System.getProperty(Util.PREFERENCES_PROPERTY);

        if (run == null || run.trim().isEmpty()) throw new SkipException("only in a run's own preference node: this"
            + " empties the node, which outside docs/tools/one.sh or battery.sh is the user's");

        Preferences node = TrainControlUI.getPrefs();
        Map<String, String> was = new LinkedHashMap<>();

        for (String key : node.keys()) was.put(key, node.get(key, null));

        support.SandboxedWindow sandboxed = null;
        MarklinControlStation model = null;

        // Check for Updates is on for a new user: the check is served here rather than asked of GitHub.
        Reflect.set(TrainControlUI.class, null, "releaseInfoForTests", (java.util.concurrent.Callable<org.json.JSONObject>) () -> { throw new IllegalStateException("no release in a test"); });

        try
        {
            node.clear();

            sandboxed = new support.SandboxedWindow();
            sandboxed.hold(support.LayoutSandbox.open());

            model = support.TestStation.simulated();

            final MarklinControlStation station = model;
            final TrainControlUI[] made = new TrainControlUI[1];

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    made[0] = new TrainControlUI();
                    made[0].showConnecting(I18n.t("ui.splashConnecting"));
                    made[0].setViewListener(station, new java.util.concurrent.CountDownLatch(1));
                    made[0].display();
                }
                catch (Exception e)
                {
                    throw new RuntimeException(e);
                }
            });

            final TrainControlUI ui = sandboxed.hold(made[0]);

            Components.drain(5);

            Rectangle at = Components.onTheEventThread(ui::getBounds);
            Point middle = GraphicsEnvironment.getLocalGraphicsEnvironment().getCenterPoint();

            assertTrue(Math.abs(at.x + at.width / 2 - middle.x) <= 2 && Math.abs(at.y + at.height / 2 - middle.y) <= 2,
                "a new user's window opens at " + at + ", not in the middle of the screen, " + middle);

            assertTrue(Components.onTheEventThread(() -> item(ui, "ui.main.toolbar.preferences", "ui.main.toolbar.winOnTop")
                .isSelected()) && ui.isAlwaysOnTop(), "Always on Top is not on for a new user");
            assertTrue(Components.onTheEventThread(() -> item(ui, "ui.main.toolbar.preferences", "ui.main.toolbar.startup",
                "ui.main.toolbar.powerOn").isSelected()), "power is not On at start-up for a new user");
            assertTrue(Components.onTheEventThread(() -> item(ui, "ui.main.toolbar.preferences",
                "ui.main.toolbar.locControl", "ui.main.toolbar.qwertyKeyboard").isSelected()), "the keyboard is not"
                + " QWERTY for a new user");
            assertTrue(Components.onTheEventThread(() -> ui.getJMenuBar().isVisible()), "a new user has no menu bar");

            for (Object[] row : regression.testTheMenuBarIsWired.preferences())
            {
                String[] path = (String[]) row[0];
                boolean shown = Components.onTheEventThread(() -> item(ui, path).isSelected());

                // A checkbox row holds its default; both radio groups start at their first choice, power On and QWERTY.
                boolean expected = row[2] instanceof Boolean ? (Boolean) row[2] : (Integer) row[2] == 0;

                assertEquals(shown, expected, String.join(" > ", path) + " is not at its default for a new user");
            }
        }
        finally
        {
            Reflect.set(TrainControlUI.class, null, "releaseInfoForTests", null);

            try
            {
                if (sandboxed != null) sandboxed.close();

                if (model != null) model.stop();
            }
            finally
            {
                node.clear();

                for (Map.Entry<String, String> each : was.entrySet()) node.put(each.getKey(), each.getValue());

                node.flush();
            }
        }
    }

    /** The menu item down this path of keys, each menu opened as a click opens it so its listeners fill it. */
    private static JMenuItem item(TrainControlUI ui, String... path)
    {
        JMenuBar bar = ui.getJMenuBar();
        JMenuItem at = null;

        for (int i = 0; i < bar.getMenuCount() && at == null; i++)
        {
            JMenu menu = bar.getMenu(i);

            if (menu != null && menu.getText().replace("*", "").equals(I18n.t(path[0]))) at = menu;
        }

        for (int i = 1; i < path.length && at != null; i++)
        {
            JMenu menu = (JMenu) at;
            String text = I18n.t(path[i]);

            menu.setSelected(true);
            menu.setSelected(false);
            at = null;

            for (Component each : menu.getMenuComponents())
            {
                if (each instanceof JMenuItem && each.isVisible() && text.equals(((JMenuItem) each).getText()))
                {
                    at = (JMenuItem) each;
                }
            }
        }

        assertNotNull(at, "no menu item " + String.join(" > ", path));

        return at;
    }
}
