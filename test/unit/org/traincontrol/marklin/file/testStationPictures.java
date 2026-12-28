package org.traincontrol.marklin.file;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.util.Util;
import support.Components;
import support.Reflect;
import support.StandInStation;

/**
 * `StationPictures`' rules on their own: who goes first, the wait and its limit (FR-368), and what a second start shows
 * and asks (FR-369).  The window's side is in `ui.testPicturesWaitForTheProgramsData`.
 */
public class testStationPictures
{
    private static final long WAIT_S = 30;

    /** Any picture of a station's, none of which is here. */
    private static final String STATIONS = "http://h/any.png";

    /** Longer than the pause before the windows draw a changed picture. */
    private static final long SETTLED = 1500;

    private final String dataDir = System.getProperty(Util.DATA_DIR_PROPERTY);

    private File root;

    @BeforeMethod
    public void aFolderOfItsOwn() throws Exception
    {
        root = Files.createTempDirectory("tc-kept").toFile();
        System.setProperty(Util.DATA_DIR_PROPERTY, root.getPath());
    }

    @AfterMethod(alwaysRun = true)
    public void putTheFolderBack()
    {
        if (dataDir == null) System.clearProperty(Util.DATA_DIR_PROPERTY);
        else System.setProperty(Util.DATA_DIR_PROPERTY, dataDir);

        Util.deleteTree(root, 0);
        StationPictures.WINDOWS.clear();
    }

    /**
     * What was asked for while pictures waited runs by its turn, by its order within one, and not once its list is gone.
     *
     * MUTATION: in `StationPictures.next`, take the work before `awaitTheData`, or ask the turns the other way round;
     * or have `drop` do nothing.
     */
    @Test
    public void testTheDrivenLocomotiveAndThePageComeBeforeTheDatabase() throws Exception
    {
        List<String> ran = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch ended = new CountDownLatch(4), busy = new CountDownLatch(1), blocked = new CountDownLatch(1);

        StationPictures.hold();

        // Runs first and keeps one of the two threads, so the other runs the rest one after another
        StationPictures.load(StationPictures.Turn.FIRST, STATIONS, () -> false, () ->
        {
            blocked.countDown();
            await(busy);
        });

        StationPictures.load(StationPictures.Turn.DATABASE, STATIONS, () -> false, () -> ran.add("of the list before"));
        Components.waitFor(() -> false, 300);
        StationPictures.drop(StationPictures.Turn.DATABASE);

        for (String name : Arrays.asList("database", "page 1", "page 2", "driven"))
        {
            StationPictures.Turn turn = name.equals("database") ? StationPictures.Turn.DATABASE
                : name.equals("driven") ? StationPictures.Turn.FIRST : StationPictures.Turn.PAGE;

            StationPictures.load(turn, STATIONS, () -> false, () ->
            {
                ran.add(name);
                ended.countDown();
            });
            Components.waitFor(() -> false, 100);
        }

        assertEquals(ran.size(), 0, "a picture was fetched while data was being read");
        StationPictures.release();

        try
        {
            assertTrue(blocked.await(WAIT_S, TimeUnit.SECONDS) && ended.await(WAIT_S, TimeUnit.SECONDS), "only " + ran + " ran");
            assertEquals(ran, Arrays.asList("driven", "page 1", "page 2", "database"), "the order the pictures were fetched in");
        }
        finally
        {
            busy.countDown();
        }
    }

    /**
     * A read that never ends keeps pictures away for the limit, not for good; a picture on this PC does not wait at all.
     *
     * MUTATION: in `StationPictures.awaitTheData`, wait with no limit; or in `StationPictures.load`, take the station's line for a file too.
     */
    @Test
    public void testAReadThatNeverEndsHoldsPicturesOnlyForTheLimit() throws Exception
    {
        StationPictures.hold();

        try
        {
            long start = System.nanoTime();
            FutureTask<Object> here = new FutureTask<>(() -> StationPictures.read(new File("build.xml").toURI().toString()));
            CountDownLatch fetched = new CountDownLatch(1);

            StationPictures.load(StationPictures.Turn.DATABASE, STATIONS, () -> false, fetched::countDown);
            new Thread(here, "a picture on this PC").start();

            assertNull(here.get(WAIT_S, TimeUnit.SECONDS), "precondition: that file is no picture");
            assertEquals(fetched.getCount(), 1L, "a picture on this PC waited with the station's");
            assertTrue(fetched.await(WAIT_S, TimeUnit.SECONDS), "the station's pictures stay away for good");
            assertTrue(System.nanoTime() - start > TimeUnit.SECONDS.toNanos(10), "the pictures did not wait for the data");
        }
        finally
        {
            StationPictures.release();
        }
    }

