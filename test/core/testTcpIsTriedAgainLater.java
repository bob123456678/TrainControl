package core;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.marklin.udp.NetworkProxy;
import org.traincontrol.model.ModelListener;
import support.Components;
import support.FastSimulation;
import support.LogTap;
import support.Reflect;
import support.StandInStation;
import support.StationRig;
import support.TcpStation;

/**
 * A CS3 whose TCP connection fails at the start, or is lost for good, is tried again in the background, and takes over
 * from UDP between trips, routes and commands (FR-370).  Each claim runs a model that synced with a stand-in CS3; its
 * TCP port lies on a loopback address of this class's own, which the start does not find, and UDP 15731 there is read
 * as the station would, answering once `onUdp` is set.
 *
 * @author Adam
 */
public class testTcpIsTriedAgainLater
{
    private static final String STATION = "127." + (16 + ThreadLocalRandom.current().nextInt(239)) + "."
        + ThreadLocalRandom.current().nextInt(256) + "." + (1 + ThreadLocalRandom.current().nextInt(254));

    /** Contacts of the station's Link S88: where the train stands, and where it goes. */
    private static final int HERE = 901;
    private static final int THERE = 902;

    private static final String LISTENER = "cs2-can-listener-tcp";

    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final List<byte[]> overUdp = Collections.synchronizedList(new ArrayList<>());

    private volatile boolean onUdp;
    private boolean divided;
    private DatagramSocket wire;
    private TcpStation station;
    private MarklinControlStation model;
    private NetworkProxy proxy;

    private interface Check
    {
        void run() throws Exception;
    }

    @AfterMethod(alwaysRun = true)
    public void realPauses() throws Exception
    {
        if (this.divided) pausesDividedBy(1);
        NetworkProxy.restoreTcpTimeoutsAfterATest();
    }

    private void pausesDividedBy(int divisor) throws Exception
    {
        this.divided = divisor > 1;
        Reflect.field(NetworkProxy.class, "laterDivisor").setInt(null, divisor);
    }

    /** Runs a claim with the model on UDP, its first connection failed, and the contacts' device known. */
    private void onUdpFromTheStart(Check check) throws Exception
    {
        this.log.clear();
        this.overUdp.clear();
        this.onUdp = false;

        try (TcpStation tcp = new TcpStation(STATION).answering(true); LogTap tap = LogTap.on(this.log);
            DatagramSocket udp = new DatagramSocket(new InetSocketAddress(InetAddress.getByName(STATION), NetworkProxy.TX_PORT)))
        {
            this.station = tcp;
            this.wire = udp;
            Thread reading = new Thread(this::readTheWire, "later-udp-wire");
            reading.setDaemon(true);
            reading.start();

            TcpStation.forSimulations(tcp.port(), () ->
            {
                try (StationRig rig = new StationRig(Files.createTempDirectory("tc-later").toFile(),
                    StandInStation.cs3("260", "{\"softwareVersion\":\"2.6.1 (Build 3)\"}"), false, true))
                {
                    this.model = rig.model;
                    this.proxy = (NetworkProxy) Reflect.get(MarklinControlStation.class, rig.model, "NetworkInterface");
                    assertEquals(said("network.tcpUnavailable"), 1, "precondition: the first try did not fail: " + this.log);
                    Reflect.set(NetworkProxy.class, this.proxy, "transmitIP", InetAddress.getByName(STATION));
                    broadcast(TcpStation.event(TcpStation.LINK_S88, HERE, true));
                    broadcast(TcpStation.event(TcpStation.LINK_S88, THERE, false));
                    tcp.sensorUnseen(HERE, true);
                    assertTrue(Components.waitFor(() -> this.model.getFeedbackState(Integer.toString(HERE))
                        && this.model.isFeedbackSet(Integer.toString(THERE)), 5000), "precondition: no contact was heard");
                    check.run();
                }

                return null;
            });
        }
    }

    private void readTheWire()
    {
        DatagramPacket packet = new DatagramPacket(new byte[64], 64);

        try
        {
            while (true)
            {
                this.wire.receive(packet);
                byte[] frame = Arrays.copyOf(packet.getData(), packet.getLength());
                this.overUdp.add(frame.clone());
                frame[1] |= 1;
                if (this.onUdp) this.wire.send(new DatagramPacket(frame, frame.length, packet.getSocketAddress()));
            }
        }
        catch (IOException closed)
        {
            // With its claim
        }
    }

