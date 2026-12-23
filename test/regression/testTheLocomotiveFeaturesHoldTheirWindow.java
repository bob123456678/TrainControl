package regression;

import javax.swing.SwingUtilities;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.DiagramTrainKeys;
import org.traincontrol.gui.locomotive.LocomotiveActions;
import org.traincontrol.gui.locomotive.LocomotiveIconActions;
import org.traincontrol.gui.locomotive.LocomotiveSelectorContextMenu;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.locomotive.LocomotiveStats;
import org.traincontrol.gui.locomotive.UsageChart;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.MainWindow;
import support.Reflect;

/** The locomotive features reach the window only as their `Main` (FR-339): each holds the window itself. */
public class testTheLocomotiveFeaturesHoldTheirWindow
{
    private static final String GONE = "FH deleted locomotive";

    /**
     * The locomotive operations, the icon actions and Locomotive Settings hold the window, and the window answers the
     * settings window it opened, which the pressed Sync makes follow the sync.
     *
     * MUTATION: have the window's `locomotiveSettings()` answer null.
     */
    @Test
    public void testTheLocomotiveFeaturesHoldTheWindow() throws Exception
    {
        support.SandboxedWindow.with("live-snapshot", ui ->
        {
            assertSame(Reflect.get(LocomotiveActions.class, ui.locomotiveActions(), "ui"), ui,
                "the locomotive operations' Main is not the window");
            assertSame(Reflect.get(LocomotiveIconActions.class, ui.locIconActions(), "ui"), ui,
                "the icon actions' Main is not the window");

            Locomotive l = ui.getModel().getLocomotives().get(0);
            LocomotiveSettingsWindow[] opened = new LocomotiveSettingsWindow[1];

            SwingUtilities.invokeAndWait(() ->
            {
                ui.openLocomotiveSettings(l, LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null);
                opened[0] = ui.locomotiveSettings();
            });

            try
            {
                assertNotNull(opened[0], "the window does not answer the Locomotive Settings window it opened");
                assertSame(Reflect.get(LocomotiveSettingsWindow.class, opened[0], "main"), ui,
                    "Locomotive Settings' Main is not the window");
            }
            finally
            {
                if (opened[0] != null) SwingUtilities.invokeAndWait(opened[0]::dispose);
            }
        });
    }

