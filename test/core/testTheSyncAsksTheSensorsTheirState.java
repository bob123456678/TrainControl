package core;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.marklin.MarklinFeedback;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinSimpleComponent;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.marklin.udp.NetworkProxy;
import org.traincontrol.util.I18n;
import support.Components;
import support.Reflect;
import support.RouteMonitor;
import support.StandInStation;
import support.StationRig;
import support.TcpStation;

/**
 * Sync with Central Station asks a CS3 for its sensors' true states and puts TrainControl's right (OB-418).  Read-only
 * on the station: the only frame it adds is the s88 query (0x11, device and contact), sent only for a contact whose
 * device is known, at that device: the one a real event showed, else the one the station's device list gives, else the
 * one saved before a restart.  The sync after start-up asks too.  An answer older
 * than an event since its query never wins, and a station that does not answer holds the sync up by the resync's bound
 * only.  A CS2's sync asks nothing: its goldens hold.
 *
 * Each claim starts a model whose start-up sync finds a CS3 at a `support.StandInStation` and connects over TCP to a
 * `support.TcpStation`, the Link S88 (device 2), which answers queries for its own device only.
 *
 * @author Adam
 */
public class testTheSyncAsksTheSensorsTheirState
{
    private static final long WAIT_MS = 5000;

    private interface Claim
    {
        void run(StationRig rig, TcpStation station) throws Exception;
    }

    private static final BiFunction<String, Integer, byte[]> CS3 =
        StandInStation.cs3("260", "{\"softwareVersion\":\"2.6.1 (Build 3)\"}");

    /** The same CS3, serving Adam's station's device list (`test/cs3_v261/app/api/devs.json`) at /app/api/devs. */
    private static final BiFunction<String, Integer, byte[]> CS3_LISTING = (path, n) -> "/app/api/devs".equals(path)
        ? StandInStation.file("test/cs3_v261/app/api/devs.json") : CS3.apply(path, n);

    /** Runs a claim against a model connected over TCP to a CS3. */
    private static void connected(Claim claim) throws Exception
    {
        connected(Files.createTempDirectory("tc-sync-s88").toFile(), CS3, claim);
    }

    /** The same, the model's data in `root`, the station's web server answering as `answer` does. */
    private static void connected(File root, BiFunction<String, Integer, byte[]> answer, Claim claim) throws Exception
    {
        try (TcpStation station = new TcpStation())
        {
            TcpStation.forSimulations(station.port(), () ->
            {
                try (StationRig rig = new StationRig(root, answer, false, true))
                {
                    assertTrue(rig.model.isCS3(), "precondition: the stand-in was not taken for a CS3");
                    assertTrue(Components.waitFor(() -> station.connections() == 1, WAIT_MS),
                        "precondition: the model is not connected over TCP");
                    claim.run(rig, station);
                }

                return null;
            });
        }
    }

    /** Waits until the model shows the contact in the state. */
    private static boolean shows(StationRig rig, int contact, boolean occupied)
    {
        String name = Integer.toString(contact);

        return Components.waitFor(() -> rig.model.isFeedbackSet(name) && rig.model.getFeedbackState(name) == occupied,
            WAIT_MS);
    }

    /** Syncs, and returns the frames the station received meanwhile. */
    private static List<byte[]> synced(StationRig rig, TcpStation station)
    {
        int before = station.received().size();
        assertTrue(rig.model.syncWithCS2() >= 0, "the sync failed: " + rig.model.getLastSyncError());

        List<byte[]> during = new ArrayList<>();
        List<TcpStation.Frame> all = station.received();

        for (TcpStation.Frame f : all.subList(before, all.size())) during.add(f.bytes);

        return during;
    }

    /** The queries among frames, as device/contact, sorted. */
    private static TreeSet<String> queries(List<byte[]> frames)
    {
        TreeSet<String> out = new TreeSet<>();

        for (byte[] f : frames)
        {
            if ((f[1] & 0xff) == CS2Message.CMD_ACC_SENSOR << 1 && f[4] == 4)
            {
                out.add(((f[5] & 0xff) << 8 | (f[6] & 0xff)) + "/" + ((f[7] & 0xff) << 8 | (f[8] & 0xff)));
            }
        }

        return out;
    }

    /** Every query the station received, as device/contact, sorted. */
    private static TreeSet<String> asked(TcpStation station)
    {
        List<byte[]> all = new ArrayList<>();

        for (TcpStation.Frame f : station.received()) all.add(f.bytes);

        return queries(all);
    }

    private static boolean logged(StationRig rig, int asked, int answered, int skipped)
    {
        return rig.takeLog().contains(I18n.f("network.sensorsSynced", asked, answered, skipped));
    }

