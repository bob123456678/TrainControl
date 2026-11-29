package regression;

import java.awt.Window;
import java.util.List;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.Components;
import support.FaultWatch;

/**
 * `support.FaultWatch`, which every run has, catches each fault as it happens in real windows: a dialog that opens with
 * no real owner, off every screen or under an always-on-top window (FR-269), and a throw on the event thread (FR-271).
 * Each claim takes the faults it made, so the watch fails none of them.
 */
public class testFaultsDuringATestFailIt
{
    /**
     * MUTATION: drop the `WINDOW_OPENED` listener from `FaultWatch.install` and the dialog is not seen.
     */
    @Test
    public void testADialogWithNoOwnerIsCaughtWhenItOpens() throws Exception
    {
        assertFault(null, new int[] {200, 200}, false, "\"Probe\" () hangs off no window of ours");
    }

    /** MUTATION: drop the screen test from `FaultWatch.faultOf` and the dialog is passed. */
    @Test
    public void testADialogOffEveryScreenIsCaught() throws Exception
    {
        assertFault(new JFrame("Owner"), new int[] {-30000, -30000}, false, "\"Probe\" () opened off every screen");
    }

    /** MUTATION: drop the always-on-top loop from `FaultWatch.faultOf` and the buried dialog is passed. */
    @Test
    public void testADialogUnderAnAlwaysOnTopWindowIsCaught() throws Exception
    {
        assertFault(new JFrame("Owner"), new int[] {200, 200}, true, "\"Probe\" () stands under the always-on-top JFrame");
    }

    /** MUTATION: drop `Thread.setDefaultUncaughtExceptionHandler` from `FaultWatch.install` and the throw is missed. */
    @Test
    public void testAThrowOnTheEventThreadIsCaught() throws Exception
    {
        SwingUtilities.invokeLater(() ->
        {
            throw new IllegalStateException("a probe throw");
        });
        SwingUtilities.invokeAndWait(() -> { });

        final List<String> faults = FaultWatch.take();

        assertTrue(faults.size() == 1 && faults.get(0).startsWith("the event thread threw java.lang.IllegalStateException:"
            + " a probe throw"), "the throw was not caught: " + faults);
    }

    /**
     * Shows a dialog over `owner` (null for none, else shown first) at `where`, with an always-on-top window up if
     * `onTop`, and asserts the one fault it caught contains `fault`.
     */
    private static void assertFault(JFrame owner, int[] where, boolean onTop, String fault) throws Exception
    {
        final Window[] shown = new Window[3];

        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                if (onTop)
                {
                    shown[0] = new JFrame("Above");
                    shown[0].setAlwaysOnTop(true);
                    shown[0].setBounds(100, 100, 300, 200);
                    shown[0].setVisible(true);
                }

                if (owner != null)
                {
                    owner.setBounds(120, 120, 300, 200);
                    owner.setVisible(true);
                    shown[1] = owner;
                }

                shown[2] = new JDialog(owner, "Probe");
                shown[2].setBounds(where[0], where[1], 200, 100);
                shown[2].setVisible(true);
            });

            assertTrue(Components.waitFor(() -> shown[2].isShowing(), 10000), "the probe dialog never showed");
            SwingUtilities.invokeAndWait(() -> { });

            final List<String> faults = FaultWatch.take();

            assertTrue(faults.size() == 1 && faults.get(0).contains(fault), "expected \"" + fault + "\": " + faults);
        }
        finally
        {
            SwingUtilities.invokeAndWait(() ->
            {
                for (Window each : shown) if (each != null) each.dispose();
            });
        }
    }
}