    /** A frame from the station's own address, over UDP. */
    private void broadcast(byte[] frame) throws Exception
    {
        this.wire.send(new DatagramPacket(frame, frame.length, InetAddress.getByName("127.0.0.1"),
            ((DatagramSocket) Reflect.get(NetworkProxy.class, this.proxy, "socket")).getLocalPort()));
    }

    private int said(String key)
    {
        synchronized (this.log)
        {
            return (int) this.log.stream().filter(line -> LogTap.says(line, key)).count();
        }
    }

    /** How many frames of this command are among these, sensor queries and pings left to their own commands. */
    private static int count(List<byte[]> frames, int command)
    {
        synchronized (frames)
        {
            return (int) frames.stream().filter(f -> (((f[0] & 1) << 7) | ((f[1] & 0xFF) >> 1)) == command).count();
        }
    }

    private void assertComes(BooleanSupplier what, long ms, String failure)
    {
        assertTrue(Components.waitFor(what, ms), failure + ": " + this.log);
    }

    private void assertOnTcp(int connection)
    {
        assertComes(() -> this.proxy.isOnTcp() && this.station.connections() >= connection, 30000,
            "TCP did not take over on connection " + connection);
    }

    private void assertTheHoldEnds()
    {
        assertComes(() -> !this.model.isReplacingConnection(), 10000, "new trips stayed held");
    }

    /** A train standing on HERE, with one way to go, onto THERE, on the model's own railway. */
    private void withATrain(java.util.function.BiConsumer<Layout, MarklinLocomotive> check) throws Exception
    {
        MarklinLocomotive train = this.model.newMM2Locomotive("Later 1", 61);
        train.setPreferredSpeed(30);
        Layout layout = this.model.getAutoLayout();
        layout.createPoint("LA", true, Integer.toString(HERE)).setLocomotive(train);
        layout.createPoint("LB", true, Integer.toString(THERE));
        layout.createEdge("LA", "LB");
        layout.setSimulate(false);
        layout.runs().makeCurrent();

        try (FastSimulation fast = FastSimulation.unpace(layout))
        {
            check.accept(layout, train);
        }
        finally
        {
            layout.stopLocomotives();
        }
    }

    private static Thread sendByHand(Layout layout, Locomotive train)
    {
        Thread sending = new Thread(() -> layout.journeys().executePathByHand(Arrays.asList(layout.getEdge("LA", "LB")),
            train, 30, null, -1), "later-hand-send");
        sending.setDaemon(true);
        sending.start();
        return sending;
    }

    /** Counts the times the model is asked whether something is under way, by each try before it connects. */
    private AtomicInteger looks() throws Exception
    {
        AtomicInteger looks = new AtomicInteger();
        afterEachLook(looks::incrementAndGet);
        return looks;
    }

    /** Runs `then` once, right after the model said that nothing is under way to a connection about to take over. */
    private void afterTheLook(Check then) throws Exception
    {
        AtomicInteger runs = new AtomicInteger();

        afterEachLook(() ->
        {
            if ((Boolean) Reflect.get(NetworkProxy.class, this.proxy, "takingOver") && runs.getAndIncrement() == 0) then.run();
        });
    }

    private void afterEachLook(Check then) throws Exception
    {
        ModelListener real = this.model;

        Reflect.set(NetworkProxy.class, this.proxy, "model", Proxy.newProxyInstance(ModelListener.class.getClassLoader(),
            new Class<?>[] {ModelListener.class}, (self, called, args) ->
        {
            Object answer = called.invoke(real, args);
            if (called.getName().equals("isUnderWay")) then.run();
            return answer;
        }));
    }

