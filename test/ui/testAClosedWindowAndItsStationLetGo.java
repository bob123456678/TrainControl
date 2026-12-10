package ui;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import support.AskingWindows;
import support.Components;

/**
 * A Java API program that opens and closes the window and its station more than once keeps nothing of a closed one,
 * and prints each log line once (OB-590).
 */
public class testAClosedWindowAndItsStationLetGo
{
    private static final Logger LOG = Logger.getLogger(MarklinControlStation.class.getName());

    /** The threads a window and its station start that must end with them. */
    private static final Pattern THEIR_THREADS =
        Pattern.compile("DiagramMonitor|CoveredTrackRenderer|ReturnHomeTriageRenderer|log-writer|pool-\\d+-thread-\\d+");

    private static final long PATIENCE_MS = 20000;

    /** What the closed window and station left behind, each named; empty when they let go of everything. */
    private final List<String> leftBehind = new ArrayList<>();

    /**
     * Opens and closes a window and station twice: the closed selector is not displayable, the logger keeps no handler
     * of a stopped station, a line logs once, no thread of the first window and station runs on, its pools drop work
     * asked later, and the first window can be collected.
     *
     * MUTATION: drop any one release in `TrainControlUI.dispose` (the selector, the pools or their DiscardPolicy, the
     * monitor's timer) or in `MarklinControlStation.shutdown` (the log handler's removal or its close), and this fails.
     */
    @Test
    public void testASecondWindowFindsNothingOfTheFirst() throws Exception
    {
        final PrintStream console = System.out;
        final ByteArrayOutputStream printed = new ByteArrayOutputStream();
        final Set<Handler> handlersBefore = new HashSet<>(Arrays.asList(LOG.getHandlers()));

        // Each station's console handler writes to the System.out of its start, so both must start with this one
        System.setOut(new PrintStream(new OutputStream()
        {
            @Override
            public void write(int b) throws IOException
            {
                console.write(b);

                synchronized (printed)
                {
                    printed.write(b);
                }
            }
        }, true));

        AskingWindows.Railway second = null;

        try
        {
            WeakReference<TrainControlUI> first = openAndCloseTheFirst(handlersBefore);

            second = AskingWindows.openRailway("live-snapshot", null);

            final String marker = "OB-590 said once " + System.nanoTime();

            second.model.log(marker);

            for (Handler each : LOG.getHandlers()) each.flush();

            int times;

            synchronized (printed)
            {
                times = printed.toString().split(Pattern.quote(marker), -1).length - 1;
            }

            if (times != 1) leftBehind.add("a line logged through the second station printed " + times + " times");

            if (!Components.waitFor(() ->
            {
                System.gc();

                return first.get() == null;
            }, PATIENCE_MS))
            {
                leftBehind.add("the first window is still reachable after a garbage collection");
            }

            close(second);
            second = null;

            if (!handlersBefore.equals(new HashSet<>(Arrays.asList(LOG.getHandlers()))))
                leftBehind.add("the logger still holds a handler of the second station after it stopped");

            assertTrue(leftBehind.isEmpty(), "the closed windows and stations kept: " + leftBehind);
        }
        finally
        {
            System.setOut(console);

            if (second != null) close(second);
        }
    }

    /** Opens the first window, closes it and its station, says what they left, and lets go of all but a weak reference. */
    private WeakReference<TrainControlUI> openAndCloseTheFirst(Set<Handler> handlersBefore) throws Exception
    {
        final Set<Thread> threadsBefore = Thread.getAllStackTraces().keySet();
        final AskingWindows.Railway first = AskingWindows.openRailway("live-snapshot", null);

        try
        {
            assertTrue(Components.waitFor(() -> named("DiagramMonitor") != null, PATIENCE_MS),
                "precondition: the window's diagram monitor never started");
        }
        catch (AssertionError | RuntimeException notOpened)
        {
            close(first);

            throw notOpened;
        }

        final List<Thread> theirs = new ArrayList<>();

        for (Thread each : Thread.getAllStackTraces().keySet())
        {
            if (!threadsBefore.contains(each) && THEIR_THREADS.matcher(each.getName()).matches()) theirs.add(each);
        }

        close(first);

        try
        {
            first.ui.getTileImageLoader().execute(Thread::yield);
        }
        catch (RejectedExecutionException refused)
        {
            leftBehind.add("a pool of the closed window refuses work with an error instead of dropping it");
        }

        if (first.ui.getLocSelector().isDisplayable()) leftBehind.add("the closed window's locomotive selector is displayable");

        if (!handlersBefore.equals(new HashSet<>(Arrays.asList(LOG.getHandlers()))))
            leftBehind.add("the logger still holds a handler of the first station after it stopped");

        if (!Components.waitFor(() -> theirs.stream().noneMatch(Thread::isAlive), PATIENCE_MS))
        {
            List<String> running = new ArrayList<>();

            for (Thread each : theirs)
            {
                if (each.isAlive()) running.add(each.getName());
            }

            leftBehind.add("threads of the first window and station still run: " + running);
        }

        return new WeakReference<>(first.ui);
    }

    /** Closes the window and its station as a program does, then the sandbox. */
    private static void close(AskingWindows.Railway railway) throws Exception
    {
        try
        {
            Components.onTheEventThread(() ->
            {
                railway.ui.dispose();

                return null;
            });

            railway.model.shutdown();
        }
        finally
        {
            railway.sandbox.close();
        }
    }

    private static Thread named(String name)
    {
        for (Thread each : Thread.getAllStackTraces().keySet())
        {
            if (each.isAlive() && name.equals(each.getName())) return each;
        }

        return null;
    }
}