    /**
     * The sync sends one query per sensor whose device an event showed, at that device (2 and 3 here), and no other
     * frame: not for a sensor known with no event, nor for one only a frame of no change named (the CS3's own false
     * "occupied" for device 1), so no device that never sent a change is asked.  Each query is 0x11 with four data
     * bytes and no response bit.
     *
     * MUTATION: in `MarklinControlStation.syncWithCS2`, take out `this.NetworkInterface.syncSensors();`.  And: in
     * `NetworkProxy.deviceOf`, `this.sensorDevice.get(contact)` to `this.sensorDevice.getOrDefault(contact, 2)`.
     */
    @Test(timeOut = 120000)
    public void testTheSyncAsksEachSensorAtTheDeviceItsEventsCameFrom() throws Exception
    {
        connected((rig, station) ->
        {
            station.sensor(2101, true);
            station.send(TcpStation.event(3, 2102, true));
            station.send(TcpStation.answer(1, 2103, true));
            rig.model.newFeedback(2104, null);
            assertTrue(shows(rig, 2103, true), "precondition: the station's frames did not arrive");
            int known = rig.model.knownSensors().size();
            rig.takeLog();

            List<byte[]> during = synced(rig, station);

            for (byte[] f : during)
            {
                assertEquals(f[1] & 0xff, CS2Message.CMD_ACC_SENSOR << 1, "the sync sent a frame other than a query: "
                    + Arrays.toString(f));
                assertEquals(f[4], 4, "a query without four data bytes: " + Arrays.toString(f));
            }

            assertEquals(during.size(), 2, "not one query per sensor with a known device");
            assertEquals(queries(during).toString(), "[2/2101, 3/2102]", "the queries are not each sensor at its device");
            assertTrue(logged(rig, 2, 1, known - 2), "the sync did not log 2 asked, 1 answered, " + (known - 2)
                + " not asked");
        });
    }

    /**
     * A sensor TrainControl shows wrong is right after the sync: one shown occupied that the station has clear, and
     * one the other way round, both changed while no event reached TrainControl.
     *
     * MUTATION: in `MarklinControlStation.syncWithCS2`, take out `this.NetworkInterface.syncSensors();`.
     */
    @Test(timeOut = 120000)
    public void testASensorShownWrongIsRightAfterTheSync() throws Exception
    {
        connected((rig, station) ->
        {
            station.sensor(2201, true);
            station.sensor(2202, true);
            station.sensor(2202, false);
            assertTrue(shows(rig, 2201, true) && shows(rig, 2202, false), "precondition: the events did not arrive");

            station.sensorUnseen(2201, false);
            station.sensorUnseen(2202, true);
            synced(rig, station);

            assertTrue(shows(rig, 2201, false), "a sensor shown occupied, clear on the station, was not put right");
            assertTrue(shows(rig, 2202, true), "a sensor shown clear, occupied on the station, was not put right");
        });
    }

    /**
     * A real event after the query wins over an answer that arrives after it: the station clears the contact once
     * asked, then answers "occupied", the state from before.  The contact stays clear; a later event of another
     * contact, carried after the answer, shows the answer was read.
     *
     * MUTATION: in `NetworkProxy.learn`, take out `this.overtaken.replace(contact, System.nanoTime());`.
     */
    @Test(timeOut = 120000)
    public void testAnEventAfterTheQueryBeatsTheAnswer() throws Exception
    {
        connected((rig, station) ->
        {
            station.sensor(2301, true);
            assertTrue(shows(rig, 2301, true), "precondition: the event did not arrive");

            station.changeBeforeAnswering(2301);
            synced(rig, station);

            assertEquals(station.queries().size(), 1, "the contact was not asked");
            station.sensor(2399, true);
            assertTrue(shows(rig, 2399, true), "precondition: the later event did not arrive");
            assertTrue(shows(rig, 2301, false), "the answer from before the event won over the event");
        });
    }

    /**
     * A sensor the sync puts right is no edge: an armed route watching for it to clear, then be made, does not fire on
     * the answer that says it is made, and waits from there; the next real clear, then made, fires it once.
     *
     * MUTATION: in `MarklinRoute.executeAutoRoute`, take out the `continue` after `isFeedbackCorrected`.
     */
    @Test(timeOut = 120000)
    public void testASensorTheSyncPutsRightFiresNoRoute() throws Exception
    {
        connected((rig, station) -> aCorrectionFiresNoRoute(rig, station, 2801, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            () -> synced(rig, station)));
    }

    /**
     * The same for the sensors a journey asks for as it starts and ends (FR-372).
     *
     * MUTATION: in `NetworkProxy.askSensors`, `askOnce` alone for `beginAsk` and `ask`.
     */
    @Test(timeOut = 120000)
    public void testASensorAJourneyPutsRightFiresNoRoute() throws Exception
    {
        connected((rig, station) ->
        {
            // Asked by a journey only once it has answered
            station.send(TcpStation.answer(2, 2805, false));
            aCorrectionFiresNoRoute(rig, station, 2805, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
                () -> rig.model.askSensors(java.util.Collections.singleton(2805), s88 -> null, WAIT_MS));
        });
    }

    /**
     * The same after a reconnect: a route watching for its sensor to be made, then clear, does not fire on the new
     * connection's answer that says it is clear; the next real made, then clear, fires it once.
     *
     * MUTATION: as testASensorTheSyncPutsRightFiresNoRoute.
     */
    @Test(timeOut = 120000)
    public void testASensorAReconnectPutsRightFiresNoRoute() throws Exception
    {
        connected((rig, station) -> aCorrectionFiresNoRoute(rig, station, 2802, MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR,
            station::drop));
    }

    /**
     * A late answer is still the sync's own (OB-490): the station answers the route's sensor about 300 ms, then about
     * 600 ms, after its query, the last answer of the pass and well inside its 1 s wait, and the sensor's parse waits
     * until the pass is over.  The route fires on neither, as on time, and fires on the next real edges.
     *
     * MUTATION: in `NetworkProxy.learn`, take out the `heardDuring` call.
     */
    @Test(timeOut = 120000)
    public void testALateAnswerToTheSyncFiresNoRoute() throws Exception
    {
        connected((rig, station) ->
        {
            for (long late : new long[] {300, 600})
            {
                int contact = 2810 + (int) (late / 100);
                MarklinFeedback feedback = rig.model.newFeedback(contact, null);

                aCorrectionFiresNoRoute(rig, station, contact, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, () ->
                    parsedAfter(feedback, () ->
                    {
                        station.answerLate(contact, late);
                        synced(rig, station);
                    }));
            }
        });
    }

