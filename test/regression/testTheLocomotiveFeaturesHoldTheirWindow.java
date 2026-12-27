package regression;

import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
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
import support.SandboxedWindow;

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
        SandboxedWindow.with("live-snapshot", ui ->
        {
            assertSame(Reflect.get(LocomotiveActions.class, ui.locomotiveActions(), "ui"), ui,
                "the locomotive operations' Main is not the window");
            assertSame(Reflect.get(LocomotiveIconActions.class, ui.locIconActions(), "ui"), ui,
                "the icon actions' Main is not the window");

            Locomotive l = ui.getModel().getLocomotives().get(0);
            LocomotiveSettingsWindow opened = Components.onTheEventThread(() ->
            {
                ui.openLocomotiveSettings(l, LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null);

                return ui.locomotiveSettings();
            });

            try
            {
                assertNotNull(opened, "the window does not answer the Locomotive Settings window it opened");
                assertSame(Reflect.get(LocomotiveSettingsWindow.class, opened, "main"), ui,
                    "Locomotive Settings' Main is not the window");
            }
            finally
            {
                if (opened != null) Components.run(opened::dispose);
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
        SandboxedWindow.with("live-snapshot", ui ->
        {
            Set<Integer> taken = new HashSet<>();
            int address = 0x3F00;

            for (Locomotive o : ui.getModel().getLocomotives()) taken.add(o.getAddress());
            while (taken.contains(address)) address--;

            Locomotive l = ((MarklinControlStation) ui.getModel()).newMFXLocomotive(GONE, address);

            List<Map<JButton, Locomotive>> pages = MainWindow.keyPages(ui);

            assertTrue(pages.size() > 1, "precondition: the window has more than one page");

            // A key of its own on each page: a page not yet shown holds no keys
            Components.run(() -> pages.forEach(page -> page.put(new JButton(), l)));

            MainWindow.setActiveLocomotive(ui, l);
            MainWindow.setCutTrain(ui, l, null);

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                SwingUtilities.invokeLater(() -> ui.locomotiveActions().deleteLoc(GONE, (MouseEvent) null));

                assertTrue(Components.waitFor(() -> ui.getModel().getLocByName(GONE) == null, 8000),
                    "precondition: Delete did not delete: " + answering.asked());
            }

            assertTrue(Components.onTheEventThread(() -> pages.stream().noneMatch(page -> page.containsValue(l))),
                "a key on some page still holds the deleted locomotive");
            assertNull(ui.getActiveLoc(), "the deleted locomotive is still the window's active one");
            assertNull(MainWindow.cutTrain(ui), "Control+X still holds the deleted locomotive");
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
        SandboxedWindow.with("live-snapshot", ui ->
        {
            JButton keyA = MainWindow.key(ui, KeyEvent.VK_A);
            Locomotive held = Components.onTheEventThread(() -> ui.getButtonLocomotive(keyA));
            Locomotive other = ui.getModel().getLocomotives().stream().filter(l -> l != held).findFirst().get();

            // The key the keyboard last chose
            Components.run(() -> MainWindow.set(ui, "currentButton", keyA));

            JPopupMenu menu = Components.onTheEventThread(() ->
                new LocomotiveSelectorContextMenu(ui.getLocSelector().getUI(), null, other));
            AbstractButton assign = Components.withText(menu, I18n.f("loc.ui.menuAssignToButton", "A"));

            assertNotNull(assign, "the locomotive database offers no Assign to the active key A");

            Components.run(() -> assign.doClick(0));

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
        SandboxedWindow.with("live-snapshot", ui ->
        {
            boolean wasOnTop = ui.isAlwaysOnTop();

            UsageChart chart = Components.onTheEventThread(() ->
            {
                ui.setAlwaysOnTop(true);

                return new UsageChart(ui);
            });

            try
            {
                assertTrue(chart.isAlwaysOnTop(), "the chart does not stay on top with the window");

                Object stats = MainWindow.part(ui, "stats");

                assertNotNull(stats, "precondition: the window built its Stats tab");
                assertSame(Reflect.get(LocomotiveStats.class, stats, "tcui"), ui, "Locomotive Stats' Main is not the window");
            }
            finally
            {
                Components.run(() ->
                {
                    chart.dispose();
                    ui.setAlwaysOnTop(wasOnTop);
                });
            }
        });
    }
}
