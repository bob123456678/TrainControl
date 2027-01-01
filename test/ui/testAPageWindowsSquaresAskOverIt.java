package ui;

import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.function.Consumer;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.util.Dialogs;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.ClosingTest;
import support.Components;
import support.Keys;
import support.LogTap;
import support.MainWindow;
import support.Mouse;
import support.PageWindow;
import support.Questions;
import support.Railway;

/**
 * A left click on a turnout or signal asks its questions over the window it was clicked in (OB-324): real clicks on a
 * real page window on the single-switch railway, and on the main window's own diagram for the other route.  With the
 * main window minimized (the original symptom) the question still shows, and a window that has closed or gone to the
 * taskbar gives way to the main window.
 */
public class testAPageWindowsSquaresAskOverIt extends ClosingTest
{
    private static final long PATIENCE_MS = 15000;

    private static final String PAGE = "1 - Junction";

    /** Lets the event thread finish, then waits for the diagram's switching thread to run what the click queued. */
    private static void switchingHasFinished()
    {
        Components.settle();

        assertTrue(Components.switchingIdle(PATIENCE_MS), "the switching thread did not finish");
        assertTrue(Components.waitForThreadsNamed(LayoutLabel.ROUTE_CONFLICT_THREAD, PATIENCE_MS),
            "the route question's thread did not finish");
    }

    private static final TileKey TURNOUT = new TileKey(PAGE, 5, 3);

    private static final int ROUTE_ID = 900;

    private static final TileKey SIGNAL = new TileKey(PAGE, 8, 2);
    private static final TileKey ROUTE_TILE = new TileKey(PAGE, 3, 1);

    private static final String ROUTE = "OB-324 route";

    private static final String PLATFORM = "MainPlatform";

    private static LayoutPopupWindow page;
    private static boolean echoWas;
    private static TrainControlUI ui;
    private static MarklinControlStation model;

    @BeforeClass
    public void setUpClass() throws Exception
    {
        // A signal past the branch's buffer stop and a route tile, in the sandbox's copy only: the scenario has neither
        Railway railway = Railway.open("single-switch", folder ->
        {
            try
            {
                Files.write(new File(folder, "config/gleisbilder/" + PAGE + ".cs2").toPath(),
                    ("element\n .id=0x10208\n .typ=signal\n .artikel=40\n"
                        + "element\n .id=0x10103\n .typ=fahrstrasse\n .artikel=" + ROUTE_ID + "\n")
                        .getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.APPEND);
            }
            catch (java.io.IOException cannotWrite)
            {
                throw new IllegalStateException(cannotWrite);
            }
        });

        closing(railway.sandbox);
        model = railway.model;
        ui = railway.ui;

        echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        assertTrue(Components.waitFor(() -> MainWindow.tileIn(ui, ui, TURNOUT) != null, PATIENCE_MS),
            "the main window's diagram does not show the turnout");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;

        if (model != null && model.getRoute(ROUTE) != null) model.deleteRoute(ROUTE);

        if (model != null) model.clearAutoLayout();
    }

    @BeforeMethod
    public void openThePage() throws Exception
    {
        page = PageWindow.open(ui);

        MainWindow.awaitTileIn(ui, page, TURNOUT);
        MainWindow.awaitTileIn(ui, page, SIGNAL);

        // The claim before may have run the route: a second start within 0.6 s is refused
        assertTrue(Components.waitFor(() -> !ui.routeListPanel().isRouteExecuting(ROUTE), PATIENCE_MS),
            "precondition: the route is still held");
    }

    /** Power on, autonomy stopped, no train at the platform, nothing left open, the main window back up. */
    @AfterMethod(alwaysRun = true)
    public void putTheRailwayBack() throws Exception
    {
        Questions.closeAll();
        PageWindow.minimize(ui, false);
        PageWindow.close(page);

        Layout layout = model.getAutoLayoutIfLoaded();

        if (layout != null)
        {
            layout.stopLocomotives();

            Point platform = layout.getPoint(PLATFORM);

            if (platform != null) platform.setLocomotive(null);
        }

        model.go();

        assertTrue(model.waitForPowerState(true, PATIENCE_MS), "the power did not come back on");
    }

