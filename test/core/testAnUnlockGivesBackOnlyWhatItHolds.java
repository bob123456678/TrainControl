package core;

import java.lang.reflect.Proxy;
import java.util.List;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.model.ViewListener;
import support.LayoutSandbox;
import support.Reflect;
import support.Teardown;
import support.TestStation;
import support.TrackPlan;
import support.Trips;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertSame;

/**
 * The end of a run gives back only the track that run still holds, whatever Atomic Routes says by then.
 *
 * With Atomic Routes off, a run gives each edge back as its tail clears it, and another train may take it.  The unlock
 * at the end must not choose how to give track back by reading the setting AT THE END: a run that started non-atomic
 * and finished atomic would take the atomic road over edges it had already given back, lowering the claim of the
 * train that had taken each one since.  The setting can change under a run (the Atomic Routes gate switches it on
 * when a train turns out to have no length).
 *
 * The state is set up directly, as a finished non-atomic run leaves it: train A's path locked, its first edge given
 * back early and taken by train B, the setting then switched on, and A's run unlocked.
 *
 * MUTATION: have `unlockPath` choose by the setting alone again and the claim fails.
 *
 * @author Adam
 */
public class testAnUnlockGivesBackOnlyWhatItHolds
{
    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;

    /** Clear of the other suites' sensors. */
    private static final int S88_BASE = 48700;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // BEFORE the model: `init` reads the machine-global layout preference (OB-111).
        sandbox = LayoutSandbox.open();

        model = TestStation.simulatedInDebug();
        model.stop();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Teardown.close(sandbox, model);
    }

    /** Train B's claim on the edge A gave back early survives A's unlock after the setting was switched on. */
    @Test
    public void testAnEdgeGivenBackEarlyIsNotGivenBackAgain() throws Exception
    {
        Layout layout = aLine(false, "U1", "U2", "U3", "U4");

        List<Edge> path = TrackPlan.path(layout, "U1", "U2", "U3", "U4");

        Edge first = path.get(0);
        Point s1 = first.getStart();
        Point s2 = first.getEnd();

        Locomotive a = train(0);
        Locomotive b = train(1);

        lockFor(path, a);

        // ITS TAIL CLEARED THE FIRST EDGE, which it gave back - as a non-atomic run does.
        first.setUnoccupied();
        s1.setLocomotive(null);
        s2.setLocomotive(null);

        Trips.cleared(layout, a).add(first);
        Trips.releasedEarly(layout, a).add(first);

        // AND B TOOK IT, with the Point at its end.
        first.setOccupied();
        s2.setLocomotive(b);

        assertEquals(occupancy(first), 1, "precondition: B's claim on the first edge is not the only one on it");

        // THE SETTING SWITCHED ON UNDER THE RUN - the Atomic Routes gate's write - and A arrives.
        layout.setAtomicRoutes(true);

        layout.unlockPath(path, a);

        assertEquals(occupancy(first), 1, "A's unlock gave back the first edge a second time - it had already given it"
            + " back when its tail cleared it, and B has held it since.  The run began with Atomic Routes off and ended"
            + " with it on, and the unlock read the setting at the end (GUI-A1)");

        assertSame(s2.getCurrentLocomotive(), b, "A's unlock emptied U2, which B holds");

        // AND WHAT A STILL HELD IS GIVEN BACK, which is what an unlock is for.
        assertEquals(occupancy(path.get(1)), 0, "A's unlock did not give back an edge it still held");
        assertEquals(occupancy(path.get(2)), 0, "A's unlock did not give back an edge it still held");
    }

    /**
     * An atomic run gives everything back at its end, though its tail has passed edges on the way.  The set of edges a
     * tail has cleared is kept in atomic mode too (routes read it to know which accessories behind a train may move)
     * but nothing in it is released until the end, so choosing how to unlock by whether that set is empty would keep
     * those edges, and their locks, for good.
     *
     * MUTATION: read the cleared set as what was given back - at the road choice and at the skip - and this fails.  At
     * the road choice alone the two roads differ only where another train holds an end Point of an atomic run, which
     * the lock rules refuse, so that half has no claim.
     */
    @Test
    public void testAnAtomicRunGivesBackEverythingItHeld() throws Exception
    {
        Layout layout = aLine(true, "V1", "V2", "V3");

        List<Edge> path = TrackPlan.path(layout, "V1", "V2", "V3");

        Locomotive a = train(0);

        lockFor(path, a);

        // ITS TAIL PASSED THE FIRST EDGE, recorded and - atomic - not released.
        Trips.cleared(layout, a).add(path.get(0));

        layout.unlockPath(path, a);

        assertEquals(occupancy(path.get(0)), 0, "an atomic run's unlock kept an edge its tail had passed - held for good, with"
            + " its locks, and the next route over it refused on a claim nobody holds");
        assertEquals(occupancy(path.get(1)), 0, "an atomic run's unlock kept an edge it held");
    }

    /**
     * A log that fails while an unlock passes over a square another train has taken leaves none of the route held.
     *
     * MUTATION: in `Layout.unlockPath`, take the guard off the debug log, or catch either kind alone, and this fails.
     */
    @Test
    public void testALogThatFailsDoesNotCutTheUnlockShort() throws Exception
    {
        for (Throwable failure : new Throwable[] {new IllegalStateException("deliberate"), new LinkageError("deliberate")})
        {
            Layout layout = aLine(false, "W1", "W2", "W3");

            List<Edge> path = TrackPlan.path(layout, "W1", "W2", "W3");

            for (Edge e : path) e.setOccupied();

            layout.getPoint("W2").setLocomotive(train(1));

            boolean[] failed = {false};

            Reflect.set(Layout.class, layout, "control", Proxy.newProxyInstance(
                Layout.class.getClassLoader(), new Class<?>[] {ViewListener.class},
                (proxy, method, args) ->
                {
                    if (!"logf".equals(method.getName())) return method.invoke(model, args);

                    failed[0] = true;
                    throw failure;
                }));

            assertEquals(layout.unlockPath(path, train(0)), path.subList(0, 1),
                "the edges passed over because another train has taken their end");
            assertEquals(failed[0], true, "precondition: the log of the edge passed over did not fail");
            assertEquals(occupancy(path.get(1)), 0, "the edge after it is still held");
        }
    }

    /** Stations in a line, each on a sensor of its own that reads clear. */
    private static Layout aLine(boolean atomic, String... names) throws Exception
    {
        Layout layout = TrackPlan.on(model, S88_BASE).stations(names).line(names).layout();

        layout.setAtomicRoutes(atomic);

        return layout;
    }

    /** The path as a run locks it: every edge claimed once, every Point on it held for the train. */
    private static void lockFor(List<Edge> path, Locomotive train)
    {
        path.get(0).getStart().setLocomotive(train);

        for (Edge e : path)
        {
            e.setOccupied();
            e.getEnd().setLocomotive(train);
        }
    }

    private static Locomotive train(int index)
    {
        return model.getLocByName(model.getLocList().get(index));
    }

    private static int occupancy(Edge edge) throws Exception
    {
        return (Integer) Reflect.get(Edge.class, edge, "occupancy");
    }
}
