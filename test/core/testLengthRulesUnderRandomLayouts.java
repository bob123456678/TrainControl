package core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.TrackPlan;

/**
 * The length rules, checked against the SPEC over hundreds of random railways.
 *
 * Adam, 2026-09-06: **"make sure we have non-deterministic tests of various lengths to stress test the
 * setup.  You have the spec, make sure the code honestly implements it."**
 *
 * The other length tests pick their cases by hand; these generate the railway and check a property that must hold on
 * every one, so they cover the shapes nobody would have chosen.
 *
 * **The oracle is the spec, written out independently**: each property re-states Adam's rule in its own terms and
 * compares that answer with the code's, as a test that re-implemented the code would share its mistakes.
 *
 * **Seeded, so a failure can be replayed**: the seed is in every message.
 */
public class testLengthRulesUnderRandomLayouts
{
    /** How many random railways each property is checked against. */
    private static final int RAILWAYS = 200;

    /** The first sensor of every railway here. */
    private static final int SENSORS = 2000;

    private static support.LayoutSandbox sandbox;

    private static MarklinControlStation model;

    private static Locomotive train;

    @BeforeClass
    public static void setUp() throws Exception
    {
        // BEFORE the model: `init` loads whatever the layout preference names (OB-111).
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulated();

        train = model.getLocByName(model.getLocList().get(0));
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownTheSandbox() throws Exception
    {
        if (sandbox != null) sandbox.close();
    }

    /**
     * The tail covers exactly the segments the spec says it covers, on every generated railway: walk back one segment
     * at a time while the train has length left, and stop at any segment without a positive length.
     */
    @Test
    public void testTheTailMatchesTheSpecOnRandomLines() throws Exception
    {
        for (int seed = 0; seed < RAILWAYS; seed++)
        {
            Random random = new Random(seed);

            int hops = 1 + random.nextInt(6);
            int trainLength = 1 + random.nextInt(20);

            // A third of the segments are left unmeasured on purpose: the case the rules are most specific about, and
            // the one a hand-written fixture forgets.
            List<Integer> lengths = segments(random, hops, 3, 8);

            Layout layout = aLine(lengths, trainLength);

            // THE SPEC, computed here rather than read from the code, back from the berth.
            Set<Edge> expected = new LinkedHashSet<>();

            int remaining = trainLength;

            for (int i = hops - 1; i >= 0 && remaining > 0 && lengths.get(i) > 0; i--)
            {
                expected.add(layout.getEdge("P" + i, "P" + (i + 1)));

                remaining -= lengths.get(i);
            }

            Set<Edge> covered = layout.edgesCoveredByStandingTrains().keySet();

            assertEquals(covered, expected,
                "seed " + seed + ": a train of " + trainLength + " on segments " + lengths
                + " covers " + names(covered) + ", but the spec says " + names(expected));
        }
    }

    /**
     * A tail never reaches past a fork, however long the train is.  A property of its own because it is the limit Adam
     * accepted knowingly: were it to stop holding, track would be blocked on a guess, and that still stops a train.
     */
    @Test
    public void testNoTailEverCrossesAFork() throws Exception
    {
        for (int seed = 0; seed < RAILWAYS; seed++)
        {
            Random random = new Random(1000 + seed);

            // Long enough that an unlimited walk would certainly run past the fork.
            int trainLength = 20 + random.nextInt(80);

            TrackPlan plan = TrackPlan.on(model, SENSORS).stations("BERTH").plain("THROAT")
                .rail("THROAT", "BERTH", 1 + random.nextInt(3));

            // Two or three ways into the throat.
            List<Edge> arms = new ArrayList<>();

            for (int i = 0; i < 2 + random.nextInt(2); i++)
            {
                plan.plain("ARM " + i).rail("ARM " + i, "THROAT", 1 + random.nextInt(9));

                arms.add(plan.layout().getEdge("ARM " + i, "THROAT"));
            }

            Layout layout = plan.stands(train, trainLength, "BERTH").layout();

            Map<Edge, Locomotive> covered = layout.edgesCoveredByStandingTrains();

            for (Edge arm : arms)
            {
                assertFalse(covered.containsKey(arm),
                    "seed " + seed + ": a train of " + trainLength + " carried its tail through a fork"
                    + " onto one of " + arms.size() + " possible approaches. Only one of them holds it"
                    + " and the graph cannot say which");
            }

            assertTrue(covered.containsKey(layout.getEdge("THROAT", "BERTH")),
                "seed " + seed + ": the deterministic hop before the fork is not covered, so this"
                + " property is passing because nothing is covered at all");
        }
    }

    /**
     * A train is admitted to a berth exactly when it fits in the measured room: count back from the berth, stop at
     * unmeasured track, and judge on what was counted, unless nothing was.
     */
    @Test
    public void testTheBerthRuleMatchesTheSpecOnRandomRunIns() throws Exception
    {
        for (int seed = 0; seed < RAILWAYS; seed++)
        {
            Random random = new Random(2000 + seed);

            int hops = 1 + random.nextInt(4);
            int trainLength = 1 + random.nextInt(15);

            List<Integer> lengths = segments(random, hops, 4, 6);

            Layout layout = aLine(lengths, trainLength);

            layout.getPoint("P" + hops).setTerminus(true);

            // THE SPEC, again computed rather than read.
            int measured = 0;

            for (int i = hops - 1; i >= 0 && lengths.get(i) > 0; i--) measured += lengths.get(i);

            boolean shouldFit = measured == 0 || trainLength <= measured;

            boolean allowed = layout.isPathClear(TrackPlan.path(layout, points(hops)), train, false);

            assertEquals(allowed, shouldFit,
                "seed " + seed + ": a train of " + trainLength + " into segments " + lengths
                + " (measured room " + measured + (measured > 0 ? "" : ", nothing measured")
                + ") was " + (allowed ? "admitted" : "refused")
                + " but the spec says it should be " + (shouldFit ? "admitted" : "refused"));
        }
    }

    // ---------------------------------------------------------------- fixtures

    /** This many segments in travel order, one in `unmeasuredIn` of them unmeasured (0), the rest up to `longest`. */
    private static List<Integer> segments(Random random, int hops, int unmeasuredIn, int longest)
    {
        List<Integer> lengths = new ArrayList<>();

        for (int i = 0; i < hops; i++) lengths.add(random.nextInt(unmeasuredIn) == 0 ? 0 : 1 + random.nextInt(longest));

        return lengths;
    }

    /** P0, P1 and so on in a line, joined by segments of these lengths, the train standing at the last. */
    private static Layout aLine(List<Integer> lengths, int trainLength) throws Exception
    {
        String[] points = points(lengths.size());

        TrackPlan line = TrackPlan.on(model, SENSORS).stations(points[0], points[lengths.size()]);

        for (int i = 1; i < lengths.size(); i++) line.plain(points[i]);

        for (int i = 0; i < lengths.size(); i++) line.rail(points[i], points[i + 1], lengths.get(i));

        return line.stands(train, trainLength, points[lengths.size()]).layout();
    }

    /** The points of a line of this many segments, in travel order. */
    private static String[] points(int hops)
    {
        String[] points = new String[hops + 1];

        for (int i = 0; i <= hops; i++) points[i] = "P" + i;

        return points;
    }

    private static Set<String> names(Collection<Edge> edges)
    {
        Set<String> out = new TreeSet<>();

        for (Edge edge : edges) out.add(edge.getName());

        return out;
    }
}
