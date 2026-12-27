package org.traincontrol.gui.autonomy;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.TileKey;

/**
 * `CoveredTrackView` on its own: the marks it answers the diagram's questions from, and the worker they are worked out
 * on.  Its integration claims are `ui.testTheGreyAppearsAtIdleToo` and `core.testATrainCoversTheTrackBehindIt`.
 */
public class testCoveredTrackView
{
    private static final TileKey COVERED = new TileKey("P", 1, 1), BLOCKED = new TileKey("P", 2, 1),
        BOTH = new TileKey("P", 3, 1), NEITHER = new TileKey("P", 4, 1);

    private static final TileGraph.RouteId ROAD = new TileGraph.RouteId(1, 0);

    /** A view with no window, its marks set as a refresh would leave them. */
    private static CoveredTrackView marked() throws Exception
    {
        CoveredTrackView view = new CoveredTrackView(null);

        Map<TileKey, Set<TileGraph.RouteId>> covered = new HashMap<>(), blocked = new HashMap<>();
        covered.put(COVERED, Collections.singleton(ROAD));
        covered.put(BOTH, Collections.emptySet());
        blocked.put(BLOCKED, Collections.singleton(ROAD));
        blocked.put(BOTH, Collections.emptySet());

        set(view, "coveredTrack", covered);
        set(view, "blockedTrack", blocked);

        return view;
    }

    private static void set(Object on, String name, Object value) throws Exception
    {
        Field field = CoveredTrackView.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(on, value);
    }

    /**
     * Each question reads its own mark: covered and blocked are two answers, and the overlay box redraws both.
     *
     * MUTATION: `isTrackBlocked` reads `coveredTrack`, and the blocked square is not gray.
     */
    @Test
    public void testEachQuestionReadsItsOwnMark() throws Exception
    {
        CoveredTrackView view = marked();

        assertTrue(view.isTrackCovered(COVERED));
        assertFalse(view.isTrackCovered(BLOCKED), "a blocked square was called covered");
        assertTrue(view.isTrackBlocked(BLOCKED));
        assertFalse(view.isTrackBlocked(COVERED), "a covered square was called blocked");
        assertFalse(view.isTrackCovered(null) || view.isTrackBlocked(null), "no square was called marked");

        assertEquals(view.washedSquares(), new HashSet<>(java.util.Arrays.asList(COVERED, BLOCKED, BOTH)),
            "the overlay box would not redraw every washed square");
    }

    /**
     * A square's roads are never null: an unmarked square, no square, and a mark with no road all answer empty.
     *
     * MUTATION: `roadsAt` returns `track.get(square)`, and an unmarked square answers null.
     */
    @Test
    public void testTheRoadsAreNeverNull() throws Exception
    {
        CoveredTrackView view = marked();

        assertEquals(view.coveredRoutesAt(COVERED), Collections.singleton(ROAD));
        assertEquals(view.blockedRoutesAt(BLOCKED), Collections.singleton(ROAD));
        assertEquals(view.coveredRoutesAt(BLOCKED), Collections.emptySet(), "a blocked square's road was called covered");
        assertEquals(view.blockedRoutesAt(NEITHER), Collections.emptySet());
        assertEquals(view.coveredRoutesAt(null), Collections.emptySet());
        assertEquals(view.coveredRoutesAt(BOTH), Collections.emptySet());
    }

    /**
     * The marks are worked out on one daemon thread named `CoveredTrackRenderer` (the monitor guard's reasons name it),
     * so an ask outstanding at close cannot keep the program alive.
     *
     * MUTATION: in `CoalescedWorker.daemon`, leave out `setDaemon(true)`.
     */
    @Test
    public void testTheWorkerIsOneNamedDaemonThread() throws Exception
    {
        CoveredTrackView view = new CoveredTrackView(null);

        assertSame(view.pool(), view.CoveredTrackRenderer, "the window lets a different pool's thread end");

        Thread worker = view.pool().submit(Thread::currentThread).get(10, TimeUnit.SECONDS);
        Thread second = view.pool().submit(Thread::currentThread).get(10, TimeUnit.SECONDS);

        assertEquals(worker.getName(), "CoveredTrackRenderer");
        assertTrue(worker.isDaemon(), "the worker would keep the program alive");
        assertSame(second, worker, "the work went to a second thread");

        view.pool().shutdown();
    }

    /**
     * An answer is outstanding while a worker is on it or one is asked for, and giving up clears only the worker.
     *
     * MUTATION: `outstanding` reads only the in-flight flag, and a test reading the marks just after asking reads the old.
     */
    @Test
    public void testAnAskIsOutstandingUntilItIsAnswered() throws Exception
    {
        CoveredTrackView view = new CoveredTrackView(null);

        assertFalse(view.outstanding());

        Field dirty = CoveredTrackView.class.getDeclaredField("coveredTrackDirty");
        dirty.setAccessible(true);
        ((AtomicBoolean) dirty.get(view)).set(true);

        assertTrue(view.outstanding(), "an ask no worker has picked up was called answered");

        ((AtomicBoolean) dirty.get(view)).set(false);

        Field busy = CoveredTrackView.class.getDeclaredField("coveredTrackInFlight");
        busy.setAccessible(true);
        ((AtomicBoolean) busy.get(view)).set(true);

        assertTrue(view.outstanding(), "a worker on the job was called answered");

        view.giveUp();

        assertFalse(view.outstanding());
    }
}
