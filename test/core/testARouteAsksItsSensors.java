package core;

import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.RunControl;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.udp.NetworkProxy;
import org.traincontrol.util.I18n;
import support.Components;
import support.FastSimulation;
import support.LogTap;
import support.Reflect;
import support.RouteMonitor;
import support.StandInStation;
import support.StationRig;
import support.TcpStation;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * A journey asks a CS3 for the state of its route's sensors as it starts, before the route is checked and locked, and
 * as it ends (FR-372), through the ask a sync and a reconnect use.  An answer is a state: never an arrival, nor a
 * press of a sensor further along.  The station is a `support.TcpStation` on loopback, whose `sensorUnseen` is a change
 * whose message was lost.
 *
 * @author Adam
 */
public class testARouteAsksItsSensors
{
    private static final long WAIT_MS = 30000;

    /** Contacts of the station's Link S88: along the railway A - B - C - D, and one outside it. */
    private static final int A = 901;
    private static final int B = 902;
    private static final int C = 903;
    private static final int D = 904;
    private static final int APART = 905;

    // A name of its own for each armed route: the monitor of an earlier one is still parked under its name
    private int armedRoutes;

    /** The device of a contact this station does not answer for: the test does. */
    private static final int MINE = 7;

    private static final BiFunction<String, Integer, byte[]> CS3 = StandInStation.cs3("260",
        "{\"softwareVersion\":\"2.6.1 (Build 3)\"}");

    private final List<String> log = Collections.synchronizedList(new ArrayList<>());

    private TcpStation station;
    private MarklinControlStation model;
    private NetworkProxy proxy;
    private Layout layout;
    private MarklinLocomotive train;

    private interface Claim
    {
        void run() throws Exception;
    }

    @AfterMethod(alwaysRun = true)
    public void theSettingsBack()
    {
        Layout.COUNT_LATER_SENSORS = false;
        NetworkProxy.restoreTcpTimeoutsAfterATest();
    }

    /** A CS3 over TCP that has shown A occupied and the others clear, and has answered for each, and a train on A of the
     * railway A - B - C - D. */
    private void onTheRailway(Claim claim) throws Exception
    {
        this.log.clear();

        try (TcpStation tcp = new TcpStation().answering(true); LogTap tap = LogTap.on(this.log))
        {
            this.station = tcp;

            TcpStation.forSimulations(tcp.port(), () ->
            {
                try (StationRig rig = new StationRig(Files.createTempDirectory("tc-route-s88").toFile(), CS3, false, true))
                {
                    this.model = rig.model;
                    assertComes(() -> tcp.connections() == 1 && !this.model.isConfirming()
                        && !this.model.isReplacingConnection() && !asking(), "precondition: not on TCP, or the connect still asks");

                    for (int contact : new int[] {A, B, C, D, APART})
                    {
                        tcp.sensor(contact, true);
                        if (contact != A) tcp.sensor(contact, false);
                        tcp.send(TcpStation.answer(TcpStation.LINK_S88, contact, contact == A));
                    }

                    assertComes(() -> shows(A, true) && shows(APART, false), "precondition: no contact was heard");
                    this.proxy = (NetworkProxy) Reflect.get(MarklinControlStation.class, this.model, "NetworkInterface");
                    this.layout = new Layout(this.model);
                    this.layout.setSimulate(false);
                    this.layout.createPoint("RA", true, "" + A);
                    this.layout.createPoint("RB", true, "" + B);
                    this.layout.createPoint("RC", true, "" + C);
                    this.layout.createPoint("RD", true, "" + D);
                    this.layout.createEdge("RA", "RB");
                    this.layout.createEdge("RB", "RC");
                    this.layout.createEdge("RC", "RD");
                    this.layout.runs().makeCurrent();
                    this.train = this.model.newMM2Locomotive("Asks 1", 61);
                    this.layout.getPoint("RA").setLocomotive(this.train);

                    try (FastSimulation fast = FastSimulation.unpace(this.layout))
                    {
                        claim.run();
                    }
                    finally
                    {
                        this.layout.stopLocomotives();
                    }
                }

                return null;
            });
        }
    }

    private boolean shows(int contact, boolean occupied)
    {
        return this.model.isFeedbackSet("" + contact) && this.model.getFeedbackState("" + contact) == occupied;
    }

    private void assertComes(BooleanSupplier what, String failure)
    {
        assertTrue(Components.waitFor(what, WAIT_MS), failure + ": " + this.log);
    }

    /** Sends a train along the points named, on a thread of its own; whether its journey ran comes back. */
    private CompletableFuture<Boolean> send(MarklinLocomotive loc, String... points)
    {
        List<Edge> path = new ArrayList<>();
        for (int i = 1; i < points.length; i++) path.add(this.layout.getEdge(points[i - 1], points[i]));

        CompletableFuture<Boolean> ran = new CompletableFuture<>();
        Thread sending = new Thread(() ->
        {
            try
            {
                ran.complete(this.layout.executePath(path, loc, 30, null));
            }
            catch (Throwable e)
            {
                ran.completeExceptionally(e);
            }
        }, "asks-send");
        sending.setDaemon(true);
        sending.start();
        return ran;
    }

    /** Whether the journey ran, once it has ended. */
    private boolean ended(CompletableFuture<Boolean> journey) throws Exception
    {
        assertComes(journey::isDone, "the journey did not end");
        return journey.get();
    }

