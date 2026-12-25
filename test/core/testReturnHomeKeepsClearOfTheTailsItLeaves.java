package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.LayoutSandbox;
import support.Reflect;
import support.TestStation;
import support.TrackPlan;
import static org.testng.Assert.*;

/**
 * A Return Home plan never sends a train over a tail an earlier move of the same plan left behind (OB-228): the planner
 * modeled only the tails of trains that had not moved yet.  Each move is driven onto the layout as a run leaves a
 * train, and before each the edges the standing trains cover are asked of `Layout.edgesCoveredByStandingTrains`.
 *
 * @author Adam
 */
public class testReturnHomeKeepsClearOfTheTailsItLeaves
{
    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static Locomotive trainA;
    private static Locomotive trainB;
    private static Locomotive trainC;
    private static Integer lengthA;
    private static Integer lengthB;
    private static Integer lengthC;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // BEFORE the model: `init` reads the machine-global layout preference (OB-111).
        sandbox = LayoutSandbox.open();
        model = TestStation.simulated();

        assertTrue(model.getLocList().size() >= 3, "precondition: fewer than three locomotives to plan with");

        trainA = model.getLocByName(model.getLocList().get(0));
        trainB = model.getLocByName(model.getLocList().get(1));
        trainC = model.getLocByName(model.getLocList().get(2));
        lengthA = trainA.getTrainLength();
        lengthB = trainB.getTrainLength();
        lengthC = trainC.getTrainLength();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (trainA != null) trainA.setTrainLength(lengthA);
            if (trainB != null) trainB.setTrainLength(lengthB);
            if (trainC != null) trainC.setTrainLength(lengthC);
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    /** Every move of the plan is clear of the tails of the trains the plan has already put down. */
    @Test
    public void testNoMoveRunsOverATailAnEarlierMoveLeft() throws Exception
    {
        Layout layout = twoRoutesSharingARun(2440);

        trainA.setTrainLength(3);
        trainB.setTrainLength(1);

        stand(layout, trainA, "train A", "RT_Y");
        stand(layout, trainB, "train B", "RT_X");

        layout.setHomeLocomotive("RT_A", trainA.getName());
        layout.setHomeLocomotive("RT_H", trainB.getName());

        HomeStaging.Plan plan = HomeStaging.snapshot(layout).plan();

        assertEquals(plan.getOutcome(), HomeStaging.Outcome.READY,
            "precondition: no plan brings both trains home, though moving B first does: " + plan.getMoves());

        List<String> run = replay(layout, plan);

        assertTrue(trainA.equals(layout.getPoint("RT_A").getCurrentLocomotive())
            && trainB.equals(layout.getPoint("RT_H").getCurrentLocomotive()),
            "precondition: replaying the plan did not bring both trains home: " + run);
    }

    /**
     * A plan found only one way round is found, though the other way round reaches the same squares first: an
     * arrangement was keyed by where the trains stand, so two orders reaching the same squares with different tails
     * were one arrangement. X has two roads home (the short one past SY, whose tail lies over SY -> P, and a long one);
     * Z needs SX and SY empty and SY -> P clear. So the only order that brings all three home is X, Y, Z, and Y, X
     * reaches the same squares with X's tail across Z's road.
     */
    @Test
    public void testAnOrderThatOnlyWorksOneWayRoundIsFound() throws Exception
    {
        Layout layout = threeTrainsAndOneOrder(2460, "RH", "RH_SX", "RH_SY");

        HomeStaging.Plan plan = HomeStaging.snapshot(layout).plan();

        assertEquals(plan.getOutcome(), HomeStaging.Outcome.READY,
            "X long, then Y, then Z brings all three home, and the search answered " + plan.getOutcome() + ": moving Y"
            + " first reaches the same squares with X's tail across Z's road, and the search kept only that one (MFR-B2)."
            + "  Moves: " + plan.getMoves());

        List<String> run = replay(layout, plan);

        assertAllThreeHome(layout, "RH", run);
    }

