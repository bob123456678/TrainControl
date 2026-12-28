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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.RunControl;
import org.traincontrol.base.Accessory;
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
    private static final long WAIT_MS = 10000;

    /** Contacts of the station's Link S88: along the railway A - B - C - D, and one outside it. */
    private static final int A = 901;
    private static final int B = 902;
    private static final int C = 903;
    private static final int D = 904;
    private static final int APART = 905;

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

    /** A CS3 over TCP that has shown A occupied and the others clear, and a train on A of the railway A - B - C - D. */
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
                    assertComes(() -> tcp.connections() == 1 && !this.model.isConfirming(), "precondition: not on TCP");

                    for (int contact : new int[] {A, B, C, D, APART})
                    {
                        tcp.sensor(contact, true);
                        if (contact != A) tcp.sensor(contact, false);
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
        for (int contact : contacts) this.station.send(TcpStation.event(MINE, contact, false));
        everyFrameIsIn(true);
    }

    /** Asks for the sensors of a piece of track as another train's journey over it does when it ends. */
    private void anotherJourneyAsks(String from, String to) throws Exception
    {
        Reflect.call(RunControl.class, this.layout.runs(), "askTheSensors",
            Collections.singletonList(this.layout.getEdge(from, to)), 0L);
    }

    /** Skip Missed Sensors off and on. */
    @DataProvider(name = "skipMissed")
    public Object[][] skipMissed()
    {
        return new Object[][] {{false}, {true}};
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
                assertComes(() -> queriesFor(C) > asked && !this.proxy.isAsking(), "nothing was asked and answered");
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
     * Answers that come after the start stopped waiting arrive nowhere: the train is on its way to the sensors by then,
     * and an "occupied" would be its arrival, or with Skip Missed Sensors on, its progress.  Its real presses count, of a
     * bus that reports them with old state = new state too, once no answer can be due.
     *
     * MUTATION: in `MarklinFeedback.parseMessage`, take out `isAwaited`.  And: in `NetworkProxy.isRecent`, only
     * `asked != null`.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testALateAnswerIsNoArrivalAndNoProgress(boolean skipMissed) throws Exception
    {
        onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B, C, D);
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB", "RC");
            assertComes(() -> queriesFor(B) == 1 && queriesFor(C) == 1, "nothing was asked at the start");
            assertComes(() -> this.layout.runs().isOnATrip(this.train), "the start did not go on without an answer");
            this.station.send(TcpStation.answer(MINE, C, true));
            this.station.send(TcpStation.answer(MINE, B, true));
            everyFrameIsIn(false);
            assertComes(() -> this.train.getSpeed() > 0, "the train did not set off");

            assertFalse(shows(B, true) || shows(C, true), "an answer was applied to a sensor the train awaits");
            assertFalse(journey.isDone(), "an answer was taken for the arrival: " + this.log);
            assertEquals(this.layout.getReachedMilestones(this.train).size(), 1, "an answer was taken for progress");

            // An ask with no answer ends a second after its query, which is later than B's
            anotherJourneyAsks("RC", "RD");
            assertComes(() -> queriesFor(D) == 1 && !this.proxy.isAsking(), "the ask did not end");
            this.station.send(TcpStation.answer(MINE, B, true));
            assertComes(() -> this.layout.getReachedMilestones(this.train).size() == 2, "a press was taken for an answer");
            this.station.sensor(C, true);
            assertTrue(ended(journey), "the train's own presses did not bring it in");
        });
    }

    /**
     * A sensor asked for one train and then for another: the first answer lets the second train go, and the answer to its
     * own question, late, is no arrival either.
     *
     * MUTATION: in `NetworkProxy.learn`, take a query for answered, and out of `routeAsked`, with the first answer.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testAnAnswerAfterAnothersIsNoArrival(boolean skipMissed) throws Exception
    {
        onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B);
            anotherJourneyAsks("RA", "RB");
            assertComes(() -> queriesFor(B) == 1, "nothing was asked for the first train");
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");
            assertComes(() -> queriesFor(B) == 2, "nothing was asked at the start");
            this.station.send(TcpStation.answer(MINE, B, false));
            assertComes(() -> this.layout.runs().isOnATrip(this.train), "the first answer did not let the train go");
            this.station.send(TcpStation.answer(MINE, B, true));
            everyFrameIsIn(false);
            assertComes(() -> this.train.getSpeed() > 0 || journey.isDone(), "the train did not set off");

            assertFalse(shows(B, true), "an answer was applied to a sensor the train awaits");
            assertFalse(journey.isDone(), "an answer was taken for the arrival: " + this.log);
            this.station.send(TcpStation.event(MINE, B, true));
            assertTrue(ended(journey), "the train's own press did not bring it in");
        });
    }

    /**
     * An answer heard before the train claims its route and applied after it, the sensors' thread being busy, is no
     * arrival and no progress either, nor is it once the train has reached the sensor before.
     *
     * MUTATION: in `NetworkProxy.learn`, stamp `awaited.test(contact)` as the frame is heard.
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
                    assertComes(() -> queriesFor(C) == 2 && !this.proxy.isAsking(), "the other's ask was not answered");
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

    /**
     * An answer sets off no route armed on its sensor: not the one still due once earlier ones have ended every ask, nor
     * one that finds a train on its way there, whose own press sets it off.
     *
     * MUTATION: in `NetworkProxy.learn`, take out `askedAgain`.  And: in `askOnce`, its `isRecent`.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testAnAnswerSetsOffNoRouteArmedOnItsSensor(boolean skipMissed) throws Exception
    {
        onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B);
            this.model.newSwitch(233, Accessory.accessoryDecoderType.MM2, false);
            assertTrue(this.model.newRoute("Asks armed", new ArrayList<>(Collections.singletonList(
                RouteCommand.RouteCommandAccessory(233, Accessory.accessoryDecoderType.MM2, true))), B,
                MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null), "precondition: no route");
            MarklinRoute armed = this.model.getRoute("Asks armed");
            assertComes(() -> RouteMonitor.waitingFor(armed, true), "precondition: the route does not wait for B");

            anotherJourneyAsks("RA", "RB");
            anotherJourneyAsks("RA", "RB");
            for (int asked = 2; asked <= 3; asked++)
            {
                final int queries = asked;
                assertComes(() -> queriesFor(B) == queries, "B was not asked again");
                this.station.send(TcpStation.answer(MINE, B, false));
                assertComes(() -> !this.proxy.isAsking(), "one answer did not end every ask");
                if (asked == 2) anotherJourneyAsks("RA", "RB");
            }

            this.station.send(TcpStation.answer(MINE, B, true));
            assertComes(() -> shows(B, true) && RouteMonitor.waitingFor(armed, false), "the state was not taken");
            assertEquals(timesFired(), 0, "an answer set off the route: " + this.log);

            this.station.send(TcpStation.event(MINE, B, false));
            assertComes(() -> shows(B, false) && RouteMonitor.waitingFor(armed, true), "B did not clear");
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");
            assertComes(() -> queriesFor(B) == 4 && this.layout.runs().isOnATrip(this.train), "the train was not sent");
            this.station.send(TcpStation.answer(MINE, B, true));
            everyFrameIsIn(false);
            assertFalse(shows(B, true), "an answer was applied to a sensor the train awaits");
            this.station.send(TcpStation.event(MINE, B, true));
            assertTrue(ended(journey), "the train's own press did not bring it in");
            assertComes(() -> timesFired() == 1, "the train's own press did not set off the route once");
        });
    }

    private long timesFired()
    {
        synchronized (this.log)
        {
            return this.log.stream().filter(line -> line.contains(I18n.f("route.s88Triggered", "Asks armed"))).count();
        }
    }

    /**
     * A Sync's answer still brings a train in, as a reconnect's does (a press lost meanwhile), though the train's start
     * asks for the sensor at the same time, before the Sync or after it.
     *
     * MUTATION: in `NetworkProxy.askOnce`, take out `syncDue.addAll`.  And: `routeAsked.remove`.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testASyncsAnswerBringsATrainInThoughItsStartAskedToo(boolean skipMissed) throws Exception
    {
        for (boolean syncFirst : new boolean[] {true, false}) onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B);
            Thread sync = new Thread(this.proxy::syncSensors, "asks-sync");
            sync.setDaemon(true);
            if (syncFirst) sync.start();
            assertComes(() -> !syncFirst || queriesFor(B) == 1, "the Sync did not ask");
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");
            assertComes(() -> queriesFor(B) == (syncFirst ? 2 : 1), "nothing was asked at the start");

            if (!syncFirst)
            {
                sync.start();
                assertComes(() -> queriesFor(B) == 2, "the Sync did not ask");
                this.station.send(TcpStation.answer(MINE, B, false));
            }

            assertComes(() -> this.layout.runs().isOnATrip(this.train), "the train was not sent");
            this.station.send(TcpStation.answer(MINE, B, true));
            assertTrue(ended(journey), "the Sync's answer did not bring the train in, the Sync first: " + syncFirst);
        });
    }

    /**
     * And no more than its answer: the start's own is no arrival while that Sync still waits for another sensor, nor
     * after one that got no answer for this one.
     *
     * MUTATION: in `NetworkProxy.deliver`, take out `syncDue.remove`.  And: in `askOnce`, `syncDue.removeAll`.
     */
    @Test(timeOut = 120000, dataProvider = "skipMissed")
    public void testTheStartsAnswerIsNoArrivalForASyncBeforeIt(boolean skipMissed) throws Exception
    {
        for (boolean answered : new boolean[] {true, false}) onTheRailway(() ->
        {
            Layout.COUNT_LATER_SENSORS = skipMissed;
            answeredByTheClaim(B, C);
            Thread sync = new Thread(this.proxy::syncSensors, "asks-sync");
            sync.setDaemon(true);
            sync.start();
            assertComes(() -> queriesFor(B) == 1 && queriesFor(C) == 1, "the Sync did not ask");
            if (answered) this.station.send(TcpStation.answer(MINE, B, false));
            else assertComes(() -> !sync.isAlive(), "the Sync did not end");
            CompletableFuture<Boolean> journey = send(this.train, "RA", "RB");
            assertComes(() -> queriesFor(B) == 2 && this.layout.runs().isOnATrip(this.train), "the train was not sent");
            assertEquals(sync.isAlive(), answered, "precondition: the Sync");
            this.station.send(TcpStation.answer(MINE, B, true));
            everyFrameIsIn(false);

            assertFalse(shows(B, true), "an answer was applied to a sensor the train awaits");
            assertFalse(journey.isDone(), "an answer was taken for the arrival: " + this.log);
            this.station.send(TcpStation.event(MINE, B, true));
            assertTrue(ended(journey), "the train's own press did not bring it in");
        });
    }

    /**
     * A sensor not asked yet when a train sets off over it is not asked any more: its answer would come with the train
     * on its way.
     *
     * MUTATION: in `NetworkProxy.askOnce`, take out `awaited.test`.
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
                this.station.send(TcpStation.event(MINE, contact, false));
            }
            everyFrameIsIn(true);
            int before = this.station.queries().size();
            AtomicBoolean onItsWay = new AtomicBoolean();
            this.proxy.askSensors(many, contact -> onItsWay.get(), 0);
            assertComes(() -> this.station.queries().size() > before, "nothing was asked");
            onItsWay.set(true);
            assertComes(() -> !this.proxy.isAsking(), "the pass did not end");
            everyFrameIsIn(false);
            assertTrue(this.station.queries().size() < before + many.size(), "every sensor was asked after the train set off");
        });
    }

    /**
     * A journey that ends does not ask for a sensor another train's journey waits for: its answer would be that train's
     * arrival.
     *
     * MUTATION: in `RunControl.askTheSensors`, `s88 -> false`.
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
            assertComes(() -> queriesFor(D) > askedD && !this.proxy.isAsking(), "the end asked nothing");

            assertEquals(queriesFor(B), askedB, "the end asked for the sensor the other train waits for");
            assertFalse(second.isDone(), "the first train's end was the other's arrival");
            this.station.sensorUnseen(B, false);
            this.station.sensor(B, true);
            assertTrue(ended(second), "the other train's own press did not bring it in");
        });
    }

    /**
     * One pass neither waits for another nor ends it: with a sensor that does not answer asked by one, the other's is
     * answered at once.  And an answer due since before an event loses against the event though the sensor was asked
     * again meanwhile (OB-418).
     *
     * MUTATION: in `NetworkProxy.askOnce`, hold `pacing` for the whole pass.  And: `overtaken.put` for the
     * `putIfAbsent`.
     */
    @Test(timeOut = 120000)
    public void testTwoPassesDoNotDisturbEachOther() throws Exception
    {
        onTheRailway(() ->
        {
            int silent = 801;
            this.station.send(TcpStation.event(MINE, silent, false));
            assertComes(() -> shows(silent, false), "precondition: the contact was not heard");

            this.proxy.askSensors(Collections.singleton(silent), contact -> false, 0);
            assertComes(() -> queriesFor(silent) == 1, "nothing was asked");
            this.station.sensorUnseen(B, true);
            this.proxy.askSensors(Collections.singleton(B), contact -> false, WAIT_MS);
            assertTrue(shows(B, true), "the second pass has no answer");
            assertTrue(this.proxy.isAsking(), "the second pass waited for the first, or ended it");

            this.station.send(TcpStation.event(MINE, silent, true));
            assertComes(() -> shows(silent, true), "a real event during the passes was lost");
            this.proxy.askSensors(Collections.singleton(silent), contact -> false, 0);
            assertComes(() -> queriesFor(silent) == 2, "it was not asked again");
            this.station.send(TcpStation.answer(MINE, silent, false));
            everyFrameIsIn(true);
            assertTrue(shows(silent, true), "an answer from before the event undid it");
        });
    }

    /**
     * While the start waits for the station, neither its thread nor the one that asks holds the railway, a locomotive, a
     * sensor or the connection, which a sensor's or the power's frame may need.
     *
     * MUTATION: in `Journeys.executePathInternal`, `synchronized (loc)` around `askTheSensors`.  And: in
     * `NetworkProxy.askSensors`, `synchronized (this)` around `asking.join(waitMs)`.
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

                waits |= Arrays.stream(each.getStackTrace()).anyMatch(frame -> frame.getMethodName().equals("join"));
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
            this.model.askSensors(Collections.singleton(C), contact -> false, 0);

            assertComes(() -> !this.model.isReplacingConnection(), "the hold did not end");
            assertTrue(shows(B, true), "the reconnect's answer did not count");
            assertComes(() -> !this.proxy.isAsking(), "a pass did not end");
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
            assertComes(() -> !this.proxy.isAsking(), "the pass did not end");
            assertEquals(this.station.queries().size(), before + 2, "a refused journey asked at its end, or not at its start");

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
