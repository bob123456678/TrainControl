package regression;

import javax.swing.SwingUtilities;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveActions;
import org.traincontrol.gui.locomotive.LocomotiveIconActions;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.locomotive.LocomotiveStats;
import org.traincontrol.gui.locomotive.UsageChart;
import support.Reflect;

/** The locomotive features reach the window only as their `Main` (FR-339): each holds the window itself. */
public class testTheLocomotiveFeaturesHoldTheirWindow
{
    /**
     * The locomotive operations, the icon actions and Locomotive Settings hold the window, and the window answers the
     * settings window it opened, which the pressed Sync makes follow the sync.
     *
     * MUTATION: have the window's `locomotiveSettings()` answer null.
     */
    @Test
    public void testTheLocomotiveFeaturesHoldTheWindow() throws Exception
    {
        testTheLogIsStampedAndExports.inAWindow(ui ->
        {
            assertSame(Reflect.get(LocomotiveActions.class, ui.locomotiveActions, "ui"), ui,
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
     * The usage chart, built from the window, stays on top when the window does, and Locomotive Stats holds the window.
     *
     * MUTATION: in `UsageChart`'s constructor, `setAlwaysOnTop(false)`.
     */
    @Test
    public void testTheUsageChartTakesTheWindowsOnTop() throws Exception
    {
        testTheLogIsStampedAndExports.inAWindow(ui ->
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