    /**
     * The search from the railway as it stands gets its share when the greedy pass boxes itself in (OB-228's second
     * search): sixty sidings give the search from the greedy pass's arrangement more to look at than its share.
     */
    @Test
    public void testTheRetryFromTheStartHasTimeLeft() throws Exception
    {
        // The order the greedy pass meets the trains is the order of Layout's point map, a HashMap by name, and this
        // claim needs Y met before X so that the greedy pass boxes itself in. The names are chosen for that (String
        // hash, 128 buckets for these seventy points); the "precondition" below says so if a change lets the greedy
        // pass succeed.
        Layout layout = threeTrainsAndOneOrder(2500, "RS", "RS_SXA", "RS_SYA");

        // The sidings: a line of stations off SZ, none of them anybody's home.
        String[] sidings = new String[60];

        for (int i = 0; i < sidings.length; i++) sidings[i] = String.format("RS_Q%02d", i);

        TrackPlan line = TrackPlan.on(layout, model, 2520).stations(sidings).rail("RS_SZ", sidings[0], 1);

        for (int i = 1; i < sidings.length; i++) line.rail(sidings[i - 1], sidings[i], 1);

        HomeStaging.Plan plan = HomeStaging.snapshot(layout).plan();

        // NOT VACUOUS: the greedy pass meets Y first and sends it home, so a plan moving X first came from a search.
        assertTrue(plan.getMoves().isEmpty() || plan.getMoves().get(0).getLocomotive().equals(trainA),
            "precondition: the plan starts with " + plan.getMoves() + ", so the greedy pass may have brought everybody"
            + " home and no search ran - this claim is about the search from the start");

        assertTrue(plan.isPossible(), "the search from the greedy pass's arrangement spent the budget and the one from"
            + " the start - which finds X long, Y, Z - had none left: " + plan.getOutcome() + ".");

        List<String> run = replay(layout, plan);

        assertAllThreeHome(layout, "RS", run);
    }

    /**
     * A road that shares metal with a parked train's tail is refused, and the build's places say when it does not
     * (OB-073's shape, as OB-228): where BOTH edges carry places, the tail has to lie on a place the mover's edge runs
     * over, or the planner is stricter than its railway.
     *
     * MUTATION: dropping the lock-edge loop from `liesAcross` fails the first arrangement; dropping the `tailLiesOn`
     * continue fails all four claims, the control first (`createEdge` locks edges sharing a point).
     */
    @Test
    public void testARoadSharingMetalWithAParkedTailIsRefused() throws Exception
    {
        trainA.setTrainLength(3);
        trainB.setTrainLength(1);

        // The control first: the same railway with the shared metal not declared, or every refusal below could be the
        // fixture being unsolvable rather than the rule under test.
        assertEquals(planWithBothTrains(twoRoadsOverOneBridge(2460, false, null, null)).getOutcome(),
            HomeStaging.Outcome.READY,
            "control: with no lock between the two roads there is no plan home at all, so nothing below shows the"
            + " lock-edge rule doing anything");

        // 1. The lock, with no places: the build said these two edges are one piece of metal and said nothing about
        // squares, so a tail on either closes both.
        assertEquals(planWithBothTrains(twoRoadsOverOneBridge(2470, true, null, null)).getOutcome(),
            HomeStaging.Outcome.NO_PLAN_FOUND,
            "the plan sends B over metal A's tail is lying on: the two roads are locked against each other and only"
            + " the edge itself was being checked, so the railway would refuse the move the plan promises (AMH-C2)");

        // 2. The lock, with places the tail is not on: locked at one end, the tail at the other. Refusing this makes
        // the planner stricter than the runtime (OB-073).
        assertEquals(planWithBothTrains(twoRoadsOverOneBridge(2480, true, "RS_bridge", "RS_elsewhere")).getOutcome(),
            HomeStaging.Outcome.READY,
            "both roads name the squares they run over and A's tail is on neither of B's, so the lock alone refused a"
            + " move the railway allows");

        // 3. The lock, with the place the tail is on: the refinement must not swallow the rule it narrows.
        assertEquals(planWithBothTrains(twoRoadsOverOneBridge(2490, true, "RS_bridge", "RS_bridge")).getOutcome(),
            HomeStaging.Outcome.NO_PLAN_FOUND,
            "B's road runs over the very square A's tail is standing on and the plan sent it anyway, so the places"
            + " refinement has swallowed the rule it was meant to narrow");
    }

