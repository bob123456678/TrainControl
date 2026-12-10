package regression;

import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import support.Answering;
import support.Components;
import support.FaultWatch;

/**
 * `support.FaultWatch`, which every run has, catches each fault as it happens in real windows: a dialog that opens with
 * no real owner, off every screen or under an always-on-top window (FR-269), and a throw on the event thread (FR-271).
 * Each claim takes the faults it made, so the watch fails none of them.
 */
public class testFaultsDuringATestFailIt
{
    @BeforeClass
    public void wearTheApplicationsLook()
    {
        org.traincontrol.gui.widgets.ApplicationLook.installLookAndFeel();
    }

    /**
     * MUTATION: drop the `WINDOW_OPENED` listener from `FaultWatch.install` and the dialog is not seen.
     */
    @Test
    public void testADialogWithNoOwnerIsCaughtWhenItOpens() throws Exception
    {
        assertFault(null, new int[] {200, 200}, null, "hangs off no window of ours");
    }

    /** MUTATION: drop the closed-owner test from `FaultWatch.faultOf` and the dialog is passed. */
    @Test
    public void testADialogOverAClosedWindowIsCaught() throws Exception
    {
        final JFrame owner = new JFrame("Owner");

        SwingUtilities.invokeAndWait(() ->
        {
            owner.setBounds(120, 120, 300, 200);
            owner.setVisible(true);
        });
        assertTrue(Components.waitFor(owner::isShowing, 10000), "the owner never showed");
        SwingUtilities.invokeAndWait(() -> owner.setVisible(false));

        assertFault(owner, new int[] {200, 200}, null, "hangs off a JFrame that has closed");
    }

    /** MUTATION: drop the minimized-owner test from `FaultWatch.faultOf` and the dialog is passed. */
    @Test
    public void testADialogOverAMinimizedWindowIsCaught() throws Exception
    {
        final JFrame owner = new JFrame("Owner");

        SwingUtilities.invokeAndWait(() ->
        {
            owner.setBounds(120, 120, 300, 200);
            owner.setVisible(true);
        });
        assertTrue(Components.waitFor(owner::isShowing, 10000), "the owner never showed");
        SwingUtilities.invokeAndWait(() -> owner.setExtendedState(JFrame.ICONIFIED));
        assertTrue(Components.waitFor(() -> (owner.getExtendedState() & JFrame.ICONIFIED) != 0, 10000),
            "precondition: the owner would not minimize");

        assertFault(owner, new int[] {200, 200}, null, "hangs off a JFrame that is minimized");
    }

