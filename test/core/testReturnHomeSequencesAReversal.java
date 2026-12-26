package core;

import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Accessory.accessorySetting;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.LayoutSandbox;
import support.TestStation;
import support.TrackPlan;
import static org.testng.Assert.*;

/**
 * Return Home reaches a berth that no single path can reach, by stopping on the way (Adam: "yes, return home should
 * learn to sequence a reversal as two paths.").
 *
 * A path sets every switch it needs before the train departs, so one accessory cannot be asked for two settings on one
 * route; a journey that turns around and returns through the same junction asks exactly that.  This is that shape in
 * miniature, with three tests: the single path really is refused, the planner gets there anyway, and it does not invent
 * a stop when the run was clear all along.
 */
public class testReturnHomeSequencesAReversal
{
    private static MarklinControlStation model;

    /** The sensors a claim's points stand on, in the order they are laid. */
    private static final int FEEDBACK_BASE = 2600;

    /** The one switch this is all about. */
    private static final int SWITCH_ADDRESS = 250;

    private static String swtch;

    /** The class's own trains, both able to reverse as each claim starts. */
    private static Locomotive loc;
    private static Locomotive second;

    /**
     * The layout preference, pointed at a throwaway copy before anything is constructed: the window opens whatever the
     * saved preference names.
     */
    private static LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = LayoutSandbox.open();

        model = TestStation.simulated();

        loc = model.newMM2Locomotive("RH first", 2611);
        second = model.newMM2Locomotive("RH second", 2612);

        swtch = model.newSwitch(SWITCH_ADDRESS, Accessory.accessoryDecoderType.MM2, false).getName();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (model != null) model.deleteLoc("RH first");

        if (model != null) model.deleteLoc("RH second");

