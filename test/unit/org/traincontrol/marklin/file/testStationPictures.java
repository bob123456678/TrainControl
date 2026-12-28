package org.traincontrol.marklin.file;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;

/**
 * `StationPictures`' rules on their own (FR-368): who goes first, the wait and its limit.  What a station is asked is in
 * `ui.testPicturesWaitForTheProgramsData`.
 */
public class testStationPictures
{
    private static final long WAIT_S = 30;

    /**
     * What was asked for while pictures waited runs by its turn, by its order within one, and not once dropped.
     *
     * MUTATION: in `StationPictures.next`, take the work before `awaitTheData`, or ask the turns the other way round;
     * or leave `drop` empty.
     */
    @Test
    public void testTheDrivenLocomotiveAndThePageComeBeforeTheDatabase() throws Exception
    {
        List<String> ran = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch ended = new CountDownLatch(4), busy = new CountDownLatch(1), blocked = new CountDownLatch(1);

        StationPictures.hold();

        // Runs first and keeps one of the two threads, so the other runs the rest one after another
        StationPictures.load(StationPictures.Turn.FIRST, true, () ->
        {
            blocked.countDown();
            await(busy);
        });

        StationPictures.load(StationPictures.Turn.DATABASE, true, () -> ran.add("dropped"));
        StationPictures.drop(StationPictures.Turn.DATABASE);

        for (String name : Arrays.asList("database", "page 1", "page 2", "driven"))
        {
            StationPictures.Turn turn = name.equals("database") ? StationPictures.Turn.DATABASE
                : name.equals("driven") ? StationPictures.Turn.FIRST : StationPictures.Turn.PAGE;

            StationPictures.load(turn, true, () ->
            {
                ran.add(name);
                ended.countDown();
            });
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
     * MUTATION: in `StationPictures.awaitTheData`, wait with no limit; or in `CS2File.readPicture`, wait for a file too.
     */
    @Test
    public void testAReadThatNeverEndsHoldsPicturesOnlyForTheLimit() throws Exception
    {
        StationPictures.hold();

        try
        {
            long start = System.nanoTime();
            FutureTask<Object> here = new FutureTask<>(() -> CS2File.readPicture(new File("build.xml").toURI().toString()));
            CountDownLatch fetched = new CountDownLatch(1);

            StationPictures.load(StationPictures.Turn.DATABASE, true, fetched::countDown);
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

                StationPictures.load(StationPictures.Turn.DATABASE, stations, () ->
                {
                    if (stations) return;

                    held.countDown();
                    await(busy);
                });
            }

            assertTrue(held.await(5, TimeUnit.SECONDS), "a picture on this PC waited behind two of the station's");

            for (int i = 0; i < 8; i++) StationPictures.load(StationPictures.Turn.DATABASE, false, () ->
            {
                ran.add("list");
                ended.countDown();
            });
            StationPictures.load(StationPictures.Turn.FIRST, false, () ->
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
