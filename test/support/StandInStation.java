package support;

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import static org.testng.Assert.assertTrue;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * A loopback HTTP server standing in for a Central Station's web server, counting the requests by path.  Each request
 * is answered with what the given function returns for its path and its count so far (1 for the first): null is a 404
 * with the CS3's own "Not Found" body, an empty array an empty 200.  The requests are also kept in the order they
 * came, query string and all (`log`).
 *
 * @author Adam
 */
public final class StandInStation implements AutoCloseable
{
    /** A real CS3 plus's device file, its serial number and UIDs changed: a serial number, no firmware (FR-242). */
    public static final byte[] CS3_DEVICE = ("[geraet]\nversion\n .major=0\n .minor=1\ngeraet\n .sernum=1234\n"
        + " .gfpuid=637304d2\n .guiuid=637304d3\n .hardvers=HW:03.04\n .articleno=60216\n"
        + " .producer=Sontheim Industrie Elek.\n .produkt=Central Station 3 plus\n").getBytes(StandardCharsets.UTF_8);

    public static final byte[] CS2_DEVICE = "[geraet]\ngeraet\n .produkt=Central Station 2\n"
        .getBytes(StandardCharsets.UTF_8);

    private final HttpServer server;

    private final Map<String, AtomicInteger> requests = new ConcurrentHashMap<>();

    private final List<String> log = Collections.synchronizedList(new ArrayList<>());

    /** A path whose answers promise their whole length and stop part way, at a new length each time, as a dropped line. */
    public volatile String cutOff;

    /** A path whose answer sends its headers and half its body, then waits for `held` to open (FR-265). */
    public volatile String heldAfterHeaders;

    public volatile CountDownLatch held = new CountDownLatch(0);

    /** The start of the paths the connection is dropped on with no answer, as a station gone; null for none. */
    public volatile String dropping;

    /** The answers given instead of the function's, by path. */
    public final Map<String, byte[]> instead = new ConcurrentHashMap<>();

    /** What is said of the picture at a path, its ETag or its date: to one who has it already the answer is a 304. */
    public final Map<String, String> said = new ConcurrentHashMap<>();

    /** Of each request, its path and what the asker says it has, null for nothing. */
    public final List<String> has = Collections.synchronizedList(new ArrayList<>());

    // The start of the paths `hold` holds, or null; the latches open once one is asked for, and at `release`
    private volatile String holding;
    private volatile CountDownLatch heldAsked = new CountDownLatch(1);
    private volatile CountDownLatch released = new CountDownLatch(0);

    public StandInStation(BiFunction<String, Integer, byte[]> answer) throws IOException
    {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        this.server.createContext("/", exchange ->
        {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getRawQuery();
            this.log.add(path + (query == null ? "" : "?" + query));
            int n = requests.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
            String tag = this.said.get(path), known = exchange.getRequestHeaders().getFirst("If-None-Match");
            if (known == null) known = exchange.getRequestHeaders().getFirst("If-Modified-Since");
            this.has.add(path + " " + known);
            if (this.dropping != null && path.startsWith(this.dropping)) throw new IOException("dropped");

            waitIfHeld(path);

            byte[] body = this.instead.containsKey(path) ? this.instead.get(path) : answer.apply(path, n);
            int status = body == null ? 404 : tag != null && tag.equals(known) ? 304 : 200;
            if (tag != null) exchange.getResponseHeaders().add(tag.startsWith("\"") ? "ETag" : "Last-Modified", tag);
            if (status == 304) body = new byte[0];

            if (body != null && body.length > 1 && path.equals(this.heldAfterHeaders))
            {
                exchange.sendResponseHeaders(200, body.length);

                try (OutputStream out = exchange.getResponseBody())
                {
                    out.write(body, 0, body.length / 2);
                    out.flush();
                    this.held.await(60, TimeUnit.SECONDS);
                    out.write(body, body.length / 2, body.length - body.length / 2);
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }

                return;
            }

            if (body != null && body.length > 1 && path.equals(this.cutOff))
            {
                exchange.sendResponseHeaders(200, body.length);

                // Not closed: the exception out of this handler drops the connection with the rest owed
                OutputStream out = exchange.getResponseBody();
                out.write(body, 0, body.length / (1 + n));
                out.flush();

                throw new IOException("the stand-in drops the connection part way");
            }

            if (body == null)
            {
                body = "{\"error\":\"Not Found\"}".getBytes(StandardCharsets.UTF_8);
            }

            // A new connection for every request: the client library retries a request it thinks a kept-alive connection
            // dropped, which would put a request in the log twice
            exchange.getResponseHeaders().add("Connection", "close");
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);

            try (OutputStream out = exchange.getResponseBody())
            {
                out.write(body);
            }
        });

