package core;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Logger;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinFeedback;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.util.I18n;
import support.Components;
import support.LayoutSandbox;
import support.LogTap;
import support.Reflect;
import support.StandInStation;
import support.StationRig;
import support.TcpStation;
import support.TestStationAddress;

/**
 * A Central Station that is not there: a local HTTP server serving the same config files a real one would, so the
 * fetching half of a sync can be tested without hardware.
 *
 * Covers the seam between the HTTP GET of a `.cs2` file and the parsers: a file served over the wire produces what the
 * same file produces locally, and a missing, empty or broken station is REPORTED, never a quietly empty database.
 *
 * `syncWithCS2` never deletes a locomotive but it deletes ROUTES, so the sharpest fault injection is the garbled ROUTE
 * file; the locomotive one is a ratchet against a wipe that does not exist yet.  The port is chosen by the operating
 * system, so two of these can run at once.
 */
public class testMockCentralStation
{
    /** What becomes of one file on its way from the station: a real fault is ONE config file broken. */
    private enum Fault
    {
        /** Not found. */
        MISSING,
        /** A file that is not what it says it is. */
        RUBBISH,
        /** A diagram page as the station keeps one that was emptied: its header and nothing on it. */
        EMPTIED,
        /** The connection drops part way, at another length each time, with the whole file promised. */
        CUT_SHORT,
        /** The whole file, with more promised, the same every time, as a station's wrong length. */
        WRONG_LENGTH,
        /** The headers promise the file and none of it is sent, the same every time. */
        HEADERS_ONLY,
        /** Whole, in four pieces with a pause before each of the last three. */
        SLOW,
        /** Whole, in ISO-8859-1. */
        LATIN_1
    }

    private static final String LOCOMOTIVES = "/lokomotive.cs2";
    private static final String ROUTES = "/fahrstrassen.cs2";
    private static final String ACCESSORIES = "/magnetartikel.cs2";
    private static final String PAGE_INDEX = "/gleisbild.cs2";

    /** How many bytes more than it sends a WRONG_LENGTH answer promises. */
    private static final int OWED = 7;

    private static HttpServer server;

    /** One model for the whole class: init binds the Central Station's UDP port, so a second call in the JVM fails. */
    private static MarklinControlStation model;

    private static String address;
    private static String addressWas;

    /** How many times the mock was asked for anything, so a test can prove a fetch happened. */
    private static final AtomicInteger requests = new AtomicInteger();

    /** How many layout pages the mock was asked for. */
    private static final AtomicInteger pageRequests = new AtomicInteger();

    /** The path suffix whose file is spoilt, null for none, how, and how many more fetches of it are. */
    private static volatile String spoiltPath;
    private static volatile Fault fault;
    private static final AtomicInteger spoiltFetchesLeft = new AtomicInteger();

    /** When each fetch of the spoilt file was served, in nanoseconds. */
    private static final List<Long> spoiltFetchTimes = Collections.synchronizedList(new LinkedList<>());

    private static final AtomicInteger cutsServed = new AtomicInteger();

    /** Serves accessory address 1 as a DCC article, so a tile built without the list (as MM2) shows. */
    private static volatile boolean dccAtOne;

    private static final String ADDRESS_ONE = " .id=1\n .name=1\n .typ=linksweiche\n .stellung=1\n .schaltzeit=200\n"
        + " .decoder=mehr_alt\n .dectyp=mm2";

    /** Page requests past this count are not found, as from a station failing part way through its pages. */
    private static volatile int pagesAnswered;

