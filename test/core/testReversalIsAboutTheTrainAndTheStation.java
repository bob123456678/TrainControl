package core;

import java.util.Map;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Journeys;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.LayoutExplanations;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.Reflect;
import support.Scenario;
import support.StandingTrain;
import support.TrackPlan;
import support.Trips;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;

/**
 * Reversal where the locomotive is the subject (OB-456).  The reversible flag gates terminus behavior only: a
 * reversible train may turn at a square the setup lets trains turn at and is then offered, and sent on out the other
 * end; one the setup does not let turn is not turned whatever it can do; a train that cannot reverse is neither offered
 * nor turned at such a square; the copy a turned train stands on is the one the station allows; and `flipFacing`
 * follows the train's real direction whether or not it is reversible, since reversing points are for every locomotive.
 *
 * MUTATION: ignore `isReversible` in `LayoutExplanations.autonomyMayEndAt` and the offering claim fails; take the turn rule's
 * `!loc.isReversible()` out of `turnsOnArrival` and the non-reversible claim fails; swap the two ranks in
 * `copyAfterTheTurn` and the copy claim fails; make `flipFacing` decline the probe and the flip claim fails.
 */
public class testReversalIsAboutTheTrainAndTheStation
{
    private static final String PROBE = "reversal probe";

    private static Scenario scenario;
    private static MarklinControlStation model;

    /** This class's own; each claim says whether it can reverse. */
    private static Locomotive loc;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = Scenario.openSimulated("live-snapshot");

        model = scenario.getModel();

        model.stop();

        loc = scenario.newTrain(PROBE, 2397);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    private static boolean mayEndAt(Layout rail, Point end)
    {
        return Reflect.<Boolean>call(LayoutExplanations.class, rail.explanations(), "autonomyMayEndAt", end, loc);
    }

    /**
     * A reversible train is offered the turning copy of a square whose only copy is the turning one, and autonomy may
     * send it there because a road leads out the other end; one that cannot reverse is offered neither.  A turning copy
     * with no road out is no place to send even a reversible train.
     *
     * MUTATION: ignore `isReversible` in `autonomyMayEndAt`, or the one-hop road test in `leavesForAStationItFits`.
     */
    @Test
    public void testAReversibleTrainIsOfferedATurnAndLeavesTheOtherEnd() throws Exception
    {
        Layout rail = TrackPlan.on(model, 3901).stations("RV_from", "RV_turn", "RV_out", "RV_stuck")
            .line("RV_from", "RV_turn", "RV_out").rail("RV_from", "RV_stuck").layout();

        Point turn = rail.getPoint("RV_turn");
        Point stuck = rail.getPoint("RV_stuck");

        turn.setTerminus(true);
        stuck.setTerminus(true);

        loc.setReversible(true);

        assertTrue(rail.isOfferableToOperator(turn, loc), "a reversible train was not offered the turning copy");
        assertTrue(mayEndAt(rail, turn), "autonomy may not send a reversible train to turn at a station with a"
            + " road out the other end");
        assertFalse(mayEndAt(rail, stuck), "a reversible train was sent to turn where no road leads out: it"
            + " would stand there for good");

        // THE ROAD OUT THE OTHER END, from where it stands after the turn
        model.setFeedbackState(turn.getS88(), false);
        turn.setLocomotive(loc);

        assertTrue(rail.getPossiblePaths(loc, false).stream()
            .anyMatch(path -> path.get(path.size() - 1).getEnd() == rail.getPoint("RV_out")),
            "a reversible train standing on the turning copy found no route out the other end");

        loc.setReversible(false);

        assertFalse(mayEndAt(rail, turn), "a train that cannot reverse was sent to a terminus it cannot leave");

        assertFalse(rail.isOfferableToOperator(turn, loc), "a train that cannot reverse was offered a turning copy"
            + " no copy of its square faces on from");
    }

