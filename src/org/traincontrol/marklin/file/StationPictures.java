package org.traincontrol.marklin.file;

import java.io.IOException;
import java.io.InterruptedIOException;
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
    /** Who goes first: the picture looked at now (the driven locomotive's), the keyboard page showing, the database. */
    public enum Turn { FIRST, PAGE, DATABASE }

    /** Pictures stop waiting this long after the last file of data was asked for, so no fault keeps them away. */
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

    // Reads of the program's data under way, and when a file was last asked for; both under the class's lock
    private static int reads;
    private static long lastAsked;

    private StationPictures()
    {
    }

    /** Pictures wait from now until as many `release` as `hold`. */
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

    /** A file of the program's data is asked for: the limit counts from here. */
    static synchronized void dataAsked()
    {
        lastAsked = System.nanoTime();
    }

    /** Waits until no data is being read, or the limit is over; never called on the event thread. */
    static synchronized void awaitTheData() throws IOException
    {
        long left;

        try
        {
            while (reads > 0 && (left = LIMIT_MS - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - lastAsked)) > 0)
                StationPictures.class.wait(left);
        }
        catch (InterruptedException e)
        {
            throw new InterruptedIOException();
        }
    }

    /** Runs `work`, which fetches a picture of the station's, once it may and its turn has come. */
    public static void load(Turn turn, Runnable work)
    {
        WAITING.get(turn).add(work);
        THREADS.execute(StationPictures::next);
    }

    /** Drops the pictures still waiting for this turn: what asked for them is no longer shown. */
    public static void drop(Turn turn)
    {
        WAITING.get(turn).clear();
    }

    /** Runs the first of the works waiting, chosen only when it may run, so one asked for later can still go first. */
    private static void next()
    {
        try
        {
            awaitTheData();
        }
        catch (IOException e)
        {
            // Interrupted: the work's own read says so
        }

        for (Queue<Runnable> turn : WAITING.values())
        {
            Runnable work = turn.poll();

            if (work == null) continue;

            work.run();
            return;
        }
    }
}
