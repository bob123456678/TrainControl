package regression;

import java.awt.Rectangle;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.locomotive.LocomotiveActions;
import org.traincontrol.gui.locomotive.LocomotiveIconActions;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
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
     * The usage chart opens centered over the window, not over the screen, and on top when the window is.
     *
     * MUTATION: in `UsageChart`'s constructor, `setLocationRelativeTo(null)`.
     */
    @Test
    public void testTheUsageChartOpensOverTheWindow() throws Exception
    {
        testTheLogIsStampedAndExports.inAWindow(ui ->
        {
            UsageChart[] chart = new UsageChart[1];
            Rectangle[] at = new Rectangle[2];

            SwingUtilities.invokeAndWait(() ->
            {
                ui.setBounds(20, 20, 1000, 760);
                chart[0] = new UsageChart(ui);
                at[0] = ui.getBounds();
                at[1] = chart[0].getBounds();
            });

            try
            {
                Rectangle screen = ui.getGraphicsConfiguration().getBounds();

                assertTrue(at[1].width < at[0].width && at[1].height < at[0].height,
                    "precondition: the chart fits inside the window, so centering is not clamped: " + at[1]);
                assertTrue(Math.abs(at[0].getCenterX() - screen.getCenterX()) > 100,
                    "precondition: the window is not centered on the screen: " + at[0] + " on " + screen);
                assertEquals(at[1].getCenterX(), at[0].getCenterX(), 2, "the chart is not centered over the window");
                assertEquals(at[1].getCenterY(), at[0].getCenterY(), 2, "the chart is not centered over the window");
                assertEquals(chart[0].isAlwaysOnTop(), ui.isAlwaysOnTop(), "the chart's on-top is not the window's");
            }
            finally
            {
                SwingUtilities.invokeAndWait(chart[0]::dispose);
            }
        });
    }
}
