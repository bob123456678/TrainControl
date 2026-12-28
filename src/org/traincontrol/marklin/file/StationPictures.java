package org.traincontrol.marklin.file;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * The one door for the windows' pictures of locomotives and functions (FR-368), in the order of their turns.  Those a
 * Central Station holds wait while the program's data is read or the connection is made, and two are fetched at a time;
 * those on this PC never wait for them.  A station's picture is kept on this PC (`KeptPictures`): the copy is shown at
 * once, and the station is asked about it once a session, after everything on screen (FR-369).
 */
public final class StationPictures
{
    /** Who goes first: the picture looked at now, as the driven locomotive's, then the keyboard page, then the lists. */
    public enum Turn { FIRST, PAGE, FUNCTIONS, DATABASE, CHECK }

    /** The longest wait after the last file of data was asked for, so no fault keeps pictures away. */
    private static final long LIMIT_MS = 15000;

    /** The pauses after which a picture that failed is asked for again. */
    private static final long[] PAUSES_MS = {5000, 20000, 60000};

    private static final Line HERE = new Line(4), STATION = new Line(2);

    private static final ScheduledExecutorService LATER = Executors.newSingleThreadScheduledExecutor(StationPictures::thread);

    private static final Map<String, Picture> PICTURES = new ConcurrentHashMap<>();

    private static volatile Consumer<String> whenChanged = url -> { };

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

    /** Hears the address of a picture the station has changed or no longer has, before it is drawn again. */
    public static void whenChanged(Consumer<String> heard)
    {
        whenChanged = heard;
    }

    /** Runs `work`, which shows a picture of the station's or of this PC, once its turn has come, `still` permitting. */
    public static void load(Turn turn, boolean stations, BooleanSupplier still, Runnable work)
    {
        Line line = stations ? STATION : HERE;

        line.waiting.get(turn).add(new Work(still, work));
        line.threads.execute(line::next);
    }

    /**
     * Runs `work`, which shows the picture at `url`: at once when it is `decoded` or on this PC, else in its turn at the
     * station.  Again when the station turns out to have another, or answers after it had failed.
     */
    public static void show(Turn turn, String url, BooleanSupplier decoded, BooleanSupplier still, Runnable work)
    {
        load(turn, false, still, () ->
        {
            if (url == null || !url.startsWith("http"))
            {
                work.run();
                return;
            }

            Picture picture = PICTURES.computeIfAbsent(url, Picture::new);
            Work shown = new Work(still, work);

            // Held while a copy is drawn: the station's answer about it is drawn after it
            synchronized (picture)
            {
                if (decoded.getAsBoolean() || picture.copy() != null)
                {
                    picture.draw(shown);
                    return;
                }
            }

            load(turn, true, still, () -> picture.draw(shown));
        });
    }

    /** The picture at `url`, from this PC or the station; null when no reader knows its format.  Never on the event thread. */
    public static BufferedImage read(String url) throws IOException
    {
        return url.startsWith("http") ? PICTURES.computeIfAbsent(url, Picture::new).read() : CS2File.readPicture(url);
    }