    /**
     * A dialog shown again is checked again, once per showing: here over its window, then once that window has closed.
     *
     * MUTATION: check dialogs on `WINDOW_OPENED` only in `FaultWatch.install` and the second showing is passed.
     */
    @Test
    public void testADialogShownAgainIsCheckedAgain() throws Exception
    {
        final JFrame owner = new JFrame("Owner");
        final JDialog dialog = new JDialog(owner, "Probe");

        try
        {
            for (final boolean ownerUp : new boolean[] {true, false})
            {
                SwingUtilities.invokeAndWait(() ->
                {
                    dialog.setVisible(false);
                    owner.setBounds(120, 120, 300, 200);
                    owner.setVisible(ownerUp);
                    dialog.setBounds(200, 200, 200, 100);
                    dialog.setVisible(true);
                });
                assertTrue(Components.waitFor(dialog::isShowing, 10000), "the probe dialog never showed");
                SwingUtilities.invokeAndWait(() -> { });

                final List<String> faults = FaultWatch.take();

                assertTrue(ownerUp ? faults.isEmpty() : faults.size() == 1 && faults.get(0).contains("that has closed"),
                    (ownerUp ? "the first showing, over its window: " : "shown again over a closed window: ") + faults);
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(() ->
            {
                dialog.dispose();
                owner.dispose();
            });
        }
    }

    /** MUTATION: drop the screen test from `FaultWatch.faultOf` and the dialog is passed. */
    @Test
    public void testADialogOffEveryScreenIsCaught() throws Exception
    {
        assertFault(new JFrame("Owner"), new int[] {-30000, -30000}, null, "opened off every screen");
    }

    /** MUTATION: drop the always-on-top loop from `FaultWatch.faultOf` and the buried dialog is passed. */
    @Test
    public void testADialogUnderAnAlwaysOnTopWindowIsCaught() throws Exception
    {
        assertFault(new JFrame("Owner"), new int[] {200, 200}, ABOVE, "stands under another always-on-top window, the"
            + " JFrame \"Above\"");
    }

    /**
     * A dialog over its always-on-top owner, its own flag off as `TrainControlUI.choseFirst` turns it, stands in front
     * of that owner.
     *
     * MUTATION: compare the owner chain too in `FaultWatch.faultOf`'s always-on-top loop, and this is a fault.
     */
    @Test
    public void testADialogOverItsOwnAlwaysOnTopOwnerPasses() throws Exception
    {
        assertFault(onTop(new JFrame("Owner")), new int[] {200, 200}, null, null);
    }

    /** The same dialog under a different always-on-top window still faults, naming that window. */
    @Test
    public void testThatDialogUnderAnotherAlwaysOnTopWindowIsCaught() throws Exception
    {
        assertFault(onTop(new JFrame("Owner")), new int[] {200, 200}, ABOVE, "stands under another always-on-top"
            + " window, the JFrame \"Above\"");
    }

    /**
     * An always-on-top dialog of the same owner, a sibling, is not the probe's owner chain: the probe under it faults.
     *
     * MUTATION: also skip windows that share the dialog's owner in `FaultWatch.faultOf`'s always-on-top loop, and this
     * fails.
     */
    @Test
    public void testADialogUnderAnAlwaysOnTopSiblingIsCaught() throws Exception
    {
        assertFault(new JFrame("Owner"), new int[] {200, 200}, owner -> new JDialog(owner, "Above"), "stands under"
            + " another always-on-top window, the JDialog \"Above\"");
    }

    /** A plain frame on top of everything. */
    private static final java.util.function.Function<JFrame, Window> ABOVE = owner -> new JFrame("Above");

    private static JFrame onTop(JFrame frame)
    {
        frame.setAlwaysOnTop(true);

        return frame;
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

        final Thread other = new Thread(() ->
        {
            throw new IllegalStateException("a worker's probe throw");
        });

        other.start();
        other.join();

        assertEquals(FaultWatch.take(), new ArrayList<String>(), "a worker thread's throw was taken for the event thread's");
    }

    /**
     * `Answering` keeps a record of each file chooser it answers, read as it stood: here over a showing window.
     *
     * MUTATION: drop the `choosers.add` line from `Answering` and no record is kept.
     */
    @Test
    public void testAnAnsweredChooserIsRecordedWhereItStood() throws Exception
    {
        final JFrame owner = new JFrame("Owner");

        try (Answering answering = Answering.start(message -> null))
        {
            SwingUtilities.invokeAndWait(() ->
            {
                owner.setBounds(120, 120, 300, 200);
                owner.setVisible(true);
            });
            SwingUtilities.invokeLater(() -> new JFileChooser().showSaveDialog(owner));

            assertTrue(Components.waitFor(() -> !answering.choosers().isEmpty(), 10000), "the chooser was not recorded");

            final Answering.Question chooser = answering.choosers().get(0);

            assertTrue(chooser.owner == owner && chooser.fault == null && chooser.buttons.isEmpty(),
                "the chooser's record: owner " + chooser.owner + ", fault " + chooser.fault + ", buttons " + chooser.buttons);
        }
        finally
        {
            SwingUtilities.invokeAndWait(owner::dispose);
        }

        assertEquals(FaultWatch.take(), new ArrayList<String>(), "a chooser over a showing window was a fault");
    }

    /**
     * Shows a dialog over `owner` (null for none, else shown first) at `where`, with the always-on-top window `above`
     * builds over the owner (null for none), and asserts the one fault it caught contains `fault` (null: none).
     */
    private static void assertFault(JFrame owner, int[] where, java.util.function.Function<JFrame, Window> above,
        String fault) throws Exception
    {
        final Window[] shown = new Window[3];

        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                if (owner != null && !owner.isDisplayable())
                {
                    owner.setBounds(120, 120, 300, 200);
                    owner.setVisible(true);
                }

                if (above != null)
                {
                    shown[0] = above.apply(owner);
                    shown[0].setAlwaysOnTop(true);
                    shown[0].setBounds(100, 100, 300, 200);
                    shown[0].setVisible(true);
                }

                shown[1] = owner;
                shown[2] = new JDialog(owner, "Probe");
                // Off, as `choseFirst` turns it: a dialog takes an always-on-top owner's flag when built
                shown[2].setAlwaysOnTop(false);
                shown[2].setBounds(where[0], where[1], 200, 100);
                shown[2].setVisible(true);
            });

            assertTrue(Components.waitFor(() -> shown[2].isShowing(), 10000), "the probe dialog never showed");
            SwingUtilities.invokeAndWait(() -> { });

            final List<String> faults = FaultWatch.take();

            assertTrue(fault == null ? faults.isEmpty() : faults.size() == 1 && faults.get(0).contains(fault), "expected \""
                + fault + "\": " + faults);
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