    /** Once this returns the model holds every frame the station had sent. */
    private void everyFrameIsIn(boolean next)
    {
        this.station.sensor(APART, next);
        assertComes(() -> shows(APART, next), "a frame of the station was lost");
    }

    /** The contacts, clear, on a device this station does not answer for: their answers go when the claim says. */
    private void answeredByTheClaim(int... contacts) throws Exception
    {
        for (int contact : contacts) hasAnswered(contact);
        everyFrameIsIn(true);
    }

    /** The contact clears, and an answer for it says so: from now on a route asks for it. */
    private void hasAnswered(int contact) throws Exception
    {
        this.station.send(TcpStation.event(MINE, contact, false));
        this.station.send(TcpStation.answer(MINE, contact, false));
    }

    /** Asks for the sensors of a piece of track as another train's journey over it does when it ends. */
    private void anotherJourneyAsks(String from, String to) throws Exception
    {
        Reflect.call(RunControl.class, this.layout.runs(), "askTheSensors",
            Collections.singletonList(this.layout.getEdge(from, to)), 0L);
    }

    /** Whether any ask is under way or waits for its turn, a route's too. */
    private boolean asking()
    {
        return Thread.getAllStackTraces().keySet().stream().anyMatch(each ->
            Arrays.asList("cs2-s88-route", "cs2-s88-resync", "asks-sync").contains(each.getName()));
    }

    /** A Sync, until it has asked for B.  How often a start has is not said: it may have gone on without its turn. */
    private void aSyncAsksForB()
    {
        int before = queriesFor(B);
        Thread sync = new Thread(this.proxy::syncSensors, "asks-sync");
        sync.setDaemon(true);
        sync.start();
        assertComes(() -> queriesFor(B) > before, "the Sync did not ask");
    }

    /** The station answers "occupied" for these contacts, so many ms from now: a real one has taken 1.8 s.  Returns once the
     * answers are out. */
    private void answersOccupied(long lateMs, int... contacts)
    {
        CompletableFuture<Void> out = new CompletableFuture<>();
        java.util.Timer timer = new java.util.Timer("asks-late-answer", true);
        timer.schedule(new java.util.TimerTask()
        {
            @Override
            public void run()
            {
                try
                {
                    for (int contact : contacts) station.send(TcpStation.answer(MINE, contact, true));
                    out.complete(null);
                }
                catch (Exception e)
                {
                    out.completeExceptionally(e);
                }
            }
        }, lateMs);
        assertComes(() -> out.isDone() && !out.isCompletedExceptionally(), "the station did not answer");
        timer.cancel();
    }

    /** An "occupied" at B after so many ms, by an answer: not applied while the train awaits B. */
    private void anAnswerIsNoArrival(CompletableFuture<Boolean> journey, long lateMs) throws Exception
    {
        answersOccupied(lateMs, B);
        everyFrameIsIn(false);
        assertFalse(shows(B, true), "an answer was applied to a sensor the train awaits");
        assertFalse(journey.isDone(), "an answer was taken for the arrival: " + this.log);
    }

    /** A route armed on B being made. */
    private MarklinRoute armedOnB() throws Exception
    {
        this.model.newSwitch(233, Accessory.accessoryDecoderType.MM2, false);
        String name = "Asks armed " + ++this.armedRoutes;
        assertTrue(this.model.newRoute(name, new ArrayList<>(Collections.singletonList(
            RouteCommand.RouteCommandAccessory(233, Accessory.accessoryDecoderType.MM2, true))), B,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null), "precondition: no route");
        MarklinRoute armed = this.model.getRoute(name);
        assertComes(() -> RouteMonitor.waitingFor(armed, true), "precondition: the route does not wait for B");
        return armed;
    }

    /** Set off once by the press, and watching for B to clear again, so that nothing before it is still to be logged. */
    private void firedOnce(MarklinRoute armed)
    {
        assertComes(() -> timesFired(armed) > 0 && RouteMonitor.waitingFor(armed, false), "the press did not set off the route");
        assertEquals(timesFired(armed), 1, "an answer set off the route: " + this.log);
    }

    private long timesFired(MarklinRoute armed)
    {
        synchronized (this.log)
        {
            return this.log.stream().filter(line -> line.contains(I18n.f("route.s88Triggered", armed.getName()))).count();
        }
    }

    /** Skip Missed Sensors off and on. */
    @DataProvider(name = "skipMissed")
    public Object[][] skipMissed()
    {
        return new Object[][] {{false}, {true}};
    }

    /** The same, each with an answer that comes this many ms late, or never (0). */
    @DataProvider(name = "late")
    public Object[][] late()
    {
        List<Object[]> rows = new ArrayList<>();
        for (boolean on : new boolean[] {false, true}) for (long ms : new long[] {300, 1200, 2000, 5000, 0})
        {
            rows.add(new Object[] {on, ms});
        }
        return rows.toArray(new Object[0][]);
    }

    private int queriesFor(int contact)
    {
        return (int) this.station.queries().stream().filter(query -> query[1] == contact).count();
    }

