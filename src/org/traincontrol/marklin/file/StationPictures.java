package org.traincontrol.marklin.file;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.logging.Level;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * The one door for the windows' pictures of locomotives and functions (FR-368), in the order of their turns.  Those a
 * Central Station holds wait while the program's data is read or the connection is made, and three are fetched at a time;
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

    /** Each open window's answer to whether it shows the picture at an address, to be drawn again when `true` is said. */
    public static final Map<Object, BiPredicate<String, Boolean>> WINDOWS = new ConcurrentHashMap<>();

    private static final Line HERE = new Line(4), STATION = new Line(3);

    private static final ScheduledThreadPoolExecutor LATER = new ScheduledThreadPoolExecutor(1, StationPictures::thread);

    /** The pictures this session has the station's answer about, or has asked about. */
    private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();

    private static final Map<String, Integer> FAILURES = new ConcurrentHashMap<>();

    /** The pictures the log has named as not loaded: once a session, as every window asks for the same one (OB-861). */
    private static final Set<String> NAMED = ConcurrentHashMap.newKeySet();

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

    /** Whether the picture at `url` need not wait for the station. */
    public static boolean isHere(String url)
    {
        return url == null || !url.startsWith("http") || KeptPictures.of(url).isFile();
    }

    /** The one way to ask for a picture: runs `work`, which shows the one at `url`, once its turn has come. */
    public static void load(Turn turn, String url, Runnable work)
    {
        HERE.add(turn, () ->
        {
            if (url == null || !url.startsWith("http") || KeptPictures.read(url) != null) work.run();
            else STATION.add(turn, work);
        });
    }

    /** Drops what still waits for this turn. */
    public static void drop(Turn turn)
    {
        HERE.waiting.get(turn).clear();
        STATION.waiting.get(turn).clear();
    }

    /** The picture at `url`, from this PC or the station; null when no reader knows its format.  Never on the event thread. */
    public static BufferedImage read(String url) throws IOException
    {
        return url.startsWith("http") ? read(url, KeptPictures.read(url), false) : CS2File.readPicture(url);
    }

    /** The station's picture: its `copy`, else what the station sends, then kept here.  `asking`, null if `copy` is that. */
    private static BufferedImage read(String url, CS2File.Body copy, boolean asking) throws IOException
    {
        CS2File.Body body = copy;
        try
        {
            if (copy == null || asking)
            {
                awaitTheData();
                HttpURLConnection station = (HttpURLConnection) CS2File.openWithTimeouts(url);
                if (copy != null && !copy.tag.isEmpty()) station.setRequestProperty("If-None-Match", copy.tag);

                int answer = station.getResponseCode();
                if (copy != null) MarklinControlStation.logInDebug("Picture on this PC checked, the station answered " + answer + ": " + url);
                if (answer == HttpURLConnection.HTTP_NOT_FOUND) ASKED.add(url);

                body = CS2File.bodyOf(station);
                if (!body.isShort()) ASKED.add(url);
                if (answer == HttpURLConnection.HTTP_NOT_MODIFIED || copy != null && (body.isShort() || Arrays.equals(body.bytes, copy.bytes)))
                {
                    Files.setLastModifiedTime(KeptPictures.of(url).toPath(), FileTime.fromMillis(System.currentTimeMillis()));
                    return null;
                }
            }
            else if (ASKED.add(url)) STATION.add(Turn.CHECK, () -> check(url));

            int start = startOf(body.bytes);
            BufferedImage picture = ImageIO.read(new MemoryCacheImageInputStream(
                new ByteArrayInputStream(body.bytes, start, body.bytes.length - start)));

            if (body != copy && picture != null && !body.isShort()) KeptPictures.keep(url, body);
            return picture;
        }
        finally
        {
            if (!ASKED.contains(url)) askAgain(url);
        }
    }

    /** Where the picture begins: a CS3 keeps some with the header of the browser's upload still in front (OB-861). */
    private static int startOf(byte[] bytes)
    {
        String head = new String(bytes, 0, Math.min(bytes.length, 1000), StandardCharsets.ISO_8859_1);
        int end = head.startsWith("--") ? head.indexOf("\r\n\r\n") : -1;
        return end < 0 ? 0 : end + 4;
    }

    /** Names a picture that could not be loaded in the log, once. */
    public static void failed(String url, Exception why)
    {
        if (NAMED.add(String.valueOf(url))) MarklinControlStation.logThroughLatest(I18n.f("loc.ui.errorImageLoad", url), Level.INFO);
        MarklinControlStation.logInDebug(String.valueOf(why));
    }

    /** Asks the station about a copy, or again for a picture that failed, and has the windows draw what has changed. */
    private static void check(String url)
    {
        CS2File.Body copy = KeptPictures.read(url);
        try
        {
            if (read(url, copy, true) == null) return;
        }
        catch (IOException | RuntimeException e)
        {
            if (copy == null || !(e instanceof FileNotFoundException)) return;

            KeptPictures.drop(url);
        }

        // Not at once: the old copy may still be on its way to the screen
        LATER.schedule(() -> WINDOWS.values().forEach(window -> window.test(url, true)), 1, TimeUnit.SECONDS);
    }

    /** Asks for a picture that failed after the next pause, if a window shows it then and it has not come meanwhile. */
    private static void askAgain(String url)
    {
        int failures = FAILURES.merge(url, 1, Integer::sum);
        if (failures <= PAUSES_MS.length) LATER.schedule(() ->
        {
            if (!ASKED.contains(url) && WINDOWS.values().stream().anyMatch(window -> window.test(url, false)))
                STATION.add(Turn.CHECK, () -> check(url));
        }, PAUSES_MS[failures - 1], TimeUnit.MILLISECONDS);
    }

    private static Thread thread(Runnable work)
    {
        Thread thread = new Thread(work, "pictures");
        thread.setDaemon(true);
        thread.setUncaughtExceptionHandler(MarklinControlStation.THREAD_ERRORS);
        return thread;
    }

    /** What waits, by turn, and the threads that take it. */
    private static final class Line
    {
        final Map<Turn, Queue<Runnable>> waiting = new EnumMap<>(Turn.class);
        final ExecutorService threads;

        Line(int most)
        {
            for (Turn turn : Turn.values()) this.waiting.put(turn, new ConcurrentLinkedQueue<>());
            this.threads = Executors.newFixedThreadPool(most, StationPictures::thread);
        }

        void add(Turn turn, Runnable work)
        {
            this.waiting.get(turn).add(work);
            this.threads.execute(this::next);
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
