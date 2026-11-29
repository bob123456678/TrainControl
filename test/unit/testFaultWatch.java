package unit;

import java.util.List;
import javax.swing.JDialog;
import javax.swing.JFrame;
import org.testng.ITestResult;
import org.testng.internal.TestResult;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.FaultWatch;

/** `support.FaultWatch`'s rules, on dialogs built but never shown and on a test result made by hand. */
public class testFaultWatch
{
    /**
     * A dialog built with no owner hangs off Swing's hidden shared frame, and one over a window not on screen is no
     * better: both are faults, named with the dialog's title.
     *
     * MUTATION: drop the shared-frame test from `FaultWatch.faultOf` and the first is passed.
     */
    @Test
    public void testADialogWithNoRealOwnerIsAFault()
    {
        final JDialog alone = new JDialog((JFrame) null, "Alone");
        final JDialog overHidden = new JDialog(new JFrame(), "Over hidden");

        try
        {
            assertTrue(String.valueOf(FaultWatch.faultOf(alone)).contains("\"Alone\" () hangs off no window of ours"),
                "a dialog with no owner was passed: " + FaultWatch.faultOf(alone));
            assertTrue(String.valueOf(FaultWatch.faultOf(overHidden)).contains("hangs off a JFrame that is not showing"),
                "a dialog over a hidden window was passed: " + FaultWatch.faultOf(overHidden));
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
}
