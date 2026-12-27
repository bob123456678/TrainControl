package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import static support.Settle.until;

/**
 * A train's tail follows the road it came in by.  Driven past a junction, it claims the route the train arrived on
 * (MT-333, MT-335); placed by hand, with no route, it still stops at the fork; and part-way through a run there is ONE
 * tail, behind where the train is now (MT-438).
 *
 * The runs are real (`executePath`, with the sensors thrown by hand), because what has to hold is what an ARRIVAL
 * leaves behind for the walk to read, and what a locked path reserves.
 *
 * @author Adam
 */
public class testATailFollowsTheRouteItCameIn
{
    private static support.TrackTrain track;

    private static MarklinControlStation model;

    private static Layout layout;

    private static Locomotive loc;

    /** The train asked for the track under the cars of `loc`. */
    private static Locomotive other;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        track = support.TrackTrain.open();

        model = track.model;

        loc = track.loc;
        other = model.getLocByName(model.getLocList().get(1));
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (track != null) track.close(true);
    }

    /**
     * Driven there, the tail claims the road it came in on, beyond the junction.  The train drives A -> J -> S, and J
     * is a junction because a second road C -> J also arrives there.  The platform's own approach is one unit and the
     * train three, so two units lie back past J along A -> J, not C -> J.
     */
    @Test
    public void testADrivenTrainsTailFollowsItsRoutePastTheJunction() throws Exception
    {
        layout = aJunctionBehindAPlatform(2240);

        Point a = layout.getPoint("TF_A");
        Point s = layout.getPoint("TF_S");

        assertTrue(layout.moveLocomotive(loc.getName(), a.getName(), false),
            "could not stand the train at the start of its route");

        List<Edge> path = new ArrayList<>();
        path.add(layout.getEdge("TF_A", "TF_J"));
        path.add(layout.getEdge("TF_J", "TF_S"));

        model.setFeedbackState(a.getS88(), true);

        final Layout running = layout;

        Thread run = support.TrackRun.start(running, path, loc, "a run past the junction");

        try
        {
            assertTrue(until(() -> running.isRunning() && loc.getSpeed() > 0, 15000),
                "the train never set off, so there was no arrival for this claim to be about");

            // THROUGH THE JUNCTION'S OWN SENSOR FIRST.  The route passes J, and the run waits for each
            // point's sensor in turn - so a claim that threw only the platform's waited at J for ever.
            model.setFeedbackState(layout.getPoint("TF_J").getS88(), true);
            model.setFeedbackState(a.getS88(), false);

            until(() -> false, 500);

            model.setFeedbackState(s.getS88(), true);
            model.setFeedbackState(layout.getPoint("TF_J").getS88(), false);

            assertTrue(until(() -> !run.isAlive(), 30000),
                "the run never finished after the destination's sensor went on");
        }
        finally
        {
            layout.stopLocomotives();

            run.interrupt();
        }

        assertTrue(s.getCurrentLocomotive() == loc,
            "precondition: the train did not arrive at TF_S, so nothing here is about its tail");

        loc.setTrainLength(3);

        java.util.Map<Edge, Locomotive> covered = layout.edgesCoveredByStandingTrains();

        assertTrue(covered.containsKey(layout.getEdge("TF_J", "TF_S")),
            "precondition: the platform's own approach is not covered, so the walk did not start");

        assertTrue(covered.containsKey(layout.getEdge("TF_A", "TF_J")),
            "a three-unit train drove A -> J -> S and stands at S behind a one-unit approach, so two units"
            + " lie back past the junction J - along A -> J, which is the road it came in on - and that"
            + " road is not claimed. Adam, MT-335: \"EN57-947 may still be manually sent to bottommainb,"
            + " and the orange blocked track is not extended\". His ruling: past a junction the tail"
            + " follows the route the train arrived on. Covered: " + covered.keySet());

        assertFalse(covered.containsKey(layout.getEdge("TF_C", "TF_J")),
            "the tail was claimed along C -> J as well, which is a road the train never used - that is"
            + " the \"claim every road back\" rule, which is not the one Adam chose");
    }

    /**
     * Placed there by hand, it still stops at the junction: there is no route to follow.  The control, and the half of
     * the ruling that keeps the fork rule: "A train placed by hand (no route) still stops at the fork, as now."
     */
    @Test
    public void testAPlacedTrainStillStopsAtTheJunction() throws Exception
    {
        Layout placed = aJunctionBehindAPlatform(2250);

        Point s = placed.getPoint("TF_S");

        assertTrue(placed.moveLocomotive(loc.getName(), s.getName(), false),
            "could not place the train at TF_S");

        s.setArrivedFrom(placed.standingTrains().entrySideOf(placed.getEdge("TF_J", "TF_S"), s));

        loc.setTrainLength(3);

        java.util.Map<Edge, Locomotive> covered = placed.edgesCoveredByStandingTrains();

        assertTrue(covered.containsKey(placed.getEdge("TF_J", "TF_S")),
            "precondition: a placed train with a recorded arrival side covers nothing at all, so this"
            + " control is about a walk that never started");

        assertFalse(covered.containsKey(placed.getEdge("TF_A", "TF_J")),
            "a train placed by hand, with no route, claimed a road beyond the junction. Nothing says it"
            + " came that way - the fork rule still decides for a placed train");
    }

    /**
     * Part-way through a run, one tail is claimed and it is behind the train (MT-438).  Locking a path reserves every
     * point on it, so the tail walk must anchor one tail where the train IS, along the road it drove, and release
     * everything further back (`tailHasProvablyPassed`).  Adam: *"There is no ambiguity - the tail is certain at
     * departure and shouldn't change."*
     *
     * MUTATION: walk every Point that holds the locomotive again - drop the `alreadyWalked` guard and the head anchor in
     * `walkStandingTrains` - and two of the claims below go red: the leg behind the departure square and the leg ahead
     * of the train are both claimed as its tail.
     */
    @Test
    public void testOnlyOneTailIsClaimedMidRun() throws Exception
    {
        layout = aRunThroughAJunction(2710);

        final Point start = layout.getPoint("TR_A");
        final Point junction = layout.getPoint("TR_J");
        final Point platform = layout.getPoint("TR_S");

        assertTrue(layout.moveLocomotive(loc.getName(), start.getName(), false),
            "could not stand the train at the start of its route");

        // ONE UNIT TO DEPART WITH, because the room rule judges the destination before the run is allowed; it stays at
        // one unit for the whole run, which is what makes the claims below discriminate.
        loc.setTrainLength(1);

        // AND THE DEPARTURE SQUARE KEEPS A ROAD, or two of the claims below cannot fail: `moveLocomotive` clears
        // `arrivedFrom` and `arrivedAlong` on a change of occupant and only a completed run writes them, so a
        // hand-placed train's square records no road and the tail walk meets the fork rule there.
        start.setArrivedFrom("W");
        start.setArrivedAlong(java.util.Arrays.asList(layout.getEdge("TR_B", "TR_A")));

        List<Edge> path = new ArrayList<>();

        path.add(layout.getEdge("TR_A", "TR_J"));
        path.add(layout.getEdge("TR_J", "TR_S"));

        model.setFeedbackState(start.getS88(), true);

        final Layout running = layout;

        Thread run = support.TrackRun.start(running, path, loc, "a run through the junction");

        try
        {
            assertTrue(until(() -> running.isRunning() && loc.getSpeed() > 0, 15000),
                "the train never set off, so there is no run for this claim to be about");

            // THE TRAIN IS AT THE JUNCTION NOW: its own sensor on, the one it came from off.
            model.setFeedbackState(junction.getS88(), true);
            model.setFeedbackState(start.getS88(), false);

            // REACHED, NOT RESERVED: `junction.getCurrentLocomotive()` is true the moment the path is LOCKED, which
            // reserves every point on it, so the milestones are what the run reports having reached.
            assertTrue(until(() -> reached(junction), 15000),
                "the train never reached the junction, so this is not about a run in progress."
                + "  Milestones: " + names(running.getReachedMilestones(loc)));

            // ONE UNIT, AND THAT IS THE WHOLE DISCRIMINATOR.  Each leg measures one, so a one-unit train at the
            // junction lies on the leg it came in along and can reach nothing further back; a claim on `TR_B>TR_A` can
            // only come from a SECOND anchor, the Point it departed from, still holding the locomotive because the lock
            // reserved it.  With three units the same claim would be honest.
            Set<String> mine = claimedBy(layout.edgesCoveredByStandingTrains());

            // ONE TAIL, and it is the road it drove in on.  Adam: "the tail is certain at departure and
            // shouldn't change."
            assertTrue(mine.contains("TR_A>TR_J"),
                "the tail of a train standing at the junction is not claimed on the road it drove in"
                + " along.  Claimed: " + mine);

            assertFalse(mine.contains("TR_C>TR_J"),
                "the tail was claimed along TR_C>TR_J, a road the train has never been on - which is"
                + " what Adam photographed at switches 99 and 100.  Claimed: " + mine);

            assertFalse(mine.contains("TR_B>TR_A"),
                "a ONE-unit train at the junction is claimed to be lying on TR_B>TR_A, two legs back."
                + "  That claim can only come from a second anchor - the square it departed from,"
                + " still holding the locomotive because the lock reserved it and `Point.reserve`"
                + " deliberately does not sweep.  A train has one body in one place.  Claimed: "
                + mine);

            assertFalse(mine.contains("TR_J>TR_S"),
                "the leg AHEAD of the train is claimed as its tail, which is the destination's own"
                + " reservation being walked as though the train were standing there - Adam's \"it is"
                + " almost as if you are shifting the location of the train\".  Claimed: " + mine);
        }
        finally
        {
            // STOPPED, NOT JUST TOLD TO STOP: `stopLocomotives` clears the autonomy flag and commands nothing, and the
            // run thread waits for a sensor this test never throws, so the operator's own first locomotive would be
            // left at speed for the rest of the JVM.
            layout.stopLocomotives();

            loc.setSpeed(0);

            run.interrupt();

            model.setFeedbackState(junction.getS88(), false);
        }
    }

    /**
     * A milestone part-way along a run is ordinary block, and so is the square a train comes to rest on (OB-278).
     * Every square a body lies over is spent, the one it stands on first (Adam: *"the 2 length tile with the s88
     * consumes 2 units of the train"*), so the running train and the train at rest are the same arithmetic.
     *
     * Two units, and the milestone measures two, so nothing is left to reach `MR_B>MR_A` with.  The first claim makes
     * the second one about the rule: a walk that produced nothing would satisfy a negative claim on its own.
     *
     * MUTATION: leaving the square a train stands on unspent in `StandingTrains.walkOneTail` fails the second and third claims,
     * each naming `MR_B>MR_A`.
     */
    @Test
    public void testAMidRunMilestoneIsNotAnAllowance() throws Exception
    {
        layout = aRunIntoAMeasuredStation(2730);

        final Point start = layout.getPoint("MR_A");
        final Point milestone = layout.getPoint("MR_J");

        assertTrue(layout.moveLocomotive(loc.getName(), start.getName(), false),
            "could not stand the train at the start of its route");

        // TWO UNITS, AND MR_J MEASURES TWO: exempted, the train has one unit left over and reaches the leg behind its
        // departure square; charged, it has none.
        loc.setTrainLength(2);

        // THE DEPARTURE SQUARE KEEPS A ROAD, as in the claim above and for the same reason.
        start.setArrivedFrom("W");
        start.setArrivedAlong(java.util.Arrays.asList(layout.getEdge("MR_B", "MR_A")));

        List<Edge> path = new ArrayList<>();

        path.add(layout.getEdge("MR_A", "MR_J"));
        path.add(layout.getEdge("MR_J", "MR_S"));

        model.setFeedbackState(start.getS88(), true);

        final Layout running = layout;

        Thread run = support.TrackRun.start(running, path, loc, "a run into a measured station");

        try
        {
            assertTrue(until(() -> running.isRunning() && loc.getSpeed() > 0, 15000),
                "the train never set off, so there is no run for this claim to be about");

            // THE TRAIN IS AT THE MILESTONE NOW: its own sensor on, the one it came from off.
            model.setFeedbackState(milestone.getS88(), true);
            model.setFeedbackState(start.getS88(), false);

            // REACHED, NOT RESERVED - see the note beside testOnlyOneTailIsClaimedMidRun's.
            assertTrue(until(() -> reached(milestone), 15000),
                "the train never reached the milestone, so this is not about a run in progress."
                + "  Milestones: " + names(running.getReachedMilestones(loc)));

            Set<String> mine = claimedBy(layout.edgesCoveredByStandingTrains());

            assertTrue(mine.contains("MR_A>MR_J"),
                "the running train claims no tail at all on the road it drove in along, so the"
                + " negative claim below would be satisfied by a walk that did nothing.  Claimed: "
                + mine);

            assertFalse(mine.contains("MR_B>MR_A"),
                "a two-unit train whose milestone measures two is claimed on MR_B>MR_A as well, which"
                + " it can only reach if MR_J was treated as an ALLOWANCE rather than as block it is"
                + " lying over.  The allowance belongs to the arrival station, not to a milestone"
                + " part-way along a run (OB-244).  Claimed: " + mine);

            // AND THE SAME TRAIN AT REST ON THE SAME SQUARE SPENDS IT TOO (OB-278), which is what
            // `edgesATailWouldCover` answers.
            Set<String> resting = claimedBy(layout.edgesATailWouldCover(milestone, loc,
                java.util.Arrays.asList(layout.getEdge("MR_A", "MR_J"))));

            assertTrue(resting.contains("MR_A>MR_J"),
                "a train standing at MR_J claims nothing on the road it drove in along, so the claim"
                + " below would be satisfied by a walk that did nothing.  Claimed: " + resting);

            assertFalse(resting.contains("MR_B>MR_A"),
                "a two-unit train STANDING at MR_J, which measures two, is claimed on MR_B>MR_A as well -"
                + " so the square it stands on was left unspent.  Adam, 2026-09-23: \"the 2 length tile"
                + " with the s88 consumes 2 units of the train\" (OB-278).  Claimed: " + resting);
        }
        finally
        {
            // STOPPED, NOT JUST TOLD TO STOP - see the note in testOnlyOneTailIsClaimedMidRun.
            layout.stopLocomotives();

            loc.setSpeed(0);

            run.interrupt();

            model.setFeedbackState(milestone.getS88(), false);
        }
    }

    /** {atomic routes, whether the station the train is kept at is where its trip set off}. */
    @DataProvider
    public Object[][] bothSettings()
    {
        return new Object[][] {{true, false}, {false, false}, {true, true}, {false, true}};
    }

    /** {atomic routes, how the second trip ends: at its end, or failing as it passes TT_B}. */
    @DataProvider
    public Object[][] secondTrips()
    {
        return new Object[][] {{true, true}, {false, true}, {true, false}, {false, false}};
    }

    /**
     * On its next trip a train still lies on the road of the one before, as far as it is long (OB-695): another train is
     * not sent over the junction under its cars while it is under way, nor where a trip that failed left it, nor once it
     * has arrived and its length is raised past that trip (OB-717).  Shorter, it holds only what it lies on.
     *
     * MUTATION: in `StandingTrains.tailAt` return `driven` alone, and all four fail; put in front what its cars reach
     * alone, and the two that arrive do.
     */
    @Test(dataProvider = "secondTrips")
    public void testTheTailRunsBackOverTheTripBefore(boolean atomic, boolean arrives) throws Exception
    {
        // C -> J -> D -> B -> E, with J -> Z the other leg of the junction
        aRailway(2760).stations("TT_C", "TT_Z").plain("TT_J").stations("TT_D").plain("TT_B")
            .stations("TT_E").rail("TT_C", "TT_J", 3, "W").rail("TT_J", "TT_Z", 5, "W").rail("TT_J", "TT_D", 1, "W")
            .rail("TT_D", "TT_B", 1, "W").rail("TT_B", "TT_E", 3, "W");
        layout.setAtomicRoutes(atomic);

        Integer otherWas = other.getTrainLength();
        List<Edge> behind = over("TT_C", "TT_J", "TT_Z");

        try
        {
            loc.setTrainLength(4);
            other.setTrainLength(1);
            layout.moveLocomotive(loc.getName(), "TT_C", false);

            drive(null, "TT_C", "TT_J", "TT_D");

            assertTrue(layout.moveLocomotive(other.getName(), "TT_C", false), "could not stand the other train at TT_C");
            assertFalse(layout.isPathClear(behind, other, false), "precondition: at TT_D the junction is under its cars");

            boolean[] clear = clearOnTheWay(behind, 4, 2, arrives, "TT_D", "TT_B", "TT_E");

            if (arrives) loc.setTrainLength(6);

            assertFalse(clear[0], "passing TT_B, one from TT_D and two from the junction, a train of 4 lies over it, and"
                + " another train was let through");
            assertTrue(clear[1], "a train of 2 passing TT_B ends at the junction, and another was kept off it");

            Point at = layout.getPoint(arrives ? "TT_E" : "TT_B");

            assertSame(at.getCurrentLocomotive(), loc, "precondition: the second trip did not leave the train at " + at);
            assertFalse(layout.isPathClear(behind, other, false), "standing at " + at + " the train lies over the junction,"
                + " and another train was let through");
            assertTrue(Layout.fromJSON(layout.toJSON(), model).edgesCoveredByStandingTrains().keySet().toString()
                .contains(behind.get(0).toString()), "saved and loaded, the train no longer lies over the junction");
        }
        finally
        {
            other.setTrainLength(otherWas);
        }
    }

    /** {atomic routes, whether the train drove to where it sets off or was put down there, how its trip ends}. */
    @DataProvider
    public Object[][] longTrips()
    {
        return new Object[][] {{true, true, true}, {false, true, true}, {false, true, false}, {true, false, true},
            {false, false, true}};
    }

    /**
     * A trip that gives its start back on the way, as with Atomic Routes off, still keeps the road the train had behind it
     * there: its length raised once it stands, it lies on the rail it came to that start by (OB-717, OB-715).
     *
     * MUTATION: in `StandingTrains.tailAt` read the road before from the trip's start in place of `Trip.roadBefore`, and the
     * three cases with Atomic Routes off fail.
     */
    @Test(dataProvider = "longTrips")
    public void testATripKeepsTheRoadBeforeItsStart(boolean atomic, boolean driven, boolean arrives) throws Exception
    {
        // C -> D -> B -> E -> F, with K -> D and D -> U
        aRailway(2840).stations("TL_C", "TL_K", "TL_D", "TL_U").plain("TL_B", "TL_E").stations("TL_F")
            .road("W", "TL_C", 3, "TL_D", 1, "TL_B", 3, "TL_E", 3, "TL_F")
            .road("W", "TL_D", 5, "TL_U").road("S", "TL_K", 3, "TL_D");
        layout.setAtomicRoutes(atomic);

        List<Edge> behind = over("TL_C", "TL_D");
        List<Boolean> startHeld = new ArrayList<>();

        loc.setTrainLength(2);
        layout.moveLocomotive(loc.getName(), driven ? "TL_C" : "TL_D", false);

        if (driven) drive(null, "TL_C", "TL_D");
        else layout.getPoint("TL_D").setArrivedFrom("W");

        assertTrue(layout.moveLocomotive(other.getName(), "TL_C", false), "could not stand the other train at TL_C");

        drive(() ->
        {
            if (!reached(layout.getPoint("TL_E"))) return;

            startHeld.add(layout.getPoint("TL_D").getCurrentLocomotive() == loc);
            if (!arrives) throw new IllegalStateException("thrown by the progress callback");
        }, "TL_D", "TL_B", "TL_E", "TL_F");

        Point at = layout.getPoint(arrives ? "TL_F" : "TL_E");
        int toTheStart = arrives ? 7 : 4;

        assertSame(at.getCurrentLocomotive(), loc, "precondition: the trip did not leave the train at " + at);
        assertEquals(startHeld, Arrays.asList(atomic), "precondition: whether TL_D is held at TL_E");

        loc.setTrainLength(toTheStart);
        assertTrue(layout.isPathClear(behind, other, false), "control: a train of " + toTheStart + " at " + at
            + " ends at TL_D");

        loc.setTrainLength(toTheStart + 1);
        assertFalse(layout.isPathClear(behind, other, false), "a train of " + (toTheStart + 1) + " at " + at
            + " lies past TL_D on the rail it came by, and another train was let onto it");
    }

    /**
     * Past a station where trains may turn, a train lies on the copy of it that it drove over (OB-714).  Its turning copy is
     * the same place, comes first by name, and no rail leads on from it.
     *
     * MUTATION: in `StandingTrains.walkOneTail` take `cameIn` as null behind the first rail, and this fails.
     */
    @Test
    public void testTheTailRunsBackPastAStationWhereTrainsMayTurn() throws Exception
    {
        // B -> A -> J -> S, with K -> J, and A a square of two copies
        aRailway(2780).stations("TU_B", "TU_K", "TU_A (southbound)").plain("TU_J")
            .stations("TU_S", "TU_A (northbound, reverse)")
            .rail("TU_B", "TU_A (southbound)", 1, "N").rail("TU_A (southbound)", "TU_J", 1, "N")
            .rail("TU_A (northbound, reverse)", "TU_J", 1, "N").rail("TU_K", "TU_J", 1, "N").rail("TU_J", "TU_S", 7, "N");

        for (String copy : new String[] {"TU_A (southbound)", "TU_A (northbound, reverse)"}) layout.getPoint(copy).setBlock("TU_A");

        layout.getPoint("TU_A (northbound, reverse)").setReversing(true);

        List<Edge> behind = over("TU_B", "TU_A (southbound)");

        loc.setTrainLength(7);
        layout.moveLocomotive(loc.getName(), "TU_B", false);
        drive(null, "TU_B", "TU_A (southbound)", "TU_J", "TU_S");
        assertTrue(layout.moveLocomotive(other.getName(), "TU_B", false), "could not stand the other train at TU_B");
        assertTrue(layout.isPathClear(behind, other, false), "control: a train of 7 ends before TU_J");

        loc.setTrainLength(9);
        assertFalse(layout.isPathClear(behind, other, false), "a train of 9 lies back over TU_A to TU_B, and another train was"
            + " let onto it");
    }

    /**
     * A railway let go of with a train under way, as Load and Unload do once their Yes has stopped the trains, keeps the train
     * at the station it passed last with the side and road it had there (OB-718): read back, it covers the track behind it.
     * So too where that station has been given back since, as with Atomic Routes off, and where the trip set off from it.
     *
     * MUTATION: in `LayoutFile.toJSON` write no side or no road for a train kept at a point, in
     * `TrainControlUI.whereTheTrainsAre` give either entry the point's own side and road, or in `StandingTrains.tailAt` read
     * a start given back off the point, and this fails.
     */
    @Test(dataProvider = "bothSettings")
    public void testATrainWrittenUnderWayKeepsItsTail(boolean atomic, boolean setsOffThere) throws Exception
    {
        // A -> J -> D -> F -> G -> E, D a station it passes, and K -> J the junction's other road
        aRailway(2820).stations("TW_A", "TW_K").plain("TW_J").stations("TW_D").plain("TW_F", "TW_G").stations("TW_E")
            .road("W", "TW_A", 3, "TW_J", 1, "TW_D", 1, "TW_F", 3, "TW_G", 3, "TW_E").road("W", "TW_K", 3, "TW_J");
        layout.setAtomicRoutes(atomic);

        loc.setTrainLength(3);
        layout.moveLocomotive(loc.getName(), "TW_A", false);

        List<String> written = new ArrayList<>();
        List<Boolean> held = new ArrayList<>();

        if (setsOffThere) drive(null, "TW_A", "TW_J", "TW_D");

        drive(() ->
        {
            if (!reached(layout.getPoint("TW_D"))) return;

            try
            {
                written.add(layout.toJSON(layout.standingTrains().getLastPointsReached()));
                written.add(Arrays.toString(org.traincontrol.gui.TrainControlUI.whereTheTrainsAre(layout).get(loc.getName())));
            }
            catch (Exception cannotWrite)
            {
                throw new IllegalStateException(cannotWrite);
            }
            held.add(layout.getPoint("TW_D").getCurrentLocomotive() == loc);
        }, setsOffThere ? new String[] {"TW_D", "TW_F", "TW_G", "TW_E"}
            : new String[] {"TW_A", "TW_J", "TW_D", "TW_F", "TW_G", "TW_E"});

        assertEquals(held, setsOffThere ? Arrays.asList(true, atomic) : Arrays.asList(true, true, atomic),
            "precondition: TW_D held at each report from there to TW_G");

        for (int at = 0; at < written.size(); at += 2)
        {
            Layout read = Layout.fromJSON(written.get(at), model);
            Point kept = read.getPoint("TW_D");

            assertSame(kept.getCurrentLocomotive(), loc, "precondition: the train is not written at TW_D");
            assertEquals(kept.getArrivedFrom(), "W", "the side the train came to TW_D by is lost");
            assertTrue(read.edgesCoveredByStandingTrains().containsKey(read.getEdge("TW_A", "TW_J")), "read back, a train of 3"
                + " at TW_D covers " + read.edgesCoveredByStandingTrains().keySet() + ", and not the road it came by past the"
                + " junction");
            assertTrue(written.get(at + 1).startsWith("[TW_D, W, [[\"TW_A\",\"TW_J\"],[\"TW_J\",\"TW_D\"]]"), "a load that"
                + " waited on the run carries the train across as " + written.get(at + 1));
        }
    }

    /**
     * A train put down by hand with its side told, a switch right behind it, keeps that side when it is written after its start
     * was given back and before its first station: read back, it lies on the switch (OB-748).
     *
     * MUTATION: in `StandingTrains.tailAt` read the side of a start given back off the point, and this fails.
     */
    @Test
    public void testATrainPutDownKeepsItsSideEarlyInItsTrip() throws Exception
    {
        // D -> F -> G -> E, A and K -> D over one switch
        aRailway(2860).stations("TX_A", "TX_K", "TX_D").plain("TX_F", "TX_G").stations("TX_E")
            .road("W", "TX_D", 1, "TX_F", 3, "TX_G", 3, "TX_E");
        layout.setAtomicRoutes(false);

        for (String from : new String[] {"TX_A", "TX_K"})
        {
            Edge in = layout.createEdge(from, "TX_D");
            in.setLength(3);
            in.setEntrySide("W");
            in.setPlaces(Arrays.asList(from + " leg", "switch", "TX_D"), Arrays.asList(1, 1, 1));
        }

        loc.setTrainLength(2);
        layout.moveLocomotive(loc.getName(), "TX_D", false);
        layout.getPoint("TX_D").setArrivedFrom("W");
        assertTrue(layout.placesCoveredByStandingTrains().containsKey("switch"), "precondition: put down, it lies on the switch");

        List<String> written = new ArrayList<>();

        drive(() ->
        {
            if (layout.getPoint("TX_D").getCurrentLocomotive() == loc) return;

            try
            {
                written.add(layout.toJSON(layout.standingTrains().getLastPointsReached()));
            }
            catch (Exception cannotWrite)
            {
                throw new IllegalStateException(cannotWrite);
            }
        }, "TX_D", "TX_F", "TX_G", "TX_E");

        assertFalse(written.isEmpty(), "precondition: TX_D was not given back on the way");

        for (String file : written)
        {
            Layout read = Layout.fromJSON(file, model);

            assertSame(read.getPoint("TX_D").getCurrentLocomotive(), loc, "precondition: the train is not written at TX_D");
            assertEquals(read.getPoint("TX_D").getArrivedFrom(), "W", "the side told for it at TX_D is lost");
            assertTrue(read.placesCoveredByStandingTrains().containsKey("switch"), "read back, it does not lie on the switch");
        }
    }

    /** {whether a second road joins behind the station, how the trip ends: at its end, or failing as it passes TP_B}. */
    @DataProvider
    public Object[][] putDown()
    {
        return new Object[][] {{false, true}, {false, false}, {true, true}};
    }

    /**
     * A train put down by hand with its side and no road covers under way the track it covered where it stood (OB-715): the
     * rail behind it past a fork ahead, and where two roads join behind it, the squares they share.
     *
     * MUTATION: in `StandingTrains.roadRecordedAt` walk nothing, and the trip that failed fails here; in `walkOneTail`
     * give `side` no value behind the first rail, and the two roads do.
     */
    @Test(dataProvider = "putDown")
    public void testATrainPutDownKeepsTheTrackBehindItUnderWay(boolean fork, boolean arrives) throws Exception
    {
        // C -> D -> B -> E, D -> U a fork ahead of D, C -> V over the switch behind it, and K -> D the second road
        aRailway(2800).stations("TP_C", "TP_K", "TP_D", "TP_U", "TP_V").plain("TP_B")
            .stations("TP_E").rail("TP_D", "TP_U", 1, "W")
            .rail("TP_D", "TP_B", 1, "W").rail("TP_B", "TP_E", 5, "W");

        for (String rail : (fork ? "TP_C,TP_D TP_C,TP_V TP_K,TP_D" : "TP_C,TP_D TP_C,TP_V").split(" "))
        {
            String[] ends = rail.split(",");
            Edge over = layout.createEdge(ends[0], ends[1]);
            over.setLength(3);
            over.setEntrySide("W");
            over.setPlaces(Arrays.asList(ends[0], "switch", ends[1]), Arrays.asList(1, 1, 1));
        }

        List<Edge> behind = over("TP_C", "TP_V");

        loc.setTrainLength(3);
        layout.moveLocomotive(other.getName(), "TP_C", false);
        layout.moveLocomotive(loc.getName(), "TP_D", false);
        layout.getPoint("TP_D").setArrivedFrom("W");
        assertFalse(layout.isPathClear(behind, other, false), "precondition: at TP_D the switch is under its cars");

        boolean[] clear = clearOnTheWay(behind, 3, 1, arrives, "TP_D", "TP_B", "TP_E");

        assertFalse(clear[0], "passing TP_B, one from TP_D and two from the switch, a train of 3 lies over it, and another train"
            + " was let through");
        assertTrue(clear[1], "control: a train of 1 passing TP_B has left the switch");

        if (arrives) loc.setTrainLength(8);
        assertFalse(layout.isPathClear(behind, other, false), "where its trip ended it lies over the switch still, and another"
            + " train was let through");
    }

    /**
     * Whether the other train is let onto this way as this test's train passes the first point of its trip, at its length and
     * cut to `shorter`; a trip that does not arrive fails there.
     */
    private static boolean[] clearOnTheWay(List<Edge> way, int length, int shorter, boolean arrives,
        String... names) throws Exception
    {
        boolean[] clear = {true, false};

        drive(() ->
        {
            clear[0] = layout.isPathClear(way, other, false);

            loc.setTrainLength(shorter);
            clear[1] = layout.isPathClear(way, other, false);

            loc.setTrainLength(length);
            if (!arrives) throw new IllegalStateException("thrown by the progress callback");
        }, names);

        return clear;
    }

    /** The rails over these points. */
    private static List<Edge> over(String... names)
    {
        List<Edge> path = new ArrayList<>();

        for (int i = 1; i < names.length; i++) path.add(layout.getEdge(names[i - 1], names[i]));

        return path;
    }

    /** Sends this test's train over these points, pressing each sensor till it is counted; `passing` runs at the first. */
    private static void drive(Runnable passing, String... names) throws Exception
    {
        List<Edge> path = over(names);

        for (Edge e : layout.getEdges()) model.setFeedbackState(e.getEnd().getS88(), false);

        loc.setCallback(Layout.CB_ROUTE_PROG, l ->
        {
            if (passing != null) passing.run();
        });

        Thread run = support.TrackRun.start(layout, path, loc, "over " + path);

        try
        {
            assertTrue(until(() -> loc.getSpeed() > 0, 15000), "the train never set off over " + path);

            for (Edge e : path)
            {
                until(() -> !run.isAlive() || support.TrackRun.waitsForASensor(run), 15000);
                model.setFeedbackState(e.getEnd().getS88(), true);
                until(() -> !run.isAlive() || reached(e.getEnd()), 15000);
                model.setFeedbackState(e.getEnd().getS88(), false);
            }

            assertTrue(until(() -> !run.isAlive(), 15000), "the trip over " + path + " never ended");
        }
        finally
        {
            loc.setCallback(Layout.CB_ROUTE_PROG, l -> { });
            loc.setSpeed(0);
            run.interrupt();
        }
    }

    /** A railway to drive on, laid out by the plan this returns. */
    private static support.TrackPlan aRailway(int s88) throws Exception
    {
        layout = new Layout(model);
        layout.setSimulate(false);
        layout.setDefaultLocSpeed(30);

        return support.TrackPlan.on(layout, model, s88);
    }

    /** The edges this test's locomotive is claimed on, named start>end. */
    private static Set<String> claimedBy(Map<Edge, Locomotive> covered)
    {
        Set<String> mine = new LinkedHashSet<>();

        for (Map.Entry<Edge, Locomotive> claim : covered.entrySet())
        {
            if (loc.equals(claim.getValue()))
            {
                mine.add(claim.getKey().getStart().getName() + ">" + claim.getKey().getEnd().getName());
            }
        }

        return mine;
    }

    /** Whether the run has reported reaching a point. */
    private static boolean reached(Point where)
    {
        List<Point> milestones = layout.getReachedMilestones(loc);

        return milestones != null && milestones.contains(where);
    }

    /** The milestones' names, for a failure message. */
    private static String names(List<Point> milestones)
    {
        if (milestones == null) return "(none)";

        List<String> out = new ArrayList<>();

        for (Point p : milestones) out.add(p.getName());

        return out.toString();
    }

    /**
     * A -> J -> S, with C -> J making J a junction; every edge measured, the platform's approach at one, with the side
     * the train comes in by there, so a placed train has a tail to walk.
     */
    private static Layout aJunctionBehindAPlatform(int s88) throws Exception
    {
        Layout built = new Layout(model);
        // The test reports the sensors itself, which a simulation would otherwise do (FR-267)
        built.setSimulate(false);

        return support.TrackPlan.on(built, model, s88).stations("TF_A", "TF_C").plain("TF_J").stations("TF_S")
            .rail("TF_A", "TF_J", 3).rail("TF_C", "TF_J", 3).rail("TF_J", "TF_S", 1, "W").layout();
    }

    /**
     * A run of three points with a second road into the junction and a leg behind the start: `TR_B -> TR_A -> TR_J ->
     * TR_S`, plus `TR_C -> TR_J`.  The leg behind the start is what makes a phantom claim visible.
     */
    private static Layout aRunThroughAJunction(int s88) throws Exception
    {
        Layout built = new Layout(model);
        built.setSimulate(false);

        return support.TrackPlan.on(built, model, s88).stations("TR_B", "TR_A", "TR_C").plain("TR_J").stations("TR_S")
            .rail("TR_B", "TR_A", 1, "W").rail("TR_A", "TR_J", 1, "W").rail("TR_C", "TR_J", 1, "W")
            .rail("TR_J", "TR_S", 1, "W").layout();
    }

    /**
     * A run into a station whose approach carries its places, with a leg behind the start: `MR_B -> MR_A -> MR_J ->
     * MR_S`.  The approach `MR_A>MR_J` is written as two places - one unit of plain track, and the two-unit square
     * `MR_J` at the end of it - which is the shape `GraphReducer` emits.
     */
    private static Layout aRunIntoAMeasuredStation(int s88) throws Exception
    {
        Layout built = new Layout(model);
        built.setSimulate(false);

        // ROOM AT THE FAR END (4), because the room rule judges the destination before the run is allowed and this
        // train is two units long.
        support.TrackPlan.on(built, model, s88).stations("MR_B", "MR_A", "MR_J", "MR_S")
            .rail("MR_B", "MR_A", 1, "W").rail("MR_A", "MR_J", 3, "W").rail("MR_J", "MR_S", 4, "W");

        // THE APPROACH, PLACE BY PLACE.  The lengths sum to the edge's own, the arriving square counts
        // and the departing one does not - the convention `Edge.setPlaces` documents.
        built.getEdge("MR_A", "MR_J").setPlaces(
            java.util.Arrays.asList("MR_APPROACH", "MR_J_SQUARE"),
            java.util.Arrays.asList(1, 2));

        return built;
    }
}