        this.server.start();
    }

    /** host:port, as a station address. */
    public String address()
    {
        return "127.0.0.1:" + this.server.getAddress().getPort();
    }

    /** From now, a request for a path starting with this waits for its answer until {@link #release}, a minute at most. */
    public void hold(String path)
    {
        this.heldAsked = new CountDownLatch(1);
        this.released = new CountDownLatch(1);
        this.holding = path;
    }

    /** Waits until a held path is asked for, a minute at most; whether it was. */
    public boolean awaitHeld() throws InterruptedException
    {
        return this.heldAsked.await(60, TimeUnit.SECONDS);
    }

    /** The held requests are answered, and every one after. */
    public void release()
    {
        this.holding = null;
        this.released.countDown();
    }

    private void waitIfHeld(String path)
    {
        final CountDownLatch until = this.released;

        if (this.holding == null || !path.startsWith(this.holding)) return;

        this.heldAsked.countDown();

        Settle.await(until, 60, TimeUnit.SECONDS);
    }

    /** How many requests a path has had since the last forget. */
    public int requests(String path)
    {
        AtomicInteger n = this.requests.get(path);
        return n == null ? 0 : n.get();
    }

    /** Every path asked for, with its count, in path order. */
    public String asked()
    {
        return new TreeMap<>(this.requests).toString();
    }

    /** Every request since the last forget, in the order it came: the path, and the query string when it has one. */
    public List<String> log()
    {
        synchronized (this.log)
        {
            return new ArrayList<>(this.log);
        }
    }

    /** Forgets, runs the action, and lists what it returned and the requests it made, in order, one to a line. */
    public String recorded(String title, Callable<Object> action) throws Exception
    {
        forget();

        Object result = action.call();
        StringBuilder out = new StringBuilder("## " + title + " -> " + result + "\n");

        for (String request : log())
        {
            out.append("  ").append(request).append("\n");
        }

        return out.toString();
    }

    public void forget()
    {
        this.requests.clear();
        this.log.clear();
    }

    /** Runs a sync of the model with this station, putting the station address back after. */
    public void sync(MarklinControlStation model) throws Exception
    {
        String was = TestStationAddress.get();

        try
        {
            TestStationAddress.set(address());

            assertTrue(model.syncWithCS2() >= 0, "the sync with the stand-in succeeds: " + model.getLastSyncError());
        }
        finally
        {
            TestStationAddress.set(was);
        }
    }

    /**
     * Closes the station, stops the model and shuts it down, so a proxy that went over TCP does not recover into the next
     * test's log, and closes the sandbox, the sandbox even if the others throw.
     */
    public static void tearDown(StandInStation station, MarklinControlStation model, LayoutSandbox sandbox)
    {
        try
        {
            if (station != null)
            {
                station.close();
            }

            if (model != null)
            {
                model.stop();
                model.shutdown();
            }
        }
        finally
        {
            if (sandbox != null)
            {
                sandbox.close();
            }
        }
    }

    @Override
    public void close()
    {
        release();
        this.server.stop(0);
    }

    /** A picture this wide and 50 high, as a station sends one. */
    public static byte[] png(int width)
    {
        try (java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream())
        {
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(width, 50, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", out);
            return out.toByteArray();
        }
        catch (IOException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** A CS2's answers from the repository's fixtures: the railway test/layout, the lists of test/ beside it. */
    public static BiFunction<String, Integer, byte[]> cs2()
    {
        return (path, n) ->
        {
            switch (path)
            {
                case "/config/geraet.vrs": return CS2_DEVICE;
                case "/config/lokomotive.cs2": return file("test/lokomotive.cs2");
                case "/config/fahrstrassen.cs2": return file("test/fahrstrassen.cs2");
                default: return path.startsWith("/config/") ? file("test/layout" + path) : null;
            }
        };
    }

    /**
     * A CS3's answers from the repository's fixtures: "260" is firmware 2.6.1 (test/cs3_v261 and the 2.6 lists), "250"
     * the older lists.  /app/api/info answers with `info`, or is not found when that is null.
     */
    public static BiFunction<String, Integer, byte[]> cs3(String firmware, String info)
    {
        boolean is260 = "260".equals(firmware);

        return (path, n) ->
        {
            switch (path)
            {
                case "/config/geraet.vrs": return CS3_DEVICE;
                case "/app/api/info": return info == null ? null : info.getBytes(StandardCharsets.UTF_8);
                case "/app/api/locos": return is260 ? file("test/CS3_loks_v260.json") : null;
                case "/app/api/loks": return is260 ? null : file("test/CS3_loks.json");
                case "/app/api/mags": return file(is260 ? "test/cs3_v261/app/api/mags.json" : "test/CS3_mags.json");
                case "/app/api/mags/state": return file("test/cs3_v261/app/api/mags/state.json");
                case "/app/api/gbs": return file("test/cs3_v261/app/api/gbs.json");
                case "/app/api/automatics": return withLocomotiveRoutes(is260);
                default: return path.startsWith("/config/") ? file("test/cs3_v261" + path) : null;
            }
        };
    }

    /**
     * A CS3 serving a snapshot folder laid out as `test/layouts/cs3-main-layout` (each /app/api/ answer a file with a
     * .json suffix), the 2.6.1 fixtures for what it lacks.  `change` gets each path and its answer and returns the answer
     * to send (null for a 404), or throws to drop the connection.
     */
    public static StandInStation ofSnapshot(File snapshot, BiFunction<String, byte[], byte[]> change) throws IOException
    {
        String root = snapshot.getAbsolutePath();
        BiFunction<String, Integer, byte[]> rest = cs3("260",
            new String(file(root + "/app/api/info.json"), StandardCharsets.UTF_8));

        return new StandInStation((path, n) ->
        {
            byte[] own = file(root + (path.startsWith("/app/api/") ? path + ".json" : path));

            return change.apply(path, own != null ? own : rest.apply(path, n));
        });
    }

    /**
     * The fixture's routes with two more, test/CS3_automatics_lok.json, that start locomotives (speed and direction items
     * naming them): the fixtures hold no such route.  The list itself from 2.6, under "automatics" before.
     */
    private static byte[] withLocomotiveRoutes(boolean is260)
    {
        String text = new String(file(is260 ? "test/CS3_automatics_v260.json" : "test/CS3_automatics.json"),
            StandardCharsets.UTF_8);
        JSONArray more = new JSONArray(new String(file("test/CS3_automatics_lok.json"), StandardCharsets.UTF_8));
        Object parsed = new JSONTokener(text).nextValue();
        JSONArray list = parsed instanceof JSONArray ? (JSONArray) parsed
            : ((JSONObject) parsed).getJSONArray("automatics");

        for (int i = 0; i < more.length(); i++) list.put(more.get(i));

        return parsed.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** A file's bytes, or null when there is no such file. */
    public static byte[] file(String path)
    {
        try
        {
            return new File(path).isFile() ? Files.readAllBytes(new File(path).toPath()) : null;
        }
        catch (IOException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** Whether the model takes its station for a CS3, set as a sync's detection sets it. */
    public static void setCS3(MarklinControlStation model, boolean cs3) throws ReflectiveOperationException
    {
        Field f = MarklinControlStation.class.getDeclaredField("isCS3");
        f.setAccessible(true);
        f.set(model, cs3);

        // As a fresh start has it: the type is a guess until a sync reads it
        Field learned = MarklinControlStation.class.getDeclaredField("typeLearned");
        learned.setAccessible(true);
        learned.set(model, false);
    }
}
