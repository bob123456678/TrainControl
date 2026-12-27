package core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.DiagramMonitor;
import org.traincontrol.automationui.GraphReducer.ReducedEdge;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.ManualReversalPrompt;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.udp.CS2Message;
import support.LayoutSandbox;
import support.Reflect;
import support.Settle;
import support.TestStation;
import support.TrackPlan;
import support.Trips;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import static support.Settle.until;

/**
 * A train turned at the end of a journey is turned because the answer said so (Adam, MT-368).  The decision is
 * `Journeys.turnsOnArrival`, and this class asks it what it DOES, not what its source says.
 *
 * MUTATION: restore the `||` and the first claim fails; drop the `asksAbout` branch and it fails too; make the branch
 * answer `true` and the "keep direction" claim fails.
 *
 * @author Adam
 */
public class testTheArrivalHonoursTheAnswer
{
    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;

    /** The railway the claims about the rule itself ask; the rest build one of their own. */
    private static Layout layout;

    /** The class's own train. */
    private static Locomotive loc;

    /** The journey a claim sent off last, let go of after it. */
    private static Thread journey;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // BEFORE the model: `init` reads the machine-global layout preference and would otherwise open Adam's real
        // railway (OB-111).
        sandbox = LayoutSandbox.open();

        model = TestStation.simulated();

        loc = model.newMM2Locomotive("MT368 driver", 2209);

        // MT368_BLOCK is a square as the builder really emits one: a turning copy and a plain copy the same approach
        // reaches, and a second plain copy for the other arrival side.  With one plain copy, "not a turning copy" and
        // "the copy this approach reaches" are the same Point and a claim cannot tell the rule from the accident.  The
        // arriving edge knows which side it comes in by: a hand-built Point has no compass geometry to fall back on,
        // and without a side the tail has nothing to carry over.
        layout = TrackPlan.on(model, 2210).stations("MT368_MAY", "MT368_TERMINUS", "MT368_PLAIN", "MT368_ARRIVE",
                "MT368_OTHERAPPROACH")
            .square("MT368_BLOCK", "MT368_TURNCOPY", "MT368_PLAINCOPY", "MT368_OTHERWAY")
            .rail("MT368_ARRIVE", "MT368_TURNCOPY", 0, "W").rail("MT368_ARRIVE", "MT368_PLAINCOPY")
            .rail("MT368_OTHERAPPROACH", "MT368_OTHERWAY").layout();

        // A MAY-TURN SQUARE AS THE BUILDER EMITS ONE: the turning copy carries the terminus flag, which is the whole of
        // the confusion.
        for (String turning : new String[] {"MT368_MAY", "MT368_TERMINUS", "MT368_TURNCOPY"})
        {
            layout.getPoint(turning).setTerminus(true);
        }

