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
 * The one door for the windows' pictures of locomotives and functions (FR-368), in the order of their turns.  Those a
 * Central Station holds wait while the program's data is read or the connection is made, and two are fetched at a time;
 * those on this PC never wait for them.
 */
public final class StationPictures
{
    /** Who goes first: the picture looked at now, as the driven locomotive's, then the keyboard page, then the lists. */
    public enum Turn { FIRST, PAGE, FUNCTIONS, DATABASE }

    /** The longest wait after the last file of data was asked for, so no fault keeps pictures away. */
    private static final long LIMIT_MS = 15000;

    private static final Line HERE = new Line(4), STATION = new Line(2);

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

    /** Runs `work`, which shows a picture of the station's or of this PC, once its turn has come. */
    public static void load(Turn turn, boolean stations, Runnable work)
    {
        Line line = stations ? STATION : HERE;

        line.waiting.get(turn).add(work);
        line.threads.execute(line::next);
    }

    /** Drops what still waits for this turn. */
    public static void drop(Turn turn)
    {
        HERE.waiting.get(turn).clear();
        STATION.waiting.get(turn).clear();
    }

    /** What waits, by turn, and the threads that take it. */
    private static final class Line
    {
        final Map<Turn, Queue<Runnable>> waiting = new EnumMap<>(Turn.class);

        final ExecutorService threads;

        Line(int most)
        {
            for (Turn turn : Turn.values()) this.waiting.put(turn, new ConcurrentLinkedQueue<>());

            this.threads = Executors.newFixedThreadPool(most, runnable ->
            {
                Thread thread = new Thread(runnable, "pictures");

                thread.setDaemon(true);
                thread.setUncaughtExceptionHandler(MarklinControlStation.THREAD_ERRORS);

                return thread;
            });
        }

        /** Chooses the work only once it may run, so one asked for later can still go first. */
        void next()
        {
            if (this == STATION) awaitTheData();

            for (Queue<Runnable> turn : this.waiting.values())
            {
                Runnable work = turn.poll();

                if (work == null) continue;

                work.run();
                return;
            }
        }
    }
}