    /**
     * This PC's pictures wait neither for the data nor behind two of the station's, and go by their turns too: the
     * driven locomotive's own icon before the rest of a long list.
     *
     * MUTATION: in `StationPictures.load`, take the station's line for every picture; or make `Turn` start with DATABASE.
     */
    @Test
    public void testPicturesOnThisPCPassTheStationsAndKeepTheirTurns() throws Exception
    {
        List<String> ran = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch busy = new CountDownLatch(1), held = new CountDownLatch(4), ended = new CountDownLatch(9);

        StationPictures.hold();

        try
        {
            for (int i = 0; i < 6; i++)
            {
                boolean stations = i < 2;

                StationPictures.load(StationPictures.Turn.DATABASE, stations ? STATIONS : null, () -> false, () ->
                {
                    if (stations) return;

                    held.countDown();
                    await(busy);
                });
            }

            assertTrue(held.await(5, TimeUnit.SECONDS), "a picture on this PC waited behind two of the station's");

            for (int i = 0; i < 8; i++) StationPictures.load(StationPictures.Turn.DATABASE, null, () -> false, () ->
            {
                ran.add("list");
                ended.countDown();
            });
            StationPictures.load(StationPictures.Turn.FIRST, null, () -> false, () ->
            {
                ran.add("driven");
                ended.countDown();
            });
            busy.countDown();

            assertTrue(ended.await(WAIT_S, TimeUnit.SECONDS), "only " + ran + " ran");
            assertTrue(ran.indexOf("driven") < 4, "the driven locomotive's icon waited for the list: " + ran);
        }
        finally
        {
            busy.countDown();
            StationPictures.release();
        }
    }

    /** What a second start finds at the station, what is then drawn after the copy's 100, and what a third start draws. */
    @DataProvider
    public Object[][] secondStarts() throws Exception
    {
        return new Object[][] {{"the same, answered 304", png(100), "\"a\"", 100, 100},
            {"the same, answered 304 by its date", png(100), "Sat, 26 Dec 2026 10:00:00 GMT", 100, 100},
            {"the same, sent whole", png(100), null, 100, 100},
            {"another", png(200), "\"b\"", 200, 200},
            {"another, with nothing said of it", png(200), null, 200, 200},
            {"none any more", null, null, 0, 0},
            {"no picture but a page", "<html>".getBytes("UTF-8"), null, 100, 100},
            {"no answer", new byte[] {1}, null, 100, 100}};
    }

    /**
     * At a second start, the station at another address, a picture is drawn from this PC while the data is still read and
     * nothing is asked.  Then the station is asked about it once, and only another picture, or none, draws it again.
     *
     * MUTATION: in `StationPictures.load`, ask no `KeptPictures`; in `read`, check whatever `ASKED` says, or never, leave out
     * the comparison of the bytes, or keep what is no picture; in `check`, return on every exception, or draw again on
     * every answer.
     */
    @Test(dataProvider = "secondStarts")
    public void testACopyIsShownAtOnceAndAskedAboutOnce(String what, byte[] then, String tag, int after, int third) throws Exception
    {
        Screen first = new Screen(), second = new Screen(), last = new Screen();
        File copy = KeptPictures.of("http://h/a.png");
        String said = tag == null ? "\"a\"" : tag;

        try (StandInStation station = new StandInStation((path, n) -> png(100)))
        {
            station.said.put("/a.png", said.startsWith("\"b") ? "\"a\"" : said);
            first.show(station);
            first.drew(100);
        }

        assertTrue(copy.isFile(), "precondition: nothing was kept");
        byte[] kept = Files.readAllBytes(copy.toPath());

        try (StandInStation station = new StandInStation((path, n) -> then))
        {
            if (tag != null) station.said.put("/a.png", tag);
            if (what.equals("no answer")) station.dropping = "/";

            StationPictures.hold();

            try
            {
                second.show(station);
                second.drew(100);
                assertEquals(station.log().size(), 0, "requests while the data was read");
            }
            finally
            {
                StationPictures.release();
            }

            if (after == 100) assertTrue(Components.waitFor(() -> !station.log().isEmpty(), WAIT_S * 1000), "the station was never asked");
            else second.drew(100, after);
            Components.waitFor(() -> false, SETTLED);

            assertEquals(second.drawn, after == 100 ? Arrays.asList(100) : Arrays.asList(100, after), "what was drawn");
            assertEquals(station.has.get(0), "/a.png " + (said.startsWith("\"b") ? "\"a\"" : said), "what the station was told of the copy");

            if (after != 0 && !what.equals("no answer"))
            {
                second.show(station);
                Components.waitFor(() -> false, SETTLED);
                assertEquals(station.log().size(), 1, "requests of the session");
            }
        }

        assertEquals(copy.isFile(), after != 0, "whether there is a copy");
        if (after == 100) assertEquals(Files.readAllBytes(copy.toPath()), kept, "the copy");

        // Without an answer, so what is drawn is the copy
        try (StandInStation station = new StandInStation((path, n) -> null))
        {
            station.dropping = "/";
            last.show(station);
            last.drew(third);
        }
    }