        handDriven(layout);
    }

    /** A standing train two units long that can reverse. */
    @BeforeMethod
    public void theTrainAsEachClaimStarts()
    {
        loc.setSpeed(0);
        loc.setTrainLength(2);
        loc.setReversible(true);
    }

    /**
     * Ends a journey a failed claim left waiting on its sensor, and makes the class's railway current again: a claim that
     * builds a railway of its own retires every other one.
     */
    @AfterMethod(alwaysRun = true)
    public void endTheJourney() throws Exception
    {
        if (journey != null)
        {
            journey.interrupt();
            journey.join(5000);
        }

        journey = null;

        if (layout != null) layout.runs().makeCurrent();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (loc != null) model.deleteLoc(loc.getName());

        if (sandbox != null) sandbox.close();
    }

    /** The railway in use, with no pauses, and the claim playing its sensors, which a simulation would do (FR-267). */
    private static Layout handDriven(Layout rail) throws Exception
    {
        rail.setSimulate(false);
        Settle.simulate(rail);
        rail.runs().makeCurrent();

        return rail;
    }

    /**
     * Stands the train at the first of these points and sends it to the last with this answer, on a thread of its own;
     * back once it moves, waiting for the sensor of the point after.
     */
    private static void send(Layout rail, Layout.ReversalPolicy answer, String... way)
    {
        List<Edge> path = TrackPlan.path(rail, way);

        path.get(0).getStart().setLocomotive(loc);

        journey = new Thread(() -> rail.journeys().executePath(path, loc, 30, null, answer), "sent by the claim");

        journey.setDaemon(true);
        journey.start();

        assertTrue(until(() -> isUnderWay(rail), 15000), "precondition: the train was not sent over "
            + String.join(", ", way) + ": " + Layout.getLastError());
    }

    private static boolean isUnderWay(Layout rail)
    {
        return loc.getSpeed() > 0 && rail.getActiveLocomotives().containsKey(loc);
    }

    /** Plays the point's sensor for the train on its way there, and waits for its journey to end. */
    private static void arrives(Point at)
    {
        model.setFeedbackState(at.getS88(), true);

        assertTrue(until(() -> !journey.isAlive(), 30000), "precondition: the journey did not end after the sensor of "
            + at.getName() + " went on");

        model.setFeedbackState(at.getS88(), false);
    }

    /** "Keep direction" at a may-turn square keeps the direction. */
    @Test
    public void testKeepDirectionIsHonouredAtAMayTurnSquare() throws Exception
    {
        Point may = layout.getPoint("MT368_MAY");

        assertTrue(may.isTerminus(),
            "precondition: the fixture's may-turn square does not carry the terminus flag, so it is"
            + " not the case MT-368 is about - the flag is the whole confusion");

        assertFalse(layout.journeys().turnsOnArrival(may, loc, Trips.answering(false, may)),
            "the operator said KEEP DIRECTION at a square trains may turn at, and the train was turned"
            + " anyway. Adam, MT-368: \"I said yes, but it still got reversed... 'no' also reverses"
            + " it, so it is just always getting reversed\". The arrival read"
            + " `arrived.isTerminus() || shouldReverseAt(...)`, and the turning copy of a may-turn"
            + " square carries terminus:true - so the answer was never read");
    }

    /**
     * A train that declines the turn is not left standing on the copy that expected it to turn: the path offered to a
     * may-turn square routinely ends on the TURNING copy (`StationIndex.distinctDestinations`).  The mirror case, a
     * train that DOES turn, is re-stood by `SetupTrains.faceTheWayItCameIn`.  Driven through `executePath`, so the
     * call site is covered.
     */
    @Test
    public void testDecliningTheTurnDoesNotLeaveItOnTheTurningCopy() throws Exception
    {
        Point turning = layout.getPoint("MT368_TURNCOPY");
        Point plain = layout.getPoint("MT368_PLAINCOPY");

        assertTrue(turning.isSamePlaceAs(plain),
            "precondition: the fixture's two copies are not one square, so there is nothing for the"
            + " train to be re-stood on and this claim cannot fail");

        assertTrue(turning.isTerminus(),
            "precondition: the turning copy does not carry the terminus flag, so it is not the case"
            + " PRW-A1 is about");

        assertFalse(plain.isTerminus(),
            "precondition: the plain copy carries the terminus flag too, so the two are"
            + " indistinguishable and nothing below could pick between them");

        send(layout, Trips.answering(false, turning), "MT368_ARRIVE", "MT368_TURNCOPY");

        // On its way the railway already knows the copy it will stand on (OB-314), not the turning copy its path ends on.
        Point expected = layout.standingTrains().copyItWillStandOn(loc);

        assertSame(expected, plain, "on its way, the railway says the train will stand on " + expected + " - the copy its"
            + " path ends on - though KEEP DIRECTION puts it on the plain copy (OB-314)");

        arrives(turning);

        assertTrue(plain.getCurrentLocomotive() == loc,
            "the operator said KEEP DIRECTION, the train was correctly not turned, and it was left"
            + " standing on " + (turning.getCurrentLocomotive() == loc
                ? "the TURNING copy" : "neither copy")
            + " of that square. The turning copy faces the way a train that HAS turned points, so the"
            + " graph now disagrees with the train by 180 degrees, and the next dispatch reads that"
            + " copy's outgoing edges - the ones for a train pointing the other way. A train that"
            + " turns is re-stood by faceTheWayItCameIn; one that declines had no such repair.");
    }

    /**
     * It is stood on the copy ITS OWN approach reaches, not merely one that is not a turning copy; asserted in the same
     * arrival as the claim above.
     */
    @Test(dependsOnMethods = "testDecliningTheTurnDoesNotLeaveItOnTheTurningCopy")
    public void testItIsStoodOnTheCopyItsOwnApproachReaches()
    {
        Point other = layout.getPoint("MT368_OTHERWAY");

        assertTrue(other.isSamePlaceAs(layout.getPoint("MT368_PLAINCOPY")),
            "precondition: the second plain copy is not the same square, so it was never a candidate"
            + " and this claim cannot fail");

        assertFalse(other.isTerminus() || other.isReversing(),
            "precondition: the second copy is a turning copy, so the flags alone would have excluded"
            + " it and the approach test is not what is being checked");

        assertTrue(other.getCurrentLocomotive() != loc,
            "the train came in by MT368_ARRIVE and was stood on MT368_OTHERWAY, which is the copy of"
            + " that square belonging to the OTHER arrival side. Not a turning copy, and not one this"
            + " train could have driven onto either - the sibling has to be chosen by the approach,"
            + " not by the flags alone");
    }

    /**
     * And its tail comes with it, so the track behind stays blocked: `Point.setLocomotive` clears `arrivedFrom` on
     * every change of occupant, so the side is carried over by hand, as `SetupTrains.moveOntoFacingCopy` does.
     */
    @Test(dependsOnMethods = "testDecliningTheTurnDoesNotLeaveItOnTheTurningCopy")
    public void testTheTailComesWithIt()
    {
        Point plain = layout.getPoint("MT368_PLAINCOPY");

        assertEquals(plain.getCurrentLocomotive(), loc,
            "precondition: the train is not on the plain copy, so there is no tail to check");

        assertEquals(plain.getArrivedFrom(), "W",
            "the train was re-stood on " + plain.getName() + " and arrived from "
            + plain.getArrivedFrom() + " rather than from W, which is the side the arriving edge"
            + " carries. Which side a train came in by is what the tail walk reads to block the track"
            + " behind it, and setLocomotive clears it on every change of occupant - so a re-stand"
            + " that does not carry it over leaves the switch this train is lying across free for the"
            + " next route.");
    }

    /**
     * And the route it drove comes with it, so its tail follows that route past a junction (*"Follow its last route"*,
     * MT-335): it is read before the move, which clears it.
     */
    @Test(dependsOnMethods = "testDecliningTheTurnDoesNotLeaveItOnTheTurningCopy")
    public void testTheRouteComesWithIt()
    {
        Point plain = layout.getPoint("MT368_PLAINCOPY");

        assertEquals(plain.getCurrentLocomotive(), loc,
            "precondition: the train is not on the plain copy, so there is no route to check");

        List<Edge> along = plain.getArrivedAlong();

        assertNotNull(along,
            "the train was driven to the may-turn square, declined the turn, and was re-stood on "
            + plain.getName() + " WITHOUT the route it drove - so its tail stops at the first junction"
            + " behind it instead of following the road it came in on. Adam, MT-335: \"Follow its last"
            + " route\" (TDR-B1)");

        assertTrue(!along.isEmpty() && along.get(along.size() - 1).getEnd().isSamePlaceAs(plain),
            "the route carried onto " + plain.getName() + " does not end at that square: " + along);
    }

    /**
     * A train that cannot reverse is not turned at a square where turning is optional (MT-368); a COMPULSORY turn is
     * untouched (MT-245).
     */
    @Test
    public void testATrainThatCannotReverseIsNotTurnedWhereItNeedNot()
    {
        Point may = layout.getPoint("MT368_TURNCOPY");

        loc.setReversible(false);

        assertFalse(layout.journeys().turnsOnArrival(may, loc,
            ManualReversalPrompt.KEEP_DIRECTION),
            "a locomotive that cannot reverse arrived at a square where turning is OPTIONAL - it"
            + " has a plain copy of its own - and was turned anyway. Adam, MT-368: \"I get the"
            + " prompt, but I shouldn't because the train is not reversible.\" KEEP_DIRECTION's"
            + " asksAbout answers false, so the policy branch is skipped and the terminus flag on"
            + " the turning copy decides - which is the flag a may-turn square shares with a real"
            + " terminus.");

        assertFalse(layout.journeys().turnsOnArrival(may, loc, Trips.answering(true, may)),
            "the same train was turned because a POLICY said to. It cannot run backwards; that is"
            + " not a preference anybody may overrule at a square it can simply drive through.");

        // A plan is not an operator: `ALWAYS_REVERSE` is what `executePath`'s four-argument form hands in
        // (autonomy, the staging planner), and declining the turn there would abandon Return Home half-staged.
        assertTrue(layout.journeys().turnsOnArrival(may, loc, Layout.ALWAYS_REVERSE),
            "a plan said turn here and the train was not turned, because it cannot reverse. That"
            + " rule is for the hand-driven doors: ALWAYS_REVERSE is a plan speaking, and it has"
            + " already routed the next leg from the copy it expects the train to be on.");

        // No policy at all is read as the railway deciding, not a door asking: the fence reads `reversals != null
        // && reversals != ALWAYS_REVERSE`, and `shouldReverseAt` reads null the same way. Nothing in `src/` hands
        // in null today, so this pins the reading, not a live path.
        //
        // MUTATION: deleting `reversals != null &&` fails this claim.
        assertTrue(layout.journeys().turnsOnArrival(may, loc, null),
            "with no reversal policy at all, a train that cannot reverse was NOT turned at a"
            + " may-turn square. Null means no caller has an opinion, and the railway then"
            + " decides - the same answer ALWAYS_REVERSE gets. Reading it as \"a door that said"
            + " no\" would apply the hand-driven rule to callers that never asked anybody, and"
            + " would strand a plan the way SEV-B2 did.");
    }

    /**
     * And it still backs into a compulsory terminus, which is how it gets there at all (MT-245, and
     * `testATrainThatCannotReverseMayBackIntoATerminus`).
     */
    @Test
    public void testItStillBacksIntoACompulsoryTerminus()
    {
        Point terminus = layout.getPoint("MT368_TERMINUS");

        loc.setReversible(false);

        assertTrue(layout.journeys().turnsOnArrival(terminus, loc,
            ManualReversalPrompt.KEEP_DIRECTION),
            "a locomotive that cannot reverse arrived at a compulsory terminus and was NOT turned."
            + " Backing in is how it gets there - the reversal is part of the journey rather than"
            + " a preference - so the rule that spares it at a may-turn square must not reach"
            + " here. hasAWayThrough is what separates the two.");
    }

    /** And "turn around" at the same square turns it, so the answer is read in both directions. */
    @Test
    public void testTurnRoundIsHonouredAtTheSameSquare() throws Exception
    {
        Point may = layout.getPoint("MT368_MAY");

        assertTrue(layout.journeys().turnsOnArrival(may, loc, Trips.answering(true, may)),
            "the operator said TURN AROUND at a square trains may turn at and the train was not"
            + " turned, so the answer is ignored in both directions rather than honoured");
    }

    /**
     * The control: a compulsory terminus still turns whatever is said, since `asksAbout` is the reversible squares
     * MINUS the compulsory ones (MT-245).
     */
    @Test
    public void testACompulsoryTerminusStillTurns() throws Exception
    {
        Point terminus = layout.getPoint("MT368_TERMINUS");

        Point may = layout.getPoint("MT368_MAY");

        assertTrue(layout.journeys().turnsOnArrival(terminus, loc, Trips.answering(false, may)),
            "a train arriving at a real terminus was not turned, so it can never leave again. The"
            + " door does not ask about a compulsory turn, and MT-245 turns on that: \"a train that"
            + " cannot reverse may back into a terminus\"");
    }

    /** And an ordinary destination is not turned at all. */
    @Test
    public void testAnOrdinaryDestinationIsNotTurned() throws Exception
    {
        Point plain = layout.getPoint("MT368_PLAIN");

        Point may = layout.getPoint("MT368_MAY");

        assertFalse(layout.journeys().turnsOnArrival(plain, loc, Trips.answering(true, may)),
            "an ordinary through platform turned the train round. Nothing about it says to: it is not"
            + " a terminus, it does not reverse, and the door was not asked about it");
    }

    /** And autonomy, which hands over no policy, still turns where the flag says. */
    @Test
    public void testAutonomyStillTurnsAtATerminus() throws Exception
    {
        assertTrue(layout.journeys().turnsOnArrival(layout.getPoint("MT368_TERMINUS"), loc, null),
            "autonomy no longer turns a train at a terminus, so a run would leave one facing the"
            + " buffers");

        assertFalse(layout.journeys().turnsOnArrival(layout.getPoint("MT368_PLAIN"), loc, null),
            "autonomy turns a train at an ordinary platform");
    }

    /**
     * A train arriving on a railway retired on its way is not turned: Unload could land between the milestones' last
     * check and the turn.  The railway is retired from the arrival's own callback.
     *
     * MUTATION: turn a train at its destination without asking whether its railway is still the current one, and this
     * fails.
     */
    @Test
    public void testATrainArrivingOnARailwayRetiredOnTheWayIsNotTurned() throws Exception
    {
        Layout rail = TrackPlan.on(model, 2218).stations("RLV12_FROM", "RLV12_END").line("RLV12_FROM", "RLV12_END").layout();

        Point end = rail.getPoint("RLV12_END");

        end.setTerminus(true);

        handDriven(rail);

        assertTrue(rail.journeys().turnsOnArrival(end, loc, null), "precondition: a train arriving at the terminus is not turned");

        boolean forward = loc.goingForward();

        AtomicBoolean retired = new AtomicBoolean();

        // Retired from the arrival's callback, after the last milestone's check and before the turn.
        rail.setCallback("rlv12-retire", (edges, train, underWay) ->
        {
            List<Point> reached = rail.getReachedMilestones(train);

            if (Boolean.TRUE.equals(underWay) && train == loc && reached != null && reached.contains(end))
            {
                try
                {
                    Reflect.set(Layout.class, rail, "version", (Integer) Reflect.get(Layout.class, rail, "version") - 1000);
                    retired.set(true);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            }

            return null;
        });

        send(rail, Layout.ALWAYS_REVERSE, "RLV12_FROM", "RLV12_END");

        arrives(end);

        assertTrue(retired.get(), "precondition: the arrival's callback never retired the"
            + " railway, so this claim tested nothing");

        assertEquals(loc.goingForward(), forward, "a train arriving at a terminus on a railway retired on its way was"
            + " turned - after Unload wrote where it stood and which way it faced (RLV12-C5)");

        assertEquals(rail.journeys().turnedOnArrivalAt(loc.getName()), null, "a turn on a retired railway was recorded as owed"
            + " (RLV12-C5)");
    }

    /**
     * A train that kept its direction is stood on the plain copy without the square ever reading empty (the platform's
     * exit-guard signal would be commanded GREEN then RED over the standing train).
     *
     * MUTATION: take the train off the turning copy before putting it on the plain one, and this fails.
     */
    @Test
    public void testTheReStandNeverShowsTheSquareEmpty() throws Exception
    {
        String guard = model.newSignal(293, Accessory.accessoryDecoderType.MM2, false).getName();

        // The side the train comes in by, as the builder records it, so the arrival has one to carry across
        Layout rail = aMayTurnSquare(TrackPlan.on(model, 1961).stations("RSMS").square("RSM", "RSMT", "RSMP")
            .rail("RSMS", "RSMT", 0, "W").rail("RSMS", "RSMP"), "RSMT");

        Point turning = rail.getPoint("RSMT");
        Point plain = rail.getPoint("RSMP");

        turning.setProtectingSignal(guard);
        plain.setProtectingSignal(guard);

        final AtomicBoolean arriving = new AtomicBoolean(false);
        final List<String> atTheArrival = Collections.synchronizedList(new ArrayList<>());

        // Every signal command sent once the train reaches its sensor, with who stands on the square as it goes out
        model.setSentMessageObserver(m ->
        {
            if (!arriving.get() || m == null || m.getCommand() == null
                || m.getCommand() != CS2Message.CMD_ACC_SWITCH) return;

            byte[] data = m.getData();

            atTheArrival.add((data != null && data.length > 4 && data[4] == 0 ? "RED" : "GREEN") + " with "
                + (turning.getCurrentLocomotive() == null ? "nobody" : "the train") + " on the turning copy and "
                + (plain.getCurrentLocomotive() == null ? "nobody" : "the train") + " on the plain one");
        });

        try
        {
            send(rail, Trips.answering(false, turning), "RSMS", "RSMT");

            // It arrives, and is stood on the plain copy
            arriving.set(true);

            arrives(turning);

            assertEquals(plain.getCurrentLocomotive(), loc, "precondition: the train was not stood on the plain copy, so"
                + " the re-stand never ran");

            assertFalse(atTheArrival.stream().anyMatch(command -> command.startsWith("GREEN")), "the re-stand commanded"
                + " the platform's exit guard GREEN over the standing train, the square reading empty for a moment"
                + " (RSA-C3): " + atTheArrival);

            assertEquals(plain.getArrivedFrom(), "W", "the plain copy was given the train without the side it came in by,"
                + " so its tail is nowhere (RSA-C3)");
        }
        finally
        {
            model.setSentMessageObserver(null);
        }
    }

    /**
     * A train sent by hand to a may-turn square and told to keep its direction is drawn facing the way it will stand
     * from the moment it stops (MT-701, OB-314, OB-317).
     *
     * MUTATION: take the copy it will stand on out of `DiagramMonitor.markTrain`, and this fails.
     */
    @Test
    public void testTheIconFacesTheWayTheTrainWillStand() throws Exception
    {
        Layout rail = aMayTurnSquare(TrackPlan.on(model, 1971).stations("ICFS").square("ICF", "ICFT", "ICFP")
            .rail("ICFS", "ICFT", 0, "W").rail("ICFS", "ICFP"), "ICFT");

        Point turning = rail.getPoint("ICFT");
        Point plain = rail.getPoint("ICFP");

        // The diagram: the start on one square, both copies of the destination on another - the turning copy facing back
        // the way trains come in, the plain one onward
        TileKey square = new TileKey("main", 5, 1);

        Map<String, TileKey> tiles = new LinkedHashMap<>();

        tiles.put("ICFS", new TileKey("main", 1, 1));
        tiles.put("ICFT", square);
        tiles.put("ICFP", square);

        Map<String, Side> facings = new LinkedHashMap<>();

        facings.put("ICFS", Side.E);
        facings.put("ICFT", Side.W);
        facings.put("ICFP", Side.E);

        DiagramMonitor monitor = new DiagramMonitor(() -> rail, new LinkedHashMap<String, ReducedEdge>(), tiles,
            overlays -> { });

        monitor.setFacings(facings);

        // THE ROUTE'S END HELD OPEN, the train stopped on the turning copy
        final CountDownLatch atTheEnd = new CountDownLatch(1);
        final CountDownLatch letGo = new CountDownLatch(1);

        try
        {
            loc.setCallback(Layout.CB_ROUTE_END, l ->
            {
                atTheEnd.countDown();

                try
                {
                    letGo.await(10, TimeUnit.SECONDS);
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
            });

            send(rail, Trips.answering(false, turning), "ICFS", "ICFT");

            model.setFeedbackState(turning.getS88(), true);

            assertTrue(atTheEnd.await(10, TimeUnit.SECONDS), "precondition: the run never reached its"
                + " end");

            assertEquals(turning.getCurrentLocomotive(), loc, "precondition: the train is not on the turning copy while its"
                + " run ends, so there is nothing here to draw the wrong way");

            assertEquals(loc.getSpeed(), 0, "precondition: the train has not stopped");

            monitor.refresh();

            TileOverlay stopped = monitor.getPublished().get(square);

            assertTrue(stopped != null && stopped.hasTrain() && stopped.isParked(), "precondition: the stopped train is"
                + " not drawn standing on its square: " + monitor.getPublished());

            assertEquals(stopped.getFacing(), Side.E, "the stopped train's icon"
                + " faces the turning copy's way while its run ends, though it kept its direction and the arrow says the"
                + " plain copy's (Adam, 2026-10-07, on MT-701)");

            // AND ONCE IT IS STOOD ON THE PLAIN COPY: the same way, no flip
            letGo.countDown();

            arrives(turning);

            assertEquals(plain.getCurrentLocomotive(), loc, "precondition: the train was not stood on the plain copy");

            monitor.refresh();

            TileOverlay standing = monitor.getPublished().get(square);

            assertTrue(standing != null && standing.isParked(), "the standing train is not drawn: "
                + monitor.getPublished());

            assertEquals(standing.getFacing(), Side.E, "the train stood on the"
                + " plain copy faces the other way");
        }
        finally
        {
            letGo.countDown();

            // No way to remove a callback: it is put down as one that does nothing
            loc.setCallback(Layout.CB_ROUTE_END, l -> { });
        }
    }

    /**
     * A train told to keep its direction at a square it may turn at is turned all the same where no copy of that square
     * faces on from the way it came (MT-245): a compulsory turn in all but its flag.  Two shapes: no other copy at all,
     * and a plain copy the train's approach cannot reach.
     *
     * MUTATION: take the compulsory turn out of `Journeys.turnsOnArrival`, and this fails.
     */
    @Test
    public void testKeepingTheDirectionWhereNoCopyFacesOnStillTurnsTheTrain() throws Exception
    {
        // THE END OF A LINE, one copy and that the turning one; and a square whose PLAIN COPY is only for trains from the
        // other way
        Layout rail = aMayTurnSquare(TrackPlan.on(model, 1981).stations("NCF1S").square("NCF1", "NCF1T")
            .rail("NCF1S", "NCF1T", 0, "W").stations("NCF2S").square("NCF2", "NCF2T", "NCF2P").stations("NCF2Q")
            .rail("NCF2S", "NCF2T", 0, "W").rail("NCF2Q", "NCF2P", 0, "E"), "NCF1T", "NCF2T");

        assertTurnedKeeping(rail, "NCF1S", "NCF1T", "the end of a line marked may");

        assertTurnedKeeping(rail, "NCF2S", "NCF2T", "a may-turn square whose plain copy this approach cannot reach");

        loc.setReversible(false);

        assertTurnedKeeping(rail, "NCF2S", "NCF2T", "the same, with a train that cannot reverse");
    }

    /** Sends a train with the answer keep, asked about the destination, and asserts it was turned there. */
    private static void assertTurnedKeeping(Layout rail, String from, String to, String shape)
    {
        Point end = rail.getPoint(to);

        boolean forward = loc.goingForward();

        send(rail, Trips.answering(false, end), from, to);

        arrives(end);

        assertEquals(end.getCurrentLocomotive(), loc, "precondition (" + shape + "): the train is not on the copy it was"
            + " sent to");

        assertEquals(loc.goingForward(), !forward, shape + ": the train was kept facing on where no copy of the square faces"
            + " on from its approach, so it stands on the copy facing back out with its decoder still driving it forward,"
            + " and its next journey drives it into the end of the line (RSA49-A1)");
    }

    /**
     * The operator is not asked about a destination where no copy faces on from the train's approach, and still is
     * where one does.  Asked of `ManualReversalPrompt.destinationAskedAbout`, because asking puts up a modal dialog.
     *
     * MUTATION: ask about such a destination again, and this fails.
     */
    @Test
    public void testNobodyIsAskedWhereTheAnswerCouldNotBeHonoured() throws Exception
    {
        Layout rail = aMayTurnSquare(TrackPlan.on(model, 1991).stations("NAS").square("NA", "NAT", "NAP").stations("NAQ")
            .rail("NAS", "NAT").rail("NAQ", "NAT").rail("NAQ", "NAP"), "NAT");

        // The setup's answer: every square is one the operator may be asked about
        final Layout.ReversalPolicy everywhere = new Layout.ReversalPolicy()
        {
            @Override
            public boolean shouldReverse(Locomotive train, Point at)
            {
                return false;
            }

            @Override
            public boolean asksAbout(Point at)
            {
                return at != null;
            }
        };

        assertEquals(ManualReversalPrompt.destinationAskedAbout(everywhere, rail,
            TrackPlan.path(rail, "NAS", "NAT")), null, "the operator is asked whether to keep the"
            + " direction at a square no copy of which faces on from the train's approach - an answer the arrival cannot"
            + " honour (RSA49-A1)");

        assertEquals(ManualReversalPrompt.destinationAskedAbout(everywhere, rail,
            TrackPlan.path(rail, "NAQ", "NAT")), rail.getPoint("NAT"), "the operator is no longer asked"
            + " at a may-turn square whose plain copy the train's approach reaches");

        assertTrue(rail.journeys().noCopyFacesOnFrom(rail.getPoint("NAT"), rail.getPoint("NAS")), "a turning copy with no plain copy"
            + " this approach reaches was not found to have none");

        assertFalse(rail.journeys().noCopyFacesOnFrom(rail.getPoint("NAT"), rail.getPoint("NAQ")), "a turning copy whose plain copy"
            + " this approach reaches was found to have none");

        assertFalse(rail.journeys().noCopyFacesOnFrom(rail.getPoint("NAP"), rail.getPoint("NAQ")), "a plain copy was found to be one"
            + " nothing faces on from");
    }

    /**
     * A timetable recorded by hand through a may-turn square plays back what was decided there: the entry keeps the
     * answer the arrival was given, so playback does not turn a train the recording did not.
     *
     * MUTATION: record no answer, or play every entry back as autonomy again, and this fails.
     */
    @Test
    public void testATimetableRecordedByHandPlaysBackTheAnswer() throws Exception
    {
        Layout rail = aMayTurnSquare(TrackPlan.on(model, 2001).stations("TBS").square("TB", "TBT", "TBP").stations("TBC")
            .rail("TBS", "TBT", 0, "W").line("TBS", "TBP", "TBC"), "TBT");

        Point turning = rail.getPoint("TBT");
        Point plain = rail.getPoint("TBP");
        Point onward = rail.getPoint("TBC");

        final long stuckWas = Layout.TIMETABLE_STUCK_MS;

        try
        {
            // Playback drives an entry at the train's preferred speed, and one with none is skipped
            loc.setPreferredSpeed(30);

            boolean forward = loc.goingForward();

            // RECORDED BY HAND: kept at the turning copy and stood on the plain one, then on from there
            rail.setTimetableCapture(true);

            send(rail, Trips.answering(false, turning), "TBS", "TBT");

            arrives(turning);

            assertEquals(plain.getCurrentLocomotive(), loc, "precondition: the kept train was not stood on the plain copy");

            send(rail, ManualReversalPrompt.KEEP_DIRECTION, "TBP", "TBC");

            arrives(onward);

            assertEquals(onward.getCurrentLocomotive(), loc, "precondition: the second send did not arrive");

            rail.setTimetableCapture(false);

            assertEquals(rail.getTimetable().size(), 2, "precondition: the two sends were not recorded: "
                + rail.getTimetable());

            assertEquals(rail.getTimetable().get(0).getTurnAtTheEnd(), Boolean.FALSE, "the first entry does not keep the"
                + " answer its arrival was given, so playback cannot give it again (RSA49-B1)");

            // AND IT IS SAVED WITH IT: the timetable is written to the configuration and read back at the next start
            assertEquals(TimetablePath.fromJSON(rail.getTimetable().get(0).toJSON().toString(),
                model, rail).getTurnAtTheEnd(), Boolean.FALSE, "the answer is lost when the timetable is saved and read"
                + " back (RSA49-B1)");

            // BACK TO THE START, facing as it did when the recording began, and played back
            loc.setSpeed(0);

            rail.getPoint("TBS").setLocomotive(loc);

            if (loc.goingForward() != forward) loc.switchDirection();

            for (TimetablePath entry : rail.getTimetable())
            {
                entry.setSecondsToNext(0);
                entry.setExecutionTime(0);
            }

            Layout.TIMETABLE_STUCK_MS = 8000;

            Thread runner = new Thread(rail::executeTimetable, "recorded-answer-playback");

            runner.setDaemon(true);
            runner.start();

            // THE FIRST ENTRY: to the square, and kept as recorded
            assertTrue(until(() -> isUnderWay(rail), 10000),
                "precondition: the first entry did not start: " + Layout.getLastError());

            model.setFeedbackState(turning.getS88(), true);

            assertTrue(until(() -> plain.getCurrentLocomotive() == loc || (turning.getCurrentLocomotive() == loc
                && !rail.getActiveLocomotives().containsKey(loc)), 15000), "precondition: the first entry did not end");

            model.setFeedbackState(turning.getS88(), false);

            assertEquals(loc.goingForward(), forward, "playback turned the train where the recording kept its direction"
                + " (RSA49-B1)");

            assertEquals(plain.getCurrentLocomotive(), loc, "playback left the train on the turning copy, where the recording"
                + " had it stood on the plain one, so the next entry cannot start (RSA49-B1)");

            // THE SECOND ENTRY, from the plain copy, as recorded
            assertTrue(until(() -> isUnderWay(rail), 10000),
                "the second entry, recorded from the plain copy, never started (RSA49-B1): " + Layout.getLastError());

            model.setFeedbackState(onward.getS88(), true);

            assertTrue(until(() -> onward.getCurrentLocomotive() == loc && !rail.getActiveLocomotives().containsKey(loc),
                15000), "the second entry did not arrive");
        }
        finally
        {
            Layout.TIMETABLE_STUCK_MS = stuckWas;

            rail.stopLocomotives();
        }
    }

    /**
     * A train that cannot reverse is not offered by hand the turning copy of a may-turn square when no way into that
     * copy has a copy facing on (MT-367): the rule is asked of the copy's ways in, not of the square alone.
     *
     * MUTATION: ask the square alone again, and this fails.
     */
    @Test
    public void testATrainThatCannotReverseIsNotOfferedATurnItCannotAvoid() throws Exception
    {
        Layout rail = aMayTurnSquare(TrackPlan.on(model, 2011).stations("NOS").square("NO", "NOT", "NOP").stations("NOQ")
            .rail("NOS", "NOT").rail("NOQ", "NOP"), "NOT");

        loc.setReversible(false);

        assertTrue(rail.explanations().hasAWayThrough(rail.getPoint("NOT")), "precondition: the square has no way through, so the"
            + " square's own rule would bar it and this asks nothing new");

        assertFalse(rail.isOfferableToOperator(rail.getPoint("NOT"), loc), "a train that cannot reverse is offered the"
            + " turning copy of a may-turn square whose only way in has no copy facing on - it would be turned there"
            + " and leave backwards (RSA49-A1, MT-367)");

        assertTrue(rail.isOfferableToOperator(rail.getPoint("NOP"), loc), "the plain copy, which it can drive through,"
            + " is not offered to it");

        loc.setReversible(true);

        assertTrue(rail.isOfferableToOperator(rail.getPoint("NOT"), loc), "a train that can reverse is not offered it");
    }

    /** The plan's railway, hand driven, these of its points turning copies of their squares: a terminus each. */
    private static Layout aMayTurnSquare(TrackPlan plan, String... turning) throws Exception
    {
        for (String copy : turning) plan.layout().getPoint(copy).setTerminus(true);

        return handDriven(plan.layout());
    }
}
