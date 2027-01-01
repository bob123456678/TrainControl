package ui;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Route;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.autonomy.AutonomyRun;
import org.traincontrol.gui.app.UpdateFlow;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import org.traincontrol.util.SelfUpdate;
import support.Answering;
import support.Components;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.Keys;
import support.MainWindow;
import support.NoExit;
import support.Packets;
import support.Questions;
import support.Reflect;
import support.SavedData;
import support.Settle;
import support.StandingTrain;

/**
 * The doors that send a train, pressed with only the track power off: each asks to turn it on, and its yes starts once,
 * as a new press, when the station has confirmed.  On the frozen copy of Adam's railway, whose simulated station answers
 * where `DEBUG_SIMULATE_PACKETS` is on.
 */
public class testStartingWithThePowerOff extends FrozenWindowTest
{
    private static final long PATIENCE_MS = 15000;

    private static final String TRAIN = "75 407 DB";

    private static boolean echoWas;
    private static Locomotive train;
    private static TileKey away;

    /** Counts the power-on commands sent, and lets a claim act as one goes out, before the station has it. */
    private static final AtomicInteger powerOns = new AtomicInteger();
    private static volatile Runnable asThePowerIsSent;

    /** The power commands sent and not yet answered, for `theStationAnswers`. */
    private static final BlockingQueue<CS2Message> unanswered = new LinkedBlockingQueue<>();

    @BeforeClass
    public void openTheWindow() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"), "no autonomy setup on this railway");

        echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;
        train = model.getLocByName(TRAIN);
        away = StandingTrain.squareNamed(session, "BottomMainB");