    /** Syncs read the diagrams from a copy of the fixture, as from a user's own folder, unless a test points them here. */
    private static LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = LayoutSandbox.open();
        theStationIsWell();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> serve(exchange));
        server.setExecutor(null);
        server.start();
        address = "127.0.0.1:" + server.getAddress().getPort();

        model = MarklinControlStation.init(null, true, false, false, true);
        model.stop();

        // This database is the user's: one of its locomotives at a served decoder address under another name holds the
        // served one back as a pending rename (FR-249), so those are taken out for the claims about the station's file
        for (MarklinLocomotive served : mockStation().parseLocomotives())
        {
            for (String name : model.getLocList())
            {
                MarklinLocomotive here = model.getLocByName(name);

                if (here != null && here.getIntUID() == served.getIntUID()
                    && !name.equals(served.getName())) model.deleteLoc(name);
            }
        }

        addressWas = TestStationAddress.get();
        TestStationAddress.set(address);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (address != null && model != null) TestStationAddress.set(addressWas);
        if (server != null) server.stop(0);
        if (sandbox != null) sandbox.close();
    }

    /** Every file is served again as it is on disk. */
    @AfterMethod(alwaysRun = true)
    public static void theStationIsWell()
    {
        spoiltPath = null;
        dccAtOne = false;
        pagesAnswered = Integer.MAX_VALUE;
    }

    /** From now on every fetch of the file with this path suffix goes wrong this way. */
    private static void spoil(String path, Fault how)
    {
        spoil(path, how, Integer.MAX_VALUE);
    }

    private static void spoil(String path, Fault how, int fetches)
    {
        fault = how;
        spoiltFetchesLeft.set(fetches);
        spoiltPath = path;
    }

    /** Serves the fixture that matches the path, as a real station would, or as it is spoilt now. */
    private static void serve(HttpExchange exchange) throws IOException
    {
        requests.incrementAndGet();

        final String path = exchange.getRequestURI().getPath();
        final String spoilt = spoiltPath;
        final Fault now = spoilt != null && path.endsWith(spoilt) && spoiltFetchesLeft.getAndDecrement() > 0 ? fault : null;
        final byte[] body = bodyOf(path, now);

        if (now != null) spoiltFetchTimes.add(System.nanoTime());

        if (body == null)
        {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }

        final int promised = now == Fault.WRONG_LENGTH ? body.length + OWED : body.length;
        final int sent = now == Fault.HEADERS_ONLY ? 0
            : now == Fault.CUT_SHORT ? body.length / (2 + cutsServed.getAndIncrement() % 4) : body.length;
        final int piece = now == Fault.SLOW ? body.length / 4 + 1 : body.length;

        exchange.sendResponseHeaders(200, promised);

        final OutputStream out = exchange.getResponseBody();

        for (int from = 0; from < sent; from += piece)
        {
            if (from > 0) pause();
            out.write(body, from, Math.min(piece, sent - from));
            out.flush();
        }

        // Not closed: the exception out of this handler makes the server drop the connection with the rest owed
        if (sent < promised) throw new IOException("the mock station drops the connection half way");

        out.close();
    }

    /** The body a path is answered with, null for not found. */
    private static byte[] bodyOf(String path, Fault now) throws IOException
    {
        if (path.contains("/gleisbilder/") && pageRequests.incrementAndGet() > pagesAnswered) return null;
        if (now == Fault.MISSING) return null;
        if (now == Fault.RUBBISH) return utf8("this file is not what it says it is\nnor is this line\n");
        if (now == Fault.EMPTIED) return utf8("[gleisbildseite]\nversion\n .major=1\n");
        if (path.endsWith("/geraet.vrs")) return StandInStation.CS2_DEVICE;

        final byte[] body = StandInStation.file(fixtureFor(path));

        if (body == null) return null;
        if (now == Fault.LATIN_1) return new String(body, StandardCharsets.UTF_8).getBytes(StandardCharsets.ISO_8859_1);
        if (!dccAtOne || !path.endsWith(ACCESSORIES)) return body;

        final String text = new String(body, StandardCharsets.UTF_8).replace("\r", "");

        if (!text.contains(ADDRESS_ONE)) throw new IOException("the fixture's record for address 1 has changed");

        return utf8(text.replace(ADDRESS_ONE, ADDRESS_ONE.replace("dectyp=mm2", "dectyp=dcc")));
    }

    private static byte[] utf8(String text)
    {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** A slow station's gap between two pieces of a file: long enough that a read returns before the next arrives. */
    private static void pause() throws IOException
    {
        try
        {
            Thread.sleep(150);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("the slow station was stopped");
        }
    }

    /** Which file on disk stands in for a given Central Station path. */
    private static String fixtureFor(String path)
    {
        final String name = path.substring(path.lastIndexOf('/'));

        return (Arrays.asList(LOCOMOTIVES, ROUTES, ACCESSORIES).contains(name) ? "test"
            : path.contains("/gleisbilder/") ? "test/test_layout/config/gleisbilder" : "test/test_layout/config") + name;
    }

    private static CS2File mockStation()
    {
        return new CS2File(address, null);
    }

    /** A fixture read from disk, in the UTF-8 a fetch reads; the platform's own disagreed over an umlaut. */
    private static List<Map<String, String>> fromDisk(String file) throws Exception
    {
        try (BufferedReader in = Files.newBufferedReader(Paths.get(file)))
        {
            return CS2File.parseFile(in);
        }
    }

    /** The locomotives of the fixture read from disk: what the station's copy must read as. */
    private static List<String> theLocomotiveFile() throws Exception
    {
        return describe(mockStation().parseLocomotives(fromDisk("test/lokomotive.cs2")));
    }

    // ---------------------------------------------------------------- parity with a local read

    /**
     * A locomotive database fetched over the wire is the one the file describes: parity rather than a fixed
     * expectation.  Both sides share the parser, so a transport that loses or reorders a record shows; a body cut
     * short or in the wrong encoding is the damaged-file claims below.  Name, address and decoder type are compared,
     * since the address decides which engine a command reaches.
     */
    @Test
    public void testLocomotivesFetchedOverHttpMatchTheFile() throws Exception
    {
        int before = requests.get();

        List<MarklinLocomotive> overHttp = mockStation().parseLocomotives();

        assertTrue(requests.get() > before, "nothing was actually fetched");

        assertEquals(describe(overHttp), theLocomotiveFile(),
            "the same file served over HTTP produced different locomotives - name, address or decoder type");

        assertFalse(overHttp.isEmpty(), "the fixture should contain locomotives, or this proves nothing");

        // And the addresses are not all the same value, or comparing them would prove nothing either
        Set<Integer> addresses = new LinkedHashSet<>();

        for (MarklinLocomotive l : overHttp) addresses.add(l.getAddress());

        assertTrue(addresses.size() > 1, "every fetched locomotive came back on the same address (" + addresses
            + "), so the comparison above would agree with a fetch that read none of them");
    }

    /** The routes fetched over the wire are the ones the file holds, by name. */
    @Test
    public void testRoutesFetchedOverHttpMatchTheFile() throws Exception
    {
        List<String> overHttp = namesOf(mockStation().parseRoutes());

        assertFalse(overHttp.isEmpty(), "the fixture should contain routes, or this proves nothing");
        assertEquals(overHttp.size(), new LinkedHashSet<>(overHttp).size(),
            "a fetched route list should not contain duplicates");

        assertEquals(overHttp, namesOf(mockStation().parseRoutes(fromDisk("test/fahrstrassen.cs2"),
            mockStation().getMagList(false))),
                "the routes fetched over HTTP are not the routes the file holds - a fetch that"
            + " drops or renames routes is a Central Station sync that quietly changes what the railway does");
    }

    private static List<String> namesOf(List<MarklinRoute> routes)
    {
        List<String> names = new LinkedList<>();

        for (MarklinRoute r : routes) names.add(r.getName());

        return names;
    }

    /** And the accessories. */
    @Test
    public void testAccessoriesFetchedOverHttpParse() throws Exception
    {
        List<MarklinAccessory> accessories =
            mockStation().parseMags(CS2File.parseFile(CS2File.fetchURL(mockStation().getMagURL(false))));

        assertFalse(accessories.isEmpty(), "the fixture should contain accessories");
    }

    // ---------------------------------------------------------------- and when the station is not well

    /**
     * A station that answers 404 fails loudly rather than producing an empty database: a failed fetch and a station
     * with no locomotives must never look the same.
     */
    @Test
    public void testAMissingFileThrowsRatherThanReturningNothing() throws Exception
    {
        spoil(LOCOMOTIVES, Fault.MISSING);

        try
        {
            List<MarklinLocomotive> locomotives = mockStation().parseLocomotives();

            fail("a 404 produced a list of " + locomotives.size() + " instead of an error, so a sync "
                + "against a station that has lost its config file would empty the database");
        }
        catch (Exception expected)
        {
            // what we want: the caller cannot mistake this for an answer
        }
    }

    /** A station that answers with rubbish does not produce a half-built database. */
    @Test
    public void testAMalformedFileDoesNotProduceHalfADatabase() throws Exception
    {
        spoil(LOCOMOTIVES, Fault.RUBBISH);

        try
        {
            List<MarklinLocomotive> locomotives = mockStation().parseLocomotives();

            assertTrue(locomotives.isEmpty(),
                "rubbish parsed into " + locomotives.size() + " locomotives, which would be merged "
                + "into the user's database as though the station had said so");
        }
        catch (Exception acceptable)
        {
            // Throwing is also a correct answer - what must not happen is a plausible-looking result
        }
    }

    /**
     * A sync that cannot read a route of a CS2 leaves the route held here locked, as one from a CS3 (OB-827); a route the
     * station deleted, or left with no command, is let go of, but none is while some record has no ID to tell it by.
     *
     * MUTATION: drop either `routeWouldNotRead` from CS2File.parseRoutes.
     */
    @Test
    public void testARouteOfACS2ThatWillNotReadKeepsItsLock() throws Exception
    {
        final String good = new String(StandInStation.file("test/fahrstrassen.cs2"), StandardCharsets.UTF_8).replace("\r", "");
        final String start = "fahrstrasse\n .id=1\n .name=sk reset\n .item\n ..typ=mag\n ..magnetartikel=3\n";
        final String second = good.substring(good.indexOf("fahrstrasse\n .id=2\n"), good.indexOf("fahrstrasse\n .id=3\n"));

        assertTrue(good.contains(start), "precondition: route 1 of the file");

        // What replaces the start of route 1, and whether route 1 and the deleted route 2 are locked after it
        Object[][] cases =
        {
            {start.replace("artikel=3", "artikel=x"), true, false},
            {start.replace(" .name=sk reset\n", ""), true, false},
            {start.replace(" .id=1\n", ""), true, true},
            {start.replace(" .id=1\n", " .id=x\n"), true, true},
            {"fahrstrasse\n .id=1\n .name=sk reset\nfahrstrasse\n .id=999\n .name=rest\n .item\n ..magnetartikel=3\n",
                false, false}
        };

        try (StationRig rig = new StationRig(Files.createTempDirectory("tc-ob827").toFile(), StandInStation.cs2()))
        {
            for (Object[] c : cases)
            {
                rig.station.instead.clear();
                assertTrue(rig.model.syncWithCS2() >= 0, "the good sync failed: " + rig.model.getLastSyncError());
                assertTrue(rig.model.getRoute(1).isLocked() && rig.model.getRoute(2).isLocked(),
                    "precondition: a good sync locks the station's routes");

                rig.station.instead.put("/config/fahrstrassen.cs2", good.replace(second, "").replace(start, (String) c[0])
                    .getBytes(StandardCharsets.UTF_8));
                assertTrue(rig.model.syncWithCS2() >= 0, "the sync failed: " + rig.model.getLastSyncError());

                assertEquals(rig.model.getRoute(1).isLocked(), c[1], "route 1 locked, for " + c[0]);
                assertEquals(rig.model.getRoute(2).isLocked(), c[2], "the deleted route locked, for " + c[0]);
            }
        }
    }

    /**
     * Nothing is listening on the port: the connection is refused, and that is reported, never an empty database.  A
     * closed loopback port answers RST at once, so the connect timeout is tested below with an address that goes quiet.
     */
    @Test
    public void testARefusedConnectionIsReportedRatherThanAnswered() throws Exception
    {
        CS2File nothingThere = new CS2File(nobodysAddress(), null);

        try
        {
            List<MarklinLocomotive> locomotives = nothingThere.parseLocomotives();

            fail("a station that is not there answered with " + locomotives.size() + " locomotives.  "
                + "A sync would then replace the user's database with that");
        }
        catch (Exception expected)
        {
            // what we want: the caller cannot mistake this for an answer
        }
    }

    private static String nobodysAddress() throws IOException
    {
        return "127.0.0.1:" + TcpStation.closedPort("127.0.0.1");
    }

    /**
     * A switched-off station is given up on, not waited for (the OS would retry SYNs for 21 seconds).  192.0.2.1
     * (RFC 5737) black-holes; a machine whose routing table rejects it fails fast for the wrong reason, so that SKIPS.
     *
     * MUTATION: delete `connection.setConnectTimeout(CONNECT_TIMEOUT_MS)` from `CS2File.fetchURL`.
     */
    @Test
    public void testAStationThatNeverAnswersIsGivenUpOn() throws Exception
    {
        CS2File blackHole = new CS2File("192.0.2.1", null);

        long started = System.currentTimeMillis();

        try
        {
            blackHole.parseLocomotives();

            fail("an address that routes nowhere answered with a database");
        }
        catch (Exception expected)
        {
            long took = System.currentTimeMillis() - started;

            if (took < CS2File.CONNECT_TIMEOUT_MS)
            {
                throw new SkipException("this machine rejected 192.0.2.1 in " + took
                    + "ms rather than letting the connection go quiet, so the connect timeout cannot "
                    + "be observed here.  The refused-connection test beside this one still holds");
            }

            // Four times the configured timeout, so a fetch with more than one attempt still fits and the operating
            // system's own 21-second retry does not
            assertTrue(took < CS2File.CONNECT_TIMEOUT_MS * 4,
                "a station that never answers took " + took + "ms to give up, where the configured "
                + "connect timeout is " + CS2File.CONNECT_TIMEOUT_MS + "ms.  Without that timeout the "
                + "wait is the operating system's, and the whole interface is held for the length of "
                + "it every time a switched-off station is synced");
        }
    }

    // ---------------------------------------------------------------- the whole sync, end to end

    /** A sync with the mock station, which succeeds. */
    private static void sync()
    {
        assertTrue(model.syncWithCS2() >= 0, "precondition: the sync with the mock station failed: "
            + model.getLastSyncError());
    }

    /** Two trains standing on a railway of two stations, `name` A and `name` B, with the sensors from `sensor` on. */
    private static Layout standing(String name, int sensor, MarklinLocomotive onA,
        MarklinLocomotive onB) throws Exception
    {
        Layout layout = model.getAutoLayout();
        MarklinFeedback first = model.newFeedback(sensor, null);
        MarklinFeedback second = model.newFeedback(sensor + 1, null);

        model.setFeedbackState(first.getName(), false);
        model.setFeedbackState(second.getName(), false);
        layout.createPoint(name + " A", true, first.getName());
        layout.createPoint(name + " B", true, second.getName());
        layout.createEdge(name + " A", name + " B");
        layout.getPoint(name + " A").setLocomotive(onA);
        layout.getPoint(name + " B").setLocomotive(onB);

        return layout;
    }

    private static void delete(List<String> locomotives)
    {
        for (String name : locomotives)
        {
            try { model.deleteLoc(name); } catch (Exception ignored) { }
        }
    }

    /**
     * A sync that gives a member of a standing multi-unit the address of another standing train takes that train off
     * the graph, as the Locomotive Settings window's Save does (OB-303).  Served BR 85 006 Gl. is at address 5; the
     * database has it at 70 in a consist on one station, and another train at 5 stands on the other.
     *
     * MUTATION: sweep nothing after the sync's locomotive pass, and this fails.
     */
    @Test
    public void testASyncThatGivesAMemberAStandingTrainsAddressTakesThatTrainOff() throws Exception
    {
        final Runnable putBack = theServedLocomotiveAt70();

        MarklinLocomotive head = model.newMM2Locomotive("SYNC head", 71);
        MarklinLocomotive other = model.newMM2Locomotive("SYNC other", 5);

        try
        {
            assertEquals(head.setLinkedLocomotives(consistOf(SERVED)), 1,
                "precondition: the member could not be linked to the head");

            Layout layout = standing("SYNC", 8401, head, other);

            sync();

            assertEquals(model.getLocByName(SERVED).getAddress(), 5, "precondition: the sync did not give " + SERVED
                + " the address the station serves");
            assertNotNull(layout.getLocomotiveLocation(head), "the sync took the multi-unit off its own station");
            assertNull(layout.getLocomotiveLocation(other), "the sync gave a member of the multi-unit standing on SYNC A"
                + " the address of the train standing on SYNC B, and both still stand - autonomy would run that train as"
                + " its own while every command to the multi-unit moves it (RLA2-B2)");
        }
        finally
        {
            model.clearAutoLayout();
            delete(Arrays.asList("SYNC other", "SYNC head"));
            putBack.run();
        }
    }

    private static Map<String, Double> consistOf(String member)
    {
        Map<String, Double> consist = new HashMap<>();
        consist.put(member, 1.0);

        return consist;
    }

    /**
     * A sync does not re-address a locomotive that has a speed, as Locomotive Settings will not: the train would run on
     * at the old address while Stop here commands the new one.  Once it stands, the next sync takes the address.
     * Served BR 85 006 Gl. is at address 5; the database has it at 70.
     *
     * MUTATION: drop the `hasSpeedAmong` clause from `MarklinControlStation.whyLeftAsItIs`.
     */
    @Test
    public void testASyncDoesNotReAddressALocomotiveWithASpeed() throws Exception
    {
        final Runnable putBack = theServedLocomotiveAt70();

        try
        {
            model.getLocByName(SERVED).setSpeed(40);
            sync();

            assertEquals(model.getLocByName(SERVED).getAddress(), 70, "a sync moved a locomotive with a speed to the"
                + " address the station serves: the train runs on at the old address, and Stop commands the new one");

            model.getLocByName(SERVED).setSpeed(0);
            sync();

            assertEquals(model.getLocByName(SERVED).getAddress(), 5, "the sync after the train stopped did not take the"
                + " address the station serves");
        }
        finally
        {
            try { model.getLocByName(SERVED).setSpeed(0); } catch (Exception ignored) { }

            putBack.run();
        }
    }

    /** A locomotive `test/lokomotive.cs2` serves at address 5. */
    private static final String SERVED = "BR 85 006 Gl.";

    /**
     * Puts {@link #SERVED} at address 70, made if missing, told to take the station's address as a pressed Sync's answer
     * does (FR-246), and gives back what puts it as it was.
     */
    private static Runnable theServedLocomotiveAt70() throws Exception
    {
        MarklinLocomotive loc = model.getLocByName(SERVED);
        final boolean made = loc == null;
        final int addressBefore = made ? -1 : loc.getAddress();
        final MarklinLocomotive.decoderType typeBefore = made ? null : loc.getDecoderType();

        if (made) model.newMM2Locomotive(SERVED, 70);
        else model.changeLocAddress(SERVED, 70, MarklinLocomotive.decoderType.MM2);

        model.getLocByName(SERVED).setTakenStationAddress(5);

        return () ->
        {
            try
            {
                model.getLocByName(SERVED).setTakenStationAddress(null);

                if (made) model.deleteLoc(SERVED);
                else model.changeLocAddress(SERVED, addressBefore, typeBefore);
            }
            catch (Exception ignored) { }
        };
    }

    /** The Central Station multi-unit `test/lokomotive.cs2` serves, with two members (OB-303). */
    private static final String SERVED_MULTI_UNIT = "OBB 1043";

    /**
     * The served multi-unit standing on the graph, and beside it a member its database copy does not have (OB-303).
     * Closed, the railway and the members made for it are gone.
     */
    private static final class StandingMultiUnit implements AutoCloseable
    {
        final Layout layout;
        final MarklinLocomotive multiUnit;
        final MarklinLocomotive member;

        private final List<String> made = new LinkedList<>();

        StandingMultiUnit() throws Exception
        {
            MarklinLocomotive served = null;

            for (MarklinLocomotive each : mockStation().parseLocomotives())
            {
                if (SERVED_MULTI_UNIT.equals(each.getName())) served = each;
            }

            assertNotNull(served, "precondition: the mock station no longer serves " + SERVED_MULTI_UNIT);
            sync();

            this.multiUnit = model.getLocByName(SERVED_MULTI_UNIT);

            assertTrue(multiUnit != null && multiUnit.getDecoderType() == MarklinLocomotive.decoderType.MULTI_UNIT
                && Objects.equals(multiUnit.getUID(), served.getUID()), "precondition: this database does not"
                + " hold " + SERVED_MULTI_UNIT + " as the multi-unit the station serves, so the sync does not set its"
                + " members: " + multiUnit);

            Map<String, Double> members = multiUnit.getModelMultiUnitLocomotiveNames();

            assertTrue(members != null && members.size() == 2, "precondition: the served " + SERVED_MULTI_UNIT
                + " does not have two members: " + members);

            List<String> names = new ArrayList<>(new TreeSet<>(members.keySet()));
            int free = 72;

            for (String name : names)
            {
                if (model.getLocByName(name) != null) continue;

                assertNotNull(model.newMM2Locomotive(name, free++), "precondition: could not make the member " + name);
                this.made.add(name);
            }

            // THE DATABASE'S COPY GIVEN THE FIRST MEMBER ONLY
            multiUnit.setModelMultiUnitLocomotives(consistOf(names.get(0)));

            this.member = model.getLocByName(names.get(1));
            this.layout = standing("OB303", 8403, this.multiUnit, this.member);

            assertTrue(multiUnit.isSimultaneousMultiUnitCompatible(member) && member.isSimultaneousMultiUnitCompatible(multiUnit),
                "precondition: with one member in its copy, " + SERVED_MULTI_UNIT + " already conflicts with "
                + member.getName()
                + ", so a sweep would take it off whatever the sync changed");
        }

        @Override
        public void close()
        {
            model.clearAutoLayout();
            delete(this.made);
        }
    }

    /**
     * A sync that gives a standing Central Station multi-unit a member standing on the graph takes that member off, and
     * redraws the railway (OB-303): the window's own doors refresh the layout after the same sweep.
     *
     * MUTATION: sweep nothing after the sync's member pass, or redraw nothing after it, and this fails.
     */
    @Test
    public void testASyncThatAddsAStandingMemberTakesItOffAndRedraws() throws Exception
    {
        try (StandingMultiUnit standing = new StandingMultiUnit())
        {
            final AtomicInteger redrawn = new AtomicInteger();

            standing.layout.setCallback("OB-303 probe", (edges, loc, flag) ->
            {
                redrawn.incrementAndGet();
                return null;
            });

            sync();

            assertNotNull(standing.layout.getLocomotiveLocation(standing.multiUnit), "the sync took the multi-unit off"
                + " its own station");
            assertNull(standing.layout.getLocomotiveLocation(standing.member), "the sync gave the standing "
                + SERVED_MULTI_UNIT + " the member standing beside it, and both still stand - autonomy would run that"
                + " member as a train of its own while every command to the multi-unit moves it (RLA2-B2, OB-303)");
            assertTrue(redrawn.get() > 0, "the sync took " + standing.member.getName() + " off the graph and redrew"
                + " nothing, so the autonomy panels go on drawing it standing (OB-303)");
        }
    }

    /**
     * A member a Central Station multi-unit is given while autonomy runs is taken off by the first sync after the run,
     * not left standing until the next load (OB-303).  Here the run is the railway's own flag, set by reflection.
     *
     * MUTATION: forget what a sync held back while autonomy ran, and this fails.
     */
    @Test
    public void testAMemberAddedDuringARunIsTakenOffByTheNextSync() throws Exception
    {
        try (StandingMultiUnit standing = new StandingMultiUnit())
        {
            Reflect.set(Layout.class, standing.layout, "running", true);

            try
            {
                assertTrue(model.isAutonomyRunning(), "precondition: autonomy does not read as running");
                sync();

                assertEquals(standing.multiUnit.getModelMultiUnitLocomotiveNames().size(), 2, "precondition: the sync"
                    + " while autonomy ran did not take the new member in");
                assertNotNull(standing.layout.getLocomotiveLocation(standing.member),
                    "a sync while autonomy runs took a"
                    + " train off the graph, which the window's own doors do not do mid-run (RLA2-B2)");
            }
            finally
            {
                Reflect.set(Layout.class, standing.layout, "running", false);
            }

            assertFalse(model.isAutonomyRunning(), "precondition: autonomy still reads as running");
            sync();

            assertNull(standing.layout.getLocomotiveLocation(standing.member), "the member " + SERVED_MULTI_UNIT
                + " was given while autonomy ran still stands after the first sync with the run stopped - nothing"
                + " remembered that its sweep was held back, so it stands until the next load or Place (OB-303)");
        }
    }

    /**
     * A full sync against the mock station: the locomotives it lists, taken out of the database first, are all back
     * afterwards, as the file describes them.  Nothing is saved: the databases are mutated in memory.
     *
     * MUTATION: make `syncWithCS2` skip `newLocomotive(...)` for a locomotive the database lacks, and this fails.
     */
    @Test
    public void testAFullSyncAgainstTheMockStationSucceeds() throws Exception
    {
        List<String> served = describe(mockStation().parseLocomotives());

        int taken = takeTheServedLocomotivesOut();

        assertNotEquals(heldAmongTheServed(), served, "precondition: the database starts out as the station's list");

        int requestsBefore = requests.get();
        int result = model.syncWithCS2();

        assertTrue(result >= 0,
            "a sync against a station that is answering should not report failure, got " + result);
        assertTrue(requests.get() > requestsBefore, "the sync never asked the station for anything");

        assertEquals(heldAmongTheServed(), served, "after the sync the database does not hold the station's"
            + " locomotives as its file describes them, though " + taken + " were missing before it");
    }

    /** Runs the claim on the station's own layout, no page of it read yet, and goes back to the folder's, the station well. */
    private static void onTheStationsLayout(Components.Action claim) throws Exception
    {
        final String folder = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        try
        {
            StationRig.layoutFolder("");
            model.clearLayouts();
            claim.run();
        }
        finally
        {
            theStationIsWell();
            StationRig.layoutFolder(folder);
            model.refreshLayouts();
        }
    }

    /**
     * A sync with no layout folder of ours fetches the diagram pages over HTTP, every page the station's index names.
     *
     * MUTATION: make `CS2File.getLayoutURL` answer a path the mock does not serve, and this fails.
     */
    @Test
    public void testASyncFetchesTheLayoutPagesOverHttp() throws Exception
    {
        List<String> named = new LinkedList<>();

        for (Map<String, String> block : fromDisk("test/test_layout/config/gleisbild.cs2"))
        {
            if ("seite".equals(block.get("_type"))) named.add(block.get("name"));
        }

        assertFalse(named.isEmpty(), "precondition: the fixture's index names no pages");

        onTheStationsLayout(() ->
        {
            int before = pageRequests.get();

            sync();

            assertEquals(pageRequests.get() - before, named.size(),
                "the sync did not ask the station for each page its index names");
            assertEquals(new TreeSet<>(model.getLayoutList()), new TreeSet<>(named),
                "the pages fetched over HTTP are not the pages the station's index names");
        });
    }

    /**
     * On the station's own layout a sync reads the station's pages again, as it does a folder's (OB-595): the tile at
     * address 1 takes the protocol the station gives it now, rather than driving the one it gave at the last read.
     *
     * MUTATION: in `MarklinControlStation.syncLayoutsFromConfiguredSource`, read the station's pages only while none is
     * in use, and the tile stays MM2.
     */
    @Test
    public void testASyncReadsTheStationsPagesAgainOnItsOwnLayout() throws Exception
    {
        onTheStationsLayout(() ->
        {
            sync();
            assertTrue(protocolsAtAddressOne().contains("MM2"), "precondition: address 1 reads as MM2: "
                + protocolsAtAddressOne());

            dccAtOne = true;
            int before = pageRequests.get();

            assertTrue(model.syncWithCS2() >= 0, "the second sync failed: " + model.getLastSyncError());
            assertTrue(pageRequests.get() > before, "the second sync did not ask the station for its pages");
            assertFalse(protocolsAtAddressOne().contains("MM2"), "after the sync the tile at address 1 still drives the"
                + " protocol the station no longer gives it: " + protocolsAtAddressOne());
        });
    }

    /**
     * A locomotive file that stops half way is not taken for the whole of it: the database is as it was and the sync
     * says it failed.
     *
     * MUTATION: take the byte count out of `CS2File.fetchURL`, and the cut file is read as a smaller one: the sync
     * succeeds on it and this fails.
     */
    @Test
    public void testATruncatedLocomotiveFileIsNotTakenForTheWholeOfIt() throws Exception
    {
        takeTheServedLocomotivesOut();

        List<String> described = everythingHeld();

        spoil(LOCOMOTIVES, Fault.CUT_SHORT);

        try
        {
            assertEquals(model.syncWithCS2(), -1,
                "the sync did not report failing on a locomotive file that arrived cut off half way");
            assertNotNull(model.getLastSyncError(), "the sync names no error for the damaged file");
            assertEquals(everythingHeld(), described, "the sync changed the locomotive database from a damaged file");
        }
        finally
        {
            theStationIsWell();
            assertTrue(model.syncWithCS2() >= 0, "the sync that puts the locomotives back failed");
        }
    }

    /**
     * Every file the sync reads comes through `CS2File.fetchURL`, so one that ends short of its Content-Length is an
     * error for each: locomotives, routes, accessories, the page index and a page.  The CS3 JSON readers use the same
     * method.
     *
     * MUTATION: take the byte count out of `fetchURL`, and this fails for every path.
     */
    @Test(dataProvider = "files")
    public void testAnyFileThatEndsShortIsAnErrorNotASmallerFile(String suffix, String url) throws Exception
    {
        spoil(suffix, Fault.CUT_SHORT);

        try
        {
            try (BufferedReader in = CS2File.fetchURL("http://" + address + url))
            {
                while (in.readLine() != null) { }
            }

            fail(url + " arrived cut off half way and was read to its end as though it were whole");
        }
        catch (IOException expected)
        {
            // what we want: the caller cannot mistake this for a smaller file
        }
    }

    @DataProvider
    public static Object[][] files()
    {
        return new Object[][]
        {
            {LOCOMOTIVES, "/config/lokomotive.cs2"}, {ROUTES, "/config/fahrstrassen.cs2"},
            {ACCESSORIES, "/config/magnetartikel.cs2"}, {PAGE_INDEX, "/config/gleisbild.cs2"},
            {"Main.cs2", "/config/gleisbilder/1%20-%20Main.cs2"}
        };
    }

    /**
     * A station that promises more bytes than it sends, the same short body every time, is a wrong length rather than a
     * cut-off: the sync reads what it sent, and every locomotive comes in as the file has it.
     *
     * MUTATION: drop the retry in `CS2File.fetchURL` (throw at the first short body), and the sync fails.
     */
    @Test
    public void testAStationThatAlwaysSendsTheSameShortBodyStillSyncs() throws Exception
    {
        List<String> served = describe(mockStation().parseLocomotives());

        takeTheServedLocomotivesOut();
        spoil(LOCOMOTIVES, Fault.WRONG_LENGTH);

        assertTrue(model.syncWithCS2() >= 0, "a station whose file is always the same bytes short of its length could"
            + " not be synced with: " + model.getLastSyncError());
        assertEquals(heldAmongTheServed(), served, "the locomotives are not the file's");
    }

    /** While open, what the model logs goes into the list. */
    private static AutoCloseable listening(List<String> into)
    {
        final Handler tap = LogTap.messagesInto(into);
        final Logger station = Logger.getLogger(MarklinControlStation.class.getName());

        station.addHandler(tap);

        return () -> station.removeHandler(tap);
    }

    /**
     * The same short bytes read as sent are said in the application's log, in the user's language, not only to the
     * developer's logger.
     *
     * MUTATION: write the line in `CS2File.fetchURL` to `java.util.logging` for `CS2File` again, and the log lacks it.
     */
    @Test
    public void testAShortBodyReadAsSentIsInTheLog() throws Exception
    {
        List<String> logged = Collections.synchronizedList(new LinkedList<>());
        String url = "http://" + address + "/config/lokomotive.cs2";
        int size = StandInStation.file("test/lokomotive.cs2").length;

        try (AutoCloseable tap = listening(logged))
        {
            // The model drops a line equal to the one before it, which another claim's fetch of this file may have written
            model.log("next claim " + System.nanoTime());

            spoil(LOCOMOTIVES, Fault.WRONG_LENGTH);
            CS2File.fetchURL(url).close();

            assertTrue(logged.contains(I18n.f("network.stationFileReadAsSent", url, String.valueOf(size),
                String.valueOf(size + OWED))), "the log does not say the file was read as sent: " + logged);
        }
    }

    /**
     * A body that ends short is asked for again after a pause, not at once: three fetches milliseconds apart would all
     * meet a station that is briefly unable to send the file.
     *
     * MUTATION: drop the pause in `CS2File.fetchURL`, and the fetches come together.
     */
    @Test
    public void testAShortBodyIsAskedForAgainAfterAPause() throws Exception
    {
        spoil(LOCOMOTIVES, Fault.WRONG_LENGTH);
        spoiltFetchTimes.clear();

        CS2File.fetchURL("http://" + address + "/config/lokomotive.cs2").close();

        List<Long> at = new ArrayList<>(spoiltFetchTimes);
        assertEquals(at.size(), 3, "the short body is fetched three times in all");

        for (int i = 1; i < at.size(); i++)
        {
            assertTrue(at.get(i) - at.get(i - 1) >= 200_000_000L, "fetch " + (i + 1) + " came "
                + (at.get(i) - at.get(i - 1)) / 1_000_000 + " ms after the one before");
        }
    }

    /**
     * Headers with no body, every time, are never the station's whole file, though they are the same each time: the
     * accessory list fails the sync, rather than being read as empty and every tile at a DCC article's address built
     * as MM2.  The diagram is read from the station.
     *
     * MUTATION: take the empty-body failure out of `CS2File.fetchURL`, and the sync succeeds with the tile MM2.
     */
    @Test
    public void testHeadersAndNoBodyEveryTimeFailTheSync() throws Exception
    {
        assertAnAccessoryListThatFailsToArriveBuildsNothing(Fault.HEADERS_ONLY);
    }

    /**
     * A file the station sends slowly, in pieces with pauses between them, is read whole: every locomotive comes in as
     * the file has it, not what had arrived when the first read returned.  A file that stops arriving for longer than
     * `CS2File.READ_TIMEOUT_MS` (15 s, no shorter for a test) is not claimed here.
     *
     * MUTATION: in `CS2File.readBody`, take a short read for the end of the file, and the first piece is taken for it.
     */
    @Test
    public void testAFileSentSlowlyInPiecesIsReadWhole() throws Exception
    {
        spoil(LOCOMOTIVES, Fault.SLOW);

        assertEquals(describe(mockStation().parseLocomotives()), theLocomotiveFile(),
            "a file sent slowly in pieces is read as the file");
    }

    /**
     * On the station's own layout, an answer that is not a layout is a read that failed, as one cut short is: the pages
     * in use are kept and the sync says it was partial (D478).  A page the station emptied keeps its header and comes
     * through empty.
     *
     * MUTATION: in `CS2File.parseLayout`, skip `requireTheHeader`, and the page of rubbish replaces the page in use.
     */
    @Test
    public void testAnAnswerThatIsNotALayoutKeepsThePagesInUse() throws Exception
    {
        final String page = "/gleisbilder/2 - Bottom.cs2";

        onTheStationsLayout(() ->
        {
            sync();
            assertFalse(model.getLayout("2 - Bottom").getAll().isEmpty(), "precondition: the page has squares");

            for (Fault how : new Fault[] {Fault.RUBBISH, Fault.CUT_SHORT})
            {
                for (String path : new String[] {PAGE_INDEX, page})
                {
                    List<String> pages = new ArrayList<>(model.getLayoutList());
                    LayoutDiagram inUse = model.getLayout("2 - Bottom");

                    spoil(path, how);
                    model.syncWithCS2();

                    String answer = path + " " + how;
                    assertTrue(model.wasLastSyncPartial(), "the sync did not say it was partial after " + answer);
                    assertEquals(model.getLayoutList(), pages, "the pages in use were not kept after " + answer);
                    assertSame(model.getLayout("2 - Bottom"), inUse, "the page in use was replaced after " + answer);
                }
            }

            spoil(page, Fault.EMPTIED);
            model.syncWithCS2();

            assertFalse(model.wasLastSyncPartial(), "a page the station emptied was taken for a read that failed");
            assertTrue(model.getLayout("2 - Bottom").getAll().isEmpty(), "the page the station emptied kept its squares");
            assertFalse(model.getLayout("1 - Main").getAll().isEmpty(), "the other pages did not come through");
        });
    }

    /**
     * On the station's own layout one page that fails keeps every page in use, so the read stops there: a station
     * failing from its second page on is not asked for the rest, each of which can cost the full read timeout.  The log
     * says the pages in use were kept, not that the page is shown blank.
     *
     * MUTATION: in `CS2File.parseLayout`, drop the `break` after a page that failed, and every page is asked; or log
     * `layout.warningPageCouldNotBeRead` there too, and the log says the page is shown blank.
     */
    @Test
    public void testAReadOverPagesInUseStopsAtThePageThatFails() throws Exception
    {
        final List<String> logged = Collections.synchronizedList(new LinkedList<>());

        onTheStationsLayout(() ->
        {
            sync();

            List<String> pages = new ArrayList<>(model.getLayoutList());
            assertTrue(pages.size() > 3, "precondition: the station has a few pages: " + pages);

            int before = pageRequests.get();
            pagesAnswered = before + 1;

            try (AutoCloseable tap = listening(logged))
            {
                model.syncWithCS2();
            }

            assertTrue(pageRequests.get() - before <= 2, "the sync asked for " + (pageRequests.get() - before - 2)
                + " more pages after the first that failed");
            assertTrue(model.wasLastSyncPartial(), "the sync did not say it was partial");
            assertEquals(model.getLayoutList(), pages, "the pages in use were not kept");
            assertTrue(anyEndsAs(logged, "layout.warningPageNotReadPagesKept"), "the log does not say the pages in use"
                + " were kept: " + logged);
            assertFalse(anyEndsAs(logged, "layout.warningPageCouldNotBeRead"), "the log says a page is shown blank: "
                + logged);
        });
    }

    /** Whether a line ends as the message of `key` does after its last argument. */
    private static boolean anyEndsAs(List<String> logged, String key)
    {
        final String end = I18n.t(key).replaceAll(".*\\{1\\}", "");

        return logged.stream().anyMatch(line -> line.endsWith(end));
    }

    /**
     * A file cut off once and whole when asked again is read whole.
     *
     * MUTATION: drop the retry in `CS2File.fetchURL`, and the fetch fails.
     */
    @Test
    public void testAFileCutOffOnceIsReadWholeOnTheRetry() throws Exception
    {
        spoil(LOCOMOTIVES, Fault.CUT_SHORT, 1);

        assertEquals(describe(mockStation().parseLocomotives()), theLocomotiveFile(),
            "a file whole on the second fetch is read as the file");
    }

    /**
     * An accessory list that fails to arrive fails the sync before the diagram is built: no tile at a DCC article's
     * address is made MM2, and the next sync builds the diagram right.  The diagram is read from the station.
     *
     * MUTATION: catch every exception around `getMagList` in `MarklinControlStation.syncLayouts`, as an empty list, and
     * the tiles are built as MM2 and stay so.
     */
    @Test
    public void testAnAccessoryListThatFailsToArriveFailsTheSyncAndBuildsNothingFromIt() throws Exception
    {
        assertAnAccessoryListThatFailsToArriveBuildsNothing(Fault.CUT_SHORT);
    }

    /**
     * A first sync from the station with its accessory list spoilt every time: it fails and builds no tile at DCC
     * address 1 as MM2, and the next sync builds it right.
     */
    private static void assertAnAccessoryListThatFailsToArriveBuildsNothing(Fault how) throws Exception
    {
        onTheStationsLayout(() ->
        {
            dccAtOne = true;
            sync();

            String control = protocolsAtAddressOne();
            assertTrue(!control.isEmpty() && !control.contains("MM2"), "precondition: address 1 reads as DCC: " + control);

            // As at a first start, with no page in use
            model.clearLayouts();

            spoil(ACCESSORIES, how);

            assertEquals(model.syncWithCS2(), -1, "a sync whose accessory list did not arrive answered success");
            assertNotNull(model.getLastSyncError(), "and names no reason");
            assertFalse(protocolsAtAddressOne().contains("MM2"), "the tile at DCC address 1 was built as MM2 from a list"
                + " that never arrived: " + protocolsAtAddressOne());

            spoiltPath = null;

            assertTrue(model.syncWithCS2() >= 0, "the next, healthy sync failed: " + model.getLastSyncError());
            assertEquals(protocolsAtAddressOne(), control, "after the next sync, the tile at DCC address 1 is");
        });
    }

    /** The protocols of the accessory tiles at address 1 on every page, in page order. */
    private static String protocolsAtAddressOne()
    {
        StringBuilder found = new StringBuilder();

        for (String name : model.getLayoutList())
        {
            for (LayoutDiagramComponent c : model.getLayout(name).getAll())
            {
                if (c.isAccessory() && c.getAddress() == 1) found.append(c.getProtocol()).append(' ');
            }
        }

        return found.toString().trim();
    }

    /**
     * A station whose device file fails to arrive fails the sync before the routes and locomotives are read, rather than
     * being taken for a CS2: the database is as it was.
     *
     * MUTATION: drop the throw of `typeUnknown` in `MarklinControlStation.syncWithCS2`, and the sync succeeds.
     */
    @Test
    public void testAStationThatDoesNotSayWhatItIsFailsTheSync() throws Exception
    {
        List<String> described = everythingHeld();

        spoil("/geraet.vrs", Fault.CUT_SHORT);

        assertEquals(model.syncWithCS2(), -1, "a sync whose device file did not arrive answered success");
        assertNotNull(model.getLastSyncError(), "and names no reason");
        assertEquals(everythingHeld(), described, "the sync changed the locomotive database");
    }

    /**
     * `ping` answers once the headers of /can/ arrive and does not wait for its body, which a station may never end.
     *
     * MUTATION: have `CS2File.ping` read the body to its end (through `fetchURL`), and it answers false after the read
     * timeout.
     */
    @Test(timeOut = 60000)
    public void testPingDoesNotWaitForTheBody() throws Exception
    {
        final CountDownLatch release = new CountDownLatch(1);

        try (StandInStation endless = new StandInStation((path, n) -> utf8("still going")))
        {
            endless.held = release;
            endless.heldAfterHeaders = "/can/";

            long started = System.nanoTime();
            boolean reached = CS2File.ping(endless.address());
            long tookMs = (System.nanoTime() - started) / 1000000;

            assertTrue(reached, "a station whose /can/ body does not end was not reached");
            assertTrue(tookMs < CS2File.READ_TIMEOUT_MS / 2, "ping waited " + tookMs + " ms, for the body");
            assertEquals(endless.requests("/can/"), 1, "precondition: the ping was for another path: " + endless.asked());
        }
        finally
        {
            release.countDown();
        }
    }

    /**
     * A station file in UTF-8 or in ISO-8859-1 syncs with every name exactly right, umlauts included.
     *
     * MUTATION: decode every fetched file as UTF-8 only, in `CS2File.fetchURL`, and the Latin-1 case fails.
     */
    @Test(dataProvider = "encodings")
    public void testAStationFileInEitherEncodingSyncsWithTheNamesRight(boolean latin1) throws Exception
    {
        final String encoding = latin1 ? "Latin-1" : "UTF-8";
        List<String> served = describe(mockStation().parseLocomotives());

        takeTheServedLocomotivesOut();

        if (latin1) spoil(LOCOMOTIVES, Fault.LATIN_1);

        assertTrue(model.syncWithCS2() >= 0, "the sync of a " + encoding + " file failed");
        assertEquals(heldAmongTheServed(), served, "a " + encoding
            + " file synced with names or addresses that are not the file's");
    }

    @DataProvider
    public static Object[][] encodings()
    {
        return new Object[][] {{false}, {true}};
    }

    private static List<String> everythingHeld()
    {
        List<MarklinLocomotive> held = new LinkedList<>();

        for (String name : model.getLocList()) held.add(model.getLocByName(name));

        return describe(held);
    }

    /** Takes out of the database each locomotive the station's file lists; how many were there. */
    private static int takeTheServedLocomotivesOut() throws Exception
    {
        int taken = 0;

        for (MarklinLocomotive l : mockStation().parseLocomotives())
        {
            if (model.getLocByName(l.getName()) != null && model.deleteLoc(l.getName())) taken++;
        }

        assertTrue(taken > 0, "precondition: the database holds none of the station's locomotives to take out");

        return taken;
    }

    /** The database's own entry for each locomotive the station's file lists, as name, address and decoder type. */
    private static List<String> heldAmongTheServed() throws Exception
    {
        List<MarklinLocomotive> held = new LinkedList<>();

        for (MarklinLocomotive l : mockStation().parseLocomotives())
        {
            MarklinLocomotive mine = model.getLocByName(l.getName());

            if (mine != null) held.add(mine);
        }

        return describe(held);
    }

    /**
     * A route file that arrives as rubbish leaves the routes alone: the database the sync really does delete from.
     * Only the route file is garbled; every file broken at once would not reach the route-deletion code.
     *
     * MUTATION: make the route half of `syncWithCS2` delete every route absent from an empty parse.
     */
    @Test
    public void testAGarbledRouteFileDoesNotDeleteTheRoutes() throws Exception
    {
        List<String> mine = Arrays.asList("TA-B5 route one", "TA-B5 route two", "TA-B5 route three");

        for (String name : mine)
        {
            List<RouteCommand> commands = new LinkedList<>();
            commands.add(RouteCommand.RouteCommandAccessory(70, Accessory.accessoryDecoderType.MM2, true));

            assertTrue(model.newRoute(name, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
                false, null), "the fixture could not add the route \"" + name + "\"");
        }

        try
        {
            int before = model.getRouteList().size();

            // Assert the variable, not the control: with no routes in the database, "they are all
            // still there" afterwards is true of nothing
            assertTrue(before >= mine.size(),
                "the database holds " + before + " routes, so there is nothing here that a deletion "
                + "could take away");

            spoil(ROUTES, Fault.RUBBISH);
            model.syncWithCS2();

            for (String name : mine)
            {
                assertNotNull(model.getRoute(name),
                    "the route \"" + name + "\" was deleted by a sync whose route file came back as "
                    + "rubbish.  A route is what the railway DOES - the operator finds out when it "
                    + "fires and no point moves");
            }

            assertTrue(model.getRouteList().size() >= before,
                "a sync whose route file came back as rubbish deleted routes: " + before
                + " before, " + model.getRouteList().size() + " after");
        }
        finally
        {
            for (String name : mine)
            {
                if (model.getRoute(name) != null) model.deleteRoute(name);
            }
        }
    }

    /**
     * A sync against a station that is not there leaves the locomotive database alone.  A ratchet: `syncWithCS2` has no
     * path that deletes a locomotive yet.
     */
    @Test
    public void testASyncAgainstNothingDoesNotEmptyTheDatabase() throws Exception
    {
        int before = model.getLocList().size();

        // Assert the variable, not the control: on an empty database "the count did not change" is 0 == 0
        assertTrue(before > 0,
            "the locomotive database is empty before the sync, so nothing below could detect a wipe");

        TestStationAddress.set(nobodysAddress());

        try
        {
            model.syncWithCS2();

            assertEquals(model.getLocList().size(), before,
                "a sync against a station that is not there changed the locomotive database - it had "
                + before + " and now has " + model.getLocList().size());
        }
        finally
        {
            TestStationAddress.set(address);
        }
    }

    /** Each locomotive as name, address and decoder type: what a command needs to reach the right engine. */
    private static List<String> describe(List<MarklinLocomotive> locomotives)
    {
        List<String> out = new LinkedList<>();

        for (MarklinLocomotive l : locomotives)
        {
            out.add(l.getName() + " | " + l.getAddress() + " | " + l.getDecoderType());
        }

        Collections.sort(out);

        return out;
    }
}
