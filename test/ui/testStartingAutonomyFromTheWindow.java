package ui;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Keys;
import support.Reflect;
import support.Settle;
import support.Teardown;

/**
 * Start Autonomous Operation and its stops, pressed as the user presses them, and what each leaves (FR-136 Phase 6).
 *
 * The button's worker has refusals of its own after the gate: a route armed to run on a sensor (asked), no train to run,
 * and a railway made invalid since it was loaded.  Each answer, and each refusal, leaves autonomy stopped with Start
 * offered again.  A run that does start is simulated, so its trains move, and is stopped gracefully - from the button and
 * from the track diagram's right-click menu - until the railway says it is idle, with no track held.
 *
 * ON THE FROZEN RAILWAY, never `cs2_sample_layout` (OB-111).
 *
 * @author Adam
 */
public class testStartingAutonomyFromTheWindow
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static org.json.JSONObject asOpened;

    /** The route a claim arms, deleted after it. */
    private static final String ARMED = "FR-136 armed route";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the window needs a display");

        support.FrozenEditor frozen = support.FrozenEditor.window("live-snapshot");

        sandbox = frozen.sandbox;
        model = frozen.model;
        ui = frozen.ui;

        session = ui.getAutonomySession();

        if (session == null || session.getStore().getActiveConfiguration() == null)
        {
            throw new SkipException("no autonomy configuration, so there is nothing to start");
        }

        asOpened = Components.onTheEventThread(() -> session.edits().snapshotSetup());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null && model.hasAutoLayout()) Settle.gracefully(model.getAutoLayout(), Settle.PATIENCE_MS);
        }
        finally
        {
            Teardown.close(sandbox, model, ui);
        }
    }

    /** The setup as it opened and the railway built from it, simulated, with Start offered. */
    @BeforeMethod
    public void atRest() throws Exception
    {
        if (asOpened == null) throw new SkipException("the class did not set up");

        Components.onTheEventThread(() ->
        {
            session.edits().restoreSetup(asOpened);

            ui.rebuildRunningLayoutFromSetup(false, new java.util.LinkedHashSet<>(
                session.trains().placementsAutonomyWillWrite().values()));

            return null;
        });

        Components.settle();

        Settle.simulate(model.getAutoLayout());

        assertTrue(Settle.until(() -> start().isEnabled(), 30000), "precondition: Start is not offered at rest: "
            + start().getToolTipText());
    }

    @AfterMethod(alwaysRun = true)
    public void stopAndTidy() throws Exception
    {
        if (model.hasAutoLayout()) Settle.gracefully(model.getAutoLayout(), Settle.PATIENCE_MS);

        // The next test's `atRest` asserts Start is offered
        if (model.getRoute(ARMED) != null) model.deleteRoute(ARMED);
    }

    /**
     * A route armed to run on a sensor makes Start ask first; No starts nothing, and Start is offered again.
     *
     * MUTATION: read the No as a Yes, and the trains start.
     *
     * First of the class: once answered Yes, the window does not ask again.
     */
    @Test(priority = -2)
    public void testAnArmedRouteAnsweredNoStartsNothing() throws Exception
    {
        arm();

        List<String> asked = press(start(), message -> Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1])), 1);

        assertEquals(asked, java.util.Collections.singletonList(I18n.t("route.ui.confirmConditionalRoutesActiveProceed")),
            "Start did not ask about the armed route, or asked more");

        assertTrue(Settle.until(() -> start().isEnabled(), 30000), "Start is not offered again after No");

        assertFalse(model.getAutoLayout().isAutoRunning(), "autonomy started after No");

        assertFalse(gracefulStop().isEnabled(), "Graceful Stop is offered after No, with nothing running");
    }

    /**
     * The same question answered Yes starts the run: autonomy runs, a train sets off, and Graceful Stop is offered in
     * Start's place.
     *
     * MUTATION: have the Yes return as No does, and nothing starts.
     */
    @Test(priority = -1)
    public void testAnArmedRouteAnsweredYesStartsTheRun() throws Exception
    {
        arm();

        press(start(), message -> Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0])), 1);

        Layout layout = model.getAutoLayout();

        assertTrue(Settle.until(() -> layout.isAutoRunning(), 30000), "autonomy did not start after Yes");

        assertTrue(Settle.until(() -> !layout.getActiveLocomotives().isEmpty(), Settle.PATIENCE_MS),
            "autonomy started and no train set off");

        assertTrue(Settle.until(() -> gracefulStop().isEnabled() && !start().isEnabled(), 30000), "Graceful Stop is not"
            + " offered in Start's place while the run goes");
    }

    /**
     * Start with no train on the railway says so, starts nothing, and is offered again.
     *
     * MUTATION: drop the return after the sentence, and this fails.
     */
    @Test
    public void testStartWithNoTrainSaysSo() throws Exception
    {
        model.getAutoLayout().getLocomotivesToRun().clear();

        List<String> asked = press(start(), message -> null, 1);

        assertTrue(Settle.until(() -> start().isEnabled(), 30000), "Start is not offered again");

        assertEquals(said(asked), java.util.Collections.singletonList(I18n.t("autolayout.ui.infoPleaseAddLocomotivesToGraph")),
            "Start with no train to run did not say so, or said more");

        assertFalse(model.getAutoLayout().isAutoRunning(), "autonomy started with no train to run");
    }

    /**
     * Start with no locomotive in the database at all says to add some first, as there is none to place (D536).
     *
     * MUTATION: always say `infoPleaseAddLocomotivesToGraph` in `startAutonomyActionPerformed`, and this fails.
     */
    @Test
    public void testStartWithAnEmptyDatabaseSaysToAddLocomotives() throws Exception
    {
        support.AskingWindows.withOnlyTheseLocomotives(model, java.util.Collections.<String>emptyList(), () ->
        {
            model.getAutoLayout().getLocomotivesToRun().clear();

            assertEquals(said(press(start(), message -> null, 1)), java.util.Collections.singletonList(
                I18n.t("error.noLocs")), "Start with an empty database did not say so, or said more");

            assertTrue(Settle.until(() -> start().isEnabled(), 30000), "Start is not offered again");
        });
    }

    /**
     * Start on a railway made invalid since it was loaded says to load it again, and starts nothing.
     *
     * MUTATION: drop the sentence, and this fails.
     */
    @Test
    public void testStartOnAnInvalidRailwaySaysToLoadItAgain() throws Exception
    {
        model.getAutoLayout().invalidate();

        List<String> asked = press(start(), message -> null, 1);

        assertTrue(Settle.until(() -> start().isEnabled(), 30000), "Start is not offered again");

        assertEquals(said(asked), java.util.Collections.singletonList(
            I18n.f("autolayout.ui.errorLayoutStateInvalidRevalidateJson", I18n.t("autolayout.noReasonRecorded"))), "Start on"
            + " an invalid railway did not say so, or said more");

        assertFalse(model.getAutoLayout().isAutoRunning(), "autonomy started on an invalid railway");
    }

    /** A setting the loader refuses, and the reason it gives. */
    @DataProvider
    public static Object[][] refusedSettings()
    {
        return new Object[][] {{"minDelay", 100000, "autolayout.errorMinDelayRange"},
            {"defaultLocSpeed", 0, "autolayout.errorDefaultLocSpeedRange"},
            {"maxLatency", "soon", "autolayout.errorMaxLatencyInvalid"}};
    }

    /**
     * A saved setup with a value the loader refuses loads as a railway without trains: Start, Return Home and Execute
     * Timetable say the value is why, not that trains (OB-680) or entries (OB-773) are missing.
     *
     * MUTATION: ask for trains before validity in `startAutonomyActionPerformed`, or for entries in
     * `executeTimetableActionPerformed`; leave the reason's "Auto layout error:"
     * in `ReturnHomeController.whyTheRailwayIsInvalid`; or drop the validity check of its `refreshReturnHomeButton`.
     */
    @Test(dataProvider = "refusedSettings")
    public void testARefusedSetupSaysWhichValueIsWrong(String setting, Object value, String reason) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            session.fold().setGlobal(setting, value);
            ui.getAutonomyViewerPanel().load(ui.getActiveDiagramConfiguration(), false, false);

            return null;
        });
        Components.settle();

        assertFalse(model.getAutoLayout().isValid(), "precondition: the loader takes " + setting + " " + value);

        String why = I18n.f("autolayout.ui.errorLayoutStateInvalidRevalidateJson",
            I18n.t(reason).replace(I18n.f("autolayout.errorGenericWithMessage", ""), ""));

        assertEquals(said(press(start(), message -> null, 1)), java.util.Collections.singletonList(why),
            "Start over a refused " + setting + " did not say so, or said more");
        assertTrue(Settle.until(() -> start().isEnabled(), 30000), "Start is not offered again");

        JButton execute = field("executeTimetable");
        assertEquals(said(press(execute, message -> null, 1)), java.util.Collections.singletonList(why),
            "Execute Timetable over a refused " + setting + " did not say so, or said more");
        assertTrue(Settle.until(() -> execute.isEnabled(), 30000), "Execute Timetable is not offered again");

        assertTrue((Boolean) Reflect.method(TrainControlUI.class, "awaitReturnHomeTriage", long.class).invoke(ui, 30000L),
            "precondition: the Return Home triage did not settle");
        Components.settle();

        List<String> log = logged(() -> control(KeyEvent.VK_H, message -> null));
        assertTrue(log.contains(why), "Control+H over a refused " + setting + " did not say so: " + log);
    }

    /**
     * A setup with many errors, each quoting long data without a space, gives a message of a readable size: three
     * reasons, each with its start and its end, and how many more the log has.
     *
     * MUTATION: in `ReturnHomeController.whyTheRailwayIsInvalid`, join every reason, or leave a long one whole; or
     * leave out the places to break in its `tip`.
     */
    @Test
    public void testManyErrorsAreAMessageThatFitsTheScreen() throws Exception
    {
        String data = String.join("", java.util.Collections.nCopies(400, "{\"a\":1},"))
            + String.join("", java.util.Collections.nCopies(400, "a_b/9"));

        for (int i = 1; i <= 50; i++) model.getAutoLayout().invalidate("Point " + i + " " + data + " wrong " + i);

        java.awt.Dimension[] size = new java.awt.Dimension[1];
        List<String> asked;

        try (Answering answering = Answering.start(message -> null).looking(dialog -> size[0] = dialog.getSize()))
        {
            Components.press(start());
            assertTrue(answering.awaitAsked(1, 30000), "Start said nothing");
            Components.settle();
            asked = answering.asked();
        }

        int tooltip = Components.onTheEventThread(() ->
        {
            Reflect.method(home().getClass(), "refreshReturnHomeButton").invoke(home());
            javax.swing.JToolTip tip = ((JButton) field("returnHomeButton")).createToolTip();
            tip.setTipText(((JButton) field("returnHomeButton")).getToolTipText());
            return tip.getPreferredSize().width;
        });

        System.out.println("The message for 50 errors: " + size[0] + ", Return Home's tooltip " + tooltip + " wide");
        assertTrue(tooltip <= 700, "Return Home's tooltip is " + tooltip + " pixels wide");
        assertTrue(size[0].width <= 700 && size[0].height <= 600, "the message is " + size[0]);
        for (int i = 1; i <= 3; i++) assertTrue(asked.get(0).contains("Point " + i + " {") && asked.get(0).contains(" wrong " + i),
            "reason " + i + " is not told apart: " + asked);
        assertTrue(!asked.get(0).contains("Point 4 ") && asked.get(0).endsWith(I18n.f("autolayout.ui.moreErrorsInTheLog", 47)),
            "the rest is not counted: " + asked);
    }

    /**
     * A program that makes the railway invalid at rest: Return Home, still offered, says the reason when pressed and
     * grays; and an answer worked out before does not offer it again.
     *
     * MUTATION: drop the validity check of `ReturnHomeController.requestReturnToHome`, or that of
     * `paintReturnHomeFromTheAnswer`.
     */
    @Test
    public void testReturnHomeOnARailwayMadeInvalidAtRestSaysWhy() throws Exception
    {
        final JButton button = field("returnHomeButton");
        final Object home = home();

        offerReturnHome();
        model.getAutoLayout().invalidate("a program said so");

        assertEquals(said(press(button, message -> null, 1)), java.util.Collections.singletonList(
            I18n.f("autolayout.ui.errorLayoutStateInvalidRevalidateJson", "a program said so")), "Return Home, pressed");
        assertFalse(button.isEnabled(), "Return Home is still offered");

        atRest();
        Components.onTheEventThread(() ->
        {
            Reflect.set(home.getClass(), home, "returnHomeTriage", null);
            model.getAutoLayout().invalidate("a program said so");
            Reflect.method(home.getClass(), "paintReturnHomeFromTheAnswer", Layout.class).invoke(home, model.getAutoLayout());

            return null;
        });

        assertFalse(button.isEnabled(), "an answer from before offers Return Home again");
        assertTrue(button.getToolTipText().contains("a program said so"), "no reason: " + button.getToolTipText());
    }

    /**
     * Start, then Graceful Stop: every train finishes its journey and the railway comes to rest with no track held, and
     * Start is offered again.  The press is recorded on the run's state, which Return Home's worker reads.
     *
     * MUTATION: have Graceful Stop's worker skip `stopGracefully`, and the run never comes to rest.
     */
    @Test
    public void testGracefulStopLetsTheRunComeToRest() throws Exception
    {
        Layout layout = startTheRun(() -> press(start(), message -> null));

        press(gracefulStop(), message -> null);

        assertTrue(Reflect.run(ui).stopRequested(), "Graceful Stop's press is not on the run's state");

        assertRestsWithNothingHeld(layout, "Graceful Stop");
    }

    /**
     * A run Start began and a program stopped with `Layout.stopEveryTrainWhereItIs` gives the run buttons back as
     * Graceful Stop does: Start offered, Graceful Stop grayed (D420).
     *
     * MUTATION: in `startAutonomyActionPerformed`, drop `waitWhileItRuns(starting);` after `runLocomotives(claim)`.
     */
    @Test
    public void testARunAProgramStopsGivesTheRunButtonsBack() throws Exception
    {
        Layout layout = startTheRun(() -> press(start(), message -> null));

        layout.stopEveryTrainWhereItIs();

        assertRestsWithNothingHeld(layout, "a program's stopEveryTrainWhereItIs");
        assertTrue(Settle.until(() -> !gracefulStop().isEnabled(), 5000), "Graceful Stop is still offered after a"
            + " program stopped the run");
    }

    /**
     * A program that stops Start's run and starts its own at once keeps the run buttons for its run, and gets them back
     * when it stops that run too: Start's end waits out a run begun on its railway meanwhile (D420).
     *
     * MUTATION: in `TrainControlUI.giveBackOnceItRests`, give the buttons back without `!isAutonomyBusy()`; or set
     * `again[0]` to false, so a run begun meanwhile is not waited out.
     */
    @Test
    public void testAProgramsRunJustAfterItsStopHoldsTheRunButtonsTillItEnds() throws Exception
    {
        Layout layout = startTheRun(() -> press(start(), message -> null));
        final CountDownLatch release = new CountDownLatch(1);

        // The event thread held, so Start's end lands after the program's run has claimed the railway
        holdTheEventThread(release);

        try
        {
            stopsStartsRun(layout);
            layout.runLocomotives();
            assertTrue(layout.isAutoRunning(), "precondition: the program's run did not start");
        }
        finally
        {
            release.countDown();
        }

        Components.settle();
        assertEquals(Components.onTheEventThread(() -> java.util.Arrays.asList(start().isEnabled(),
            gracefulStop().isEnabled())), java.util.Arrays.asList(false, true), "Start's end gave the run buttons back"
            + " over the program's run (Start, Graceful Stop)");

        try
        {
            layout.stopEveryTrainWhereItIs();
            assertTrue(Settle.idle(layout, Settle.PATIENCE_MS), "precondition: the program's run did not stop");
            assertTheRunButtonsComeBack("once the program stopped its own run too");
        }
        finally
        {
            restsAfter(layout, "the program's stop of its own run");
        }
    }

    /**
     * A program that stops Start's run and asks Return Home at once, whose flow then claims nothing (its gate fails),
     * gets the run buttons back: Start's end waits out the planning on its railway too (D420).
     *
     * MUTATION: in `TrainControlUI.giveBackOnceItRests`, drop `|| this.stagingFlowActive`.
     */
    @Test
    public void testAProgramsReturnHomeThatRunsNothingJustAfterItsStopEndsAtRest() throws Exception
    {
        Layout layout = startTheRun(() -> press(start(), message -> null));
        final CountDownLatch release = new CountDownLatch(1);
        final Edge rail = layout.getEdges().stream().filter(edge -> edge.getEnd() != null && edge.getEnd()
            .isDestination() && edge.getEnd().isActive()).findFirst().orElse(null);
        final String key = I18n.t("autolayout.warnAtomicRoutesKeptOn");
        final java.util.concurrent.atomic.AtomicBoolean failed = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.logging.Logger logger = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());
        final java.util.logging.Handler failing = support.LogTap.failingAt(key.substring(0, key.indexOf("{0}")), failed);

        assertNotNull(rail, "precondition: no rail of his railway reaches a station");

        // The event thread held, so Start's end is asked while Return Home plans
        holdTheEventThread(release);

        logger.addHandler(failing);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            try
            {
                stopsStartsRun(layout);
                rail.setLength(0);
                layout.setAtomicRoutes(false);
                ui.requestReturnToHome();
            }
            finally
            {
                release.countDown();
            }

            assertTrue(Settle.until(failed::get, 60000), "precondition: Return Home's gate did not fail: "
                + answering.asked());
            assertTrue(Settle.until(() -> !ui.isAutonomyBusy() && !layout.isRunning(), 30000), "precondition: Return"
                + " Home's flow did not end");
            assertTheRunButtonsComeBack("with nothing running after a program's Return Home that claimed nothing");
        }
        finally
        {
            logger.removeHandler(failing);
            restsAfter(layout, "Return Home's refused flow");
        }
    }

    /** Start offered and Graceful Stop grayed, waited for. */
    private static void assertTheRunButtonsComeBack(String when)
    {
        Settle.until(() -> start().isEnabled() && !gracefulStop().isEnabled(), 10000);
        assertEquals(Components.onTheEventThread(() -> java.util.Arrays.asList(start().isEnabled(),
            gracefulStop().isEnabled())), java.util.Arrays.asList(true, false), "the run buttons " + when + " (Start,"
            + " Graceful Stop)");
    }

    /** Graceful Stop if it is still offered, then the railway at rest with nothing held. */
    private static void restsAfter(Layout layout, String how) throws Exception
    {
        if (Components.onTheEventThread(() -> gracefulStop().isEnabled())) press(gracefulStop(), message -> null);
        assertRestsWithNothingHeld(layout, how);
    }

    /** Holds the event thread until `release`, so what is posted meanwhile runs after it. */
    private static void holdTheEventThread(CountDownLatch release)
    {
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            try
            {
                release.await(30, java.util.concurrent.TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** A program's stop of Start's run, waited for until Start's thread no longer waits for the run. */
    private static void stopsStartsRun(Layout layout)
    {
        layout.stopEveryTrainWhereItIs();
        assertTrue(Settle.until(() -> !layout.isRunning() && noRunIsWaitedOut(), 20000),
            "precondition: Start's run did not end");
    }

    /**
     * Stop Using Autonomy answered Yes during Start's run offers no Start once the run has ended: nothing is loaded
     * (D420).
     *
     * MUTATION: in `TrainControlUI.giveBackOnceItRests`, give the buttons back without `loaded &&`.
     */
    @Test
    public void testStopUsingAutonomyDuringStartsRunOffersNoStart() throws Exception
    {
        startTheRun(() -> press(start(), message -> null));

        try
        {
            stopUsingAutonomy();
            assertTrue(Settle.until(() -> noRunIsWaitedOut(), 20000), "precondition: Start's run did not end");
            Components.settle();

            assertFalse(Components.onTheEventThread(() -> start().isEnabled()), "Start is offered after Stop Using"
                + " Autonomy, with nothing loaded");
        }
        finally
        {
            if (ui.getActiveDiagramConfiguration() == null) loadAgain();
            session = ui.getAutonomySession();
        }
    }

    /**
     * The track diagram's right-click menu starts the run, and its Gracefully Stop Autonomy brings it to rest.
     *
     * MUTATION: have the menu's Gracefully Stop Autonomy do nothing, and the run never comes to rest.
     */
    @Test
    public void testTheDiagramsMenuStartsAndStopsTheRun() throws Exception
    {
        runAndStopFromTheDiagram();
    }

    /**
     * Once Gracefully Stop Autonomy from the diagram's menu has brought every train in, a station's menu is the menu at
     * rest in every group, not half of it (OB-449): Start live, the train's Remove and Autonomy Setup.
     *
     * MUTATION: leave Graceful Stop offered once pressed (drop `this.gracefulStop.setEnabled(false)` in
     * `gracefulStopActionPerformed`), and the menu keeps Start live but loses Remove and Autonomy Setup.
     */
    @Test
    public void testAfterAGracefulStopTheDiagramsMenuIsAtRest() throws Exception
    {
        Layout layout = runAndStopFromTheDiagram();

        // Where a train stands now, on the railway: the run has moved them
        TileKey standing = null;

        for (Point each : layout.getPoints())
        {
            if (standing == null && each.getCurrentLocomotive() != null && each.isDestination())
            {
                standing = session.getStationIndex().squareOf(each);
            }
        }

        assertNotNull(standing, "precondition: no train stands at a station after the run");

        java.util.List<String> live = new ArrayList<>();

        for (AbstractButton item : Components.all(diagramItem(standing, I18n.t("autosetup.ui.menuStationSettings"))
            .getParent(), AbstractButton.class, b -> b.isEnabled())) live.add(item.getText());

        String remove = I18n.f("layout.ui.menuRemoveLocomotive", "#").split("#")[0];

        assertTrue(live.containsAll(java.util.Arrays.asList(I18n.t("autosetup.ui.menuAutonomySetup"),
            I18n.t("autolayout.ui.menuSimulateAutonomy"))) && live.stream().anyMatch(text -> text.startsWith(remove)),
            "after the trains came in, the menu on " + standing + " is not the menu at rest: " + live);
    }

    // ---------------------------------------------------------------- Force End Autonomy (FR-330)

    /**
     * Force End Autonomy is in the Autonomy menu only while a run is on: absent at rest, the menu's last item and in
     * the red of Delete Route once Start runs, and gone again once Graceful Stop has brought the run to rest.
     *
     * MUTATION: drop `if (!ui.isAutonomyBusy()) return;` in `AutonomyMenu.rebuild`, and the item shows at rest.
     */
    @Test
    public void testForceEndIsOfferedOnlyWhileARunIsOn() throws Exception
    {
        assertEquals(forceEnd(), null, "Force End Autonomy is offered with no run on");

        Layout layout = startTheRun(() -> press(start(), message -> null));

        javax.swing.JMenuItem item = forceEnd();

        assertNotNull(item, "Force End Autonomy is not offered while the run is on");

        assertEquals(item.getForeground(), java.awt.Color.RED, "Force End Autonomy is not the other red items' red");

        press(gracefulStop(), message -> null);

        assertRestsWithNothingHeld(layout, "Graceful Stop");

        assertEquals(forceEnd(), null, "Force End Autonomy is still offered after Graceful Stop ended the run");
    }

    /**
     * While the run is on, Force End Autonomy is offered with the track power on, with no tooltip (OB-583), and with the
     * power off.
     *
     * MUTATION: in `AutonomyMenu.rebuild`, `end.setEnabled(!ui.getModel().getPowerState())`, and the item is grayed
     * with the power on.
     */
    @Test
    public void testForceEndIsLiveWhileThePowerIsOn() throws Exception
    {
        startTheRun(() -> press(start(), message -> null));

        javax.swing.JMenuItem item = forceEnd();

        assertTrue(item.isEnabled(), "Force End Autonomy is grayed with the track power on");

        assertEquals(item.getToolTipText(), null, "Force End Autonomy has a tooltip with the track power on");

        power(false);

        try
        {
            assertTrue(forceEnd().isEnabled(), "Force End Autonomy is grayed with the track power off");
        }
        finally
        {
            power(true);
        }
    }

    /**
     * MT-1192 through the window's own doors: Power OFF during a run, its STOP echoed as in every simulation, makes
     * Force End Autonomy live, and OK ends the run.
     *
     * MUTATION: in `AutonomyMenu.rebuild`, `end.setEnabled(ui.getModel().getPowerState())`, and the item is grayed
     * with the power off.
     */
    @Test
    public void testForceEndIsLiveOnceThePowerOffButtonIsPressed() throws Exception
    {
        forceEndThroughThePowerOffButton(() -> startTheRun(() -> press(start(), message -> null)), () -> null);
    }

    /**
     * MT-1193 the same way: between two entries of a timetable run, Power OFF then Force End Autonomy; ON and Execute
     * Timetable then resume at the entry not yet sent, asking nothing.
     *
     * MUTATION: in `AutonomyMenu.rebuild`, return unless `ui.getModel().getAutoLayout().runs().isFullAutonomyRunning()`, and a
     * timetable run has no item.
     */
    @Test
    public void testForceEndDuringATimetableResumesAtTheEntryNotYetSent() throws Exception
    {
        Layout layout = model.getAutoLayout();
        List<org.traincontrol.automation.TimetablePath> was = new ArrayList<>(layout.getTimetable());

        try
        {
            forceEndThroughThePowerOffButton(() -> executeATimetable(), () ->
            {
                Components.press(field("OnButton"));

                assertTrue(Settle.until(() -> model.getPowerState(), 10000), "ON did not turn the power back on");

                List<String> asked = new ArrayList<>();
                List<String> log = logged(() ->
                {
                    asked.addAll(executeTimetable());

                    return Settle.until(() -> layout.getTimetable().get(1).isExecuted(), 30000);
                });

                assertTrue(log.contains(I18n.f("autolayout.infoExecutionStartedFromIndex", 2)), "Execute Timetable did"
                    + " not resume at the entry the forced end left unsent: " + log);

                assertEquals(asked, new ArrayList<String>(), "Execute Timetable asked after the forced end");

                return null;
            });
        }
        finally
        {
            Settle.gracefully(layout, Settle.PATIENCE_MS);
            layout.setTimetable(was);
        }
    }

    /**
     * OB-583, with the power on: one question, then Stop All before the power off, the power off and the run ended.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, send `stop()` before `stopAllLocs()`, and the power goes off
     * first.
     */
    @Test
    public void testForceEndWithThePowerOnStopsTheTrainsThenThePowerAndEndsTheRun() throws Exception
    {
        forceEndWithThePowerOn(() -> startTheRun(() -> press(start(), message -> null)));
    }

    /**
     * The same during a timetable run, between its two entries.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, drop `this.model.stopAllLocs();`, and no Stop All is sent.
     */
    @Test
    public void testForceEndDuringATimetableWithThePowerOnStopsTheTrainsThenThePowerAndEndsTheRun() throws Exception
    {
        Layout layout = model.getAutoLayout();
        List<org.traincontrol.automation.TimetablePath> was = new ArrayList<>(layout.getTimetable());

        try
        {
            forceEndWithThePowerOn(() -> executeATimetable());
        }
        finally
        {
            Settle.gracefully(layout, Settle.PATIENCE_MS);
            layout.setTimetable(was);
        }
    }

    /**
     * With the power on, Cancel leaves the run, the power and the trains as they were, and sends nothing.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, go on whatever the answer, and the trains are stopped.
     */
    @Test
    public void testForceEndWithThePowerOnCanceledChangesNothing() throws Exception
    {
        Layout layout = aRunHeld();
        List<Integer> sent = sentSystemCommands();

        try
        {
            List<String> asked = forceEndAnswering(message -> Answering.press(I18n.t("ui.cancel")), 1);

            assertEquals(asked, java.util.Collections.singletonList(I18n.t("autosetup.ui.confirmForceEndPowerOn")),
                "Force End Autonomy with the power on did not ask once");

            Components.settle();

            assertEquals(sent, new ArrayList<Integer>(), "Cancel sent a system command");

            assertTrue(model.getPowerState(), "Cancel turned the power off");

            // The run goes on dispatching, so only the trains moving before the click are held to it
            assertTrue(layout.isAutoRunning() && movingAtThePowerOff.stream().allMatch(train -> train.getSpeed() > 0
                && layout.getActiveLocomotives().containsKey(train)), "Cancel ended the run or stopped a train: "
                + movingAtThePowerOff);
        }
        finally
        {
            model.setSentMessageObserver(null);
            letTheHeldRunGo();
        }
    }

    /**
     * With the power already off, OK ends the run as before and sends no Stop All or power command.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, drop the `return` after the power-off `forceEndTheRun()`, and Stop
     * All is sent.
     */
    @Test
    public void testForceEndWithThePowerOffSendsNoStopAll() throws Exception
    {
        List<List<Integer>> sent = new ArrayList<>();

        try
        {
            forceEndAHeldRun(message ->
            {
                sent.add(sentSystemCommands());

                return Answering.press(I18n.t("ui.ok"));
            }, () ->
            {
                assertEquals(sent.get(0), new ArrayList<Integer>(), "OK with the power off sent a system command");

                return null;
            });
        }
        finally
        {
            model.setSentMessageObserver(null);
        }
    }

    /**
     * Runs `run` with the echo on, then Force End Autonomy with the power on answered OK: asserts the one question, Stop
     * All sent before the power off, the power off, the run ended and at rest.  Puts the echo and the power back.
     */
    private static void forceEndWithThePowerOn(java.util.concurrent.Callable<?> run) throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        try
        {
            run.call();

            assertTrue(model.getPowerState(), "precondition: the power is off");

            javax.swing.JMenuItem item = forceEnd();

            assertTrue(item != null && item.isEnabled(), "Force End Autonomy is not live with the power on: "
                + (item == null ? "absent" : item.getToolTipText()));

            List<Integer> sent = sentSystemCommands();
            List<String> asked = new ArrayList<>();
            List<String> log = logged(() ->
            {
                asked.addAll(forceEndAnswering(message -> Answering.press(I18n.t("ui.ok")), 1));

                // The end is posted by a worker once the power is off
                return Settle.until(() -> !model.getPowerState() && !ui.isAutonomyBusy(), Settle.PATIENCE_MS);
            });

            assertEquals(asked, java.util.Collections.singletonList(I18n.t("autosetup.ui.confirmForceEndPowerOn")),
                "Force End Autonomy with the power on did not ask once");

            assertStopAllThenThePowerOffEndedTheRun(sent, log, "Force End Autonomy with the power on");
        }
        finally
        {
            model.setSentMessageObserver(null);
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
            power(true);
        }
    }

    /** Stop All sent before the power off, the power off, the forced end logged and the run at rest after `how`. */
    private static void assertStopAllThenThePowerOffEndedTheRun(List<Integer> sent, List<String> log, String how)
    {
        int halt = sent.indexOf(org.traincontrol.marklin.udp.CS2Message.CMD_SYSSUB_HALT);

        assertTrue(halt >= 0 && sent.indexOf(org.traincontrol.marklin.udp.CS2Message.CMD_SYSSUB_STOP) > halt,
            "Stop All was not sent before the power off: " + sent);

        assertFalse(model.getPowerState(), "the power is still on");

        assertTrue(log.contains(I18n.t("autolayout.log.runEndedNow")), "the log does not say the run was ended: " + log);

        assertRestsWithNothingHeld(model.getAutoLayout(), how);
    }

    /** The sub command of each system command sent from now on, in order, until the observer is cleared. */
    private static List<Integer> sentSystemCommands()
    {
        List<Integer> sent = java.util.Collections.synchronizedList(new ArrayList<>());

        model.setSentMessageObserver(m ->
        {
            if (m.isSysCommand()) sent.add(m.getSubCommand());
        });

        return sent;
    }

    /**
     * Starts a run with the echo on, presses Power OFF, then Force End Autonomy answered OK, and runs `after` once the
     * run rests; puts the echo and the power back.
     */
    private static void forceEndThroughThePowerOffButton(java.util.concurrent.Callable<?> run,
        java.util.concurrent.Callable<?> after) throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        try
        {
            run.call();

            Components.press(field("PowerOff"));

            assertTrue(Settle.until(() -> !model.getPowerState(), 10000), "Power OFF did not turn the power off");

            javax.swing.JMenuItem item = forceEnd();

            assertTrue(item != null && item.isEnabled(), "Force End Autonomy is not live with the power off: "
                + (item == null ? "absent" : item.getToolTipText()));

            List<String> log = logged(() -> forceEndAnswering(message -> Answering.press(I18n.t("ui.ok")), 1));

            assertTrue(log.contains(I18n.t("autolayout.log.runEndedNow")), "the log does not say the run was ended: "
                + log);

            assertRestsWithNothingHeld(model.getAutoLayout(), "Force End Autonomy");

            after.call();
        }
        finally
        {
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
            power(true);
        }
    }

    /**
     * A timetable of two standing trains, each to a free station, the second held back a minute; Execute Timetable, and
     * returns once the first has arrived, the run waiting for the second.
     */
    private static Object executeATimetable() throws Exception
    {
        Layout layout = model.getAutoLayout();
        List<org.traincontrol.automation.TimetablePath> entries = new ArrayList<>();

        for (Point from : layout.getPoints())
        {
            if (from.getCurrentLocomotive() == null || !from.isDestination()) continue;

            for (Point to : layout.getPoints())
            {
                List<Edge> way = to.isDestination() && to.getCurrentLocomotive() == null && to != from
                    ? layout.bfs(from, to, null) : null;

                if (way == null || way.isEmpty()) continue;

                entries.add(new org.traincontrol.automation.TimetablePath(from.getCurrentLocomotive(), way, 0));
                break;
            }

            if (entries.size() == 2) break;
        }

        assertEquals(entries.size(), 2, "precondition: no two standing trains with a free station to go to");

        entries.get(1).setSecondsToNext(60000);
        layout.setTimetable(entries);

        executeTimetable();

        assertTrue(Settle.until(() -> entries.get(0).isExecuted() && !layout.getActiveLocomotives().containsKey(
            entries.get(0).getLoc()), 30000), "precondition: the timetable's first entry did not run");

        assertTrue(ui.isAutonomyBusy() && !entries.get(1).isExecuted(), "precondition: the run is not waiting for the"
            + " second entry");

        return null;
    }

    /** Presses Execute Timetable, Yes to the armed-routes warning, and returns any other question asked. */
    private static List<String> executeTimetable() throws Exception
    {
        String routes = I18n.t("route.ui.confirmConditionalRoutesActiveProceed");
        List<String> asked = press(field("executeTimetable"), message -> message.equals(routes)
            ? Answering.press(I18n.t("ui.yes")) : Answering.pressAt(0));

        asked.remove(routes);

        return asked;
    }

    /**
     * Cancel at the question changes nothing: the run goes on with the same trains under way, and nothing is logged.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, go on whatever the answer, and the run ends.
     */
    @Test
    public void testForceEndCanceledChangesNothing() throws Exception
    {
        java.util.Map<org.traincontrol.base.Locomotive, List<Edge>> underWay = aRunHeldWithThePowerOff();

        try
        {
            List<String> asked = new ArrayList<>();
            List<String> log = logged(() -> asked.addAll(forceEndAnswering(
                message -> Answering.press(I18n.t("ui.cancel")), 1)));

            assertEquals(asked, java.util.Collections.singletonList(I18n.t("autosetup.ui.confirmForceEnd")),
                "Force End Autonomy did not ask first");

            assertTrue(model.getAutoLayout().isAutoRunning() && underWay.equals(model.getAutoLayout()
                .getActiveLocomotives()), "Cancel changed the run: " + model.getAutoLayout().getActiveLocomotives());

            assertFalse(log.contains(I18n.t("autolayout.log.runEndedNow")), "Cancel logged a forced end: " + log);
        }
        finally
        {
            letTheHeldRunGo();
        }
    }

    /**
     * OK ends the run at once with the power off: each moving train is recorded at the station it was heading to,
     * each standing train stays where it was, nothing is held, Start is offered, the log says so, and a new run starts.
     *
     * The new run's trains still wait for their sensors: the forced end answers only journeys sent before it.
     *
     * MUTATION: in `RunControl.awaitTheSensor`, drop `|| stopsAtDispatch < owner.stopsArrived`, and the trains never arrive.
     * MUTATION: in `RunControl.endTheRunNow`, `stopsArrived = stopsOrdered.get() + 1`, and the new run's trains arrive unseen.
     */
    @Test
    public void testForceEndRecordsEachMovingTrainAtItsNextStation() throws Exception
    {
        forceEndAHeldRun(message -> Answering.press(I18n.t("ui.ok")), () ->
        {
            power(true);

            Layout layout = startTheRun(() -> press(start(), message -> null));
            org.traincontrol.base.Locomotive train = layout.getActiveLocomotives().keySet().iterator().next();

            assertFalse(Settle.until(() -> !layout.getActiveLocomotives().containsKey(train)
                || layout.getReachedMilestones(train) == null || layout.getReachedMilestones(train).size() > 1, 3000),
                "the new run's " + train.getName() + " passed a sensor nothing answered");

            return null;
        });
    }

    /**
     * OK while a train is still in its departure functions: it never set off, so it stays where it started, and the
     * run comes to rest with nothing held.  Adam: "if train was stationary, then no action is needed".
     *
     * MUTATION: in `RunControl.awaitTheSensor`, drop `setOffAt < 0 ||`, and the train is recorded at its destination.
     */
    @Test
    public void testForceEndLeavesATrainNotYetSetOffWhereItStood() throws Exception
    {
        forceEndBeforeTheTrainsSetOff(false);
    }

    /**
     * A train given its speed after the power went off never set off either: OK leaves it where it started.
     *
     * MUTATION: in `RunControl.awaitTheSensor`, drop `|| setOffAt == owner.epochAtEnd`, and the train is recorded at its
     * destination.
     */
    @Test
    public void testForceEndLeavesATrainSentIntoADeadTrackWhereItStood() throws Exception
    {
        forceEndBeforeTheTrainsSetOff(true);
    }

    /**
     * `RunControl.endTheRunNow`, the API's door, with the track power on only says why: the run goes on, its trains under
     * way.
     *
     * MUTATION: in `RunControl.endTheRunNow`, drop the `getPowerState()` return, and the run ends with the power on.
     */
    @Test
    public void testEndTheRunNowWithThePowerOnOnlySaysWhy() throws Exception
    {
        java.util.Map<org.traincontrol.base.Locomotive, List<Edge>> underWay = aRunHeldWithThePowerOff();
        Layout layout = model.getAutoLayout();

        try
        {
            power(true);

            List<String> log = logged(() ->
            {
                layout.runs().endTheRunNow();

                return null;
            });

            assertTrue(log.contains(I18n.t("autolayout.log.runNotEndedPowerOn")) && !log.contains(I18n.t(
                "autolayout.log.runEndedNow")), "endTheRunNow with the power on did not say why: " + log);

            assertTrue(layout.isAutoRunning() && layout.getActiveLocomotives().keySet().containsAll(underWay.keySet()),
                "endTheRunNow with the power on ended the run: " + layout.getActiveLocomotives().keySet());
        }
        finally
        {
            letTheHeldRunGo();
        }
    }

    /**
     * A Graceful Stop pressed while the question is open, its trains held with the power off, does not keep OK from
     * ending the run at once.
     *
     * MUTATION: in `TrainControlUI.forceEndTheRun`, call `endTheRunNow` inside the `try` after `requestStopAutonomy`,
     * and the stop under way leaves the trains held.
     */
    @Test
    public void testForceEndDuringAGracefulStopEndsTheRun() throws Exception
    {
        forceEndAHeldRun(message ->
        {
            Components.onTheEventThread(() ->
            {
                gracefulStop().doClick();

                return null;
            });

            return Answering.press(I18n.t("ui.ok"));
        }, () -> null);
    }

    /**
     * A run the API stops while the question is open, and which comes to rest, is left as it ended when OK is pressed:
     * nothing is asked or logged and Start is offered.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy` and `forceEndTheRun`, drop `|| !isAutonomyBusy()`, and a forced
     * end is logged.
     */
    @Test
    public void testForceEndAfterTheRunEndedLeavesItAlone() throws Exception
    {
        Layout layout = startTheRun(() -> press(start(), message -> null));

        power(false);

        try
        {
            List<String> asked = new ArrayList<>();
            List<String> log = logged(() -> asked.addAll(forceEndAnswering(message ->
            {
                try
                {
                    ui.requestStopAutonomy();
                }
                catch (Exception e)
                {
                    throw new AssertionError("the API could not stop the run", e);
                }

                assertTrue(Settle.idle(layout, Settle.PATIENCE_MS), "the run the API stopped did not come to rest");

                return Answering.press(I18n.t("ui.ok"));
            }, 1)));

            assertEquals(asked.size(), 1, "OK over a run already ended asked more: " + asked);

            assertFalse(log.contains(I18n.t("autolayout.log.runEndedNow")), "OK logged a forced end of a run already"
                + " ended: " + log);

            assertRestsWithNothingHeld(layout, "the API's stop and a late OK");
        }
        finally
        {
            power(true);
        }
    }

    /**
     * The power turned back on while the plain question is open: OK asks the power-on question, and its OK takes the
     * power-on way, Stop All before the power off, the power off and the run ended.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, leave out the second question, and OK stops the trains and the
     * power after a question that never said so.
     */
    @Test
    public void testForceEndWithThePowerBackOnStopsTheTrainsThenThePowerAndEndsTheRun() throws Exception
    {
        aRunHeldWithThePowerOff();
        List<Integer> sent = sentSystemCommands();

        try
        {
            List<String> asked = new ArrayList<>();
            List<String> log = logged(() ->
            {
                asked.addAll(powerOnAtThePlainQuestion(Answering.press(I18n.t("ui.ok")),
                    () -> !model.getPowerState() && !ui.isAutonomyBusy()));
                return null;
            });

            assertEquals(asked, java.util.Arrays.asList(I18n.t("autosetup.ui.confirmForceEnd"),
                I18n.t("autosetup.ui.confirmForceEndPowerOn")), "OK with the power back on did not ask the power-on question");

            assertStopAllThenThePowerOffEndedTheRun(sent, log, "Force End Autonomy with the power back on");
        }
        finally
        {
            model.setSentMessageObserver(null);
            letTheHeldRunGo();
        }
    }

    /**
     * The power turned back on while the plain question is open, then the power-on question canceled: no Stop All, no
     * power off, and the run goes on.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, go on whatever the power-on question answers.
     */
    @Test
    public void testForceEndWithThePowerBackOnCanceledAtItsQuestionChangesNothing() throws Exception
    {
        aRunHeldWithThePowerOff();
        List<Integer> sent = sentSystemCommands();

        try
        {
            List<String> asked = powerOnAtThePlainQuestion(Answering.press(I18n.t("ui.cancel")), () -> true);

            assertEquals(asked, java.util.Arrays.asList(I18n.t("autosetup.ui.confirmForceEnd"),
                I18n.t("autosetup.ui.confirmForceEndPowerOn")), "OK with the power back on did not ask the power-on question");
            assertFalse(sent.contains(org.traincontrol.marklin.udp.CS2Message.CMD_SYSSUB_HALT)
                || sent.contains(org.traincontrol.marklin.udp.CS2Message.CMD_SYSSUB_STOP),
                "Cancel at the power-on question sent Stop All or the power off: " + sent);
            assertTrue(model.getPowerState(), "Cancel at the power-on question turned the power off");
            assertTrue(ui.isAutonomyBusy(), "Cancel at the power-on question ended the run");
        }
        finally
        {
            model.setSentMessageObserver(null);
            letTheHeldRunGo();
        }
    }

    /**
     * Presses Force End with the power off, turns the power on while the plain question is open and presses its OK,
     * answers the power-on question with `then`, and returns what was asked once `done` or a third question comes
     * and no question is open.
     */
    private static List<String> powerOnAtThePlainQuestion(Answering.Answer then,
        java.util.function.BooleanSupplier done) throws Exception
    {
        try (Answering answering = Answering.start(message ->
        {
            if (message.equals(I18n.t("autosetup.ui.confirmForceEndPowerOn"))) return then;
            if (!message.equals(I18n.t("autosetup.ui.confirmForceEnd"))) return Answering.pressAt(0);

            try
            {
                power(true);
            }
            catch (Exception e)
            {
                throw new AssertionError("the power could not be turned on", e);
            }

            return Answering.press(I18n.t("ui.ok"));
        }))
        {
            Components.press(forceEnd());
            Settle.until(() -> answering.asked().size() > 2 || answering.asked().size() == 2 && done.getAsBoolean(),
                Settle.PATIENCE_MS);
            Settle.until(() -> java.util.Arrays.stream(java.awt.Window.getWindows()).noneMatch(window ->
                window instanceof javax.swing.JDialog && window.isShowing()), Settle.PATIENCE_MS);
            Components.settle();
            return new ArrayList<>(answering.asked());
        }
    }

    /**
     * The power not reading off once Stop All and the power off are sent (the station's echo lost): OK says the power
     * did not switch off and the run goes on, rather than to turn off the power the user just asked to turn off.
     *
     * MUTATION: in `TrainControlUI.forceEndTheRun`, drop the `return` after the message, and the run is stopped with the
     * power on.
     */
    @Test
    public void testForceEndWhenThePowerDoesNotGoOffSaysSo() throws Exception
    {
        aRunHeld();

        try
        {
            // No echo, so the power off never reads back
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;

            List<String> asked = forceEndAnswering(message -> Answering.pressAt(0), 2);

            assertEquals(asked, java.util.Arrays.asList(I18n.t("autosetup.ui.confirmForceEndPowerOn"),
                I18n.t("autosetup.ui.errorForceEndPowerStayedOn")), "a lost power off did not say so");

            assertTrue(model.getPowerState() && model.getAutoLayout().isAutoRunning(),
                "a lost power off turned the power off or ended the run");
        }
        finally
        {
            letTheHeldRunGo();
        }
    }

    // ---------------------------------------------------------------- a page window through a session reset (OB-519)

    /**
     * A page window left open through Stop Using Autonomy shows the next run's path: the reset must not let go of the
     * window's squares, which nothing draws again to register them (OB-519).
     *
     * MUTATION: in `DiagramTileRegistry.reset`, `tiles.clear()` again, and the page window shows no path.
     */
    @Test
    public void testAPageWindowShowsTheNextRunAfterStopUsingAutonomy() throws Exception
    {
        throughAPageWindow(page -> theNextRunShowsIn(page, "left open through Stop Using Autonomy", between ->
        {
            stopUsingAutonomy();

            loadAgain();
        }));
    }

    /**
     * Stop Using Autonomy while a path is lit leaves nothing of the run in a page window: no path, no train.
     *
     * MUTATION: in `DiagramTileRegistry.reset`, `tiles.clear()` again, and the path stays.  The reset's own blanking
     * is proven by `testDiagramTileRegistry.testAResetBlanksALabelOnScreenAndKeepsIt`: the stop clears it here too.
     */
    @Test
    public void testStopUsingAutonomyMidRunEmptiesAPageWindow() throws Exception
    {
        throughAPageWindow(page ->
        {
            stopUsingAutonomy();

            assertTrue(Settle.until(() -> squaresShowing(page, false) == 0, 10000), "a page window still shows "
                + squaresShowing(page, false) + " squares of a run after Stop Using Autonomy (OB-519)");
        });
    }

    /**
     * A page window open while the pages are read again after a diagram edit, which resets the session, shows the next
     * run's path.
     *
     * MUTATION: with `tiles.clear()` in `DiagramTileRegistry.reset`, leave out both `this.updatePopups(true)` in
     * `TrainControlUI.layoutRefreshCompleteInternal` and `refreshPopupsWhosePagesWereReadAgain()` in `repaintLayout`, and
     * the page window shows no path.
     */
    @Test
    public void testAPageWindowShowsTheRunAfterThePagesAreReadAgain() throws Exception
    {
        throughAPageWindow(page -> theNextRunShowsIn(page, "open while the pages were read again", between ->
        {
            final java.util.concurrent.atomic.AtomicInteger underWay =
                (java.util.concurrent.atomic.AtomicInteger) Reflect.get(TrainControlUI.class, ui, "refreshesUnderWay");

            javax.swing.SwingUtilities.invokeAndWait(ui::layoutEditingCompleteFromTheEditor);

            assertTrue(Components.waitFor(() -> underWay.get() == 0, 30000), "precondition: the pages were not read again");

            Settle.theDiagram(ui);

            Settle.simulate(model.getAutoLayout());
        }));
    }

    /**
     * A page window open while a page changed on disk is read again under the autonomy editor shows the next run's
     * path: the follow the editor held back resets the session once its Save closes it (OB-519).
     *
     * MUTATION: in `DiagramTileRegistry.reset`, `tiles.clear()` again, and the page window shows no path.
     */
    @Test
    public void testAPageWindowShowsTheRunAfterAFollowTheEditorHeldBack() throws Exception
    {
        throughAPageWindow(page -> theNextRunShowsIn(page, "open through a follow the editor held back", between ->
        {
            final java.awt.Window editor = openTheAutonomyEditor();
            final Object before = sessionNow();

            aPageChangedOnDisk();

            press(Components.withText(editor, I18n.t("layout.ui.saveChanges")), message -> null);

            assertTrue(Settle.until(() -> !editor.isDisplayable(), 30000), "precondition: Save left the editor open");

            theFollowMade(before);
        }));
    }

    /**
     * Stop Using Autonomy while a train heads for a station leaves no caption orange, in a page window or the main
     * window, and none once the setup is loaded again with nothing running (OB-519).
     *
     * MUTATION: in `AutonomyLifecycle.resetAutonomySession`, leave out the captions' reset, and the destination stays
     * orange.
     */
    @Test
    public void testStopUsingAutonomyMidRunLeavesNoCaptionOrange() throws Exception
    {
        throughAPageWindow(page ->
        {
            assertTrue(Settle.until(() -> !orangeCaptions().isEmpty(), 30000), "precondition: no caption shows a"
                + " destination during the run");

            stopUsingAutonomy();

            Components.settle();

            assertTrue(orangeCaptions().isEmpty(), "captions are left orange after Stop Using Autonomy: " + orangeCaptions());

            loadAgain();

            assertTrue(orangeCaptions().isEmpty(), "captions are orange with the setup loaded again and nothing running: "
                + orangeCaptions());
        });
    }

    private interface InAPageWindow
    {
        void run(org.traincontrol.gui.layout.LayoutPopupWindow page) throws Exception;
    }

    /**
     * Opens a page window, starts the run and waits until the window shows a path, then hands over; closes the window
     * and puts the setup back loaded afterwards.
     */
    private static void throughAPageWindow(InAPageWindow claim) throws Exception
    {
        org.traincontrol.gui.layout.LayoutPopupWindow page = null;

        try
        {
            final org.traincontrol.gui.layout.LayoutPopupWindow opened = page = support.AskingWindows.openThePage(ui);

            startTheRun(() -> press(start(), message -> null));

            assertTrue(Settle.until(() -> squaresShowing(opened, true) > 0, 30000), "precondition: the page window shows"
                + " no train's path during the run");

            claim.run(opened);
        }
        finally
        {
            support.AskingWindows.closeThePage(page);

            if (ui.getActiveDiagramConfiguration() == null) loadAgain();

            // A reset makes the window a new session, which the other claims edit
            session = ui.getAutonomySession();
        }
    }

    /** Lets the run rest, does `between`, and asserts the page window shows the next run's path. */
    private static void theNextRunShowsIn(org.traincontrol.gui.layout.LayoutPopupWindow page, String how, InAPageWindow between)
        throws Exception
    {
        press(gracefulStop(), message -> null);

        assertTrue(Settle.idle(model.getAutoLayout(), Settle.PATIENCE_MS), "precondition: the first run did not rest");

        between.run(page);

        startTheRun(() -> press(start(), message -> null));

        // Every square the registry published a path for, and only those
        assertTrue(Settle.until(() -> squaresShowing(page, true) > 0 && squaresShowing(page, true) == pathPublishedIn(page),
            30000), "a page window " + how + " shows no train's path in the next run (OB-519): it shows "
            + squaresShowing(page, true) + " squares of the " + pathPublishedIn(page) + " published, the main window "
            + squaresShowing(ui, true) + " of " + pathPublishedIn(ui));
    }

    /** The autonomy editor, opened on the main page as the Autonomy menu opens it. */
    private static java.awt.Window openTheAutonomyEditor() throws Exception
    {
        javax.swing.SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage("1 - Main"));

        final java.awt.Window[] open = new java.awt.Window[1];

        assertTrue(Components.waitFor(() ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window.isShowing() && window instanceof org.traincontrol.gui.layouteditor.LayoutEditor) open[0] = window;
            }

            return open[0] != null;
        }, 60000), "precondition: the autonomy editor did not open");

        Components.settle();

        return open[0];
    }

    /**
     * A label's text changed in a page's file on disk and the pages read again, then what a sync ends with: the windows
     * drawn again and the follow, which the editor open must hold back.  The file is put back after, the pages not
     * read again, so each call writes a text of its own.
     */
    private static void aPageChangedOnDisk() throws Exception
    {
        final java.nio.file.Path file = sandbox.getFolder().toPath().resolve("config/gleisbilder/1 - Main.cs2");
        final byte[] asItWas = java.nio.file.Files.readAllBytes(file);
        final String text = new String(asItWas, java.nio.charset.StandardCharsets.ISO_8859_1);
        final Object before = sessionNow();

        assertTrue(text.contains(".text=Inner Loop"), "precondition: the page has no label Inner Loop");

        try
        {
            java.nio.file.Files.write(file, text.replace(".text=Inner Loop", ".text=Inner Loop " + System.nanoTime())
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));

            final org.traincontrol.base.LayoutDiagram shown = Components.onTheEventThread(() -> ui.shownDiagram());

            model.refreshLayouts();

            // As a sync ends: the windows drawn again at once, the follow posted
            javax.swing.SwingUtilities.invokeAndWait(() -> ui.redrawRouteSquaresOrRebuild(shown));

            Settle.theDiagram(ui);
        }
        finally
        {
            java.nio.file.Files.write(file, asItWas);
        }

        assertTrue((Boolean) Reflect.get(TrainControlUI.class, ui, "pagesToFollow"),
            "precondition: the editor did not hold the follow back");

        assertTrue(sessionNow() == before, "precondition: the follow reset the session under the editor");
    }

    /** Waits for the follow held back: the session replaced and the setup loaded again, simulated. */
    private static void theFollowMade(Object before) throws Exception
    {
        final String name = session.getStore().getActiveConfiguration();

        assertTrue(Settle.until(() -> sessionNow() != before && name.equals(ui.getActiveDiagramConfiguration()), 30000),
            "the follow held back was never made");

        Settle.theDiagram(ui);

        Settle.simulate(model.getAutoLayout());
    }

    private static Object sessionNow()
    {
        return Components.onTheEventThread(() -> ui.getAutonomySession());
    }

    /**
     * Stop Using Autonomy answered Yes while a Graceful Stop's trains coast to rest offers no Start once they have:
     * nothing is loaded (D431).
     *
     * MUTATION: in `gracefulStopActionPerformed`'s worker, light Start without asking that `stopping` is still loaded.
     */
    @Test
    public void testStopUsingAutonomyDuringAGracefulStopOffersNoStart() throws Exception
    {
        final Layout layout = startTheRun(() -> press(start(), message -> null));

        try
        {
            press(gracefulStop(), message -> null);
            assertTrue(layout.isRunning(), "precondition: the trains came to rest before Stop Using Autonomy");

            stopUsingAutonomy();
            assertTrue(Settle.until(() -> noRunIsWaitedOut(), 20000), "precondition: Graceful Stop's worker did not"
                + " end");
            Components.settle();

            assertFalse(Components.onTheEventThread(() -> start().isEnabled()), "Start is offered after Stop Using"
                + " Autonomy during a Graceful Stop, with nothing loaded");
        }
        finally
        {
            if (ui.getActiveDiagramConfiguration() == null) loadAgain();
            session = ui.getAutonomySession();
        }
    }

    /** Whether no thread waits out a run: Start's and Graceful Stop's workers have given their buttons back. */
    private static boolean noRunIsWaitedOut()
    {
        return Thread.getAllStackTraces().values().stream().noneMatch(trace -> java.util.Arrays.stream(trace)
            .anyMatch(f -> f.getMethodName().equals("waitWhileItRuns")));
    }

    /** Stop Using Autonomy, as the Autonomy menu's item does it, answering Yes to stopping the trains. */
    private static void stopUsingAutonomy() throws Exception
    {
        try (Answering answering = Answering.start(message ->
            Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]))))
        {
            javax.swing.SwingUtilities.invokeLater(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertTrue(Settle.until(() -> ui.getActiveDiagramConfiguration() == null, 30000), "precondition: Stop Using"
                + " Autonomy left a setup loaded: " + answering.asked());

            Components.settle();
        }
    }

    /** Loads the setup the class opened with, as choosing it in the Autonomy menu does, simulated. */
    private static void loadAgain() throws Exception
    {
        final String name = session.getStore().getActiveConfiguration();

        javax.swing.SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(name, false));

        assertTrue(Settle.until(() -> name.equals(ui.getActiveDiagramConfiguration()), 30000), "precondition: " + name
            + " did not load");

        Components.settle();

        Settle.simulate(model.getAutoLayout());
    }

    /** How many of a window's squares show a path ahead (`ahead`), or anything of a run at all. */
    private static int squaresShowing(java.awt.Window window, boolean ahead)
    {
        return squaresWhere(window, (key, shown) -> shown != null && (!ahead || ahead(shown)));
    }

    /** How many of a window's squares the registry last published a path ahead for. */
    private static int pathPublishedIn(java.awt.Window window)
    {
        return squaresWhere(window, (key, shown) -> key != null && ahead(ui.getDiagramTileRegistry().overlayAt(key)));
    }

    /** How many of a window's squares pass `which`, given each one's square and what it shows. */
    private static int squaresWhere(java.awt.Window window,
        java.util.function.BiPredicate<TileKey, org.traincontrol.automationui.TileOverlay> which)
    {
        return Components.onTheEventThread(() ->
        {
            int count = 0;

            for (org.traincontrol.gui.layout.LayoutLabel square
                : Components.all(window, org.traincontrol.gui.layout.LayoutLabel.class, label -> true))
            {
                if (which.test((TileKey) Reflect.get(org.traincontrol.gui.layout.LayoutLabel.class, square, "square"),
                    (org.traincontrol.automationui.TileOverlay) Reflect.get(org.traincontrol.gui.layout.LayoutLabel.class, square,
                    "autonomyOverlay"))) count++;
            }

            return count;
        });
    }

    private static boolean ahead(org.traincontrol.automationui.TileOverlay overlay)
    {
        return overlay != null && overlay.getSegments().stream().anyMatch(each ->
            each.getState() == org.traincontrol.automationui.TileOverlay.State.ACTIVE);
    }

    /** The captions on screen drawn as a destination (a caption with no text draws nothing), with their windows. */
    private static List<String> orangeCaptions()
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new ArrayList<>();

            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (!window.isShowing()) continue;

                for (javax.swing.JLabel caption : Components.all(window, javax.swing.JLabel.class, label ->
                    label.isShowing() && label.getText() != null && !label.getText().isEmpty()
                    && org.traincontrol.gui.layout.StationCaption.isDestination(label.getBackground())))
                {
                    out.add(caption.getText() + " in " + window.getClass().getSimpleName());
                }
            }

            return out;
        });
    }

    // ---------------------------------------------------------------- the keys (FR-200)

    /**
     * Control+G starts the run as Start does: autonomy runs and a train sets off.
     *
     * MUTATION: drop the "start autonomous operation" row from `TrainControlUI.KeyShortcuts`, and nothing starts.
     */
    @Test
    public void testControlGStartsTheRun() throws Exception
    {
        startTheRun(() -> control(KeyEvent.VK_G, message -> null));
    }

    /**
     * Control+Q brings a run to rest as Graceful Stop does.
     *
     * MUTATION: drop the "stop autonomy gracefully" row from `TrainControlUI.KeyShortcuts`, and the run never comes to
     * rest.
     */
    @Test
    public void testControlQLetsTheRunComeToRest() throws Exception
    {
        Layout layout = startTheRun(() -> press(start(), message -> null));

        control(KeyEvent.VK_Q, message -> null);

        assertRestsWithNothingHeld(layout, "Control+Q");
    }

    /**
     * Control+Q just after Start is pressed, before its run is claimed, starts nothing and Start comes back (OB-615).
     * Both in one turn of the event thread, which Start's worker needs before it claims.
     *
     * MUTATION: in `TrainControlUI.requestStopAutonomy`, drop `|| run.isStartPending()`.
     */
    @Test
    public void testControlQAsStartIsPressedStartsNothing() throws Exception
    {
        final Layout layout = model.getAutoLayout();
        final Object claims = Reflect.get(Layout.class, layout, "claims");
        final java.awt.Component keys = field("KeyboardTab");

        try (Answering answering = Answering.start(message -> null))
        {
            Components.onTheEventThread(() ->
            {
                start().doClick(0);
                for (java.awt.event.KeyListener each : keys.getKeyListeners()) each.keyPressed(controlAnd(keys, KeyEvent.VK_Q));
                return start().isEnabled();
            });
            Settle.until(() -> start().isEnabled() || layout.isAutoRunning(), 15000);
            Components.settle();
            assertEquals(Reflect.get(Layout.class, layout, "claims"), claims, "Start claimed a run after Control+Q: "
                + answering.asked());
        }
        assertRestsWithNothingHeld(layout, "Control+Q just after Start");
    }

    /**
     * Control+G with the power off starts nothing and says why on screen, once, as Start does: in the log alone, Adam
     * saw no effect (MT-1048).
     *
     * MUTATION: pass `false` for `shown` at the row's second `refusedByKey`, and the refusal is only logged.
     */
    @Test
    public void testControlGWithThePowerOffSaysWhyOnScreen() throws Exception
    {
        support.SettingsWindow.power(ui, model, false);

        try
        {
            assertEquals(control(KeyEvent.VK_G, message -> null), java.util.Collections.singletonList(
                I18n.t("autolayout.ui.powerOnToStart")), "Control+G with the power off did not say why on screen, once");

            assertFalse(model.getAutoLayout().isAutoRunning(), "Control+G started the run with the power off");
        }
        finally
        {
            support.SettingsWindow.power(ui, model, true);
        }
    }

    /**
     * Control+G over a setup with an error, here a station without a name, starts nothing and says why on screen, once.
     *
     * MUTATION: pass `false` for `shown` where the row refuses with `whyAutonomyWillNotStart`, and the refusal is only
     * logged.
     */
    @Test
    public void testControlGOverASetupWithErrorsSaysWhyOnScreen() throws Exception
    {
        final TileKey station = Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getStore().getNamedTiles())
            {
                if (session.getStore().isStation(each)) return each;
            }

            return null;
        });

        assertNotNull(station, "precondition: no named station");

        Components.onTheEventThread(() ->
        {
            session.getStore().setPointName(station, "");
            session.rebuild();

            return null;
        });

        Components.settle();

        assertTrue(Components.onTheEventThread(() -> ui.autonomyHasErrors()), "precondition: the setup has no error");

        String why = Components.onTheEventThread(() -> Reflect.<String>call(TrainControlUI.class, ui, "whyAutonomyWillNotStart"));

        assertEquals(control(KeyEvent.VK_G, message -> null), java.util.Collections.singletonList(why),
            "Control+G over a setup with errors did not say why on screen, once");
        assertFalse(model.getAutoLayout().isAutoRunning(), "Control+G started the run over a setup with errors");
    }

    /**
     * Control+G held with the power off says why once: repeats of Control+G and Control+H that reach the key table while
     * its message is up show nothing more.
     *
     * MUTATION: drop `ui.keysAsking > 0 ||` from the "start autonomous operation" row, and the repeat says it again.
     */
    @Test
    public void testControlGHeldSaysWhyOnce() throws Exception
    {
        support.SettingsWindow.power(ui, model, false);

        try
        {
            offerReturnHome();

            final java.awt.Component keyboard = field("KeyboardTab");

            final java.util.concurrent.atomic.AtomicBoolean repeated = new java.util.concurrent.atomic.AtomicBoolean();

            List<String> asked = control(KeyEvent.VK_G, message ->
            {
                if (repeated.compareAndSet(false, true)) repeat(keyboard, KeyEvent.VK_G, KeyEvent.VK_H);

                return null;
            });

            assertEquals(asked, java.util.Collections.singletonList(I18n.t("autolayout.ui.powerOnToStart")),
                "Control+G held said more over its own message");
        }
        finally
        {
            support.SettingsWindow.power(ui, model, true);
        }
    }

    /**
     * Control+G on a page window with the power off says why over that window, once: repeats on the page and on the
     * main window show nothing more.
     *
     * MUTATION: `this` for `dialogParent()` in `refusedByKey`, and the message hangs off the main window.
     */
    @Test
    public void testControlGOnAPageWindowSaysWhyOverItOnce() throws Exception
    {
        support.SettingsWindow.power(ui, model, false);

        org.traincontrol.gui.layout.LayoutPopupWindow page = null;

        try
        {
            final org.traincontrol.gui.layout.LayoutPopupWindow opened = page = support.AskingWindows.openThePage(ui);

            final java.awt.Component keyboard = field("KeyboardTab");

            final java.util.concurrent.atomic.AtomicBoolean repeated = new java.util.concurrent.atomic.AtomicBoolean();

            try (Answering answering = Answering.start(message ->
            {
                if (repeated.compareAndSet(false, true))
                {
                    repeat(opened, KeyEvent.VK_G, KeyEvent.VK_H);
                    repeat(keyboard, KeyEvent.VK_G);
                }

                return null;
            }))
            {
                repeat(opened, KeyEvent.VK_G);

                answering.awaitAsked(2, 3000);

                Components.settle();

                assertEquals(answering.asked(), java.util.Collections.singletonList(I18n.t("autolayout.ui.powerOnToStart")),
                    "Control+G on a page window did not say why once");

                support.AskingWindows.assertSaid(answering.questions().get(0), opened, I18n.t("autolayout.ui.powerOnToStart"));
            }
        }
        finally
        {
            support.AskingWindows.closeThePage(page);

            support.SettingsWindow.power(ui, model, true);
        }
    }

    /**
     * Control+H with the power off and Return Home offered (the power does not gray it) asks nothing and says why on
     * screen, as the button does.
     *
     * MUTATION: pass `false` for `shown` at `returnHomeByKey`'s second `refusedByKey`, and the refusal is only logged.
     */
    @Test
    public void testControlHWithThePowerOffSaysWhyOnScreen() throws Exception
    {
        support.SettingsWindow.power(ui, model, false);

        try
        {
            List<Boolean> grayed = offerReturnHome();

            assertEquals(control(KeyEvent.VK_H, message -> null), java.util.Collections.singletonList(
                I18n.t("autolayout.ui.powerOnToStart")), "Control+H with the power off did not say why on screen, once");

            assertEquals(grayed, new ArrayList<Boolean>(), "Control+H with the power off set off for home");
        }
        finally
        {
            support.SettingsWindow.power(ui, model, true);
        }
    }

    /**
     * Control+G while Return Home plans, while a train is sent by hand, or during a run, presses nothing, asks nothing and
     * says in the log that trains are running: the diagram's menu offers no Start then.
     *
     * MUTATION: drop the `isAutonomyBusy` question from the "start autonomous operation" row, and Start is pressed.
     */
    @Test
    public void testControlGWhileTrainsAreBusyOnlySaysSo() throws Exception
    {
        Reflect.RunField planning = Reflect.runField("stagingFlowActive");

        java.util.concurrent.atomic.AtomicInteger sending = (java.util.concurrent.atomic.AtomicInteger) Reflect.get(
            Layout.class, model.getAutoLayout(), "locomotiveThreads");

        for (String busy : new String[] {"Return Home planning", "a hand send", "a run"})
        {
            if (busy.startsWith("Return")) planning.set(ui, true);
            else if (busy.startsWith("a hand")) sending.incrementAndGet();
            else startTheRun(() -> press(start(), message -> null));

            boolean offered = start().isEnabled();

            // The log drops a line that repeats the one before it
            model.log("FR-200 " + busy);

            try (Answering answering = Answering.start(message -> null))
            {
                List<String> said = logged(() -> { control(KeyEvent.VK_G); return null; });

                // Start's worker says its refusals a moment later
                answering.awaitAsked(1, 3000);

                assertEquals(answering.asked(), new ArrayList<String>(), "Control+G during " + busy + " asked something");

                assertTrue(said.contains(running()), "Control+G during " + busy + " did not say why: " + said);

                assertEquals(start().isEnabled(), offered, "Control+G during " + busy + " pressed Start");
            }
            finally
            {
                if (busy.startsWith("Return")) planning.set(ui, false);
                else if (busy.startsWith("a hand")) sending.decrementAndGet();
            }
        }
    }

    /**
     * Control+H where Return Home is not offered says the button's reason in the log in plain words, not its tooltip's
     * markup.  Grayed through the door Return Home's triage uses, with every train home: the button, offered first,
     * ends grayed with the reason as its tooltip.
     *
     * MUTATION: have `returnHomeByKey` log `whyReturnHomeIsNotOffered()`, the tooltip, and the line is HTML; drop
     * `setEnabled(false)` in `ReturnHomeController.disable`, and the button stays offered.
     */
    @Test
    public void testControlHNotOfferedSaysWhyInPlainWords() throws Exception
    {
        offerReturnHome();

        Components.settle();

        final String home = (String) Reflect.method(home().getClass(), "describeStagingOutcome",
            org.traincontrol.automation.HomeStaging.Outcome.class, List.class).invoke(home(),
            org.traincontrol.automation.HomeStaging.Outcome.ALREADY_HOME, null);

        Components.onTheEventThread(() ->
        {
            ((AutonomyLifecycle.Main) ui).disableReturnHome(home);
            return null;
        });

        final JButton button = field("returnHomeButton");

        assertFalse(button.isEnabled(), "Return Home refused left the button offered");

        assertTrue(button.getToolTipText().contains(home), "the grayed button does not give the reason: "
            + button.getToolTipText());

        List<String> asked = new ArrayList<>();

        List<String> said = logged(() -> asked.addAll(control(KeyEvent.VK_H, message -> null)));

        assertEquals(asked, new ArrayList<String>(), "Control+H, not offered, asked something");

        assertTrue(said.contains(home), "Control+H did not log the reason in plain words: " + said);
    }

    /**
     * Control+H asks before sending every train home, which the button does not (D65): No sends nothing, and Yes goes
     * through Return Home's door, which grays the button as it sets off.
     *
     * MUTATION: have `returnHomeByKey` call `requestReturnToHome` without asking, and No sends the trains home.
     */
    @Test
    public void testControlHAsksFirst() throws Exception
    {
        List<Boolean> grayed = offerReturnHome();

        assertEquals(control(KeyEvent.VK_H,
            message -> Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1]))),
            java.util.Collections.singletonList(I18n.t("autolayout.ui.confirmReturnToHome")),
            "Control+H did not ask first, or asked more");

        assertEquals(grayed, new ArrayList<Boolean>(), "Control+H answered No set off for home");

        try (Answering answering = Answering.start(message -> null))
        {
            control(KeyEvent.VK_H);

            assertEquals(answering.asked().get(0), I18n.t("autolayout.ui.confirmReturnToHome"),
                "Control+H did not ask first");

            assertFalse(grayed.isEmpty(), "Control+H answered Yes did not set off for home: " + answering.asked());

            // Until the trip ends, with its answers given here
            assertTrue(Settle.until(() -> !Reflect.run(ui).isStaging(), Settle.PATIENCE_MS),
                "the trip home did not end");

            Components.settle();
        }
    }

    /**
     * Control+H pressed again while its question is up asks nothing more: a held key repeats.
     *
     * MUTATION: drop `keysAsking > 0` from `returnHomeByKey`'s first return, and the repeat asks over the question.
     */
    @Test
    public void testControlHHeldAsksOnce() throws Exception
    {
        offerReturnHome();

        final java.awt.Component keyboard = field("KeyboardTab");

        final java.util.concurrent.atomic.AtomicBoolean repeated = new java.util.concurrent.atomic.AtomicBoolean();

        List<String> asked = control(KeyEvent.VK_H, message ->
        {
            // The repeat, delivered while the question is up and before it is answered
            if (repeated.compareAndSet(false, true)) javax.swing.SwingUtilities.invokeLater(() -> keyboard.dispatchEvent(
                new KeyEvent(keyboard, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), InputEvent.CTRL_DOWN_MASK,
                    KeyEvent.VK_H, 'H')));

            return Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1]));
        });

        assertEquals(asked, java.util.Collections.singletonList(I18n.t("autolayout.ui.confirmReturnToHome")),
            "Control+H held asked again over its own question");
    }

    /**
     * Control+H during a run asks nothing and says in the log that trains are running.
     *
     * MUTATION: have `returnHomeByKey` ask its question without its refusals first, and it asks during the run.
     */
    @Test
    public void testControlHDuringARunOnlySaysSo() throws Exception
    {
        startTheRun(() -> press(start(), message -> null));

        List<String> asked = new ArrayList<>();

        List<String> said = logged(() -> asked.addAll(control(KeyEvent.VK_H, message -> null)));

        assertEquals(asked, new ArrayList<String>(), "Control+H during the run asked something");

        assertTrue(said.contains(running()), "Control+H during the run did not say the trains are running: " + said);
    }

    /**
     * Start Autonomous Operation's and Graceful Stop's tooltips name their keys (MT-1181).
     *
     * MUTATION: take "(Ctrl+G)" out of `ui.main.tooltip.startAutonomy`, and this fails.
     */
    @Test
    public void testTheRunButtonsTooltipsNameTheirKeys() throws Exception
    {
        assertTrue(Components.onTheEventThread(start()::getToolTipText).endsWith("(Ctrl+G)."), "Start's tooltip has no key");
        assertTrue(Components.onTheEventThread(((JButton) field("gracefulStop"))::getToolTipText).endsWith("(Ctrl+Q)."),
            "Graceful Stop's tooltip has no key");
    }

    /**
     * The diagram's Start, Gracefully Stop and Return Home items show the table's keys, and do not act on them
     * themselves: the table already does.
     *
     * MUTATION: drop the `showShortcut` of the Start item in `DiagramAutonomyContextMenu`.
     */
    @Test
    public void testTheDiagramsItemsShowTheirKeys() throws Exception
    {
        TileKey square = aStationWithATrain();

        String[][] rows = {{"autolayout.ui.menuSimulateAutonomy", "start autonomous operation"},
            {"autolayout.ui.menuReturnToHome", "return locomotives home"}};

        for (String[] row : rows) assertKey(diagramItem(square, I18n.t(row[0])), row[1]);

        startTheRun(() -> press(start(), message -> null));

        assertKey(diagramItem(square, I18n.t("autolayout.ui.menuStopAutonomyGracefully")), "stop autonomy gracefully");
    }

    private static void assertKey(AbstractButton item, String row)
    {
        javax.swing.KeyStroke keys = TrainControlUI.KeyShortcuts.named(row).stroke();

        assertEquals(((javax.swing.JMenuItem) item).getAccelerator(), keys, item.getText() + " does not show " + row);

        assertEquals(item.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(keys), "none",
            item.getText() + " acts on its key itself");
    }

    /** Presses Control and a key on the window, answering by the rule, and gives what it asked. */
    private static List<String> control(int key, java.util.function.Function<String, Answering.Answer> rule)
        throws Exception
    {
        try (Answering answering = Answering.start(rule))
        {
            control(key);

            Components.settle();

            return answering.asked();
        }
    }

    /** The press itself, with the window on screen: the focus manager drops a key for a window that is not showing. */
    private static void control(int key) throws Exception
    {
        onScreen(() ->
        {
            Keys.press(field("KeyboardTab"), key, InputEvent.CTRL_DOWN_MASK);

            return null;
        });
    }

    /** Control and this key pressed on a component. */
    private static KeyEvent controlAnd(java.awt.Component on, int key)
    {
        return new KeyEvent(on, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), InputEvent.CTRL_DOWN_MASK, key, (char) key);
    }

    /**
     * Control and these keys as a held key's repeats reach the component's own listeners, posted, so a repeat sent while
     * a message is up lands before it is answered: past the modal message, which keeps one posted through the queue.
     */
    private static void repeat(java.awt.Component on, int... keys)
    {
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            for (int key : keys) for (java.awt.event.KeyListener each : on.getKeyListeners()) each.keyPressed(controlAnd(on, key));
        });
    }

    /** The window's Return Home controller, which words its outcomes. */
    private static Object home() throws Exception
    {
        return Reflect.get(TrainControlUI.class, ui, "returnHomeController");
    }

    /** The sentence for trains running, as Return Home's button says it. */
    private static String running() throws Exception
    {
        return (String) Reflect.method(home().getClass(), "describeStagingOutcome",
            org.traincontrol.automation.HomeStaging.Outcome.class, List.class).invoke(home(),
            org.traincontrol.automation.HomeStaging.Outcome.LOCOMOTIVES_RUNNING, null);
    }

    /** What the window logs while this runs. */
    private static List<String> logged(java.util.concurrent.Callable<?> doThis) throws Exception
    {
        List<String> said = java.util.Collections.synchronizedList(new ArrayList<>());

        java.util.logging.Handler tap = support.LogTap.messagesInto(said);

        java.util.logging.Logger at = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        at.addHandler(tap);

        try
        {
            doThis.call();
        }
        finally
        {
            at.removeHandler(tap);
        }

        return said;
    }

    /**
     * Return Home offered, as the button offers it once its triage has answered: on the frozen railway every train may
     * be home already.  Gives the times the button is grayed from now on.
     */
    private static List<Boolean> offerReturnHome() throws Exception
    {
        assertTrue((Boolean) Reflect.method(TrainControlUI.class, "awaitReturnHomeTriage", long.class).invoke(ui, 30000L),
            "precondition: the Return Home triage did not settle");

        final JButton button = field("returnHomeButton");

        final List<Boolean> grayed = java.util.Collections.synchronizedList(new ArrayList<>());

        Components.onTheEventThread(() ->
        {
            button.setEnabled(true);

            button.addPropertyChangeListener("enabled", e -> { if (Boolean.FALSE.equals(e.getNewValue())) grayed.add(true); });

            return null;
        });

        return grayed;
    }

    // ---------------------------------------------------------------- doors

    /**
     * MT-1001 steps 1 and 2: with Toggle specified routes ticked and only R1 listed, R1 switched off and R2 on by hand,
     * Start Autonomous Operation switches R1 on again and R2 off, as their right-click menus read.
     *
     * MUTATION: leave the `applyAutonomyRouteActivations()` call out of `Layout.runLocomotives` and this fails.
     */
    @Test
    public void testStartHoldsToTheRouteListOverTheHandSwitches() throws Exception
    {
        onScreen(true);
    }

    /**
     * MT-1001 step 5: with Toggle specified routes unticked, Start leaves the hand switches as they were.
     *
     * MUTATION: in `MarklinControlStation.applyAutonomyRouteActivations`, drop the `isActivateRoutes()` check and this
     * fails.
     */
    @Test
    public void testStartLeavesTheHandSwitchesWithToggleUnticked() throws Exception
    {
        onScreen(false);
    }

    /**
     * Start above the track diagram ends at the diagram's right edge, to the pixel on screen (OB-473), and at the
     * window's narrowest its simulation label fits the strip beside the checkbox in every language (FR-267).
     *
     * MUTATION: give `AutonomyOverlayToggle`'s border a right inset of 4 again, or pad the strip's run button by 200
     * pixels, and this fails.
     */
    @Test
    public void testStartEndsAtTheDiagramsRightEdge() throws Exception
    {
        java.awt.Component diagram = field("LayoutArea");
        java.awt.Dimension was = Components.onTheEventThread(ui::getSize);

        onScreen(() ->
        {
            AbstractButton copy = onTheStrip("ui.main.simulateAutonomy");

            int[] rights = Components.onTheEventThread(() -> new int[] {
                copy.getLocationOnScreen().x + copy.getWidth(), diagram.getLocationOnScreen().x + diagram.getWidth()});

            assertEquals(rights[0], rights[1], "Start does not end at the track diagram's right edge");

            try
            {
                java.util.Map<String, List<String>> misfits = support.LanguageFit.everyLanguage(language ->
                    Components.onTheEventThread(() ->
                    {
                        relabel();
                        ui.setSize(ui.getMinimumSize());
                        ui.validate();

                        javax.swing.JPanel strip = field("autonomyOverlayToggle");
                        java.awt.Component box = strip.getComponent(0);
                        java.awt.Rectangle button = javax.swing.SwingUtilities.convertRectangle(copy.getParent(), copy.getBounds(), strip);
                        List<String> out = new ArrayList<>();

                        System.out.println("FR-267 " + language + " Start at the narrowest window: \"" + copy.getText()
                            + "\" " + button + ", wants " + copy.getPreferredSize().width + ", left part ends at "
                            + (box.getX() + box.getPreferredSize().width) + ", strip " + strip.getWidth());

                        if (!I18n.t("ui.main.simulateAutonomy").equals(copy.getText())) out.add(language + ": " + copy.getText());
                        if (button.width < copy.getPreferredSize().width - support.LanguageFit.SLACK
                            || button.x < box.getX() + box.getPreferredSize().width)
                        {
                            out.add(language + ": Start " + button + " does not fit beside " + box.getBounds());
                        }

                        return out;
                    }));

                for (List<String> found : misfits.values()) assertTrue(found.isEmpty(), "misfits: " + misfits);
            }
            finally
            {
                Components.onTheEventThread(() ->
                {
                    relabel();
                    ui.setSize(was);
                    ui.validate();
                    return null;
                });
            }

            return null;
        });
    }

    /**
     * The autonomy settings' Simulate box shows whether a run simulates and is grayed whatever the mode: ticked in a
     * simulation, unticked out of one, and still grayed once the run gates are refreshed (FR-267).
     *
     * MUTATION: drop the box's `setEnabled(false)` in `AutonomySettingsTab.loadAutoLayoutSettings` and put it back among
     * the controls `TrainControlUI.refreshWhatWaitsForTheTrains` enables, and this fails.
     */
    @Test
    public void testTheSimulateBoxIsGrayedAndFollowsTheSimulation() throws Exception
    {
        javax.swing.JCheckBox box = field("simulate");
        Object tab = field("autonomySettingsTab");
        java.lang.reflect.Method load = Reflect.method(tab.getClass(), "loadAutoLayoutSettings");
        java.util.concurrent.Callable<String> shown = () -> Components.onTheEventThread(() ->
        {
            load.invoke(tab);
            ((AutonomyLifecycle.Main) ui).refreshWhatWaitsForTheTrains();
            return "ticked " + box.isSelected() + ", enabled " + box.isEnabled();
        });

        assertEquals(shown.call(), "ticked true, enabled false", "the box in a simulation");

        Reflect.set(MarklinControlStation.class, model, "simulation", false);

        try
        {
            assertEquals(shown.call(), "ticked false, enabled false", "the box out of a simulation");
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "simulation", true);
            shown.call();
        }
    }

    /** Labels Start as the window does once it knows the mode. */
    private static Object relabel() throws ReflectiveOperationException
    {
        return Reflect.method(TrainControlUI.class, "labelTheStart").invoke(ui);
    }

    /**
     * In a simulation Start above the track diagram and the diagram's item read Simulate Autonomous Operation; out of
     * one, Start Autonomous Operation (FR-267).
     *
     * MUTATION: label Start with `ui.main.startAutonomy` whatever the mode in `TrainControlUI.labelTheStart`, or the
     * item with `autolayout.ui.menuStartAutonomy` in `DiagramAutonomyContextMenu`, and this fails.
     */
    @Test
    public void testStartSaysSimulateInASimulation() throws Exception
    {
        TileKey square = aStationWithATrain();
        JButton start = field("startAutonomy");

        assertEquals(Components.onTheEventThread(start::getText), I18n.t("ui.main.simulateAutonomy"), "Start in a simulation");
        assertNotNull(Components.withText(field("autonomyOverlayToggle"), I18n.t("ui.main.simulateAutonomy")),
            "the strip's Start in a simulation");
        assertNotNull(diagramItem(square, I18n.t("autolayout.ui.menuSimulateAutonomy")));

        Reflect.set(MarklinControlStation.class, model, "simulation", false);

        try
        {
            Components.onTheEventThread(() -> relabel());
            assertEquals(Components.onTheEventThread(start::getText), I18n.t("ui.main.startAutonomy"), "Start out of one");
            assertNotNull(diagramItem(square, I18n.t("autolayout.ui.menuStartAutonomy")));
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "simulation", true);
            Components.onTheEventThread(() -> relabel());
        }
    }

    /**
     * The Autonomy Controls box above the track diagram starts at the diagram's left edge, the look and feel's own
     * inset (3 px in FlatLaf) inside it, at the window's width and a narrower one (OB-521).  The box leads a
     * left-aligned row, so its words (the language) cannot move it.
     *
     * MUTATION: give `AutonomyOverlayToggle`'s border a left inset of 4 again, and this fails.
     */
    @Test
    public void testTheOverlayBoxStartsAtTheDiagramsLeftEdge() throws Exception
    {
        java.awt.Component diagram = field("LayoutArea");

        onScreen(() ->
        {
            AbstractButton box = onTheStrip("autosetup.ui.chkShowAutonomy");

            java.awt.Dimension was = Components.onTheEventThread(() -> ui.getSize());

            try
            {
                for (int width : new int[] {was.width, was.width - 300})
                {
                    int[] lefts = Components.onTheEventThread(() ->
                    {
                        ui.setSize(width, was.height);
                        ui.validate();

                        return new int[] {box.getLocationOnScreen().x, diagram.getLocationOnScreen().x};
                    });

                    assertTrue(Math.abs(lefts[0] - lefts[1]) <= 2, "at width " + width + " the checkbox starts at x "
                        + lefts[0] + ", not at the track diagram's left edge, x " + lefts[1]);
                }
            }
            finally
            {
                Components.onTheEventThread(() ->
                {
                    ui.setSize(was);
                    ui.validate();

                    return null;
                });
            }

            return null;
        });
    }

    /** The strip's button saying this key's text, the track diagram's tab shown and the button on screen. */
    private static AbstractButton onTheStrip(String key) throws Exception
    {
        AbstractButton button = Components.onTheEventThread(() ->
        {
            ((javax.swing.JTabbedPane) field("KeyboardTab")).setSelectedComponent(field("layoutPanel"));

            return Components.withText(field("autonomyOverlayToggle"), I18n.t(key));
        });

        assertNotNull(button, "precondition: the strip above the diagram has no " + I18n.t(key));
        assertTrue(Settle.until(button::isShowing, 30000), "precondition: the strip's " + I18n.t(key)
            + " is not on screen");

        return button;
    }

    /**
     * MT-1001's check with Start as the run's door, the window shown for it: the route list's right-click menu only
     * opens on a window on screen.
     */
    private static void onScreen(boolean toggled) throws Exception
    {
        onScreen(() ->
        {
            support.RouteListDoors.HandSwitched.runAndRead(ui, toggled, "Start", () -> startAnsweredYes());

            return null;
        });
    }

    /** Runs the work with the window on screen, hidden again after: this class's window is otherwise never shown. */
    private static void onScreen(java.util.concurrent.Callable<?> work) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            ui.setVisible(true);

            return null;
        });

        // Left up, as the app's window is: a later question over a hidden window would hang off a closed one
        work.call();
    }

    /** Presses Start, answers its question Yes, and waits for the run; `stopAndTidy` stops it. */
    private static Object startAnsweredYes()
    {
        try (Answering answering = Answering.start(message ->
            Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]))))
        {
            Components.press(start());

            assertTrue(Settle.until(() -> model.getAutoLayout().isAutoRunning(), 30000), "autonomy did not start: "
                + answering.asked());
        }

        return null;
    }

    private interface Pressing
    {
        List<String> press() throws Exception;
    }

    /** Starts the run and stops it gracefully from the diagram's menu, and waits until it rests with nothing held. */
    private static Layout runAndStopFromTheDiagram() throws Exception
    {
        final TileKey square = aStationWithATrain();

        Layout layout = startTheRun(() -> press(diagramItem(square, I18n.t("autolayout.ui.menuSimulateAutonomy")),
            message -> null));

        press(diagramItem(square, I18n.t("autolayout.ui.menuStopAutonomyGracefully")), message -> null);

        assertRestsWithNothingHeld(layout, "the diagram's Gracefully Stop Autonomy");

        return layout;
    }

    /** Starts the run through a door, and waits until autonomy runs with a train under way. */
    private static Layout startTheRun(Pressing door) throws Exception
    {
        Layout layout = model.getAutoLayout();

        List<String> asked = door.press();

        assertTrue(Settle.until(() -> layout.isAutoRunning(), 30000), "autonomy did not start: " + asked);

        assertTrue(Settle.until(() -> !layout.getActiveLocomotives().isEmpty(), Settle.PATIENCE_MS),
            "autonomy started and no train set off: " + asked);

        return layout;
    }

    private static void assertRestsWithNothingHeld(Layout layout, String how)
    {
        assertTrue(Settle.idle(layout, Settle.PATIENCE_MS), "the run did not come to rest after " + how + ": trains under"
            + " way " + layout.getActiveLocomotives().keySet());

        assertFalse(layout.isAutoRunning(), "autonomy still runs after " + how);

        List<String> held = new ArrayList<>();

        for (Edge e : layout.getEdges())
        {
            if (e.isLockHeld(null)) held.add(e.getName());
        }

        assertEquals(held, new ArrayList<String>(), "track is still held after " + how);

        assertTrue(Settle.until(() -> start().isEnabled(), 30000), "Start is not offered again after " + how);
    }

    /** The Autonomy menu's Force End Autonomy, the menu opened as a click opens it, or null; it must be the last item. */
    private static javax.swing.JMenuItem forceEnd()
    {
        return Components.onTheEventThread(() ->
        {
            javax.swing.JMenu autonomy = (javax.swing.JMenu) Components.withText(ui.getJMenuBar(),
                I18n.t("autosetup.ui.menuAutonomy"));

            autonomy.setSelected(true);
            autonomy.setSelected(false);

            java.awt.Component[] items = autonomy.getMenuComponents();
            AbstractButton item = Components.withText(autonomy.getPopupMenu(), I18n.t("autosetup.ui.menuForceEndAutonomy"));

            if (item != null) assertTrue(item == items[items.length - 1], "Force End Autonomy is not the menu's last item");

            return (javax.swing.JMenuItem) item;
        });
    }

    /**
     * Presses Force End Autonomy, answering each question by `rule`, and returns what was asked once the last question
     * has closed and the event thread has done what its answer started: `press` returns once a question is asked.
     */
    private static List<String> forceEndAnswering(java.util.function.Function<String, Answering.Answer> rule,
        int questions) throws Exception
    {
        List<String> asked = press(forceEnd(), rule, questions);

        assertTrue(Settle.until(() -> java.util.Arrays.stream(java.awt.Window.getWindows()).noneMatch(window ->
            window instanceof javax.swing.JDialog && window.isShowing() && Components.all(window,
            javax.swing.JOptionPane.class, null).size() > 0), Settle.PATIENCE_MS), "a question is still open: " + asked);

        Components.settle();

        return asked;
    }

    /**
     * A run whose trains wait for sensors nothing answers, then the power off: trains held part way, as a hand on the
     * track leaves them.  Returns each train under way with its route.
     */
    private static java.util.Map<org.traincontrol.base.Locomotive, List<Edge>> aRunHeldWithThePowerOff() throws Exception
    {
        final Layout layout = aRunHeld();

        powerOffOnceNoRouteIsBeingSet(layout);

        java.util.Map<org.traincontrol.base.Locomotive, List<Edge>> underWay =
            new java.util.HashMap<>(layout.getActiveLocomotives());

        assertFalse(underWay.isEmpty(), "precondition: no train is held under way");

        return underWay;
    }

    /** A run whose trains wait for sensors nothing answers, each under way set off; the power stays on. */
    private static Layout aRunHeld() throws Exception
    {
        final Layout layout = model.getAutoLayout();

        // The station's echoes, so the switches are confirmed with the railway's simulation off
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
        layout.setSimulate(false);

        startTheRun(() -> press(start(), message -> null));

        // Set off with the power on, or a forced end leaves it where it stood; one sent as the power goes off may not
        assertTrue(Settle.until(() -> layout.getActiveLocomotives().keySet().stream().allMatch(train ->
            train.getSpeed() > 0), 30000), "precondition: a train under way did not set off");

        movingAtThePowerOff = layout.getActiveLocomotives().keySet().stream().filter(train -> train.getSpeed() > 0)
            .collect(java.util.stream.Collectors.toSet());

        return layout;
    }

    /** The power off; returns once a route being set as it went has been given back unrun. */
    private static void powerOffOnceNoRouteIsBeingSet(Layout layout) throws Exception
    {
        power(false);

        assertTrue(Settle.until(() -> layout.getLocomotivesToRun().stream().allMatch(train ->
            layout.runs().isAlreadyUnderway(train) == layout.getActiveLocomotives().containsKey(train)), 30000),
            "precondition: a route was still being set with the power off");
    }

    /** The trains a held run had moving just before the power went off. */
    private static java.util.Set<org.traincontrol.base.Locomotive> movingAtThePowerOff;

    /** Where each train not under way stands, by name. */
    private static java.util.Map<String, String> standingTrains(java.util.Set<org.traincontrol.base.Locomotive> underWay)
    {
        java.util.Map<String, String> standing = new java.util.TreeMap<>();

        for (Point point : model.getAutoLayout().getPoints())
        {
            org.traincontrol.base.Locomotive train = point.getCurrentLocomotive();

            if (train != null && !underWay.contains(train))
            {
                standing.put(train.getName(), model.getAutoLayout().getLocomotiveLocation(train).getName());
            }
        }

        return standing;
    }

    /**
     * Force End Autonomy over a held run, answered by `rule`: the run must end at once, each train that was moving at the
     * station it was heading to and the standing ones unmoved.  `after` runs before the held run is let go.
     */
    private static void forceEndAHeldRun(java.util.function.Function<String, Answering.Answer> rule,
        java.util.concurrent.Callable<?> after) throws Exception
    {
        java.util.Map<org.traincontrol.base.Locomotive, List<Edge>> underWay = aRunHeldWithThePowerOff();
        java.util.Map<String, String> standing = standingTrains(underWay.keySet());
        Layout layout = model.getAutoLayout();

        try
        {
            List<String> log = logged(() -> forceEndAnswering(rule, 1));

            assertTrue(Settle.idle(layout, 10000), "Force End Autonomy did not end the run at once: trains under way "
                + layout.getActiveLocomotives().keySet());

            assertFalse(movingAtThePowerOff.isEmpty(), "precondition: no train was moving as the power went off");

            for (org.traincontrol.base.Locomotive train : movingAtThePowerOff)
            {
                Point at = layout.getLocomotiveLocation(train);
                List<Edge> path = underWay.get(train);

                assertEquals(at == null ? null : Layout.withoutArrivalSuffix(at.getName()),
                    Layout.withoutArrivalSuffix(path.get(path.size() - 1).getEnd().getName()),
                    train.getName() + " is not recorded at the station it was heading to");
            }

            assertEquals(standingTrains(underWay.keySet()), standing, "Force End Autonomy moved a standing train");

            assertTrue(log.contains(I18n.t("autolayout.log.runEndedNow")), "the log does not say the run was ended: "
                + log);

            assertRestsWithNothingHeld(layout, "Force End Autonomy");

            assertEquals(forceEnd(), null, "Force End Autonomy is still offered after it ended the run");

            after.call();
        }
        finally
        {
            letTheHeldRunGo();
        }
    }

    /**
     * A run whose trains wait 5 s at departure, the power turned off at once and, if `deadTrack`, their speeds written
     * into the dead track; then OK: every train under way must stay where it started, the rest unmoved.
     */
    private static void forceEndBeforeTheTrainsSetOff(boolean deadTrack) throws Exception
    {
        final Layout layout = model.getAutoLayout();
        final boolean departureWas = layout.isTurnOnFunctionsOnDeparture();

        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
        layout.setSimulate(false);
        layout.setMaxDelay(5);
        layout.setMinDelay(5);
        layout.setTurnOnFunctionsOnDeparture(true);

        try
        {
            startTheRun(() -> press(start(), message -> null));

            powerOffOnceNoRouteIsBeingSet(layout);

            java.util.Map<org.traincontrol.base.Locomotive, List<Edge>> underWay =
                new java.util.HashMap<>(layout.getActiveLocomotives());
            java.util.Map<String, String> standing = standingTrains(underWay.keySet());

            assertTrue(underWay.keySet().stream().allMatch(train -> train.getSpeed() == 0),
                "precondition: a train set off before the power went off");

            if (deadTrack) assertTrue(Settle.until(() -> underWay.keySet().stream().allMatch(train ->
                train.getSpeed() > 0), 30000), "precondition: a train's speed was not written with the power off");

            forceEndAnswering(message -> Answering.press(I18n.t("ui.ok")), 1);

            assertRestsWithNothingHeld(layout, "Force End Autonomy");

            for (java.util.Map.Entry<org.traincontrol.base.Locomotive, List<Edge>> journey : underWay.entrySet())
            {
                Point at = layout.getLocomotiveLocation(journey.getKey());

                assertEquals(at == null ? null : Layout.withoutArrivalSuffix(at.getName()),
                    Layout.withoutArrivalSuffix(journey.getValue().get(0).getStart().getName()),
                    journey.getKey().getName() + ", which had not set off, was moved");
            }

            assertEquals(standingTrains(underWay.keySet()), standing, "Force End Autonomy moved a standing train");
        }
        finally
        {
            letTheHeldRunGo();
            layout.setTurnOnFunctionsOnDeparture(departureWas);
        }
    }

    /** The track power turned off or on as the station's echo turns it, so its epoch moves as on a real railway. */
    private static void power(boolean on) throws Exception
    {
        Reflect.method(MarklinControlStation.class, "setPowerState", boolean.class).invoke(model, on);
        support.SettingsWindow.power(ui, model, on);
    }

    /** Ends whatever a held run left waiting, and turns the power and the echoes back as they were. */
    private static void letTheHeldRunGo() throws Exception
    {
        Layout layout = model.getAutoLayout();

        layout.stopEveryTrainWhereItIs();
        layout.runs().endTheStoppedJourneys();

        MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
        power(true);

        Settle.idle(layout, Settle.PATIENCE_MS);
    }

    /** A route armed to run when a sensor is occupied, which Start asks about. */
    private static void arm() throws Exception
    {
        assertTrue(model.newRoute(ARMED, new ArrayList<>(), 0,
            org.traincontrol.base.Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "precondition: no route made");

        ((org.traincontrol.marklin.MarklinRoute) model.getRoute(ARMED)).enable();
    }

    private static JButton start()
    {
        return field("startAutonomy");
    }

    private static JButton gracefulStop()
    {
        return field("gracefulStop");
    }

    /** The window's component of this field name, as the type the caller asks for. */
    @SuppressWarnings("unchecked")
    private static <T> T field(String name)
    {
        try
        {
            return (T) Reflect.get(TrainControlUI.class, ui, name);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the window has no " + name, e);
        }
    }

    /** A square with a train standing on it, on any page. */
    private static TileKey aStationWithATrain()
    {
        for (TileKey tile : session.trains().placementsAutonomyWillWrite().keySet()) return tile;

        throw new AssertionError("precondition: no train stands on the frozen railway");
    }

    /**
     * An item of the track diagram's right-click menu on a square, the menu built as a right-click builds it: the
     * railway asked first, then the menu made from the answer.
     */
    private static AbstractButton diagramItem(final TileKey square, String text) throws Exception
    {
        javax.swing.JPopupMenu menu = support.StationDoors.diagramMenu(ui, square);

        AbstractButton item = Components.withText(menu, text);

        assertNotNull(item, "precondition: the diagram's menu on " + square + " has no \"" + text + "\"");

        return item;
    }

    /**
     * Presses a button as a click does, answering each question by the rule, and returns what was asked once the click's
     * own work, and the worker it starts, have had their say.
     */
    private static List<String> press(final AbstractButton button,
        java.util.function.Function<String, Answering.Answer> rule) throws Exception
    {
        return press(button, rule, 0);
    }

    /** The same, waiting for this many questions, which the worker posts once it has decided. */
    private static List<String> press(final AbstractButton button,
        java.util.function.Function<String, Answering.Answer> rule, int questions) throws Exception
    {
        try (Answering answering = Answering.start(rule))
        {
            Components.press(button);

            Components.settle();

            answering.awaitAsked(questions, 30000);

            Components.settle();

            return answering.asked();
        }
    }

    private static List<String> said(List<String> asked)
    {
        return new ArrayList<>(asked);
    }
}