    /**
     * A locomotive deleted through the operations' Delete, its question answered Yes, leaves no key holding it on any
     * page, nor the window's active locomotive, nor the train Control+X holds: the window forgets it everywhere.
     *
     * MUTATION: empty the window's `forgetDeletedLocomotive`, or keep a key on a page other than the first.
     */
    @Test
    public void testADeletedLocomotiveIsForgottenOnEveryPage() throws Exception
    {
        support.SandboxedWindow.with("live-snapshot", ui ->
        {
            java.util.Set<Integer> taken = new java.util.HashSet<>();
            int address = 0x3F00;
            boolean[] held = new boolean[1];

            for (Locomotive o : ui.getModel().getLocomotives()) taken.add(o.getAddress());
            while (taken.contains(address)) address--;

            Locomotive l = ((MarklinControlStation) ui.getModel()).newMFXLocomotive(GONE, address);

            @SuppressWarnings("unchecked")
            java.util.List<java.util.HashMap<javax.swing.JButton, Locomotive>> pages =
                (java.util.List<java.util.HashMap<javax.swing.JButton, Locomotive>>)
                Reflect.get(TrainControlUI.class, ui, "locMapping");

            Components.onTheEventThread(() ->
            {
                assertTrue(pages.size() > 1, "precondition: the window has more than one page");

                // A key of its own on each page: a page not yet shown holds no keys
                for (java.util.HashMap<javax.swing.JButton, Locomotive> page : pages)
                {
                    page.put(new javax.swing.JButton(), l);
                }

                Reflect.set(TrainControlUI.class, ui, "activeLoc", l);
                return null;
            });
            // As Control+X on the diagram leaves it
            Reflect.set(DiagramTrainKeys.class, ui.diagramLocGestures(), "cutLocomotive", l);

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                SwingUtilities.invokeLater(() -> Components.onTheEventThread(() -> Reflect.method(LocomotiveActions.class,
                    "deleteLoc", String.class, java.awt.Component.class).invoke(ui.locomotiveActions(), GONE, ui)));

                assertTrue(Components.waitFor(() -> ui.getModel().getLocByName(GONE) == null, 8000),
                    "precondition: Delete did not delete: " + answering.asked());
            }

            SwingUtilities.invokeAndWait(() ->
            {
                for (java.util.HashMap<javax.swing.JButton, Locomotive> page : pages)
                {
                    held[0] |= page.containsValue(l);
                }
            });

            assertTrue(!held[0], "a key on some page still holds the deleted locomotive");
            assertTrue(Reflect.get(TrainControlUI.class, ui, "activeLoc") == null,
                "the deleted locomotive is still the window's active one");
            assertNull(Reflect.get(DiagramTrainKeys.class, ui.diagramLocGestures(), "cutLocomotive"),
                "Control+X still holds the deleted locomotive");
        });
    }

    /**
     * The locomotive database's Assign item, as the database's Main builds it, names the window's active key and maps
     * the locomotive to that key.
     *
     * MUTATION: have the window's `getKeyForCurrentButton` answer -1 when the locomotive database asks.
     */
    @Test
    public void testTheDatabasesAssignItemMapsTheActiveKey() throws Exception
    {
        support.SandboxedWindow.with("live-snapshot", ui ->
        {
            javax.swing.JButton keyA = MainWindow.key(ui, java.awt.event.KeyEvent.VK_A);
            Locomotive held = Components.onTheEventThread(() -> ui.getButtonLocomotive(keyA));
            Locomotive other = ui.getModel().getLocomotives().stream().filter(l -> l != held).findFirst().get();

            // The key the keyboard last chose
            Components.onTheEventThread(() ->
            {
                Reflect.set(TrainControlUI.class, ui, "currentButton", keyA);

                return null;
            });

            javax.swing.JPopupMenu menu = Components.onTheEventThread(() ->
                new LocomotiveSelectorContextMenu(ui.getLocSelector().getUI(), null, other));
            javax.swing.AbstractButton assign = Components.withText(menu, I18n.f("loc.ui.menuAssignToButton", "A"));

            assertNotNull(assign, "the locomotive database offers no Assign to the active key A");

            Components.onTheEventThread(() ->
            {
                assign.doClick(0);

                return null;
            });

            assertSame(Components.onTheEventThread(() -> ui.getButtonLocomotive(keyA)), other,
                "Assign did not put the locomotive on the active key");
        });
    }

    /**
     * The usage chart, built from the window, stays on top when the window does, and Locomotive Stats holds the window.
     *
     * MUTATION: in `UsageChart`'s constructor, `setAlwaysOnTop(false)`.
     */
    @Test
    public void testTheUsageChartTakesTheWindowsOnTop() throws Exception
    {
        support.SandboxedWindow.with("live-snapshot", ui ->
        {
            UsageChart[] chart = new UsageChart[1];
            boolean wasOnTop = ui.isAlwaysOnTop();

            try
            {
                SwingUtilities.invokeAndWait(() ->
                {
                    ui.setAlwaysOnTop(true);
                    chart[0] = new UsageChart(ui);
                });

                assertTrue(chart[0].isAlwaysOnTop(), "the chart does not stay on top with the window");

                Object stats = Reflect.get(TrainControlUI.class, ui, "stats");

                assertNotNull(stats, "precondition: the window built its Stats tab");
                assertSame(Reflect.get(LocomotiveStats.class, stats, "tcui"), ui, "Locomotive Stats' Main is not the window");
            }
            finally
            {
                SwingUtilities.invokeAndWait(() ->
                {
                    if (chart[0] != null) chart[0].dispose();
                    ui.setAlwaysOnTop(wasOnTop);
                });
            }
        });
    }
}