        model.setNetworkCommState(false);
        model.setSentMessageObserver(sent ->
        {
            if (sent.getCommand() != CS2Message.CMD_SYSTEM) return;
            unanswered.add(sent);
            if (sent.getSubCommand() != CS2Message.CMD_SYSSUB_GO) return;

            powerOns.incrementAndGet();

            final Runnable meanwhile = asThePowerIsSent;
            if (meanwhile != null) meanwhile.run();
        });
    }

    @AfterClass(alwaysRun = true)
    public void giveTheEchoBack()
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;
    }

    /** One train on the railway, away from its home and first in the timetable, and the power off. */
    @BeforeMethod
    public void atRestWithThePowerOff() throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
        asThePowerIsSent = null;

        Components.run(() ->
        {
            for (Point point : railway().getPoints())
            {
                if (point.getCurrentLocomotive() != null) railway().moveLocomotive(null, point.getName(), true);
            }

            assertTrue(railway().moveLocomotive(TRAIN, ui.stationCaptions().getAutonomyPointForTile(away).getName(), false, true),
                "precondition: " + TRAIN + " could not stand on " + away);

            ui.repaintAutoLocList(true);
        });

        Settle.simulate(railway());

        railway().setTimetable(Collections.singletonList(new TimetablePath(train, aPath(), 0)));

        assertTrue(Components.waitFor(() -> grayed().isEmpty(), PATIENCE_MS), "precondition: grayed: " + grayed());

        thePower(false);
        powerOns.set(0);
        unanswered.clear();
    }

    @AfterMethod(alwaysRun = true)
    public void putTheRailwayBack() throws Exception
    {
        asThePowerIsSent = null;
        model.setNetworkCommState(false);
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
        MainWindow.setEditorOnItsWay(ui, false);
        Questions.closeAll();
        thePower(true);

        // Return Home stopped short says so once its worker ends
        try (Answering answering = Answering.start(message -> null))
        {
            Settle.gracefully(railway(), Settle.PATIENCE_MS);
            Components.waitFor(() -> !railway().isStagingInProgress()
                && button("startAutonomy").isEnabled(), PATIENCE_MS);
            Components.settle();
        }
        Questions.awaitAnswered();
    }

    /** Every door that sends a train; the diagram's menu and the Auto tab's list press one of these. */
    private enum Door
    {
        START(() -> button("startAutonomy").doClick(0)),
        START_KEY(() -> key(KeyEvent.VK_G)),
        TIMETABLE(() -> button("executeTimetable").doClick(0)),
        RETURN_HOME(() -> button("returnHomeButton").doClick(0)),
        RETURN_HOME_KEY(() -> key(KeyEvent.VK_H)),
        BY_HAND(() -> ui.sendATrainByHand(railway(), aPath(), train));

        private final Runnable handler;

        Door(Runnable handler)
        {
            this.handler = handler;
        }

        void press()
        {
            SwingUtilities.invokeLater(handler);
        }

        /** Whether its train is on its way, or its run goes. */
        boolean started()
        {
            return this == BY_HAND ? railway().runs().isAlreadyUnderway(train) : railway().isRunning();
        }
    }

    @DataProvider
    public static Object[][] doors()
    {
        return Arrays.stream(Door.values()).map(door -> new Object[] {door}).toArray(Object[][]::new);
    }

    /** Those but the keys, which log some of their refusals. */
    @DataProvider
    public static Object[][] buttons()
    {
        return Arrays.stream(Door.values()).filter(door -> door != Door.START_KEY && door != Door.RETURN_HOME_KEY)
            .map(door -> new Object[] {door}).toArray(Object[][]::new);
    }

    /**
     * Each door asks, with Turn Power On & Proceed first and Cancel; the yes sends the power on and then starts, once:
     * presses of every door meanwhile ask and start nothing.
     *
     * MUTATION: in `RunGates.offerThePower`, leave `again` out, and nothing starts; or take the `powerAsked` check out of
     * `refusedToSendATrain`, and a press meanwhile starts a run of its own.
     */
    @Test(dataProvider = "doors", timeOut = 300000)
    public void testYesTurnsThePowerOnAndStartsOnce(Door door) throws Exception
    {
        final CountDownLatch sent = new CountDownLatch(1);
        final CountDownLatch answered = new CountDownLatch(1);

        asThePowerIsSent = () ->
        {
            sent.countDown();
            Settle.await(answered, PATIENCE_MS, TimeUnit.MILLISECONDS);
        };

        final int before = claims();

        try (Answering answering = Answering.start(answers(true)))
        {
            door.press();

            assertTrue(sent.await(PATIENCE_MS, TimeUnit.MILLISECONDS), "the power was not turned on: " + answering.asked());

            // While the power still reads off, and once it reads on and the first press has not gone on yet
            for (boolean reads : new boolean[] {false, true})
            {
                MainWindow.power(ui, model, reads);
                for (Door other : Door.values()) other.press();
                Components.settle();

                assertFalse(railway().isRunning(), "another press sent a train, the power reading " + reads);
                assertPowerAsked(answering, 1);
            }

            answered.countDown();

            assertTrue(Components.waitFor(door::started, PATIENCE_MS), door + " started nothing once the power was on: "
                + answering.asked());
            Components.settle();

            assertPowerAsked(answering, 1);
        }
        finally
        {
            answered.countDown();
        }

        assertEquals(powerOns.get(), 1, "power-on commands");
        assertTrue(Components.waitFor(() -> claims() - before == (door == Door.BY_HAND ? 0 : 2), PATIENCE_MS),
            "not one run made and taken up: " + (claims() - before));
    }

    /**
     * Cancel starts nothing, leaves the power off, and the door asks again at its next press.
     *
     * MUTATION: read any answer as the yes in `RunGates.offerThePower`; or leave `powerAsked` up after a no.
     */
    @Test(dataProvider = "doors")
    public void testCancelStartsNothingAndLeavesThePowerOff(Door door) throws Exception
    {
        for (int press = 1; press <= 2; press++)
        {
            try (Answering answering = Answering.start(answers(false)))
            {
                door.press();
                assertPowerAsked(answering, 1);
                Components.settle();
            }

            assertNothingStarted(0);
        }
    }

    /**
     * The question's close box is Cancel.
     *
     * MUTATION: read any answer as the yes in `RunGates.offerThePower`.
     */
    @Test
    public void testClosingTheQuestionStartsNothing() throws Exception
    {
        Door.START.press();

        final JOptionPane pane = Questions.awaitPane(null, PATIENCE_MS);

        assertEquals(pane.getMessage(), I18n.t("autolayout.ui.confirmPowerOnToStart"));

        SwingUtilities.invokeLater(() -> SwingUtilities.getWindowAncestor(pane).dispatchEvent(
            new WindowEvent(SwingUtilities.getWindowAncestor(pane), WindowEvent.WINDOW_CLOSING)));

        assertTrue(Components.waitFor(() -> !pane.isShowing(), PATIENCE_MS), "the question stayed up");
        Components.settle();

        assertNothingStarted(0);
    }

    /**
     * A station that does not confirm the power in time: each door says so and starts nothing, and can be pressed again.
     *
     * MUTATION: in `RunGates.offerThePower`, press the door again whatever `TrackPower.turnOn` answers.
     */
    @Test(dataProvider = "doors")
    public void testNoConfirmationStartsNothingAndSaysSo(Door door) throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;

        for (int press = 1; press <= 2; press++)
        {
            try (Answering answering = Answering.start(answers(true)))
            {
                door.press();

                assertTrue(Components.waitFor(() -> asked(answering).size() == 2, PATIENCE_MS), "no word of it: "
                    + answering.asked());
                Components.settle();

                assertEquals(asked(answering), Arrays.asList(I18n.t("autolayout.ui.confirmPowerOnToStart"),
                    I18n.t("autolayout.ui.errorPowerNotConfirmed")));
            }

            assertNothingStarted(press);
        }
    }

    /**
     * A door refused for another reason, an editor on its way, says that and does not offer the power.
     *
     * MUTATION: in `RunGates.refusedToSendATrain`, ask the power before `whyNoTrainMayBeSent`.
     */
    @Test(dataProvider = "buttons")
    public void testAnotherRefusalComesBeforeTheQuestion(Door door) throws Exception
    {
        MainWindow.setEditorOnItsWay(ui, true);

        try (Answering answering = Answering.start(answers(true)))
        {
            door.press();

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "nothing was said");
            Components.settle();

            assertEquals(answering.asked(), Collections.singletonList(I18n.t("autosetup.ui.menuEditorOpen")));
        }

        assertNothingStarted(0);
    }

    /**
     * What came while the station answered is asked anew: an editor on its way, and a run a program has begun, each
     * refuse the press as they refuse any other.
     *
     * MUTATION: in `RunGates.offerThePower`, start without the gate, or take the claim out of Start.
     */
    @Test
    public void testWhatCameMeanwhileIsAskedAnew() throws Exception
    {
        asThePowerIsSent = () -> MainWindow.setEditorOnItsWay(ui, true);

        assertEquals(says(Door.START), I18n.t("autosetup.ui.menuEditorOpen"));
        assertNothingStarted(1);

        MainWindow.setEditorOnItsWay(ui, false);
        thePower(false);

        final int before = claims();

        asThePowerIsSent = () -> assertTrue(railway().runs().claimTheRun(false) != 0, "precondition: no claim");

        says(Door.START);
        assertEquals(claims() - before, 1, "Start made a run of its own over a program's");
    }

    /**
     * A configuration loaded while the station answered: the path was the old railway's, so no train is sent along it.
     *
     * MUTATION: take the railway's comparison out of `RunGates.offerThePower`, and the train is sent on the old one.
     */
    @Test
    public void testARailwayLoadedMeanwhileSendsNothing() throws Exception
    {
        final Layout pressed = railway();

        asThePowerIsSent = () -> Components.run(() -> ui.getAutonomyViewerPanel().load(ui.getActiveDiagramConfiguration(),
            false, false));

        assertEquals(says(Door.BY_HAND), I18n.t("autosetup.ui.errorDiagramRefreshing"));
        assertTrue(railway() != pressed, "precondition: the same railway is loaded");
        assertFalse(pressed.isRunning() || railway().isRunning(), "a train was sent");
    }

    /** What drops a start that waits for the power, each through its own door. */
    private enum Stop
    {
        CONTROL_Q(() -> keyNow(KeyEvent.VK_Q, InputEvent.CTRL_DOWN_MASK)),
        PROGRAM(testStartingWithThePowerOff::aProgramAsksTheStop),
        ESCAPE(() -> keyNow(KeyEvent.VK_ESCAPE, 0)),
        POWER_OFF(() -> MainWindow.press(ui, "PowerOffActionPerformed")),
        STATION(() -> unanswered.add(CS2Message.forUid(CS2Message.CMD_SYSTEM, 0, CS2Message.CMD_SYSSUB_STOP)));

        private final Runnable door;

        Stop(Runnable door)
        {
            this.door = door;
        }

        /** Presses it, and for a power cut waits until its command is there to be answered. */
        void press(boolean cutsNow)
        {
            Components.run(door::run);
            if (!cutsThePower()) return;

            assertTrue(Settle.until(() -> unanswered.stream().anyMatch(each -> each.getSubCommand()
                == CS2Message.CMD_SYSSUB_STOP), PATIENCE_MS), this + " did not send the power off");
            if (!cutsNow) return;

            theStationAnswers();
            assertTrue(Settle.until(() -> !model.getPowerState(), PATIENCE_MS), "precondition: the power did not go off");
        }

        boolean cutsThePower()
        {
            return ordinal() >= ESCAPE.ordinal();
        }
    }

    private static void aProgramAsksTheStop()
    {
        try
        {
            ui.requestStopAutonomy();
        }
        catch (Exception refused)
        {
            throw new AssertionError("a program's stop during the wait was refused: " + refused.getMessage(), refused);
        }
    }

    /** Where in the wait the stop comes. */
    private enum When { NOT_CONFIRMED_YET, IN_THE_SETTLE_SECOND, JUST_BEFORE_THE_PRESS }

    /** Every door before the station has confirmed; at the two later moments, as the rule is one, a run and a hand send. */
    @DataProvider
    public static Object[][] stops()
    {
        return Arrays.stream(When.values()).flatMap(when -> Arrays.stream(Stop.values()).flatMap(stop -> Arrays.stream(buttons())
            .filter(door -> when == When.NOT_CONFIRMED_YET || door[0] == Door.START || door[0] == Door.BY_HAND)
            .map(door -> new Object[] {when, stop, door[0]}))).toArray(Object[][]::new);
    }

    /**
     * After the yes a start is pending, as a pressed one is (OB-615): a stop or a power cut before the trains leave starts
     * nothing, asks nothing again and says nothing more, and the doors come back.
     *
     * MUTATION: in `RunGates.offerThePower`, press the door whatever `stops` counts; leave `getPowerEpoch()` out of it;
     * or leave out `ui.aStartIsPending()`, and the stop is refused.
     */
    @Test(dataProvider = "stops", timeOut = 60000)
    public void testAStopDuringTheWaitStartsNothing(When when, Stop stop, Door door) throws Exception
    {
        final int before = claims();

        try (Answering answering = Answering.start(answers(true)))
        {
            pressAndWaitForTheStation(door);

            if (when == When.NOT_CONFIRMED_YET)
            {
                final int epoch = model.getPowerEpoch();

                stop.press(false);
                // In one turn: a station's own second between the two is the settle second's case
                Components.run(() ->
                {
                    theStationAnswers();
                    assertTrue(Settle.until(() -> model.getPowerEpoch() == epoch + (stop.cutsThePower() ? 2 : 1), PATIENCE_MS),
                        "precondition: the station's answers did not arrive");
                });
            }
            else if (when == When.IN_THE_SETTLE_SECOND)
            {
                // Read by the wait alone, once the power is on; off again before anything is sent
                model.setNetworkCommState(true);
                theStationAnswers();
                assertTrue(Settle.until(() -> Thread.getAllStackTraces().entrySet().stream().anyMatch(each -> WAIT.equals(
                    each.getKey().getName()) && each.getValue().length > 0 && each.getValue()[0].getMethodName().equals("sleep")),
                    PATIENCE_MS), "precondition: the settle second did not begin");
                model.setNetworkCommState(false);
                stop.press(true);
                assertFalse(Components.waitForThreadsNamed(WAIT, 50), "precondition: the second had passed");
            }
            else Components.run(() ->
            {
                // The event thread held, the press is posted behind the stop
                theStationAnswers();
                assertTrue(Settle.until(testStartingWithThePowerOff::theWaitIsOver, PATIENCE_MS), "precondition: still waiting");
                assertTrue(model.getPowerState(), "precondition: the power did not come on");
                stop.press(true);
            });

            assertTrue(Components.waitForThreadsNamed(WAIT, PATIENCE_MS), "the wait did not end");
            Components.settle();

            assertPowerAsked(answering, 1);
        }

        assertFalse(railway().isRunning() || railway().isStagingInProgress() || railway().runs().isAlreadyUnderway(train),
            "a train was sent after " + stop + " " + when);
        assertEquals(claims(), before, "a run was claimed");
        assertEquals(powerOns.get(), 1, "power-on commands");
        assertTrue(Components.waitFor(() -> grayed().isEmpty(), PATIENCE_MS), "doors left grayed: " + grayed());
    }

    /**
     * A program's stop taken as the door is pressed for the yes, before that door has counted the stops, is obeyed too.
     *
     * MUTATION: in `RunGates.offerThePower`, leave out the count after the press.
     */
    @Test
    public void testAStopTakenAsTheDoorIsPressedAgainIsObeyed() throws Exception
    {
        final int before = claims();
        final CountDownLatch taken = new CountDownLatch(1);
        // Execute Timetable grays its button before it counts; the wait's own graying came before the power
        final java.beans.PropertyChangeListener asItGrays = change ->
        {
            if (powerOns.get() == 0 || Boolean.TRUE.equals(change.getNewValue()) || taken.getCount() == 0) return;
            aProgramAsksTheStop();
            taken.countDown();
        };

        button("executeTimetable").addPropertyChangeListener("enabled", asItGrays);
        try (Answering answering = Answering.start(answers(true)))
        {
            Door.TIMETABLE.press();
            assertTrue(taken.await(PATIENCE_MS, TimeUnit.MILLISECONDS), "the door was not pressed again: " + answering.asked());
            Components.settle();
            assertPowerAsked(answering, 1);
        }
        finally
        {
            button("executeTimetable").removePropertyChangeListener("enabled", asItGrays);
        }

        assertFalse(railway().isRunning(), "the timetable runs after a stop that was taken");
        assertEquals(claims(), before, "a run was claimed");
    }

    /**
     * While the station answers, every run door is grayed, as after a normal press, and they come back with the run's end.
     *
     * MUTATION: leave out `ui.aStartIsPending()`, or its `powerAsked` line.
     */
    @Test(dataProvider = "buttons")
    public void testTheRunDoorsAreGrayedWhileTheStationAnswers(Door door) throws Exception
    {
        try (Answering answering = Answering.start(answers(true)))
        {
            pressAndWaitForTheStation(door);
            Components.settle();

            assertEquals(grayed().size(), 3, "grayed while the station answers: " + grayed());

            theStationAnswers();
            assertTrue(Components.waitFor(door::started, PATIENCE_MS), "nothing started: " + answering.asked());
        }
    }

    /**
     * A door that would be refused for something of its own says that, and the power is neither offered nor turned on.
     *
     * MUTATION: leave `refused` out of `RunGates.offerThePower`, and each asks about the power instead.
     */
    @Test
    public void testADoorsOwnRefusalComesBeforeThePower() throws Exception
    {
        final Layout railway = railway();
        final List<Edge> path = aPath();
        final String stood = railway.getLocomotiveLocation(train).getName();
        final int length = train.getTrainLength();
        final List<Locomotive> toRun = new ArrayList<>(railway.getLocomotivesToRun());

        // By their handlers, as a grayed button takes no click
        final Runnable start = () -> MainWindow.press(ui, "startAutonomyActionPerformed");
        final Runnable timetable = () -> MainWindow.press(ui, "executeTimetableActionPerformed");
        final Runnable byHand = () -> ui.sendATrainByHand(railway, path, train);

        try
        {
            train.setTrainLength(9999);
            refusedWithoutThePower(byHand, railway.routes().whyItCannotFit(path, train));
            train.setTrainLength(length);

            Components.run(() -> railway.moveLocomotive(null, stood, true));
            refusedWithoutThePower(timetable, TRAIN + " ");
            Components.run(() -> railway.moveLocomotive(TRAIN, stood, false, true));

            railway.setTimetable(Collections.emptyList());
            refusedWithoutThePower(timetable, I18n.t("timetable.ui.errorNoEntriesCaptureCommandsFirst"));

            railway.getLocomotivesToRun().clear();
            refusedWithoutThePower(start, I18n.t("autolayout.ui.infoPleaseAddLocomotivesToGraph"));
            railway.getLocomotivesToRun().addAll(toRun);

            Reflect.set(Layout.class, railway, "running", true);
            refusedWithoutThePower(byHand, I18n.t("autolayout.ui.errorWaitForActiveLocomotivesToStop"));
            refusedWithoutThePower(start, I18n.t("autolayout.ui.infoWaitForActiveLocomotivesToStop"));
            Reflect.set(Layout.class, railway, "running", false);

            railway.invalidate("FR-357");
            for (Runnable door : new Runnable[] {start, timetable, ui::requestReturnToHome})
                refusedWithoutThePower(door, "FR-357");
        }
        finally
        {
            Reflect.set(Layout.class, railway, "isValid", true);
            Reflect.set(Layout.class, railway, "running", false);
            train.setTrainLength(length);
            if (railway.getLocomotivesToRun().isEmpty()) railway.getLocomotivesToRun().addAll(toRun);
        }
    }

    /** One message, with these words in it, and no power. */
    private static void refusedWithoutThePower(Runnable door, String said) throws Exception
    {
        try (Answering answering = Answering.start(answers(true)))
        {
            SwingUtilities.invokeLater(door);

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "nothing said, not even: " + said);
            Components.settle();
            assertEquals(answering.asked().size(), 1, "said more than \"" + said + "\": " + answering.asked());
            assertTrue(answering.asked().get(0).contains(said), "said " + answering.asked() + ", not: " + said);
        }

        assertEquals(powerOns.get(), 0, "the power was turned on for a start then refused: " + said);
        assertFalse(model.getPowerState(), "the power came on");
    }

    /**
     * A question the user answers comes before the power, once: the warning of an enabled route at Start and Execute
     * Timetable, whose No offers no power, and a hand send's question whether to reverse.
     *
     * MUTATION: leave `refused` out of `RunGates.offerThePower`, and the power comes first; or leave the answer out of
     * `sendATrainByHand`'s second press, and the reversal is asked twice.
     */
    @Test
    public void testAQuestionIsAskedOnceAndBeforeThePower() throws Exception
    {
        final String route = "FR-357 route";
        final String warning = I18n.t("route.ui.confirmConditionalRoutesActiveProceed");
        final String power = I18n.t("autolayout.ui.confirmPowerOnToStart");

        assertTrue(model.newRoute(route, new ArrayList<>(), 0, Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: no route made");
        ((MarklinRoute) model.getRoute(route)).enable();

        try
        {
            for (Door door : new Door[] {Door.START, Door.TIMETABLE})
            {
                atRestWithThePowerOff();
                MainWindow.set(ui, "conditionalRouteWarningShown", false);
                assertEquals(askedBy(door, message -> Answering.press(message.equals(warning) ? Questions.NO
                    : I18n.t("ui.cancel")), false), Collections.singletonList(warning), door + " answered No");

                assertEquals(askedBy(door, message -> message.equals(warning) ? Answering.press(Questions.YES)
                    : answers(true).apply(message), true), Arrays.asList(warning, power), door + " answered Yes");
                putTheRailwayBack();
            }
        }
        finally
        {
            model.deleteRoute(route);
        }

        final TileKey post = StandingTrain.squareNamed(session, "BottomMainPost");
        final boolean reversible = train.isReversible();

        train.setReversible(true);
        try
        {
            atRestWithThePowerOff();
            Components.run(() ->
            {
                railway().moveLocomotive(null, railway().getLocomotiveLocation(train).getName(), true);
                assertTrue(railway().moveLocomotive(TRAIN, ui.stationCaptions().getAutonomyPointForTile(post).getName(), false,
                    true), "precondition: " + TRAIN + " could not stand on " + post);
            });

            final List<Edge> turning = railway().getPossiblePaths(train, true).stream().filter(path -> turnsThere(
                path.get(path.size() - 1).getEnd())).findFirst().get();

            try (Answering answering = Answering.start(answers(true)))
            {
                SwingUtilities.invokeLater(() -> ui.sendATrainByHand(railway(), turning, train));
                assertTrue(Components.waitFor(Door.BY_HAND::started, PATIENCE_MS), "not sent: " + answering.asked());
                Components.settle();
                assertEquals(answering.asked().size(), 2, "asked: " + answering.asked());
                assertTrue(answering.asked().get(0).startsWith(Questions.before(I18n.t("autolayout.ui.confirmManualReversal"),
                    "{1}").replace("{0}", TRAIN)) && answering.asked().get(1).equals(power), "asked: " + answering.asked());
            }
        }
        finally
        {
            train.setReversible(reversible);
        }
    }

    /** What the door asks until its run goes, or, `starts` false, until it has nothing more to ask. */
    private static List<String> askedBy(Door door, Function<String, Answering.Answer> answer, boolean starts)
    {
        try (Answering answering = Answering.start(answer))
        {
            door.press();
            assertTrue(answering.awaitAsked(1, PATIENCE_MS), door + " asked nothing");
            if (starts) assertTrue(Components.waitFor(door::started, PATIENCE_MS), door + " started nothing: " + answering.asked());
            Components.settle();
            return answering.asked();
        }
    }

    /**
     * The main window closed during the wait, over an exit that stops to say something: no train sets off behind it, nor
     * once the window stays open, which is said (OB-844).
     *
     * MUTATION: in `WindowClosed`, leave the pending start as it is; or leave out the message after the updater's.
     */
    @Test
    public void testTheWindowClosingDuringTheWaitStartsNothing() throws Exception
    {
        final int before = claims();

        try (Answering answering = Answering.start(answers(true)))
        {
            pressAndWaitForTheStation(Door.START);
        }
        Questions.awaitAnswered();

        // The exit saves
        final SavedData found = SavedData.take();
        // An update that cannot start, which keeps the window open and says so
        final File folder = sandbox.getFolder();
        final SelfUpdate.HandOver handOver = MainWindow.<UpdateFlow>part(ui, "updateFlow").updateHandOver;

        System.setSecurityManager(new NoExit());
        try
        {
            SwingUtilities.invokeLater(() -> handOver.exitWith(new SelfUpdate.Pending(new File(folder, "TrainControl.jar"),
                new File(folder, "TrainControl-9.9.9.jar"), "9.9.9"), () -> MainWindow.call(ui, "WindowClosed", (Object) null)));
            Questions.awaitPane(null, PATIENCE_MS);

            theStationAnswers();
            assertTrue(Components.waitForThreadsNamed(WAIT, PATIENCE_MS), "the wait did not end");
            Components.settle();
            assertFalse(railway().isRunning(), "trains set off behind the exit's message");
            assertSaysNoTrainWasStarted(JOptionPane.OK_OPTION);
        }
        finally
        {
            Questions.closeAll();
            Components.settle();
            System.setSecurityManager(null);
            SelfUpdate.releaseTheExitLockForTests();
            found.putBack();
        }

        assertEquals(claims(), before, "a run was claimed");
        assertTrue(Components.waitFor(() -> grayed().isEmpty(), PATIENCE_MS), "doors left grayed: " + grayed());
    }

    /**
     * The same behind the question about an unsaved route, the first thing the exit asks: its No keeps TrainControl open,
     * and says that no train was started (OB-844).
     *
     * MUTATION: in `WindowClosed`, stop the pending start after `everyOpenWindowMaySettle`; or say nothing after its No.
     */
    @Test
    public void testNoTrainSetsOffBehindTheExitsFirstQuestion() throws Exception
    {
        behindTheExitsFirstQuestion(() ->
        {
            try (Answering answering = Answering.start(answers(true)))
            {
                pressAndWaitForTheStation(Door.START);
            }
            Questions.awaitAnswered();
        }, () ->
        {
            theStationAnswers();
            assertTrue(Components.waitForThreadsNamed(WAIT, PATIENCE_MS), "the wait did not end");
        }, true);
    }

    /**
     * An exit called off with no start pending has nothing to say.
     *
     * MUTATION: in `WindowClosed`, say it after every No.
     */
    @Test
    public void testAnExitCalledOffWithNothingPendingSaysNothing() throws Exception
    {
        behindTheExitsFirstQuestion(() -> { }, () -> { }, false);
    }

    /**
     * Nor for a Return Home whose plan is ready only then.
     *
     * MUTATION: in `WindowClosed`, ask `isStartPending` alone.
     */
    @Test
    public void testReturnHomeSetsNoTrainOffBehindTheExitsFirstQuestion() throws Exception
    {
        whileThePlanWaits((railway, run, planned) -> behindTheExitsFirstQuestion(() ->
        {
            Door.RETURN_HOME.press();
            assertTrue(Components.waitFor(run::isStaging, PATIENCE_MS), "Return Home did not begin");
        }, () ->
        {
            planned.countDown();
            assertTrue(Components.waitFor(() -> !run.isStaging() || railway.isRunning(), PATIENCE_MS),
                "the plan did not end");
        }, true));
    }

    /**
     * Return Home ended by a sensor tripped while the power is off does not say that a train's path stayed blocked, as
     * after a Graceful Stop (FR-373).
     *
     * MUTATION: in `ReturnHomeController`, take out `layout.runs().gracefulStops() == gracefulAtPress`.
     */
    @Test
    public void testReturnHomeEndedByASensorDoesNotBlameATrainsPath() throws Exception
    {
        whileThePlanWaits((railway, run, planned) ->
        {
            try (Answering answering = Answering.start(message -> null))
            {
                Door.RETURN_HOME.press();
                assertTrue(Components.waitFor(run::isStaging, PATIENCE_MS), "precondition: Return Home did not begin");
                thePower(false);
                planned.countDown();
                assertTrue(Components.waitFor(railway::isAutoRunning, PATIENCE_MS), "precondition: the plan did not run");

                model.receiveMessage(Packets.s88(2999, true));

                assertTrue(Components.waitFor(() -> !run.isStaging(), PATIENCE_MS), "Return Home was not ended");
                Components.settle();
                assertTrue(answering.asked().isEmpty(), "Return Home, ended by a sensor, says: " + answering.asked());
            }
        });
    }

    private interface AsThePlanWaits
    {
        void run(Layout railway, AutonomyRun run, CountDownLatch planned) throws Exception;
    }

    /** With the power on and Return Home kept from planning until `planned` is counted down. */
    private static void whileThePlanWaits(AsThePlanWaits claim) throws Exception
    {
        thePower(true);
        final Layout railway = railway();
        final AutonomyRun run = ((AutonomyLifecycle) MainWindow.part(ui, "autonomyLifecycle")).run();
        final CountDownLatch held = new CountDownLatch(1);
        final CountDownLatch planned = new CountDownLatch(1);
        // The plan needs the railway's monitor
        final Thread holder = new Thread(() ->
        {
            synchronized (railway)
            {
                held.countDown();
                Settle.await(planned, PATIENCE_MS, TimeUnit.MILLISECONDS);
            }
        });
        holder.start();
        Settle.await(held, PATIENCE_MS, TimeUnit.MILLISECONDS);

        try
        {
            claim.run(railway, run, planned);
        }
        finally
        {
            planned.countDown();
            holder.join(PATIENCE_MS);
        }
    }

    /** `press`, the window closed, `goesOn` behind its first question, then No: told that no train was started, or not. */
    private static void behindTheExitsFirstQuestion(Runnable press, Runnable goesOn, boolean told) throws Exception
    {
        final RouteEditorWindow editor = Components.onTheEventThread(() -> new RouteEditorWindow(ui, null, null));
        final Object was = MainWindow.part(ui, "routeEditor");
        try
        {
            Components.run(() -> editor.setVisible(true));
            MainWindow.set(ui, "routeEditor", editor);
            Components.run(() -> editor.appendCommand("Switch 90,turn"));

            press.run();
            System.setSecurityManager(new NoExit());
            SwingUtilities.invokeLater(() -> MainWindow.call(ui, "WindowClosed", (Object) null));
            Questions.awaitPane(null, PATIENCE_MS);

            goesOn.run();
            Components.settle();
            assertFalse(railway().isRunning(), "trains set off behind the exit's question");
            if (told) assertSaysNoTrainWasStarted(Questions.NO);
            else
            {
                close(Questions.awaitPane(null, PATIENCE_MS), Questions.NO);
                Components.settle();
                assertNull(Questions.awaitPane(null, 1000), "said after the No");
            }
        }
        finally
        {
            Questions.closeAll();
            Components.settle();
            MainWindow.set(ui, "routeEditor", was);
            Components.run(editor::dispose);
            System.setSecurityManager(null);
        }
        assertTrue(Components.waitFor(() -> grayed().isEmpty(), PATIENCE_MS), "doors left grayed: " + grayed());
    }

    /** Presses this button of what the exit asks or says, and reads that no train was started, once. */
    private static void assertSaysNoTrainWasStarted(Object button) throws Exception
    {
        final JOptionPane asked = Questions.awaitPane(null, PATIENCE_MS);
        close(asked, button);

        final JOptionPane said = Questions.awaitPane(asked, PATIENCE_MS);
        assertNotNull(said, "nothing said that no train was started");
        assertEquals(said.getMessage(), I18n.t("autolayout.ui.infoStartDroppedAtExit"));
        assertSame(SwingUtilities.getWindowAncestor(said).getOwner(), ui, "said over");
        close(said, JOptionPane.OK_OPTION);
        Components.settle();
        assertNull(Questions.awaitPane(said, 1000), "said more");
        assertFalse(railway().isRunning(), "trains set off after all");
    }

    private static void close(JOptionPane pane, Object button)
    {
        Components.run(() -> pane.setValue(button));
    }

    /** The thread that waits for the station, by name. */
    private static final String WAIT = "TrainControl power on";

    private static boolean theWaitIsOver()
    {
        return Thread.getAllStackTraces().keySet().stream().noneMatch(each -> each.isAlive() && WAIT.equals(each.getName()));
    }

    /** A key as the keyboard's own listeners hear it, in this turn of the event thread, which `Keys.hear` posts. */
    private static void keyNow(int key, int modifiers)
    {
        final KeyEvent event = new KeyEvent(MainWindow.keyboard(ui), KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
            modifiers, key, KeyEvent.CHAR_UNDEFINED);

        for (KeyListener each : event.getComponent().getKeyListeners()) each.keyPressed(event);
    }

    /** Presses the door on a station that answers only when `theStationAnswers`, until the power has been asked of it. */
    private static void pressAndWaitForTheStation(Door door)
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
        door.press();
        assertTrue(Components.waitFor(() -> powerOns.get() == 1, PATIENCE_MS), door + " did not turn the power on");
    }

    /** The station's answers to the power commands sent since the last, in their order. */
    private static void theStationAnswers()
    {
        for (CS2Message sent = unanswered.poll(); sent != null; sent = unanswered.poll())
        {
            model.receiveMessage(new CS2Message(sent.getCommand(), sent.getHash(), true, sent.getData()));
        }
    }

    /** Presses the door, answers yes, and gives the one message that follows. */
    private static String says(Door door)
    {
        try (Answering answering = Answering.start(answers(true)))
        {
            door.press();

            assertTrue(Components.waitFor(() -> asked(answering).size() == 2, PATIENCE_MS), door + " said nothing: "
                + answering.asked());
            Components.settle();
            assertEquals(asked(answering).size(), 2, door + " said more: " + answering.asked());

            return asked(answering).get(1);
        }
    }

    /** Yes to Control+H's own question, and to the power or not; OK to the rest. */
    private static Function<String, Answering.Answer> answers(boolean powerOn)
    {
        return message -> message.equals(I18n.t("autolayout.ui.confirmReturnToHome")) ? Answering.press(Questions.YES)
            : message.equals(I18n.t("autolayout.ui.confirmPowerOnToStart"))
                ? Answering.press(I18n.t(powerOn ? "layout.ui.optionTurnPowerOnAndProceed" : "ui.cancel")) : null;
    }

    /** What was asked and said, without Control+H's own question. */
    private static List<String> asked(Answering answering)
    {
        return answering.asked().stream().filter(each -> !each.equals(I18n.t("autolayout.ui.confirmReturnToHome")))
            .collect(Collectors.toList());
    }

    /** Only the question about the power was asked, this many times, over the main window, as the accessories ask theirs. */
    private static void assertPowerAsked(Answering answering, int times)
    {
        assertTrue(Components.waitFor(() -> asked(answering).size() >= times, PATIENCE_MS), "nothing was asked");
        assertEquals(asked(answering), Collections.nCopies(times, I18n.t("autolayout.ui.confirmPowerOnToStart")),
            "asked: " + answering.asked());

        final String on = I18n.t("layout.ui.optionTurnPowerOnAndProceed");

        Questions.assertAsked(answering.questions().get(answering.questions().size() - 1), ui,
            I18n.t("layout.ui.dialogPleaseConfirm"), I18n.t("autolayout.ui.confirmPowerOnToStart"),
            JOptionPane.QUESTION_MESSAGE, on, on, I18n.t("ui.cancel"));
    }

    /** Nothing runs, the doors are back, and the power was sent on this many times. */
    private static void assertNothingStarted(int sentOn)
    {
        assertFalse(railway().isRunning() || railway().isStagingInProgress(), "something started");
        assertEquals(powerOns.get(), sentOn, "power-on commands");
        if (sentOn == 0) assertFalse(model.getPowerState(), "the power came on");
        assertTrue(Components.waitFor(() -> grayed().isEmpty(), PATIENCE_MS), "doors left grayed: " + grayed());
    }

    /** The run doors' buttons that are grayed, with their tooltips. */
    private static List<String> grayed()
    {
        return Stream.of("startAutonomy", "executeTimetable", "returnHomeButton").filter(each -> !button(each).isEnabled())
            .map(each -> each + ": " + button(each).getToolTipText()).collect(Collectors.toList());
    }

    private static Layout railway()
    {
        return model.getAutoLayout();
    }

    private static AbstractButton button(String field)
    {
        return MainWindow.part(ui, field);
    }

    /** Control and this key, as the keyboard's own listeners hear it. */
    private static void key(int key)
    {
        Keys.hear(MainWindow.keyboard(ui), key, InputEvent.CTRL_DOWN_MASK);
    }

    /** A path to a station where the train does not turn, which would ask. */
    private static List<Edge> aPath()
    {
        for (List<Edge> path : railway().getPossiblePaths(train, true))
        {
            if (!turnsThere(path.get(path.size() - 1).getEnd())) return path;
        }

        throw new AssertionError("precondition: " + TRAIN + " can be sent nowhere");
    }

    /** Whether a hand send to this station asks whether to reverse. */
    private static boolean turnsThere(Point end)
    {
        return session.stations().mayTurnTiles().contains(session.getStationIndex().squareOf(end.getName()));
    }

    /** The railway's number of run claims made and taken up. */
    private static int claims()
    {
        return (Integer) Reflect.get(Layout.class, railway(), "claims");
    }

    private static void thePower(boolean on) throws Exception
    {
        if (on) model.go();
        else model.stop();

        assertTrue(model.waitForPowerState(on, PATIENCE_MS), "precondition: the power did not go " + (on ? "on" : "off"));
    }
}
