package core;

import java.io.File;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BiFunction;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.marklin.udp.NetworkProxy;
import org.traincontrol.model.ModelListener;
import org.traincontrol.util.I18n;
import support.FastSimulation;
import support.Packets;
import support.Reflect;
import support.StandInStation;
import support.StationRig;
import support.TcpStation;
import static support.Settle.until;

/**
 * A CS3's TCP connection dropped in the middle of an autonomy run, end to end (FR-186): the model syncs with a stand-in
 * CS3 and connects to its TCP port, autonomy runs test/autonomy_sanity.json with its sensors simulated, and the station
 * drops the connection and refuses the first two reconnect tries, at least 2.4 s with the tries shortened.  During the gap the program
 * gives a train a speed, and a handset drives another train and throws a switch, broadcast over UDP as a CS3 does.
 * A simulation's station is always 127.0.0.1, so once the model has connected its UDP and its reconnects are aimed at
 * a loopback address of this class's own, where the test reads the UDP as the station would, and answers it from there
 * once `onUdp` is set.
 *
 * @author Adam
 */
public class testAutonomyRidesOutADroppedConnection
{
    private static final String STATION = "127." + (16 + java.util.concurrent.ThreadLocalRandom.current().nextInt(239))
        + "." + java.util.concurrent.ThreadLocalRandom.current().nextInt(256) + "."
        + (1 + java.util.concurrent.ThreadLocalRandom.current().nextInt(254));

    private static final String CS3_INFO = "{\"softwareVersion\":\"2.6.1 (Build 3)\"}";

    /** Reconnect tries refused before the station takes connections again: 2 makes the gap about 2.4 s at least. */
    private static final int TRIES_REFUSED = 2;

    /**
     * A route that passed the gate and was set going just before the loss was found logs its start just after it;
     * one whose route was still being set is given back.
     */
    private static final long LOCK_GRACE_MS = 1500;

    /** Contacts of the station's Link S88 outside the railway: one shown occupied, one clear, both changed unseen. */
    private static final int SEEN = 901;
    private static final int UNSEEN = 902;

    /** Something logged or sent, and when (System.currentTimeMillis). */
    private static final class Stamped<T>
    {
        final long at;
        final T what;

        Stamped(long at, T what)
        {
            this.at = at;
            this.what = what;
        }
    }

    private final List<Stamped<String>> log = Collections.synchronizedList(new ArrayList<>());

    // What the model sent over UDP to the station's address
    private final List<Stamped<byte[]>> udp = Collections.synchronizedList(new ArrayList<>());

    // The station's address and UDP port, while a rig is open
    private volatile DatagramSocket wire;

    // The station as UDP reaches it: null while it is silent there, else it answers each frame it is sent
    private volatile TcpStation onUdp;

    // How long after a query over UDP the sensor's state is answered: none below 0
    private volatile long sensorsAnswerAfterMs;

    // The port the proxy hears UDP on
    private int udpPort;

