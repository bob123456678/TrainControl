package core;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Feedback;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.Reflect;
import support.Settle;
import support.SourceOf;
import support.TrackPlan;
import support.TrackRun;

/**
 * When an edge behind a train may be handed back, at several train lengths.
 *
 * Adam: "I added train lengths to the layout, so make some tests that include various size trains."
 *
 * There is ONE rule, and "cannot be known" means "assume the train is still there": `Trip.cleared` is read by
 * `Layout.getActiveAccs`, and with atomicRoutes on, being reported clear is the ONLY thing that drops an edge's
 * protection, so an early clear lets a route throw a TURNOUT under a train.  The single escape is a path with no
 * measured lengths anywhere.  The rule is asked directly; the call site is checked separately.
 *
 * @author Adam
 */
public class testTrainTailClearsEdges
{
    private static final String TRAIN = "tail clearing probe";
    private static final String OTHER = "tail clearing rival";

    private static support.LayoutSandbox sandbox;

    private static MarklinControlStation model;

    /** The train that runs, and one asked whether it may cross behind it. */
    private static Locomotive train;
    private static Locomotive other;

    /** The switch the first edge of every run here is over. */
    private static MarklinAccessory behind;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // BEFORE the model, not after: `init` loads the machine-global layout preference, which on Adam's machine is
        // his real railway, and opened afterwards the sandbox protects nothing.
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulatedInDebug();
        model.stop();

        train = model.newMM2Locomotive(TRAIN, 2294);
        other = model.newMM2Locomotive(OTHER, 2293);