    /**
     * The same for a reconnect's confirmation (D133): its last answer, about 300 ms late and parsed once the pass is
     * over, fires no route.
     *
     * MUTATION: as testALateAnswerToTheSyncFiresNoRoute.
     */
    @Test(timeOut = 120000)
    public void testALateAnswerToAReconnectFiresNoRoute() throws Exception
    {
        connected((rig, station) ->
        {
            int contact = 2820;
            MarklinFeedback feedback = rig.model.newFeedback(contact, null);

            aCorrectionFiresNoRoute(rig, station, contact, MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR, () ->
                parsedAfter(feedback, () ->
                {
                    long asked = station.queries().stream().filter(q -> q[1] == contact).count();
                    station.answerLate(contact, 300);
                    station.drop();

                    // Over once the new connection's query has come and the confirmation has ended
                    assertTrue(Components.waitFor(() -> station.queries().stream().filter(q -> q[1] == contact)
                        .count() > asked && !rig.model.isConfirming(), WAIT_MS), "precondition: no reconnect pass");
                }));
        });
    }

    /**
     * A real event heard during a reconnect's confirmation fires no route even when it is parsed after the confirmation
     * has ended (D133, OB-490): the station occupies the contact when the new connection's query for it arrives, and
     * the parse waits until the pass is over.  The route armed clear then occupied does not fire.
     *
     * MUTATION: in `MarklinFeedback.parseMessage`, `m.heardConfirming() || this.network.isConfirming()` to
     * `this.network.isConfirming()`.
     */
    @Test(timeOut = 120000)
    public void testARealEventHeardDuringAReconnectFiresNoRouteWhenParsedLate() throws Exception
    {
        connected((rig, station) ->
        {
            int contact = 2950;
            String name = "Sync claim " + contact;
            List<String> log = new ArrayList<>();
            MarklinFeedback feedback = rig.model.newFeedback(contact, null);
            MarklinRoute route = armedRoute(rig, station, contact, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED);

            assertTrue(Components.waitFor(() -> !rig.model.isConfirming(), WAIT_MS),
                "precondition: the connect's confirmation did not end");
            station.onQuery(contact, () -> station.sensor(contact, true));

            parsedAfter(feedback, () ->
            {
                long asked = station.queries().stream().filter(q -> q[1] == contact).count();
                station.drop();
                assertTrue(Components.waitFor(() -> station.queries().stream().filter(q -> q[1] == contact)
                    .count() > asked && !rig.model.isConfirming(), WAIT_MS), "precondition: no reconnect pass");
            });

            assertTrue(shows(rig, contact, true), "precondition: the event did not arrive");
            assertTrue(Components.waitFor(() -> RouteMonitor.waitingFor(route, false), WAIT_MS),
                "the route's monitor did not go back to waiting");
            assertEquals(fired(rig, log, name), 0, "a real event heard during the confirmation fired the route: " + log);
        });
    }

    /**
     * Runs `pass` while another thread holds the sensor's monitor, so the feedback thread parses the pass's answer
     * only once `pass` returns, as a busy feedback thread may.
     */
    private static void parsedAfter(MarklinFeedback feedback, Correction pass) throws Exception
    {
        Components.withTheMonitorHeld(feedback, () ->
        {
            pass.run();

            return null;
        });
    }

    /**
     * A frame whose old state equals its new, from a sensor that has not changed since TrainControl started, is a real event
     * once the confirmation is in, as a station's own s88 bus may report one (D133): a route armed clear then occupied fires
     * on it.
     *
     * MUTATION: in `NetworkProxy.learn`, take out `sensorDevice.containsKey(contact)`.
     */
    @Test(timeOut = 120000)
    public void testAnEventOfNoChangeFiresARouteWhenNoQueryIsUnderWay() throws Exception
    {
        connected((rig, station) ->
        {
            int contact = 2901;
            List<String> log = new ArrayList<>();
            station.send(TcpStation.answer(2, contact, false));
            assertTrue(shows(rig, contact, false), "precondition: the frame did not arrive");
            armedOn(rig, contact, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED);

            station.send(TcpStation.answer(2, contact, true));

            assertTrue(Components.waitFor(() -> fired(rig, log, "Sync claim " + contact) == 1, WAIT_MS),
                "a real event of old state = new state fired no route: " + log);
        });
    }

    /**
     * The same frame from a sensor that has changed before is an answer, a late one or to another computer: its presses are
     * changes.  It puts the state right and fires no route, which stays armed and fires once on the next press (FR-372).
     *
     * MUTATION: in `NetworkProxy.learn`, take `state` out of the `heardDuring` call.
     */
    @Test(timeOut = 120000)
    public void testAStateOfASensorThatHasChangedFiresNoRoute() throws Exception
    {
        connected((rig, station) -> aCorrectionFiresNoRoute(rig, station, 2902, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            () -> station.send(TcpStation.answer(2, 2902, true))));
    }