    private final Handler tap = new Handler()
    {
        @Override
        public void publish(LogRecord record)
        {
            if (record != null && record.getMessage() != null)
            {
                log.add(new Stamped<>(record.getMillis(), record.getMessage()));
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

    /**
     * The drop, ridden out: the log says lost, then reconnected; no new route starts in the gap and routes resume
     * after; a speed given in the gap goes over UDP at once and no command given before or during the gap reaches the
     * station again; the handset's train and switch are left as the handset left them; the log counts the commands
     * that may not have arrived; the sensors changed unseen in the gap match the station once reconnected.
     *
     * MUTATION: take the `isReplacingConnection()` gate out of `waitWhileThePowerIsOff` and `executePathInternal`.
     */
    @Test(timeOut = 240000)
    public void testAutonomyRidesOutADroppedConnection() throws Exception
    {
        ride(true);
    }

    /**
     * The same drop, and the station never takes a connection again: UDP takes over for the session, and no route starts
     * while the station is silent there (OB-625).  Once it answers, here a ping no window sent, its sensors are read
     * again, the log says the connection is back, and routes resume over UDP.
     *
     * MUTATION: in `NetworkProxy.recover`, take out `this.unheard = true;`.  And: in
     * `awaitAnAnswerAndAsk`, take out `sendUdp(PROBE)`.
     */
    @Test(timeOut = 240000)
    public void testRoutesResumeOnUdpOnlyOnceTheStationAnswers() throws Exception
    {
        ride(false);
    }

    /**
     * A sensor that changed while the station was silent keeps a train from being sent into it: the hold lasts until
     * the sensors have answered, not only until the station has (OB-625).
     *
     * MUTATION: in `NetworkProxy.awaitAnAnswerAndAsk`, `this.unheard = false;` before the `ask` as well.
     */
    @Test(timeOut = 240000)
    public void testNoTrainIsSentOntoASensorOccupiedWhileTheStationWasSilent() throws Exception
    {
        onUdpWithATrain((model, station, layout, train) ->
        {
            layout.setLocomotivesToRun(Arrays.asList(train));
            layout.runLocomotives();
            station.sensorUnseen(UNSEEN, true);
            assertFalse(until(() -> train.getSpeed() > 0, 2000), "a train set off while the station was silent: "
                + texts());

            this.sensorsAnswerAfterMs = 800;
            this.onUdp = station;
            fromTheStation(PING_ANSWER);

            awaitTheHoldsEnd(model, train);
            fromTheStation(TcpStation.event(TcpStation.LINK_S88, UNSEEN, false));
            awaitDeparture(train);
        });
    }

    /**
     * The same when TCP comes back: with the sensor's answer still on its way no train is sent, while a command goes
     * out at once and the window's mark no longer says the station is not answering (OB-627).
     *
     * MUTATION: in `NetworkProxy.recover`, take out `this.unheard = true;` after `useTcp(fresh)`.  And: in
     * `isNotAnswering`, ask `this.unheard` on TCP too.
     */
    @Test(timeOut = 240000)
    public void testNoTrainIsSentOntoASensorOccupiedWhileTcpWasReplaced() throws Exception
    {
        onTcpWithATrain((model, station, layout, train) ->
        {
            layout.setLocomotivesToRun(Arrays.asList(train));
            cableOut(station);
            layout.runLocomotives();
            station.sensorUnseen(UNSEEN, true);
            station.answerLate(UNSEEN, 800);
            station.reopen(STATION);
            awaitLine("network.tcpReconnected", 10000);
            boolean silent = model.isConnectionNotAnswering();
            train.setF(1, true);
            boolean sent = until(() -> aimedAt(station.receivedOn(2), train.getIntUID()) > 0, 500);
            boolean held = model.isReplacingConnection();

            awaitTheHoldsEnd(model, train);
            assertTrue(sent && held, "a function given while the sensors were asked did not go over TCP at once: sent "
                + sent + ", still held " + held);
            assertFalse(silent, "the station reads as not answering though it is back on TCP");

            station.sensor(UNSEEN, false);
            awaitDeparture(train);
        });
    }

    /**
     * A second loss while the sensors are asked is held to the end of its own questions: the first ones' end, here kept
     * back until TCP is back again, does not let trips start (OB-627).
     *
     * MUTATION: in `NetworkProxy.resync`, take out `this.liveEpoch.get() == epoch`.
     */
    @Test(timeOut = 240000)
    public void testASecondLossWhileTheSensorsAreAskedIsHeldToItsOwnEnd() throws Exception
    {
        onTcp(true, (model, station) ->
        {
            NetworkProxy proxy = proxyOf(model);
            java.util.concurrent.atomic.AtomicBoolean armed = new java.util.concurrent.atomic.AtomicBoolean();
            java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

            intercept(proxy, "logf", "network.sensorsResynced", () ->
            {
                if (!armed.compareAndSet(true, false)) return;
                reached.countDown();
                if (!release.await(20, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("never released");
            });

            // The questions over UDP end before TCP is back, so the ones kept back are TCP's
            this.onUdp = station;
            cableOut(station);
            assertTrue(until(() -> !proxy.isAsking(), 5000), "precondition: UDP's questions did not end: " + texts());
            armed.set(true);
            station.reopen(STATION);
            assertTrue(reached.await(15, java.util.concurrent.TimeUnit.SECONDS), "precondition: no questions over TCP: "
                + texts());
            assertTrue(model.isReplacingConnection() && proxy.isOnTcp(), "new trips were let go before the sensors'"
                + " questions had ended: " + texts());

            station.drop();
            station.sensorUnseen(UNSEEN, true);
            station.answerLate(UNSEEN, 800);
            assertTrue(until(() -> station.connections() == 3 && proxy.isOnTcp(), 15000), "precondition: TCP was not back"
                + " a second time: " + texts());
            release.countDown();

            assertFalse(until(() -> !model.isReplacingConnection(), 500), "new trips were let go by the end of the"
                + " questions from before the second loss: " + texts());
            assertTrue(until(() -> !model.isReplacingConnection(), 5000), "the hold never ended: " + texts());
            assertTrue(matchesTheStation(model, station), "new trips were let go on a sensor's old state: " + texts());
        });
    }

    /**
     * The hold ends only once the last answer has set its sensor, over TCP and UDP, though the thread that hands the
     * answers on or the one that sets the sensors is held up meanwhile (OB-629).
     *
     * MUTATION: in `NetworkProxy.deliver`, count the answer before `receiveMessage`.  And: take `awaitSensorsApplied()`
     * out of `resync`, or out of `awaitAnAnswerAndAsk`.
     */
    @Test(timeOut = 240000)
    public void testTheHoldLastsUntilTheLastAnswerHasSetItsSensor() throws Exception
    {
        for (boolean handingOn : new boolean[] {true, false})
        {
            onTcpWithATrain((model, station, layout, train) ->
            {
                layout.setLocomotivesToRun(Arrays.asList(train));
                cableOut(station);
                layout.runLocomotives();
                station.sensorUnseen(UNSEEN, true);
                holdUp(model, handingOn);
                station.reopen(STATION);
                awaitTheHoldsEnd(model, train);
            });

            onUdpWithATrain((model, station, layout, train) ->
            {
                layout.setLocomotivesToRun(Arrays.asList(train));
                layout.runLocomotives();
                station.sensorUnseen(UNSEEN, true);
                holdUp(model, handingOn);
                this.onUdp = station;
                fromTheStation(PING_ANSWER);
                awaitTheHoldsEnd(model, train);
            });
        }
    }

    /**
     * Once TCP is back the hold ends though there is no sensor to ask, one never answers, the questions fail with an
     * error (OB-627), or the thread that sets the sensors is stuck (OB-629).
     *
     * MUTATION: in `NetworkProxy.resync`, end the hold after the `ask` instead of in its `finally`.  And: in
     * `MarklinControlStation.awaitSensorsApplied`, `get()` without a limit.
     */
    @Test(timeOut = 240000)
    public void testTheHoldEndsWithTheQuestionsWhateverComesOfThem() throws Exception
    {
        for (String sensors : new String[] {"none", "silent", "failing", "stuck"})
        {
            onTcp(!sensors.equals("none"), (model, station) ->
            {
                NetworkProxy proxy = proxyOf(model);
                java.util.concurrent.CountDownLatch heard = new java.util.concurrent.CountDownLatch(1);

                // A connection that has carried a frame is tried again
                intercept(proxy, "receiveMessage", null, heard::countDown);
                station.send(PING_ANSWER);
                assertTrue(heard.await(5, java.util.concurrent.TimeUnit.SECONDS), "precondition: nothing carried");

                if (sensors.equals("silent")) station.answerLate(UNSEEN, 60000);
                if (sensors.equals("failing")) intercept(proxy, "knownSensors", null, () ->
                {
                    throw new IllegalStateException("a fault injected into the sensors' questions");
                });

                if (sensors.equals("stuck")) keepBusy(model, 20000);

                cableOut(station);
                station.reopen(STATION);
                awaitLine("network.tcpReconnected", 10000);
                assertTrue(until(() -> !model.isReplacingConnection(), 10000), "the hold never ended, sensors " + sensors
                    + ": " + texts());
                assertTrue(until(() -> !proxy.isConfirming(), 5000), "S88 routes stayed held, sensors " + sensors);
                assertTrue(proxy.isOnTcp(), "precondition: not on TCP");
            });
        }
    }

    /**
     * While the station is silent after UDP took over, a train sent by hand is refused with the reason, and a Stop and a
     * speed 0 still go out at once; once the station answers the train can be sent (OB-625).
     *
     * MUTATION: in `MarklinControlStation.isReplacingConnection`, take out `isAwaitingTheStation()`.  And: in
     * `NetworkProxy.sendMessage`, `if (this.unheard) return false;` first.
     */
    @Test(timeOut = 240000)
    public void testAHandSendIsRefusedAndAStopIsNotUntilTheStationAnswers() throws Exception
    {
        onUdpWithATrain((model, station, layout, train) ->
        {
            List<Edge> path = Arrays.asList(layout.getEdge("OUA", "OUB"));

            Thread refused = sendByHand(layout, path, train);
            assertTrue(until(() -> !refused.isAlive() || train.getSpeed() > 0, 5000), "precondition: the send neither"
                + " ended nor set off: " + texts());
            assertEquals(train.getSpeed(), 0, "a hand send went ahead while the station was silent: " + texts());
            assertTrue(said("autolayout.log.notSentReconnecting"), "the refusal gave no reason: " + texts());

            long at = System.currentTimeMillis();
            model.stop();
            train.setSpeed(0);
            assertTrue(until(() -> udpSince(at).stream().anyMatch(f -> command(f) == CS2Message.CMD_SYSTEM
                && f[9] == CS2Message.CMD_SYSSUB_STOP), 900), "a Stop was held while the station was silent");
            assertTrue(until(() -> aimedAt(udpSince(at), train.getIntUID()) > 0, 900), "a speed 0 was held while the"
                + " station was silent");

            this.onUdp = station;
            fromTheStation(PING_ANSWER);
            assertTrue(until(() -> !model.isReplacingConnection(), 5000), "the hold never ended: " + texts());

            sendByHand(layout, path, train);
            assertTrue(until(() -> train.getSpeed() > 0, 5000), "a hand send was refused though the station answered: "
                + texts());
        });
    }

    /**
     * Only an answer from the station's own address, heard since UDP took over, ends the hold: not another address's, not
     * a frame that is no answer, not what was still queued.  Until then the window's mark says it is not answering, and
     * nothing is asked beside a window's own pings, whose latency another answer would falsify.  Sensors that never
     * answer do not keep the hold on (OB-625).
     *
     * MUTATION: in `NetworkProxy.deliverUdp`, take out `this.transmitIP.equals(from)`, or `(buffer[1] & 1) != 0`.  And:
     * in `awaitAnAnswerAndAsk`, take out the `awaitTheBacklog` loop, or repeat the `ask` until a sensor answers.  And: in
     * `isNotAnswering`, take out `this.unheard`.  And: in `sendUdp`, take out `this.pinged = true`.
     */
    @Test(timeOut = 240000)
    public void testOnlyAFreshAnswerFromTheStationEndsTheHold() throws Exception
    {
        onTcp(true, (model, station) ->
        {
            NetworkProxy proxy = proxyOf(model);
            java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.atomic.AtomicBoolean once = new java.util.concurrent.atomic.AtomicBoolean();

            // The UDP listener is held up over the first datagram, so the next is still queued when UDP takes over
            intercept(proxy, "receiveMessage", null, () ->
            {
                if (once.compareAndSet(false, true) && !release.await(20, java.util.concurrent.TimeUnit.SECONDS))
                {
                    throw new IllegalStateException("never released");
                }
            });

            station.drop();
            station.refuse();
            awaitLine("network.tcpLostReconnecting", 5000);
            fromTheStation(PING_ANSWER);
            fromTheStation(PING_ANSWER);
            awaitLine("network.tcpReconnectFailed", 10000);
            release.countDown();

            assertHeld(model, "an answer queued before UDP took over");
            broadcast(proxy, PING_ANSWER);
            assertHeld(model, "an answer from another address");
            fromTheStation(PING);
            assertHeld(model, "a frame that is no answer");
            assertTrue(model.isConnectionNotAnswering(), "a silent station reads as answering");
            assertEquals(udpSince(0).stream().filter(f -> command(f) == CS2Message.CAN_CMD_PING).count(), 3L, "the"
                + " station was pinged beside the window's own three pings");

            this.sensorsAnswerAfterMs = -1;
            this.onUdp = station;
            fromTheStation(PING_ANSWER);
            assertTrue(until(() -> !model.isConnectionNotAnswering(), 1000), "an answering station reads as silent");
            assertTrue(until(() -> !model.isReplacingConnection(), 5000), "sensors that never answer kept the hold on: "
                + texts());
        });
    }

    /**
     * The other two ways into UDP wait for the station too (OB-625): a connection that never carried a frame, which is
     * not tried again, and a listener ended by an error.  The first answer comes inside the confirmation of the
     * sensors, so no S88 route fires on it (D133).
     *
     * MUTATION: in `NetworkProxy.readTcp`'s catch, take out `this.unheard = true;`, or `awaitTheStation();`.  And: in
     * `recover`, `this.unheard = retry;`.  And: in `deliverUdp`, `beginAsk(true)` to `beginAsk(false)`.
     */
    @Test(timeOut = 240000)
    public void testEveryWayIntoUdpWaitsForTheStation() throws Exception
    {
        for (boolean carried : new boolean[] {false, true})
        {
            onTcp(carried, (model, station) ->
            {
                if (carried) intercept(proxyOf(model), "logf", "network.tcpLostReconnecting", () ->
                {
                    throw new IllegalStateException("a fault injected into the listener");
                });

                station.drop();
                awaitLine("network.tcpLostUsingUdp", 10000);
                assertHeld(model, "nothing");

                NetworkProxy proxy = proxyOf(model);
                java.util.concurrent.atomic.AtomicBoolean confirming = new java.util.concurrent.atomic.AtomicBoolean();
                intercept(proxy, "receiveMessage", null, () -> confirming.set(proxy.isConfirming()));

                fromTheStation(PING_ANSWER);
                assertTrue(until(() -> !model.isReplacingConnection(), 5000), "the hold never ended: " + texts());
                assertTrue(confirming.get(), "the first answer was delivered as an event a route may fire on");
                assertTrue(until(() -> !proxy.isConfirming(), 5000), "S88 routes stayed held after the sensors were asked");
            });
        }
    }

    /**
     * A CS3 that takes no TCP from the start is on UDP as a CS2 is, and is never held.
     *
     * MUTATION: in `NetworkProxy.startTcp`'s catch, `this.unheard = true;`.
     */
    @Test(timeOut = 240000)
    public void testACS3OnUdpFromTheStartIsNotHeld() throws Exception
    {
        TcpStation.forSimulations(TcpStation.closedPort("127.0.0.1"), () -> onRig(StandInStation.cs3("260", CS3_INFO),
            true, rig ->
        {
            assertTrue(rig.model.isCS3() && "UDP".equals(rig.model.getProtocol()), "precondition: no CS3 on UDP");
            runsUnheld(rig.model);
        }));
    }

    /**
     * A run with a CS2, which is never connected to over TCP, is never held.
     *
     * MUTATION: make `NetworkProxy.isReplacing` true whenever TCP is not the transport.
     */
    @Test(timeOut = 240000)
    public void testACS2RunIsNotHeld() throws Exception
    {
        File served = testACS2RequestsAreAsBefore.railway(
            new File(Files.createTempDirectory("tc-drop-cs2").toFile(), "s"));

        try (TcpStation station = new TcpStation())
        {
            TcpStation.forSimulations(station.port(), () -> onRig((path, n) -> path.equals("/config/geraet.vrs")
                ? testACS2RequestsAreAsBefore.CS2_DEVICE : StandInStation.file(served.getPath() + path), true, rig ->
            {
                assertTrue(rig.model.getNetworkCommState() && !rig.model.isCS3(), "precondition: no CS2 was found");
                runsUnheld(rig.model);
            }));

            assertEquals(station.connections(), 0, "a CS2 was connected to over TCP");
        }
    }

    /**
     * A simulation with no station is never held.
     *
     * MUTATION: as for the CS2.
     */
    @Test(timeOut = 240000)
    public void testASimulationIsNotHeld() throws Exception
    {
        onRig((path, n) -> null, false, rig ->
        {
            assertFalse(rig.model.getNetworkCommState(), "precondition: a station was found");
            runsUnheld(rig.model);
        });
    }

    private interface Check
    {
        void on(StationRig rig) throws Exception;
    }

    private interface Connected
    {
        void on(MarklinControlStation model, TcpStation station) throws Exception;
    }

    private interface WithATrain
    {
        void on(MarklinControlStation model, TcpStation station, Layout layout, MarklinLocomotive train) throws Exception;
    }

    private interface Interruption
    {
        void run() throws Exception;
    }

    /** A CS3's own ping, and its answer to one. */
    private static final byte[] PING = new CS2Message(CS2Message.CAN_CMD_PING, 0x4711, false, new byte[8]).getRawMessage();
    private static final byte[] PING_ANSWER = new CS2Message(CS2Message.CAN_CMD_PING, 0x4711, true, new byte[8])
        .getRawMessage();

    private static NetworkProxy proxyOf(MarklinControlStation model) throws Exception
    {
        return (NetworkProxy) Reflect.get(MarklinControlStation.class, model, "NetworkInterface");
    }

    /** A model on TCP to a station, over a connection that has carried a frame or not, giving up on it quickly. */
    private void onTcp(boolean carried, Connected check) throws Exception
    {
        NetworkProxy.setTcpTimeoutsForATest(500, 1, 300);

        try (TcpStation station = new TcpStation())
        {
            TcpStation.forSimulations(station.port(), () -> onRig(StandInStation.cs3("260", CS3_INFO), true, rig ->
            {
                assertTrue(until(() -> station.connections() == 1, 5000), "precondition: not on TCP: " + texts());

                if (carried)
                {
                    station.sensor(SEEN, true);
                    station.sensor(UNSEEN, true);
                    station.sensor(UNSEEN, false);
                    assertTrue(until(() -> matchesTheStation(rig.model, station), 5000), "precondition: nothing carried");
                }

                check.on(rig.model, station);
            }));
        }
        finally
        {
            NetworkProxy.restoreTcpTimeoutsAfterATest();
        }
    }

    /** The station gone from the network, and the loss found; its `reopen(STATION)` brings TCP back. */
    private void cableOut(TcpStation station) throws Exception
    {
        NetworkProxy.setTcpTimeoutsForATest(500, 3, 500);
        station.refuse();
        station.drop();
        awaitLine("network.tcpLostReconnecting", 5000);
    }

    /** As onTcpWithATrain, with TCP given up and the station silent on UDP. */
    private void onUdpWithATrain(WithATrain check) throws Exception
    {
        onTcpWithATrain((model, station, layout, train) ->
        {
            station.drop();
            station.refuse();
            awaitLine("network.tcpReconnectFailed", 10000);
            check.on(model, station, layout, train);
        });
    }

    /** A train standing on SEEN with one way to go, onto UNSEEN, both the station's own contacts. */
    private void onTcpWithATrain(WithATrain check) throws Exception
    {
        onTcp(true, (model, station) ->
        {
            MarklinLocomotive train = (MarklinLocomotive) model.getLocomotives().get(0);
            Layout layout = new Layout(model);

            layout.setSimulate(false);
            layout.createPoint("OUA", true, Integer.toString(SEEN));
            layout.createPoint("OUB", true, Integer.toString(UNSEEN));
            layout.createEdge("OUA", "OUB");
            layout.runs().makeCurrent();
            layout.getPoint("OUA").setLocomotive(train);
            train.setPreferredSpeed(30);

            try (FastSimulation fast = FastSimulation.unpace(layout))
            {
                check.on(model, station, layout, train);
            }
            finally
            {
                layout.stopLocomotives();
            }
        });
    }

    /** The hold ends with UNSEEN read as occupied, and the train is not sent into it. */
    private void awaitTheHoldsEnd(MarklinControlStation model, Locomotive train)
    {
        assertTrue(until(() -> said("autolayout.infoRoutesResumed"), 10000), "the hold never ended: " + texts());
        assertTrue(model.getFeedbackState(Integer.toString(UNSEEN)), "new routes resumed on the sensor's old state: "
            + texts());
        assertFalse(until(() -> train.getSpeed() > 0, 2000), "a train was sent into an occupied station: " + texts());
    }

    /** Holds up the next sensor answer on its way: where it is handed on, or on the thread that sets the sensor. */
    private static void holdUp(MarklinControlStation model, boolean handingOn) throws Exception
    {
        java.util.concurrent.atomic.AtomicBoolean first = new java.util.concurrent.atomic.AtomicBoolean(true);

        intercept(proxyOf(model), "receiveMessage", null, () ->
        {
            if (!proxyOf(model).isAsking()) return;
            if (handingOn) pauseFor(400);
            else if (first.getAndSet(false)) keepBusy(model, 2000);
        });
    }

    /** Keeps the thread that sets the sensors busy, as a long log line or a slow window would. */
    private static void keepBusy(MarklinControlStation model, long ms) throws Exception
    {
        ((java.util.concurrent.ExecutorService) Reflect.get(MarklinControlStation.class, model,
            "feedbackMessageProcessor")).submit(() -> pauseFor(ms));
    }

    private static boolean pauseFor(long ms) throws InterruptedException
    {
        return new java.util.concurrent.CountDownLatch(1).await(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void awaitDeparture(Locomotive train)
    {
        assertTrue(until(() -> train.getSpeed() > 0, 10000), "the train never set off once the station was free: "
            + texts());
    }

    /** Sends a train by hand on a thread of its own, which ends when the send is refused or the train arrives. */
    private static Thread sendByHand(Layout layout, List<Edge> path, Locomotive train)
    {
        Thread sending = new Thread(() -> layout.journeys().executePathByHand(path, train, 30, null, -1), "drop-hand-send");
        sending.setDaemon(true);
        sending.start();
        return sending;
    }

    /** Pings as a window does; new trips are still held 3 s on, longer than a pass, though `after` was just heard. */
    private void assertHeld(MarklinControlStation model, String after)
    {
        model.sendPing(true);
        assertFalse(until(() -> !model.isReplacingConnection(), 3000), "new trips were let go, the station silent since"
            + " UDP took over, by " + after + ": " + texts());
    }

    /** Runs `first` before each call of the model's method the proxy makes, only those naming `argument` unless null. */
    private static void intercept(NetworkProxy proxy, String method, String argument, Interruption first) throws Exception
    {
        ModelListener real = (ModelListener) Reflect.get(NetworkProxy.class, proxy, "model");

        Reflect.set(NetworkProxy.class, proxy, "model", java.lang.reflect.Proxy.newProxyInstance(
            ModelListener.class.getClassLoader(), new Class<?>[] {ModelListener.class}, (self, called, args) ->
        {
            if (called.getName().equals(method) && (argument == null || Arrays.asList(args).contains(argument))) first.run();

            return called.invoke(real, args);
        }));
    }

    /** Runs a check on a rig whose model sends UDP to STATION, with the log tapped and the UDP read. */
    private Object onRig(BiFunction<String, Integer, byte[]> answer, boolean atStartUp, Check check) throws Exception
    {
        this.log.clear();
        this.udp.clear();
        this.onUdp = null;
        this.sensorsAnswerAfterMs = 0;
        Logger logger = Logger.getLogger(MarklinControlStation.class.getName());
        logger.addHandler(this.tap);

        try (DatagramSocket wire = new DatagramSocket(new InetSocketAddress(InetAddress.getByName(STATION),
            NetworkProxy.TX_PORT)))
        {
            this.wire = wire;
            Thread reading = new Thread(() -> read(wire), "drop-udp-wire");
            reading.setDaemon(true);
            reading.start();

            File root = Files.createTempDirectory("tc-drop").toFile();

            try (StationRig rig = new StationRig(root, answer, false, atStartUp))
            {
                NetworkProxy proxy = proxyOf(rig.model);
                this.udpPort = udpPort(proxy);
                Reflect.set(NetworkProxy.class, proxy, "transmitIP", InetAddress.getByName(STATION));
                check.on(rig);
            }
        }
        finally
        {
            logger.removeHandler(this.tap);
        }

        return null;
    }

    private void read(DatagramSocket wire)
    {
        DatagramPacket packet = new DatagramPacket(new byte[64], 64);

        try
        {
            while (true)
            {
                wire.receive(packet);
                byte[] frame = Arrays.copyOf(packet.getData(), packet.getLength());
                this.udp.add(new Stamped<>(System.currentTimeMillis(), frame));

                if (this.onUdp != null) answer(wire, frame, packet.getSocketAddress());
            }
        }
        catch (java.io.IOException closed)
        {
            // The wire is closed with its rig
        }
    }

    /** Answers a frame as the station does: a query with its sensor's state, any other with itself, response bit set. */
    private void answer(DatagramSocket wire, byte[] frame, java.net.SocketAddress to) throws java.io.IOException
    {
        if (command(frame) != CS2Message.CMD_ACC_SENSOR)
        {
            frame[1] |= 1;
            wire.send(new DatagramPacket(frame, frame.length, to));
            return;
        }

        if (this.sensorsAnswerAfterMs < 0) return;

        int contact = ((frame[7] & 0xFF) << 8) | (frame[8] & 0xFF);
        byte[] state = TcpStation.answer(TcpStation.LINK_S88, contact, this.onUdp.occupied(contact));
        java.util.Timer late = new java.util.Timer("drop-udp-sensor", true);

        late.schedule(new java.util.TimerTask()
        {
            @Override
            public void run()
            {
                try
                {
                    wire.send(new DatagramPacket(state, state.length, to));
                }
                catch (java.io.IOException closed)
                {
                    // The wire is closed with its rig
                }

                late.cancel();
            }
        }, this.sensorsAnswerAfterMs);
    }

    /** Sends a frame to the proxy's UDP socket from the station's own address. */
    private void fromTheStation(byte[] frame) throws Exception
    {
        this.wire.send(new DatagramPacket(frame, frame.length, InetAddress.getByName("127.0.0.1"), this.udpPort));
    }

    /** Runs the railway on a model and asserts its routes start and nothing is held. */
    private void runsUnheld(MarklinControlStation model) throws Exception
    {
        Layout layout = railway(model);

        try (FastSimulation fast = FastSimulation.unpace(layout))
        {
            layout.runLocomotives();

            assertTrue(until(() -> starts(0, Long.MAX_VALUE) >= 3, 30000), "routes did not start: " + texts());
            assertFalse(said("autolayout.infoRoutesHeld"), "new routes were held with no TCP connection lost: "
                + texts());
        }
        finally
        {
            stop(layout);
        }
    }

    /** The drop, with or without the station taking a connection again. */
    private void ride(boolean reconnects) throws Exception
    {
        // The same three tries, shortened but still leaving a gap of at least 2.4 s for the claims made inside it
        NetworkProxy.setTcpTimeoutsForATest(1000, 3, 800);

        try (TcpStation station = new TcpStation().answering(true))
        {
            TcpStation.forSimulations(station.port(), () -> onRig(StandInStation.cs3("260", CS3_INFO), true, rig ->
                ride(rig.model, station, reconnects)));
        }
        finally
        {
            NetworkProxy.restoreTcpTimeoutsAfterATest();
        }
    }

    private void ride(MarklinControlStation model, TcpStation station, boolean reconnects) throws Exception
    {
        assertTrue(until(() -> station.connections() == 1, 5000), "precondition: not connected over TCP: " + texts());

        NetworkProxy proxy = proxyOf(model);

        // The station's own contacts, each shown by an event, so the model learns their device
        station.sensor(SEEN, true);
        station.sensor(UNSEEN, false);
        assertTrue(until(() -> matchesTheStation(model, station), 5000), "precondition: the station's contacts unseen");

        List<MarklinLocomotive> others = new ArrayList<>();

        for (Locomotive l : model.getLocomotives())
        {
            if (!l.getName().startsWith("Auto Test")) others.add((MarklinLocomotive) l);
        }

        MarklinLocomotive given = others.get(0);
        MarklinLocomotive driven = others.get(1);
        MarklinAccessory thrown = model.newSwitch(300, Accessory.accessoryDecoderType.MM2, false);
        Layout layout = railway(model);

        try (FastSimulation fast = FastSimulation.unpace(layout))
        {
            layout.runLocomotives();
            assertTrue(until(() -> starts(0, Long.MAX_VALUE) >= 2, 30000), "precondition: no route started: "
                + texts());

            // A speed the station answers, then one it has not answered when the connection drops
            given.setSpeed(20);
            assertTrue(until(() -> aimedAt(station.receivedOn(1), given.getIntUID()) > 0, 5000),
                "precondition: unsent");
            station.answering(false);
            int answered = aimedAt(station.receivedOn(1), given.getIntUID());
            given.setSpeed(25);
            assertTrue(until(() -> aimedAt(station.receivedOn(1), given.getIntUID()) > answered, 5000),
                "precondition: unsent");

            station.drop();
            station.refuse();

            Stamped<String> lost = awaitLine("network.tcpLostReconnecting", 5000);
            java.util.concurrent.atomic.AtomicInteger triesFailed =
                (java.util.concurrent.atomic.AtomicInteger) Reflect.get(NetworkProxy.class, proxy, "triesFailed");

            assertTrue(until(() -> said("network.framesMayNotHaveArrived"), 5000), "the loss did not count the commands that may not have"
                + " arrived: " + texts());

            // The handset's, broadcast by the station while the connection is replaced
            broadcast(proxy, Packets.speedEcho(driven, 600).getRawMessage());
            broadcast(proxy, Packets.accessoryEcho(thrown, true).getRawMessage());
            assertTrue(until(() -> driven.getSpeed() > 0 && thrown.isSwitched(), 900), "the handset's broadcasts did not"
                + " reach the model: " + texts());
            int drivenSpeed = driven.getSpeed();

            // The program's command in the gap: over UDP at once
            long givenAt = System.currentTimeMillis();
            given.setSpeed(40);
            assertTrue(until(() -> aimedAt(udpSince(givenAt), given.getIntUID()) > 0, 900), "a speed given while the"
                + " connection was replaced did not go over UDP at once: " + texts());
            int givenInTheGap = aimedAt(udpSince(givenAt), given.getIntUID());

            // Two contacts change with no event seen
            station.sensorUnseen(SEEN, false);
            station.sensorUnseen(UNSEEN, true);

            Stamped<String> back;

            if (reconnects)
            {
                assertTrue(until(() -> triesFailed.get() >= TRIES_REFUSED, 30000), "the reconnect tries never"
                    + " failed: " + texts());
                station.answering(true);
                station.reopen(STATION);
                back = awaitLine("network.tcpReconnected", 15000);
            }
            else
            {
                Stamped<String> onUdpFrom = awaitLine("network.tcpReconnectFailed", 30000);

                // Longer than the proxy waits before it asks by itself
                assertFalse(until(() -> starts(onUdpFrom.at, Long.MAX_VALUE) > 0, 8000), "a new route started over UDP"
                    + " though the station never answered there (OB-625): " + texts());
                assertFalse(said("autolayout.infoRoutesResumed"), "the connection was said to be back while the station"
                    + " was silent: " + texts());

                back = new Stamped<>(System.currentTimeMillis(), null);
                this.onUdp = station;

                assertTrue(until(() -> lineAfter("network.sensorsResynced", back.at) != null, 15000), "the sensors were"
                    + " not read again once the station answered: " + texts());
                assertTrue(until(() -> lineAfter("autolayout.infoRoutesResumed", back.at) != null, 5000), "routes did not"
                    + " resume once the station answered: " + texts());
                assertEquals(starts(back.at, lineAfter("network.sensorsResynced", back.at).at), 0, "a new route started"
                    + " before the sensors were read again: " + texts());
            }

            assertEquals(starts(lost.at + LOCK_GRACE_MS, back.at), 0, "a new route started while the connection was"
                + " being replaced (FR-186): " + texts());
            assertTrue(lineAfter("autolayout.infoRoutesHeld", lost.at) != null, "new routes were not said to be held: "
                + texts());
            assertTrue(until(() -> starts(back.at, Long.MAX_VALUE) >= 2, 30000), "routes did not resume once a transport"
                + " was live: " + texts());
            assertTrue(lineAfter("autolayout.infoRoutesResumed", back.at) != null, "the resumption was not said: "
                + texts());

            assertTrue(until(() -> matchesTheStation(model, station), 10000), "the sensors changed in the gap do not"
                + " match the station once it is back: " + texts());

            if (reconnects)
            {
                assertEquals(aimedAt(station.receivedOn(2), given.getIntUID()), 0, "a command given before or during the"
                    + " gap was sent again on the new connection");
            }
            else
            {
                assertEquals(station.connections(), 1, "precondition: the station took a connection");
                assertTrue(until(() -> aimedAtTheRailway(model, udpSince(back.at)) > 0, 5000), "the resumed routes'"
                    + " commands did not go over UDP: " + texts());
            }

            assertEquals(aimedAt(udpSince(givenAt), given.getIntUID()), givenInTheGap, "a command given before or"
                + " during the gap was sent again over UDP");

            for (TcpStation.Frame f : station.received())
            {
                assertFalse(aims(f.bytes, driven.getIntUID()) || aims(f.bytes, thrown.getUID()), "the program commanded"
                    + " the handset's train or switch over TCP");
            }

            assertEquals(aimedAt(udpSince(0), driven.getIntUID()) + aimedAt(udpSince(0), thrown.getUID()), 0, "the"
                + " program commanded the handset's train or switch over UDP");
            assertTrue(driven.getSpeed() == drivenSpeed && thrown.isSwitched(), "the handset's train or switch is not as"
                + " the handset left it");
        }
        finally
        {
            stop(layout);
        }
    }

    /** The sanity railway on a model, its sensors clear and simulated, ready to run. */
    private static Layout railway(MarklinControlStation model) throws Exception
    {
        for (int i = 1; i <= 3; i++)
        {
            if (model.getLocByName("Auto Test Loc " + i) == null) model.newMM2Locomotive("Auto Test Loc " + i, 60 + i);
        }

        for (int a = 1; a <= 7; a++)
        {
            if (a <= 4) model.newSwitch(a, Accessory.accessoryDecoderType.MM2, false);
            else model.newSignal(a, Accessory.accessoryDecoderType.MM2, false);
        }

        model.parseAuto(new String(Files.readAllBytes(Paths.get("test/autonomy_sanity.json")), StandardCharsets.UTF_8));

        Layout layout = model.getAutoLayout();

        assertTrue(layout != null && layout.isValid(), "the railway did not parse: " + Layout.getLastError());
        assertEquals(layout.getLocomotivesToRun().size(), 3, "the railway's trains were not placed");

        // A connected station refuses Simulate; here the station is a stand-in, and the railway's sensors are simulated
        Reflect.set(Layout.class, layout, "simulate", true);

        for (Point p : layout.getPoints()) if (p.getS88() != null) model.setFeedbackState(p.getS88(), false);

        return layout;
    }

    private static void stop(Layout layout)
    {
        layout.stopLocomotives();
        until(() -> !layout.isRunning(), 20000);
    }

    /** Sends a datagram to the proxy's UDP socket, as the station's broadcast arrives. */
    private static void broadcast(NetworkProxy proxy, byte[] frame) throws Exception
    {
        int port = udpPort(proxy);

        try (DatagramSocket out = new DatagramSocket())
        {
            out.send(new DatagramPacket(frame, frame.length, InetAddress.getByName("127.0.0.1"), port));
        }
    }

    private static int udpPort(NetworkProxy proxy) throws Exception
    {
        return ((DatagramSocket) Reflect.get(NetworkProxy.class, proxy, "socket")).getLocalPort();
    }

    private static boolean matchesTheStation(MarklinControlStation model, TcpStation station)
    {
        for (int contact : new int[] {SEEN, UNSEEN})
        {
            String name = Integer.toString(contact);

            if (!model.isFeedbackSet(name) || model.getFeedbackState(name) != station.occupied(contact)) return false;
        }

        return true;
    }

    private static int command(byte[] frame)
    {
        return ((frame[0] & 0x01) << 7) | ((frame[1] & 0xFF) >> 1);
    }

    /** Whether a frame is a locomotive or accessory command for `uid`. */
    private static boolean aims(byte[] frame, int uid)
    {
        int command = command(frame);
        int to = ((frame[5] & 0xFF) << 24) | ((frame[6] & 0xFF) << 16) | ((frame[7] & 0xFF) << 8) | (frame[8] & 0xFF);

        return to == uid && frame[4] >= 5 && (command == CS2Message.CMD_LOCO_VELOCITY
            || command == CS2Message.CMD_LOCO_DIRECTION || command == CS2Message.CMD_LOCO_FUNCTION
            || command == CS2Message.CMD_ACC_SWITCH);
    }

    private static int aimedAt(List<byte[]> frames, int uid)
    {
        int n = 0;

        for (byte[] f : frames) if (aims(f, uid)) n++;

        return n;
    }

    /** How many frames command the railway's trains. */
    private static int aimedAtTheRailway(MarklinControlStation model, List<byte[]> frames)
    {
        int n = 0;

        for (int i = 1; i <= 3; i++)
        {
            n += aimedAt(frames, ((MarklinLocomotive) model.getLocByName("Auto Test Loc " + i)).getIntUID());
        }

        return n;
    }

    private List<byte[]> udpSince(long at)
    {
        List<byte[]> out = new ArrayList<>();

        synchronized (this.udp)
        {
            for (Stamped<byte[]> s : this.udp) if (s.at >= at) out.add(s.what);
        }

        return out;
    }

    /** How many routes logged their start in [from, to). */
    private int starts(long from, long to)
    {
        int n = 0;

        synchronized (this.log)
        {
            for (Stamped<String> line : this.log)
            {
                boolean starting = says(line.what, "autolayout.infoExecutingPathForLocomotive");

                if (starting && line.at >= from && line.at < to) n++;
            }
        }

        return n;
    }

    private boolean said(String key)
    {
        return lineAfter(key, 0) != null;
    }

    private Stamped<String> lineAfter(String key, long at)
    {
        synchronized (this.log)
        {
            for (Stamped<String> line : this.log) if (line.at >= at && says(line.what, key)) return line;
        }

        return null;
    }

    private Stamped<String> awaitLine(String key, long ms)
    {
        assertTrue(until(() -> said(key), ms), "never logged: " + I18n.t(key) + ": " + texts());

        return lineAfter(key, 0);
    }

    /** Whether a line is the message of `key`, whatever its arguments. */
    private static boolean says(String text, String key)
    {
        String[] parts = I18n.f(key, "\u0001", "\u0001", "\u0001").split("\u0001", -1);
        StringBuilder regex = new StringBuilder("(?s)");

        for (int i = 0; i < parts.length; i++) regex.append(i > 0 ? ".*" : "").append(Pattern.quote(parts[i]));

        return text.matches(regex.toString());
    }

    private String texts()
    {
        List<String> out = new ArrayList<>();

        synchronized (this.log)
        {
            for (Stamped<String> line : this.log) out.add(line.what);
        }

        return out.toString();
    }
}
