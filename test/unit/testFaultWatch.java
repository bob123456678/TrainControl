package unit;

import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Window;
import java.util.List;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import org.testng.ITestResult;
import org.testng.internal.TestResult;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.FaultWatch;

/** `support.FaultWatch`'s rules, on dialogs built but never shown and on a test result made by hand. */
public class testFaultWatch
{
    /**
     * A dialog built with no owner hangs off Swing's hidden shared frame: a fault, named with its title, unless it is
     * always on top itself.  One over a window never shown is a test fixture's choice, not a fault.
     *
     * MUTATION: drop the shared-frame test from `FaultWatch.faultOf` and the first is passed.
     */
    @Test
    public void testADialogWithNoRealOwnerIsAFault()
    {
        final JDialog alone = new JOptionPane().createDialog(null, "Alone");
        final JDialog overHidden = new JOptionPane().createDialog(new Frame(), "Over unshown");

        try
        {
            final String fault = String.valueOf(FaultWatch.faultOf(alone));

            assertTrue(fault.startsWith("\"Alone\" (") && fault.endsWith("hangs off no window of ours, so nothing keeps it"
                + " in front"), "a dialog with no owner was passed: " + fault);
            assertNull(FaultWatch.faultOf(overHidden), "a dialog over a window never shown was a fault");

            alone.setAlwaysOnTop(true);
            assertNull(FaultWatch.faultOf(alone), "a dialog with no owner but always on top itself was a fault");

            final Dialog bare = new Dialog((Window) null, "Bare");

            bare.setAlwaysOnTop(true);
            assertNull(FaultWatch.faultOf(bare), "a dialog with a null owner, always on top itself, was a fault");
            bare.dispose();
        }
        finally
        {
            alone.dispose();
            overHidden.getOwner().dispose();
        }
    }

    /**
     * An event-thread throwable is recorded once and fails the method that ends next, keeping a failure it already
     * had; a passed method with nothing recorded stays passed.
     *
     * MUTATION: skip `setStatus` in `FaultWatch.afterInvocation` and the passed method stays passed.
     */
    @Test
    public void testAThrowFailsTheMethodThatEndsNext()
    {
        final FaultWatch watch = new FaultWatch();
        final ITestResult passed = new TestResult();

        passed.setStatus(ITestResult.SUCCESS);
        watch.afterInvocation(null, passed);
        assertEquals(passed.getStatus(), ITestResult.SUCCESS, "a method with no fault was failed");

        FaultWatch.threw(Thread.currentThread(), new IllegalStateException("probe one"));
        watch.afterInvocation(null, passed);

        assertEquals(passed.getStatus(), ITestResult.FAILURE, "the throw did not fail the method");
        assertTrue(passed.getThrowable().getMessage().contains("probe one"), "the failure does not name the throw");

        final ITestResult failed = new TestResult();
        final AssertionError own = new AssertionError("its own");

        failed.setStatus(ITestResult.FAILURE);
        failed.setThrowable(own);
        FaultWatch.threw(Thread.currentThread(), new IllegalStateException("probe two"));
        watch.afterInvocation(null, failed);

        assertSame(failed.getThrowable(), own, "a failed method lost its own failure");

        final List<String> left = FaultWatch.take();

        assertTrue(left.isEmpty(), "a fault outlived the method it failed: " + left);
    }

    /**
     * A fault a claim caused on purpose is taken, and any other fault with it fails the claim, naming it.
     *
     * MUTATION: drop the `contains` check in `FaultWatch.takeExpected`, and the other fault passes.
     */
    @Test
    public void testOnlyTheExpectedFaultIsTaken()
    {
        FaultWatch.threw(Thread.currentThread(), new IllegalStateException("on purpose"));
        FaultWatch.takeExpected("on purpose");

        assertTrue(FaultWatch.take().isEmpty(), "the expected fault was left to fail the method");

        FaultWatch.threw(Thread.currentThread(), new IllegalStateException("by mistake"));

        String said = null;

        try
        {
            FaultWatch.takeExpected("on purpose");
        }
        catch (AssertionError refused)
        {
            said = refused.getMessage();
        }

        assertTrue(said != null && said.contains("by mistake"), "a fault besides the expected one passed: " + said);
    }

    /**
     * Every fault taken is checked: an expected one first does not let another after it pass.
     *
     * MUTATION: return from `FaultWatch.takeExpected` at the first fault holding `expected`, and this fails.
     */
    @Test
    public void testAFaultAfterTheExpectedOneStillFails()
    {
        FaultWatch.threw(Thread.currentThread(), new IllegalStateException("on purpose"));
        FaultWatch.threw(Thread.currentThread(), new IllegalStateException("by mistake"));

        assertTrue(String.valueOf(refusal("on purpose")).contains("by mistake"), "a fault after the expected one passed");
    }

    /**
     * An expected fault that never happened fails the claim.
     *
     * MUTATION: drop the `taken.isEmpty()` check from `FaultWatch.takeExpected`, and this fails.
     */
    @Test
    public void testAnExpectedFaultThatNeverHappenedFails()
    {
        FaultWatch.take();

        assertTrue(String.valueOf(refusal("on purpose")).contains("never happened"), "a missing expected fault passed");
    }

    /** What `takeExpected` threw, or null. */
    private static String refusal(String expected)
    {
        try
        {
            FaultWatch.takeExpected(expected);

            return null;
        }
        catch (AssertionError refused)
        {
            return refused.getMessage();
        }
    }
}