    /**
     * Turning is the setup's say, not the locomotive's: a reversible train is turned at a square the operator says to
     * turn at and kept straight when told keep direction, and a square the setup lets nobody turn at never turns it,
     * whatever answer is offered; a train that cannot reverse is not turned at the optional square even if told to.
     *
     * MUTATION: drop `!loc.isReversible()` from `turnsOnArrival`, or the `mayReverseAt` clause of `shouldReverseAt`.
     */
    @Test
    public void testTurningIsTheSetupsCallAndTheTrainsAbility() throws Exception
    {
        Layout rail = TrackPlan.on(model, 3911).stations("TR_from").square("TRX", "TR_turn", "TR_plain").stations("TR_never")
            .rail("TR_from", "TR_turn").rail("TR_from", "TR_plain").rail("TR_from", "TR_never").layout();

        Point turning = rail.getPoint("TR_turn");
        Point plain = rail.getPoint("TR_plain");
        Point never = rail.getPoint("TR_never");

        turning.setReversing(true);

        Layout.ReversalPolicy turnThere = Trips.answering(true, turning);

        assertTrue(rail.journeys().mayReverseAt(plain), "precondition: the square does not let trains turn");
        assertFalse(rail.journeys().mayReverseAt(never), "precondition: the other square lets trains turn");

        loc.setReversible(true);

        assertTrue(rail.journeys().turnsOnArrival(turning, loc, turnThere), "a reversible train told to turn at"
            + " a square the setup lets it turn at was not turned");
        assertFalse(rail.journeys().turnsOnArrival(turning, loc, Trips.answering(false, turning)), "a reversible train told to keep"
            + " direction was turned");
        assertFalse(rail.journeys().turnsOnArrival(never, loc, turnThere), "a reversible train was turned at a"
            + " square the setup does not let trains turn at, because an answer said so");

        loc.setReversible(false);

        assertFalse(rail.journeys().turnsOnArrival(turning, loc, turnThere), "a train that cannot reverse was"
            + " turned at a square where turning is optional");
        assertFalse(rail.journeys().turnsOnArrival(never, loc, turnThere), "a train that cannot reverse was turned"
            + " at a square nobody turns at");
    }

    /**
     * The copy a turned train stands on faces the way it came in and is one the station allows: a copy trains may
     * arrive at over a barred one, and a plain one over a turning one when both are allowed.
     *
     * MUTATION: swap the destination and turning weights in `copyAfterTheTurn`, or take the first copy facing that way.
     */
    @Test
    public void testTheTurnedTrainStandsOnTheCopyTheStationAllows() throws Exception
    {
        Layout rail = TrackPlan.on(model, 3921).square("CPX", "CP_east", "CP_barred", "CP_turn").layout();

        Point arrived = rail.getPoint("CP_east");
        Point barred = rail.getPoint("CP_barred");
        Point turning = rail.getPoint("CP_turn");

        turning.setTerminus(true);

        arrived.setCopyFacing("E");
        barred.setCopyFacing("W");
        turning.setCopyFacing("W");

        barred.setDestination(false);

        assertSame(copyAfterTheTurn(rail, arrived, "W"), turning, "the train stood on a copy trains may not arrive at, when"
            + " a copy they may arrive at faces the same way");

        // A plain copy trains may arrive at is preferred to a turning one
        Point allowed = TrackPlan.on(rail, model, 3924).onTheSensorOf("CP_east", true, "CP_plain").block("CPX", "CP_plain")
            .layout().getPoint("CP_plain");

        allowed.setCopyFacing("W");

        assertSame(copyAfterTheTurn(rail, arrived, "W"), allowed, "the train stood on a turning copy when a plain copy it may"
            + " arrive at faces the same way");
    }

    private static Point copyAfterTheTurn(Layout rail, Point arrived, String facing)
    {
        return Reflect.call(Journeys.class, rail.journeys(), "copyAfterTheTurn", arrived, facing);
    }

    /**
     * `flipFacing` turns the train in the setup and on the railway whether or not it can reverse: the throttle's
     * direction change is a decoder fact, and only terminus behavior is the reversible flag's (the owner's ruling).
     *
     * MUTATION: have `flipFacing` return early for a locomotive that is not reversible.
     */
    @Test
    public void testFlipFacingTurnsTheTrainWhetherOrNotItCanReverse() throws Exception
    {
        AutonomySession session = scenario.getSession();

        TileKey mainA = StandingTrain.squareNamed(session, "BottomMainA");

        for (boolean reversible : new boolean[] {true, false})
        {
            loc.setReversible(reversible);

            Layout running = scenario.build();

            session.setRunningLayoutSource(() -> running);

            Point east = null;

            for (Map.Entry<String, Side> copy : session.stations().facingsFor(mainA).entrySet())
            {
                Point point = running.getPoint(copy.getKey());

                if (copy.getValue() == Side.E && point != null && point.isDestination()) east = point;
            }

            assertNotNull(east, "precondition: no station copy faces east");
            assertTrue(running.moveLocomotive(PROBE, east.getName(), false), "could not stand the train");

            session.trains().placeLocomotive(mainA, PROBE);
            session.trains().setFacing(mainA, Side.E);

            assertEquals(session.trains().flipFacing(PROBE, running), mainA, "a train with reversible=" + reversible
                + " was not followed");
            assertEquals(session.trains().getFacing(mainA), Side.W, "the setup did not record the turn, reversible="
                + reversible);

            Point standing = running.getLocomotiveLocation(loc);

            assertNotNull(standing, "the flip took the train off the railway");
            assertEquals(session.stations().facingsFor(mainA).get(standing.getName()), Side.W, "the railway's train was not"
                + " turned with the setup, reversible=" + reversible);
        }
    }
}
