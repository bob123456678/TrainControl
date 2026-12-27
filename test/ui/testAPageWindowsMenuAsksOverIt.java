package ui;

import com.formdev.flatlaf.util.UIScale;
import java.awt.Component;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeListener;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import org.traincontrol.gui.autonomy.FacingPrompt;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Keys;
import support.MainWindow;
import support.Menus;
import support.Mouse;
import support.PageWindow;
import support.Questions;
import support.Railway;
import support.Reflect;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.automationui.StationIndex;
import org.traincontrol.base.Route;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinRoute;
import support.StandingTrain;

/**
 * The track diagram's right-click menu and paste key, in a page's own window, ask over that window (OB-324): the run
 * doors (Start, Graceful Stop, Return Home), a hand send and its refusals, and the questions a placement leads to.  Each
 * claim uses the real window and the real menu, and the main window's diagram for the other route, on the frozen copy
 * of Adam's railway in a sandbox.
 */
public class testAPageWindowsMenuAsksOverIt
{
    private static final long PATIENCE_MS = 20000;

    private static final String HIS_TRAIN = "75 407 DB";

    private static final String ROUTE = "OB-324 route";

    private static final String YES = Questions.YES;
    private static final String NO = Questions.NO;

    private static Railway opened;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static LayoutPopupWindow page;
    private static Locomotive train;
    private static boolean echoWas;

    /** The sides a claim let trains in by, to bar again. */
    private static final Map<TileKey, Set<Side>> barredWere = new HashMap<>();

    /** Stations on the page the windows show. */
    private static TileKey mainA;
    private static TileKey mainB;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        opened = Railway.open("live-snapshot");
        model = opened.model;
        ui = opened.ui;

        echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        Components.settle();

        session = opened.session();

        assertNotNull(session, "no autonomy setup on this railway");

        train = model.getLocByName(HIS_TRAIN);

        assertNotNull(train, "precondition: this data has no " + HIS_TRAIN);

        mainA = named("BottomMainA");
        mainB = named("BottomMainB");

        MainWindow.showThePageOf(ui, mainB);

        page = PageWindow.open(ui);

