package core;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.stream.Stream;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.marklin.file.StationPictures;
import org.traincontrol.util.Util;
import support.Components;
import support.Reflect;
import support.StandInStation;

/**
 * What a second start shows and asks of the station's pictures kept on this PC, and what becomes of one that failed
 * (FR-369).  The files are in `testKeptPictures`, the window's side in `ui.testPicturesWaitForTheProgramsData`.
 */
public class testTheStationsPicturesAreKept
{
    private static final long WAIT_S = 30;

    private String dataDir;

    private File root;

    @BeforeMethod
    public void aDataFolderOfItsOwn() throws Exception
    {
        root = Files.createTempDirectory("tc-pictures").toFile();
        dataDir = System.setProperty(Util.DATA_DIR_PROPERTY, root.getPath());
    }

    @AfterMethod(alwaysRun = true)
    public void backToTheRunsFolder()
    {
        StationPictures.WINDOWS.clear();
        System.getProperties().compute(Util.DATA_DIR_PROPERTY, (key, own) -> dataDir);
        Util.deleteTree(root, 0);
    }

    /** As a CS3 keeps a picture given to it in a browser: the form's header first, and its end after (MT-1226). */
    private static byte[] uploaded(byte[] picture) throws Exception
    {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();

        out.write(("------WebKitFormBoundaryB6PK9Oa1AXedvkht\r\nContent-Disposition: form-data; name=\"file\";"
            + " filename=\"./a.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes("UTF-8"));
        out.write(picture);
        out.write("\r\n------WebKitFormBoundaryB6PK9Oa1AXedvkht--\r\n".getBytes("UTF-8"));

        return out.toByteArray();
    }

    /** What a second start finds at the station, what is then drawn after the copy's 100, and what a third start draws. */
    @DataProvider
    public Object[][] secondStarts() throws Exception
    {
        return new Object[][] {{"the same, answered 304", StandInStation.png(100), "\"a\"", 100, 100},
            {"another, older than the copy", StandInStation.png(200), "Sat, 26 Dec 2026 10:00:00 GMT", 200, 200},
            {"the same, sent whole", StandInStation.png(100), null, 100, 100},
            {"another", StandInStation.png(200), "\"b\"", 200, 200},
            {"another, kept with its upload's header", uploaded(StandInStation.png(200)), "\"b\"", 200, 200},
            {"another, with nothing said of it", StandInStation.png(200), null, 200, 200},
            {"none any more", null, null, 0, 0},
            {"no picture but a page", "<html>".getBytes("UTF-8"), null, 100, 100},
            {"no answer", new byte[] {1}, null, 100, 100}};
    }

    /**
     * At a second start, the station at another address, a picture is drawn from this PC while the data is still read and
     * nothing is asked.  Then the station is asked about it once, and only another picture, or none, draws it again.
     *
     * MUTATION: in `StationPictures.load`, ask no `KeptPictures`; have `startOf` answer 0; in `read`, check whatever `ASKED` says, or never, leave out
     * the comparison of the bytes, or keep what is no picture; in `check`, return on every exception, or draw again on
     * every answer; or have `CS2File.bodyOf` take the date where there is no ETag.
     */
    @Test(dataProvider = "secondStarts")
    public void testACopyIsShownAtOnceAndAskedAboutOnce(String what, byte[] then, String tag, int after, int third) throws Exception
    {
        Screen first = new Screen(), second = new Screen(), last = new Screen();
        String said = tag == null ? "\"a\"" : tag;

        try (StandInStation station = new StandInStation((path, n) -> StandInStation.png(100)))
        {
            station.said.put("/a.png", said.startsWith("\"b") ? "\"a\"" : said);
            first.show(station);
            first.drew(100);
        }

        File copy = theCopy();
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
            settled();

            assertEquals(second.drawn, after == 100 ? Arrays.asList(100) : Arrays.asList(100, after), "what was drawn");
            assertEquals(station.has.get(0), "/a.png " + (said.startsWith("\"") ? "\"a\"" : null), "what the station was told of the copy");

            if (after != 0 && !what.equals("no answer"))
            {
                second.show(station);
                settled();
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
     * A picture that failed or was cut short is asked for again by itself, but not one nobody shows any more, and not
     * without end.
     *
     * MUTATION: in `StationPictures.askAgain`, do nothing, leave out the question to `WINDOWS`, or count no failures; in
     * `read`, put a short answer's address in `ASKED`.
     */
    @Test
    public void testAPictureThatFailedComesByItself() throws Exception
    {
        long[] pauses = (long[]) Reflect.get(StationPictures.class, null, "PAUSES_MS"), were = pauses.clone();
        Screen stays = new Screen(), leaves = new Screen(), never = new Screen(), cut = new Screen();

        System.arraycopy(new long[] {400, 500, 600}, 0, pauses, 0, 3);

        try (StandInStation station = new StandInStation((path, n) -> StandInStation.png(100)))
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
            settled();
            assertEquals(station.requests("/leaves.png"), asked, "requests for a picture nobody shows");

            station.cutOff = "/cut.png";
            cut.show(station, "/cut.png");
            assertTrue(Components.waitFor(() -> cut.drawn.size() == 1, WAIT_S * 1000), "precondition: never drawn");
            station.cutOff = null;
            assertTrue(Components.waitFor(() -> cut.drawn.size() == 2, WAIT_S * 1000), "a picture cut short stayed: " + station.log());

            station.dropping = "/";
            never.show(station, "/never.png");
            settled();
            int all = station.requests("/never.png");
            assertTrue(all > 3, "a picture that kept failing was asked for " + all + " times");
            assertFalse(Components.waitFor(() -> station.requests("/never.png") > all, 900), "still asked for after the last pause");
            assertEquals(never.drawn, Arrays.asList(0), "a failure was told again");
        }
        finally
        {
            System.arraycopy(were, 0, pauses, 0, 3);
        }
    }

    /**
     * The station is asked about a copy only after the pictures that are not here.
     *
     * MUTATION: in `StationPictures.read`, ask with `Turn.FIRST`.
     */
    @Test
    public void testAMissingPictureComesBeforeTheCheckOfACopy() throws Exception
    {
        try (StandInStation station = new StandInStation((path, n) -> StandInStation.png(100)))
        {
            Screen first = new Screen();
            first.show(station);
            first.drew(100);
            settled();
        }

        try (StandInStation station = new StandInStation((path, n) -> StandInStation.png(100)))
        {
            Screen second = new Screen(), missing = new Screen();
            StationPictures.hold();

            try
            {
                for (int i = 0; i < 9; i++) missing.show(station, "/missing" + i + ".png");
                second.show(station);
                second.drew(100);
            }
            finally
            {
                StationPictures.release();
            }

            settled();
            assertTrue(station.log().indexOf("/a.png") > 5, "the order asked in: " + station.log());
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
        Screen first = new Screen(), second = new Screen(), without = new Screen();

        try (StandInStation station = new StandInStation((path, n) -> StandInStation.png(100)))
        {
            first.show(station);
            first.drew(100);
        }

        File copy = theCopy();

        // A file held open for writing only by this handle: Windows then lets nobody take its place
        try (StandInStation station = new StandInStation((path, n) -> StandInStation.png(200)); FileInputStream held = new FileInputStream(copy))
        {
            second.show(station);
            second.drew(100, 200);
            second.show(station);
            second.drew(100, 200, 200);
        }

        assertTrue(copy.delete() && copy.getParentFile().delete() && copy.getParentFile().createNewFile());

        try (StandInStation station = new StandInStation((path, n) -> StandInStation.png(100)))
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
            StationPictures.load(StationPictures.Turn.PAGE, url, work);
        }

        void drew(Integer... widths)
        {
            assertTrue(Components.waitFor(() -> this.drawn.equals(Arrays.asList(widths)), WAIT_S * 1000),
                "drawn " + this.drawn + ", not " + Arrays.asList(widths));
        }
    }

    private File theCopy()
    {
        File[] copies = new File(root, "tc_station_pictures").listFiles();

        assertEquals(copies == null ? 0 : copies.length, 1, "precondition: the pictures kept");
        return copies[0];
    }

    /** Until nothing is loaded, asked or put off till later: what has not been drawn or asked for by then never is. */
    private static void settled() throws Exception
    {
        ThreadPoolExecutor later = (ThreadPoolExecutor) Reflect.get(StationPictures.class, null, "LATER"),
            here = Components.pictures("HERE"), station = Components.pictures("STATION");

        // The first two again, for work the station's threads have just handed on
        assertTrue(Components.waitFor(() -> Stream.of(later, here, station, later, here).allMatch(Components::idle), WAIT_S * 1000),
            "pictures are still asked for");
    }
}
