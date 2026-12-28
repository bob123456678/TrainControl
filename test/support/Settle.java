package support;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;

/**
 * A simulated run waited out by the railway's own state, never by a sleep of a guessed length.
 *
 * The railway is idle when `Layout.isRunning()` says so: autonomy's flag is down, no train holds a path, no journey thread
 * is choosing one and no timetable entry is pending.  That is the question the window asks before it gives Start back, so
 * a test that waits on it waits exactly as long as the program would.  Then the event thread is let finish what the end
 * of the run posted to it (`Components.settle`).
 *
 * A run to completion, as Graceful Stop gives one:
 *
 *     Settle.simulate(layout);
 *     layout.runLocomotives();
 *     assertTrue(Settle.journeys(train, 2, Settle.PATIENCE_MS), "the train made fewer than two journeys");
 *     assertTrue(Settle.gracefully(layout, Settle.PATIENCE_MS), "the run never came to rest");
 *
 * The private `settle` methods of the suite (fixed sleeps, or a few turns of the event thread) can be folded onto
 * {@link #idle} where they wait for a run, and onto `Components.settle` where they wait for the window.
 */
public final class Settle
{
    /**
     * How long a simulated run is given at most, in milliseconds: a ceiling, not a pause, as every wait here ends the
     * moment its condition holds.
     */
    public static final long PATIENCE_MS = 120000;

    private Settle()
    {
    }

    /**
     * Makes a simulation's railway, which simulates its trains by itself (FR-267), do so with no pauses: each sensor on
     * a train's way is set as it reaches it and cleared behind it, so a journey ends in a few milliseconds.
     */
    public static void simulate(Layout layout) throws Exception
    {
        // The minimum first: the railway refuses a maximum below it
        layout.setMinDelay(0);
        layout.setMaxDelay(0);
    }

    /**
     * Waits until the railway is idle by its own word, then lets the event thread finish; says whether it came to rest
     * in time.
     */
    public static boolean idle(final Layout layout, long atMostMs)
    {
        boolean rested = until(() -> !layout.isRunning(), atMostMs);

        Components.settle();

        return rested;
    }

    /**
     * Stops the run as Graceful Stop does - no train is sent again, and each one under way finishes its journey - and
     * waits until the railway is idle.
     */
    public static boolean gracefully(Layout layout, long atMostMs)
    {
        layout.stopLocomotives();

        return idle(layout, atMostMs);
    }

    /**
     * Waits until a train has finished at least this many journeys in all, by the count the railway keeps
     * (`Locomotive.getNumPaths`), which it moves once the journey's track is given back.
     */
    public static boolean journeys(final Locomotive train, final int total, long atMostMs)
    {
        return until(() -> train.getNumPaths() >= total, atMostMs);
    }

    /** Waits until a train is under way: the railway holds a path for it. */
    public static boolean underWay(final Layout layout, final Locomotive train, long atMostMs)
    {
        return until(() -> layout.getActiveLocomotives().containsKey(train), atMostMs);
    }

    /** Lets the main window's grid renderer finish its jobs, and the grids they post reach the panel. */
    public static void theDiagram(org.traincontrol.gui.TrainControlUI ui) throws Exception
    {
        java.util.concurrent.ExecutorService renderer = (java.util.concurrent.ExecutorService)
            Reflect.get(org.traincontrol.gui.TrainControlUI.class, ui, "LayoutGridRenderer");

        for (int round = 0; round < 3; round++)
        {
            Components.drain(1);

            renderer.submit(() -> { }).get(30, java.util.concurrent.TimeUnit.SECONDS);

            Components.drain(2);
        }
    }

    /**
     * Until the event thread and the Auto tab's search thread have both run dry; each queues work on the other.  A card
     * drawn again loses its tooltip, and works it out again only for a real pointer resting on it (OB-620): hover after this.
     */
    public static void theCards(org.traincontrol.gui.TrainControlUI ui) throws Exception
    {
        java.util.concurrent.ExecutorService renderer = ui.autonomyRenderer();

        for (int turn = 0; turn < 4; turn++)
        {
            Components.drain(1);
            renderer.submit(() -> { }).get();
        }

        Components.settle();
    }

    /** Waits for a condition of the program's state; whether it came true in time, asked once more at the end. */
    public static boolean until(BooleanSupplier condition, long atMostMs)
    {
        return Components.waitFor(condition, atMostMs) || condition.getAsBoolean();
    }

    /** Whether the latch came down within this time; an interrupt ends the wait and stays set. */
    public static boolean await(CountDownLatch latch, long timeout, TimeUnit unit)
    {
        try
        {
            return latch.await(timeout, unit);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();

            return false;
        }
    }

    /** True once the sync a press posted has ended; a wait of fixed length would let a slow sync outlive its claim. */
    public static boolean syncEnded(TrainControlUI ui) throws Exception
    {
        // A posted sync takes the flag before this runs, in the spinner's own event loop
        SwingUtilities.invokeAndWait(() -> { });

        AtomicBoolean inFlight = MainWindow.part(ui, "syncInFlight");

        if (!until(() -> !inFlight.get(), 60000)) return false;

        // The flag clears inside the event that ran the sync: the rest of that event, then what it posted (the start-up's
        // diagram refresh, which says "no track diagram" if a claim's sync has the layouts cleared when it runs)
        Components.drain(2);

        return true;
    }

    /** Whether no thread is inside `method`. */
    public static boolean noThreadIn(String method)
    {
        return Thread.getAllStackTraces().values().stream().noneMatch(trace -> Arrays.stream(trace)
            .anyMatch(f -> f.getMethodName().contains(method)));
    }

    /**
     * What this run returned, on a thread of its own, so that one that never ends fails with `stuck` instead of hanging
     * the suite; what it threw comes out as the cause.
     */
    public static <T> T ended(Callable<T> run, long atMostMs, String stuck) throws Exception
    {
        FutureTask<T> task = new FutureTask<>(run);
        Thread thread = new Thread(task, "a run waited for");

        thread.setDaemon(true);
        thread.start();

        if (!until(task::isDone, atMostMs))
        {
            thread.interrupt();

            throw new AssertionError(stuck);
        }

        return task.get();
    }

    /**
     * Drives the train over this route and waits until it arrives; whether the railway let it go.  A run that has not
     * arrived in time is stopped, and fails the claim rather than hang it.
     */
    public static boolean drive(Layout layout, Locomotive train, List<Edge> route, long atMostMs) throws Exception
    {
        FutureTask<Boolean> run = new FutureTask<>(() -> layout.executePath(route, train, 30, null));

        Thread driving = new Thread(run, "driving " + train.getName());

        driving.setDaemon(true);
        driving.start();

        try
        {
            return run.get(atMostMs, TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException wedged)
        {
            layout.stopLocomotives();

            throw new AssertionError(train.getName() + " never arrived at " + route.get(route.size() - 1).getEnd().getName());
        }
    }

    /**
     * Drives the train to the first station it may run to and has a route back from, one that does not turn it round; the
     * route it drove, or null where the railway lets it go to none.
     */
    public static List<Edge> driveToTheNextStation(Layout layout, Locomotive train, long atMostMs) throws Exception
    {
        Point home = layout.getLocomotiveLocation(train);

        for (Point next : layout.getPoints())
        {
            if (next == home || !next.isDestination() || next.isTerminus() || next.isReversing()) continue;

            List<Edge> out = layout.bfs(home, next, null);

            if (out == null || out.isEmpty() || layout.bfs(next, home, null) == null) continue;

            if (layout.isPathClear(out, train, false) && drive(layout, train, out, atMostMs)) return out;
        }

        return null;
    }
}