    private static BufferedImage pictureIn(byte[] bytes) throws IOException
    {
        return ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes)));
    }

    private static Thread thread(Runnable work)
    {
        Thread thread = new Thread(work, "pictures");

        thread.setDaemon(true);
        thread.setUncaughtExceptionHandler(MarklinControlStation.THREAD_ERRORS);

        return thread;
    }

    private static final class Work
    {
        final BooleanSupplier still;
        final Runnable work;

        Work(BooleanSupplier still, Runnable work)
        {
            this.still = still;
            this.work = work;
        }
    }

    /** What waits, by turn, and the threads that take it. */
    private static final class Line
    {
        final Map<Turn, Queue<Work>> waiting = new EnumMap<>(Turn.class);

        final ExecutorService threads;

        Line(int most)
        {
            for (Turn turn : Turn.values()) this.waiting.put(turn, new ConcurrentLinkedQueue<>());

            this.threads = Executors.newFixedThreadPool(most, StationPictures::thread);
        }

        /** Chooses the work only once it may run, so one asked for later can still go first. */
        void next()
        {
            if (this == STATION) awaitTheData();

            for (Queue<Work> turn : this.waiting.values())
            {
                for (Work next; (next = turn.poll()) != null;)
                {
                    if (!next.still.getAsBoolean()) continue;

                    next.work.run();
                    return;
                }
            }
        }
    }

    /** One of the station's pictures, by its address, and what this session knows of it. */
    private static final class Picture
    {
        final String url;

        /** Who has drawn it, or tried to, while the station is still to be asked. */
        final List<Work> shown = new CopyOnWriteArrayList<>();

        /** The station is to be asked; it has answered. */
        volatile boolean asked, settled;

        /** The copy is not what the station has, and the folder did not take that. */
        volatile boolean stale;

        /** How often it was asked for again after it failed. */
        int tries;

        Picture(String url)
        {
            this.url = url;
        }

        CS2File.Body copy()
        {
            return this.stale ? null : KeptPictures.read(this.url);
        }

        void draw(Work by)
        {
            this.shown.add(by);
            by.work.run();
            if (!this.asked) this.shown.remove(by);
        }

        BufferedImage read() throws IOException
        {
            CS2File.Body copy = copy();

            if (copy != null)
            {
                if (!this.settled) askAfter(0);
                return pictureIn(copy.bytes);
            }

            try
            {
                BufferedImage fetched = fetch(null);

                this.settled = true;
                return fetched;
            }
            catch (IOException e)
            {
                // Not there is an answer too
                if (!(e instanceof FileNotFoundException)) failed();
                throw e;
            }
        }

        private synchronized void askAfter(long pause)
        {
            if (this.asked) return;

            this.asked = true;
            LATER.schedule(() -> load(Turn.CHECK, true, () -> true, this::ask), pause, TimeUnit.MILLISECONDS);
        }

        private synchronized void failed()
        {
            if (this.asked) return;
            if (this.tries < PAUSES_MS.length) askAfter(PAUSES_MS[this.tries++]);
            else this.shown.clear();
        }

        /** Asks about the copy, or again for a picture that failed while it is still shown, and draws what has changed. */
        private void ask()
        {
            synchronized (this)
            {
                this.shown.removeIf(by -> !by.still.getAsBoolean());

                if (this.tries > 0 && this.shown.isEmpty())
                {
                    this.asked = false;
                    this.tries = 0;
                    return;
                }
            }

            CS2File.Body copy = copy();
            boolean changed = copy != null && this.settled;

            try
            {
                if (!changed) changed = fetch(copy) != null;
            }
            catch (FileNotFoundException e)
            {
                changed = copy != null;
                this.stale = !KeptPictures.of(this.url).delete();
            }
            catch (IOException | RuntimeException e)
            {
                if (copy == null)
                {
                    this.asked = false;
                    failed();
                    return;
                }
            }

            synchronized (this)
            {
                List<Work> again = new ArrayList<>(this.shown);

                this.shown.clear();
                this.asked = false;
                this.settled = true;

                if (!changed) return;

                whenChanged.accept(this.url);

                for (Work by : again) if (by.still.getAsBoolean()) draw(by);
            }
        }

        /** The station's picture, kept here once whole; null when `copy` still is it, or no reader knows its format. */
        private BufferedImage fetch(CS2File.Body copy) throws IOException
        {
            awaitTheData();

            HttpURLConnection station = (HttpURLConnection) CS2File.openWithTimeouts(this.url);

            if (copy != null && !copy.tag.isEmpty()) station.setRequestProperty("If-None-Match", copy.tag);
            else if (copy != null && !copy.date.isEmpty()) station.setRequestProperty("If-Modified-Since", copy.date);

            int answer = station.getResponseCode();

            if (copy != null) MarklinControlStation.logInDebug("Picture on this PC checked, the station answered " + answer + ": " + this.url);

            CS2File.Body body = copy != null && answer == HttpURLConnection.HTTP_NOT_MODIFIED ? copy : CS2File.bodyOf(station);

            if (copy != null && (body.isShort() || Arrays.equals(body.bytes, copy.bytes)))
            {
                KeptPictures.of(this.url).setLastModified(System.currentTimeMillis());
                return null;
            }

            BufferedImage picture = pictureIn(body.bytes);

            if (picture != null && !body.isShort()) this.stale = !KeptPictures.keep(this.url, body);
            return picture;
        }
    }
}