    /**
     * With the real pauses, a station that takes TCP only after the first try is on TCP within seconds: said once, new
     * trips held until its sensors are read, a sensor changed unseen put right, and a command sent once, over TCP.  The
     * change counts as a replacement, which gives back a trip dispatched before it.
     *
     * MUTATION: in `NetworkProxy.readTcp`, `if (connection == null) return;`.  And: in `takesOver`, take out
     * `this.replacements.incrementAndGet()`.  And: in `nowOverTcp`, take out `this.unheard = true`, or `setUdpLive(false)`.
     */
    @Test(timeOut = 120000)
    public void testTcpTakesOverOnceTheStationTakesIt() throws Exception
    {
        onUdpFromTheStart(() ->
        {
            assertEquals(this.model.getProtocol(), "UDP", "precondition: not on UDP");
            int replacements = this.model.getReplacementEpoch();
            this.station.sensorUnseen(THERE, true);
            this.station.answerLate(THERE, 800);

            assertOnTcp(1);
            assertTrue(this.model.isReplacingConnection(), "a trip could start before the sensors were read");
            assertTheHoldEnds();
            assertTrue(this.model.getFeedbackState(Integer.toString(THERE)), "new trips were let go on a sensor's old state");
            assertEquals(this.model.getReplacementEpoch(), replacements + 1, "the change did not count as a replacement");
            assertEquals(this.model.getProtocol(), "TCP", "the window's tooltip names the wrong way");
            assertEquals(said("network.tcpConnected"), 1, "the change is not said once: " + this.log);
            assertEquals(said("network.tcpUnavailable"), 1, "the first failure is not said once: " + this.log);

            this.overUdp.clear();
            this.model.newMM2Locomotive("Later 2", 62).setSpeed(20);
            assertComes(() -> count(this.station.receivedOn(1), CS2Message.CMD_LOCO_VELOCITY) == 1, 5000, "no speed over TCP");
            assertEquals(count(this.overUdp, CS2Message.CMD_LOCO_VELOCITY), 0, "the speed went out twice");

            // A copy over UDP is set aside: one way is live
            broadcast(TcpStation.event(TcpStation.LINK_S88, THERE, false));
            this.station.sensor(HERE, false);
            assertComes(() -> !this.model.getFeedbackState(Integer.toString(HERE)), 5000, "TCP is not heard");
            assertTrue(this.model.getFeedbackState(Integer.toString(THERE)), "UDP is still heard beside TCP");
        });
    }

    /**
     * Tries that fail say nothing and leave UDP the live way: a refused one, and a connection the station takes but does
     * not answer on, which could swallow commands.  Once it answers, TCP takes over.
     *
     * MUTATION: in `NetworkProxy.connectLater`, take out `answers(fresh) && `, or log in its catch.
     */
    @Test(timeOut = 120000)
    public void testAFailedTrySaysNothingAndLeavesUdpLive() throws Exception
    {
        pausesDividedBy(50);

        onUdpFromTheStart(() ->
        {
            this.station.answering(false);
            assertComes(() -> this.station.connections() >= 2 && this.station.ended(1), 30000, "no second try");
            this.station.refuse();
            int tried = this.station.connections();
            AtomicInteger looks = looks();
            assertComes(() -> looks.get() >= 3, 60000, "no try after a refused one");
            assertEquals(this.station.connections(), tried, "precondition: a connection was taken");
            assertEquals(this.model.getProtocol(), "UDP", "a connection nobody answers on took over");
            assertEquals(said("network.tcpUnavailable") + said("network.tcpConnected") + said("network.tcpLostUsingUdp")
                + said("network.tcpReconnectFailed"), 1, "the tries are said, not only the first: " + this.log);
            assertFalse(this.model.isReplacingConnection(), "a failed try holds new trips");

            this.model.newMM2Locomotive("Later 3", 63).setSpeed(20);
            assertComes(() -> count(this.overUdp, CS2Message.CMD_LOCO_VELOCITY) == 1, 5000, "a command did not go over UDP");

            this.station.answering(true).reopen(STATION);
            assertOnTcp(tried + 1);
            assertTheHoldEnds();
        });
    }

    /**
     * No connection is made while a train sent by hand is on its way; TCP takes over once it has arrived.
     *
     * MUTATION: in `RunControl.isAnyTripOpen`, `return false;`.
     */
    @Test(timeOut = 120000)
    public void testNothingChangesWhileATrainIsOnItsWay() throws Exception
    {
        pausesDividedBy(50);

        onUdpFromTheStart(() -> withATrain((layout, train) ->
        {
            try
            {
                this.station.refuse();
                sendByHand(layout, train);
                assertComes(() -> train.getSpeed() > 0, 10000, "precondition: the train was not sent");
                int before = this.station.connections();
                AtomicInteger looks = looks();
                this.station.reopen(STATION);
                assertComes(() -> looks.get() >= 12, 20000, "precondition: nothing waited for the trip's end");
                assertFalse(this.proxy.isOnTcp(), "TCP took over with a train on its way: " + this.log);
                assertTrue(this.station.connections() <= before + 1, "connections were made for nothing");

                broadcast(TcpStation.event(TcpStation.LINK_S88, THERE, true));
                this.station.sensorUnseen(THERE, true);
                assertComes(() -> !layout.isRunning(), 20000, "precondition: the train did not arrive");
                assertComes(this.proxy::isOnTcp, 30000, "TCP did not take over after the trip");
                assertTheHoldEnds();
            }
            catch (Exception e)
            {
                throw new AssertionError(e);
            }
        }));
    }

