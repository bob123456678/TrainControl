package core;

import org.traincontrol.automation.HomeStaging;
import java.util.Map;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * "Return to home" against a real layout, driven the way an operator drives it.
 *
 * The other staging tests use small hand-built graphs where every case is constructed deliberately.
 * Those are precise but they share a weakness: the graph was written by the same person as the planner,
 * so it only contains the situations that person thought of.  Every defect this feature actually shipped
 * with came from the opposite direction - a rule of the real layout that the planner did not model:
 * sensors shared between a platform and its bypass, edges that lock other edges, and a path that
 * commands one signal two different ways.  None of them appear in a four-station ring.
 *
 * So this suite runs the operator's own configuration and asserts the property that matters: after
 * autonomy has run and been stopped at an arbitrary moment, every locomotive can get home again.
 * Stopping at a random moment is the point - it is what produces arrangements nobody would think to
 * write down, which is exactly where the planner kept being wrong.
 *
 * The failing case is checked too, and checked properly: a sensor is forced occupied on the way in, the
 * plan is required to fail, and then the sensor is released and the plan is required to succeed again.
 * Without that second half the test would pass just as happily if planning were broken outright.
 *
 * Failed, not skipped, when `test/autonomy.json` is missing or places no locomotive: it ships with the project, so
 * the battery always has it, and an empty placement is a defect (FR-136).
 */
public class testReturnHomeOnRealLayout
{
    private static MarklinControlStation model;

    /** The operator's configuration, read once. */
    private static String config;

    /** How many run-and-recover cycles.  Each one drives real paths, so this is minutes, not seconds. */
    private static final int ROUNDS = 3;

    /** How long autonomy is allowed to run before the graceful stop, in seconds. */
    private static final int RUN_MIN_SECONDS = 4;
    private static final int RUN_MAX_SECONDS = 9;

    /** Polls, over all rounds, that must have seen two trains out at once. */
    private static final int MIN_POLLS_WITH_TWO_TRAINS = 3;

    /** Long enough for any single path to finish; short enough that a hang fails instead of hanging. */
    private static final long SETTLE_TIMEOUT_MS = 60000;

    /**
     * Seeded, and the seed is in every failure message, the doctrine testTimetableOnDerivedGraph follows (README.md,
     * Testing): this test stops autonomy at a random moment on the operator's own layout.  Pass -Dreturnhome.seed to
     * re-run a particular one.
     */
    private static final long SEED = Long.getLong("returnhome.seed", 20260828L);

    private static final Random RANDOM = new Random(SEED);

    /**
     * The seed, for a failure message, so a failing run can be repeated.
     */
    private static String andTheSeed()
    {
        return "  (seed " + SEED + " - re-run with -Dreturnhome.seed=" + SEED + ")";
    }

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // Debug mode, which simulation requires - without it setSimulate throws
        // and this suite would have no way to move a train without moving a real one.
        model = support.TestStation.simulatedInDebug();
        model.stop();

        File file = new File("test/autonomy.json");

        if (!file.exists()) file = new File("autonomy.json");

        if (!file.exists())
        {
            throw new AssertionError(
                "No autonomy.json in test/ or the project root - this suite runs the operator's own layout"
            );
        }