    private static void powerOff() throws Exception
    {
        model.stop();

        assertTrue(model.waitForPowerState(false, PATIENCE_MS), "the power did not go off");
    }

    private static void assertIsThePowerQuestion(Answering.Question question, java.awt.Window over)
    {
        String first = I18n.t("layout.ui.optionTurnPowerOnAndProceed");

        Questions.assertAsked(question, over, I18n.t("layout.ui.dialogPleaseConfirm"),
            I18n.t("layout.ui.confirmAccessorySwitchPowerOff"), JOptionPane.QUESTION_MESSAGE, first, first,
            I18n.t("layout.ui.optionProceed"), I18n.t("ui.cancel"));
    }

    private static Accessory turnoutWithThePowerOff() throws Exception
    {
        powerOff();

        return MainWindow.tileIn(ui, page, TURNOUT).getComponent().getAccessory();
    }

    /** Clicks the square, answers with this button, and reads the question against the power question's shape. */
    private static void assertThePowerQuestion(LayoutLabel square, java.awt.Window over, String answer) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(answer)))
        {
            Mouse.click(square);

            assertIsThePowerQuestion(Questions.onlyQuestion(answering, "a click with the power off asked nothing"), over);
        }

        Components.settle();
    }

    /**
     * The power question hangs off the page's window, says what it always has, and Cancel throws nothing.
     *
     * MUTATION: `tcUI.frame()` for `asked` at the power question in `LayoutLabel`, and it hangs off the main
     * window.
     */
    @Test
    public void testThePowerQuestionHangsOffThePageWindow() throws Exception
    {
        boolean was = turnoutWithThePowerOff().isSwitched();

        assertThePowerQuestion(MainWindow.tileIn(ui, page, TURNOUT), page, I18n.t("ui.cancel"));

        switchingHasFinished();

        assertEquals(turnoutWithThePowerOff().isSwitched(), was, "Cancel threw the turnout");
        assertFalse(model.getPowerState(), "Cancel turned the power on");
    }

    /**
     * Proceed, answered over the page's window, throws the turnout and leaves the power off.
     *
     * MUTATION: `tcUI.frame()` for `asked` at the power question in `LayoutLabel`, and it hangs off the main
     * window.
     */
    @Test
    public void testProceedOverThePageWindowThrowsTheTurnout() throws Exception
    {
        Accessory turnout = turnoutWithThePowerOff();

        boolean was = turnout.isSwitched();

        assertThePowerQuestion(MainWindow.tileIn(ui, page, TURNOUT), page, I18n.t("layout.ui.optionProceed"));

        assertTrue(Components.waitFor(() -> turnout.isSwitched() != was, PATIENCE_MS), "Proceed did not throw it");

        assertFalse(model.getPowerState(), "Proceed turned the power on");
    }

    /**
     * The same click on the main window's own diagram still hangs off the main window, whichever window is open.
     *
     * MUTATION: in `LayoutLabel`, the page window whatever window the tile is in (`ui`'s popups' first), and the main
     * window's question hangs off the page.
     */
    @Test
    public void testThePowerQuestionFromTheMainWindowHangsOffTheMainWindow() throws Exception
    {
        powerOff();

        assertThePowerQuestion(MainWindow.awaitTileIn(ui, ui, TURNOUT), ui, I18n.t("ui.cancel"));
    }

    /**
     * The original symptom: with the main window minimized the question still shows, over the page's window.
     *
     * MUTATION: `tcUI.frame()` for `asked` at the power question in `LayoutLabel`, and it is hidden with the
     * main window.
     */
    @Test
    public void testWithTheMainWindowMinimizedTheQuestionShowsOverThePage() throws Exception
    {
        powerOff();

        PageWindow.minimize(ui, true);

        assertThePowerQuestion(MainWindow.tileIn(ui, page, TURNOUT), page, I18n.t("ui.cancel"));
    }

    /**
     * Page windows follow the main window's always-on-top, and so does the question over one.
     *
     * MUTATION: `tcUI.frame()` for `asked` at the power question in `LayoutLabel`, and it hangs off the main
     * window.
     */
    @Test
    public void testAQuestionOverAnAlwaysOnTopPageStaysOnTop() throws Exception
    {
        powerOff();

        Components.run(() -> ui.setAlwaysOnTop(true));

        try
        {
            assertTrue(Components.waitFor(page::isAlwaysOnTop, PATIENCE_MS), "the page did not follow the main window");

            try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
            {
                Mouse.click(MainWindow.tileIn(ui, page, TURNOUT));

                Answering.Question question = Questions.onlyQuestion(answering, "nothing was asked");

                assertSame(question.owner, page, "the question is not the page's");
                assertTrue(question.alwaysOnTop, "the question is under an always-on-top page");
            }
        }
        finally
        {
            Components.run(() -> ui.setAlwaysOnTop(false));
        }
    }

    /**
     * A page window that closes under its open question takes it away: nothing is stranded, nothing thrown, and it
     * counts as Cancel.
     *
     * MUTATION: `tcUI.frame()` for `asked` at the power question in `LayoutLabel`, and the question outlives
     * the window, over the main window.
     */
    @Test
    public void testAPageThatClosesTakesItsQuestionWithIt() throws Exception
    {
        powerOff();

        Accessory turnout = MainWindow.tileIn(ui, page, TURNOUT).getComponent().getAccessory();

        boolean was = turnout.isSwitched();

        final Thread.UncaughtExceptionHandler handlerWas = Thread.getDefaultUncaughtExceptionHandler();

        final java.util.List<Throwable> thrown = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> thrown.add(failure));

        try
        {
            Mouse.click(MainWindow.tileIn(ui, page, TURNOUT));

            Questions.assertClosingTakesTheQuestion(page);

            switchingHasFinished();
        }
        finally
        {
            Thread.setDefaultUncaughtExceptionHandler(handlerWas);
        }

        assertEquals(thrown, java.util.Collections.emptyList(), "closing the window threw");
        assertEquals(turnout.isSwitched(), was, "the closed question threw the turnout");
    }

    /**
     * `Dialogs.yesNo`, the Yes/No question of every other door: its words, title, icon and window as given, Yes before
     * No, starting on No unless told to start on Yes; and only Yes is Yes, whichever it starts on: No, Escape and the
     * close box are No.
     *
     * MUTATION: in `Dialogs.yesNo`, swap the `YES : NO`; or a fixed title or message type; or `!= JOptionPane.NO_OPTION`
     * for `== JOptionPane.YES_OPTION`; and this fails.
     */
    @Test
    public void testOnlyYesIsYes()
    {
        for (boolean startsOnYes : new boolean[] {false, true})
        {
            assertTrue(answered(startsOnYes, Questions.YES, dialog -> { }), "Yes was not taken");
            assertFalse(answered(startsOnYes, Questions.NO, dialog -> { }), "No was taken for Yes");

            // Yes is pressed on a question that is still up after these
            assertFalse(answered(startsOnYes, Questions.YES, dialog -> Keys.press(Questions.pane(dialog),
                KeyEvent.VK_ESCAPE)), "Escape was taken for Yes");
            assertFalse(answered(startsOnYes, Questions.YES, dialog -> dialog.dispatchEvent(
                new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING))), "the close box was taken for Yes");
        }
    }

    /** What the question gives when `first` has its dialog before this button is pressed; it is read on the way. */
    private static boolean answered(boolean startsOnYes, String button, Consumer<JDialog> first)
    {
        try (Answering answering = Answering.start(message -> Answering.press(button)).looking(first))
        {
            boolean yes = Components.onTheEventThread(() -> Dialogs.yesNo(page, "Clear it?", "Clearing",
                JOptionPane.WARNING_MESSAGE, startsOnYes));

            Questions.assertAsked(Questions.onlyQuestion(answering, "nothing was asked"), page, "Clearing", "Clear it?",
                JOptionPane.WARNING_MESSAGE, startsOnYes ? Questions.YES : Questions.NO, Questions.YES, Questions.NO);

            return yes;
        }
    }

    /**
     * A page that has closed by the time the question is put gives way to the main window, never a hidden owner.
     *
     * MUTATION: return `asked` whether or not it shows from `Dialogs.owner`, and the question hangs off a window that
     * is not there.
     */
    @Test
    public void testAPageGoneBeforeTheQuestionGivesWayToTheMainWindow() throws Exception
    {
        powerOff();

        final LayoutLabel square = MainWindow.tileIn(ui, page, TURNOUT);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
        {
            // The click posts its question; the window goes in the same breath, before it is put
            SwingUtilities.invokeLater(() ->
            {
                java.awt.Point screen = new java.awt.Point(square.getWidth() / 2, square.getHeight() / 2);

                square.dispatchEvent(new java.awt.event.MouseEvent(square, java.awt.event.MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(), 0, screen.x, screen.y, 1, false, java.awt.event.MouseEvent.BUTTON1));

                page.setVisible(false);
            });

            assertIsThePowerQuestion(Questions.onlyQuestion(answering, "nothing was asked"), ui);
        }
    }

    /**
     * Nor a page in the taskbar, which would hide what it owns.
     *
     * MUTATION: drop `&& !minimized` from `Dialogs.owner`, and the question hangs off the minimized page.
     */
    @Test
    public void testAMinimizedPageGivesWayToTheMainWindow() throws Exception
    {
        powerOff();

        final LayoutLabel square = MainWindow.tileIn(ui, page, TURNOUT);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
        {
            clickThen(square, () -> page.setExtendedState(page.getExtendedState() | java.awt.Frame.ICONIFIED));

            Answering.Question question = Questions.onlyQuestion(answering, "nothing was asked");

            assertSame(question.owner, ui, "the question hangs off a minimized page, which hides it");
        }
    }

    /** A signal protecting a platform a train stands at, with autonomy running and nobody to run. */
    private static Accessory protectingTheOccupiedPlatform() throws Exception
    {
        Accessory signal = MainWindow.tileIn(ui, page, SIGNAL).getComponent().getAccessory();

        assertNotNull(signal, "the added signal has no accessory");

        Layout layout = model.getAutoLayout();

        Point platform = layout.getPoint(PLATFORM);

        assertNotNull(platform, "there is no " + PLATFORM + " in the loaded configuration");

        platform.setProtectingSignal(signal.getName());

        platform.setLocomotive(model.getLocByName(model.getLocList().get(0)));

        signal.setSwitched(true);

        layout.runLocomotives();

        assertTrue(model.isAutonomyRunning(), "precondition: autonomy is running");

        return signal;
    }

    /** Clicks the signal in this window and reads the protection question; answers with this button. */
    private static void assertTheProtectionQuestion(java.awt.Window over, String answer) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(answer)))
        {
            Mouse.click(MainWindow.tileIn(ui, over, SIGNAL));

            Questions.assertAsked(Questions.onlyQuestion(answering, "nothing was asked before clearing it"), over,
                I18n.t("layout.ui.dialogPleaseConfirm"), I18n.t("layout.ui.confirmAccessoryProtecting"),
                JOptionPane.QUESTION_MESSAGE, I18n.t("ui.ok"), I18n.t("ui.ok"), I18n.t("ui.cancel"));
        }

        Components.settle();
    }

    /**
     * The question about a protecting signal hangs off the page's window, and OK sets the signal green.
     *
     * MUTATION: `tcUI.frame()` for `asked` at the protection question in `LayoutLabel`, and it hangs off the
     * main window.
     */
    @Test
    public void testOKOverThePageWindowSetsTheSignalGreen() throws Exception
    {
        Accessory signal = protectingTheOccupiedPlatform();

        assertTheProtectionQuestion(page, I18n.t("ui.ok"));

        assertTrue(Components.waitFor(() -> !signal.isSwitched(), PATIENCE_MS), "OK did not set the signal green");
    }

    /**
     * The same click on the main window's diagram hangs off the main window.
     *
     * MUTATION: in `LayoutLabel`, the page window whatever window the tile is in, and it hangs off the page.
     */
    @Test
    public void testTheProtectionQuestionFromTheMainWindowHangsOffTheMainWindow() throws Exception
    {
        protectingTheOccupiedPlatform();

        assertTheProtectionQuestion(ui, I18n.t("ui.cancel"));
    }

    /** A route tile whose route would set the protecting signal green; returns the signal. */
    private static Accessory aRouteOverTheProtection() throws Exception
    {
        Accessory signal = protectingTheOccupiedPlatform();

        theRouteDoes(commandFor(signal));

        return signal;
    }

    /**
     * A platform's signal saved under its other name ("Switch 40" for "Signal 40") still protects it: over a standing
     * train a click that sets it green asks first, and a route that would is held; Cancel at each leaves it red.
     *
     * MUTATION: drop `named != null && named.equals(accessory)` in `PathLocks.names`, and neither door asks.
     */
    @Test
    public void testASignalSavedUnderItsOtherNameIsStillAskedAbout() throws Exception
    {
        Accessory signal = aRouteOverTheProtection();

        String own = signal.getName();

        String saved = own.startsWith("Signal") ? own.replace("Signal", "Switch") : own.replace("Switch", "Signal");

        assertFalse(saved.equals(own), "precondition: " + own + " has no other name");
        assertSame(model.getAccessoryByName(saved), signal, "precondition: " + saved + " is not this signal");

        model.getAutoLayout().getPoint(PLATFORM).setProtectingSignal(saved);

        assertTheProtectionQuestion(page, I18n.t("ui.cancel"));
        assertTheRouteQuestion(page, signal, I18n.t("ui.cancel"));

        switchingHasFinished();

        assertTrue(signal.isSwitched(), "a canceled question set the protecting signal green");
    }

    private static RouteCommand commandFor(Accessory accessory)
    {
        return RouteCommand.RouteCommandAccessory(((MarklinAccessory) accessory).getAddress() + 1,
            accessory.getDecoderType(), false);
    }

    /** The tile's route, made anew with these commands. */
    private static void theRouteDoes(RouteCommand... commands)
    {
        if (model.getRoute(ROUTE) != null) model.deleteRoute(ROUTE);

        assertTrue(model.newRoute(ROUTE, ROUTE_ID, new java.util.ArrayList<>(java.util.Arrays.asList(commands)), 0,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "precondition: the route was not made");
    }

    /**
     * A route clicked in this window, which meets the protection only on its way: nothing stands at the platform until it
     * has started, and it sets the turnout and waits before it comes to the signal.  Answers with this button; the question
     * it parks on.
     */
    private static Accessory aRouteMeetsTheProtectionOnItsWay(java.awt.Window over, String answer) throws Exception
    {
        Accessory signal = MainWindow.tileIn(ui, page, SIGNAL).getComponent().getAccessory();

        Layout layout = model.getAutoLayout();

        Point platform = layout.getPoint(PLATFORM);

        platform.setProtectingSignal(signal.getName());

        signal.setSwitched(true);

        layout.runLocomotives();

        assertTrue(model.isAutonomyRunning(), "precondition: autonomy is running");

        RouteCommand first = commandFor(MainWindow.tileIn(ui, page, TURNOUT).getComponent().getAccessory());

        first.setDelay(3000);

        theRouteDoes(first, commandFor(signal));

        try (Answering answering = Answering.start(message -> Answering.press(answer)))
        {
            Mouse.click(MainWindow.awaitTileIn(ui, over, ROUTE_TILE));

            assertTrue(Components.waitFor(() -> model.getRoute(ROUTE).isExecuting(), PATIENCE_MS), "the route did not start");

            platform.setLocomotive(model.getLocByName(model.getLocList().get(0)));

            Questions.assertAsked(Questions.onlyQuestion(answering, "nothing was asked on the route's way"), over,
                I18n.t("layout.ui.dialogPleaseConfirm"),
                I18n.f("layout.ui.confirmRouteProtectingSignal", ROUTE, signal.getName()),
                JOptionPane.QUESTION_MESSAGE, I18n.t("ui.cancel"), I18n.t("ui.ok"), I18n.t("ui.cancel"));
        }

        return signal;
    }

    /**
     * The question a route started from the page parks on, when the railway changes under it, hangs off the page, and Cancel
     * leaves the signal as it was.
     *
     * MUTATION: `this` for `stillShowing(routeStartedFrom.get())` in `confirmRouteConflictMidway`, and it hangs off the
     * main window.
     */
    @Test
    public void testAQuestionOnARoutesWayHangsOffThePageWindow() throws Exception
    {
        Accessory signal = aRouteMeetsTheProtectionOnItsWay(page, I18n.t("ui.cancel"));

        assertTrue(Components.waitFor(() -> !model.getRoute(ROUTE).isExecuting(), PATIENCE_MS), "Cancel did not end the route");

        assertTrue(signal.isSwitched(), "Cancel set the signal green");
    }

    /**
     * And OK over it goes on, and sets the signal green.
     *
     * MUTATION: `this` for `stillShowing(routeStartedFrom.get())` in `confirmRouteConflictMidway`, and it hangs off the
     * main window.
     */
    @Test
    public void testOKOnARoutesWayGoesOn() throws Exception
    {
        Accessory signal = aRouteMeetsTheProtectionOnItsWay(page, I18n.t("ui.ok"));

        assertTrue(Components.waitFor(() -> !signal.isSwitched(), PATIENCE_MS), "OK did not set the signal green");
    }

    /**
     * With the main window minimized the route's question still shows, over the page, while the route waits.
     *
     * MUTATION: `this` for `stillShowing(routeStartedFrom.get())` in `confirmRouteConflictMidway`, and it is hidden with the
     * main window.
     */
    @Test
    public void testWithTheMainWindowMinimizedARoutesQuestionShowsOverThePage() throws Exception
    {
        PageWindow.minimize(ui, true);

        aRouteMeetsTheProtectionOnItsWay(page, I18n.t("ui.cancel"));
    }

    /**
     * Started from the main window's own diagram, it hangs off the main window.
     *
     * MUTATION: `routeStartedFrom.get()` is the open page whichever door started the route, and it hangs off the page.
     */
    @Test
    public void testAQuestionOnARoutesWayFromTheMainWindowHangsOffTheMainWindow() throws Exception
    {
        aRouteMeetsTheProtectionOnItsWay(ui, I18n.t("ui.cancel"));
    }

    /**
     * A page that closes between the question being asked for and its being put gives way to the main window: the event
     * thread is held until the asking thread waits on it, and the window goes in between.
     *
     * MUTATION: `over == null ? this.ui : over` for the window in `RouteListPanel.askAboutRouteConflict`, and it hangs
     * off a window that is not there.
     */
    @Test
    public void testAPageGoneAsTheConflictIsPutGivesWayToTheMainWindow() throws Exception
    {
        aRouteOverTheProtection();

        final LayoutLabel tile = MainWindow.awaitTileIn(ui, page, ROUTE_TILE);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
        {
            clickThen(tile, () -> SwingUtilities.invokeLater(() ->
            {
                long until = System.currentTimeMillis() + PATIENCE_MS;

                while (!aThreadIsAsking() && System.currentTimeMillis() < until) Thread.yield();

                page.setVisible(false);
            }));

            assertSame(Questions.onlyQuestion(answering, "nothing was asked").owner, ui,
                "the question hangs off a window that has gone");
        }
    }

    /** Clicks the square, and does this on the event thread in the same breath: nothing posted since comes between. */
    private static void clickThen(LayoutLabel square, Runnable then)
    {
        SwingUtilities.invokeLater(() ->
        {
            square.dispatchEvent(new java.awt.event.MouseEvent(square, java.awt.event.MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), 0, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1));

            then.run();
        });
    }

    private static boolean aThreadIsAsking()
    {
        for (StackTraceElement[] frames : Thread.getAllStackTraces().values())
        {
            for (StackTraceElement frame : frames)
            {
                if (frame.getMethodName().equals("askAboutRouteConflict")) return true;
            }
        }

        return false;
    }

    /** Clicks the route's tile in this window and reads the conflict question; answers with this button. */
    private static void assertTheRouteQuestion(java.awt.Window over, Accessory signal, String answer) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(answer)))
        {
            Mouse.click(MainWindow.awaitTileIn(ui, over, ROUTE_TILE));

            Questions.assertAsked(Questions.onlyQuestion(answering, "nothing was asked before running it"), over,
                I18n.t("layout.ui.dialogPleaseConfirm"),
                I18n.f("layout.ui.confirmRouteProtectingSignal", ROUTE, signal.getName()),
                JOptionPane.QUESTION_MESSAGE, I18n.t("ui.cancel"), I18n.t("ui.ok"), I18n.t("ui.cancel"));
        }

        Components.settle();
    }

    /**
     * A route tile's conflict question hangs off the page's window, and OK runs the route over the conflict.
     *
     * MUTATION: `null` for `asked` at `executeRoute` in `LayoutLabel`, and it hangs off the
     * main window.
     */
    @Test
    public void testOKOverThePageWindowRunsTheRoute() throws Exception
    {
        Accessory signal = aRouteOverTheProtection();

        assertTheRouteQuestion(page, signal, I18n.t("ui.ok"));

        assertTrue(Components.waitFor(() -> !signal.isSwitched(), PATIENCE_MS), "OK did not run the route");
    }

    /**
     * A click on a route's tile runs the route as the Routes tab does: its button there is held at once, and a second click
     * within the 0.6 s it is held is refused, with a line in the log.  Both clicks come from one event, so the button is
     * still held at the second however slow the computer: what gives it back runs on the event thread too.
     *
     * MUTATION: in `LayoutLabel`, run the tile's own route (`component.getRoute().execRoute(false)`) for `executeRoute`; or
     * in `RouteListPanel.executeRoute`, leave out the refusal or its log line, and this fails.
     */
    @Test
    public void testASecondClickOnARouteTileIsRefused() throws Exception
    {
        theRouteDoes(commandFor(MainWindow.tileIn(ui, page, TURNOUT).getComponent().getAccessory()));

        final LayoutLabel tile = MainWindow.awaitTileIn(ui, page, ROUTE_TILE);
        final String ran = I18n.f("route.executing", ROUTE), refused = I18n.f("route.ui.infoAlreadyRunning", ROUTE);
        final java.util.List<String> logged = new java.util.concurrent.CopyOnWriteArrayList<>();
        final boolean[] held = new boolean[1];

        try (LogTap tap = LogTap.on(logged))
        {
            clickThen(tile, () -> SwingUtilities.invokeLater(() ->
            {
                long until = System.currentTimeMillis() + PATIENCE_MS;

                while (!(logged.contains(ran) && !model.getRoute(ROUTE).isExecuting())
                    && System.currentTimeMillis() < until) Thread.yield();

                held[0] = ui.routeListPanel().isRouteExecuting(ROUTE);

                clickThen(tile, () -> { });
            }));

            Components.waitFor(() -> logged.contains(refused), PATIENCE_MS);

            switchingHasFinished();
        }

        assertEquals(java.util.Collections.frequency(logged, ran), 1, "the second click ran the route again: " + logged);
        assertEquals(java.util.Collections.frequency(logged, refused), 1, "the second click was not refused in the log: "
            + logged);
        assertTrue(held[0], "the Routes tab's button is not held for a route started from its tile");
    }

    /**
     * The same click on the main window's diagram hangs off the main window.
     *
     * MUTATION: in `LayoutLabel`, the page window whatever window the tile is in, and it hangs off the page.
     */
    @Test
    public void testTheRouteConflictFromTheMainWindowHangsOffTheMainWindow() throws Exception
    {
        Accessory signal = aRouteOverTheProtection();

        assertTheRouteQuestion(ui, signal, I18n.t("ui.cancel"));
    }
}