    /**
     * The tail of a train that never moves closes the roads over its metal, locked or not (OB-184): A is already home,
     * so its tail is the one it left at the START of the plan, seen only by `liesAcross` through
     * `StandingTrains.tailLiesOn`.
     *
     * MUTATION: make `StandingTrains.tailLiesOn` return false. Both refusals go READY (the planner offers a move
     * `Layout.isPathClear` refuses at dispatch, OB-073's shape), and the control stays READY.
     */
    @Test
    public void testATailAStandingTrainHasNotLeftClosesTheRoadsOverItsMetal() throws Exception
    {
        trainA.setTrainLength(3);
        trainB.setTrainLength(1);

        // The control first: the same two roads, the squares apart, or a refusal below could be the fixture being
        // unsolvable rather than the tail being seen.
        assertEquals(planWithATrainAlreadyHome(twoRoadsOverOneBridge(2500, true, "RS_bridge", "RS_elsewhere")).getOutcome(),
            HomeStaging.Outcome.READY,
            "control: A's tail is on neither of B's squares, so B goes home and nothing below shows the tail being seen");

        // Both refusals are asked before either is asserted, so a failure names every one that was missed.
        HomeStaging.Outcome locked = planWithATrainAlreadyHome(
            twoRoadsOverOneBridge(2510, true, "RS_bridge", "RS_bridge")).getOutcome();
        HomeStaging.Outcome unlocked = planWithATrainAlreadyHome(
            twoRoadsOverOneBridge(2520, false, "RS_bridge", "RS_bridge")).getOutcome();

        String missed = "";

        // The lock, with places on both edges: the tail has to lie on a place B's edge runs over.
        if (locked != HomeStaging.Outcome.NO_PLAN_FOUND)
        {
            missed += " The lock partner's tail was not seen (OB-184): " + locked + ".";
        }

        // No lock at all: the same two roads are two copies of one piece of metal only by their places.
        if (unlocked != HomeStaging.Outcome.NO_PLAN_FOUND)
        {
            missed += " The tail was not seen by place (AUT-B1): " + unlocked + ".";
        }

        assertEquals(missed, "", "B's road runs over the square the tail of A, standing at home from the start, is lying"
            + " on, and the plan sent it anyway:");
    }

    /**
     * A moved train's tail counts only while it still stands where its road ended: once a later move has taken it on,
     * that tail neither closes an edge nor goes into the arrangement's key.  Plans always leave a moved train at its
     * road's end, so the two private steps are asked directly, each first with B still there as the control.
     *
     * MUTATION: dropping the still-standing test in `tailOfAMove`, refusing the edge when that tail is gone, or keying
     * a gone tail each turns this red.
     */
    @Test
    public void testATrainMovedOnLeavesNoTailWhereItStood() throws Exception
    {
        Layout layout = twoRoutesSharingARun(2560);

        trainB.setTrainLength(3);

        List<Edge> road = TrackPlan.path(layout, "RT_Y", "RT_T", "RT_P", "RT_A");
        Edge underTheTail = layout.getEdge("RT_P", "RT_A");

        HomeStaging staging = HomeStaging.snapshot(layout);

        ((Map<Locomotive, List<Edge>>) Reflect.get(HomeStaging.class, staging, "movedAlong")).put(trainB, road);

        Map<Point, Locomotive> there = Collections.singletonMap(layout.getPoint("RT_A"), trainB);
        Map<Point, Locomotive> gone = Collections.singletonMap(layout.getPoint("RT_H"), trainB);
        Map<Locomotive, List<Edge>> routes = Collections.singletonMap(trainB, road);

        assertTrue(tailKey(staging, there, routes).contains("#" + trainB.getName() + ":"),
            "control: B standing at its road's end left no tail in the key, so nothing below shows a tail dropped");
        assertFalse(passes(staging, underTheTail, trainA, there),
            "control: B standing at its road's end does not close the edge its tail lies across");

        assertFalse(tailKey(staging, gone, routes).contains("#"),
            "a tail B left at RT_A is in the key though B has moved on to RT_H, so one arrangement keys two ways");
        assertTrue(passes(staging, underTheTail, trainA, gone),
            "the tail B left at RT_A still closes P -> A though B has moved on to RT_H");
    }