        config = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (model != null && model.getAutoLayout() != null)
        {
            model.getAutoLayout().stopLocomotives();
        }
    }

    /**
     * Parses the configuration and makes it run quickly and without hardware.
     */
    private static Layout load() throws Exception
    {
        model.parseAuto(config);

        Layout layout = model.getAutoLayout();

        assertNotNull(layout, "the configuration produced no graph");

        assertTrue(layout.isValid(),
            "the configuration must parse against this database - " + Layout.getLastError()
            + ".  A locomotive named in the file but missing from the database will do this.");

        // Nothing may reach the track, whatever the file says.  If simulation cannot be turned on the
        // suite must not run at all: it drives locomotives for minutes on end, and doing that to real
        // hardware because a precondition quietly failed is not a test failure worth having.
        try
        {
            layout.setSimulate(true);
        }
        catch (Exception e)
        {
            throw new AssertionError("refusing to run - simulation could not be enabled: " + e.getMessage());
        }

        assertTrue(layout.isSimulate(), "simulation must be on before anything is asked to move");

        // The file's delays are there to make trains look real; here they only make the suite slow
        layout.setMinDelay(0);
        layout.setMaxDelay(0);

        // FAILED, NOT SKIPPED: `test/autonomy.json` places locomotives, so none placed is a parse defect (FR-136).
        if (layout.getLocomotivesToRun().isEmpty())
        {
            throw new AssertionError(
                "refusing to run - the autonomy configuration places no locomotives");
        }

        return layout;
    }

    /**
     * Blocks until nothing is moving, or fails - a run that never settles is a defect, not a slow test.
     */
    private static void awaitStopped(Layout layout) throws Exception
    {
        long deadline = System.currentTimeMillis() + SETTLE_TIMEOUT_MS;

        while (layout.isRunning())
        {
            if (System.currentTimeMillis() > deadline)
            {
                // Named, not counted.  This run stops autonomy at a random moment, so a failure here is
                // not reproducible by re-running: whatever the message says is the only evidence there
                // will be of which locomotive hung and where it was on its path.
                List<String> stuck = new ArrayList<>();

                for (Map.Entry<Locomotive, List<Edge>> e : layout.getActiveLocomotives().entrySet())
                {
                    List<Edge> path = e.getValue();

                    stuck.add(e.getKey().getName()
                        + " on " + (path == null || path.isEmpty() ? "no path"
                            : path.get(0).getStart().getName() + "->"
                              + path.get(path.size() - 1).getEnd().getName())
                        + " at " + describeLocation(layout, e.getKey()));
                }

                fail("locomotives were still running " + (SETTLE_TIMEOUT_MS / 1000)
                    + "s after the graceful stop.  running=" + layout.isAutoRunning()
                    + ", still active: " + stuck + ".  Arrangement: " + describe(layout) + andTheSeed());
            }

            Thread.sleep(250);
        }
    }

    /**
     * Where a locomotive currently stands, or unknown if no point claims it.
     */
    private static String describeLocation(Layout layout, Locomotive loc)
    {
        for (Point p : layout.getPoints())
        {
            if (loc.equals(p.getCurrentLocomotive())) return p.getName();
        }

        return "unknown";
    }

    /**
     * Where everything currently stands, for failure messages worth reading.
     */
    private static String describe(Layout layout)
    {
        List<String> out = new ArrayList<>();

        for (Point p : layout.getPoints())
        {
            if (p.getCurrentLocomotive() == null) continue;

            Point home = layout.getHomeStation(p.getCurrentLocomotive());

            out.add(p.getCurrentLocomotive().getName() + "@" + p.getName()
                + (home == null ? " (no home)" : home.equals(p) ? "" : " (home " + home.getName() + ")"));
        }

        return out.toString();
    }

    /**
     * Runs autonomy, stops it at an arbitrary moment, and requires everyone to get home again.
     *
     * The arrangement at the moment of the stop is not chosen and not repeatable, which is the whole
     * value: it is how the planner met the shared sensors, the lock edges and the conflicting signal
     * commands that a hand-written fixture never produced.
     */
    @Test
    public void testEveryoneCanGetHomeAfterAutonomyIsStoppedAtRandom() throws Exception
    {
        Layout layout = load();

        // Not necessarily already home.  This assertion used to read ALREADY_HOME, which held only while
        // a home was always the station a locomotive was standing on when the file loaded.  An
        // assignment says where a locomotive *belongs*, which need not be where the file left it - so
        // the operator’s own layout legitimately loads with trains away from home, and requiring
        // otherwise made the feature working look like a test failure.
        //
        // What does have to hold before the rounds begin is that the loaded state is one the planner can
        // work from, or a failure below would belong to the file rather than to the random stop.
        HomeStaging.Outcome loaded = layout.triageReturnToHome();

        if (loaded != HomeStaging.Outcome.ALREADY_HOME)
        {
            assertNull(loaded, "precondition: the loaded graph offers no way home at all - got " + loaded
                + " with " + describe(layout));

            assertTrue(layout.planReturnToHome().isPossible(),
                "precondition: the loaded graph cannot be returned home before any autonomy has run - "
                + describe(layout));
        }

        // The pre-round block above is skipped when already home, and a round that lands at home `continue`s past
        // everything, so nothing counted whether a round ever reached planReturnToHome()/executeTimetable().
        // MUTATION this catches: make Layout.planReturnToHome() always return a plan with isPossible() == false.
        int meaningfulRounds = 0;

        support.TrackWatch watch = new support.TrackWatch(layout);

        for (int round = 1; round <= ROUNDS; round++)
        {
            int seconds = RUN_MIN_SECONDS + RANDOM.nextInt(RUN_MAX_SECONDS - RUN_MIN_SECONDS + 1);

            layout.runLocomotives();

            // The same wait, polled: no two trains may hold one track meanwhile (see support.TrackWatch).
            long until = System.currentTimeMillis() + seconds * 1000L;

            // The last round goes on until two trains have been out together often enough: which routes run is not seeded.
            while (System.currentTimeMillis() < until || round == ROUNDS
                && watch.pollsWithTwoOut() < MIN_POLLS_WITH_TWO_TRAINS
                && System.currentTimeMillis() < until + SETTLE_TIMEOUT_MS)
            {
                try
                {
                    watch.poll();
                }
                catch (AssertionError clash)
                {
                    throw new AssertionError("round " + round + ": " + clash.getMessage() + andTheSeed(), clash);
                }

                Thread.sleep(250);
            }

            // The graceful stop: trains finish the path they are on rather than halting mid-section
            layout.stopLocomotives();
            awaitStopped(layout);

            String arrangement = describe(layout);

            HomeStaging.Outcome trivial = layout.triageReturnToHome();

            if (trivial == HomeStaging.Outcome.ALREADY_HOME)
            {
                // Everything happened to finish where it started; nothing to prove this round
                continue;
            }

            assertNull(trivial,
                "round " + round + ": nothing should have removed the homes - got " + trivial
                + " with " + arrangement);

            meaningfulRounds++;

            HomeStaging.Plan plan = layout.planReturnToHome();

            assertTrue(plan.isPossible(),
                "round " + round + ": no way home from " + arrangement
                + " (outcome " + plan.getOutcome() + ", blocked " + plan.getBlocked() + ")" + andTheSeed());

            layout.loadReturnToHomeTimetable();

            assertTrue(layout.executeTimetable(),
                "round " + round + ": the plan was accepted but a move gave up on the way, from "
                + arrangement + andTheSeed());

            awaitStopped(layout);

            assertEquals(layout.triageReturnToHome(), HomeStaging.Outcome.ALREADY_HOME,
                "round " + round + ": the run finished but not everyone is home - " + describe(layout)
                + ", started from " + arrangement + andTheSeed());
        }

        // MUTATION: cap trains out at one in Layout.isPathClear (`trainsUnderway() >= 1`) and this fails.
        try
        {
            watch.requireOverlap(MIN_POLLS_WITH_TWO_TRAINS);
        }
        catch (AssertionError tooFew)
        {
            throw new AssertionError(tooFew.getMessage() + andTheSeed(), tooFew);
        }

        // The floor: if every round happened to land at home, planReturnToHome() and
        // executeTimetable() were never exercised and this test proved nothing about either of them,
        // however green it reads.  Re-running with a different seed is the escape hatch if this trips.
        assertTrue(meaningfulRounds > 0,
            "every one of the " + ROUNDS + " rounds finished already home by chance, so the planner "
            + "was never actually asked for a plan" + andTheSeed());
    }

    /**
     * The watch the run above leans on does see a clash: two trains handed one edge, or edges that lock each other, or
     * one headed for the square the other stands on, are each named; edges that share nothing pass.
     *
     * MUTATION: drop the `t.getLockEdges().contains(e)` test from `TrackWatch.sharing` and the lock-edge case fails;
     * delete the two `getCurrentLocomotive()` tests from `TrackWatch.clash` and the standing-train case fails.
     */
    @Test
    public void testTheTrackWatchSeesTwoTrainsOnOneTrack() throws Exception
    {
        Layout layout = load();

        List<Locomotive> trains = new ArrayList<>(layout.getLocomotivesToRun());

        assertTrue(trains.size() >= 2, "precondition: the layout puts two trains out");

        Edge locker = null;
        Edge locked = null;
        Edge apart = null;

        for (Edge e : layout.getEdges())
        {
            if (locker == null && !e.getLockEdges().isEmpty())
            {
                locker = e;
                locked = e.getLockEdges().get(0);
            }
        }

        assertNotNull(locker, "precondition: the layout has an edge that locks another");

        for (Edge e : layout.getEdges())
        {
            if (e != locker && e != locked && !locker.getLockEdges().contains(e) && !e.getLockEdges().contains(locker)
                && !locked.getLockEdges().contains(e) && !e.getLockEdges().contains(locked)) apart = e;
        }

        assertNotNull(apart, "precondition: the layout has an edge unrelated to the locking pair");

        Locomotive a = trains.get(0);
        Locomotive b = trains.get(1);
        support.TrackWatch watch = new support.TrackWatch(layout);

        try
        {
            assertSees(layout, watch, a, locker, b, locker, true);
            assertSees(layout, watch, a, locker, b, locked, true);
            assertSees(layout, watch, a, locker, b, apart, false);

            // The second train stands on the first's destination, holding track that is unrelated to the first's
            locker.getEnd().setLocomotive(b);

            assertSees(layout, watch, a, locker, b, apart, true);
        }
        finally
        {
            locker.getEnd().setLocomotive(null);
            layout.getActiveLocomotives().remove(a);
            layout.getActiveLocomotives().remove(b);
        }
    }

    /** Hands each train one edge and says whether the watch objects. */
    private static void assertSees(Layout layout, support.TrackWatch watch, Locomotive a, Edge ea, Locomotive b, Edge eb,
        boolean clash) throws Exception
    {
        layout.getActiveLocomotives().put(a, new ArrayList<>(java.util.Collections.singletonList(ea)));
        layout.getActiveLocomotives().put(b, new ArrayList<>(java.util.Collections.singletonList(eb)));

        String objection = null;

        try
        {
            watch.poll();
        }
        catch (AssertionError e)
        {
            objection = String.valueOf(e.getMessage());
        }

        if (!clash)
        {
            assertNull(objection, "the watch objected to trains that share nothing");
        }
        else
        {
            assertNotNull(objection, "the watch missed " + a.getName() + " on " + ea.getName() + " and " + b.getName()
                + " on " + eb.getName());

            assertTrue(objection.contains(a.getName()) && objection.contains(b.getName()),
                "the watch did not name both trains: " + objection);
        }
    }

    /**
     * A sensor held occupied on the way in makes the plan fail - and releasing it makes it work.
     *
     * The second half is what gives the first half meaning.  A planner that refused everything would
     * satisfy "this must fail" perfectly, so the same arrangement is required to succeed once the
     * obstruction is gone.  That pins the refusal to the sensor rather than to the planner being broken.
     */
    @Test
    public void testASensorHeldOccupiedOnTheWayInMakesTheReturnImpossible() throws Exception
    {
        Layout layout = load();

        // Displace something so that there is a journey to block in the first place
        Locomotive displaced = null;
        Point home = null;
        Point elsewhere = null;

        for (Point p : layout.getPoints())
        {
            if (p.getCurrentLocomotive() == null) continue;
            if (layout.getHomeStation(p.getCurrentLocomotive()) == null) continue;

            for (Point free : layout.getPoints())
            {
                if (free.getCurrentLocomotive() != null || !free.isDestination() || !free.isActive()) continue;
                if (free.equals(p) || free.getS88() == null) continue;

                if (layout.moveLocomotive(p.getCurrentLocomotive().getName(), free.getName(), false))
                {
                    displaced = free.getCurrentLocomotive();
                    home = layout.getHomeStation(displaced);
                    elsewhere = free;
                    break;
                }
            }

            if (displaced != null) break;
        }

        if (displaced == null)
        {
            throw new AssertionError("could not displace any locomotive on this layout, so nothing to block");
        }

        assertNotNull(home.getS88(), "precondition: the home station must have a sensor to hold occupied");

        assertTrue(layout.planReturnToHome().isPossible(),
            displaced.getName() + " should be able to get from " + elsewhere.getName()
            + " back to " + home.getName() + " before anything is blocked");

        // Hold the home station's own sensor occupied.  Nothing the planner can move accounts for it, so
        // it stays blocked for the whole plan - the way an unmodeled obstruction on the track behaves.
        model.setFeedbackState(home.getS88(), true);

        try
        {
            HomeStaging.Plan blockedPlan = layout.planReturnToHome();

            assertFalse(blockedPlan.isPossible(),
                "sensor " + home.getS88() + " is occupied, so nothing can enter " + home.getName()
                + " - the plan must not claim otherwise (got " + blockedPlan.getOutcome() + ")");
        }
        finally
        {
            model.setFeedbackState(home.getS88(), false);
        }

        // The control: same arrangement, obstruction gone, plan works again
        assertTrue(layout.planReturnToHome().isPossible(),
            "releasing sensor " + home.getS88() + " must make the same journey possible again - if not,"
            + " the refusal above proved nothing about the sensor");
    }

    /**
     * A train standing on a square that turns trains can still be brought home (MT-463): the real-railway meeting of
     * the rule `behaviour/return-home.md` section 6, whose two halves `core.testHomeStaging` covers on hand-built
     * fixtures.  The placements are staged through the `moveLocomotive` door the operator uses, and put back.
     *
     * THE CONTROL: each train is asked twice on the same square, as it is and unable to reverse; both must produce a
     * plan.  A train whose own control fails is passed over and named.
     *
     * MUTATION: drop `&& this.movedAlong.containsKey(l)` from `turnedByThePlan` in `HomeStaging` and this goes red on
     * the real railway, together with both claims in `testHomeStaging`.
     */
    @Test
    public void testATrainOnATurningSquareCanStillBeBroughtHome() throws Exception
    {
        Layout layout = load();

        // EVERY SQUARE THAT TURNS A TRAIN ARRIVING AT IT.
        List<Point> turning = new ArrayList<>();

        for (Point p : layout.getPoints())
        {
            if (p.isTerminus() || p.isReversing()) turning.add(p);
        }

        if (turning.isEmpty())
        {
            throw new AssertionError("this configuration has no terminus and no reversing point, so the"
                + " arrangement MT-463 is about cannot exist on it");
        }

        List<String> passedOver = new ArrayList<>();

        int asked = 0;

        for (Locomotive l : new ArrayList<>(layout.getLocomotivesToRun()))
        {
            Point home = layout.getHomeStation(l);
            Point was = standingAt(layout, l);

            // A TRAIN WITH NO HOME IS A DIFFERENT CASE, AND STAGING ONE CREATES THE HOME (`moveLocomotive` calls
            // `claimHome`); `core.testHomeStaging.testATrainWithNoHomeTheRailwayHadOnATerminusCanBeMovedOffIt` holds it
            // (MT-463's step 4).
            if (home == null) continue;

            for (Point onto : turning)
            {
                // AT HOME IS A DIFFERENT CASE and the rule does not reach it: a train resting at its own
                // home is asked for nothing.
                if (home != null && home.isSamePlaceAs(onto)) continue;

                // Not on top of somebody else: a hand placement DISPLACES the occupant, which would be
                // this test rearranging his railway rather than staging one train.
                if (onto.getCurrentLocomotive() != null && !onto.getCurrentLocomotive().equals(l)) continue;

                boolean reversible = l.isReversible();

                boolean moved = false;

                try
                {
                    moved = layout.moveLocomotive(l.getName(), onto.getName(), false);

                    if (!moved) continue;

                    l.setReversible(true);

                    if (!layout.planReturnToHome().isPossible())
                    {
                        passedOver.add(l.getName() + "@" + onto.getName());

                        continue;
                    }

                    l.setReversible(false);

                    asked++;

                    // AND THE STAGING DID NOT MOVE IT: only a locomotive with no home is re-homed by a hand placement,
                    // and those are skipped above; this keeps the assertion below about the arrangement it names.
                    assertTrue(home.isSamePlaceAs(layout.getHomeStation(l)),
                        "staging " + l.getName() + " on " + onto.getName() + " moved its home from "
                        + home.getName() + " to " + layout.getHomeStation(l)
                        + ", so the plan below is judged against a home this test created");

                    HomeStaging.Plan plan = layout.planReturnToHome();

                    assertTrue(plan.isPossible(),
                        l.getName() + " cannot reverse and is standing on " + onto.getName()
                        + ", which turns a train arriving at it - and Return Home refuses to move it,"
                        + " although the same arrangement plans perfectly well for a train that may"
                        + " reverse.  A train the PLAN turns owes its next move to its home; one the"
                        + " railway was already holding there moves as before (MT-463, RTX-B1)."
                        + "  Outcome " + plan.getOutcome() + ", blocked " + plan.getBlocked()
                        + ", home " + (home == null ? "(none)" : home.getName())
                        + ", arrangement " + describe(layout) + andTheSeed());
                }
                finally
                {
                    l.setReversible(reversible);

                    // BACK WHERE IT WAS, so the next locomotive is staged against the configuration's arrangement.  A
                    // train the configuration had NOWHERE is taken off the square instead of being left on it.
                    if (moved && was != null) layout.moveLocomotive(l.getName(), was.getName(), false);

                    if (moved && was == null) onto.setLocomotive(null);
                }

                break;
            }
        }

        // THE FLOOR: every train could have been passed over by its own control, or never staged at all, which would
        // leave this green having asked nothing.
        assertTrue(asked > 0,
            "no train could be staged on a turning square at all, so the rule this is about was never"
            + " reached.  Passed over: " + passedOver + ", arrangement " + describe(layout)
            + andTheSeed());
    }

    /**
     * The Point a locomotive stands on, or null.
     *
     * @param layout the railway
     * @param loc the locomotive
     * @return where it stands
     */
    private static Point standingAt(Layout layout, Locomotive loc)
    {
        for (Point p : layout.getPoints())
        {
            if (loc.equals(p.getCurrentLocomotive())) return p;
        }

        return null;
    }
}
