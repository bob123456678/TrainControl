package core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * A timetable played and saved (FR-213), on `single-switch`, simulated: the gap before an entry, entries in order
 * (one at a time or not), an entry that cannot run, one bad entry in a saved timetable, and the turn flag through a
 * save.  Two legs for one train: WestEnd to the copy of Approach it arrives on, then on to MainPlatform.
 *
 * @author Adam
 */
public class testATimetableAtRunTime
{
    private static support.Scenario scenario;
    private static MarklinControlStation model;
    private static Locomotive train;

    private static final List<String> LOGGED = Collections.synchronizedList(new ArrayList<String>());
    private static final java.util.logging.Handler tap = support.LogTap.messagesInto(LOGGED);

    private static JSONObject pristine;

    private static final java.util.logging.Logger STATION_LOG
        = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        STATION_LOG.addHandler(tap);

        scenario = support.Scenario.openSimulated("single-switch");
        model = scenario.getModel();
        model.stop();
        train = scenario.newTrain("Timetable train", 2301);
        pristine = scenario.getSession().edits().snapshotSetup();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        STATION_LOG.removeHandler(tap);

        if (scenario != null) scenario.close();
    }

    @BeforeMethod
    public void aFreshSetup() throws Exception
    {
        LOGGED.clear();

        scenario.getSession().edits().restoreSetup(new JSONObject(pristine.toString()));
    }

    /** The name of the Approach copy a train from WestEnd arrives on, by the rail. */
    private static String middle() throws Exception
    {
        Layout railway = scenario.buildSimulated();

        for (Edge e : railway.getNeighbors(railway.getPoint("WestEnd"))) return e.getEnd().getName();

        throw new AssertionError("WestEnd leads nowhere");
    }

    private static JSONObject entry(String loc, long gapMillis, String... stations)
    {
        JSONArray path = new JSONArray();

        for (int i = 0; i + 1 < stations.length; i++)
        {
            path.put(new JSONObject().put("start", stations[i]).put("end", stations[i + 1]));
        }

        return new JSONObject().put("loc", loc).put("executionTime", 0L).put("secondsToNext", gapMillis)
            .put("path", path);
    }

    /** The railway built from a setup holding exactly these entries as its timetable, the log cleared first. */
    private static Layout saved(JSONObject... entries) throws Exception
    {
        scenario.getSession().fold().setGlobal("timetable", new JSONArray(java.util.Arrays.asList(entries)));

        LOGGED.clear();

        return scenario.buildSimulated();
    }

    /** The two legs as a saved timetable, the second held back `gap` milliseconds. */
    private static Layout twoLegs(long gap) throws Exception
    {
        String middle = middle();

        scenario.getSession().fold().setGlobal("timetable", new JSONArray()
            .put(entry(train.getName(), 0, "WestEnd", middle))
            .put(entry(train.getName(), gap, middle, "MainPlatform")));

        Layout railway = scenario.buildSimulated();

        assertEquals(railway.getTimetable().size(), 2, "the timetable did not load: " + LOGGED);

        railway.getPoint("WestEnd").setLocomotive(train);

        return railway;
    }

    private static void play(Layout railway) throws Exception
    {
        assertTrue(railway.executeTimetable(), "the timetable stopped: " + railway.whyTheTimetableStopped());

        assertTrue(support.Components.waitFor(() -> !railway.isRunning(), 60000), "the timetable did not finish");
    }

    private static String starting(TimetablePath entry)
    {
        return I18n.f("autolayout.infoStartingTimetableRoute", entry.toString());
    }

    /** The copy of Approach a train from BranchPlatform arrives on. */
    private static String fromTheBranch() throws Exception
    {
        String middle = middle();

        for (Point p : scenario.buildSimulated().getPoints())
        {
            if (p.getName().startsWith("Approach") && !p.getName().equals(middle)) return p.getName();
        }

        throw new AssertionError("Approach is not split");
    }

    /**
     * Plays the timetable with `gone` at BranchPlatform, deletes it once `when` holds, as a program would, and waits for
     * the timetable's train at MainPlatform and the run's end; a run left going is stopped for the next claim.
     */
    private static void deleteDuringTheRun(Layout railway, Locomotive gone, java.util.function.BooleanSupplier when)
        throws Exception
    {
        assertEquals(railway.getTimetable().size(), 3, "the timetable did not load: " + LOGGED);

        railway.getPoint("WestEnd").setLocomotive(train);
        railway.getPoint("BranchPlatform").setLocomotive(gone);

        TimetablePath second = railway.getTimetable().get(1);
        Thread run = new Thread(railway::executeTimetable);
        run.start();

        try
        {
            assertTrue(support.Components.waitFor(when, 60000), "the moment to delete never came: " + LOGGED);
            assertEquals(second.getExecutionTime(), 0L, "precondition: the second entry started before the deletion");

            railway.locDeleted(gone);

            assertTrue(support.Components.waitFor(() -> railway.getLocomotiveLocation(train) != null
                && "MainPlatform".equals(railway.getLocomotiveLocation(train).getName()), 60000),
                "the timetable's train never reached MainPlatform: " + LOGGED);
            assertTrue(support.Components.waitFor(() -> !railway.isRunning(), 20000),
                "the run never ended after a train in it was deleted: " + LOGGED);
        }
        finally
        {
            railway.stopLocomotives();
            run.join(30000);
        }
    }

    /**
     * An entry's gap holds it back from the start of the one before, and no entry starts before the one it follows.
     *
     * MUTATION: drop the `getSecondsToNext` wait in `TimetableRun.executeTimetableInternal` and this fails: the second leg
     * starts as soon as the first has set off.
     */
    @Test(timeOut = 120000)
    public void testAnEntrysGapIsKept() throws Exception
    {
        Layout railway = twoLegs(3000);

        play(railway);

        List<TimetablePath> table = railway.getTimetable();

        assertEquals(railway.getLocomotiveLocation(train).getName(), "MainPlatform", "the train did not get there");

        long between = table.get(1).getExecutionTime() - table.get(0).getExecutionTime();

        assertTrue(between >= 2800, "the second entry started " + between + " ms after the first, not after its gap");
        assertTrue(between < 20000, "the second entry waited far beyond its gap: " + between + " ms");
    }

    /**
     * Played in order whichever way it is run; run one at a time, the second entry does not start until the first
     * train has arrived.
     *
     * MUTATION: drop the `timetableSequential` wait in `TimetableRun.executeTimetableInternal` and the sequential half fails.
     */
    @Test(timeOut = 120000)
    public void testEntriesPlayInOrderAndOneAtATimeWhenAsked() throws Exception
    {
        for (boolean sequential : new boolean[] {false, true})
        {
            LOGGED.clear();

            scenario.getSession().edits().restoreSetup(new JSONObject(pristine.toString()));

            Layout railway = twoLegs(0);

            railway.setTimetableSequential(sequential);

            // Whether the train is still on its way, read as the second entry's start is logged, so no poll can see it late
            List<Boolean> whereItStood = Collections.synchronizedList(new ArrayList<Boolean>());

            java.util.Map<?, ?> active = (java.util.Map<?, ?>) support.Reflect.get(Layout.class, railway,
                "activeLocomotives");

            java.util.logging.Handler watch = new java.util.logging.Handler()
            {
                @Override
                public void publish(java.util.logging.LogRecord record)
                {
                    if (starting(railway.getTimetable().get(1)).equals(record.getMessage()))
                    {
                        whereItStood.add(active.containsKey(train));
                    }
                }

                @Override
                public void flush()
                {
                }

                @Override
                public void close()
                {
                }
            };

            STATION_LOG.addHandler(watch);

            try
            {
                play(railway);
            }
            finally
            {
                STATION_LOG.removeHandler(watch);
            }

            List<TimetablePath> table = railway.getTimetable();

            int first = LOGGED.indexOf(starting(table.get(0)));
            int second = LOGGED.indexOf(starting(table.get(1)));

            assertTrue(first >= 0 && second > first, "sequential " + sequential + ": the entries did not start in order: "
                + LOGGED);

            assertEquals(railway.getLocomotiveLocation(train).getName(), "MainPlatform",
                "sequential " + sequential + ": the train did not get to the end");

            assertTrue(table.get(0).getExecutionTime() <= table.get(1).getExecutionTime(),
                "sequential " + sequential + ": the second entry went first");

            if (sequential)
            {
                assertEquals(whereItStood.get(0), Boolean.FALSE,
                    "the second entry started before the first train had arrived: " + LOGGED);
            }
        }
    }

    /**
     * An entry that never gets its track stops a timetable that is not run one at a time, and says so.
     *
     * MUTATION: take the `errorTimetableEntryStuck` line out of `TimetableRun.executeTimetableInternal` and this fails.
     */
    @Test(timeOut = 60000)
    public void testAnEntryThatCannotRunStopsTheRunAndSaysSo() throws Exception
    {
        Layout railway = twoLegs(0);

        // Nothing stands at WestEnd, so the first entry is refused for as long as it is asked
        railway.getPoint("WestEnd").setLocomotive(null);

        long was = Layout.TIMETABLE_STUCK_MS;

        Layout.TIMETABLE_STUCK_MS = 1500;

        try
        {
            assertFalse(railway.executeTimetable(), "a timetable that could not run reported success");

            assertTrue(support.Components.waitFor(() -> !railway.isRunning(), 30000), "the timetable did not stop");
        }
        finally
        {
            Layout.TIMETABLE_STUCK_MS = was;

            railway.stopLocomotives();
        }

        String stuck = I18n.f("autolayout.errorTimetableEntryStuck", railway.getTimetable().get(0).toString());

        assertEquals(Collections.frequency(LOGGED, stuck), 1, "the run did not say once that the entry was stuck: "
            + LOGGED);
    }

    /**
     * An entry waits out its own train's earlier trip, longer than the limit, and then runs; where that trip never ends,
     * Stop and Stop where it is still end the entry (OB-775).
     *
     * MUTATION: in `TimetableRun` start the clock whether or not `trips` holds the train, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAnEntryWaitsForItsOwnTrainsTrip() throws Exception
    {
        long was = Layout.TIMETABLE_STUCK_MS;
        Layout.TIMETABLE_STUCK_MS = 750;
        try
        {
            for (String stop : new String[] {"none", "Stop", "Stop where it is"})
            {
                aFreshSetup();
                Layout railway = twoLegs(0);
                java.util.concurrent.CountDownLatch arrives = new java.util.concurrent.CountDownLatch(1);
                train.setCallback(Layout.CB_PRE_ARRIVAL, l -> support.Components.waitFor(() -> arrives.getCount() == 0, 60000));
                java.util.concurrent.FutureTask<Boolean> run = new java.util.concurrent.FutureTask<>(railway::executeTimetable);
                new Thread(run).start();

                java.util.concurrent.atomic.AtomicInteger entries = (java.util.concurrent.atomic.AtomicInteger)
                    support.Reflect.get(Layout.class, railway, "timetableEntries");
                String second = railway.getTimetable().get(1).toString();
                String waits = I18n.f("autolayout.infoTimetableEntryNotYetExecutable", second), stuck = I18n.f("autolayout.errorTimetableEntryStuck", second);
                // Refused past the limit, a poll apart
                assertTrue(support.Components.waitFor(() -> LOGGED.contains(stuck) || Collections.frequency(new ArrayList<>(LOGGED), waits) > 10, 30000),
                    "precondition: the second entry was not refused: " + LOGGED);
                assertEquals(entries.get(), 2, stop + ": the second entry gave up while its train was on its way: " + LOGGED);

                if (stop.equals("Stop")) railway.stopLocomotives();
                else if (!stop.equals("none")) railway.stopEveryTrainWhereItIs();
                if (!stop.equals("none")) assertTrue(support.Components.waitFor(() -> entries.get() == 1, 10000), stop + " left the entry waiting");

                arrives.countDown();
                assertTrue(run.get(60, java.util.concurrent.TimeUnit.SECONDS), stop + ": the run gave up: " + LOGGED);
                assertEquals(railway.getTimetable().get(1).isExecuted(), stop.equals("none"), stop + ": the second entry ran");
            }
        }
        finally
        {
            Layout.TIMETABLE_STUCK_MS = was;
            train.setCallback(Layout.CB_PRE_ARRIVAL, l -> { });
        }
    }

    /**
     * A saved timetable with an entry for a train that is gone loads the rest and says so once.  An unknown station
     * is not that: the entry is kept as written, with no warning (it is refused when run; not asserted here).
     *
     * MUTATION: let the `catch` in `Layout.parseAuto`'s timetable loop rethrow and this fails.
     */
    @Test
    public void testOneBadEntryDoesNotLoseTheOthers() throws Exception
    {
        String middle = middle();

        Layout railway = saved(entry(train.getName(), 0, "WestEnd", middle),
            entry("No such train", 0, "WestEnd", middle),
            entry(train.getName(), 0, "Nowhere", "MainPlatform"),
            entry(train.getName(), 0, middle, "MainPlatform"));

        assertEquals(railway.getTimetable().size(), 3, "the good entries and the unknown station's did not all load");

        assertEquals(railway.getTimetable().get(0).getEndName(), middle, "the first good entry is not first");
        assertEquals(railway.getTimetable().get(2).getEndName(), "MainPlatform", "the second good entry is not last");

        String warning = I18n.f("autolayout.warnTimetableEntry",
            I18n.f("autolayout.errorLocomotiveDoesNotExist", "No such train"));

        assertEquals(Collections.frequency(LOGGED, warning), 1, "the bad entry was not warned about once: " + LOGGED);
    }

    /**
     * The turn the arrival was told, recorded by hand, and its absence, survive the railway's own file.
     *
     * MUTATION: drop the `turnAtTheEnd` write in `TimetablePath.toJSON` or its read in `fromJSON` and this fails.
     */
    @Test
    public void testTheTurnAtTheEndSurvivesASave() throws Exception
    {
        String middle = middle();

        Layout railway = saved(entry(train.getName(), 0, "WestEnd", middle).put("turnAtTheEnd", true),
            entry(train.getName(), 0, middle, "MainPlatform").put("turnAtTheEnd", false),
            entry(train.getName(), 0, "MainPlatform", middle));

        assertEquals(railway.getTimetable().size(), 3, "the timetable did not load: " + LOGGED);

        model.parseAuto(railway.toJSON());

        List<TimetablePath> reopened = model.getAutoLayout().getTimetable();

        assertEquals(reopened.size(), 3, "the saved timetable lost entries");

        assertEquals(reopened.get(0).getTurnAtTheEnd(), Boolean.TRUE, "a turn was lost");
        assertEquals(reopened.get(1).getTurnAtTheEnd(), Boolean.FALSE, "a no-turn was lost");
        assertNull(reopened.get(2).getTurnAtTheEnd(), "an entry with no answer was given one");
    }

    /**
     * A program deletes the train of an entry still to come while the timetable runs (FR-335): the entry is skipped and
     * said so, as a saved entry naming a missing train is, and the run ends itself after the last entry it sent.
     *
     * MUTATION: drop the `finish.run()` where `TimetableRun.executeTimetableInternal` skips a deleted train's entry and this
     * fails: the run never ends.
     */
    @Test(timeOut = 150000)
    public void testTheRunEndsWhenALaterEntrysTrainIsDeleted() throws Exception
    {
        Locomotive gone = scenario.newTrain("Deleted later", 2311);
        String middle = middle();

        Layout railway = saved(entry(train.getName(), 0, "WestEnd", middle),
            entry(train.getName(), 4000, middle, "MainPlatform"),
            entry(gone.getName(), 0, "BranchPlatform", fromTheBranch()));
        TimetablePath first = railway.getTimetable().get(0);

        deleteDuringTheRun(railway, gone, () -> first.getExecutionTime() > 0);

        String skipped = I18n.f("autolayout.warnTimetableEntry",
            I18n.f("autolayout.errorLocomotiveDoesNotExist", gone.getName()));

        assertEquals(Collections.frequency(LOGGED, skipped), 1, "the skipped entry was not reported once: " + LOGGED);
    }

    /**
     * A program deletes the train of an entry that already ran while the timetable runs (FR-335): every later entry is
     * still sent, and the run ends itself after the last.
     *
     * MUTATION: let `TimetableRun.executeTimetableInternal`'s dispatch loop index the live timetable, not its own copy, and
     * this fails: the entries shift under the loop, the last is never sent and the run never ends.
     */
    @Test(timeOut = 150000)
    public void testEveryLaterEntryRunsWhenAnEarlierEntrysTrainIsDeleted() throws Exception
    {
        String branch = fromTheBranch();
        Locomotive gone = scenario.newTrain("Deleted earlier", 2312);

        // The gap holds the loop on the second entry while the first train arrives and is deleted.
        Layout railway = saved(entry(gone.getName(), 0, "BranchPlatform", branch),
            entry(train.getName(), 20000, "WestEnd", middle()),
            entry(train.getName(), 0, middle(), "MainPlatform"));

        // Once its journey is over: a train deleted while its journey is set up is another case, not this claim's.
        deleteDuringTheRun(railway, gone, () -> LOGGED.contains(I18n.f("autolayout.infoTimetablePathFinished")));
    }

    /**
     * A program deletes a train just as its entry's journey is set up (OB-581): that journey ends without an error, the
     * next entry runs, and the run ends itself as finished.  The deletion is exact: a hook on the map of journeys
     * makes it from another thread, as a program would, the moment the journey is recorded there.
     *
     * MUTATION: drop the stamp where `Journeys.executePathInternal` finds its claim taken by a deletion and this fails:
     * the next entry waits forever for the deleted train's entry to start.
     */
    @Test(timeOut = 150000)
    public void testAJourneyEndsQuietlyWhenItsTrainIsDeletedAsItIsSetUp() throws Exception
    {
        Locomotive gone = scenario.newTrain("Deleted in setup", 2313);
        String middle = middle();

        Layout railway = saved(entry(gone.getName(), 0, "BranchPlatform", fromTheBranch()),
            entry(train.getName(), 0, "WestEnd", middle));
        assertEquals(railway.getTimetable().size(), 2, "the timetable did not load: " + LOGGED);

        railway.getPoint("WestEnd").setLocomotive(train);
        railway.getPoint("BranchPlatform").setLocomotive(gone);

        java.util.concurrent.atomic.AtomicBoolean deletedInside = deleteAsItsJourneyStarts(railway, gone);

        boolean finished;
        try
        {
            finished = railway.executeTimetable();
        }
        finally
        {
            railway.stopLocomotives();
        }

        assertTrue(deletedInside.get(), "precondition: the train was not deleted inside its journey's setup");
        assertFalse(LOGGED.contains(I18n.f("autolayout.errorRunStoppedByFailure", gone.getName())),
            "the deleted train's journey failed part way: " + LOGGED);
        assertFalse(LOGGED.contains(I18n.f("autolayout.infoLocomotiveStarted", gone.getName())),
            "the deleted train set off: " + LOGGED);
        assertTrue(finished, "the timetable stopped: " + railway.whyTheTimetableStopped() + " " + LOGGED);
        assertFalse(railway.isRunning(), "the timetable did not finish");
        assertEquals(railway.getLocomotiveLocation(train).getName(), middle, "the next entry did not run: " + LOGGED);
        nothingKeptFor(railway, gone);
    }

    /**
     * The same deletion under autonomy (OB-581, every send): autonomy goes on for the others, the deleted train never
     * sets off, and a Graceful Stop ends the run with nothing kept for it.
     *
     * MUTATION: skip the deleted train's quiet end in `Journeys.executePathInternal` for all but timetable entries
     * (`... != mine && ttp != null`) and this fails: the deleted train sets off.
     */
    @Test(timeOut = 150000)
    public void testAutonomyGoesOnWhenATrainIsDeletedAsItIsSetUp() throws Exception
    {
        Locomotive gone = scenario.newTrain("Deleted in autonomy", 2315);
        Layout railway = saved();
        railway.getPoint("BranchPlatform").setLocomotive(gone);

        java.util.concurrent.atomic.AtomicBoolean deletedInside = deleteAsItsJourneyStarts(railway, gone);
        railway.setLocomotivesToRun(java.util.Arrays.asList(gone));

        try
        {
            railway.runLocomotives();
            assertTrue(support.Components.waitFor(deletedInside::get, 60000), "precondition: never deleted " + LOGGED);

            // The failure line comes within moments if it comes at all.
            support.Components.waitFor(() -> LOGGED.contains(
                I18n.f("autolayout.errorRunStoppedByFailure", gone.getName())), 5000);
            assertFalse(LOGGED.contains(I18n.f("autolayout.errorRunStoppedByFailure", gone.getName())),
                "autonomy stopped by the failure: " + LOGGED);
            assertTrue(railway.isAutoRunning(), "autonomy is no longer running: " + LOGGED);
        }
        finally
        {
            railway.stopLocomotives();
        }

        assertTrue(support.Components.waitFor(() -> !railway.isRunning(), 90000), "the run never ended " + LOGGED);
        assertFalse(LOGGED.contains(I18n.f("autolayout.infoLocomotiveStarted", gone.getName())),
            "the deleted train set off: " + LOGGED);
        nothingKeptFor(railway, gone);
    }

    /**
     * A program deletes a train while its route is locked and a Stop overtakes the journey (OB-589): the route is given
     * back unrun, and the deleted train is not stood back on its square.  Raced, so tried ten times.
     *
     * MUTATION: `here` always true in `Journeys.standBack` and this fails: the deleted train stands at
     * BranchPlatform again.
     */
    @Test(timeOut = 240000)
    public void testADeletedTrainIsNotStoodBackWhenAStopOvertakesItsRoute() throws Exception
    {
        int leftStanding = 0;
        StringBuilder where = new StringBuilder();

        for (int round = 0; round < 10; round++)
        {
            aFreshSetup();
            Locomotive gone = scenario.newTrain("Deleted and stopped " + round, 2320 + round);
            Layout railway = saved(entry(gone.getName(), 0, "BranchPlatform", fromTheBranch()));
            railway.getPoint("BranchPlatform").setLocomotive(gone);
            final java.util.concurrent.atomic.AtomicBoolean once = new java.util.concurrent.atomic.AtomicBoolean();
            final Thread[] program = new Thread[1];

            // As the route is locked: the deletion queues on the railway's monitor, then the Stop is ordered.
            List<Edge> hooked = new ArrayList<Edge>(railway.getTimetable().get(0).getPath())
            {
                @Override
                public java.util.Iterator<Edge> iterator()
                {
                    if (calledFrom("configureAndLockPath") && once.compareAndSet(false, true))
                    {
                        program[0] = new Thread(() -> railway.locDeleted(gone));
                        program[0].start();

                        long until = System.currentTimeMillis() + 5000;
                        while (program[0].getState() != Thread.State.BLOCKED && System.currentTimeMillis() < until)
                        {
                            Thread.yield();
                        }

                        railway.stopEveryTrainWhereItIs();
                    }

                    return super.iterator();
                }
            };

            boolean result = railway.executePath(hooked, gone, gone.getPreferredSpeed(), null);
            assertNotNull(program[0], "precondition: the hook never ran " + LOGGED);
            program[0].join(10000);

            Point standing = railway.getLocomotiveLocation(gone);
            if (standing != null)
            {
                leftStanding++;
                where.append(" round ").append(round).append(": at ").append(standing.getName())
                    .append(" result ").append(result).append(';');
            }
        }

        LOGGED.add("left standing " + leftStanding + " of 10:" + where);
        assertEquals(leftStanding, 0, "a deleted train was put back on a square:" + where + " " + LOGGED);
    }

    /** Whether the first frame outside this class, Thread and java.util is `method`. */
    private static boolean calledFrom(String method)
    {
        for (StackTraceElement f : Thread.currentThread().getStackTrace())
        {
            String c = f.getClassName();
            if (!c.startsWith(testATimetableAtRunTime.class.getName()) && !c.equals("java.lang.Thread")
                && !c.startsWith("java.util.")) return method.equals(f.getMethodName());
        }

        return false;
    }

    /** Nothing kept for a deleted train: no track held, no square naming it, which a save could not load. */
    private static void nothingKeptFor(Layout railway, Locomotive gone)
    {
        for (Edge e : railway.getEdges()) assertFalse(e.isLockHeld(null), "track is still held: " + e.getName());
        for (Point p : railway.getPoints())
        {
            assertNotEquals(p.getCurrentLocomotive(), gone, "the deleted train still stands at " + p.getName()
                + " " + LOGGED);
        }
    }

    /**
     * Has a program delete `gone` from another thread when its journey is put among those under way, and waits for it; true
     * once that deletion finished inside the put.
     */
    private static java.util.concurrent.atomic.AtomicBoolean deleteAsItsJourneyStarts(Layout railway, Locomotive gone)
        throws Exception
    {
        final java.util.concurrent.atomic.AtomicBoolean deletedInside = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.atomic.AtomicBoolean once = new java.util.concurrent.atomic.AtomicBoolean();

        support.Reflect.set(Layout.class, railway, "activeLocomotives",
            new java.util.concurrent.ConcurrentHashMap<Locomotive, List<Edge>>()
        {
            @Override
            public List<Edge> put(Locomotive loc, List<Edge> path)
            {
                List<Edge> before = super.put(loc, path);

                if (gone.equals(loc) && once.compareAndSet(false, true))
                {
                    Thread program = new Thread(() -> railway.locDeleted(gone));
                    program.start();

                    try
                    {
                        program.join(10000);
                    }
                    catch (InterruptedException e)
                    {
                        Thread.currentThread().interrupt();
                    }

                    deletedInside.set(!program.isAlive());
                }

                return before;
            }
        });

        return deletedInside;
    }
}
