package org.traincontrol.marklin.file;

import java.util.EnumMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * The one door for the pictures a Central Station holds (FR-368): they wait while the program's data is read or the
 * connection is made, and two are fetched at a time.  Pictures on this PC do not come through here.
 */
public final class StationPictures
{
    /** Who goes first: the picture looked at now, as the driven locomotive's, then the keyboard page, then the list. */
    public enum Turn { FIRST, PAGE, DATABASE }

    /** The longest wait after the last file of data was asked for, so no fault keeps pictures away. */
    private static final long LIMIT_MS = 15000;

    private static final Map<Turn, Queue<Runnable>> WAITING = new EnumMap<>(Turn.class);

    static
    {
        for (Turn turn : Turn.values()) WAITING.put(turn, new ConcurrentLinkedQueue<>());
    }

    private static final ExecutorService THREADS = Executors.newFixedThreadPool(2, runnable ->
    {
        Thread thread = new Thread(runnable, "station-pictures");

        thread.setDaemon(true);
        thread.setUncaughtExceptionHandler(MarklinControlStation.THREAD_ERRORS);

        return thread;
    });

    private static int reads;
    private static long lastAsked;

    private StationPictures()
    {
    }

    /** Pictures wait from now until each `hold` has its `release`. */
    public static synchronized void hold()
    {
        reads++;
        dataAsked();
    }

    public static synchronized void release()
    {
        reads--;
        StationPictures.class.notifyAll();
    }

    /** The limit counts from here. */
    static synchronized void dataAsked()
    {
        lastAsked = System.nanoTime();
    }

    /** Never on the event thread. */
    static synchronized void awaitTheData()
    {
        long left;

        try
        {
            while (reads > 0 && (left = LIMIT_MS - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - lastAsked)) > 0)
                StationPictures.class.wait(left);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /** Runs `work`, which fetches a picture, once its turn has come. */
    public static void load(Turn turn, Runnable work)
    {
        WAITING.get(turn).add(work);
        THREADS.execute(StationPictures::next);
    }

    /** Drops what still waits for this turn. */
    public static void drop(Turn turn)
    {
        WAITING.get(turn).clear();
    }

    /** Chooses the work only once it may run, so one asked for later can still go first. */
    private static void next()
    {
        awaitTheData();

        for (Queue<Runnable> turn : WAITING.values())
        {
            Runnable work = turn.poll();

            if (work == null) continue;

            work.run();
            return;
        }
    }
}