    /**
     * Until a reconnect's confirmation is in, a real event fires no route either (D133): the station changes the
     * contact when the new connection's query for it arrives, while the pass waits; the route armed clear then occupied
     * does not fire.  After the pass, a real clear then occupied fires it once.
     *
     * MUTATION: in `MarklinFeedback.parseMessage`, `m.heardConfirming() || this.network.isConfirming()` to `false`.
     */
    @Test(timeOut = 120000)
    public void testARealEventDuringTheConfirmationFiresNoRoute() throws Exception
    {
        connected((rig, station) ->
        {
            int contact = 2903;
            String name = "Sync claim " + contact;
            List<String> log = new ArrayList<>();
            MarklinRoute route = occupiedWhenAsked(rig, station, contact, station::drop);

            assertTrue(Components.waitFor(() -> RouteMonitor.waitingFor(route, false), WAIT_MS),
                "the route's monitor did not go back to waiting");
            assertEquals(fired(rig, log, name), 0, "a real event during the confirmation fired the route: " + log);

            station.sensor(contact, false);
            assertTrue(Components.waitFor(() -> RouteMonitor.waitingFor(route, true), WAIT_MS),
                "the route does not wait for the occupied state after a real clear: " + log);
            station.sensor(contact, true);
            assertTrue(Components.waitFor(() -> fired(rig, log, name) == 1, WAIT_MS),
                "real events after the confirmation did not fire the route: " + log);
        });
    }

    /**
     * A later sync's pass holds no route (D139): a real occupied frame that arrives while the sync waits for its
     * answers fires the route armed clear then occupied, as it would outside the pass.
     *
     * MUTATION: in `NetworkProxy.syncSensors`, `holding = !this.connectAsked;` to `holding = true;`.
     */
    @Test(timeOut = 120000)
    public void testARealEventDuringALaterSyncFiresTheRoute() throws Exception
    {
        connected((rig, station) ->
        {
            List<String> log = new ArrayList<>();

            occupiedWhenAsked(rig, station, 2904, () -> synced(rig, station));

            assertTrue(Components.waitFor(() -> fired(rig, log, "Sync claim 2904") == 1, WAIT_MS), "a real event during"
                + " a later sync's pass did not fire the route: " + log);
        });
    }

    /**
     * A route armed clear then occupied on the contact, once the connect's confirmation is over; `pass` then runs a
     * pass of queries, and the station occupies the contact when the pass's query for it arrives, while it waits.
     */
    private static MarklinRoute occupiedWhenAsked(StationRig rig, TcpStation station, int contact, Correction pass)
        throws Exception
    {
        MarklinRoute route = armedRoute(rig, station, contact, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED);

        assertTrue(Components.waitFor(() -> !rig.model.isConfirming(), WAIT_MS),
            "precondition: the connect's confirmation did not end");

        station.onQuery(contact, () -> station.sensor(contact, true));
        pass.run();
        assertTrue(shows(rig, contact, true), "precondition: the event did not arrive");

        return route;
    }

    private interface Correction
    {
        void run() throws Exception;
    }

    /** A route of one turnout command armed on the contact, which the station set to the state the route starts from. */
    private static MarklinRoute armedRoute(StationRig rig, TcpStation station, int contact,
        MarklinRoute.s88Triggers trigger) throws Exception
    {
        boolean first = trigger == MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR;
        station.sensor(contact, first);
        assertTrue(shows(rig, contact, first), "precondition: the event did not arrive");
        return armedOn(rig, contact, trigger);
    }

    /** The same on a contact that already shows the state before the trigger. */
    private static MarklinRoute armedOn(StationRig rig, int contact, MarklinRoute.s88Triggers trigger) throws Exception
    {
        boolean first = trigger == MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR;
        String name = "Sync claim " + contact;
        int turnout = 10 + contact % 100;
        rig.model.newSwitch(turnout, Accessory.accessoryDecoderType.MM2, false);
        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandAccessory(turnout, Accessory.accessoryDecoderType.MM2, true));
        assertTrue(rig.model.newRoute(name, commands, contact, trigger, true, null), "precondition: no route");
        MarklinRoute route = rig.model.getRoute(name);
        assertTrue(Components.waitFor(() -> RouteMonitor.waitingFor(route, !first), WAIT_MS),
            "precondition: the route is not waiting for its trigger");