        MainWindow.call(ui, "setUnattended", false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;

            PageWindow.close(page);
        }
        finally
        {
            if (opened != null) opened.close();
        }
    }

    /** The power on, the railway at rest, only his train standing, on the first station, and it the active one. */
    @BeforeMethod
    public void theRailwayAtRest() throws Exception
    {
        powerOn();

        takeEveryTrainOff();

        railway().setSimulate(true);

        Components.run(() ->
        {
            if (ui.getActiveLoc() != train) ui.mapLocToCurrentButton(HIS_TRAIN);
        });

        assertTrue(Components.waitFor(() -> ui.getActiveLoc() == train, PATIENCE_MS),
            "precondition: " + HIS_TRAIN + " is not active");
    }

    private static void powerOn() throws Exception
    {
        model.go();

        assertTrue(model.waitForPowerState(true, PATIENCE_MS), "precondition: the power did not come on");
    }

    private static void takeEveryTrainOff()
    {
        Components.run(() ->
        {
            for (Point point : railway().getPoints())
            {
                if (point.getCurrentLocomotive() != null) railway().moveLocomotive(null, point.getName(), true);
            }
        });
    }

    @AfterMethod(alwaysRun = true)
    public void putThingsBack() throws Exception
    {
        Questions.closeAll();
        PageWindow.minimize(ui, false);

        takenUp(false);
        stopAsked(false);

        Components.run(() -> button("startAutonomy").setEnabled(true));

        train.setTrainLength(0);
        train.setReversible(false);

        barredWere.forEach(session.stations()::setBarredArrivals);

        barredWere.clear();

        if (model.getRoute(ROUTE) != null) model.deleteRoute(ROUTE);

        Components.waitFor(() -> !busy(), PATIENCE_MS);

        Components.settle();
    }

    private static boolean busy()
    {
        return railway().isRunning() || railway().isStagingInProgress();
    }

    /** The railway taken up by a flow of the window's, as Return to Home takes it. */
    private static void takenUp(boolean taken) throws Exception
    {
        Reflect.setRun(ui, "stagingFlowActive", taken);

        railway().setStagingInProgress(taken);
    }

    /** A Graceful Stop asked, as its press records it. */
    private static void stopAsked(boolean asked) throws Exception
    {
        Reflect.setRun(ui, "gracefulStopRequested", asked);
    }

    /** Whether the window counts a Graceful Stop as being carried out. */
    private static boolean stopUnderWay()
    {
        return MainWindow.<Boolean>part(ui, "stopUnderWay");
    }

    /** What `requestStopAutonomy` answers on this thread: its refusal, or null for a stop taken. */
    private static String stopRefusalHere()
    {
        try
        {
            ui.requestStopAutonomy();

            return null;
        }
        catch (Exception refused)
        {
            return refused.getMessage();
        }
    }

    private static String stopRefusal()
    {
        return Components.onTheEventThread(testAPageWindowsMenuAsksOverIt::stopRefusalHere);
    }

    /** His train away from its home, so that Return to Home is on offer. */
    private static void offerReturnHome() throws Exception
    {
        stands(mainB);

        Components.run(() -> ui.repaintAutoLocList(true));

        assertTrue(Components.waitFor(() -> button("returnHomeButton").isEnabled(), PATIENCE_MS),
            "precondition: Return to Home is not on offer: " + button("returnHomeButton").getToolTipText());
    }

    private static Layout railway()
    {
        return model.getAutoLayout();
    }

    private static TileKey named(String name)
    {
        return StandingTrain.squareNamed(session, name);
    }

    private static AbstractButton button(String field)
    {
        return MainWindow.part(ui, field);
    }

    private static JPopupMenu menuOn(Window window, TileKey square)
    {
        return MainWindow.menuOn(ui, window, square);
    }

    /** His train standing on this square, on the railway and not in the setup. */
    private static Point stands(TileKey square) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            Point point = ui.stationCaptions().getAutonomyPointForTile(square);

            assertTrue(railway().moveLocomotive(HIS_TRAIN, point.getName(), false, true),
                "precondition: " + HIS_TRAIN + " could not stand on " + square);

            ui.updateVisiblePoints();

            return ui.stationCaptions().getAutonomyPointForTile(square);
        });
    }

    /** Items of the menu this window opens on a square, by the words the operator reads. */
    private static JMenuItem startIn(Window window)
    {
        return Menus.item(menuOn(window, mainB), I18n.t("autolayout.ui.menuSimulateAutonomy"));
    }

    private static JMenuItem gracefulStopIn(Window window, TileKey square)
    {
        return Menus.item(menuOn(window, square), I18n.t("autolayout.ui.menuStopAutonomyGracefully"));
    }

    private static JMenuItem returnHomeIn(Window window)
    {
        return Menus.item(menuOn(window, mainB), I18n.t("autolayout.ui.menuReturnToHome"));
    }

    private static JMenuItem placeIn(Window window, TileKey square)
    {
        return Menus.item(menuOn(window, square), I18n.f("layout.ui.menuPlaceLocomotive", HIS_TRAIN));
    }

    /** Chooses the item on a menu already open, and acknowledges the one message it answers with; the message. */
    private static Answering.Question messageFrom(JMenuItem item)
    {
        return Menus.choose(item, message -> null, 1).get(0);
    }

    /** Start on the menu in this window, answered No; the question. */
    private static Answering.Question startAnsweredNo(Window window)
    {
        return Menus.choose(startIn(window), message -> Answering.press(NO), 1).get(0);
    }

    private static Window[] bothWindows()
    {
        return new Window[] {ui, page};
    }

    /**
     * A right-click on a page link opens the square's menu, as on every other square, and the window stays on its page
     * (OB-651).
     *
     * MUTATION: in `LayoutLabel`, follow the link on a right-click too.
     */
    @Test
    public void testARightClickOnAPageLinkOpensItsMenu() throws Exception
    {
        TileKey link = null;

        for (LayoutDiagramComponent tile : model.getLayout(mainB.getPage()).getAll())
        {
            if (tile.isLink()) link = new TileKey(mainB.getPage(), tile.getX(), tile.getY());
        }

        assertNotNull(link, "precondition: " + mainB.getPage() + " has no page link");

        for (Window window : bothWindows())
        {
            menuOn(window, link);
            Mouse.closeMenus();
            Components.settle();

            assertNotNull(MainWindow.tileIn(ui, window, link), "the right-click changed the page");
        }
    }

    // ---------------------------------------------------------------- the run doors

    /**
     * Start on an open menu, grayed since, says why over the window the menu was in.
     *
     * MUTATION: `ui` for `ui.dialogParent()` at Start's catch in `DiagramAutonomyContextMenu`, or leave the menu's
     * items out of `itemsPressFromWindow`, and it hangs off the main window.
     */
    @Test
    public void testStartAfterItGrayedSaysWhyOverTheWindow() throws Exception
    {
        stands(mainA);

        for (Window window : bothWindows())
        {
            JMenuItem start = startIn(window);

            Components.run(() -> button("startAutonomy").setEnabled(false));

            Questions.assertSaid(messageFrom(start), window, MainWindow.<String>call(ui, "whyAutonomyWillNotStart"));

            Components.run(() -> button("startAutonomy").setEnabled(true));
        }
    }

    /**
     * Graceful Stop once a stop has been asked says so over the window the menu was in.
     *
     * MUTATION: `ui` for `ui.dialogParent()` at Stop's catch in `DiagramAutonomyContextMenu`, and it hangs off the main
     * window.
     */
    @Test
    public void testAStopAlreadyAskedForIsSaidOverTheWindow() throws Exception
    {
        takenUp(true);
        stopAsked(true);

        Components.run(() -> button("gracefulStop").setEnabled(false));

        for (Window window : bothWindows())
        {
            Questions.assertSaid(messageFrom(gracefulStopIn(window, mainB)), window,
                I18n.t("autolayout.errorStopRequestAlreadyIssuedWaitForTrains"));
        }
    }

    /**
     * Graceful Stop with no stop asked says autonomy is not running, not that a stop was issued (OB-565): during a hand
     * send, and again after a stop of its own has ended; while that stop is carried out it is said to be issued.
     *
     * MUTATION: answer "already issued" at every refusal in `requestStopAutonomy`, and the first half fails; ask
     * `gracefulStopRequested` there for `stopUnderWay`, and the last does; drop the worker's `stopUnderWay = false`, and
     * the wait for it does.
     */
    @Test
    public void testAStopNobodyAskedForIsNotSaidToBeIssued() throws Exception
    {
        String none = I18n.t("autolayout.ui.errorNoAutonomyToStop");
        String issued = I18n.t("autolayout.errorStopRequestAlreadyIssuedWaitForTrains");

        // A journey under way, as a train sent by hand counts one: the railway busy, and no stop asked
        AtomicInteger journeys = (AtomicInteger) Reflect.get(Layout.class, railway(), "locomotiveThreads");

        journeys.incrementAndGet();

        try
        {
            for (Window window : bothWindows())
            {
                Questions.assertSaid(messageFrom(gracefulStopIn(window, mainB)), window, none);
            }

            Components.run(() -> button("gracefulStop").setEnabled(true));

            assertNull(stopRefusal(), "precondition: Graceful Stop on offer did not take the stop");
            assertEquals(stopRefusal(), issued, "a stop is being carried out and a second press does not say so");
        }
        finally
        {
            journeys.decrementAndGet();
        }

        assertTrue(Components.waitFor(() -> !stopUnderWay(), PATIENCE_MS),
            "precondition: the stop's worker did not see the railway at rest");

        journeys.incrementAndGet();

        try
        {
            assertEquals(stopRefusal(), none, "a hand send after a stop that has ended is told the stop was issued");
        }
        finally
        {
            journeys.decrementAndGet();
        }
    }

    /**
     * Graceful Stop while Return to Home works out its plan is taken, and the plan then runs nothing (OB-565).  The test
     * holds the railway's monitor, which the plan needs, so the stop lands in the planning.
     *
     * MUTATION: in `requestReturnToHome`, drop the `if (gracefulStopRequested)` check from the gate and hand the claim and
     * `executeTimetable` the stops counted then, not at the press, and his train goes home (the check alone stays green).
     */
    @Test
    public void testAStopWhileReturnHomePlansRunsNothing() throws Exception
    {
        offerReturnHome();

        final Point before = railway().getLocomotiveLocation(train);

        String refused;

        synchronized (railway())
        {
            SwingUtilities.invokeLater(ui::requestReturnToHome);

            assertTrue(Components.waitFor(() -> planning(), PATIENCE_MS),
                "precondition: Return to Home is not working out its plan");

            // Not on the event thread, which may wait for this monitor; the planning branch only records the stop
            refused = stopRefusalHere();
        }

        assertTrue(Components.waitFor(() -> !planning(), PATIENCE_MS), "precondition: the plan was not worked out");

        Components.waitFor(() -> button("gracefulStop").isEnabled() || !busy(), PATIENCE_MS);

        assertFalse(button("gracefulStop").isEnabled() || !railway().getActiveLocomotives().isEmpty()
            || railway().getLocomotiveLocation(train) != before,
            "Graceful Stop was asked while Return to Home planned, and its run started all the same");

        assertNull(refused, "the stop asked during the planning was refused");
    }

    /** Whether Return to Home is working out its plan. */
    private static boolean planning()
    {
        return MainWindow.<Boolean>call(ui, "isReturnHomeShowingWork");
    }

    /**
     * Graceful Stop pressed once Return to Home's gate has offered it, before its run starts, is seen by the run: no
     * train is sent and the buttons come back.  The test takes the railway's monitor in the gate's own turn, so the
     * worker waits in its repaint before the run, and lets go once the stop's worker is done.
     *
     * MUTATION: in `requestReturnToHome`, move the `claimTheRunPastTheGate` claim out of the gate's turn to just before
     * `executeTimetable`, and drop the `gracefulStops` comparison in `executeTimetableInternal`: his train goes home.
     */
    @Test
    public void testAStopJustAfterReturnHomeOffersItRunsNothing() throws Exception
    {
        offerReturnHome();

        final Point before = railway().getLocomotiveLocation(train);
        final Layout rail = railway();
        final CountDownLatch held = new CountDownLatch(1);
        final CountDownLatch letGo = new CountDownLatch(1);

        PropertyChangeListener lit = lighting ->
        {
            if (!Boolean.TRUE.equals(lighting.getNewValue()) || held.getCount() == 0) return;

            new Thread(() ->
            {
                synchronized (rail)
                {
                    held.countDown();
                    Components.waitFor(() -> letGo.getCount() == 0, 3 * PATIENCE_MS);
                }
            }, "holds the railway").start();

            Components.waitFor(() -> held.getCount() == 0, PATIENCE_MS);
        };

        button("gracefulStop").addPropertyChangeListener("enabled", lit);

        String refused;

        try
        {
            SwingUtilities.invokeLater(ui::requestReturnToHome);

            assertTrue(Components.waitFor(() -> held.getCount() == 0, PATIENCE_MS),
                "precondition: Return to Home did not offer Graceful Stop");

            refused = stopRefusal();

            assertTrue(Components.waitFor(() -> !stopUnderWay(), PATIENCE_MS),
                "precondition: the stop's worker did not finish while the run waited");
        }
        finally
        {
            letGo.countDown();
            button("gracefulStop").removePropertyChangeListener("enabled", lit);
        }

        Components.waitFor(() -> !busy(), 3 * PATIENCE_MS);
        Components.settle();

        assertNull(refused, "the Graceful Stop Return to Home offered was refused");
        assertTrue(railway().getActiveLocomotives().isEmpty() && railway().getLocomotiveLocation(train) == before,
            "Graceful Stop was pressed once Return to Home offered it, and its run sent " + HIS_TRAIN + " all the same");
        assertTrue(button("startAutonomy").isEnabled() && !button("gracefulStop").isEnabled(),
            "the buttons did not come back after Return to Home ended on the stop");
    }

    /**
     * Start with the power gone off since the menu opened asks over the window to turn it on, and Cancel starts nothing.
     *
     * MUTATION: `ui` for `ui.dialogParent()` in `RunGates.refusedToSendATrain`, and it hangs off the main window.
     */
    @Test
    public void testStartWithThePowerOffAsksOverTheWindow() throws Exception
    {
        stands(mainA);

        for (Window window : bothWindows())
        {
            powerOn();

            JMenuItem start = startIn(window);

            model.stop();

            assertTrue(model.waitForPowerState(false, PATIENCE_MS), "precondition: the power did not go off");

            String on = I18n.t("layout.ui.optionTurnPowerOnAndProceed");
            String cancel = I18n.t("ui.cancel");

            Questions.assertAsked(Menus.choose(start, message -> Answering.press(cancel), 1).get(0), window,
                I18n.t("layout.ui.dialogPleaseConfirm"), I18n.t("autolayout.ui.confirmPowerOnToStart"),
                JOptionPane.QUESTION_MESSAGE, on, on, cancel);

            assertFalse(railway().isAutoRunning() || model.getPowerState(), "Cancel started, or turned the power on");
        }
    }

    /**
     * What follows the yes to the power stays over the window that asked: the word that the station did not confirm it,
     * and the pressed door's own refusal, an editor on its way since.
     *
     * MUTATION: in `RunGates.offerThePower`, press the door without `pressFromWindow`, and both hang off the main window.
     */
    @Test
    public void testWhatFollowsTheYesToThePowerIsOverTheWindow() throws Exception
    {
        stands(mainA);

        final String on = I18n.t("layout.ui.optionTurnPowerOnAndProceed");

        try
        {
            for (Window window : bothWindows())
            {
                for (boolean confirms : new boolean[] {false, true})
                {
                    MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
                    powerOn();
                    JMenuItem start = startIn(window);
                    model.stop();
                    assertTrue(model.waitForPowerState(false, PATIENCE_MS), "precondition: the power did not go off");
                    MarklinControlStation.DEBUG_SIMULATE_PACKETS = confirms;
                    model.setSentMessageObserver(sent -> MainWindow.setEditorOnItsWay(ui, confirms));

                    Questions.assertSaid(Menus.choose(start, message -> message.equals(I18n.t(
                        "autolayout.ui.confirmPowerOnToStart")) ? Answering.press(on) : null, 2).get(1), window,
                        I18n.t(confirms ? "autosetup.ui.menuEditorOpen" : "autolayout.ui.errorPowerNotConfirmed"));
                    assertFalse(railway().isAutoRunning(), "the refused start ran");

                    model.setSentMessageObserver(null);
                    MainWindow.setEditorOnItsWay(ui, false);
                }
            }
        }
        finally
        {
            model.setSentMessageObserver(null);
            MainWindow.setEditorOnItsWay(ui, false);
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
        }
    }

    /**
     * Start with no train to run says so over the window, from the worker it goes on to.
     *
     * MUTATION: `this` for `stillShowing(asked)` at that message in `startAutonomyActionPerformed`, and it hangs off the
     * main window.
     */
    @Test
    public void testStartWithNoTrainSaysSoOverTheWindow() throws Exception
    {
        stands(mainA);

        withNoTrainToRun(() ->
        {
            for (Window window : bothWindows())
            {
                Questions.assertSaid(messageFrom(startIn(window)), window,
                    I18n.t("autolayout.ui.infoPleaseAddLocomotivesToGraph"));

                assertTrue(Components.waitFor(() -> button("startAutonomy").isEnabled(), PATIENCE_MS),
                    "Start was not offered again");

                assertFalse(railway().isAutoRunning(), "autonomy started with no train to run");
            }
        });
    }

    /** With no locomotive picked to run, which Start asks for once it is under way; they are picked again after it. */
    private static void withNoTrainToRun(Components.Action claim) throws Exception
    {
        List<Locomotive> toRun = new ArrayList<>(railway().getLocomotivesToRun());

        try
        {
            railway().getLocomotivesToRun().clear();

            claim.run();
        }
        finally
        {
            railway().getLocomotivesToRun().addAll(toRun);
        }
    }

    /**
     * The window that pressed Start closes before the worker has its say: the message goes over the main window.
     *
     * MUTATION: `asked` for `stillShowing(asked)` at that message in `startAutonomyActionPerformed`, and it hangs off a
     * window that is not there.
     */
    @Test(priority = 5)
    public void testAPageClosedBeforeTheWorkerSpeaksGivesWayToTheMainWindow() throws Exception
    {
        stands(mainA);

        LayoutPopupWindow going = PageWindow.open(ui);

        try
        {
            withNoTrainToRun(() ->
            {
                JMenuItem start = startIn(going);

                try (Answering answering = Answering.start(message -> null))
                {
                    SwingUtilities.invokeLater(() ->
                    {
                        start.doClick(0);
                        going.setVisible(false);
                    });

                    Questions.assertSaid(Questions.onlyQuestion(answering, "nothing was said"), ui,
                        I18n.t("autolayout.ui.infoPleaseAddLocomotivesToGraph"));
                }
            });
        }
        finally
        {
            PageWindow.close(going);
        }
    }

    /**
     * An armed route makes Start ask over the window, from the worker; No starts nothing.
     *
     * MUTATION: `this` for `stillShowing(asked)` in `confirmOnEventThread`, and it hangs off the main window.
     */
    @Test
    public void testAnArmedRouteAsksOverTheWindow() throws Exception
    {
        stands(mainA);

        anEmptyRoute();

        ((MarklinRoute) model.getRoute(ROUTE)).enable();

        for (Window window : bothWindows())
        {
            Questions.assertAsked(startAnsweredNo(window), window, I18n.t("ui.dialogConfirm"),
                I18n.t("route.ui.confirmConditionalRoutesActiveProceed"), JOptionPane.PLAIN_MESSAGE, YES, YES, NO);

            assertTrue(Components.waitFor(() -> button("startAutonomy").isEnabled(), PATIENCE_MS),
                "Start was not offered again after No");

            assertFalse(railway().isAutoRunning(), "No started the run");
        }

        ((MarklinRoute) model.getRoute(ROUTE)).disable();
    }

    /** Makes ROUTE, which commands nothing. */
    private static void anEmptyRoute() throws Exception
    {
        assertTrue(model.newRoute(ROUTE, new ArrayList<>(), 0, Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: no route");
    }

    /**
     * Return to Home with autonomy busy since the menu opened says the trains are moving, over the window.
     *
     * MUTATION: `this.ui` for `asked` at that message in `requestReturnToHome`, and it hangs off the main window; or
     * describe `NO_HOMES` there instead of `LOCOMOTIVES_RUNNING`, and the message is wrong.
     */
    @Test
    public void testReturnHomeWhileBusySaysSoOverTheWindow() throws Exception
    {
        String said = I18n.f("autolayout.ui.errorReturnHomeTrainsMoving", I18n.t("ui.main.gracefulStop"));

        for (Window window : bothWindows())
        {
            offerReturnHome();

            JMenuItem home = returnHomeIn(window);

            takenUp(true);

            Answering.Question question = messageFrom(home);

            takenUp(false);

            Questions.assertSaid(question, window, said);
        }
    }

    /**
     * Return to Home with no plan to offer, the trains gone since the menu opened, says no train is placed over the
     * window, from the worker, and moves nothing.
     *
     * MUTATION: `this.ui` for `this.ui.stillShowing(asked)` at that message in `requestReturnToHome`, and it hangs off
     * the main window; or describe `NO_HOMES` there instead of the plan's outcome, and the message is wrong.
     */
    @Test
    public void testReturnHomeWithNoPlanSaysWhyOverTheWindow() throws Exception
    {
        String said = I18n.t("autolayout.ui.errorNoLocomotivesOnGraph");

        for (Window window : bothWindows())
        {
            offerReturnHome();

            JMenuItem home = returnHomeIn(window);

            takeEveryTrainOff();

            Answering.Question question = messageFrom(home);

            Questions.assertSaid(question, window, said);

            assertTrue(Components.waitFor(() -> !busy() && button("startAutonomy").isEnabled(), PATIENCE_MS),
                "the refused Return to Home did not give the buttons back");
        }
    }

    /**
     * Return to Home refused for trains each held on two points names them in German, three long names with spaces,
     * each whole on one of the popup's lines.
     *
     * MUTATION: in `ReturnHomeController.describeStagingPlan`, pass the names plain (`name -> name`); and this fails.
     */
    @Test
    public void testReturnHomeKeepsEachNameWholeOnALineInGerman() throws Exception
    {
        assertEachNameWholeInGerman("autolayout.ui.errorLocomotivePositionAmbiguous", false);
    }

    /**
     * And refused for those trains standing off any station, each homed on a free station: the "name (Heimat home)"
     * pairs, each name whole on a line, with the reason the log gives (OB-677).
     *
     * MUTATION: in `ReturnHomeController.namesWithHomes`, leave out `shown`, or the reason; and this fails.
     */
    @Test
    public void testReturnHomeKeepsEachNameWholeBesideItsHomeInGerman() throws Exception
    {
        assertEachNameWholeInGerman("autolayout.ui.errorCannotReachHome", true);
    }

    /** Return to Home's German refusal `key` for three long names, held on two points each, or homed out of reach. */
    private static void assertEachNameWholeInGerman(String key, boolean homed) throws Exception
    {
        final String[] names = {"AU Baureihe 103 137-6 Rheingold eins",
            "AU Baureihe 103 137-6 Rheingold zwei Fernverkehr", "AU Baureihe 103 137-6 Rheingold drei Nachtzug"};
        final Locale language = I18n.getLocale();
        final List<String> lines = new CopyOnWriteArrayList<>();

        final List<String> asked = new ArrayList<>();
        String sentence = null, why = null;

        offerReturnHome();
        JMenuItem home = returnHomeIn(ui);

        try
        {
            Components.run(() ->
            {
                // Homed: each stands off every station's square, so it cannot set out, homed where no home is yet
                List<Point> free = new ArrayList<>(), homes = new ArrayList<>();
                for (Point point : railway().getPoints())
                {
                    if (point.getCurrentLocomotive() == null && !(homed && railway().getPoints().stream()
                        .anyMatch(other -> other.isDestination() && other.isSamePlaceAs(point)))) free.add(point);
                    if (point.isDestination() && railway().getPoints().stream().noneMatch(other ->
                        other.isSamePlaceAs(point) && (other.getHomeLoc() != null || homes.contains(other))))
                    {
                        homes.add(point);
                    }
                }
                for (int i = 0; i < names.length; i++)
                {
                    Locomotive held = model.newMFXLocomotive(names[i], 0x3F40 + i);
                    Reflect.call(Point.class, free.get(homed ? i : 2 * i), "reserve", held);
                    if (homed) railway().setHomeLocomotive(homes.get(i).getName(), names[i]);
                    else Reflect.call(Point.class, free.get(2 * i + 1), "reserve", held);
                }
            });
            I18n.setLocale(Locale.GERMAN);
            sentence = I18n.t(key);
            why = I18n.t("autolayout.whyHomeStartNotAStation");
            try (Answering answering = Answering.start(m -> null).looking(dialog ->
            {
                for (JLabel line : Components.all(dialog, JLabel.class,
                    l -> "OptionPane.label".equals(l.getName()))) lines.add(line.getText().replace('\u00A0', ' '));
                for (JTextArea area : Components.all(dialog, JTextArea.class, null))
                {
                    lines.addAll(rowsOf(area));
                }
            }))
            {
                Mouse.choose(home);
                assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Return to Home said nothing");
                Questions.awaitAnswered();
                asked.addAll(answering.asked());
            }
        }
        finally
        {
            I18n.setLocale(language);
            Components.waitFor(() -> !busy(), PATIENCE_MS);
            Components.run(() ->
            {
                for (Point point : railway().getPoints())
                {
                    Locomotive at = point.getCurrentLocomotive();
                    if (at != null && Arrays.asList(names).contains(at.getName()))
                    {
                        railway().moveLocomotive(null, point.getName(), true);
                    }
                    Locomotive homedHere = point.getHomeLoc();
                    if (homedHere != null && Arrays.asList(names).contains(homedHere.getName()))
                    {
                        railway().setHomeLocomotive(point.getName(), null);
                    }
                }
                for (String name : names) model.deleteLoc(name);
            });
        }

        assertTrue(asked.size() == 1 && asked.get(0).startsWith(sentence.substring(0, sentence.indexOf("{0}"))),
            "precondition: not the German refusal " + key + ": " + asked);
        // Each with the reason the log has (OB-677)
        if (homed) assertEquals(asked.get(0).split(Pattern.quote(why.substring(why.indexOf("{0}") + 3)), -1)
            .length - 1, names.length, "the refusal does not say why for each train: " + asked.get(0));
        assertTrue(lines.size() > 1, "precondition: the refusal is one line, so nothing could be split: " + lines);
        for (String name : names) assertTrue(lines.stream().anyMatch(line -> line.contains(name)), "the German refusal"
            + " splits " + name + " across two lines: " + String.join(" | ", lines));
    }

    /** A text area's lines as it wraps them on screen, with plain spaces. */
    private static List<String> rowsOf(JTextArea area)
    {
        Map<Integer, String> rows = new TreeMap<>();

        try
        {
            for (int at = 0; at < area.getDocument().getLength(); at++)
            {
                rows.merge(area.modelToView(at).y, area.getText(at, 1).replace('\u00A0', ' '), String::concat);
            }
        }
        catch (BadLocationException e)
        {
            throw new IllegalStateException(e);
        }

        return new ArrayList<>(rows.values());
    }

    /**
     * Refused for ten trains with no route home, in German, Return to Home's popup keeps its OK on a 1080 screen at 125%:
     * the reasons scroll.
     *
     * MUTATION: in `ReturnHomeController.describeStagingPlan`, join `whys` into the sentence, and this fails.
     */
    @Test
    public void testReturnHomesReasonsForTenTrainsFitTheScreenInGerman() throws Exception
    {
        final Locale language = I18n.getLocale();
        final Map<Locomotive, List<String>> reasons = new LinkedHashMap<>();

        I18n.setLocale(Locale.GERMAN);

        try
        {
            for (int i = 0; i < 10; i++)
            {
                reasons.put(new MarklinLocomotive(null, 3 + i, Locomotive.decoderType.DCC,
                    "BR 103 137-" + i + " Rheingold (Heimat ParkingTrack" + i + ")"),
                    Collections.singletonList(I18n.f("autolayout.whyHomeNoRoute", "BottomMain" + i, "ParkingTrack" + i)));
            }

            Constructor<HomeStaging.Plan> made =
                HomeStaging.Plan.class.getDeclaredConstructor(
                    HomeStaging.Outcome.class, List.class, List.class, Map.class);
            made.setAccessible(true);
            Object plan = made.newInstance(HomeStaging.Outcome.IMPOSSIBLE, null,
                new ArrayList<>(reasons.keySet()), reasons);
            Object home = ui.returnHomeController();
            List<?> whys = Reflect.call(home.getClass(), home, "namesWithHomes", plan);

            assertEquals(whys.size(), 10, "precondition: not a reason for each train: " + whys);

            double height = Components.onTheEventThread(() ->
            {
                JDialog dialog = new JOptionPane(Reflect.<Object>call(home.getClass(), home, "describeStagingPlan", plan,
                    whys), JOptionPane.INFORMATION_MESSAGE).createDialog(ui, "x");
                dialog.pack();
                dialog.dispose();
                return dialog.getHeight() / (double) UIScale.getUserScaleFactor();
            });

            assertTrue(height <= 1080 / 1.25, "the popup is " + height + " px tall at 100%, so at 125% it passes a 1080 screen");
        }
        finally
        {
            I18n.setLocale(language);
        }
    }

    // ---------------------------------------------------------------- a hand send

    /** The first destination item of his train's menu, standing on this square, and the square it goes to. */
    private static JMenuItem aDestination(JPopupMenu menu, Predicate<Point> wanted)
    {
        for (List<Edge> path : railway().getPossiblePaths(train, true))
        {
            Point end = path.get(path.size() - 1).getEnd();

            String text = "-> " + session.getStationIndex().describe(end);

            if (wanted.test(end) && Menus.has(menu, text)) return Menus.item(menu, text);
        }

        throw new AssertionError("precondition: his train is offered no such destination");
    }

    private static boolean turnsThere(Point end)
    {
        return session.stations().mayTurnTiles().contains(session.getStationIndex().squareOf(end.getName()));
    }

    /**
     * A path the train is too long for, grown since the menu opened, is refused over the window with the reason it is
     * too long, and nothing is sent; also from a menu that opened while the railway was busy (FR-355).
     *
     * MUTATION: `this` for `asked` at that message in `sendATrainByHand`, and it hangs off the main window; or show
     * `RunGates.WAIT_FOR_THE_TRAINS` there in place of the path's reason, and the message is wrong.
     * MUTATION: drop `itemsPressFromWindow` in `DiagramAutonomyContextMenu.fillIn`, and it hangs off the main window.
     */
    @Test
    public void testAPathThatCannotBeTakenIsSaidOverTheWindow() throws Exception
    {
        Window[] windows = {ui, page, page};

        for (int i = 0; i < windows.length; i++)
        {
            Window window = windows[i];

            train.setTrainLength(0);

            stands(mainB);

            JPopupMenu menu = i < 2 ? menuOn(window, mainB) : MainWindow.withItsDestinations(Components.withTheMonitorHeld(
                railway(), () -> Mouse.rightClick(MainWindow.awaitTileIn(ui, window, mainB), 10000)));

            JMenuItem destination = aDestination(menu, end -> !turnsThere(end));

            List<Edge> path = null;

            for (List<Edge> each : railway().getPossiblePaths(train, true))
            {
                Point end = each.get(each.size() - 1).getEnd();

                if (path == null && ("-> " + session.getStationIndex().describe(end)).equals(destination.getText())) path = each;
            }

            train.setTrainLength(9999);

            String said = TrainFit.whyTooLongForThisRoute(path, train);

            assertNotNull(said, "precondition: a train 9999 long fits the path to " + destination.getText());

            Answering.Question question = messageFrom(destination);

            Questions.assertSaid(question, window, said);

            assertTrue(railway().getActiveLocomotives().isEmpty(), "the refused train was sent");
        }
    }

    /**
     * A destination taken since the menu opened: the railway refuses at dispatch, said over the window from the send's
     * own thread, with the reason (OB-785).
     *
     * MUTATION: `this` for `stillShowing(asked)` at that message in `sendATrainByHand`, and it hangs off the main window;
     * or another text for `refused`.
     */
    @Test
    public void testADispatchRefusedIsSaidOverTheWindow() throws Exception
    {
        for (Window window : bothWindows())
        {
            stands(mainB);

            final Point[] end = new Point[1];

            JMenuItem destination = aDestination(menuOn(window, mainB), each ->
            {
                if (turnsThere(each)) return false;

                end[0] = each;

                return true;
            });

            Locomotive other = model.getLocByName(model.getLocList().get(0).equals(HIS_TRAIN)
                ? model.getLocList().get(1) : model.getLocList().get(0));

            assertTrue(Components.onTheEventThread(() -> railway().moveLocomotive(other.getName(), end[0].getName(), false, true)),
                "precondition: nothing could stand on the destination");

            Answering.Question said = messageFrom(destination);

            // Not Layout.getLastError(): the window's own questions overwrite it
            Questions.assertSaid(said, window, Questions.ANY_MESSAGE);
            assertTrue(support.LogTap.says(said.message, "autolayout.errorEdgeOccupied")
                && String.valueOf(said.message).contains(end[0].getName()), "not the reason: " + said.message);

            Components.onTheEventThread(() -> railway().moveLocomotive(null, end[0].getName(), true));
        }
    }

    /** The reversal question's shape over a window. */
    private static void assertTheReversal(Answering.Question question, Window over, String end)
    {
        Questions.assertAsked(question, over, I18n.t("autolayout.ui.confirmManualReversalTitle"),
            I18n.f("autolayout.ui.confirmManualReversal", HIS_TRAIN, end), JOptionPane.QUESTION_MESSAGE, YES, YES, NO);
    }

    /**
     * The question whether to keep the direction asks over the window; and what comes up while it stands, a refresh or
     * an editor on its way or a route begun, refuses the send over the same window.
     *
     * MUTATION: `parent` for the `dialogParent()` line in `ManualReversalPrompt.ask`, or `this` for `over` in
     * `refusedForAnEditorOnItsWay`, and it hangs off the main window.
     */
    @Test
    public void testTheReversalQuestionAndWhatFollowsItAreOverTheWindow() throws Exception
    {
        TileKey post = named("BottomMainPost");

        train.setReversible(true);

        AtomicInteger refreshes = MainWindow.part(ui, "refreshesUnderWay");

        for (Window window : bothWindows())
        {
            stands(post);

            final Point[] end = new Point[1];

            JMenuItem destination = aDestination(menuOn(window, post), each ->
            {
                if (!turnsThere(each)) return false;

                end[0] = each;

                return true;
            });

            String refreshing = I18n.t("autosetup.ui.errorDiagramRefreshing");

            List<Answering.Question> asked = Menus.choose(destination, message ->
            {
                if (message.equals(refreshing)) return null;

                refreshes.incrementAndGet();

                return Answering.press(YES);
            }, 2);

            refreshes.decrementAndGet();

            assertTheReversal(asked.get(0), window, end[0].getName());

            Questions.assertSaid(asked.get(1), window, refreshing);

            assertTrue(railway().getActiveLocomotives().isEmpty(), "a refused send was sent");

            String editor = I18n.t("autosetup.ui.menuEditorOpen");

            destination = aDestination(menuOn(window, post), testAPageWindowsMenuAsksOverIt::turnsThere);

            asked = Menus.choose(destination, message ->
            {
                if (message.equals(editor)) return null;

                MainWindow.set(ui, "editorOnItsWay", true);

                return Answering.press(YES);
            }, 2);

            MainWindow.set(ui, "editorOnItsWay", false);

            Questions.assertSaid(asked.get(1), window, editor);

            String routeRuns = TrainControlUI.routeRunningRefusal(Collections.singletonList(ROUTE));

            anEmptyRoute();

            asked = Menus.choose(aDestination(menuOn(window, post), testAPageWindowsMenuAsksOverIt::turnsThere), message ->
            {
                if (message.equals(routeRuns)) return null;

                model.getRoute(ROUTE).setExecuting();

                return Answering.press(YES);
            }, 2);

            model.getRoute(ROUTE).stopExecuting();

            model.deleteRoute(ROUTE);

            Questions.assertSaid(asked.get(1), window, routeRuns);
        }
    }

    /**
     * Yes over the page's window sends the train.
     *
     * MUTATION: `parent` for the `dialogParent()` line in `ManualReversalPrompt.ask`, and it hangs off the main window.
     */
    @Test(priority = 6)
    public void testYesOverThePageWindowSendsTheTrain() throws Exception
    {
        TileKey post = named("BottomMainPost");

        train.setReversible(true);

        stands(post);

        JMenuItem destination = aDestination(menuOn(page, post), testAPageWindowsMenuAsksOverIt::turnsThere);

        assertSame(Menus.choose(destination, message -> Answering.press(YES), 1).get(0).owner, page,
            "the question is not the page's");

        assertTrue(Components.waitFor(() -> !railway().getActiveLocomotives().isEmpty()
            || railway().getLocomotiveLocation(train) != ui.stationCaptions().getAutonomyPointForTile(post), PATIENCE_MS),
            "Yes sent nothing");

        assertTrue(Components.waitFor(() -> railway().getActiveLocomotives().isEmpty(), 120000),
            "precondition: the train sent did not arrive");
    }

    // ---------------------------------------------------------------- what a placement asks

    /** A station that asks which side a train put down there arrived from. */
    private static TileKey aStationThatAsksTheSide()
    {
        for (TileKey square : session.stations().mayTurnTiles())
        {
            Point point = ui.stationCaptions().getAutonomyPointForTile(square);

            if (!square.getPage().equals(mainB.getPage()) || point == null || !point.isDestination()) continue;

            barredWere.putIfAbsent(square, new HashSet<>(session.stations().getBarredArrivals(square)));

            session.stations().setBarredArrivals(square, Collections.emptySet());

            if (ArrivalSidePrompt.wouldAsk(railway(), point, true, session.stations().unbarredArrivalSides(square))) return square;
        }

        throw new AssertionError("precondition: no station on this page asks which side a train arrived from");
    }

    private static List<String> sidesOffered(TileKey square)
    {
        List<String> labels = new ArrayList<>();

        Point point = ui.stationCaptions().getAutonomyPointForTile(square);

        for (String side : ArrivalSidePrompt.choicesFor(railway(), point, session.stations().unbarredArrivalSides(square)))
        {
            labels.add(ArrivalSidePrompt.labelFor(side));
        }

        return labels;
    }

    private static String[] asArray(List<String> list)
    {
        return list.toArray(new String[0]);
    }

    /**
     * Place asks which side the train arrived from, naming the square, over the window it was chosen in; closing the
     * question places nothing.
     *
     * MUTATION: `ui` for `ui.dialogParent()` at `forPlacement` in `DiagramTrainKeys.place`, and it hangs off the main window; or
     * ask with the title's words in `ArrivalSidePrompt.ask`, and the question is wrong.
     */
    @Test
    public void testPlaceAsksTheSideOverTheWindow() throws Exception
    {
        TileKey square = aStationThatAsksTheSide();

        List<String> sides = sidesOffered(square);

        String question = I18n.f("autolayout.ui.askArrivalSide", StationIndex
            .withoutArrivalSuffix(ui.stationCaptions().getAutonomyPointForTile(square).getName()));

        for (Window window : bothWindows())
        {
            try (Answering answering = Answering.start(message -> Answering.press(sides.get(0))))
            {
                Mouse.choose(placeIn(window, square));

                assertTrue(answering.awaitAsked(1, PATIENCE_MS), "Place asked nothing");

                Questions.assertAsked(answering.questions().get(0), window, I18n.t("autolayout.ui.askArrivalSideTitle"),
                    question, JOptionPane.QUESTION_MESSAGE, sides.get(0), asArray(sides));
            }

            assertTrue(Components.waitFor(() -> railway().getLocomotiveLocation(train) != null, PATIENCE_MS),
                "the answer placed nothing");

            takeHimOff();
        }
    }

    /** Points the pointer at the square in this window, and presses Control+V there. */
    private static void paste(Window window, TileKey square) throws Exception
    {
        Mouse.enter(MainWindow.awaitTileIn(ui, window, square));

        final Component on = window == ui ? MainWindow.part(ui, "KeyboardTab") : window;

        Keys.hear(on, KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK);
    }

    /**
     * Control+V over a square that is no station says so over the window it was pressed in.
     *
     * MUTATION: `ui` for `ui.dialogParent()` at that message in `DiagramTrainKeys.place`, and it hangs off the main
     * window.
     */
    @Test
    public void testPastingOffAStationIsSaidOverTheWindow() throws Exception
    {
        TileKey track = null;

        for (LayoutDiagramComponent each : model.getLayout(mainB.getPage()).getAll())
        {
            TileKey here = new TileKey(mainB.getPage(), each.getX(), each.getY());

            if ((each.getType() == LayoutDiagramComponent.componentType.STRAIGHT || each.isFeedback())
                && !session.getStore().isStation(here)
                && ui.stationCaptions().getAutonomyPointForTile(here) != null) track = here;
        }

        assertNotNull(track, "precondition: no square that autonomy knows and is no station");

        for (Window window : bothWindows())
        {
            try (Answering answering = Answering.start(message -> null))
            {
                paste(window, track);

                Questions.assertSaid(Questions.onlyQuestion(answering, "Control+V said nothing"), window,
                    I18n.t("autolayout.ui.errorTrainOnlyAtStation"));
            }

            Components.settle();
        }
    }

    /**
     * Control+V on a station trains may turn at asks the side and then the facing, both over the window it was pressed
     * in; dismissing the facing leaves the train off the square.
     *
     * MUTATION: `ui` for `ui.dialogParent()` at either prompt in `DiagramTrainKeys.place`, and it hangs off the main
     * window.
     */
    @Test
    public void testPasteAsksTheSideAndTheFacingOverTheWindow() throws Exception
    {
        TileKey square = aStationThatAsksTheSide();

        List<String> sides = sidesOffered(square);

        List<String> facings = new ArrayList<>();

        for (Side each : session.stations().facingsFor(square).values())
        {
            if (!facings.contains(FacingPrompt.labelFor(each))) facings.add(FacingPrompt.labelFor(each));
        }

        for (Window window : bothWindows())
        {
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                paste(window, square);

                assertTrue(answering.awaitAsked(2, PATIENCE_MS), "Control+V asked " + answering.asked());

                Answering.Question side = answering.questions().get(0);
                Answering.Question facing = answering.questions().get(1);

                Questions.assertAsked(side, window, I18n.t("autolayout.ui.askArrivalSideTitle"), side.message,
                    JOptionPane.QUESTION_MESSAGE, sides.get(0), asArray(sides));

                assertSame(facing.owner, window, "the facing question hangs off the wrong window");
                assertEquals(facing.title, I18n.t("autolayout.ui.askFacingTitle"), "the facing question's title changed");
                assertEquals(facing.type, JOptionPane.QUESTION_MESSAGE, "the facing question's type changed");
                assertEquals(new HashSet<>(facing.buttons), new HashSet<>(facings),
                    "the facing question's buttons changed");
            }

            assertTrue(Components.waitFor(() -> railway().getLocomotiveLocation(train) != null, PATIENCE_MS),
                "the answers placed nothing");

            takeHimOff();

            Components.settle();
        }
    }

    // ---------------------------------------------------------------- the tail question, on the diagram

    /** The small window of a tail question waiting on the diagram. */
    private static JDialog awaitThePick()
    {
        final String title = I18n.t("autolayout.ui.askArrivalSideTitle");

        final JDialog[] found = new JDialog[1];

        assertTrue(Components.waitFor(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (window instanceof JDialog && window.isShowing() && !((JDialog) window).isModal()
                    && title.equals(((JDialog) window).getTitle())) found[0] = (JDialog) window;
            }

            return found[0] != null;
        }, PATIENCE_MS), "the tail question did not go on the diagram");

        return found[0];
    }

    /** Places his train, five long, on the square from the south, from this window: a junction lies under its tail. */
    private static JDialog placeOnTunnel(Window window, TileKey tunnel)
    {
        train.setTrainLength(5);

        JMenuItem place = placeIn(window, tunnel);

        try (Answering answering = Answering.start(message -> Answering.press(ArrivalSidePrompt.labelFor("S"))))
        {
            Mouse.choose(place);

            return awaitThePick();
        }
    }

    /** A claim made on a square, from a page window of its page. */
    private interface OnTunnel
    {
        void run(TileKey tunnel, LayoutPopupWindow there) throws Exception;
    }

    /** With a page window of the square's page, which is closed and the page before put back afterward. */
    private static void onTunnelsPage(OnTunnel claim) throws Exception
    {
        TileKey tunnel = named("BottomMainPost");

        MainWindow.showThePageOf(ui, tunnel);

        LayoutPopupWindow there = PageWindow.open(ui);

        try
        {
            claim.run(tunnel, there);
        }
        finally
        {
            Questions.closeAll();
            PageWindow.close(there);
            MainWindow.showThePageOf(ui, mainB);
        }
    }

    private static void waitUntilGone(JDialog pick, String why)
    {
        assertTrue(Components.waitFor(() -> !pick.isShowing(), PATIENCE_MS), why);

        Components.settle();
    }

    private static void cancelThe(JDialog pick)
    {
        Components.press(Components.withText(pick, I18n.t("ui.cancel")));

        waitUntilGone(pick, "Cancel did not end the tail question");
    }

    private static void takeHimOff() throws Exception
    {
        Components.run(() -> railway().moveLocomotive(null, railway().getLocomotiveLocation(train).getName(), true));
    }

    /**
     * The tail question on the diagram hangs off the window of the door, at its top, and Cancel leaves the train placed.
     *
     * MUTATION: `ui` for `over` at the small window in `DiagramPick.arm`, and it hangs off the main window.
     */
    @Test
    public void testTheTailQuestionOnTheDiagramIsOverTheWindow() throws Exception
    {
        onTunnelsPage((tunnel, there) ->
        {
            for (Window window : new Window[] {ui, there})
            {
                JDialog pick = placeOnTunnel(window, tunnel);

                assertSame(pick.getOwner(), window, "the tail question hangs off the wrong window");

                assertEquals(pick.getY(), window.getY() + 60, "the tail question is not at the top of its window");

                cancelThe(pick);

                assertNotNull(railway().getLocomotiveLocation(train), "Cancel took the train off");

                takeHimOff();
            }
        });
    }

    /**
     * With a sensor on another page, the tail question is the list, over the window of the door; Cancel leaves the train
     * placed.
     *
     * MUTATION: `parent` for `dialogParent()` at `over` in `askAfterPlacement`, and it hangs off the main window.
     */
    @Test
    public void testTheTailQuestionAsAListIsOverTheWindow() throws Exception
    {
        onTunnelsPage((tunnel, there) ->
        {
            train.setTrainLength(30);

            for (Window window : new Window[] {ui, there})
            {
                Answering.Question list = Menus.choose(placeIn(window, tunnel), message -> Answering.pressAt(1), 1).get(0);

                Questions.assertAsked(list, window, I18n.t("autolayout.ui.askArrivalSideTitle"), Questions.ANY_MESSAGE,
                    JOptionPane.QUESTION_MESSAGE, I18n.t("ui.ok"), I18n.t("ui.ok"), I18n.t("ui.cancel"));

                assertNotNull(railway().getLocomotiveLocation(train), "Cancel took the train off");

                takeHimOff();
            }
        });
    }

    private static void assertTheTidyingIsReportedOver(Answering answering, Window over)
    {
        assertTrue(Components.waitFor(() -> answering.questions().stream()
            .anyMatch(each -> I18n.t("autosetup.ui.titleSetupTidied").equals(each.title)), PATIENCE_MS),
            "no report of what the save tidied: " + answering.asked());

        for (Answering.Question each : answering.questions())
        {
            assertSame(each.owner, over, "\"" + each.message + "\" hangs off the wrong window");
        }
    }

    /**
     * What the save before the tail question tidied is reported after it, over the window of the door: the wait in between
     * hands the window back.
     *
     * MUTATION: `askedFrom = null` for `askedFrom = before` in `pressFromWindow`, and it hangs off the main window.
     */
    @Test
    public void testAReportAfterTheTailQuestionIsOverTheWindow() throws Exception
    {
        onTunnelsPage((tunnel, there) ->
        {
            session.lengths().setTileLength(new TileKey(tunnel.getPage(), 900, 900), 5);

            JDialog pick = placeOnTunnel(there, tunnel);

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                cancelThe(pick);

                assertTheTidyingIsReportedOver(answering, there);
            }

            takeHimOff();
        });
    }

    /**
     * A click on a lit sensor in the page's window answers it, and the train has that road.
     *
     * MUTATION: `ui` for `over` at the small window in `DiagramPick.arm`, and it hangs off the main window.
     */
    @Test
    public void testAClickInThePageAnswersTheTailQuestion() throws Exception
    {
        onTunnelsPage((tunnel, there) ->
        {
            JDialog pick = placeOnTunnel(there, tunnel);

            assertSame(pick.getOwner(), there, "the tail question hangs off the wrong window");

            Point at = railway().getLocomotiveLocation(train);

            TailCrossedPrompt.Choice pre = null;

            for (TailCrossedPrompt.Choice each : TailCrossedPrompt.choicesFor(railway(), at, "S", 5, null))
            {
                if (each.isReached()) pre = each;
            }

            assertNotNull(pre, "precondition: no sensor is offered");

            Mouse.click(MainWindow.awaitTileIn(ui, there, session.getStationIndex().squareOf(pre.getFarthest())));

            waitUntilGone(pick, "the click did not answer the tail question");

            assertEquals(railway().getLocomotiveLocation(train).getArrivedAlong(), pre.getRoad(),
                "the train does not have the road clicked");
        });
    }

    /**
     * With the main window minimized the tail question still shows, over the page.
     *
     * MUTATION: `ui` for `over` at the small window in `DiagramPick.arm`, and it is hidden with the main window.
     */
    @Test
    public void testWithTheMainWindowMinimizedTheTailQuestionShowsOverThePage() throws Exception
    {
        onTunnelsPage((tunnel, there) ->
        {
            PageWindow.minimize(ui, true);

            JDialog pick = placeOnTunnel(there, tunnel);

            assertSame(pick.getOwner(), there, "the tail question hangs off the wrong window");
            assertTrue(pick.getX() > -10000, "the tail question stands off the screen, by the minimized main window");

            cancelThe(pick);
        });
    }

    /**
     * The window that closes under the question takes it with it, as no answer: the door ends, the train stays placed,
     * and the next placement can ask.
     *
     * MUTATION: drop `isShowing` from `DiagramPick.stillAsks`, and the door waits for an answer that cannot come.
     */
    @Test
    public void testAPageThatClosesEndsTheTailQuestion() throws Exception
    {
        onTunnelsPage((tunnel, there) ->
        {
            JDialog pick = placeOnTunnel(there, tunnel);

            SwingUtilities.invokeLater(() -> there.setVisible(false));

            waitUntilGone(pick, "the tail question outlived its window");

            assertNotNull(railway().getLocomotiveLocation(train), "the train did not stay placed");

            takeHimOff();

            JDialog next = placeOnTunnel(ui, tunnel);

            assertSame(next.getOwner(), ui, "the next question hangs off the wrong window");

            cancelThe(next);
        });
    }

    /**
     * While the question waits no door is asking: Graceful Stop's item on the main window's menu says its message over
     * the main window, though the door that waits is the page's.
     *
     * MUTATION: `loop.enter()` without `pressFromWindow(null, ...)` in `DiagramPick.ask`, and it hangs off the page.
     */
    @Test
    public void testADoorOfTheMainWindowWhileItWaitsAsksOverTheMainWindow() throws Exception
    {
        onTunnelsPage((tunnel, there) ->
        {
            JDialog pick = placeOnTunnel(there, tunnel);

            takenUp(true);
            stopAsked(true);

            Components.run(() -> button("gracefulStop").setEnabled(false));

            try (Answering answering = Answering.start(message -> null))
            {
                Mouse.choose(gracefulStopIn(ui, tunnel));

                Questions.assertSaid(Questions.onlyQuestion(answering, "the stop said nothing"), ui,
                    I18n.t("autolayout.errorStopRequestAlreadyIssuedWaitForTrains"));
            }

            takenUp(false);

            cancelThe(pick);
        });
    }

    // ---------------------------------------------------------------- the setup report

    /**
     * A placement's save that tidies a setting on a square that has gone reports it over the window of the door.
     *
     * MUTATION: `ui` for `ui.dialogParent()` at `AutonomyReport.show` in `DiagramTrainKeys.remembered`, and it hangs off the main window.
     */
    @Test
    public void testTheSetupReportIsOverTheWindow() throws Exception
    {
        for (Window window : bothWindows())
        {
            session.lengths().setTileLength(new TileKey(mainB.getPage(), 900, 900), 5);

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                Mouse.choose(placeIn(window, mainA));

                assertTheTidyingIsReportedOver(answering, window);
            }

            Components.settle();

            takeHimOff();
        }
    }
}
