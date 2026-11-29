package support;

import java.awt.AWTEvent;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowEvent;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import javax.swing.JDialog;
import org.testng.IInvokedMethod;
import org.testng.IInvokedMethodListener;
import org.testng.ITestResult;

/**
 * Fails the test during which a dialog opened where the user could not answer it (FR-269), or the event thread threw
 * (FR-271).  The runners (docs/tools/one.sh, battery.sh) name it with TestNG's `-listener`, so every run has it: a
 * fault is printed after {@link #MARKER} and fails the method that ends next, test or configuration.
 */
public class FaultWatch implements IInvokedMethodListener
{
    /** What the runners print before each fault. */
    public static final String MARKER = "*** TEST FAULT";

    /** Event-thread throwables let pass: {text in the stack trace, why}.  A flake goes in flakes.tsv instead. */
    static final String[][] THROWS_ALLOWED = {};

    private static final List<String> faults = new ArrayList<>();

    /** Every window that has opened: an owner a test never showed is its fixture's choice, not a fault. */
    private static final Set<Window> opened = Collections.newSetFromMap(new WeakHashMap<>());

    private static boolean installed;

    /**
     * What is wrong with where this dialog stands, or null: it hangs off a window of ours that has not closed or been minimized (or, with
     * none, is always on top itself), is on a screen and is not under an always-on-top window.  `AskingWindows.assertAsked` holds every question to it too.
     */
    public static String faultOf(Window dialog)
    {
        final Window owner = dialog.getOwner();
        final String name = "\"" + (dialog instanceof JDialog ? ((JDialog) dialog).getTitle() : "") + "\" ("
            + DialogWatchdog.textOf(dialog) + ")";

        if ((owner == null || owner.getClass().getName().endsWith("SharedOwnerFrame")) && !dialog.isAlwaysOnTop())
        {
            return name + " hangs off no window of ours, so nothing keeps it in front";
        }

        synchronized (opened)
        {
            if (opened.contains(owner) && !owner.isShowing())
            {
                return name + " hangs off a " + owner.getClass().getSimpleName() + " that has closed";
            }
        }

        if (owner instanceof Frame && (((Frame) owner).getExtendedState() & Frame.ICONIFIED) != 0)
        {
            return name + " hangs off a " + owner.getClass().getSimpleName() + " that is minimized";
        }

        if (!onAScreen(dialog.getBounds())) return name + " opened off every screen, at " + dialog.getBounds();

        if (!dialog.isAlwaysOnTop())
        {
            for (Window each : Window.getWindows())
            {
                // Not its owner chain: an owned window is kept in front of its owner
                if (!javax.swing.SwingUtilities.isDescendingFrom(dialog, each) && each.isShowing()
                    && each.isAlwaysOnTop())
                {
                    return name + " stands under another always-on-top window, the " + each.getClass().getSimpleName()
                        + " \"" + (each instanceof Frame ? ((Frame) each).getTitle() : each instanceof java.awt.Dialog
                        ? ((java.awt.Dialog) each).getTitle() : "") + "\"";
                }
            }
        }

        return null;
    }

    private static boolean onAScreen(Rectangle bounds)
    {
        for (GraphicsDevice screen : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
        {
            if (screen.getDefaultConfiguration().getBounds().contains(bounds.getCenterX(), bounds.getCenterY())) return true;
        }

        return false;
    }

    /** Records an uncaught throwable of the event thread unless {@link #THROWS_ALLOWED} lets it pass. */
    public static void threw(Thread thread, Throwable error)
    {
        final StringWriter trace = new StringWriter();

        error.printStackTrace(new PrintWriter(trace));

        for (String[] allowed : THROWS_ALLOWED)
        {
            if (trace.toString().contains(allowed[0])) return;
        }

        record("the event thread threw " + trace.toString().trim());
    }

    private static void record(String fault)
    {
        System.out.println(MARKER + ": " + fault);
        System.out.flush();

        synchronized (faults)
        {
            faults.add(fault);
        }
    }

    /** The faults recorded since the last call, which then no longer fail anything: for a claim about this class. */
    public static List<String> take()
    {
        synchronized (faults)
        {
            final List<String> taken = new ArrayList<>(faults);

            faults.clear();

            return taken;
        }
    }

    /** Takes the faults a claim caused on purpose, each holding `expected`; fails on any other, and on none. */
    public static void takeExpected(String expected)
    {
        final List<String> taken = take();

        for (String fault : taken)
        {
            if (!fault.contains(expected)) throw new AssertionError("a fault besides " + expected + ": " + fault);
        }

        if (taken.isEmpty()) throw new AssertionError("the expected fault never happened: " + expected);
    }

    private static synchronized void install()
    {
        if (installed) return;

        installed = true;

        // Each showing, so a dialog shown again is checked again; once per showing, as opening shows it once
        Toolkit.getDefaultToolkit().addAWTEventListener(event ->
        {
            if (event.getID() == WindowEvent.WINDOW_OPENED)
            {
                synchronized (opened)
                {
                    opened.add((Window) event.getSource());
                }
            }
            else if (event.getID() == ComponentEvent.COMPONENT_SHOWN && event.getSource() instanceof JDialog)
            {
                final String fault = faultOf((Window) event.getSource());

                if (fault != null) record("a dialog " + fault);
            }
        }, AWTEvent.WINDOW_EVENT_MASK | AWTEvent.COMPONENT_EVENT_MASK);

        final Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();

        Thread.setDefaultUncaughtExceptionHandler((thread, error) ->
        {
            if (EventQueue.isDispatchThread()) threw(thread, error);

            if (before != null)
            {
                before.uncaughtException(thread, error);
            }
            else
            {
                System.err.print("Exception in thread \"" + thread.getName() + "\" ");
                error.printStackTrace();
            }
        });
    }

    @Override
    public void beforeInvocation(IInvokedMethod method, ITestResult result)
    {
        install();
    }

    @Override
    public void afterInvocation(IInvokedMethod method, ITestResult result)
    {
        final List<String> found = take();

        if (found.isEmpty() || result.getStatus() != ITestResult.SUCCESS) return;

        result.setStatus(ITestResult.FAILURE);
        result.setThrowable(new AssertionError(found.size() + " fault(s) during the test: " + String.join("; ", found)));
    }
}