    /**
     * No connection takes over between a route's commands, though they are further apart than the quiet asked for.
     *
     * MUTATION: in `MarklinControlStation.isUnderWay`, take out `ViewListener.aRouteIsExecuting(this) || `.
     */
    @Test(timeOut = 120000)
    public void testNothingChangesInsideARoute() throws Exception
    {
        pausesDividedBy(50);

        onUdpFromTheStart(() ->
        {
            this.station.refuse();
            this.model.newSwitch(301, Accessory.accessoryDecoderType.MM2, false);
            this.model.newSwitch(302, Accessory.accessoryDecoderType.MM2, false);
            RouteCommand first = RouteCommand.RouteCommandAccessory(301, Accessory.accessoryDecoderType.MM2, true);
            first.setDelay(6000);
            this.model.newRoute("Later", Arrays.asList(first, RouteCommand.RouteCommandAccessory(302,
                Accessory.accessoryDecoderType.MM2, true)), 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

            this.model.execRoute("Later");
            assertComes(() -> count(this.overUdp, CS2Message.CMD_ACC_SWITCH) > 0, 5000, "precondition: nothing thrown");
            this.station.reopen(STATION);
            assertComes(() -> !this.model.getRoute("Later").isExecuting(), 15000, "precondition: the route did not end");
            assertFalse(this.proxy.isOnTcp(), "TCP took over between a route's commands: " + this.log);
            assertComes(this.proxy::isOnTcp, 30000, "TCP did not take over after the route");
        });
    }

    /**
     * A Stop pressed as a connection is about to take over goes out at once, over UDP and once, and that connection is
     * closed: what came next could have overtaken it.  A later one takes over.
     *
     * MUTATION: in `NetworkProxy.takesOver`, take out ` || !isQuiet()`.
     */
    @Test(timeOut = 120000)
    public void testAStopAsTcpTakesOverGoesOutAtOnceAndOnce() throws Exception
    {
        pausesDividedBy(50);

        onUdpFromTheStart(() ->
        {
            this.station.refuse();
            int before = this.station.connections();
            this.overUdp.clear();
            afterTheLook(() ->
            {
                long at = System.nanoTime();
                this.model.stop();
                assertTrue(System.nanoTime() - at < 500000000L, "the Stop waited");
            });
            this.station.reopen(STATION);

            assertComes(() -> this.station.ended(before + 1), 30000, "the connection beside a Stop was kept");
            assertFalse(this.model.isReplacingConnection(), "a connection given up left new trips held");
            assertOnTcp(before + 2);
            assertEquals(count(this.overUdp, CS2Message.CMD_SYSTEM), 1, "the Stop did not go over UDP once");
            for (int c = 1; c <= this.station.connections(); c++)
            {
                assertEquals(count(this.station.receivedOn(c), CS2Message.CMD_SYSTEM), 0, "the Stop went over TCP as well");
            }
        });
    }

    /**
     * A train sent by hand after the look, before the connection has taken over, is not sent and the log says why; once
     * the sensors are read it can be sent.
     *
     * MUTATION: in `NetworkProxy.isAwaitingTheStation`, take out `this.takingOver || `.
     */
    @Test(timeOut = 120000)
    public void testATrainIsNotSentAsTcpTakesOver() throws Exception
    {
        pausesDividedBy(50);

        onUdpFromTheStart(() -> withATrain((layout, train) ->
        {
            try
            {
                afterTheLook(() -> sendByHand(layout, train).join(3000));
                assertComes(() -> said("network.tcpConnected") == 1, 30000, "TCP did not take over");
                assertEquals(said("autolayout.log.notSentReconnecting"), 1, "the send was not refused: " + this.log);
                assertEquals(train.getSpeed(), 0, "a train set off as TCP took over");

                assertTheHoldEnds();
                sendByHand(layout, train);
                assertComes(() -> train.getSpeed() > 0, 5000, "the train cannot be sent once on TCP");
            }
            catch (Exception e)
            {
                throw new AssertionError(e);
            }
        }));
    }

    /**
     * Lost for good and won back, twice, then kept on UDP: after each fall new trips are held until the station answers
     * over UDP again, or until TCP is back and its sensors are read, whichever is first, and then no longer.  The wait for
     * UDP ends with the change.  After the second fall the pauses are longer, and after the third there is no further
     * try, and the hold still ends.
     *
     * MUTATION: in `NetworkProxy.awaitTheStation`, take out `this.stationAnswered = answer`, or give the wait the old
     * latch.  And: in `awaitAnAnswerAndAsk`, `isLive(epoch)` to `!this.stopRequested`.  And: `LAST_FALL` to 4, or
     * `LATER_LONGER` to 1.
     */
    @Test(timeOut = 240000)
    public void testAConnectionThatComesAndGoesEndsOnUdp() throws Exception
    {
        pausesDividedBy(10);
        NetworkProxy.setTcpTimeoutsForATest(500, 1, 100);

        onUdpFromTheStart(() ->
        {
            assertComes(this.proxy::isOnTcp, 30000, "TCP did not take over");
            assertTheHoldEnds();

            // The station answers over UDP first
            int connection = fall(1);
            this.onUdp = true;
            assertTheHoldEnds();
            assertFalse(this.proxy.isOnTcp(), "precondition: TCP was back first");
            this.onUdp = false;
            this.station.reopen(STATION);
            assertOnTcp(connection + 1);
            assertTheHoldEnds();

            // TCP is back first, after 2.5 s instead of 0.5
            connection = fall(2);
            long from = System.nanoTime();
            this.station.reopen(STATION);
            assertOnTcp(connection + 1);
            assertTrue(System.nanoTime() - from > 2000000000L, "the pause after a second loss is no longer than the first");
            assertTheHoldEnds();
            assertTrue(Components.waitForThreadsNamed("cs2-udp-answer", 8000), "UDP is still waited for beside TCP");

            connection = fall(3);
            assertTrue(Components.waitForThreadsNamed(LISTENER, 5000), "TCP is tried after a third loss");
            // The wait asks by itself, 6 s on, only while it has no answer
            this.overUdp.clear();
            assertComes(() -> count(this.overUdp, CS2Message.CAN_CMD_PING) > 0, 10000, "an earlier answer ended the wait");
            assertTrue(this.model.isReplacingConnection(), "new trips were let go though the station has not answered");
            this.station.reopen(STATION);
            this.onUdp = true;
            assertTheHoldEnds();
            assertEquals(this.station.connections(), connection, "TCP was tried after a third loss");
            assertEquals(this.model.getProtocol(), "UDP", "the window names the wrong way");
        });
    }

    /** The station gone for TCP, the `nth` time, and new trips held on UDP while it is silent there; the last connection. */
    private int fall(int nth) throws Exception
    {
        this.station.sensor(HERE, true);
        assertComes(() -> (Boolean) Reflect.get(NetworkProxy.class, this.proxy, "carried"), 5000, "precondition: not carried");
        int connection = this.station.connections();
        this.station.refuse();
        this.station.drop();
        assertComes(() -> said("network.tcpReconnectFailed") == nth, 10000, "precondition: TCP was not given up");
        assertTrue(this.model.isReplacingConnection(), "new trips were let go on fall " + nth + ": " + this.log);
        return connection;
    }

    /**
     * Closing ends the tries at once in a pause, and in a try closes its connection.
     *
     * MUTATION: in `NetworkProxy.connectLater`, wait the pause out whatever comes.  And: in `answers` and `takesOver`,
     * take no notice of a stop.
     */
    @Test(timeOut = 120000)
    public void testClosingEndsTheTries() throws Exception
    {
        // The first real pause is 5 s
        onUdpFromTheStart(() -> assertClosingEndsThem(1500));

        pausesDividedBy(50);
        onUdpFromTheStart(() ->
        {
            this.station.answering(false);
            int before = this.station.connections();
            assertComes(() -> this.station.connections() > before, 30000, "precondition: no try");
            int tried = this.station.connections();
            assertClosingEndsThem(5000);
            assertComes(() -> this.station.ended(tried), 5000, "the try's connection was left open");
        });
    }

    private void assertClosingEndsThem(long ms)
    {
        assertFalse(Components.waitForThreadsNamed(LISTENER, 0), "precondition: nothing tries");
        this.proxy.stopListening();
        assertTrue(Components.waitForThreadsNamed(LISTENER, ms), "closing left the tries running");
    }
}
