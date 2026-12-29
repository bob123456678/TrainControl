package ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToolTip;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Route;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.autonomy.AutonomySettingsTab;
import org.traincontrol.gui.autonomy.ReturnHomeController;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.DiskState;
import support.Display;
import support.EditorWindow;
import support.FrozenEditor;
import support.Keys;
import support.LanguageFit;
import support.LayoutSandbox;
import support.LogTap;
import support.MainWindow;
import support.PageWindow;
import support.Questions;
import support.Railway;
import support.Reflect;
import support.RouteListDoors;
import support.Settle;
import support.StandingTrain;
import support.StationDoors;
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
    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static JSONObject asOpened;

    /** The route a claim arms, deleted after it. */
    private static final String ARMED = "FR-136 armed route";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the window needs a display");

        FrozenEditor frozen = FrozenEditor.window("live-snapshot");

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

        Components.run(() ->
        {
            session.edits().restoreSetup(asOpened);

            ui.rebuildRunningLayoutFromSetup(false, new LinkedHashSet<>(
                session.trains().placementsAutonomyWillWrite().values()));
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

        List<String> asked = press(start(), pressing("ui.no"), 1);

        assertEquals(asked, Collections.singletonList(I18n.t("route.ui.confirmConditionalRoutesActiveProceed")),
            "Start did not ask about the armed route, or asked more");

        assertStartIsOfferedAgain(" after No");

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

        press(start(), pressing("ui.yes"), 1);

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

        List<String> asked = press(start(), 1);

        assertStartIsOfferedAgain("");

        assertEquals(asked, Collections.singletonList(I18n.t("autolayout.ui.infoPleaseAddLocomotivesToGraph")),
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
        Railway.withOnlyTheseLocomotives(model, Collections.<String>emptyList(), () ->
        {
            model.getAutoLayout().getLocomotivesToRun().clear();

            assertEquals(press(start(), 1), Collections.singletonList(
                I18n.t("error.noLocs")), "Start with an empty database did not say so, or said more");

            assertStartIsOfferedAgain("");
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

        List<String> asked = press(start(), 1);

        assertStartIsOfferedAgain("");

        assertEquals(asked, Collections.singletonList(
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
        Components.run(() ->
        {
            session.fold().setGlobal(setting, value);
            ui.getAutonomyViewerPanel().load(ui.getActiveDiagramConfiguration(), false, false);
        });
        Components.settle();

        assertFalse(model.getAutoLayout().isValid(), "precondition: the loader takes " + setting + " " + value);

        String why = I18n.f("autolayout.ui.errorLayoutStateInvalidRevalidateJson",
            I18n.t(reason).replace(I18n.f("autolayout.errorGenericWithMessage", ""), ""));

        assertEquals(press(start(), 1), Collections.singletonList(why),
            "Start over a refused " + setting + " did not say so, or said more");
        assertStartIsOfferedAgain("");

        final AbstractButton execute = MainWindow.part(ui, "executeTimetable");

        assertEquals(press(execute, 1), Collections.singletonList(why),
            "Execute Timetable over a refused " + setting + " did not say so, or said more");
        assertTrue(Settle.until(execute::isEnabled, 30000), "Execute Timetable is not offered again");

        awaitTheTriage();
        Components.settle();

        List<String> log = LogTap.during(() -> control(KeyEvent.VK_H));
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
        String data = String.join("", Collections.nCopies(400, "{\"a\":1},"))
            + String.join("", Collections.nCopies(400, "a_b/9"));

        for (int i = 1; i <= 50; i++) model.getAutoLayout().invalidate("Point " + i + " " + data + " wrong " + i);

        Dimension[] size = new Dimension[1];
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
            home().refreshReturnHomeButton();
            JToolTip tip = returnHome().createToolTip();
            tip.setTipText(returnHome().getToolTipText());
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
        final JButton button = returnHome();

        offerReturnHome();
        model.getAutoLayout().invalidate("a program said so");

        assertEquals(press(button, 1), Collections.singletonList(
            I18n.f("autolayout.ui.errorLayoutStateInvalidRevalidateJson", "a program said so")), "Return Home, pressed");
        assertFalse(button.isEnabled(), "Return Home is still offered");

        atRest();
        Components.run(() ->
        {
            Reflect.set(ReturnHomeController.class, home(), "returnHomeTriage", null);
            model.getAutoLayout().invalidate("a program said so");
            Reflect.call(ReturnHomeController.class, home(), "paintReturnHomeFromTheAnswer", model.getAutoLayout());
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
        Layout layout = startTheRun();

        press(gracefulStop());

        assertTrue(Reflect.run(ui).stopRequested(), "Graceful Stop's press is not on the run's state");

        assertRestsWithNothingHeld(layout, "Graceful Stop");
    }

    @DataProvider
    public Object[][] runs()
    {
        return new Object[][] {{"Start, then Graceful Stop"}, {"a train sent by hand"}};
    }

    /**
     * Where a run left the trains is in the setup's file as soon as it is over, with no close, and not before: a train
     * under way has no place to write yet (OB-795).
     *
     * MUTATION: in `refreshWhatWaitsForTheTrains`, post no save, and the file has the trains where they set off; save at
     * every refresh (`captureRunningLayout(true)`), and it is written in the middle of the run.
     */
    @Test(dataProvider = "runs")
    public void testWhereARunLeftTheTrainsIsSavedAtItsEnd(String run) throws Exception
    {
        Components.run(ui::captureRunningLayout);

        final Layout layout = model.getAutoLayout();
        final Map<String, String> before = trainsOnDisk();

        assertEquals(before, trainsNow(), "precondition: the setup's file before the run");

        if (run.startsWith("Start"))
        {
            final Locomotive train = startTheRun().getActiveLocomotives().keySet().iterator().next();

            assertTrue(Settle.journeys(train, train.getNumPaths() + 1, Settle.PATIENCE_MS), "precondition: no train arrived");
            Components.settle();
            assertTrue(layout.isAutoRunning(), "precondition: the run is over");
            assertEquals(trainsOnDisk(), before, "the setup's file in the middle of the run");
            press(gracefulStop());
        }
        else
        {
            final List<Edge> path = StandingTrain.aPathThatAsksNothing(ui);

            Components.run(() -> ui.sendATrainByHand(layout, path, path.get(0).getStart().getCurrentLocomotive()));
        }

        assertTrue(Settle.until(() -> !ui.aRunHoldsTheSetup(), Settle.PATIENCE_MS), "precondition: the run is not over: " + run);
        Components.settle();

        assertFalse(trainsNow().equals(before), "precondition: no train is anywhere else after " + run);
        assertEquals(trainsOnDisk(), trainsNow(), "the setup's file after " + run);
    }

    /**
     * A program's run that ends with the autonomy editor open writes none of the editor's unsaved work, which stays
     * unsaved; the editor's Save writes both (OB-795).
     *
     * MUTATION: have `saveWhereTheTrainsStopped` fold without asking for an editor
     * (`runningLayoutSync.captureRunningLayout(false)`), and the edit is in the file.
     */
    @Test
    public void testARunsEndLeavesTheOpenEditorsWorkUnsaved() throws Exception
    {
        final Layout layout = model.getAutoLayout();
        final TileKey station = aStationWithATrain();
        final LayoutEditor editor = openTheAutonomyEditor();
        final Map<String, String> files = DiskState.setup(sandbox.getFolder());

        Components.run(() -> ui.getAutonomySession().stations().setPointNumber(station, "priority", 77, 0));

        final List<Edge> path = StandingTrain.aPathThatAsksNothing(ui);
        final Locomotive train = path.get(0).getStart().getCurrentLocomotive();

        // Long enough for the window to see it run
        layout.setMaxDelay(1);
        layout.setMinDelay(1);
        assertTrue(Settle.drive(layout, train, path, Settle.PATIENCE_MS), "precondition: the train was not sent");
        assertTrue(Settle.idle(layout, Settle.PATIENCE_MS), "precondition: the run did not come to rest");
        Components.settle();

        assertEquals(DiskState.setup(sandbox.getFolder()), files, "the setup's files after a run under the editor");
        assertTrue(ui.getAutonomySession().isDirty(), "the editor's work is no longer marked unsaved");

        press(Components.withText(editor, I18n.t("layout.ui.saveChanges")));
        assertTrue(Settle.until(() -> !editor.isDisplayable(), 30000), "precondition: Save left the editor open");
        Components.settle();
        assertEquals(trainsOnDisk(), trainsNow(), "the setup's file after the editor's Save");
    }

    /**
     * A Java program that has not saved its setup writes yet sends one train after another on the railway it holds: the
     * end of the first trip saves nothing and leaves that railway in place (OB-795).
     *
     * MUTATION: drop the question about a program's writes in `saveWhereTheTrainsStopped`, and the railway is another.
     */
    @Test
    public void testARunsEndLeavesAProgramItsUnsavedWritesAndItsRailway() throws Exception
    {
        final Layout layout = model.getAutoLayout();
        final List<Edge> path = StandingTrain.aPathThatAsksNothing(ui);
        final Locomotive train = path.get(0).getStart().getCurrentLocomotive();
        final Map<String, String> files = DiskState.setup(sandbox.getFolder());

        // As the program's own start leaves it: the station knows its window
        Reflect.set(MarklinControlStation.class, model, "view", ui);

        try
        {
            final AutonomySetup.Station station = model.getAutonomySetup().station(path.get(0).getStart().getName());

            station.setPriority(station.getPriority() + 6);
            assertTrue(session.holdsAProgramsWrites(), "precondition: the write is not the window's to hold");

            // Long enough for the window to see it run
            layout.setMaxDelay(1);
            layout.setMinDelay(1);
            assertTrue(Settle.drive(layout, train, path, Settle.PATIENCE_MS), "precondition: the train was not sent");
            assertTrue(Settle.idle(layout, Settle.PATIENCE_MS), "precondition: the run did not come to rest");
            Components.settle();

            assertSame(model.getAutoLayout(), layout, "the end of a program's trip replaced the railway it holds");
            assertEquals(DiskState.setup(sandbox.getFolder()), files, "the setup's files before the program's save");
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "view", null);
        }
    }

    /** Each train on the railway, with the square it stands on. */
    private static Map<String, String> trainsNow()
    {
        return Components.onTheEventThread(() ->
        {
            Map<String, String> trains = new TreeMap<>();

            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.getCurrentLocomotive() != null) trains.put(point.getCurrentLocomotive().getName(), point.getSquare());
            }

            return trains;
        });
    }

    /** The same, as the setup's file has them. */
    private static Map<String, String> trainsOnDisk() throws Exception
    {
        JSONObject points = DiskState.json(new java.io.File(sandbox.getFolder(), "config/autonomy/configuration-"
            + session.getStore().getActiveConfiguration() + ".json")).getJSONObject("points");
        Map<String, String> trains = new TreeMap<>();

        for (String square : points.keySet())
        {
            JSONObject point = points.getJSONObject(square);

            if (point.has("loc")) trains.put(point.getJSONObject("loc").getString("name"), square);
        }

        return trains;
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
        Layout layout = startTheRun();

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
        Layout layout = startTheRun();

        // Start's end lands after the program's run has claimed the railway
        withTheEventThreadHeld(() ->
        {
            stopsStartsRun(layout);
            layout.runLocomotives();
            assertTrue(layout.isAutoRunning(), "precondition: the program's run did not start");
        });

        Components.settle();
        assertEquals(Components.onTheEventThread(() -> Arrays.asList(start().isEnabled(),
            gracefulStop().isEnabled())), Arrays.asList(false, true), "Start's end gave the run buttons back"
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
        Layout layout = startTheRun();
        final Edge rail = layout.getEdges().stream().filter(edge -> edge.getEnd() != null && edge.getEnd()
            .isDestination() && edge.getEnd().isActive()).findFirst().orElse(null);
        final String key = I18n.t("autolayout.warnAtomicRoutesKeptOn");
        final AtomicBoolean failed = new AtomicBoolean();
        final Logger logger = Logger.getLogger(MarklinControlStation.class.getName());
        final Handler failing = LogTap.failingAt(key.substring(0, key.indexOf("{0}")), failed);

        assertNotNull(rail, "precondition: no rail of his railway reaches a station");

        logger.addHandler(failing);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            // Start's end is asked while Return Home plans
            withTheEventThreadHeld(() ->
            {
                stopsStartsRun(layout);
                rail.setLength(0);
                layout.setAtomicRoutes(false);
                ui.requestReturnToHome();
            });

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
        assertEquals(Components.onTheEventThread(() -> Arrays.asList(start().isEnabled(),
            gracefulStop().isEnabled())), Arrays.asList(true, false), "the run buttons " + when + " (Start,"
            + " Graceful Stop)");
    }

    /** Graceful Stop if it is still offered, then the railway at rest with nothing held. */
    private static void restsAfter(Layout layout, String how) throws Exception
    {
        if (Components.onTheEventThread(() -> gracefulStop().isEnabled())) press(gracefulStop());
        assertRestsWithNothingHeld(layout, how);
    }

    /** Runs this with the event thread held, so what is posted meanwhile runs after it. */
    private static void withTheEventThreadHeld(Components.Action doing) throws Exception
    {
        final CountDownLatch release = new CountDownLatch(1);

        SwingUtilities.invokeLater(() ->
        {
            Settle.await(release, 30, TimeUnit.SECONDS);
        });

        try
        {
            doing.run();
        }
        finally
        {
            release.countDown();
        }
    }

    /** A program's stop of Start's run, waited for until Start's thread no longer waits for the run. */
    private static void stopsStartsRun(Layout layout)
    {
        layout.stopEveryTrainWhereItIs();
        assertTrue(Settle.until(() -> !layout.isRunning() && Settle.noThreadIn("waitWhileItRuns"), 20000),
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
        startTheRun();

        try
        {
            stopUsingAutonomy();
            assertTrue(Settle.until(() -> Settle.noThreadIn("waitWhileItRuns"), 20000), "precondition: Start's run did not end");
            Components.settle();

            assertFalse(Components.onTheEventThread(() -> start().isEnabled()), "Start is offered after Stop Using"
                + " Autonomy, with nothing loaded");
        }
        finally
        {
            putTheSetupBack();
        }
    }

    /**
     * Once Gracefully Stop Autonomy from the diagram's menu has brought every train in, a station's menu is the menu at
     * rest in every group, not half of it (OB-449): Start live, the train's Remove and Autonomy Setup.
     *
     * MUTATION: leave Graceful Stop offered once pressed (drop `this.gracefulStop.setEnabled(false)` in
     * `gracefulStopActionPerformed`), and the menu keeps Start live but loses Remove and Autonomy Setup;
     * or have the menu's Gracefully Stop Autonomy do nothing, and the run never comes to rest.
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

        List<String> live = new ArrayList<>();

        for (AbstractButton item : Components.all(diagramItem(standing, I18n.t("autosetup.ui.menuStationSettings"))
            .getParent(), AbstractButton.class, b -> b.isEnabled())) live.add(item.getText());

        String remove = I18n.f("layout.ui.menuRemoveLocomotive", "#").split("#")[0];

        assertTrue(live.containsAll(Arrays.asList(I18n.t("autosetup.ui.menuAutonomySetup"),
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

        Layout layout = startTheRun();

        JMenuItem item = forceEnd();

        assertNotNull(item, "Force End Autonomy is not offered while the run is on");

        assertEquals(item.getForeground(), Color.RED, "Force End Autonomy is not the other red items' red");

        press(gracefulStop());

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
        startTheRun();

        JMenuItem item = forceEnd();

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
        forceEndThroughThePowerOffButton(() -> startTheRun(), () -> { });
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
        keepingTheTimetable(() ->
        {
            forceEndThroughThePowerOffButton(() -> executeATimetable(), () ->
            {
                Components.press(MainWindow.part(ui, "OnButton"));

                assertTrue(Settle.until(() -> model.getPowerState(), 10000), "ON did not turn the power back on");

                List<String> asked = new ArrayList<>();
                List<String> log = LogTap.during(() ->
                {
                    asked.addAll(executeTimetable());

                    Settle.until(() -> model.getAutoLayout().getTimetable().get(1).isExecuted(), 30000);
                });

                assertTrue(log.contains(I18n.f("autolayout.infoExecutionStartedFromIndex", 2)), "Execute Timetable did"
                    + " not resume at the entry the forced end left unsent: " + log);

                assertEquals(asked, new ArrayList<String>(), "Execute Timetable asked after the forced end");
            });
        });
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
        forceEndWithThePowerOn(() -> startTheRun());
    }

    /**
     * The same during a timetable run, between its two entries.
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, drop `this.model.stopAllLocs();`, and no Stop All is sent.
     */
    @Test
    public void testForceEndDuringATimetableWithThePowerOnStopsTheTrainsThenThePowerAndEndsTheRun() throws Exception
    {
        keepingTheTimetable(() -> forceEndWithThePowerOn(() -> executeATimetable()));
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
            List<String> asked = forceEndAnswering(pressing("ui.cancel"), 1);

            assertEquals(asked, Collections.singletonList(I18n.t("autosetup.ui.confirmForceEndPowerOn")),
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
    private static void forceEndWithThePowerOn(Components.Action run) throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        try
        {
            run.run();

            assertTrue(model.getPowerState(), "precondition: the power is off");

            JMenuItem item = forceEnd();

            assertTrue(item != null && item.isEnabled(), "Force End Autonomy is not live with the power on: "
                + (item == null ? "absent" : item.getToolTipText()));

            List<Integer> sent = sentSystemCommands();
            List<String> asked = new ArrayList<>();
            List<String> log = LogTap.during(() ->
            {
                asked.addAll(forceEndAnswering(pressing("ui.ok"), 1));

                // The end is posted by a worker once the power is off
                Settle.until(() -> !model.getPowerState() && !ui.isAutonomyBusy(), Settle.PATIENCE_MS);
            });

            assertEquals(asked, Collections.singletonList(I18n.t("autosetup.ui.confirmForceEndPowerOn")),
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
        int halt = sent.indexOf(CS2Message.CMD_SYSSUB_HALT);

        assertTrue(halt >= 0 && sent.indexOf(CS2Message.CMD_SYSSUB_STOP) > halt,
            "Stop All was not sent before the power off: " + sent);

        assertFalse(model.getPowerState(), "the power is still on");

        assertTrue(log.contains(I18n.t("autolayout.log.runEndedNow")), "the log does not say the run was ended: " + log);

        assertRestsWithNothingHeld(model.getAutoLayout(), how);
    }

    /** The sub command of each system command sent from now on, in order, until the observer is cleared. */
    private static List<Integer> sentSystemCommands()
    {
        List<Integer> sent = Collections.synchronizedList(new ArrayList<>());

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
    private static void forceEndThroughThePowerOffButton(Components.Action run,
        Components.Action after) throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        try
        {
            run.run();

            Components.press(MainWindow.part(ui, "PowerOff"));

            assertTrue(Settle.until(() -> !model.getPowerState(), 10000), "Power OFF did not turn the power off");

            JMenuItem item = forceEnd();

            assertTrue(item != null && item.isEnabled(), "Force End Autonomy is not live with the power off: "
                + (item == null ? "absent" : item.getToolTipText()));

            List<String> log = LogTap.during(() -> forceEndAnswering(pressing("ui.ok"), 1));

            assertTrue(log.contains(I18n.t("autolayout.log.runEndedNow")), "the log does not say the run was ended: "
                + log);

            assertRestsWithNothingHeld(model.getAutoLayout(), "Force End Autonomy");

            after.run();
        }
        finally
        {
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
            power(true);
        }
    }

    /** Runs a claim that gives the railway a timetable of its own, ends its run and puts the old timetable back. */
    private static void keepingTheTimetable(Components.Action claim) throws Exception
    {
        Layout layout = model.getAutoLayout();
        List<TimetablePath> was = new ArrayList<>(layout.getTimetable());

        try
        {
            claim.run();
        }
        finally
        {
            Settle.gracefully(layout, Settle.PATIENCE_MS);
            layout.setTimetable(was);
        }
    }

    /**
     * A timetable of two standing trains, each to a free station, the second held back a minute; Execute Timetable, and
     * returns once the first has arrived, the run waiting for the second.
     */
    private static void executeATimetable() throws Exception
    {
        Layout layout = model.getAutoLayout();
        List<TimetablePath> entries = new ArrayList<>();

        for (Point from : layout.getPoints())
        {
            if (from.getCurrentLocomotive() == null || !from.isDestination()) continue;

            for (Point to : layout.getPoints())
            {
                List<Edge> way = to.isDestination() && to.getCurrentLocomotive() == null && to != from
                    ? layout.bfs(from, to, null) : null;

                if (way == null || way.isEmpty()) continue;

                entries.add(new TimetablePath(from.getCurrentLocomotive(), way, 0));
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
    }

    /** Presses Execute Timetable, Yes to the armed-routes warning, and returns any other question asked. */
    private static List<String> executeTimetable() throws Exception
    {
        String routes = I18n.t("route.ui.confirmConditionalRoutesActiveProceed");
        List<String> asked = press(MainWindow.part(ui, "executeTimetable"), message -> message.equals(routes)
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
        Map<Locomotive, List<Edge>> underWay = aRunHeldWithThePowerOff();

        try
        {
            List<String> asked = new ArrayList<>();
            List<String> log = LogTap.during(() -> asked.addAll(forceEndAnswering(
                pressing("ui.cancel"), 1)));

            assertEquals(asked, Collections.singletonList(I18n.t("autosetup.ui.confirmForceEnd")),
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
        forceEndAHeldRun(pressing("ui.ok"), () ->
        {
            power(true);

            Layout layout = startTheRun();
            Locomotive train = layout.getActiveLocomotives().keySet().iterator().next();

            assertFalse(Settle.until(() -> !layout.getActiveLocomotives().containsKey(train)
                || layout.getReachedMilestones(train) == null || layout.getReachedMilestones(train).size() > 1, 3000),
                "the new run's " + train.getName() + " passed a sensor nothing answered");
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
        Map<Locomotive, List<Edge>> underWay = aRunHeldWithThePowerOff();
        Layout layout = model.getAutoLayout();

        try
        {
            power(true);

            List<String> log = LogTap.during(() ->
            {
                layout.runs().endTheRunNow();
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
            Components.run(() -> gracefulStop().doClick());

            return Answering.press(I18n.t("ui.ok"));
        }, () -> { });
    }

    /**
     * A run the API stops while the question is open, and which comes to rest, is left as it ended when OK is pressed:
     * nothing is asked or logged and Start is offered, though the power came back on meanwhile.
     *
     * MUTATION: in `TrainControlUI.forceEndAgreed`, drop `(powerOn || isAutonomyBusy())`, and OK asks once more.
     */
    @Test
    public void testForceEndAfterTheRunEndedLeavesItAlone() throws Exception
    {
        Layout layout = startTheRun();

        power(false);

        try
        {
            List<String> asked = new ArrayList<>();
            List<String> log = LogTap.during(() -> asked.addAll(forceEndAnswering(message ->
            {
                try
                {
                    ui.requestStopAutonomy();

                    assertTrue(Settle.idle(layout, Settle.PATIENCE_MS), "the run the API stopped did not come to rest");

                    power(true);
                }
                catch (Exception e)
                {
                    throw new AssertionError("the API could not stop the run", e);
                }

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
            List<String> log = LogTap.during(() ->
            {
                asked.addAll(powerOnAtThePlainQuestion(Answering.press(I18n.t("ui.ok")),
                    () -> !model.getPowerState() && !ui.isAutonomyBusy()));
            });

            assertEquals(asked, Arrays.asList(I18n.t("autosetup.ui.confirmForceEnd"),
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

            assertEquals(asked, Arrays.asList(I18n.t("autosetup.ui.confirmForceEnd"),
                I18n.t("autosetup.ui.confirmForceEndPowerOn")), "OK with the power back on did not ask the power-on question");
            assertFalse(sent.contains(CS2Message.CMD_SYSSUB_HALT)
                || sent.contains(CS2Message.CMD_SYSSUB_STOP),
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
        BooleanSupplier done) throws Exception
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
            Settle.until(() -> Arrays.stream(Window.getWindows()).noneMatch(window ->
                window instanceof JDialog && window.isShowing()), Settle.PATIENCE_MS);
            Components.settle();
            return new ArrayList<>(answering.asked());
        }
    }

    /**
     * The run over while the power-on question was open: its OK still stops a train driven by hand and turns the power off,
     * as the question says (OB-855).
     *
     * MUTATION: in `TrainControlUI.forceEndAgreed`, leave out `powerOn ||`, and OK does nothing.
     */
    @Test
    public void testForceEndWithThePowerOnStopsTheTrainsWhereTheRunHasEnded() throws Exception
    {
        startTheRun();

        assertForceEndStopsATrainDrivenByHand(() ->
        {
            ui.requestStopAutonomy();

            assertTrue(Settle.idle(model.getAutoLayout(), Settle.PATIENCE_MS), "the run did not come to rest");
        });
    }

    /**
     * The power gone while the power-on question was open: its OK still sends Stop All, or a train driven by hand would
     * drive on once the power is back (OB-855).
     *
     * MUTATION: in `TrainControlUI.forceEndAutonomy`, read the power again in place of `stopping`, and no Stop All is sent.
     */
    @Test
    public void testForceEndSendsStopAllWhereThePowerWentOffAtItsQuestion() throws Exception
    {
        aRunHeld();

        assertForceEndStopsATrainDrivenByHand(() -> power(false));
    }

    /**
     * Drives a train of no run by hand and presses Force End with the power on, runs `meanwhile` while the question is open
     * and presses its OK: Stop All before the power off, that train at 0, the power off and nothing left running.
     */
    private static void assertForceEndStopsATrainDrivenByHand(Components.Action meanwhile) throws Exception
    {
        final Locomotive driven = model.getLocList().stream().map(model::getLocByName).filter(train ->
            model.getAutoLayout().getLocomotiveLocation(train) == null).findFirst().get();

        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
        driven.setSpeed(30);
        List<Integer> sent = sentSystemCommands();

        try
        {
            List<String> asked = forceEndAnswering(message ->
            {
                try
                {
                    meanwhile.run();
                }
                catch (Exception e)
                {
                    throw new AssertionError("what happens at the question failed", e);
                }

                return Answering.press(I18n.t("ui.ok"));
            }, 1);

            assertEquals(asked, Collections.singletonList(I18n.t("autosetup.ui.confirmForceEndPowerOn")),
                "Force End Autonomy with the power on did not ask once");

            Settle.until(() -> driven.getSpeed() == 0 && !model.getPowerState() && !ui.isAutonomyBusy(), 10000);

            int halt = sent.indexOf(CS2Message.CMD_SYSSUB_HALT);

            assertTrue(halt >= 0 && sent.indexOf(CS2Message.CMD_SYSSUB_STOP) > halt,
                "Stop All was not sent before the power off: " + sent);
            assertEquals(driven.getSpeed(), 0, "the train driven by hand drives on");
            assertFalse(model.getPowerState() || ui.isAutonomyBusy(), "the power is on or the run goes on");
        }
        finally
        {
            model.setSentMessageObserver(null);
            driven.setSpeed(0);
            letTheHeldRunGo();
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

            assertEquals(asked, Arrays.asList(I18n.t("autosetup.ui.confirmForceEndPowerOn"),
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
            final AtomicInteger underWay = MainWindow.part(ui, "refreshesUnderWay");

            Components.run(() -> ui.layoutEditingCompleteFromTheEditor());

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
            final LayoutEditor editor = openTheAutonomyEditor();
            final Object before = sessionNow();

            aPageChangedOnDisk();

            press(Components.withText(editor, I18n.t("layout.ui.saveChanges")));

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
        void run(LayoutPopupWindow page) throws Exception;
    }

    /**
     * Opens a page window, starts the run and waits until the window shows a path, then hands over; closes the window
     * and puts the setup back loaded afterwards.
     */
    private static void throughAPageWindow(InAPageWindow claim) throws Exception
    {
        LayoutPopupWindow page = null;

        try
        {
            final LayoutPopupWindow opened = page = PageWindow.open(ui);

            startTheRun();

            assertTrue(Settle.until(() -> squaresShowing(opened, true) > 0, 30000), "precondition: the page window shows"
                + " no train's path during the run");

            claim.run(opened);
        }
        finally
        {
            PageWindow.close(page);

            putTheSetupBack();
        }
    }

    /** Lets the run rest, does `between`, and asserts the page window shows the next run's path. */
    private static void theNextRunShowsIn(LayoutPopupWindow page, String how, InAPageWindow between)
        throws Exception
    {
        press(gracefulStop());

        assertTrue(Settle.idle(model.getAutoLayout(), Settle.PATIENCE_MS), "precondition: the first run did not rest");

        between.run(page);

        startTheRun();

        // Every square the registry published a path for, and only those
        assertTrue(Settle.until(() -> squaresShowing(page, true) > 0 && squaresShowing(page, true) == pathPublishedIn(page),
            30000), "a page window " + how + " shows no train's path in the next run (OB-519): it shows "
            + squaresShowing(page, true) + " squares of the " + pathPublishedIn(page) + " published, the main window "
            + squaresShowing(ui, true) + " of " + pathPublishedIn(ui));
    }

    /** The autonomy editor, opened on the main page as the Autonomy menu opens it. */
    private static LayoutEditor openTheAutonomyEditor() throws Exception
    {
        SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage("1 - Main"));

        assertTrue(Components.waitFor(() -> EditorWindow.editorOn("1 - Main") != null
            && EditorWindow.editorOn("1 - Main").isShowing(), 60000), "precondition: the autonomy editor did not open");

        Components.settle();

        return EditorWindow.editorOn("1 - Main");
    }

    /**
     * A label's text changed in a page's file on disk and the pages read again, then what a sync ends with: the windows
     * drawn again and the follow, which the editor open must hold back.  The file is put back after, the pages not
     * read again, so each call writes a text of its own.
     */
    private static void aPageChangedOnDisk() throws Exception
    {
        final Path file = sandbox.getFolder().toPath().resolve("config/gleisbilder/1 - Main.cs2");
        final byte[] asItWas = Files.readAllBytes(file);
        final String text = new String(asItWas, StandardCharsets.ISO_8859_1);
        final Object before = sessionNow();

        assertTrue(text.contains(".text=Inner Loop"), "precondition: the page has no label Inner Loop");

        try
        {
            Files.write(file, text.replace(".text=Inner Loop", ".text=Inner Loop " + System.nanoTime())
                .getBytes(StandardCharsets.ISO_8859_1));

            final LayoutDiagram shown = Components.onTheEventThread(() -> ui.shownDiagram());

            model.refreshLayouts();

            // As a sync ends: the windows drawn again at once, the follow posted
            Components.run(() -> ui.redrawRouteSquaresOrRebuild(shown));

            Settle.theDiagram(ui);
        }
        finally
        {
            Files.write(file, asItWas);
        }

        assertTrue(MainWindow.<Boolean>part(ui, "pagesToFollow"),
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
        final Layout layout = startTheRun();

        try
        {
            press(gracefulStop());
            assertTrue(layout.isRunning(), "precondition: the trains came to rest before Stop Using Autonomy");

            stopUsingAutonomy();
            assertTrue(Settle.until(() -> Settle.noThreadIn("waitWhileItRuns"), 20000), "precondition: Graceful Stop's worker did not"
                + " end");
            Components.settle();

            assertFalse(Components.onTheEventThread(() -> start().isEnabled()), "Start is offered after Stop Using"
                + " Autonomy during a Graceful Stop, with nothing loaded");
        }
        finally
        {
            putTheSetupBack();
        }
    }

    /** Stop Using Autonomy, as the Autonomy menu's item does it, answering Yes to stopping the trains. */
    private static void stopUsingAutonomy() throws Exception
    {
        try (Answering answering = Answering.start(pressing("ui.yes")))
        {
            SwingUtilities.invokeLater(() -> ui.autonomyLifecycle().unloadAutonomy());

            assertTrue(Settle.until(() -> ui.getActiveDiagramConfiguration() == null, 30000), "precondition: Stop Using"
                + " Autonomy left a setup loaded: " + answering.asked());

            Components.settle();
        }
    }

    /** The setup loaded again if a claim left none, and the window's session, new after a reset, for the other claims. */
    private static void putTheSetupBack() throws Exception
    {
        if (ui.getActiveDiagramConfiguration() == null) loadAgain();

        session = ui.getAutonomySession();
    }

    /** Loads the setup the class opened with, as choosing it in the Autonomy menu does, simulated. */
    private static void loadAgain() throws Exception
    {
        final String name = session.getStore().getActiveConfiguration();

        Components.run(() -> ui.getAutonomyViewerPanel().load(name, false));

        assertTrue(Settle.until(() -> name.equals(ui.getActiveDiagramConfiguration()), 30000), "precondition: " + name
            + " did not load");

        Components.settle();

        Settle.simulate(model.getAutoLayout());
    }

    /** How many of a window's squares show a path ahead (`ahead`), or anything of a run at all. */
    private static int squaresShowing(Window window, boolean ahead)
    {
        return squaresWhere(window, (key, shown) -> shown != null && (!ahead || ahead(shown)));
    }

    /** How many of a window's squares the registry last published a path ahead for. */
    private static int pathPublishedIn(Window window)
    {
        return squaresWhere(window, (key, shown) -> key != null && ahead(ui.getDiagramTileRegistry().overlayAt(key)));
    }

    /** How many of a window's squares pass `which`, given each one's square and what it shows. */
    private static int squaresWhere(Window window,
        BiPredicate<TileKey, TileOverlay> which)
    {
        return Components.onTheEventThread(() ->
        {
            int count = 0;

            for (LayoutLabel square
                : Components.all(window, LayoutLabel.class, label -> true))
            {
                if (which.test((TileKey) Reflect.get(LayoutLabel.class, square, "square"),
                    (TileOverlay) Reflect.get(LayoutLabel.class, square,
                    "autonomyOverlay"))) count++;
            }

            return count;
        });
    }

    private static boolean ahead(TileOverlay overlay)
    {
        return overlay != null && overlay.getSegments().stream().anyMatch(each ->
            each.getState() == TileOverlay.State.ACTIVE);
    }

    /** The captions on screen drawn as a destination (a caption with no text draws nothing), with their windows. */
    private static List<String> orangeCaptions()
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new ArrayList<>();

            for (Window window : Window.getWindows())
            {
                if (!window.isShowing()) continue;

                for (JLabel caption : Components.all(window, JLabel.class, label ->
                    label.isShowing() && label.getText() != null && !label.getText().isEmpty()
                    && StationCaption.isDestination(label.getBackground())))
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
        startTheRun(() -> control(KeyEvent.VK_G));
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
        Layout layout = startTheRun();

        control(KeyEvent.VK_Q);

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
        final Object claims = claimsOn(layout);
        final Component keys = keyboard();

        try (Answering answering = Answering.start(message -> null))
        {
            Components.onTheEventThread(() ->
            {
                start().doClick(0);
                for (KeyListener each : keys.getKeyListeners()) each.keyPressed(controlAnd(keys, KeyEvent.VK_Q));
                return start().isEnabled();
            });
            Settle.until(() -> start().isEnabled() || layout.isAutoRunning(), 15000);
            Components.settle();
            assertEquals(claimsOn(layout), claims, "Start claimed a run after Control+Q: "
                + answering.asked());
        }
        assertRestsWithNothingHeld(layout, "Control+Q just after Start");
    }

    /**
     * Control+G with the power off asks on screen, once, to turn it on, as Start does (MT-1048); Cancel starts nothing.
     *
     * MUTATION: refuse the power in `whyNoTrainMayBeSent` again, and it is a message.
     */
    @Test
    public void testControlGWithThePowerOffAsksOnScreen() throws Exception
    {
        MainWindow.power(ui, model, false);

        try
        {
            assertEquals(control(KeyEvent.VK_G, pressing("ui.cancel")), Collections.singletonList(
                I18n.t("autolayout.ui.confirmPowerOnToStart")), "Control+G with the power off did not ask on screen, once");

            assertFalse(model.getAutoLayout().isAutoRunning(), "Control+G started the run with the power off");
        }
        finally
        {
            MainWindow.power(ui, model, true);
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

        Components.run(() ->
        {
            session.getStore().setPointName(station, "");
            session.rebuild();
        });

        Components.settle();

        assertTrue(Components.onTheEventThread(() -> ui.autonomyHasErrors()), "precondition: the setup has no error");

        String why = Components.onTheEventThread(() -> MainWindow.<String>call(ui, "whyAutonomyWillNotStart"));

        assertEquals(control(KeyEvent.VK_G), Collections.singletonList(why),
            "Control+G over a setup with errors did not say why on screen, once");
        assertFalse(model.getAutoLayout().isAutoRunning(), "Control+G started the run over a setup with errors");
    }

    /**
     * Control+G held with the power off asks once: repeats of Control+G and Control+H that reach the key table while
     * the question is up show nothing more.
     *
     * MUTATION: drop `powerAsked ||` from `returnHomeByKey`, and the repeat asks about Return Home over it.
     */
    @Test
    public void testControlGHeldAsksOnce() throws Exception
    {
        MainWindow.power(ui, model, false);

        try
        {
            offerReturnHome();

            final AtomicBoolean repeated = new AtomicBoolean();

            List<String> asked = control(KeyEvent.VK_G, message ->
            {
                if (repeated.compareAndSet(false, true)) repeat(keyboard(), KeyEvent.VK_G, KeyEvent.VK_H);

                return Answering.press(I18n.t("ui.cancel"));
            });

            assertEquals(asked, Collections.singletonList(I18n.t("autolayout.ui.confirmPowerOnToStart")),
                "Control+G held said more over its own message");
        }
        finally
        {
            MainWindow.power(ui, model, true);
        }
    }

    /**
     * Control+G on a page window with the power off asks over that window, once: repeats on the page and on the main
     * window show nothing more.
     *
     * MUTATION: `ui` for `ui.dialogParent()` in `RunGates.refusedToSendATrain`, and the question hangs off the main
     * window.
     */
    @Test
    public void testControlGOnAPageWindowAsksOverItOnce() throws Exception
    {
        MainWindow.power(ui, model, false);

        LayoutPopupWindow page = null;

        try
        {
            final LayoutPopupWindow opened = page = PageWindow.open(ui);

            final AtomicBoolean repeated = new AtomicBoolean();

            try (Answering answering = Answering.start(message ->
            {
                if (repeated.compareAndSet(false, true))
                {
                    repeat(opened, KeyEvent.VK_G, KeyEvent.VK_H);
                    repeat(keyboard(), KeyEvent.VK_G);
                }

                return Answering.press(I18n.t("ui.cancel"));
            }))
            {
                repeat(opened, KeyEvent.VK_G);

                answering.awaitAsked(2, 3000);

                Components.settle();

                assertEquals(answering.asked(), Collections.singletonList(I18n.t("autolayout.ui.confirmPowerOnToStart")),
                    "Control+G on a page window did not ask once");

                assertSame(answering.questions().get(0).owner, opened, "the question hangs off another window");
            }
        }
        finally
        {
            PageWindow.close(page);

            MainWindow.power(ui, model, true);
        }
    }

    /**
     * Control+H with the power off and Return Home offered (the power does not gray it) asks its own question, then to
     * turn the power on, as the button does; Cancel sets nothing off.
     *
     * MUTATION: read any answer of `TrackPower.ask` as its yes in `RunGates.offerThePower`, and the trains go home.
     */
    @Test
    public void testControlHWithThePowerOffAsksOnScreen() throws Exception
    {
        MainWindow.power(ui, model, false);

        try
        {
            List<Boolean> grayed = offerReturnHome();

            String home = I18n.t("autolayout.ui.confirmReturnToHome");

            assertEquals(control(KeyEvent.VK_H, message -> Answering.press(home.equals(message) ? Questions.YES
                : I18n.t("ui.cancel"))), Arrays.asList(home, I18n.t("autolayout.ui.confirmPowerOnToStart")),
                "Control+H with the power off did not ask on screen, once");

            assertEquals(grayed, new ArrayList<Boolean>(), "Control+H with the power off set off for home");
        }
        finally
        {
            MainWindow.power(ui, model, true);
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
        AtomicInteger sending = (AtomicInteger) Reflect.get(Layout.class, model.getAutoLayout(), "locomotiveThreads");

        for (String busy : new String[] {"Return Home planning", "a hand send", "a run"})
        {
            if (busy.startsWith("Return")) Reflect.setRun(ui, "stagingFlowActive", true);
            else if (busy.startsWith("a hand")) sending.incrementAndGet();
            else startTheRun();

            boolean offered = start().isEnabled();

            // The log drops a line that repeats the one before it
            model.log("FR-200 " + busy);

            try (Answering answering = Answering.start(message -> null))
            {
                List<String> said = LogTap.during(() -> pressControlAnd(KeyEvent.VK_G));

                // Start's worker says its refusals a moment later
                answering.awaitAsked(1, 3000);

                assertEquals(answering.asked(), new ArrayList<String>(), "Control+G during " + busy + " asked something");

                assertTrue(said.contains(running()), "Control+G during " + busy + " did not say why: " + said);

                assertEquals(start().isEnabled(), offered, "Control+G during " + busy + " pressed Start");
            }
            finally
            {
                if (busy.startsWith("Return")) Reflect.setRun(ui, "stagingFlowActive", false);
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

        final String home = whyNotHome(HomeStaging.Outcome.ALREADY_HOME);

        Components.run(() -> ((AutonomyLifecycle.Main) ui).disableReturnHome(home));

        final JButton button = returnHome();

        assertFalse(button.isEnabled(), "Return Home refused left the button offered");

        assertTrue(button.getToolTipText().contains(home), "the grayed button does not give the reason: "
            + button.getToolTipText());

        List<String> asked = new ArrayList<>();

        List<String> said = LogTap.during(() -> asked.addAll(control(KeyEvent.VK_H)));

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
            pressing("ui.no")),
            Collections.singletonList(I18n.t("autolayout.ui.confirmReturnToHome")),
            "Control+H did not ask first, or asked more");

        assertEquals(grayed, new ArrayList<Boolean>(), "Control+H answered No set off for home");

        try (Answering answering = Answering.start(message -> null))
        {
            pressControlAnd(KeyEvent.VK_H);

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

        final AtomicBoolean repeated = new AtomicBoolean();

        List<String> asked = control(KeyEvent.VK_H, message ->
        {
            // The repeat, delivered while the question is up and before it is answered
            if (repeated.compareAndSet(false, true)) SwingUtilities.invokeLater(() ->
                keyboard().dispatchEvent(controlAnd(keyboard(), KeyEvent.VK_H)));

            return Answering.press(Questions.NO);
        });

        assertEquals(asked, Collections.singletonList(I18n.t("autolayout.ui.confirmReturnToHome")),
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
        startTheRun();

        List<String> asked = new ArrayList<>();

        List<String> said = LogTap.during(() -> asked.addAll(control(KeyEvent.VK_H)));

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
        assertTrue(Components.onTheEventThread(gracefulStop()::getToolTipText).endsWith("(Ctrl+Q)."),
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

        startTheRun();

        assertKey(diagramItem(square, I18n.t("autolayout.ui.menuStopAutonomyGracefully")), "stop autonomy gracefully");
    }

    private static void assertKey(AbstractButton item, String row)
    {
        KeyStroke keys = TrainControlUI.KeyShortcuts.named(row).stroke();

        assertEquals(((JMenuItem) item).getAccelerator(), keys, item.getText() + " does not show " + row);

        assertEquals(item.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(keys), "none",
            item.getText() + " acts on its key itself");
    }

    /** Presses Control and a key on the window, closing whatever it asks, and gives what it asked. */
    private static List<String> control(int key) throws Exception
    {
        return control(key, message -> null);
    }

    /** Presses Control and a key on the window, answering by the rule, and gives what it asked. */
    private static List<String> control(int key, Function<String, Answering.Answer> rule)
        throws Exception
    {
        try (Answering answering = Answering.start(rule))
        {
            pressControlAnd(key);

            Components.settle();

            return answering.asked();
        }
    }

    /** The press itself, with the window on screen: the focus manager drops a key for a window that is not showing. */
    private static void pressControlAnd(int key) throws Exception
    {
        onScreen(() ->
        {
            Keys.press(keyboard(), key, InputEvent.CTRL_DOWN_MASK);
        });
    }

    /** Control and this key pressed on a component. */
    private static KeyEvent controlAnd(Component on, int key)
    {
        return new KeyEvent(on, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), InputEvent.CTRL_DOWN_MASK, key, (char) key);
    }

    /**
     * Control and these keys as a held key's repeats reach the component's own listeners, posted, so a repeat sent while
     * a message is up lands before it is answered: past the modal message, which keeps one posted through the queue.
     */
    private static void repeat(Component on, int... keys)
    {
        SwingUtilities.invokeLater(() ->
        {
            for (int key : keys) for (KeyListener each : on.getKeyListeners()) each.keyPressed(controlAnd(on, key));
        });
    }

    /** The window's Return Home controller, which words its outcomes. */
    private static ReturnHomeController home()
    {
        return MainWindow.part(ui, "returnHomeController");
    }

    /** What the program says of a trip home that comes to this. */
    private static String whyNotHome(HomeStaging.Outcome outcome)
    {
        return Reflect.call(ReturnHomeController.class, home(), "describeStagingOutcome", outcome, null);
    }

    /** The sentence for trains running, as Return Home's button says it. */
    private static String running()
    {
        return whyNotHome(HomeStaging.Outcome.LOCOMOTIVES_RUNNING);
    }

    /**
     * Return Home offered, as the button offers it once its triage has answered: on the frozen railway every train may
     * be home already.  Gives the times the button is grayed from now on.
     */
    private static List<Boolean> offerReturnHome() throws Exception
    {
        awaitTheTriage();

        final JButton button = returnHome();

        final List<Boolean> grayed = Collections.synchronizedList(new ArrayList<>());

        Components.run(() ->
        {
            button.setEnabled(true);

            button.addPropertyChangeListener("enabled", e -> { if (Boolean.FALSE.equals(e.getNewValue())) grayed.add(true); });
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
        startHoldsToTheRouteList(true);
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
        startHoldsToTheRouteList(false);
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
        Component diagram = MainWindow.part(ui, "LayoutArea");
        Dimension was = Components.onTheEventThread(ui::getSize);

        onScreen(() ->
        {
            AbstractButton copy = onTheStrip("ui.main.simulateAutonomy");

            int[] rights = Components.onTheEventThread(() -> new int[] {
                copy.getLocationOnScreen().x + copy.getWidth(), diagram.getLocationOnScreen().x + diagram.getWidth()});

            assertEquals(rights[0], rights[1], "Start does not end at the track diagram's right edge");

            try
            {
                Map<String, List<String>> misfits = LanguageFit.everyLanguage(language ->
                    Components.onTheEventThread(() ->
                    {
                        relabel();
                        ui.setSize(ui.getMinimumSize());
                        ui.validate();

                        JPanel strip = MainWindow.part(ui, "autonomyOverlayToggle");
                        Component box = strip.getComponent(0);
                        Rectangle button = SwingUtilities.convertRectangle(copy.getParent(), copy.getBounds(), strip);
                        List<String> out = new ArrayList<>();

                        System.out.println("FR-267 " + language + " Start at the narrowest window: \"" + copy.getText()
                            + "\" " + button + ", wants " + copy.getPreferredSize().width + ", left part ends at "
                            + (box.getX() + box.getPreferredSize().width) + ", strip " + strip.getWidth());

                        if (!I18n.t("ui.main.simulateAutonomy").equals(copy.getText())) out.add(language + ": " + copy.getText());
                        if (button.width < copy.getPreferredSize().width - LanguageFit.SLACK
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
                Components.run(() ->
                {
                    relabel();
                    ui.setSize(was);
                    ui.validate();
                });
            }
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
        JCheckBox box = MainWindow.part(ui, "simulate");
        Callable<String> shown = () -> Components.onTheEventThread(() ->
        {
            Reflect.call(AutonomySettingsTab.class, ui.autonomySettingsTab(), "loadAutoLayoutSettings");
            ((AutonomyLifecycle.Main) ui).refreshWhatWaitsForTheTrains();
            return "ticked " + box.isSelected() + ", enabled " + box.isEnabled();
        });

        assertEquals(shown.call(), "ticked true, enabled false", "the box in a simulation");

        theStationSimulates(false);

        try
        {
            assertEquals(shown.call(), "ticked false, enabled false", "the box out of a simulation");
        }
        finally
        {
            theStationSimulates(true);
            shown.call();
        }
    }

    /** Labels Start as the window does once it knows the mode. */
    private static void relabel()
    {
        MainWindow.call(ui, "labelTheStart");
    }

    private static void theStationSimulates(boolean on) throws Exception
    {
        Reflect.set(MarklinControlStation.class, model, "simulation", on);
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
        JButton start = start();

        assertEquals(Components.onTheEventThread(start::getText), I18n.t("ui.main.simulateAutonomy"), "Start in a simulation");
        assertNotNull(Components.withText(MainWindow.part(ui, "autonomyOverlayToggle"), I18n.t("ui.main.simulateAutonomy")),
            "the strip's Start in a simulation");
        assertNotNull(diagramItem(square, I18n.t("autolayout.ui.menuSimulateAutonomy")));

        theStationSimulates(false);

        try
        {
            Components.run(() -> relabel());
            assertEquals(Components.onTheEventThread(start::getText), I18n.t("ui.main.startAutonomy"), "Start out of one");
            assertNotNull(diagramItem(square, I18n.t("autolayout.ui.menuStartAutonomy")));
        }
        finally
        {
            theStationSimulates(true);
            Components.run(() -> relabel());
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
        Component diagram = MainWindow.part(ui, "LayoutArea");

        onScreen(() ->
        {
            AbstractButton box = onTheStrip("autosetup.ui.chkShowAutonomy");

            Dimension was = Components.onTheEventThread(() -> ui.getSize());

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
                Components.run(() ->
                {
                    ui.setSize(was);
                    ui.validate();
                });
            }
        });
    }

    /** The strip's button saying this key's text, the track diagram's tab shown and the button on screen. */
    private static AbstractButton onTheStrip(String key) throws Exception
    {
        Components.select(MainWindow.<Component>part(ui, "layoutPanel"));

        AbstractButton button = Components.onTheEventThread(() -> Components.withText(
            MainWindow.part(ui, "autonomyOverlayToggle"), I18n.t(key)));

        assertNotNull(button, "precondition: the strip above the diagram has no " + I18n.t(key));
        assertTrue(Settle.until(button::isShowing, 30000), "precondition: the strip's " + I18n.t(key)
            + " is not on screen");

        return button;
    }

    /**
     * MT-1001's check with Start as the run's door, the window shown for it: the route list's right-click menu only
     * opens on a window on screen.
     */
    private static void startHoldsToTheRouteList(boolean toggled) throws Exception
    {
        onScreen(() ->
        {
            RouteListDoors.HandSwitched.runAndRead(ui, toggled, "Start", () ->
            {
                startAnsweredYes();
                return null;
            });
        });
    }

    /** Runs the work with the window on screen; until then this class's window is hidden. */
    private static void onScreen(Components.Action work) throws Exception
    {
        Components.run(() -> ui.setVisible(true));

        // Left up, as the app's window is: a later question over a hidden window would hang off a closed one
        work.run();
    }

    /** Presses Start, answers its question Yes, and waits for the run; `stopAndTidy` stops it. */
    private static void startAnsweredYes()
    {
        try (Answering answering = Answering.start(pressing("ui.yes")))
        {
            Components.press(start());

            assertTrue(Settle.until(() -> model.getAutoLayout().isAutoRunning(), 30000), "autonomy did not start: "
                + answering.asked());
        }
    }

    /** The answer that presses this button of any question. */
    private static Function<String, Answering.Answer> pressing(String button)
    {
        return message -> Answering.press(I18n.t(button));
    }

    private interface Pressing
    {
        List<String> press() throws Exception;
    }

    /** Starts the run and stops it gracefully from the diagram's menu, and waits until it rests with nothing held. */
    private static Layout runAndStopFromTheDiagram() throws Exception
    {
        final TileKey square = aStationWithATrain();

        Layout layout = startTheRun(() -> press(diagramItem(square, I18n.t("autolayout.ui.menuSimulateAutonomy"))));

        press(diagramItem(square, I18n.t("autolayout.ui.menuStopAutonomyGracefully")));

        assertRestsWithNothingHeld(layout, "the diagram's Gracefully Stop Autonomy");

        return layout;
    }

    /** Starts the run through a door, and waits until autonomy runs with a train under way. */
    private static Layout startTheRun() throws Exception
    {
        return startTheRun(() -> press(start()));
    }

    /** The same, started another way. */
    private static Layout startTheRun(Pressing door) throws Exception
    {
        Layout layout = model.getAutoLayout();

        List<String> asked = door.press();

        assertTrue(Settle.until(() -> layout.isAutoRunning(), 30000), "autonomy did not start: " + asked);

        assertTrue(Settle.until(() -> !layout.getActiveLocomotives().isEmpty(), Settle.PATIENCE_MS),
            "autonomy started and no train set off: " + asked);

        return layout;
    }

    private static void assertStartIsOfferedAgain(String when)
    {
        assertTrue(Settle.until(() -> start().isEnabled(), 30000), "Start is not offered again" + when);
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

        assertStartIsOfferedAgain(" after " + how);
    }

    /** The Autonomy menu's Force End Autonomy, the menu opened as a click opens it, or null; it must be the last item. */
    private static JMenuItem forceEnd()
    {
        return Components.onTheEventThread(() ->
        {
            JMenu autonomy = MainWindow.menu(ui, "autosetup.ui.menuAutonomy");

            autonomy.setSelected(true);
            autonomy.setSelected(false);

            Component[] items = autonomy.getMenuComponents();
            AbstractButton item = Components.withText(autonomy.getPopupMenu(), I18n.t("autosetup.ui.menuForceEndAutonomy"));

            if (item != null) assertTrue(item == items[items.length - 1], "Force End Autonomy is not the menu's last item");

            return (JMenuItem) item;
        });
    }

    /**
     * Presses Force End Autonomy, answering each question by `rule`, and returns what was asked once the last question
     * has closed and the event thread has done what its answer started: `press` returns once a question is asked.
     */
    private static List<String> forceEndAnswering(Function<String, Answering.Answer> rule,
        int questions) throws Exception
    {
        List<String> asked = press(forceEnd(), rule, questions);

        assertTrue(Settle.until(() -> Arrays.stream(Window.getWindows()).noneMatch(window ->
            window instanceof JDialog && window.isShowing() && Components.all(window,
            JOptionPane.class, null).size() > 0), Settle.PATIENCE_MS), "a question is still open: " + asked);

        Components.settle();

        return asked;
    }

    /**
     * A run whose trains wait for sensors nothing answers, then the power off: trains held part way, as a hand on the
     * track leaves them.  Returns each train under way with its route.
     */
    private static Map<Locomotive, List<Edge>> aRunHeldWithThePowerOff() throws Exception
    {
        final Layout layout = aRunHeld();

        power(false);
        awaitNoRouteBeingSet(layout);

        Map<Locomotive, List<Edge>> underWay =
            new HashMap<>(layout.getActiveLocomotives());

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

        startTheRun();

        // Set off with the power on, or a forced end leaves it where it stood; one sent as the power goes off may not
        assertTrue(Settle.until(() -> layout.getActiveLocomotives().keySet().stream().allMatch(train ->
            train.getSpeed() > 0), 30000), "precondition: a train under way did not set off");

        movingAtThePowerOff = layout.getActiveLocomotives().keySet().stream().filter(train -> train.getSpeed() > 0)
            .collect(Collectors.toSet());

        return layout;
    }

    /** Returns once a route being set as the power went off has been given back unrun. */
    private static void awaitNoRouteBeingSet(Layout layout)
    {
        assertTrue(Settle.until(() -> layout.getLocomotivesToRun().stream().allMatch(train ->
            layout.runs().isAlreadyUnderway(train) == layout.getActiveLocomotives().containsKey(train)), 30000),
            "precondition: a route was still being set with the power off");
    }

    /** The trains a held run had moving just before the power went off. */
    private static Set<Locomotive> movingAtThePowerOff;

    /** Where each train not under way stands, by name. */
    private static Map<String, String> standingTrains(Set<Locomotive> underWay)
    {
        Map<String, String> standing = new TreeMap<>();

        for (Point point : model.getAutoLayout().getPoints())
        {
            Locomotive train = point.getCurrentLocomotive();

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
    private static void forceEndAHeldRun(Function<String, Answering.Answer> rule,
        Components.Action after) throws Exception
    {
        Map<Locomotive, List<Edge>> underWay = aRunHeldWithThePowerOff();
        Map<String, String> standing = standingTrains(underWay.keySet());
        Layout layout = model.getAutoLayout();

        try
        {
            List<String> log = LogTap.during(() -> forceEndAnswering(rule, 1));

            assertTrue(Settle.idle(layout, 10000), "Force End Autonomy did not end the run at once: trains under way "
                + layout.getActiveLocomotives().keySet());

            assertFalse(movingAtThePowerOff.isEmpty(), "precondition: no train was moving as the power went off");

            for (Locomotive train : movingAtThePowerOff)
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

            after.run();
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
            startTheRun();

            power(false);

            // Asked before the wait: on a slow computer the wait outlasts the 5 s, and the speeds go into the dead track
            assertTrue(layout.getActiveLocomotives().keySet().stream().allMatch(train -> train.getSpeed() == 0),
                "precondition: a train set off before the power went off");

            awaitNoRouteBeingSet(layout);

            Map<Locomotive, List<Edge>> underWay =
                new HashMap<>(layout.getActiveLocomotives());
            Map<String, String> standing = standingTrains(underWay.keySet());

            if (deadTrack) assertTrue(Settle.until(() -> underWay.keySet().stream().allMatch(train ->
                train.getSpeed() > 0), 30000), "precondition: a train's speed was not written with the power off");

            forceEndAnswering(pressing("ui.ok"), 1);

            assertRestsWithNothingHeld(layout, "Force End Autonomy");

            for (Map.Entry<Locomotive, List<Edge>> journey : underWay.entrySet())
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
        Reflect.call(MarklinControlStation.class, model, "setPowerState", on);
        MainWindow.power(ui, model, on);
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
            Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "precondition: no route made");

        ((MarklinRoute) model.getRoute(ARMED)).enable();
    }

    /** How many runs this railway has been claimed for. */
    private static Object claimsOn(Layout layout) throws Exception
    {
        return Reflect.get(Layout.class, layout, "claims");
    }

    private static JButton start()
    {
        return MainWindow.part(ui, "startAutonomy");
    }

    private static JButton returnHome()
    {
        return MainWindow.part(ui, "returnHomeButton");
    }

    /** Where the window's keys are pressed. */
    private static Component keyboard()
    {
        return MainWindow.part(ui, "KeyboardTab");
    }

    /** Waits until the program knows whether there is a way home. */
    private static void awaitTheTriage()
    {
        assertTrue(MainWindow.<Boolean>call(ui, "awaitReturnHomeTriage", 30000L),
            "precondition: the Return Home triage did not settle");
    }

    private static JButton gracefulStop()
    {
        return MainWindow.part(ui, "gracefulStop");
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
        JPopupMenu menu = StationDoors.diagramMenu(ui, square);

        AbstractButton item = Components.withText(menu, text);

        assertNotNull(item, "precondition: the diagram's menu on " + square + " has no \"" + text + "\"");

        return item;
    }

    /**
     * Presses a button as a click does, answering each question by the rule, and returns what was asked once the click's
     * own work, and the worker it starts, have had their say.
     */
    private static List<String> press(final AbstractButton button,
        Function<String, Answering.Answer> rule) throws Exception
    {
        return press(button, rule, 0);
    }

    /** The same, closing whatever it asks. */
    private static List<String> press(AbstractButton button) throws Exception
    {
        return press(button, 0);
    }

    private static List<String> press(AbstractButton button, int questions) throws Exception
    {
        return press(button, message -> null, questions);
    }

    /** The same, waiting for this many questions, which the worker posts once it has decided. */
    private static List<String> press(final AbstractButton button,
        Function<String, Answering.Answer> rule, int questions) throws Exception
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
}