        if (sandbox != null) sandbox.close();
    }

    @BeforeMethod
    public void bothTrainsCanReverse()
    {
        loc.setReversible(true);
        second.setReversible(true);
    }

    /** The precondition everything else rests on: as ONE path, the journey is refused. */
    @Test
    public void testTheJourneyIsRefusedAsASinglePath() throws Exception
    {
        Layout layout = reversalLayout();

        assertFalse(layout.isPathClear(TrackPlan.path(layout, "RH start", "RH mid", "RH home"), loc, false),
            "the two legs together were accepted as one path, so this fixture does not reproduce "
            + "the thing it is about - one switch asked for two settings on one route");

        assertTrue(support.LogTap.says(String.valueOf(Layout.getLastError()), "autolayout.errorConflictingAccessoryCommands"),
            "the single path was refused, but for some other reason than the switch conflict - so "
            + "the fixture is what is wrong here, not the planner: " + Layout.getLastError());

        // And each leg on its own is fine, which is what makes two moves possible at all.
        assertTrue(layout.isPathClear(TrackPlan.path(layout, "RH start", "RH mid"), loc, false),
            "the first leg is not clear on its own: " + Layout.getLastError());

        assertTrue(layout.isPathClear(TrackPlan.path(layout, "RH mid", "RH home"), loc, false),
            "the second leg is not clear on its own: " + Layout.getLastError());
    }

    /** And Return Home gets the train there, by stopping at the reversing point on the way. */
    @Test
    public void testReturnHomeGoesViaTheReversingPoint() throws Exception
    {
        Layout layout = reversalLayout();

        HomeStaging.Plan plan = planHome(layout, "RH start", "RH home");

        assertTrue(plan.isPossible(),
            "Return Home gave up on a berth the train can reach in two moves - out to the "
            + "reversing point, then in.  Outcome " + plan.getOutcome()
            + ", blocked " + plan.getBlocked());

        assertEquals(plan.getMoves().size(), 2,
            "the plan does not take two moves, and one move is the path the runtime refuses - it "
            + "has to stop at the reversing point and set the switch again: " + plan.getMoves());

        assertEquals(plan.getMoves().get(0).getEnd().getName(), "RH mid",
            "the first move does not stop at the reversing point, so whatever this plan is doing "
            + "it is not turning the train round: " + plan.getMoves());

        assertEquals(plan.getMoves().get(1).getEnd().getName(), "RH home",
            "the plan does not finish at the home: " + plan.getMoves());

        // BOTH MOVES ARE THE SAME TRAIN: a plan of the right length made of two different trains would pass every
        // line above.
        assertEquals(plan.getMoves().get(0).getLocomotive().getName(), loc.getName(),
            "the first move belongs to another locomotive: " + plan.getMoves());

        assertEquals(plan.getMoves().get(1).getLocomotive().getName(), loc.getName(),
            "the second move belongs to another locomotive: " + plan.getMoves());
    }

    /** ...and it does not stop on the way when it does not have to: the extra move is a real cost on a real railway. */
    @Test
    public void testAnOrdinaryJourneyIsStillOneMove() throws Exception
    {
        Layout layout = reversalLayout();

        // The conflict removed, and nothing else changed: now the whole run is one clear path.
        layout.getEdge("RH mid", "RH home").clearAllConfigCommands();

        HomeStaging.Plan plan = planHome(layout, "RH start", "RH home");

        assertTrue(plan.isPossible(), "the plain journey was refused: " + plan.getOutcome());

        assertEquals(plan.getMoves().size(), 1,
            "a train whose home is reachable in one move was sent round by way of the reversing "
            + "point, which is a stop nobody needs: " + plan.getMoves());
    }

    /**
     * The stop may be a square autonomy is not allowed to choose, which is what makes this usable on Adam's layout
     * (Adam: "If we made it a 'may reverse' station, unselectable in autonomy, would that allow trains to pass through
     * and stop there to reverse in manual operation").  `isAutoDestination` is about autonomy's own choices, and homing
     * carries out an instruction the operator already gave.
     */
    @Test
    public void testTheStopMayBeASquareAutonomyWillNotChoose() throws Exception
    {
        Layout layout = reversalLayout();

        // The workaround, set: a place trains turn around at, that autonomy never sends anyone to.
        layout.getPoint("RH mid").setAutoDestination(false);

        HomeStaging.Plan plan = planHome(layout, "RH start", "RH home");

        assertTrue(plan.isPossible(),
            "a reversing square that autonomy may not choose was refused as a place to turn around "
            + "on the way home, which is the one job that kind of square exists to do.  Outcome "
            + plan.getOutcome() + ", blocked " + plan.getBlocked());

        assertEquals(plan.getMoves().size(), 2,
            "the plan is not the two-move one: " + plan.getMoves());

        assertEquals(plan.getMoves().get(0).getEnd().getName(), "RH mid",
            "the train did not stop at the reversing square: " + plan.getMoves());
    }

    /**
     * But a square that is switched OFF is not one: no train stands there and a reversal is a train standing there.
     * Right, but it looks like the arrangement above in the editor, so it is pinned against driving trains onto track
     * taken out of use.
     */
    @Test
    public void testASwitchedOffSquareIsNotAPlaceToTurnRound() throws Exception
    {
        Layout layout = reversalLayout();

        layout.getPoint("RH mid").setActive(false);

        HomeStaging.Plan plan = planHome(layout, "RH start", "RH home");

        assertFalse(plan.isPossible(),
            "a train was routed home by way of a square the operator has taken out of service: "
            + plan.getMoves());
    }

    /**
     * A train STANDING on a reversing point has already turned, and the reachability proof must agree:
     * `firstClearRoute` sets off with `turned = from.isReversing()`, and `connected` (which `plan()` consults to
     * declare a locomotive UNREACHABLE) must not be stricter than the executor.
     *
     * MUTATION: putting `turned.add(false)` back in `connected` fails this - the outcome goes to IMPOSSIBLE with the
     * locomotive named as blocked.
     */
    @Test
    public void testATrainStandingOnAReversingPointHasAlreadyTurned() throws Exception
    {
        Layout layout = TrackPlan.on(model, FEEDBACK_BASE).stations("RH pad", "RH berth").line("RH pad", "RH berth").layout();

        // Where it stands turns trains; where it is going demands one, and there is nothing in between.
        layout.getPoint("RH pad").setReversing(true);
        layout.getPoint("RH berth").setTerminus(true);

        // It cannot turn itself, so it has to arrive already turned - which it is.
        loc.setReversible(false);

        HomeStaging.Plan plan = planHome(layout, "RH pad", "RH berth");

        assertNotEquals(String.valueOf(plan.getOutcome()), "IMPOSSIBLE",
            "the planner PROVED a journey impossible that its own route search would have taken - "
            + "the train is standing on the reversing point, so it is already turned.  Blocked: "
            + plan.getBlocked());

        assertTrue(plan.isPossible(),
            "and it should have a plan: one move, off the pad and into the berth.  Outcome "
            + plan.getOutcome());
    }

    /**
     * Two berths with nothing between them that turns a train, and the planner now takes it (Adam: "Return home is
     * manual, take the rule out and say why.").  The train is driven NOSE FIRST into a berth it cannot reverse out of;
     * the `turned` seeding is untouched.
     *
     * MUTATION: putting `mustBackIn` back at `firstClearRoute`'s arrival test returns this to `NO_PLAN_FOUND`.
     */
    @Test
    public void testALeavingTerminusDoesNotCountAsHavingBackedIn() throws Exception
    {
        Layout layout = TrackPlan.on(model, FEEDBACK_BASE).stations("RH berth A", "RH berth B")
            .line("RH berth A", "RH berth B").layout();

        // Two berths, and nothing on the way between them that turns a train.
        layout.getPoint("RH berth A").setTerminus(true);
        layout.getPoint("RH berth B").setTerminus(true);

        loc.setReversible(false);

        HomeStaging.Plan plan = planHome(layout, "RH berth A", "RH berth B");

        // THE OUTCOME ITSELF, named exactly: "not impossible" admits five of the seven outcomes, and if the home
        // assignment stopped taking, `triage()` would answer NO_HOMES before the code under test ran.
        assertEquals(String.valueOf(plan.getOutcome()), "READY",
            "the planner did not answer READY.  Adam took `mustBackIn` out on 2026-09-04, so a "
            + "train that cannot reverse is now driven nose first into its berth rather than "
            + "refused - IMPOSSIBLE would be a claim about the track, and the track is fine; "
            + "NO_PLAN_FOUND is the answer this gave while the rule was there.  Blocked: "
            + plan.getBlocked() + ", moves: " + plan.getMoves());
    }

    /**
     * A journey that has to STOP somewhere on the way is not an impossible journey: `connected` will not travel THROUGH
     * a terminus, right for a single path, but `plan()` ends a move at any station.  A proof may be looser than the
     * search, never tighter.
     *
     * MUTATION: restoring `if (!next.isTerminus())` in `connected` makes the outcome IMPOSSIBLE again and fails the
     * first assertion.
     */
    @Test
    public void testAJourneyThatMustStopOnTheWayIsNotImpossible() throws Exception
    {
        Layout layout = TrackPlan.on(model, FEEDBACK_BASE).stations("RH from", "RH stop", "RH end")
            .line("RH from", "RH stop", "RH end").layout();

        // The only way to the far end is by stopping at a terminus in the middle, which a single path may not drive
        // through.
        layout.getPoint("RH stop").setTerminus(true);

        HomeStaging.Plan plan = planHome(layout, "RH from", "RH end");

        assertNotEquals(String.valueOf(plan.getOutcome()), "IMPOSSIBLE",
            "the planner PROVED this journey impossible because the only way there is to stop at a "
            + "terminus on the way - which is a two-move plan, not an impossibility, and the search "
            + "it is guarding can make exactly that plan.  Blocked: " + plan.getBlocked());

        assertTrue(plan.isPossible(),
            "and there is a plan: out to the stop, then on to the end.  Outcome "
            + plan.getOutcome());
    }

    /**
     * Two trains whose only way home is the same single square, one at a time: neither berth can be reached in one
     * path, so each train stops at the ramp first and only one fits on it; the plan is a queue.
     *
     * No mutation is named: the search scores `cost + misplaced(next)` and has no separate staging estimate to swap.
     */
    @Test
    public void testTwoTrainsQueueThroughOneStagingSquare() throws Exception
    {
        // Both trains start out in the yard and must come in through the ramp.
        Layout layout = TrackPlan.on(model, FEEDBACK_BASE).stations("Q ramp", "Q berth 1", "Q berth 2", "Q yard 1", "Q yard 2")
            .line("Q yard 1", "Q ramp", "Q berth 1").line("Q yard 2", "Q ramp", "Q berth 2").layout();

        layout.getPoint("Q berth 1").setTerminus(true);
        layout.getPoint("Q berth 2").setTerminus(true);
        layout.getPoint("Q ramp").setReversing(true);

        // THE SWITCH THAT MAKES IT TWO MOVES: one way in, the other way out, so the ramp has to be a stop.
        for (Edge in : layout.getIncomingEdges(layout.getPoint("Q ramp")))
        {
            in.addConfigCommand(swtch, accessorySetting.STRAIGHT);
        }

        for (Edge out : layout.getNeighbors(layout.getPoint("Q ramp"))) out.addConfigCommand(swtch, accessorySetting.TURN);

        assertTrue(layout.moveLocomotive(loc.getName(), "Q yard 1", false), "could not place one");
        assertTrue(layout.moveLocomotive(second.getName(), "Q yard 2", false), "could not place two");

        layout.setHomeLocomotive("Q berth 1", loc.getName());
        layout.setHomeLocomotive("Q berth 2", second.getName());

        HomeStaging.Plan plan = HomeStaging.snapshot(layout).plan();

        assertTrue(plan.isPossible(),
            "neither train can reach its berth in one path, so each has to stop at the ramp on the "
            + "way - and only one of them fits on it at a time.  That is a queue, not an "
            + "impossibility.  Outcome " + plan.getOutcome() + ", blocked " + plan.getBlocked());

        // Four moves: in to the ramp and out to a berth, twice over.
        assertEquals(plan.getMoves().size(), 4,
            "the plan is not the queue: each train goes to the ramp and then to its berth, which "
            + "is two moves each: " + plan.getMoves());

        // AND THE RAMP IS NEVER OCCUPIED TWICE, which makes it a queue rather than two independent journeys.
        String rampHolder = null;

        for (HomeStaging.Move move : plan.getMoves())
        {
            if ("Q ramp".equals(move.getEnd().getName()))
            {
                assertNull(rampHolder,
                    "a second train was sent to the ramp while " + rampHolder + " was still on it: "
                    + plan.getMoves());

                rampHolder = move.getLocomotive().getName();
            }
            else if (move.getLocomotive().getName().equals(rampHolder))
            {
                rampHolder = null;
            }
        }
    }

    /**
     * A home autonomy will never choose is still a home (Adam: "Can Be Chosen in Full Autonomy - does not apply to
     * returning home, of course.  these should be allowed.").  `HomeStaging` never consulted `autoDestination`; this
     * pins it on the destination itself (the sibling above pins it on a staging stop).
     *
     * MUTATION: adding `&& at.isAutoDestination()` to `canRest` fails this.
     */
    @Test
    public void testAHomeAutonomyWillNeverChooseIsStillAHome() throws Exception
    {
        Layout layout = TrackPlan.on(model, FEEDBACK_BASE).stations("RH away", "RH berth").line("RH away", "RH berth").layout();

        // The berth: somewhere the operator parks trains, and autonomy never picks.
        layout.getPoint("RH berth").setAutoDestination(false);

        assertFalse(layout.getPoint("RH berth").isAutoDestination(),
            "the fixture did not take: this berth has to be one autonomy will not choose, or the "
            + "test is about nothing");

        HomeStaging.Plan plan = planHome(layout, "RH away", "RH berth");

        assertTrue(plan.isPossible(),
            "a locomotive was refused its own home because autonomy is not allowed to choose that "
            + "square - which is what a parking berth IS, and where most of his trains live.  "
            + "Outcome " + plan.getOutcome() + ", blocked " + plan.getBlocked());

        assertEquals(plan.getMoves().size(), 1, "one move, straight there: " + plan.getMoves());

        assertEquals(plan.getMoves().get(0).getEnd().getName(), "RH berth",
            "the plan does not end at the berth: " + plan.getMoves());
    }

    /** Places the first train at the start, gives it the other square as its home, and plans the way there. */
    private static HomeStaging.Plan planHome(Layout layout, String start, String home) throws Exception
    {
        assertTrue(layout.moveLocomotive(loc.getName(), start, false),
            "could not place the locomotive");

        layout.setHomeLocomotive(home, loc.getName());

        return HomeStaging.snapshot(layout).plan();
    }

    /**
     * A start, a reversing point, and a berth beyond it, with one switch that has to be thrown differently for each
     * leg.
     */
    private static Layout reversalLayout() throws Exception
    {
        Layout layout = TrackPlan.on(model, FEEDBACK_BASE).stations("RH start", "RH mid", "RH home")
            .line("RH start", "RH mid", "RH home").layout();

        // Where the train turns around, and where it is going.
        layout.getPoint("RH mid").setReversing(true);
        layout.getPoint("RH home").setTerminus(true);

        // THE WHOLE POINT: one switch, wanted both ways.
        layout.getEdge("RH start", "RH mid").addConfigCommand(swtch, accessorySetting.STRAIGHT);
        layout.getEdge("RH mid", "RH home").addConfigCommand(swtch, accessorySetting.TURN);

        return layout;
    }
}