    /** `HomeStaging.tailKey`, asked directly. */
    private static String tailKey(HomeStaging staging, Map<Point, Locomotive> standing, Map<Locomotive, List<Edge>> routes)
    {
        return Reflect.call(HomeStaging.class, staging, "tailKey", standing, routes);
    }

    /** `HomeStaging.passesTheTailsOfTrainsItHasMoved`, asked directly. */
    private static boolean passes(HomeStaging staging, Edge edge, Locomotive mover, Map<Point, Locomotive> standing)
    {
        return Reflect.<Boolean>call(HomeStaging.class, staging, "passesTheTailsOfTrainsItHasMoved", edge, mover, standing);
    }

    private static void stand(Layout layout, Locomotive train, String who, String where)
    {
        assertTrue(layout.moveLocomotive(train.getName(), where, false), "could not stand " + who + " at " + where);
    }

    /** Records the road a train standing at its end came along and the side it came in by, as a run leaves a train. */
    private static void cameAlong(Layout layout, List<Edge> road)
    {
        Edge last = road.get(road.size() - 1);
        Point end = last.getEnd();

        end.setArrivedFrom(layout.standingTrains().entrySideOf(last, end));
        end.setArrivedAlong(road);
    }

    /**
     * SZ -> SX -> SY -> P, and off P a home each for X, Y and Z; X has a second, longer way home, SX -> L1 -> L2 -> L3.
     * X, three units long, stands at SX, Y at SY and Z at SZ, so only the order X, Y, Z brings all three home.
     */
    private static Layout threeTrainsAndOneOrder(int s88, String tag, String sx, String sy) throws Exception
    {
        String sz = tag + "_SZ", p = tag + "_P", l1 = tag + "_L1", l2 = tag + "_L2", l3 = tag + "_L3";
        String hx = tag + "_HX", hy = tag + "_HY", hz = tag + "_HZ";

        Layout layout = TrackPlan.on(model, s88).stations(sy, sx, sz).plain(p, l1, l2, l3).stations(hx, hy, hz)
            .rail(sz, sx, 1).rail(sx, sy, 1).rail(sy, p, 1)
            .rail(p, hx, 1, "W").rail(p, hy, 1, "W").rail(p, hz, 1, "W")
            .rail(sx, l1, 1).rail(l1, l2, 1).rail(l2, l3, 1).rail(l3, hx, 1, "W").layout();

        trainA.setTrainLength(3);
        trainB.setTrainLength(1);
        trainC.setTrainLength(1);

        stand(layout, trainA, "X", sx);
        stand(layout, trainB, "Y", sy);
        stand(layout, trainC, "Z", sz);

        layout.setHomeLocomotive(hx, trainA.getName());
        layout.setHomeLocomotive(hy, trainB.getName());
        layout.setHomeLocomotive(hz, trainC.getName());

        return layout;
    }

    private static void assertAllThreeHome(Layout layout, String tag, List<String> run)
    {
        assertTrue(trainA.equals(layout.getPoint(tag + "_HX").getCurrentLocomotive())
            && trainB.equals(layout.getPoint(tag + "_HY").getCurrentLocomotive())
            && trainC.equals(layout.getPoint(tag + "_HZ").getCurrentLocomotive()),
            "replaying the plan did not bring all three home: " + run);
    }

    /**
     * Stands A at its home with its tail behind it, stands B, homes both, and plans; A is left as a run leaves a train,
     * so its tail is the one the runtime walks.
     */
    private static HomeStaging.Plan planWithATrainAlreadyHome(Layout layout) throws Exception
    {
        stand(layout, trainA, "train A", "RS_HA");
        stand(layout, trainB, "train B", "RS_X");

        cameAlong(layout, TrackPlan.path(layout, "RS_T", "RS_HA"));

        layout.setHomeLocomotive("RS_HA", trainA.getName());
        layout.setHomeLocomotive("RS_Y", trainB.getName());

        return HomeStaging.snapshot(layout).plan();
    }

