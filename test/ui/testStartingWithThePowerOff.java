package ui;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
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
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.Keys;
import support.MainWindow;
import support.Questions;
import support.Reflect;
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
            if (sent.getCommand() != CS2Message.CMD_SYSTEM || sent.getSubCommand() != CS2Message.CMD_SYSSUB_GO) return;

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
    }

    @AfterMethod(alwaysRun = true)
    public void putTheRailwayBack() throws Exception
    {
        asThePowerIsSent = null;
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
            await(answered);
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
        assertEquals(grayed(), Collections.emptyList(), "doors left grayed");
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
            Point end = path.get(path.size() - 1).getEnd();

            if (!session.stations().mayTurnTiles().contains(session.getStationIndex().squareOf(end.getName()))) return path;
        }

        throw new AssertionError("precondition: " + TRAIN + " can be sent nowhere");
    }

    /** The railway's number of run claims made and taken up. */
    private static int claims()
    {
        try
        {
            return (Integer) Reflect.get(Layout.class, railway(), "claims");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }

    private static void thePower(boolean on) throws Exception
    {
        if (on) model.go();
        else model.stop();

        assertTrue(model.waitForPowerState(on, PATIENCE_MS), "precondition: the power did not go " + (on ? "on" : "off"));
    }

    private static void await(CountDownLatch latch)
    {
        try
        {
            latch.await(PATIENCE_MS, TimeUnit.MILLISECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }
}