        return route;
    }

    /**
     * A route of one turnout command armed on the contact; the station then changes the contact unseen to the state the
     * route waits for, and `correct` puts TrainControl right.  The route must not fire, then must fire on real events.
     */
    private static void aCorrectionFiresNoRoute(StationRig rig, TcpStation station, int contact,
        MarklinRoute.s88Triggers trigger, Correction correct) throws Exception
    {
        boolean first = trigger == MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR;
        String name = "Sync claim " + contact;
        List<String> log = new ArrayList<>();
        MarklinRoute route = armedRoute(rig, station, contact, trigger);

        station.sensorUnseen(contact, !first);
        correct.run();
        assertTrue(shows(rig, contact, !first), "precondition: the sensor was not put right");

        // Settled: the monitor waits again for the state it began from, whether or not it fired
        boolean settled = Components.waitFor(() -> RouteMonitor.waitingFor(route, first), WAIT_MS);
        assertEquals(fired(rig, log, name), 0, "the route fired on a state the station was asked for: " + log);
        assertTrue(settled, "the route's monitor did not go back to waiting: " + log);

        station.sensor(contact, first);
        assertTrue(Components.waitFor(() -> RouteMonitor.waitingFor(route, !first), WAIT_MS),
            "the route does not wait from the state the sync set: " + log);
        station.sensor(contact, !first);
        assertTrue(Components.waitFor(() -> fired(rig, log, name) == 1, WAIT_MS), "real events did not fire the route: "
            + log);

        // The log tap is global: a route still running past the claim would log into the next claim's rig
        assertTrue(Components.waitFor(() -> fired(rig, log, name) == 1 && log.contains(I18n.f("route.executed", name)),
            WAIT_MS), "the route did not finish: " + log);
    }

    /** How many times the route has fired by the log, `log` keeping what was taken before. */
    private static int fired(StationRig rig, List<String> log, String route)
    {
        log.addAll(rig.takeLog());

        return java.util.Collections.frequency(log, I18n.f("route.s88Triggered", route));
    }

    /**
     * A sync while transmission is off sends no query, as `exec` sends nothing then; once on, the next sync asks.
     *
     * MUTATION: in `MarklinControlStation.syncWithCS2`, take out `if (this.on)` before `syncSensors()`.
     */
    @Test(timeOut = 120000)
    public void testASyncWhileTransmissionIsOffAsksNothing() throws Exception
    {
        connected((rig, station) ->
        {
            station.sensor(2701, true);
            assertTrue(shows(rig, 2701, true), "precondition: the event did not arrive");
            rig.model.setNetworkCommState(false);

            try
            {
                synced(rig, station);
            }
            finally
            {
                rig.model.setNetworkCommState(true);
            }

            // Answered, so in order over TCP every earlier query has arrived too
            synced(rig, station);
            long asked = station.queries().stream().filter(q -> q[1] == 2701).count();
            assertEquals(asked, 1L, "a sync asked the sensor while transmission was off");
        });
    }

    /**
     * A station that never answers holds the sync up by the resync's bound (1 s after the last query), not for ever,
     * and the log says how many were asked and that none answered.  The Link S88 here has no device 3.
     *
     * MUTATION: in `NetworkProxy.askOnce`, `System.nanoTime() + RESYNC_WAIT_NS` to `System.nanoTime() + 60 *
     * RESYNC_WAIT_NS`.
     */
    @Test(timeOut = 120000)
    public void testAStationThatNeverAnswersDoesNotHoldTheSyncUp() throws Exception
    {
        connected((rig, station) ->
        {
            station.send(TcpStation.event(3, 2401, true));
            assertTrue(shows(rig, 2401, true), "precondition: the event did not arrive");
            int known = rig.model.knownSensors().size();
            rig.takeLog();

            long began = System.nanoTime();
            synced(rig, station);
            long tookMs = (System.nanoTime() - began) / 1000000L;

            assertTrue(logged(rig, 1, 0, known - 1), "the sync did not log 1 asked, 0 answered");
            assertTrue(tookMs < 10000, "the sync took " + tookMs + " ms with a sensor unanswered");
            assertFalse(station.queries().isEmpty(), "the contact was not asked");
        });
    }

    /**
     * A device learned from an event is saved with its sensor, and after a restart the sensor is asked at it before any
     * event of its own (OB-418).  The sensor is the stand-in's diagram's, as a CS3 sync takes out sensors on no page.
     *
     * MUTATION: in `MarklinControlStation.saveState`, `s88DeviceToSave(f.getUID())` to `null`.  And: in
     * `MarklinControlStation.syncWithCS2`, pass `new java.util.HashMap<>()` for `this.savedS88Devices` to `knowDevices`.
     */
    @Test(timeOut = 180000)
    public void testADeviceLearnedBeforeARestartIsAskedAfterIt() throws Exception
    {
        File root = Files.createTempDirectory("tc-sync-s88-restart").toFile();
        int contact = savedAtDevice3(root);

        connected(root, CS3, (rig, station) ->
        {
            List<byte[]> during = synced(rig, station);
            assertTrue(queries(during).contains("3/" + contact), "the saved device was not asked: " + queries(during));
        });
    }

    /**
     * A first run in `root` that hears the diagram's one sensor (a CS3 sync takes out sensors on no page), 1002 and 50
     * from device 3 and saves; returns the diagram's sensor.
     */
    private static int savedAtDevice3(File root) throws Exception
    {
        int[] contact = new int[1];

        connected(root, CS3, (rig, station) ->
        {
            assertEquals(rig.model.knownSensors().size(), 1, "precondition: the diagram has not one sensor");
            contact[0] = rig.model.knownSensors().get(0);
            station.send(TcpStation.event(3, contact[0], true));
            station.send(TcpStation.event(3, 1002, true));
            station.send(TcpStation.event(3, 50, true));
            assertTrue(shows(rig, contact[0], true) && shows(rig, 1002, true) && shows(rig, 50, true),
                "precondition: the events did not arrive");
            rig.model.saveState(false);
        });

        return contact[0];
    }

    /**
     * The start-up sync asks the sensors once the proxy can hear the answers: a device saved before a restart is asked
     * as the model starts, before any sync of the operator's (OB-418).
     *
     * MUTATION: in `MarklinControlStation.init`, take out the `proxy.syncSensors();` after `proxy.setModel(model);`.
     */
    @Test(timeOut = 180000)
    public void testTheStartUpAsksTheSensors() throws Exception
    {
        File root = Files.createTempDirectory("tc-sync-s88-start").toFile();
        int contact = savedAtDevice3(root);

        connected(root, CS3, (rig, station) -> assertTrue(Components.waitFor(() -> asked(station).contains("3/" + contact),
            WAIT_MS), "the start-up did not ask the saved device: " + asked(station)));
    }

    /**
     * What the station sent before the start-up's listener began is delivered inside the connect's confirmation, so it
     * fires no route (D133): a saved route waiting for its sensor to be made does not fire on a backlog frame that makes
     * it.  The frame is sent to the proxy's socket while the model is being built, as the station's would queue there.
     * The start-up is held at its "connected over TCP" line until the frame is parsed, as a station across a network
     * holds it: on loopback the connect beats the feedback thread, which then parses the frame inside the later pass.
     *
     * MUTATION: in `MarklinControlStation.init`, take out `proxy.beginTheConnectPass();`.
     */
    @Test(timeOut = 180000)
    public void testTheStartUpBacklogFiresNoRoute() throws Exception
    {
        File root = Files.createTempDirectory("tc-sync-s88-backlog").toFile();
        int[] contact = new int[1];

        connected(root, CS3, (rig, station) ->
        {
            contact[0] = rig.model.knownSensors().get(0);
            armedRoute(rig, station, contact[0], MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED);
            rig.model.saveState(false);
        });

        String name = "Sync claim " + contact[0];
        AtomicReference<MarklinControlStation> built = new AtomicReference<>();
        BiFunction<String, Integer, byte[]> backlog = (path, n) ->
        {
            try (java.net.DatagramSocket out = new java.net.DatagramSocket())
            {
                MarklinControlStation model =
                    (MarklinControlStation) Reflect.get(MarklinControlStation.class, null, "reporter");
                MarklinRoute route = model == null ? null : model.getRoute(name);

                // Once the restored route waits for its sensor to be made, past its arming's debounce
                if (route != null && built.compareAndSet(null, model) && Components.waitFor(() -> waitsForTheMade(route),
                    WAIT_MS))
                {
                    Object proxy = Reflect.get(MarklinControlStation.class, model, "NetworkInterface");
                    byte[] frame = TcpStation.event(0, contact[0], true);
                    int port = ((java.net.DatagramSocket) Reflect.get(NetworkProxy.class, proxy, "socket"))
                        .getLocalPort();
                    out.send(new java.net.DatagramPacket(frame, frame.length, java.net.InetAddress.getLoopbackAddress(),
                        port));
                }
            }
            catch (java.io.IOException e)
            {
                throw new IllegalStateException(e);
            }

            return CS3.apply(path, n);
        };

        List<String> log = java.util.Collections.synchronizedList(new ArrayList<>());
        Logger logger = Logger.getLogger(MarklinControlStation.class.getName());
        Handler tap = new Handler()
        {
            @Override
            public void publish(LogRecord r)
            {
                log.add(r.getMessage());

                if (I18n.t("network.tcpConnected").equals(r.getMessage())) Components.waitFor(() ->
                    built.get() != null && built.get().getFeedbackState(Integer.toString(contact[0])), WAIT_MS);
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

        logger.addHandler(tap);

        try
        {
            connected(root, backlog, (rig, station) ->
            {
                MarklinRoute route = rig.model.getRoute(name);

                assertTrue(built.get() == rig.model && route != null, "precondition: no backlog, or no route saved");
                assertTrue(log.contains(I18n.t("network.tcpConnected")) && shows(rig, contact[0], true),
                    "precondition: no TCP connect, or the backlog did not reach the model");
                assertTrue(Components.waitFor(() -> RouteMonitor.waitingFor(route, false), WAIT_MS),
                    "the route's monitor did not go back to waiting");
                assertFalse(log.contains(I18n.f("route.s88Triggered", name)), "a frame from before the start-up's"
                    + " confirmation fired a route: " + log);
            });
        }
        finally
        {
            logger.removeHandler(tap);
        }
    }

    /** Whether this route's own monitor, not an earlier model's of the same name, waits for its sensor to be made. */
    private static boolean waitsForTheMade(MarklinRoute route)
    {
        Thread monitor = (Thread) Reflect.get(MarklinRoute.class, route, "monitorThread");

        return monitor.getState() == Thread.State.WAITING && Arrays.stream(monitor.getStackTrace())
            .anyMatch(f -> "waitForOccupiedFeedback".equals(f.getMethodName()));
    }

    /**
     * Adam's station's device list places his sensors at the Link S88 (device 2): 1-16, 1001-1032, 2001-2016 and
     * 3001-3016.  1-16 goes to the Link S88 although the station's own bus (device 1, five modules configured, nothing
     * on it) covers 1-80 too: the own bus never places a sensor, as Adam ruled ("L88 is much safer").  A sync asks a
     * sensor no event placed at the device the list gives (OB-418).
     *
     * MUTATION: in `CS2File.contactsOf`, `"64".equals(device.optString("typ"))` to `true`.  And: in
     * `MarklinControlStation.syncWithCS2`, `this.fileParser.parseS88DevicesCS3()` to `new java.util.HashMap<>()`.
     */
    @Test(timeOut = 120000)
    public void testAdamsDeviceListPlacesHisSensors() throws Exception
    {
        connected(Files.createTempDirectory("tc-sync-s88-list").toFile(), CS3_LISTING, (rig, station) ->
        {
            Map<Integer, Integer> want = new TreeMap<>();

            for (int c = 1; c <= 16; c++) want.put(c, 2);
            for (int c = 1001; c <= 1032; c++) want.put(c, 2);
            for (int c = 2001; c <= 2016; c++) want.put(c, 2);
            for (int c = 3001; c <= 3016; c++) want.put(c, 2);

            assertEquals(new TreeMap<>(new CS2File(rig.station.address(), rig.model).parseS88DevicesCS3()), want,
                "the list does not place the sensors as Adam's station has them");

            for (int c : new int[] {5, 17, 1032}) rig.model.newFeedback(c, null);

            TreeSet<String> asked = queries(synced(rig, station));
            assertTrue(asked.contains("2/1032") && asked.contains("2/5"), "the list's devices were not asked: " + asked);
            assertTrue(asked.stream().noneMatch(q -> q.endsWith("/17")), "the own bus placed a sensor: " + asked);
        });
    }

    /**
     * Only a device a real event showed is saved: a sensor the Link S88 list placed, with no event, is saved with none,
     * as the list is read again at each sync.
     *
     * MUTATION: in `MarklinControlStation.s88DeviceToSave`, `learnedDeviceOf(contact)` to `deviceOf(contact)`.
     */
    @Test(timeOut = 120000)
    public void testADeviceOnlyTheListGaveIsNotSaved() throws Exception
    {
        connected(Files.createTempDirectory("tc-sync-s88-nosave").toFile(), CS3_LISTING, (rig, station) ->
        {
            int contact = rig.model.knownSensors().get(0);
            synced(rig, station);
            assertTrue(asked(station).contains("2/" + contact), "precondition: the list did not place the sensor");
            rig.model.saveState(false);
            int found = 0;

            for (MarklinSimpleComponent c : rig.model.restoreState(
                org.traincontrol.util.Util.dataPath(org.traincontrol.marklin.MarklinControlStation.DATA_FILE_NAME)))
            {
                if (c.getType() == MarklinSimpleComponent.Type.FEEDBACK && c.getAddress() == contact)
                {
                    found++;
                    assertEquals(c.getS88Device(), null, "a device only the list gave was saved");
                }
            }

            assertEquals(found, 1, "precondition: the sensor was not saved");
        });
    }

    /**
     * A contact two Link S88s have is placed by neither, the station's own bus places nothing, and an entry with no
     * device number (0xffff) is skipped: here 1-16 is in both Link S88s, 1001-1016 only in device 3's, and 2001-2016
     * only in the 0xffff entry's.
     *
     * MUTATION: in `CS2File.parseS88DevicesCS3`, take out `owner.keySet().removeAll(shared);`.  And: there, take out
     * `|| device == 0xffff`.
     */
    @Test(timeOut = 120000)
    public void testTwoLinkS88sShareNothingAndTheOwnBusPlacesNothing() throws Exception
    {
        String list = "[{\"kennung\":\"0x2\",\"typ\":\"64\",\"kanal\":[{\"name\":\"Auswertung 1 - 16\"}]},"
            + "{\"kennung\":\"0x3\",\"typ\":\"64\",\"kanal\":[{\"name\":\"Auswertung 1 - 16\",\"wert\":\"0\"},"
            + "{\"name\":\"L\u00e4nge Bus 1 (RJ45-1)\",\"wert\":\"1\"}]},"
            + "{\"kennung\":\"0x1\",\"typ\":\"80\",\"kanal\":[{\"name\":\"L\u00e4nge S88Bus\",\"wert\":\"5\"}]},"
            + "{\"kennung\":\"0xffff\",\"typ\":\"64\","
            + "\"kanal\":[{\"name\":\"L\u00e4nge Bus 2 (RJ45-2)\",\"wert\":\"1\"}]}]";

        connected(Files.createTempDirectory("tc-sync-s88-two").toFile(), (path, n) -> "/app/api/devs".equals(path)
            ? list.getBytes(java.nio.charset.StandardCharsets.UTF_8) : CS3.apply(path, n), (rig, station) ->
        {
            Map<Integer, Integer> want = new TreeMap<>();

            for (int c = 1001; c <= 1016; c++) want.put(c, 3);

            assertEquals(new TreeMap<>(new CS2File(rig.station.address(), rig.model).parseS88DevicesCS3()), want,
                "the list placed a shared contact, the own bus's, or an entry with no device number");
        });
    }

    /**
     * Where they disagree a live event beats the station's list, and the list beats the saved device; the saved device
     * places what the list leaves out.  Saved at device 3: the diagram's sensor (in the Link S88's 1-16), 1002 and 50
     * (on no Link S88); after the restart an event for 1003 comes from device 3.
     *
     * MUTATION: in `NetworkProxy.deviceOf`, look in `savedDevice` before `listedDevice`.  And: look in `listedDevice`
     * before `sensorDevice`.
     */
    @Test(timeOut = 180000)
    public void testAnEventBeatsTheListAndTheListBeatsTheSavedDevice() throws Exception
    {
        File root = Files.createTempDirectory("tc-sync-s88-order").toFile();
        int contact = savedAtDevice3(root);
        assertTrue(contact >= 1 && contact <= 16, "precondition: the diagram's sensor is not in the Link S88's 1-16");

        connected(root, CS3_LISTING, (rig, station) ->
        {
            rig.model.newFeedback(1002, null);
            rig.model.newFeedback(50, null);
            station.send(TcpStation.event(3, 1003, true));
            assertTrue(shows(rig, 1003, true), "precondition: the event did not arrive");

            TreeSet<String> asked = queries(synced(rig, station));
            assertTrue(asked.contains("3/50"), "the saved device did not place what the list leaves: " + asked);
            assertTrue(asked.contains("2/" + contact) && !asked.contains("3/" + contact)
                && asked.contains("2/1002") && !asked.contains("3/1002"), "the saved device beat the list: " + asked);
            assertTrue(asked.contains("3/1003") && !asked.contains("2/1003"), "the list beat a live event: " + asked);
        });
    }

    /**
     * A station whose device list is missing (not found) or will not read is synced as before, and nothing is said of
     * it: devices come from events and the saved file, and the sync logs what the same sync logs on a station whose
     * list reads and has no Link S88.
     *
     * MUTATION: in `CS2File.parseS88DevicesCS3`, `return new HashMap<>();` to
     * `throw new IllegalStateException(unreadable);`; or log a line in its catch, and this fails.
     */
    @Test(timeOut = 240000)
    public void testAMissingOrUnreadableListIsQuiet() throws Exception
    {
        // The first station's list reads and places nothing, so its sync says what a sync with no list should
        List<BiFunction<String, Integer, byte[]>> stations = Arrays.asList(
            (path, n) -> "/app/api/devs".equals(path) ? "[]".getBytes(java.nio.charset.StandardCharsets.UTF_8)
                : CS3.apply(path, n),
            CS3,
            (path, n) -> "/app/api/devs".equals(path) ? "<html>busy</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8)
                : CS3.apply(path, n));

        List<List<String>> said = new ArrayList<>();

        for (BiFunction<String, Integer, byte[]> answer : stations)
        {
            connected(Files.createTempDirectory("tc-sync-s88-nolist").toFile(), answer, (rig, station) ->
            {
                assertTrue(new CS2File(rig.station.address(), rig.model).parseS88DevicesCS3().isEmpty(),
                    "an empty, missing or unreadable list placed sensors");

                station.sensor(2601, true);
                assertTrue(shows(rig, 2601, true), "precondition: the event did not arrive");
                rig.takeLog();

                List<byte[]> during = synced(rig, station);
                assertTrue(queries(during).contains("2/2601"), "the sensor was not asked: " + queries(during));

                said.add(rig.takeLog());
            });
        }

        assertFalse(said.get(0).isEmpty(), "precondition: the sync with an empty list logged nothing");
        assertEquals(said.get(1), said.get(0), "a missing list changed what the sync logs");
        assertEquals(said.get(2), said.get(0), "an unreadable list changed what the sync logs");
    }

    /**
     * A file an older build saved, its sensors with no device, opens: its 58 sensors read back with none.
     * And a 3.0.8 build still reads a file this one saved: the serialVersionUID and every 3.0.8 field are unchanged
     * (the sensor's device rides in a route's trigger, a field 3.0.8 had), and the only fields added are object fields
     * listed in ADDED_SINCE_308, which an older build skips (Java serialization, section 5.6.2).
     *
     * MUTATION: in `MarklinSimpleComponent.getS88Device`, take out `&& this.s88 > 0`.  And: add a field to
     * `MarklinSimpleComponent`, or change one 3.0.8 had.
     */
    @Test(timeOut = 120000)
    public void testAnOlderFileOpensAndTheFileKeeps308sShape() throws Exception
    {
        connected((rig, station) ->
        {
            int sensors = 0;

            for (MarklinSimpleComponent c : rig.model.restoreState("test/LocDB3_0_0.data"))
            {
                if (c.getType() != MarklinSimpleComponent.Type.FEEDBACK) continue;

                sensors++;
                assertEquals(c.getS88Device(), null, "an older file's sensor " + c.getAddress() + " read with a device");
            }

            assertEquals(sensors, 58, "the older file's sensors did not read back");
        });

        java.io.ObjectStreamClass shape = java.io.ObjectStreamClass.lookup(MarklinSimpleComponent.class);
        StringBuilder fields = new StringBuilder(String.valueOf(shape.getSerialVersionUID()));

        for (java.io.ObjectStreamField f : shape.getFields()) fields.append(' ').append(f.getName()).append(f.getTypeCode());

        String now = fields.toString() + ' ';

        for (String was : SHAPE_308.split(" ")) assertTrue(now.contains(' ' + was + ' ') || now.startsWith(was + ' '),
            "3.0.8 can no longer read the saved file: its field " + was + " changed or went: " + now);

        assertEquals(now.split(" ").length, SHAPE_308.split(" ").length + ADDED_SINCE_308.length,
            "a field was added to the saved file: list it in ADDED_SINCE_308 only if it is an object field: " + now);

        for (String added : ADDED_SINCE_308) assertTrue(now.contains(' ' + added + ' '), "not in the file: " + added);
    }

    /** Object fields the saved file gained after 3.0.8; 3.0.8 skips them: a declined station name and address, and Ignore. */
    private static final String[] ADDED_SINCE_308 = {"declinedStationNameL", "declinedStationAddressL", "syncIgnoredL"};

    /** MarklinSimpleComponent's serialized shape in 3.0.8: its serialVersionUID, then each field's name and type code. */
    private static final String SHAPE_308 =
        "-9111893030704758839 addressI customFunctionsZ numActuationsI preferredSpeedI reversibleZ "
        + "routeEnabledZ s88I stateZ accessoryDecoderTypeL arrivalFunctionL centralStationLinkedLocomotivesL "
        + "conditionsL departureFunctionL functionTriggerTypes[ functionTypes[ functions[ "
        + "historicalOperatingTimeNewL linkedLocomotivesL localFunctionImageURLsL localImageURLL nameL notesL "
        + "preferredFunctions[ routeL s88TriggerTypeL trainLengthL typeL";
}