    /** Stands A and B where the fixture wants them, homes them, and plans. */
    private static HomeStaging.Plan planWithBothTrains(Layout layout) throws Exception
    {
        stand(layout, trainA, "train A", "RS_Y");
        stand(layout, trainB, "train B", "RS_X");

        layout.setHomeLocomotive("RS_HA", trainA.getName());
        layout.setHomeLocomotive("RS_Y", trainB.getName());

        return HomeStaging.snapshot(layout).plan();
    }

    /**
     * A's road Y -> T -> HA and B's road X -> P -> Y, with `T -> HA` and `P -> Y` optionally declared as one piece of
     * metal. A is three units long and the approach into HA measures two, so its tail lies back over `T -> HA`.
     * `aPlace` is the place `T -> HA` runs over BEHIND the berth (an edge's places are path-ordered with the square it
     * arrives at last, so the berth is named separately), or null for a build that named none; `bPlace` is the
     * corresponding place on `P -> Y`.
     */
    private static Layout twoRoadsOverOneBridge(int s88, boolean locked, String aPlace, String bPlace)
        throws Exception
    {
        // RS_T and RS_P are junctions, so neither train can be parked on one and wait the other out, which would give
        // the search an order that never puts a tail on the bridge.
        Layout built = TrackPlan.on(model, s88).stations("RS_Y").plain("RS_T").stations("RS_HA", "RS_X").plain("RS_P")
            .rail("RS_Y", "RS_T", 1).rail("RS_T", "RS_HA", 2, "W").rail("RS_X", "RS_P", 1).rail("RS_P", "RS_Y", 1, "W")
            .layout();

        Edge tailLiesHere = built.getEdge("RS_T", "RS_HA");
        Edge bMustPass = built.getEdge("RS_P", "RS_Y");

        if (locked)
        {
            tailLiesHere.addLockEdge(bMustPass);
            bMustPass.addLockEdge(tailLiesHere);
        }

        // Two places each, because a tail's first square is the berth it stands on: a single place IS that berth, the
        // walk spends it, and nothing further back is ever claimed.
        if (aPlace != null)
        {
            tailLiesHere.setPlaces(Arrays.asList(aPlace, "RS_berth"), Arrays.asList(2, 1));
        }

        if (bPlace != null)
        {
            bMustPass.setPlaces(Arrays.asList(bPlace, "RS_home"), Arrays.asList(1, 1));
        }

        return built;
    }

    /**
     * Drives each move of the plan onto the layout as a run leaves a train, failing on a move over another train's
     * tail.
     */
    private static List<String> replay(Layout layout, HomeStaging.Plan plan) throws Exception
    {
        List<String> run = new ArrayList<>();

        for (HomeStaging.Move move : plan.getMoves())
        {
            Map<Edge, Locomotive> covered = layout.edgesCoveredByStandingTrains();

            for (Edge leg : move.getPath())
            {
                Locomotive lyingAcross = covered.get(leg);

                // The message is built only on a failure: it names the train lying there, which is null otherwise.
                if (lyingAcross != null && !lyingAcross.equals(move.getLocomotive()))
                {
                    fail("the plan sends " + move.getLocomotive().getName() + " over " + leg + ", where " + lyingAcross.getName()
                        + " - put down by an earlier move of the same plan - is lying.  The runtime refuses it, which is"
                        + " MT-335's 'the path stayed blocked'.  Moves so far: " + run + "; the plan: " + plan.getMoves());
                }
            }

            String leg = move.getLocomotive().getName() + " -> " + move.getEnd().getName();

            assertTrue(layout.moveLocomotive(move.getLocomotive().getName(), move.getEnd().getName(), false),
                "could not replay " + leg);

            cameAlong(layout, move.getPath());

            run.add(leg);
        }

        return run;
    }

    /** Y -> T and X -> T; T -> P; P -> A (the platform, entered from the west) and P -> H. Every edge measured. */
    private static Layout twoRoutesSharingARun(int s88) throws Exception
    {
        return TrackPlan.on(model, s88).stations("RT_Y", "RT_X", "RT_T").plain("RT_P").stations("RT_A", "RT_H")
            .rail("RT_Y", "RT_T", 1).rail("RT_X", "RT_T", 1).rail("RT_T", "RT_P", 1)
            .rail("RT_P", "RT_A", 2, "W").rail("RT_P", "RT_H", 1, "W").layout();
    }
}