    /**
     * An "occupied" that was lost: the route is refused as for any occupied sensor, and nothing of it is commanded.
     *
     * MUTATION: in `Journeys.executePathInternal`, take out the first `askTheSensors`..
     */
    @Test(timeOut = 120000)
    public void testARouteIsNotSentOverASensorWhoseMessageWasLost() throws Exception
    {
        onTheRailway(() ->
        {
            this.station.sensorUnseen(C, true);
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB", "RC");

            assertFalse(ended(journey), "the train was sent over a sensor the station knows is occupied");
            assertEquals(this.train.getSpeed(), 0, "the train was given a speed");
            assertTrue(this.log.stream().anyMatch(line -> line.contains(
                I18n.f("autolayout.errorFeedbackNotClear", "" + C))),
                "the refusal does not name the sensor: " + this.log);
        });
    }

    /**
     * The station's word counts over a click on the track diagram, to clear or to occupied (D594).
     *
     * MUTATION: as above.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testAClickedSensorIsPutBackAsARouteStarts(boolean occupied) throws Exception
    {
        onTheRailway(() ->
        {
            this.station.sensor(C, occupied);
            assertComes(() -> shows(C, occupied), "precondition: C was not heard");
            this.model.setFeedbackState("" + C, !occupied);
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB", "RC");
            assertComes(() -> this.train.getSpeed() > 0 || journey.isDone(), "no answer to the start");

            assertEquals(journey.isDone(), occupied, "the click counted over the station");
            assertTrue(shows(C, occupied), "the sensor still shows what was clicked");
        });
    }

    /**
     * The route is checked only once an answer received has set its sensor, however busy TrainControl is.
     *
     * MUTATION: in `NetworkProxy.askSensors`, take out `model.awaitSensorsApplied()`.
     */
    @Test(timeOut = 120000)
    public void testTheCheckWaitsUntilTheAnswersAreIn() throws Exception
    {
        onTheRailway(() ->
        {
            this.station.sensorUnseen(C, true);
            int asked = queriesFor(C);
            CompletableFuture<Boolean> journey = Components.withTheMonitorHeld(this.model.newFeedback(C, null), () ->
            {
                CompletableFuture<Boolean> sent = send(this.train, "RA", "RB", "RC");
                assertComes(() -> queriesFor(C) > asked && !asking(), "nothing was asked and answered");
                assertFalse(Components.waitFor(() -> this.layout.runs().isOnATrip(this.train), 600),
                    "the route was locked with an answer still on its way through TrainControl");
                return sent;
            });
            assertFalse(ended(journey), "the train was sent over a sensor the station knows is occupied");
        });
    }

    /**
     * A "clear" that was lost: the route goes.  And one lost on the way is put right as the journey ends, the sensors of
     * its start and its end among those asked.
     *
     * MUTATION: in `Journeys.executePathInternal`, take out the first `askTheSensors`.  And: in `executePath`, the last.
     */
    @Test(timeOut = 120000)
    public void testAStaleSensorHoldsNoRouteAndIsPutRightAtItsEnd() throws Exception
    {
        onTheRailway(() ->
        {
            this.station.sensor(C, true);
            assertComes(() -> shows(C, true), "precondition: not occupied");
            this.station.sensorUnseen(C, false);
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB", "RC");
            assertComes(() -> this.train.getSpeed() > 0 || journey.isDone(), "the train did not set off");
            assertFalse(journey.isDone(), "the route was refused on a sensor the station knows is clear");

            this.station.sensorUnseen(A, false);
            this.station.sensor(B, true);
            assertComes(() -> this.layout.getReachedMilestones(this.train).size() == 2, "precondition: B was not reached");
            this.station.sensorUnseen(B, false);
            this.station.sensor(C, true);

            assertTrue(ended(journey), "the journey did not end");
            assertComes(() -> shows(A, false) && shows(B, false), "the sensors behind the train stayed occupied");
            assertTrue(shows(C, true), "the sensor the train stands on reads clear");
        });
    }

    /**
     * An answer after the claim arrives nowhere, however late or never: the train is on its way by then, and an "occupied"
     * would be its arrival, or with Skip Missed Sensors on, its progress.  It sets off no route armed on the sensor either.
     * The train's own presses count, right after an answer and right before one, and set the route off once.
     *
     * MUTATION: in `MarklinFeedback.parseMessage`, take out `isAwaited`.
     */
    @Test(timeOut = 120000, dataProvider = "late")
    public void testALateAnswerIsNoArrivalAndNoProgress(boolean skipMissed, long lateMs) throws Exception
    {
        onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B, C);
            MarklinRoute armed = armedOnB();
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB", "RC");
            assertComes(() -> queriesFor(B) == 1 && queriesFor(C) == 1, "nothing was asked at the start");
            assertComes(() -> this.train.getSpeed() > 0, "the start did not go on without an answer");

            if (lateMs > 0)
            {
                answersOccupied(lateMs, C, B);
                everyFrameIsIn(false);

                assertFalse(shows(B, true) || shows(C, true), "an answer was applied to a sensor the train awaits");
                assertFalse(journey.isDone(), "an answer was taken for the arrival: " + this.log);
                assertEquals(this.layout.getReachedMilestones(this.train).size(), 1, "an answer was taken for progress");

                // What stood on B leaves; its coming was never heard
                this.station.send(TcpStation.event(MINE, B, false));
            }