        // Nothing else in test/core uses this address
        behind = model.newSwitch(187, Accessory.accessoryDecoderType.MM2, false);
        behind.setSwitched(false);
    }

    @AfterMethod(alwaysRun = true)
    public static void clearTheRailway()
    {
        model.clearAutoLayout();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null)
            {
                model.stop();
                model.deleteLoc(TRAIN);
                model.deleteLoc(OTHER);
            }
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    // ---------------------------------------------------------------- the rule

    /**
     * A train is not let off an edge its tail is still standing on, whatever length it is.
     *
     * MUTATION: comparing with `>` instead of `>=` releases a train whose tail ends exactly at the
     * join, and fails the boundary case below.
     */
    @Test
    public void testTheTailHoldsTheEdgeUntilItHasPassed()
    {
        for (int length : new int[] { 40, 60, 150, 400 })
        {
            assertFalse(TrainFit.tailHasProvablyPassed(false, length - 1, length),
                "an edge one unit short of a " + length + " train's length is handed back, so the "
                + "tail is still on it while another route is offered its turnouts");

            assertTrue(TrainFit.tailHasProvablyPassed(false, length, length),
                "an edge exactly a " + length + " train's length behind is still held - the tail "
                + "ends at the join, which is past it");

            assertTrue(TrainFit.tailHasProvablyPassed(false, length + 1, length),
                "an edge more than a " + length + " train's length behind is still held");
        }

        // No length set is the ordinary case, and it must not hold anything.
        assertTrue(TrainFit.tailHasProvablyPassed(false, 0, 0),
            "a locomotive with no length recorded holds every edge it passes, which is every "
            + "locomotive on a railway nobody has measured");

        assertTrue(TrainFit.tailHasProvablyPassed(false, 0, null),
            "a null train length holds every edge it passes");
    }

    /**
     * A path with no measured lengths anywhere still hands its edges back (distance can never accumulate, so holding
     * would hold until the route ended).
     */
    @Test
    public void testAnUnmeasuredPathDoesNotHoldForEver()
    {
        for (Integer length : new Integer[] { null, 0, 60, 150, 400 })
        {
            assertTrue(TrainFit.tailHasProvablyPassed(true, 0, length),
                "a path with no measured lengths anywhere holds its edges for a train of "
                + length + ", so on the ordinary unmeasured railway every edge of every route is "
                + "held until the route ends - a heavier regression than the one being fixed");
        }
    }

    /**
     * Unmeasured track HOLDS: the answer has to be "the train may still be there".
     *
     * MUTATION: restoring the escape - release when the last edge had no length and the head has moved
     * on - fails every assertion here.
     */
    @Test
    public void testUnmeasuredTrackIsNotProof()
    {
        // Edges [100, 100, 0], train of 250: when the head finishes the unmeasured third edge, edge 0 has 100 behind
        // it.
        assertFalse(TrainFit.tailHasProvablyPassed(false, 100, 250),
            "100 measured units behind a 250 train counts as the tail having passed, so a route may "
            + "throw a turnout on an edge the train is still standing on");

        // Some distance banked, still short, then the head runs on over unmeasured track: the distance stays put.
        for (int length : new int[] { 60, 150, 400 })
        {
            assertFalse(TrainFit.tailHasProvablyPassed(false, 40, length),
                "an edge with 40 measured units behind it is handed back to a " + length + " train, "
                + "on a path where some edges are measured and some are not - which is Adam's "
                + "railway, and every run on it");
        }

        // The unmeasured first edge: the head has covered nothing at the start of every run, so the escape must not
        // read "how much has the head covered so far" (edges [0, 100, 100], a 250 train).
        assertFalse(TrainFit.tailHasProvablyPassed(false, 0, 250),
            "a path that has measured edges is treated as unmeasured because the head has not reached "
            + "one yet, so the first edge is handed back with the whole train on it - which on a "
            + "railway with lengths on its platforms and nowhere else is most runs (VAL-A1)");

        // And the edge the head has only just left, where nothing has accrued yet.
        assertFalse(TrainFit.tailHasProvablyPassed(false, 0, 150),
            "the edge the head has only just left is handed back immediately to a 150 train");
    }

    /**
     * The clearing loop asks this rule, and gives it the right three things (a rule tested while nothing calls it is a
     * defect this project has lost before).
     *
     * MUTATION: passing a constant for the distance behind, or dropping the accumulator that feeds it, fails this.
     */
    @Test
    public void testTheClearingLoopAsksTheRule() throws Exception
    {
        String source = SourceOf.declaration("private boolean executePathInternal(");

        assertTrue(source.contains("tailHasProvablyPassed(pathIsUnmeasured, waiting[1],"),
            "the clearing loop no longer asks tailHasProvablyPassed with the path total and the "
            + "distance behind - so the rule is tested here and something else decides what actually "
            + "happens on the railway");

        // The whole call, not the argument alone: a whole-file `contains` of `loc.getTrainLength()` is not unique.
        // Whitespace-insensitive, because the file's line endings are git's to choose (`core.autocrlf=true`).
        String call = source.replaceAll("\\s+", " ");

        // THE LENGTH AS THE JOURNEY WAS DISPATCHED: read once, so a length written while the train runs
        // cannot shorten what it holds - and read from the locomotive, which is the half this asks.
        assertTrue(call.contains("tailHasProvablyPassed(pathIsUnmeasured, waiting[1], lengthAtDispatch)")
            && call.contains("final Integer lengthAtDispatch = loc.getTrainLength();"),
            "the clearing loop no longer passes the locomotive's length to tailHasProvablyPassed, so "
            + "the rule compares against nothing and every edge is handed back the moment the head "
            + "leaves it");
    }

    /**
     * ONE rule decides both reporting an edge clear (which stops `heldReason` refusing a route) and unlocking it.
     *
     * MUTATION: reintroducing a separate predicate for the clear, however named, fails the count.
     */
    @Test
    public void testTheClearAndTheUnlockAskTheSameQuestion() throws Exception
    {
        String source = SourceOf.declaration("private boolean executePathInternal(");

        int clears = source.indexOf("mine.cleared.add(path.get(waiting[0]));");
        // setUnoccupied, not setLockedEdgeUnoccupied (OB-164): the early release gives up the throats it locked too.
        int unlocks = source.indexOf("path.get(waiting[0]).setUnoccupied();");
        int asks = source.indexOf("tailHasProvablyPassed(pathIsUnmeasured, waiting[1],");

        assertTrue(clears >= 0, "the clearing loop no longer reports any edge clear");
        assertTrue(unlocks >= 0, "the clearing loop no longer unlocks any edge");
        assertTrue(asks >= 0, "nothing asks the rule");

        assertTrue(asks < clears && asks < unlocks,
            "the rule is asked after an edge has already been reported clear or unlocked");

        // COUNTED, not positioned: a mutation that ADDS a second write to Trip.cleared in front of the gate leaves the
        // statement above where it was and passes.  Exactly one edge is ever added to that set.
        int adds = SourceOf.occurrences(".add(path.get(waiting[0]))");

        assertEquals(adds, 1,
            "expected exactly one place where an edge is reported clear, and found " + adds
            + " - a second one in front of the gate hands an edge back without proof, which is the "
            + "whole of WK-B1");

        // Exactly one gate, not two: two is how the looser rule got back in.
        int gates = SourceOf.occurrences("tailHasProvablyPassed(");

        assertEquals(gates, 2,
            "expected the rule's definition and exactly one call, and found " + gates
            + " - a second predicate deciding one half of this is what WK-B1 was about");

        assertFalse(SourceOf.allCode().contains("tailMayStillBeOn"),
            "the looser companion rule is back. It may not decide whether an edge is reported clear: "
            + "with atomicRoutes on that is the only thing protecting the turnouts under a train");
    }

    // ---------------------------------------------------------------- a run over A-B-C-D

    /**
     * The gate is proved present, positioned and unique by source alone, but only a RUN proves it works: deleting the
     * `continue;` inside `if (!tailHasProvablyPassed(...))` leaves every source count as it was.  Drives a real
     * three-edge path (100, 100 and an unmeasured 0, 250-length train) through `Journeys.executePath` in simulate mode
     * and reads whether the first edge's accessory is still ACTIVE.  The control has none measured, where the edge
     * MUST be cleared; without it "still held" could mean this harness cannot observe a clear.
     */
    @Test
    public void testAnEdgeTheRuleRefusesToClearStaysHeldWhileARealPathRuns() throws Exception
    {
        // 100 measured units behind the first edge, 250 of train: the tail cannot have passed it, so it is held.
        List<Boolean> measured = heldAtEachLeg(road(100, 100, 0), 250);

        assertTrue(measured.get(measured.size() - 1),
            "the first edge stopped being held with 150 units of a 250-length train still standing "
            + "on it - tailHasProvablyPassed(false, 100, 250) says the tail has not passed, and the "
            + "clearing loop cleared and unlocked the edge anyway.  That is exactly what emptying "
            + "the `if (!tailHasProvablyPassed(...))` body would do, invisibly to every source scan "
            + "in this file");

        // CONTROL: proves the observation can see a genuine clear, not only an absence.  Nothing is measured, so
        // tailHasProvablyPassed returns true unconditionally and the edge must be cleared whatever the length.
        List<Boolean> unmeasured = heldAtEachLeg(road(0, 0, 0), 250);

        assertFalse(unmeasured.get(unmeasured.size() - 1),
            "control: a path with no measured lengths anywhere must clear the first edge quickly "
            + "regardless of the train's length - tailHasProvablyPassed returns true unconditionally "
            + "when the path is unmeasured.  If this control cannot fail, the assertion above proves "
            + "nothing about the rule actually being obeyed");
    }

    /**
     * An edge a non-atomic run gave back on the way is not given back again when the run ends: `unlockPath` skips the
     * edges in `Trip.releasedEarly`, and the trip's record goes with it.  Runs a real path, non-atomic and unmeasured,
     * with another train claiming the first edge at the route's end.
     *
     * MUTATION: stop recording the early release (`trip.releasedEarly.add(givenBack)`), or drop `endTrip` at
     * the arrival, and this fails.
     */
    @Test
    public void testAnEdgeGivenBackOnTheWayIsNotGivenBackAgain() throws Exception
    {
        Layout layout = aRoad(true).line("A", "B", "C", "D").stands(train, 250, "A").simulated();

        layout.setAtomicRoutes(false);

        Edge first = layout.getEdge("A", "B");

        int[] beforeTheEnd = { -1 };

        // ANOTHER TRAIN TAKES THE FIRST EDGE at the route's end, after this run gave it back and before its unlock.
        train.setCallback(Layout.CB_ROUTE_END, l ->
        {
            beforeTheEnd[0] = occupancy(first);

            first.setOccupied();
        });

        try
        {
            assertTrue(layout.executePath(TrackPlan.path(layout, "A", "B", "C", "D"), train, 30, null), "the dispatch did"
                + " not complete, so nothing here tests anything");
        }
        finally
        {
            // No way to remove a callback
            train.setCallback(Layout.CB_ROUTE_END, l -> { });
        }

        assertEquals(beforeTheEnd[0], 0, "precondition: the run had not given the first edge back by its end - an"
            + " unmeasured path gives back each edge as soon as it is passed - so there is no early release here");

        assertEquals(occupancy(first), 1, "the run's unlock gave back the first edge a second time: it had given it back"
            + " when its tail passed it, and the claim another train made since was taken away (GUI-A1, GUI2-C2)");

        assertTrue(layout.releasedBehind(train).isEmpty(), "the finished trip's record of its track was left behind");
    }

    private static int occupancy(Edge edge)
    {
        try
        {
            return (Integer) Reflect.get(Edge.class, edge, "occupancy");
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException("Edge has no occupancy count to read", e);
        }
    }

    /**
     * An edge is handed back at the sensor where the train's tail has passed it, not one sensor later: when the sensor
     * at the end of edge i answers, edge i-1 is behind the head by edge i less that square.  A-B-C-D, ten units an
     * edge: at C a five-unit and a ten-unit train are clear of A-B (`>=`); at B nothing is passed yet.
     *
     * MUTATION: count the head one sensor short again - `headSeenAt` set to where the edge just left ends, rather than
     * to where the edge just driven ends - and this fails.
     */
    @Test
    public void testAnEdgeIsHandedBackOnceTheTailHasPassedIt() throws Exception
    {
        for (int length : new int[] { 5, 10 })
        {
            List<Boolean> held = heldAtEachLeg(road(10, 10, 10), length);

            assertTrue(held.get(AT_B), "the first edge was handed back at B, where the head has only just finished it and"
                + " a " + length + "-unit train is still lying on it: " + held);

            assertFalse(held.get(AT_C), "at C the head is ten units past the end of A-B and a " + length + "-unit train is"
                + " clear of it, but A-B was still held - its turnout refused to every other route until the train"
                + " arrived.  The run counts the head one sensor short (GS-B3): " + held);
        }
    }

    /**
     * But a sensor's own square is not counted behind the head until the next sensor answers, since a release must
     * never be early.  A-B-C-D, ten units an edge, C's square the last 3 of B-C: at C a 7-unit train is clear of A-B,
     * an 8-unit train is not.
     *
     * MUTATION: credit the arriving square at once - `headSeenAt = pathRunTo` - and the 8-unit half fails.
     */
    @Test
    public void testASensorsOwnSquareIsNotCountedBehindTheHeadYet() throws Exception
    {
        List<Boolean> seven = heldAtEachLeg(roadWithCsSquareTheLastThree(aRoad(true)), 7);

        assertFalse(seven.get(AT_C), "at C a 7-unit train is 7 units past A-B - B-C up to C's square - and A-B was still"
            + " held (GS-B3): " + seven);

        List<Boolean> eight = heldAtEachLeg(roadWithCsSquareTheLastThree(aRoad(true)), 8);

        assertTrue(eight.get(AT_C), "at C A-B was handed back under an 8-unit train that may still lie a unit over it: C's"
            + " sensor says only that the head has entered C's square, and the run counted the square behind it"
            + " (GS-B3): " + eight);
    }

    /**
     * And never before the tail has passed it: not while any of the train still lies on the edge, and not on the
     * strength of a Point no sensor saw the head reach.  A-B-C-D, ten units an edge: an eleven-unit train at C holds
     * A-B; with no sensor at C even a five-unit train's A-B is held.  The control is the same path with nothing
     * measured, where the unmeasured escape hands A-B back at C.
     *
     * MUTATION: move `headSeenAt` at a Point with no sensor too (drop the `seenHere` test), and this fails.
     */
    @Test
    public void testAnEdgeIsNotHandedBackBeforeTheTailHasPassedIt() throws Exception
    {
        List<Boolean> eleven = heldAtEachLeg(road(10, 10, 10), 11);

        assertFalse(eleven.contains(false), "an eleven-unit train still lying one unit over A-B had it handed back - a"
            + " route may then throw a turnout under it: " + eleven);

        List<Boolean> unseen = heldAtEachLeg(measured(aRoad(false), 10, 10, 10), 5);

        assertFalse(unseen.contains(false), "A-B was handed back on the strength of C, which has no"
            + " sensor: the run passes C without waiting, the head was last seen at B, and a five-unit train may"
            + " still be lying over A-B (GS-B3): " + unseen);

        // CONTROL: the same shape with nothing measured, where the escape hands A-B back at C whatever the length
        List<Boolean> unmeasured = heldAtEachLeg(measured(aRoad(false), 0, 0, 0), 5);

        assertFalse(unmeasured.get(AT_C), "control: on a path with nothing measured A-B is handed back at C whatever the"
            + " train's length, and here it was not - so this harness cannot see a release where C has no sensor, and"
            + " the claims above prove nothing: " + unmeasured);
    }

    /** The legs of a run over A-B-C-D: setting off, then B, C and D. */
    private static final int SETTING_OFF = 0;
    private static final int AT_B = 1;
    private static final int AT_C = 2;

    /** A-B-C-D with a sensor at each but A, or at each but A and C, which a run then passes without waiting; no rails yet. */
    private static TrackPlan aRoad(boolean sensorAtC) throws Exception
    {
        model.clearAutoLayout();

        TrackPlan plan = TrackPlan.on(model.getAutoLayout(), model, 48601).unsensed("A").plain("B").stations("D");

        return sensorAtC ? plan.plain("C") : plan.unsensed("C");
    }

    private static TrackPlan measured(TrackPlan road, int ab, int bc, int cd) throws Exception
    {
        return road.rail("A", "B", ab).rail("B", "C", bc).rail("C", "D", cd);
    }

    /** A-B-C-D, a sensor at each but A and these lengths between them. */
    private static TrackPlan road(int ab, int bc, int cd) throws Exception
    {
        return measured(aRoad(true), ab, bc, cd);
    }

    /** Rails A-B, B-C and C-D of ten units each, C's own square the last 3 of B-C, as the builder records its places. */
    private static TrackPlan roadWithCsSquareTheLastThree(TrackPlan points) throws Exception
    {
        return points.rail("A", "B", 10).over("B", "C", null, "B-C", 7, "C", 3).rail("C", "D", 10);
    }

    /**
     * Runs a train of this length from A to D, and says for each leg whether the first edge's switch is still kept from
     * every other route (`getActiveAccs`).
     */
    private static List<Boolean> heldAtEachLeg(TrackPlan road, int length) throws Exception
    {
        Layout layout = road.stands(train, length, "A").simulated();

        layout.setAtomicRoutes(true);
        layout.getEdge("A", "B").addConfigCommand(behind.getName(), Accessory.accessorySetting.STRAIGHT);

        List<Boolean> held = new ArrayList<>();

        layout.setCallback("tail-clears-edges outcome probe", (edges, l, started) ->
        {
            if (Boolean.TRUE.equals(started)) held.add(layout.getActiveAccs().contains(behind));

            return null;
        });

        assertTrue(layout.executePath(TrackPlan.path(layout, "A", "B", "C", "D"), train, 30, null),
            "the dispatch did not complete, so nothing here tests anything (a train of " + length + ")");

        assertTrue(held.size() >= 4, "the run reported fewer than four legs - setting off, B, C and D - so there"
            + " was never a moment at C to read (a train of " + length + "): " + held);

        assertTrue(held.get(SETTING_OFF), "precondition: when the train sets off the path must own the first edge's"
            + " accessory, or there is nothing here to hand back: " + held);

        return held;
    }

    // ---------------------------------------------------------------- what a running train reads

    @DataProvider(name = "readByADrivingThread")
    public static Object[][] readByADrivingThread()
    {
        return new Object[][] {
            {"Atomic Routes", Layout.class, "atomicRoutes", "the gate writes it on the event thread while trains run, and"
                + " a train already driving need never see the write (RSA-C5)"},
            {"layout validity", Layout.class, "isValid", "GST-C1"},
            {"a locomotive's speed", Locomotive.class, "speed", "GST-C1"},
            {"its direction", Locomotive.class, "direction", "GST-C1"},
            {"its length", Locomotive.class, "trainLength", "GST-C1"},
            {"its reversibility", Locomotive.class, "reversible", "GST-C1"},
            {"a sensor's state", Feedback.class, "set", "GST-C1"},
        };
    }

    /**
     * The state a driving thread reads while the event thread or the network writes it is volatile.
     *
     * MUTATION: take `volatile` off any one, and this names it.
     */
    @Test(dataProvider = "readByADrivingThread")
    public void testTheStateADrivingThreadReadsIsVolatile(String what, Class<?> owner, String field, String why)
        throws Exception
    {
        assertTrue(Modifier.isVolatile(Reflect.field(owner, field).getModifiers()), owner.getSimpleName() + "." + field
            + " is not volatile, though a driving thread reads it while another writes it: " + why);
    }

    /**
     * The two doors that add to the graph take the layout's monitor, as the doors that take from it do: `createPoint`
     * and `createEdge` beside `deletePoint`, `deleteEdge`, `renamePoint` and `copyEdge`.
     *
     * MUTATION: take `synchronized` off either, and this names it.
     */
    @Test
    public void testTheDoorsThatAddToTheGraphTakeTheMonitor() throws Exception
    {
        for (Method door : new Method[] {Reflect.method(Layout.class, "createPoint", String.class, boolean.class, String.class),
            Reflect.method(Layout.class, "createEdge", String.class, String.class)})
        {
            assertTrue(Modifier.isSynchronized(door.getModifiers()), "Layout." + door.getName()
                + " does not take the layout's monitor, which the doors that take from the graph do (GST-C5)");
        }
    }

    // ---------------------------------------------------------------- a run whose sensors the claim reports

    /**
     * A train's length changed while it runs does not shorten what the run holds: the run reads the length once, when
     * dispatched; the same run with the length left at 4 is the control.
     *
     * MUTATION: let the run read the train's length at every sensor again, and this fails.
     */
    @Test
    public void testALengthChangedDuringARunDoesNotShortenWhatTheTrainHolds() throws Exception
    {
        assertEquals(heldPastTheSecondSensor(false), "held and refused", "precondition: with the length left at 4"
            + " the first rail was not held at the second sensor, so this fixture cannot tell a shortened hold from a"
            + " broken one");

        assertEquals(heldPastTheSecondSensor(true), "held and refused", "a train's length set to 0 while it ran"
            + " handed back the rail it was lying across at its next sensor, and a road over that rail's switch read"
            + " clear for another train (RSA-A1)");
    }

    /**
     * A 4-unit train over rails of 1, 1 and 4 units: after its first sensor its length is set to 0, or left alone, and
     * at its second the first rail is asked about.
     */
    private static String heldPastTheSecondSensor(boolean lengthCleared) throws Exception
    {
        TrackPlan road = measured(TrackPlan.on(model, 1741).stations("A", "D", "Y", "Z").plain("B", "C"), 1, 1, 4);

        return askedOnTheWay(road, 4, () ->
        {
            report(road, "B", true);
            Thread.sleep(700);
            report(road, "B", false);

            // THE MENU'S WRITE, as TrainControlUI.applyTrainLength made it while trains ran
            if (lengthCleared) train.setTrainLength(0);

            // Its second sensor: the head one unit past the end of the first rail, a 4-unit train still over it
            report(road, "C", true);
            Thread.sleep(700);
        });
    }

    /**
     * A sensor two Points in a row share is no proof the head has reached the second: its wait returns at once, so
     * crediting the head at the second Point's square handed the track behind back with the train still on it.  A
     * 5-unit train on A-B-C-D, C's square the last 3 of B-C, a road over A-B's switch: with the head only entering B's
     * square A-B is held and the road refused; B and C on their own sensors (the control) the same.
     *
     * MUTATION: credit a sensor that already read occupied when its wait began, and this fails.
     */
    @Test
    public void testASensorTwoPointsShareIsNotProofTheHeadReachedTheSecond() throws Exception
    {
        assertEquals(heldWithTheHeadEnteringB(TrackPlan.on(model, 1781).stations("A", "D", "Y", "Z").plain("B", "C")),
            "held and refused", "precondition: with B and C on their own"
            + " sensors the first rail was not held while the head was only entering B's square, so this fixture cannot tell"
            + " an early release from a broken one");

        assertEquals(heldWithTheHeadEnteringB(TrackPlan.on(model, 1791).stations("A", "D", "Y", "Z").plain("B")
            .onTheSensorOf("B", false, "C")), "held and refused", "B and C share one sensor, and with the head"
            + " only entering B's square the run handed back A-B - the whole 5-unit train still on it, and a road over its"
            + " switch clear for another train (RSA61-A1)");
    }

    /** A 5-unit train over these points, ten units a rail, its head on B's sensor, which stays occupied under it. */
    private static String heldWithTheHeadEnteringB(TrackPlan points) throws Exception
    {
        return askedOnTheWay(roadWithCsSquareTheLastThree(points), 5, () ->
        {
            report(points, "B", true);
            Thread.sleep(1500);
        });
    }

    /**
     * Sends a train of this length from A to D on a non-atomic railway beside a road Y-Z that shares A-B's metal, the
     * other leg of its switch.  Says "held and refused" where after `onTheWay` A-B is still held and the road refused.
     */
    private static String askedOnTheWay(TrackPlan road, int length, Components.Action onTheWay) throws Exception
    {
        Layout rail = road.rail("Y", "Z", 1).crossing("A", "B", "Y", "Z").stands(train, length, "A").layout();

        other.setTrainLength(1);

        // The claim reports the sensors itself, which a simulation would otherwise do (FR-267)
        rail.setSimulate(false);
        rail.setAtomicRoutes(false);
        rail.runs().makeCurrent();

        Thread driving = TrackRun.start(rail, TrackPlan.path(rail, "A", "B", "C", "D"), train, "driving " + train.getName());

        try
        {
            assertTrue(Settle.until(() -> train.getSpeed() == 20 && rail.getActiveLocomotives().containsKey(train), 10000),
                "precondition: the " + length + "-unit train was not dispatched: " + Layout.getLastError());

            onTheWay.run();

            boolean held = rail.getEdge("A", "B").isLockHeld(other);
            boolean refused = !rail.isPathClear(TrackPlan.path(rail, "Y", "Z"), other, false);

            return held && refused ? "held and refused" : "A-B held=" + held + ", the road refused=" + refused;
        }
        finally
        {
            // The rest of the way: off the sensors behind it, and at the last
            report(road, "B", false);
            report(road, "C", false);
            report(road, "D", true);

            driving.join(10000);

            train.setSpeed(0);
        }
    }

    /** What the sensor at a point reads. */
    private static void report(TrackPlan road, String point, boolean occupied)
    {
        model.setFeedbackState(road.layout().getPoint(point).getS88(), occupied);
    }
}
