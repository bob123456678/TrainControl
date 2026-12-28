package core;

import static org.testng.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.RunControl;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Components;

/**
 * Skip Missed Sensors (FR-320), on a run whose sensors the test trips one by one, as a user clicks
 * them: off, a later sensor leaves the train waiting for the next one; on, a press of a later sensor on the route moves
 * the train up to it, and the destination's alone arrives.  P0 to P5, ten units a rail, a one-unit train.
 */
public class testALaterSensorCountsTheTrain
{
    private static MarklinControlStation model;

    private static support.LayoutSandbox sandbox;

    private static final List<String> logged = new java.util.concurrent.CopyOnWriteArrayList<>();

    private static final java.util.logging.Handler tap = support.LogTap.messagesInto(logged);

    /** On the first rail, so whether the run still claims it says whether it was cleared behind the train. */
    private static MarklinAccessory behind;

    /** What the start of a station without a window left the option at. */
    private static boolean onAfterStart;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Layout.COUNT_LATER_SENSORS = false;
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulatedInDebug();
        model.stop();
        onAfterStart = Layout.COUNT_LATER_SENSORS;

        java.util.logging.Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);

        // Nothing else in test/core uses this address; this class gets its own JVM in the battery.
        behind = model.newSwitch(233, Accessory.accessoryDecoderType.MM2, false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Layout.COUNT_LATER_SENSORS = false;
        java.util.logging.Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);

        if (model != null) model.stop();

        if (sandbox != null) sandbox.close();
    }

    /**
     * A program that drives trains without the window starts with the option off, whatever the preference says (FR-373): its
     * author never saw the menu.
     *
     * MUTATION: start `Layout.COUNT_LATER_SENSORS` true, or read the preference into it as a station starts, and this fails.
     */
    @Test
    public void testAProgramWithoutTheWindowStartsWithItOff() throws Exception
    {
        assertFalse(onAfterStart, "a station without a window turned the option on");

        List<java.net.URL> here = new ArrayList<>();

        for (String entry : System.getProperty("java.class.path").split(java.io.File.pathSeparator))
        {
            here.add(new java.io.File(entry).toURI().toURL());
        }

        // Loaded afresh, as a program just started has it
        try (java.net.URLClassLoader fresh = new java.net.URLClassLoader(here.toArray(new java.net.URL[0]),
            ClassLoader.getSystemClassLoader().getParent()))
        {
            Class<?> loaded = Class.forName(Layout.class.getName(), true, fresh);

            assertNotSame(loaded, Layout.class, "precondition: not loaded afresh");
            assertFalse(loaded.getField("COUNT_LATER_SENSORS").getBoolean(null), "a program starts with the option on");
        }
    }

    /**
     * Off: P3 pressed first leaves the train waiting at P0 for P1, and the presses in order still bring it in.
     *
     * MUTATION: look at the sensors ahead whatever the option says, or do not wait for the destination's own sensor, and
     * this fails.
     */
    @Test
    public void testOffALaterSensorLeavesTheTrainWaiting() throws Exception
    {
        try (Run run = new Run(23000, 1, false, false, -1).start())
        {
            run.press(3);

            assertFalse(Components.waitFor(() -> run.reached().size() >= 2, 1000), "with the option off P3 counted the train past P1 and P2");

            run.release(3);

            for (int k = 1; k < 5; k++)
            {
                run.press(k);

                assertEquals(run.reachedAfter(k + 1, 3000).split(" ").length, k + 1, "P" + k + " in order did not count");
            }

            assertFalse(Components.waitFor(() -> !run.driving.isAlive(), 300), "the train arrived with P5 not pressed");
            run.press(5);

            assertEquals(run.arrived(), Boolean.TRUE, "the presses in order no longer bring the train in");
        }
    }

    /**
     * On, non-atomic: P3 pressed while the run waits for P1 counts P1, P2 and P3 reached, hands back the rails the
     * tail has passed, says so in one log line naming P3's sensor and the two passed, and drives at P4's speed; the
     * destination's sensor alone then arrives.
     *
     * MUTATION: count the train one point short of the press (`reachedBy` = the point before), and the rails stay held;
     * or list the sensors of the points with none in the line, and it does not name the two passed.
     */
    @Test
    public void testOnALaterSensorMovesTheTrainUpToIt() throws Exception
    {
        try (Run run = new Run(23100, 2, true, false, -1).start())
        {
            run.press(3);

            assertEquals(run.reachedAfter(4, 3000), "P0 P1 P2 P3", "P3 pressed did not move the train up to it");

            assertTrue(run.rail.releasedBehind(run.loc).contains(run.path.get(0))
                && run.rail.releasedBehind(run.loc).contains(run.path.get(1)), "the rails behind the one-unit train were"
                + " not handed back at P3: " + run.rail.releasedBehind(run.loc));

            String line = I18n.f("autolayout.log.countedAtALaterSensor", run.loc.getName(), run.sensors[3],
                run.sensors[1] + ", " + run.sensors[2]);

            assertEquals(java.util.Collections.frequency(logged, line), 1, "one line should say P3's press passed P1 and P2: "
                + logged);

            assertEquals(run.speedAfter(15, 2000), 15, "the train does not drive at P4's half speed after P3");

            run.press(5);

            assertEquals(run.arrived(), Boolean.TRUE, "the destination's sensor alone did not bring the train in");
        }
    }

    /**
     * On, atomic: the same press clears the first rail's accessory for other routes, as passing P3 in order does; and
     * the destination's sensor, pressed only a moment, arrives: its press was the arrival, not waited for again.
     *
     * MUTATION: credit no sensor at the point pressed (`seenHere` false there), and the first rail is still claimed;
     * or wait for the destination's sensor again after its press counted, and the train never arrives.
     */
    @Test
    public void testOnAnAtomicRouteIsClearedBehindTheTrainToo() throws Exception
    {
        try (Run run = new Run(23200, 3, true, true, -1).start())
        {
            assertTrue(run.rail.getActiveAccs().contains(behind), "precondition: the run does not claim the first rail");

            run.press(3);

            assertEquals(run.reachedAfter(4, 3000), "P0 P1 P2 P3", "P3 pressed did not move the train up to it");
            assertFalse(run.rail.getActiveAccs().contains(behind), "the first rail is still claimed with the train at P3");
            assertTrue(run.rail.releasedBehind(run.loc).isEmpty(), "an atomic route handed rails back on the way");

            // Let go as soon as the press has counted (P4 reached): a second wait on it would never end.
            run.press(5);
            Components.waitFor(() -> run.reached().size() >= 5 || !run.driving.isAlive(), 3000);
            run.release(5);

            assertEquals(run.arrived(), Boolean.TRUE, "the destination's sensor, pressed a moment, did not bring the train"
                + " in");
        }
    }

    /**
     * On, with P2 a turn: P3 (past the turn) makes no progress; P2 does, and the train turns there.
     *
     * MUTATION: look past a point the journey may turn at, and P3 moves the train.
     */
    @Test
    public void testOnAPressPastATurnMakesNoProgress() throws Exception
    {
        try (Run run = new Run(23300, 4, true, false, 2).start())
        {
            Locomotive.locDirection facing = run.loc.getDirection();

            run.press(3);

            assertFalse(Components.waitFor(() -> run.reached().size() >= 2, 1000), "P3, past the turn at P2, moved the train");

            run.press(2);

            assertEquals(run.reachedAfter(3, 3000), "P0 P1 P2", "P2 pressed did not move the train up to the turn");
            assertNotEquals(run.directionAfter(facing, 3000), facing, "the train did not turn at P2");
        }
    }

    /**
     * On, with P2 a turn: no progress for a sensor off the route or behind the train, nor for P4, pressed before the turn
     * and so occupied as the wait for P3 begins, until it reads clear and is pressed again.
     *
     * MUTATION: count a sensor already occupied as the wait begins, and P4 moves the train.
     */
    @Test
    public void testOnOnlyAPressOnTheRouteAheadCounts() throws Exception
    {
        try (Run run = new Run(23400, 5, true, false, 2).start())
        {
            run.press(6);
            run.press(4);

            assertFalse(Components.waitFor(() -> run.reached().size() >= 2, 1000), "a sensor off the route, or P4 past the turn, moved the"
                + " train");

            run.press(1);

            assertEquals(run.reachedAfter(2, 3000), "P0 P1", "precondition: P1 in order did not move the train");

            run.press(0);

            assertFalse(Components.waitFor(() -> run.reached().size() >= 3, 1000), "the sensor behind the train moved it");

            run.press(2);

            assertEquals(run.reachedAfter(3, 3000), "P0 P1 P2", "precondition: P2 in order did not move the train");
            assertFalse(Components.waitFor(() -> run.reached().size() >= 4, 1000), "P4, occupied since before the wait for P3, moved"
                + " the train");

            run.release(4);

            // Long enough for the run to see it clear: a let-go is no press.
            assertFalse(Components.waitFor(() -> run.reached().size() >= 4, 300), "P4 let go moved the train");
            run.press(4);

            assertEquals(run.reachedAfter(5, 3000), "P0 P1 P2 P3 P4", "P4 pressed again did not count");
        }
    }

    /**
     * A send by hand, its operator asked about turning at P2: P3 makes no progress until P2 is passed; then P4 counts.
     * And a timetable's journey counts at a later sensor too.
     *
     * MUTATION: ask only `isReversing` where the journey may turn, and P3 moves the hand-sent train past P2.
     */
    @Test
    public void testOnEveryKindOfJourneyCounts() throws Exception
    {
        Layout.ReversalPolicy asked = new Layout.ReversalPolicy()
        {
            @Override
            public boolean shouldReverse(Locomotive loc, Point at)
            {
                return false;
            }

            @Override
            public boolean asksAbout(Point at)
            {
                return "P2".equals(at.getName());
            }
        };

        try (Run run = new Run(23500, 6, true, false, -1)
            .start(r -> r.rail.journeys().executePathByHand(r.path, r.loc, 30, asked, -1)))
        {
            run.press(3);

            assertFalse(Components.waitFor(() -> run.reached().size() >= 2, 1000), "P3 moved a hand-sent train past where its operator"
                + " is asked");

            run.release(3);
            run.press(2);

            assertEquals(run.reachedAfter(3, 3000), "P0 P1 P2", "P2 did not move the hand-sent train");

            // P4 comes into view here, and must read clear as long as a press must hold
            assertFalse(Components.waitFor(() -> run.reached().size() >= 4, 300), "the hand-sent train went on past P2 unpressed");
            run.press(4);

            assertEquals(run.reachedAfter(5, 3000), "P0 P1 P2 P3 P4", "P4 did not count once P2 was passed");
        }

        try (Run run = new Run(23600, 7, true, false, -1)
            .start(r -> r.rail.executePath(r.path, r.loc, 30, new TimetablePath(r.loc, r.path, 0))))
        {
            run.press(5);

            assertEquals(run.arrived(), Boolean.TRUE, "a timetable's journey did not arrive at its destination's sensor");
        }
    }

    /** What each script of `play` leaves behind: the option, the turn, the sensors, the steps, where it leaves the train. */
    @DataProvider
    public Object[][] scripts()
    {
        return new Object[][] {
            // MUTATION: look ahead at a sensor the train has passed, and it is counted at P4 with its cars on P1
            {"its own axle on P1, whose sensor is P4's too, moves nothing", true, -1, "012315", "+1 500 -1 300 +1 900", "P0 P1"},
            {"the destination's sensor brings it in there", true, -1, "012315", "+1 500 -1 300 +1 900 +5 900", "arrived"},

            // MUTATION: keep the sensors passed through the turn, or forget the turn's own
            {"at a turn its last cars on P2 move nothing", true, 2, "012321", "+1 400 -1 +2 400 -2 400 +2 900", "P0 P1 P2, 1 freed"},
            {"P1, passed before the turn, counts after it", true, 2, "012321", "+1 400 -1 +2 400 -2 400 +1 900", "arrived"},

            // MUTATION: forget at each wait which sensors had read clear
            {"the destination pressed during P3's check counts", true, -1, "012345", "+3 120 +5 900", "arrived"},
            {"the destination pressed as P1's callback runs counts", true, -1, "012345", "callback +1 350 +5 5000", "arrived"},

            // MUTATION: check a later sensor by standing on it for its 201 ms, and P1's press goes by meanwhile
            {"P1 held 250 ms counts though P3 blips during it", true, -1, "012345", "+1 170 +3 80 -3 -1 900", "P0 P1"},
            {"P1 held 300 ms counts though P3 blipped before it", true, -1, "012345", "+3 40 -3 +1 300 -1 900", "P0 P1"},

            // MUTATION: ask whether the journey was ended before the hold only
            {"a journey ended during P5's check has not arrived", true, -1, "012345", "+5 80 end 900", "ended"},

            // MUTATION: count a press without its hold
            {"P2 occupied for 40 ms, shorter than a press, moves nothing", true, 2, "012345", "+2 40 -2 900", "P0"},

            // MUTATION: take one clear reading for clear
            {"P4 clear for 30 ms, as between two wagons, moves nothing", true, 2, "012345", "+4 +2 700 -4 30 +4 900", "P0 P1 P2, 1 freed"},

            // MUTATION: read the option once per wait
            {"turned on as the train waits, P3 counts", false, -1, "012345", "on +3 900", "P0 P1 P2 P3, 2 freed"},
            {"turned off as the train waits, P3 counts no more", true, -1, "012345", "off +3 900", "P0"},

            // MUTATION: count a repeated sensor at its last appearance
            {"the sensor of P2 and P4 counts at P2", true, -1, "012325", "+2 900", "P0 P1 P2, 1 freed"}
        };
    }

    /** Where each script leaves the train; the mutation each group of them catches is above it. */
    @Test(dataProvider = "scripts")
    public void testWhereAScriptOfPressesLeavesTheTrain(String what, boolean on, int turnAt, String at, String steps, String left)
        throws Exception
    {
        assertEquals(play(on, turnAt, at, steps), left, what);
    }

    /**
     * On, a sensor ahead that reads occupied for an instant, just as the wait looks, answers for nothing: the train is
     * not recorded at P1, whose sensor never read occupied.
     *
     * MUTATION: ask a second time which sensor ended the wait, and take none for the next one's.
     */
    @Test
    public void testOnAnInstantOfALaterSensorIsNoAnswer() throws Exception
    {
        java.util.concurrent.atomic.AtomicInteger looks = new java.util.concurrent.atomic.AtomicInteger();
        String[] at = new String[1];
        Locomotive scripted = new org.traincontrol.marklin.MarklinLocomotive(model, 77, Locomotive.decoderType.MM2, "FR-320 scripted")
        {
            @Override
            public boolean getFeedbackState(String name)
            {
                return name.equals(at[0]) && looks.getAndUpdate(n -> Math.max(0, n - 1)) > 0;
            }
        };

        try (Run run = new Run(23800, scripted, true, false, -1, 0, 1, 2, 3, 4, 5).start())
        {
            at[0] = run.sensors[3];
            looks.set(2);
            Locomotive.wakeEveryWait();

            assertFalse(Components.waitFor(() -> run.reached().size() >= 2, 1000), "an instant of P3 counted the train at "
                + run.reached());
            assertEquals(looks.get(), 0, "precondition: the wait never looked at P3");
        }
    }

    /**
     * On, a route asking whether the train is at P3 as P3's press is checked is told yes, as it is for the next sensor.
     *
     * With no sensor pressed it is not kept waiting.
     *
     * MUTATION: wait only for the sensor the run waits for (`aLaterSensorIsPressed` false), and it is told no.
     */
    @Test
    public void testOnARouteAskingAtTheSensorPressedIsToldYes() throws Exception
    {
        try (Run run = new Run(24400, 14, true, false, -1).start())
        {
            long asked = System.currentTimeMillis();
            run.rail.journeys().waitForTheRunToRecord(run.loc, 3000);
            assertTrue(System.currentTimeMillis() - asked < 400, "with no sensor pressed a route was kept waiting");

            run.press(3);

            assertTrue(org.traincontrol.model.ViewListener.trainStandsAt(run.rail, run.loc, run.sensors[3]), "the train is not at P3, whose"
                + " press moves it there");

            // Occupied and never counted: the answer is no, and does not take the three seconds a run may
            run.release(3);
            Layout.COUNT_LATER_SENSORS = false;
            run.press(5);
            assertFalse(Components.waitFor(() -> run.reached().size() >= 5, 300), "P5 counted with the option off");
            Layout.COUNT_LATER_SENSORS = true;
            asked = System.currentTimeMillis();

            assertFalse(org.traincontrol.model.ViewListener.trainStandsAt(run.rail, run.loc, run.sensors[5]), "the train is at P5 already");
            assertTrue(System.currentTimeMillis() - asked < 2000, "a sensor no press counts at held the answer up "
                + (System.currentTimeMillis() - asked) + " ms");
        }
    }

    /**
     * On, a route asking whether the train is at P1, which its way passed, turned at P3 and comes back to, is told yes as
     * P1's press is checked.  Its own cars on P1 before the turn, or after it on P2, behind for good, and P3, where it
     * turned, keep no route waiting (OB-726).
     *
     * MUTATION: in `Journeys.aLaterSensorIsPressed`, count a point ever reached as passed (`lastIndexOf` below 0), and it
     * is told no; count none (drop `lastIndexOf`), drop the `- 1`, or read the route from its start, and a route is kept waiting.
     */
    @Test
    public void testOnARouteAskingAtASensorTheWayComesBackToIsToldYes() throws Exception
    {
        try (Run run = new Run(25200, 14, true, false, 3))
        {
            run.path.set(4, run.rail.createEdge("P4", "P1"));
            run.path.add(run.rail.createEdge("P1", "P3"));
            run.path.add(run.rail.createEdge("P3", "P5"));
            for (Edge e : run.path) e.setLength(10);

            run.start().press(1);
            assertEquals(run.reachedAfter(2, 5000), "P0 P1", "precondition: the way to P1");
            assertNotAtNorKeptWaiting(run, 2);

            run.release(1);
            run.press(2);
            run.reachedAfter(3, 5000);
            run.press(3);
            assertEquals(run.reachedAfter(4, 5000), "P0 P1 P2 P3", "precondition: the way to P3");
            assertFalse(Components.waitFor(() -> run.reached().size() >= 5, 1000), "the train went on with no sensor pressed");
            assertNotAtNorKeptWaiting(run, 4);

            run.release(3);
            run.press(1);
            assertTrue(org.traincontrol.model.ViewListener.trainStandsAt(run.rail, run.loc, run.sensors[1]), "the train is not at P1, whose"
                + " press moves it there");
            assertEquals(run.reachedAfter(6, 5000), "P0 P1 P2 P3 P4 P1", "precondition: the way back to P1");
        }
    }

    /** The answer is no, and at once: a press that may count holds it up for three times as long as one must last. */
    private static void assertNotAtNorKeptWaiting(Run run, int k)
    {
        long asked = System.currentTimeMillis();

        assertFalse(org.traincontrol.model.ViewListener.trainStandsAt(run.rail, run.loc, run.sensors[k]), "the train is at P" + k);
        assertTrue(System.currentTimeMillis() - asked < 400, "asked of P" + k + ", a sensor passed kept a route waiting");
    }

    /**
     * On, a hand send over P2, whose square has a turning copy its operator may choose: P3 makes no progress before P2.
     *
     * MUTATION: ask `mayTurnHere` only what the operator is asked about and the point itself, and P3 moves the train.
     */
    @Test
    public void testOnAHandSendIsNotCountedPastASquareItMayTurnAt() throws Exception
    {
        Layout.ReversalPolicy keeps = (loc, at) -> false;

        try (Run run = new Run(24800, model.getLocByName(model.getLocList().get(18)), true, false, -1, 0, 1, 2, 3, 4, 5))
        {
            run.rail.createPoint("P2 turning", false, run.sensors[2]).setReversing(true);
            for (String copy : new String[] {"P2", "P2 turning"}) run.rail.getPoint(copy).setBlock("FR-320 P2");

            run.start(r -> r.rail.journeys().executePathByHand(r.path, r.loc, 30, keeps, -1));
            run.press(3);

            assertFalse(Components.waitFor(() -> run.reached().size() >= 2, 1000), "P3 moved a hand-sent train past a square it may turn at");
        }
    }

    private static int played = 0;

    /**
     * Sends the next train over P0 to P5, each on the sensor `at` gives, and does each step while it runs: "+3" occupies
     * sensor 3, "-3" clears it, "500" lets the run go on for so many ms, "on" and "off" turn the option, "callback" gives
     * the train one of 500 ms at each point, "end" ends its journey stopped.  Says where the train then is, and how many
     * rails are freed behind it.  A busy computer can stretch a pause meant to be shorter than a press past the 201 ms
     * one takes: such a run says nothing and is played again.
     */
    private static String play(boolean on, int turnAt, String at, String steps) throws Exception
    {
        for (int go = 0; go < 5; go++)
        {
            String left = playOnce(on, turnAt, at, steps);
            if (left != null) return left;
        }

        throw new AssertionError("precondition: this computer stretched a short pause of \"" + steps + "\" five times");
    }

    /** The same, once: null when a pause was stretched. */
    private static String playOnce(boolean on, int turnAt, String at, String steps) throws Exception
    {
        boolean stretched = false;
        Locomotive train = model.getLocByName(model.getLocList().get(20 + ++played));

        try (Run run = new Run(26000 + 100 * played, train, on, false, turnAt, at.chars().map(c -> c - '0').toArray()).start())
        {
            int before = train.getNumPaths();

            for (String step : steps.split(" "))
            {
                switch (step)
                {
                    case "on": Layout.COUNT_LATER_SENSORS = true; break;
                    case "off": Layout.COUNT_LATER_SENSORS = false; break;
                    case "callback": train.setCallback(Layout.CB_ROUTE_PROG, l -> l.delay(500)); break;
                    case "end": run.rail.stopEveryTrainWhereItIs(); run.rail.runs().endTheStoppedJourneys(); break;
                    default:
                        int n = Integer.parseInt(step);

                        if (step.startsWith("+")) run.press(n);
                        else if (n < 0) run.release(-n);
                        else
                        {
                            long from = System.nanoTime();
                            Components.waitFor(() -> !run.driving.isAlive(), n);
                            stretched |= n <= Locomotive.FEEDBACK_DURATION_THRESHOLD && System.nanoTime() - from > (n + 60) * 1000000L;
                        }
                }
            }

            if (stretched) return null;
            if (!run.driving.isAlive()) return train.getNumPaths() > before ? "arrived" : "ended";

            int freed = run.rail.releasedBehind(run.loc).size();

            return String.join(" ", run.reached()) + (freed == 0 ? "" : ", " + freed + " freed");
        }
        finally
        {
            train.setCallback(Layout.CB_ROUTE_PROG, l -> { });
        }
    }

    /** A railway P0 to P5 on sensors base to base + 5 (base + 6 off the route), and one train's run along it. */
    private static final class Run implements AutoCloseable
    {
        final Layout rail = new Layout(model);
        final List<Edge> path = new ArrayList<>();
        final Locomotive loc;
        final String[] sensors = new String[7];
        final Integer lengthWas;
        final boolean countingWas = Layout.COUNT_LATER_SENSORS;
        final boolean validatingWas = Layout.PATH_INTEGRITY_VALIDATION;
        final AtomicReference<Boolean> done = new AtomicReference<>();
        Thread driving;

        Run(int base, int train, boolean on, boolean atomic, int turnAt) throws Exception
        {
            this(base, model.getLocByName(model.getLocList().get(train)), on, atomic, turnAt, 0, 1, 2, 3, 4, 5);
        }

        /** The same for this train, each point on the sensor numbered `at`. */
        Run(int base, Locomotive train, boolean on, boolean atomic, int turnAt, int... at) throws Exception
        {
            loc = train;
            lengthWas = loc.getTrainLength();
            loc.setSpeed(0);
            loc.setTrainLength(1);

            for (int k = 0; k < 7; k++)
            {
                sensors[k] = model.newFeedback(base + k, null).getName();
                model.setFeedbackState(sensors[k], false);
            }

            // The test reports the sensors itself, which a simulation would otherwise do (FR-267)
            rail.setSimulate(false);
            rail.setAtomicRoutes(atomic);
            rail.setMinDelay(0);
            rail.setMaxDelay(0);

            for (int k = 0; k <= 5; k++) rail.createPoint("P" + k, k == 0 || k == 5, sensors[at[k]]);

            for (int k = 0; k < 5; k++)
            {
                path.add(rail.createEdge("P" + k, "P" + (k + 1)));
                path.get(k).setLength(10);
            }

            if (turnAt > 0) rail.getPoint("P" + turnAt).setReversing(true);

            rail.getPoint("P4").setSpeedMultiplier(0.5);
            path.get(0).addConfigCommand(behind.getName(), Accessory.accessorySetting.STRAIGHT);

            // Nobody answers for the switch on the first rail here
            Layout.PATH_INTEGRITY_VALIDATION = false;
            Layout.COUNT_LATER_SENSORS = on;
            rail.runs().makeCurrent();
            rail.getPoint("P0").setLocomotive(loc);
        }

        /** Sends the train as autonomy does. */
        Run start() throws Exception
        {
            return start(r -> r.rail.executePath(r.path, r.loc, 30, null));
        }

        /** Sends the train through `door` on its own thread and waits until it drives. */
        Run start(Function<Run, Boolean> door) throws Exception
        {
            driving = new Thread(() -> done.set(door.apply(this)), "later-sensor-" + loc.getName());
            driving.setDaemon(true);
            driving.start();

            Components.waitFor(() -> loc.getSpeed() > 0 && rail.getActiveLocomotives().containsKey(loc), 10000);

            assertTrue(rail.getActiveLocomotives().containsKey(loc), "precondition: the train was not sent: "
                + Layout.getLastError());

            // Each sensor ahead must have read clear as long as a press must hold
            assertFalse(Components.waitFor(() -> reached().size() >= 2, 300), "the train went on with no sensor pressed");

            return this;
        }

        void press(int k)
        {
            model.setFeedbackState(sensors[k], true);
        }

        void release(int k)
        {
            model.setFeedbackState(sensors[k], false);
        }

        /** The points reached, once there are `count` or `ms` have passed. */
        String reachedAfter(int count, long ms)
        {
            Components.waitFor(() -> reached().size() >= count, ms);

            return String.join(" ", reached());
        }

        List<String> reached()
        {
            List<String> names = new ArrayList<>();
            List<Point> milestones = rail.getReachedMilestones(loc);

            if (milestones != null) for (Point p : milestones) names.add(p.getName());

            return names;
        }

        int speedAfter(int speed, long ms)
        {
            Components.waitFor(() -> loc.getSpeed() == speed, ms);

            return loc.getSpeed();
        }

        Locomotive.locDirection directionAfter(Locomotive.locDirection was, long ms)
        {
            Components.waitFor(() -> loc.getDirection() != was, ms);

            return loc.getDirection();
        }

        /** What the run returned, once it has ended, or null if it is still under way after five seconds. */
        Boolean arrived() throws InterruptedException
        {
            driving.join(5000);

            return done.get();
        }

        @Override
        public void close() throws Exception
        {
            RunControl.retireEveryLayout();

            if (driving != null) driving.join(10000);

            for (String s : sensors) model.setFeedbackState(s, false);

            Layout.COUNT_LATER_SENSORS = countingWas;
            Layout.PATH_INTEGRITY_VALIDATION = validatingWas;
            loc.setSpeed(0);
            loc.setTrainLength(lengthWas);
        }
    }
}