            this.station.send(TcpStation.event(MINE, B, true));
            this.station.send(TcpStation.answer(MINE, B, true));
            assertComes(() -> this.layout.getReachedMilestones(this.train).size() == 2, "the press at B did not count");
            this.station.send(TcpStation.answer(MINE, C, false));
            this.station.send(TcpStation.event(MINE, C, true));
            assertTrue(ended(journey), "the press at C did not bring it in");
            firedOnce(armed);
        });
    }

    /**
     * A sensor asked for one train, without an answer in time, and then for another: the first answer lets the second train
     * go, and the answer to its own question, however late, is no arrival either.
     *
     * MUTATION: in `NetworkProxy.learn`, call `awaitedIf` only while `unanswered` has the contact.
     */
    @Test(timeOut = 120000, dataProvider = "late")
    public void testAnAnswerAfterAnothersIsNoArrival(boolean skipMissed, long lateMs) throws Exception
    {
        onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B);
            anotherJourneyAsks("RA", "RB");
            assertComes(() -> queriesFor(B) == 1 && !asking(), "nothing was asked for the first train, or its pass did not end");
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");
            assertComes(() -> queriesFor(B) == 2, "nothing was asked at the start");
            this.station.send(TcpStation.answer(MINE, B, false));
            assertComes(() -> this.train.getSpeed() > 0, "the first answer did not let the train go");

            if (lateMs > 0) anAnswerIsNoArrival(journey, lateMs);
            this.station.send(TcpStation.event(MINE, B, true));
            assertTrue(ended(journey), "the train's own press did not bring it in");
        });
    }

    /**
     * An answer heard before the train claims its route and applied after it, the sensors' thread being busy, is no
     * arrival and no progress either, nor is it once the train has reached the sensor before.
     *
     * MUTATION: in `NetworkProxy.learn`, ask `awaiting` as the frame is heard, outside the lambda.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testAnAnswerHeardBeforeTheClaimIsNoArrivalAfterIt(boolean skipMissed) throws Exception
    {
        onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            CompletableFuture<Boolean> journey = Components.withTheMonitorHeld(this.model.newFeedback(APART, null), () ->
            {
                CompletableFuture<Boolean> sent = Components.withTheMonitorHeld(this.layout, () ->
                {
                    CompletableFuture<Boolean> starts = send(this.train, "RA", "RB", "RC");
                    assertComes(() -> queriesFor(C) == 1 && Thread.getAllStackTraces().keySet().stream().anyMatch(each ->
                        each.getName().equals("asks-send") && each.getState() == Thread.State.BLOCKED),
                        "the start has not come to its claim");
                    // From here on the sensors' thread waits for APART
                    this.station.sensor(APART, true);
                    this.station.sensorUnseen(C, true);
                    anotherJourneyAsks("RB", "RC");
                    assertComes(() -> queriesFor(C) == 2 && !asking(), "the other's ask was not answered");
                    return starts;
                });
                assertComes(() -> this.layout.runs().isOnATrip(this.train), "the route was not claimed");
                return sent;
            });
            everyFrameIsIn(false);
            assertComes(() -> this.train.getSpeed() > 0 || journey.isDone(), "the train did not set off");

            assertFalse(shows(C, true), "an answer was applied to a sensor the train awaits");
            this.station.sensor(B, true);
            assertComes(() -> this.layout.getReachedMilestones(this.train).size() > 1, "B was not reached");
            everyFrameIsIn(true);
            assertFalse(journey.isDone(), "an answer was taken for the arrival: " + this.log);
            this.station.sensor(C, true);
            assertTrue(ended(journey), "the train's own press did not bring it in");
        });
    }

    /** What sets B as the train claims its route, with Skip Missed Sensors off and on. */
    @DataProvider(name = "atTheClaim")
    public Object[][] atTheClaim()
    {
        return new Object[][] {{false, "an answer"}, {true, "an answer"}, {false, "a press"}, {true, "a press"},
            {false, "an answer half read"}, {true, "an answer half read"}};
    }

    /**
     * A sensor that turns occupied just as a train claims its route, by an answer or by a press: the route is refused as for
     * any occupied sensor, nothing of it is commanded, and the next send goes.
     *
     * MUTATION: in `PathLocks.configureAndLockPath`, `isPathClear` before the claim; and `journeys().endTrip` for
     * `trips.remove`.  And, for the answer half read: take out `synchronized (Locomotive.monitor)` there, or in
     * `MarklinFeedback.parseMessage`.
     */
    @Test(timeOut = 120000, dataProvider = "atTheClaim")
    public void testASensorThatTurnsOccupiedAtTheClaimIsNoArrival(boolean skipMissed, String by) throws Exception
    {
        onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B);
            Accessory turnout = this.model.newSwitch(233, Accessory.accessoryDecoderType.MM2, false);
            this.layout.getEdge("RA", "RB").addConfigCommand(turnout.getName(), Accessory.accessorySetting.TURN);
            // The signal of the station it stands at, set to green by hand
            Accessory guard = this.model.newSignal(234, Accessory.accessoryDecoderType.MM2, false);
            this.layout.getPoint("RA").setProtectingSignal(guard.getName());
            guard.setState(Accessory.accessorySetting.GREEN);
            AtomicBoolean claims = new AtomicBoolean(true);
            Reflect.set(Layout.class, this.layout, "trips", new ConcurrentHashMap<Object, Object>()
            {
                @Override
                public Object put(Object loc, Object trip)
                {
                    if (claims.getAndSet(false)) turnsOccupied(by);
                    return super.put(loc, trip);
                }
            });

            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB", "RC");
            assertComes(() -> this.train.getSpeed() > 0 || journey.isDone(), "no answer to the start");
            assertFalse(claims.get(), "precondition: nothing was claimed");
            assertTrue(journey.isDone() && !journey.get(), "the train was sent over it, and counts it: " + this.log);
            assertFalse(turnout.isSwitched(), "the route was set");
            assertFalse(guard.isRed(), "a refusal set a signal");
            assertFalse(this.layout.runs().isOnATrip(this.train), "the claim was not given back");
            assertTrue(this.log.stream().anyMatch(line -> line.contains(
                I18n.f("autolayout.errorFeedbackNotClear", "" + B))), "the refusal does not name it: " + this.log);

            this.station.send(TcpStation.event(MINE, B, false));
            assertComes(() -> !shows(B, true), "B did not clear");
            CompletableFuture<Boolean> again = send(this.train, "RA", "RB", "RC");
            assertComes(() -> this.train.getSpeed() > 0 || again.isDone(), "no answer to the next start");
            assertFalse(again.isDone(), "the next send was refused: " + this.log);
            this.station.send(TcpStation.event(MINE, B, true));
            assertComes(() -> this.layout.getReachedMilestones(this.train).size() == 2, "the press at B did not count");
            this.station.sensor(C, true);
            assertTrue(ended(again), "the press at C did not bring it in");
        });
    }

    /** B turns occupied while the claim is about to be made, or its answer has come as far as asking who awaits B. */
    private void turnsOccupied(String by)
    {
        AtomicBoolean halfRead = new AtomicBoolean();
        boolean half = by.equals("an answer half read");
        if (half) Reflect.set(NetworkProxy.class, this.proxy, "awaiting", (Function<Integer, Object>) contact ->
        {
            halfRead.set(true);
            Components.waitFor(() -> this.train.getSpeed() > 0, 1500);
            return null;
        });

        try
        {
            this.station.send(by.equals("a press") ? TcpStation.event(MINE, B, true) : TcpStation.answer(MINE, B, true));
            BooleanSupplier there = () -> half ? halfRead.get() : shows(B, true);
            // A sensor is set under this monitor, which a wait gives back
            if (!Thread.holdsLock(Locomotive.monitor)) assertComes(there, "B was not set");
            else for (int n = 0; n < 500 && !there.getAsBoolean(); n++) Locomotive.monitor.wait(20);
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }

    /**
     * With no train awaiting the sensor an answer is its state, however late, and one nobody here asked for too: it sets off
     * no route armed there.  The next real press sets it off once.
     *
     * MUTATION: in `NetworkProxy.learn`, take `state` out of the `heardDuring` call.
     */
    @Test(timeOut = 120000, dataProvider = "late")
    public void testALateAnswerSetsOffNoArmedRoute(boolean asked, long lateMs) throws Exception
    {
        onTheRailway(() ->
        {
            answeredByTheClaim(B);
            MarklinRoute armed = armedOnB();

            if (asked)
            {
                anotherJourneyAsks("RA", "RB");
                assertComes(() -> queriesFor(B) == 1, "nothing was asked");
            }

            if (lateMs > 0)
            {
                answersOccupied(lateMs, B);
                assertComes(() -> shows(B, true) && RouteMonitor.waitingFor(armed, false), "the state was not taken");
                // Here too: the log keeps one of two equal lines in a row
                assertEquals(timesFired(armed), 0, "an answer set off the route: " + this.log);
                this.station.send(TcpStation.event(MINE, B, false));
                assertComes(() -> shows(B, false) && RouteMonitor.waitingFor(armed, true), "B did not clear");
            }

            this.station.send(TcpStation.event(MINE, B, true));
            this.station.send(TcpStation.answer(MINE, B, true));
            firedOnce(armed);
        });
    }

    /**
     * A Sync's answer still brings a train in, however late, as a reconnect's does: its press may have been lost.
     *
     * MUTATION: in `NetworkProxy.askOnce`, take out `askedFor.compute`.
     */
    @Test(timeOut = 120000, dataProvider = "late")
    public void testASyncsAnswerBringsATrainIn(boolean skipMissed, long lateMs) throws Exception
    {
        onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B);
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");
            assertComes(() -> this.train.getSpeed() > 0, "the train was not sent");
            aSyncAsksForB();

            if (lateMs > 0) answersOccupied(lateMs, B);
            else this.station.send(TcpStation.event(MINE, B, true));

            assertTrue(ended(journey), "the Sync's answer did not bring the train in");
        });
    }

    /**
     * But only the train that awaited the sensor as the Sync asked: not one sent after the question, before its answer, nor
     * the same train on its next journey, the first one ended by hand.  And one answer only: the next may be the late one to
     * the start's own question.
     *
     * MUTATION: in `NetworkProxy.learn`, `asked == null` for `trip != asked`.  And: `askedFor.get` for `askedFor.remove`.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testASyncsAnswerIsForTheJourneyItFoundOnly(boolean skipMissed) throws Exception
    {
        for (String asked : new String[] {"before", "on an earlier one", "answered"}) onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B);

            if (asked.equals("on an earlier one"))
            {
                CompletableFuture<Boolean> earlier = send(this.train, "RA", "RB");
                assertComes(() -> this.train.getSpeed() > 0, "the earlier journey did not start");
                aSyncAsksForB();
                this.layout.stopEveryTrainWhereItIs();
                this.layout.runs().endTheStoppedJourneys();
                assertComes(() -> earlier.isDone() && !this.layout.runs().isOnATrip(this.train), "it did not end");
                this.layout.getPoint("RA").setLocomotive(this.train);
            }
            else if (asked.equals("before"))
            {
                aSyncAsksForB();
            }

            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");
            assertComes(() -> this.train.getSpeed() > 0 || journey.isDone(), "the train was not sent");
            assertFalse(journey.isDone(), "precondition: it was refused: " + this.log);

            if (asked.equals("answered"))
            {
                aSyncAsksForB();
                this.station.send(TcpStation.answer(MINE, B, false));
            }

            anAnswerIsNoArrival(journey, 0);
            this.station.send(TcpStation.event(MINE, B, true));
            assertTrue(ended(journey), "the train's own press did not bring it in");
        });
    }

    /**
     * A route asks no sensor whose answer could not be told from a press: one that has not changed yet, whose frame of no
     * change may be a press and brings the train in, or one that has never sent such a frame, as its station's answers
     * may look like changes.
     *
     * MUTATION: in `NetworkProxy.askSensors`, take out either half of `pass.removeIf`.  And: in `learn`,
     * `sensorDevice.containsKey(contact)`.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testASensorNotKnownToAnswerIsNotAskedAndItsPressCounts(boolean skipMissed) throws Exception
    {
        int contact = 911;

        for (boolean changed : new boolean[] {false, true}) onTheRailway(() ->
        {
            this.proxy.knowDevices(Collections.singletonMap(contact, MINE), Collections.emptyMap());
            this.station.send(changed ? TcpStation.event(MINE, contact, false) : TcpStation.answer(MINE, contact, false));
            assertComes(() -> shows(contact, false), "the contact was not heard");
            this.layout.createPoint("RX", true, "" + contact);
            this.layout.createEdge("RA", "RX");
            Layout.COUNT_LATER_SENSORS = skipMissed;

            CompletableFuture<Boolean> journey = send(this.train, "RA", "RX");
            assertComes(() -> this.train.getSpeed() > 0, "the train was not sent");
            assertEquals(queriesFor(contact), 0, "it was asked");
            this.station.send(changed ? TcpStation.event(MINE, contact, true) : TcpStation.answer(MINE, contact, true));
            assertTrue(ended(journey), "the press did not bring the train in");
        });
    }

    /**
     * A sensor not asked yet when a train sets off over it is not asked any more: its answer would come with the train
     * on its way.  Nor does a start wait for it.
     *
     * MUTATION: in `NetworkProxy.askOnce`, take out `awaiting.apply(contact) != null`.  And: its `wakeResync`.
     */
    @Test(timeOut = 120000)
    public void testWhatIsNotAskedYetIsNotAskedOnceATrainSetsOff() throws Exception
    {
        onTheRailway(() ->
        {
            List<Integer> many = new ArrayList<>();
            for (int contact = 820; contact < 880; contact++)
            {
                many.add(contact);
                hasAnswered(contact);
            }
            everyFrameIsIn(true);
            int before = this.station.queries().size();
            AtomicBoolean onItsWay = new AtomicBoolean();
            this.proxy.askSensors(many, contact -> onItsWay.get() ? this.train : null, 0);
            assertComes(() -> this.station.queries().size() > before, "nothing was asked");
            onItsWay.set(true);
            assertComes(() -> !asking(), "the pass did not end");
            everyFrameIsIn(false);
            assertTrue(this.station.queries().size() < before + many.size(), "every sensor was asked after the train set off");

            long from = System.nanoTime();
            this.proxy.askSensors(Collections.singleton(B), contact -> this.train, WAIT_MS);
            assertTrue(System.nanoTime() - from < WAIT_MS * 500000L, "a start waited for a sensor that is not asked");
        });
    }

    /**
     * A journey that ends does not ask for a sensor another train's journey waits for: its answer would be that train's
     * arrival.
     *
     * MUTATION: in `RunControl.askTheSensors`, `s88 -> null`.
     */
    @Test(timeOut = 120000)
    public void testTheEndAsksForNoSensorAnotherTrainWaitsFor() throws Exception
    {
        onTheRailway(() ->
        {
            // Not atomic, so B is given back as the train reaches C; another square on B's sensor is the other's goal
            this.layout.setAtomicRoutes(false);
            this.layout.createPoint("RS", true, "" + APART);
            this.layout.createPoint("RT", true, "" + B);
            this.layout.createEdge("RS", "RT");
            MarklinLocomotive other = this.model.newMM2Locomotive("Asks 2", 62);
            this.layout.getPoint("RS").setLocomotive(other);

            CompletableFuture<Boolean> first = send(this.train, "RA", "RB", "RC", "RD");
            assertComes(() -> this.train.getSpeed() > 0, "precondition: the first train did not set off");
            this.station.sensor(B, true);
            assertComes(() -> this.layout.getReachedMilestones(this.train).size() == 2, "precondition: B was not reached");
            this.station.sensor(B, false);
            this.station.sensor(C, true);
            assertComes(() -> this.layout.getReachedMilestones(this.train).size() == 3, "precondition: C was not reached");
            assertComes(() -> shows(B, false), "precondition: B is not clear");
            CompletableFuture<Boolean> second = send(other, "RS", "RT");
            assertComes(() -> other.getSpeed() > 0 || second.isDone(), "precondition: the other train did not set off");
            assertFalse(second.isDone(), "precondition: the other train was refused: " + this.log);

            int askedB = queriesFor(B);
            int askedD = queriesFor(D);
            this.station.sensorUnseen(B, true);
            this.station.sensor(D, true);
            assertTrue(ended(first), "the first journey did not end");
            assertComes(() -> queriesFor(D) > askedD && !asking(), "the end asked nothing");

            assertEquals(queriesFor(B), askedB, "the end asked for the sensor the other train waits for");
            assertFalse(second.isDone(), "the first train's end was the other's arrival");
            this.station.sensorUnseen(B, false);
            this.station.sensor(B, true);
            assertTrue(ended(second), "the other train's own press did not bring it in");
        });
    }

    /**
     * One pass at a time.  A start whose turn does not come in its 300 ms goes by the state known, and its sensors are not
     * asked any more; the end of a journey asks once its turn comes.
     *
     * MUTATION: in `NetworkProxy.askSensors`, take out `pass.clear()`.  And: do it for a `waitMs` of 0 too.
     */
    @Test(timeOut = 120000)
    public void testAStartDoesNotWaitLongForItsTurn() throws Exception
    {
        onTheRailway(() ->
        {
            // A, where the train stands: a train on its way awaits B, which is not asked for that alone
            int askedA = queriesFor(A);
            int askedD = queriesFor(D);
            CompletableFuture<Boolean> journey = Components.withTheMonitorHeld(
                Reflect.get(NetworkProxy.class, this.proxy, "passLock"), () ->
            {
                CompletableFuture<Boolean> sent = send(this.train, "RA", "RB");
                assertComes(() -> this.train.getSpeed() > 0, "the start waited for another pass");
                anotherJourneyAsks("RC", "RD");
                return sent;
            });
            assertComes(() -> !asking(), "the passes did not end");

            assertEquals(queriesFor(A), askedA, "the start asked though it had gone on");
            assertEquals(queriesFor(D), askedD + 1, "the end of a journey did not ask when its turn came");
            this.station.sensor(B, true);
            assertTrue(ended(journey), "the train did not arrive");
        });
    }

    /**
     * An answer due since before an event loses against the event, for a route's question too (OB-418).
     *
     * MUTATION: in `NetworkProxy.askOnce`, take out `this.askEnded = System.nanoTime()`.
     */
    @Test(timeOut = 120000)
    public void testAnAnswerFromBeforeAnEventDoesNotUndoIt() throws Exception
    {
        onTheRailway(() ->
        {
            answeredByTheClaim(B);
            // No pass lately, by which its marks would be kept anyway
            Reflect.set(NetworkProxy.class, this.proxy, "askEnded", System.nanoTime() - 2000000000L);
            anotherJourneyAsks("RA", "RB");
            assertComes(() -> queriesFor(B) == 1, "nothing was asked");

            this.station.send(TcpStation.event(MINE, B, true));
            this.station.send(TcpStation.answer(MINE, B, false));
            everyFrameIsIn(false);
            assertTrue(shows(B, true), "an answer from before the event undid it");
        });
    }

    /**
     * While the start waits for the station, neither its thread nor the one that asks holds the railway, a locomotive, a
     * sensor or the connection, which a sensor's or the power's frame may need.
     *
     * MUTATION: in `Journeys.executePathInternal`, `synchronized (loc)` around `askTheSensors`.  And: in
     * `NetworkProxy.askSensors`, `synchronized (this)` around `waitFor`.
     */
    @Test(timeOut = 120000)
    public void testNoLockIsHeldWhileTheStartWaits() throws Exception
    {
        onTheRailway(() ->
        {
            this.station.answerLate(B, 5000);
            List<String> held = new ArrayList<>();
            // The first look loads its classes, for longer than the start waits
            ManagementFactory.getThreadMXBean().dumpAllThreads(true, false);
            CompletableFuture<Boolean> seen = new CompletableFuture<>();
            this.station.onQuery(B, () -> new Thread(() -> seen.complete(waitingWith(held)), "asks-look").start());
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");

            assertComes(seen::isDone, "the start was not seen waiting");
            assertTrue(seen.get(), "the start was not seen waiting");
            assertEquals(held, Collections.emptyList(), "held while the start waits for the station");
            assertComes(() -> this.train.getSpeed() > 0, "the start did not go on without an answer");
            this.station.sensor(B, true);
            assertTrue(ended(journey), "the train did not arrive");
        });
    }

    /** Whether the start was found waiting, `held` then naming the locks its thread and the asking one hold. */
    private static boolean waitingWith(List<String> held)
    {
        return Components.waitFor(() ->
        {
            held.clear();
            boolean waits = false;

            for (ThreadInfo each : ManagementFactory.getThreadMXBean().dumpAllThreads(true, false))
            {
                if (!each.getThreadName().equals("asks-send") && !each.getThreadName().equals("cs2-s88-route")) continue;

                waits |= Arrays.stream(each.getStackTrace()).anyMatch(frame -> frame.getMethodName().equals("waitFor"));
                // Not the lock it waits on, which a wait gives back
                for (MonitorInfo lock : each.getLockedMonitors())
                {
                    if (lock.getClassName().startsWith("org.traincontrol")) held.add(lock.getClassName());
                }
            }

            return waits;
        }, 1000);
    }

    /**
     * A Stop while the start waits for its answers goes out at once, and the train is not sent.
     *
     * MUTATION: in `Journeys.executePathInternal`, read `stopsAtDispatch` after `askTheSensors`.
     */
    @Test(timeOut = 120000)
    public void testAStopDuringTheWaitSendsNothing() throws Exception
    {
        onTheRailway(() ->
        {
            this.station.answerLate(B, 5000);
            this.station.onQuery(B, () -> this.layout.stopEveryTrainWhereItIs());
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");

            assertFalse(ended(journey), "the train was sent after the stop");
            assertTrue(this.log.stream().anyMatch(line -> LogTap.says(line, "autolayout.log.notSentAfterTheStop")),
                "the log does not say why: " + this.log);
        });
    }

    /**
     * The connection lost while the start waits: the train is not sent, no switch is thrown for it, and the reconnect's
     * own pass asks every sensor, the route's too.
     *
     * MUTATION: in `Journeys.executePathInternal`, ask after the `isReplacingConnection` check.
     */
    @Test(timeOut = 120000)
    public void testAConnectionLostDuringTheWaitSendsNothing() throws Exception
    {
        NetworkProxy.setTcpTimeoutsForATest(500, 3, 300);

        onTheRailway(() ->
        {
            Accessory turnout = this.model.newSwitch(233, Accessory.accessoryDecoderType.MM2, false);
            this.layout.getEdge("RA", "RB").addConfigCommand(turnout.getName(), Accessory.accessorySetting.TURN);
            this.station.answerLate(B, 5000);
            this.station.onQuery(C, () ->
            {
                try
                {
                    this.station.sensorUnseen(B, true);
                    this.station.drop();
                }
                catch (java.io.IOException e)
                {
                    throw new java.io.UncheckedIOException(e);
                }
            });

            assertFalse(ended(send(this.train, "RA", "RB", "RC")), "the train was sent though the connection was lost");
            assertFalse(turnout.isSwitched(), "the route was set though the connection was lost");
            assertComes(() -> this.station.connections() == 2 && !this.model.isReplacingConnection(), "TCP did not come back");
            assertTrue(shows(B, true), "the reconnect did not ask for the route's sensors");
        });
    }

    /**
     * While a reconnect's own pass is under way a journey does not ask: each sensor is asked once, and its answer counts.
     *
     * MUTATION: in `NetworkProxy.askSensors`, take out `isAwaitingTheStation()`.
     */
    @Test(timeOut = 120000)
    public void testAReconnectsPassIsLeftAlone() throws Exception
    {
        NetworkProxy.setTcpTimeoutsForATest(2000, 3, 300);

        onTheRailway(() ->
        {
            int before = queriesFor(B);
            this.station.sensorUnseen(B, true);
            this.station.answerLate(B, 900);
            this.station.drop();
            assertComes(() -> queriesFor(B) == before + 1 && queriesFor(C) == before + 1 && queriesFor(D) == before + 1
                && queriesFor(APART) == before + 1 && queriesFor(A) == before + 1, "the reconnect did not ask them all");
            assertTrue(this.model.isReplacingConnection(), "precondition: the hold is over");
            this.model.askSensors(Collections.singleton(C), contact -> null, 0);

            assertComes(() -> !this.model.isReplacingConnection(), "the hold did not end");
            assertTrue(shows(B, true), "the reconnect's answer did not count");
            assertComes(() -> !asking(), "a pass did not end");
            assertEquals(queriesFor(C), before + 1, "a journey asked during the reconnect's pass");
        });
    }

    /**
     * Nothing is asked for a CS2, in a simulated run, or while transmission is off, nor at the end of a journey refused.
     *
     * MUTATION: in `MarklinControlStation.askSensors`, take out `isCS3` or `on`.  And: in `RunControl.askTheSensors`,
     * `isSimulate`.  And: in `Journeys.executePath`, `milestones != null`.
     */
    @Test(timeOut = 120000)
    public void testOnlyARouteOnACS3Asks() throws Exception
    {
        onTheRailway(() ->
        {
            List<Edge> path = Arrays.asList(this.layout.getEdge("RA", "RB"));
            this.station.sensor(B, true);
            assertComes(() -> shows(B, true), "precondition: not occupied");
            int before = this.station.queries().size();
            assertFalse(this.layout.executePath(path, this.train, 30, null), "precondition: it was not refused");
            assertComes(() -> !asking(), "the pass did not end");
            assertEquals(this.station.queries().size(), before + 2,
                "a refused journey asked at its end, or not at its start: " + this.log);

            StandInStation.setCS3(this.model, false);
            assertFalse(this.layout.executePath(path, this.train, 30, null), "precondition: it was not refused");
            StandInStation.setCS3(this.model, true);
            this.model.setNetworkCommState(false);
            assertFalse(this.layout.executePath(path, this.train, 30, null), "precondition: it was not refused");
            this.model.setNetworkCommState(true);
            Reflect.set(Layout.class, this.layout, "simulate", true);
            assertFalse(this.layout.executePath(path, this.train, 30, null), "precondition: it was not refused");
            Reflect.set(Layout.class, this.layout, "simulate", false);
            everyFrameIsIn(true);
            assertEquals(this.station.queries().size(), before + 2, "a CS2, a simulation or a station switched off was asked");
        });
    }
}