    /**
     * A picture that failed is asked for again by itself, but not one nobody shows any more, and not without end.
     *
     * MUTATION: in `StationPictures.askAgain`, do nothing, leave out the question to `WINDOWS`, or count no failures.
     */
    @Test
    public void testAPictureThatFailedComesByItself() throws Exception
    {
        long[] pauses = (long[]) Reflect.get(StationPictures.class, null, "PAUSES_MS"), were = pauses.clone();
        Screen stays = new Screen(), leaves = new Screen(), never = new Screen();

        System.arraycopy(new long[] {400, 500, 600}, 0, pauses, 0, 3);

        try (StandInStation station = new StandInStation((path, n) -> png(100)))
        {
            station.dropping = "/";
            stays.show(station, "/stays.png");
            leaves.show(station, "/leaves.png");
            stays.drew(0);
            leaves.drew(0);
            leaves.still = false;
            int asked = station.requests("/leaves.png");

            station.dropping = null;
            stays.drew(0, 100);
            Components.waitFor(() -> false, 1000);
            assertEquals(station.requests("/leaves.png"), asked, "requests for a picture nobody shows");

            station.dropping = "/";
            never.show(station, "/never.png");
            Components.waitFor(() -> false, 3000);
            asked = station.requests("/never.png");
            assertTrue(asked > 3, "a picture that kept failing was asked for " + asked + " times");
            Components.waitFor(() -> false, 1500);
            assertEquals(station.requests("/never.png"), asked, "still asked for");
            assertEquals(never.drawn, Arrays.asList(0), "a failure was told again");
        }
        finally
        {
            System.arraycopy(were, 0, pauses, 0, 3);
        }
    }

    /**
     * Where nothing can be written pictures load as without copies, also one the station has changed since its copy.
     *
     * MUTATION: in `KeptPictures.read`, leave out `STALE`.
     */
    @Test
    public void testAFolderThatCannotBeWrittenLoadsFromTheStation() throws Exception
    {
        File copy = KeptPictures.of("http://h/a.png");
        Screen first = new Screen(), second = new Screen(), without = new Screen();

        try (StandInStation station = new StandInStation((path, n) -> png(100)))
        {
            first.show(station);
            first.drew(100);
        }

        // A file held open for writing only by this handle: Windows then lets nobody take its place
        try (StandInStation station = new StandInStation((path, n) -> png(200)); FileInputStream held = new FileInputStream(copy))
        {
            second.show(station);
            second.drew(100, 200);
            second.show(station);
            second.drew(100, 200, 200);
        }

        assertTrue(copy.delete() && copy.getParentFile().delete() && copy.getParentFile().createNewFile());

        try (StandInStation station = new StandInStation((path, n) -> png(100)))
        {
            without.show(station);
            without.drew(100);
            without.show(station);
            without.drew(100, 100);
        }
    }

    /** One place on the window that shows /a.png: the width it drew each time, 0 for none. */
    private static final class Screen
    {
        final List<Integer> drawn = Collections.synchronizedList(new ArrayList<>());

        volatile boolean still = true;

        void show(StandInStation station)
        {
            show(station, "/a.png");
        }

        /** The caller, as the event thread is, neither reads nor draws. */
        void show(StandInStation station, String path)
        {
            Thread caller = Thread.currentThread();
            String url = "http://" + station.address() + path;

            Runnable work = () ->
            {
                try
                {
                    BufferedImage picture = StationPictures.read(url);

                    this.drawn.add(caller == Thread.currentThread() ? -1 : picture == null ? 0 : picture.getWidth());
                }
                catch (IOException e)
                {
                    this.drawn.add(0);
                }
            };

            // As the window's `showsPicture`
            StationPictures.WINDOWS.put(this, (changed, again) ->
            {
                if (again && changed.equals(url)) show(station, path);
                return this.still && changed.equals(url);
            });
            StationPictures.load(StationPictures.Turn.PAGE, url, () -> false, work);
        }

        void drew(Integer... widths)
        {
            assertTrue(Components.waitFor(() -> this.drawn.equals(Arrays.asList(widths)), WAIT_S * 1000),
                "drawn " + this.drawn + ", not " + Arrays.asList(widths));
        }
    }

    private static byte[] png(int width)
    {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream())
        {
            ImageIO.write(new BufferedImage(width, 50, BufferedImage.TYPE_INT_ARGB), "png", out);
            return out.toByteArray();
        }
        catch (IOException e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static void await(CountDownLatch latch)
    {
        try
        {
            latch.await(WAIT_S, TimeUnit.SECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }
}
