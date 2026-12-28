package ui;

import java.awt.Window;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.AccessoryCommands;
import support.Answering;
import support.ClosingTest;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.LogTap;
import support.Mouse;
import support.Questions;
import support.RouteMonitor;
import support.Scenario;
import support.TestStation;

/**
 * A route that would switch track a train is on, fired at each of its doors on the real window: by its sensor (MT-506),
 * and from the route list and from its tile on the track diagram (MT-507).
 *
 * The train is on switch A with its path locked by a dispatch, as
 * `regression.testARouteDoesNotThrowSwitchesUnderATrain` builds it, and the route is fired from inside that dispatch;
 * commands are echoed back as the Central Station would (`DEBUG_SIMULATE_PACKETS`, put back after), so a switch reads
 * thrown only when its command went out.
 *
 * A route carrying an emergency stop is never asked about (Adam: "Emergency stop should never conflict or prompt."), so
 * the question MT-507 describes is asked of the same route without its stop, and the route with its stop is fired too.
 *
 * @author Adam
 */
public class testARouteOverATrainAtItsDoors extends ClosingTest
{
    private static final long POWER_PATIENCE_MS = 15000;
    private static final int SWITCH_A = 84;
    private static final int SWITCH_B = 93;
    private static final String S88 = "48401";
    private static final String ROUTE_S88 = "48409";
    private static final String ROUTE = "MT-507 route";
    private static final String STOP_ROUTE = "MT-507 route - the stop";

    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static boolean echoWas;

    @BeforeClass
    public void setUpClass() throws Exception
    {
        Display.needed("the doors belong to a window, and a window needs a display");

        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111).
        closing(LayoutSandbox.open(Scenario.folderFor("live-snapshot")));

        model = TestStation.simulatedWithWindowInDebug();
        model.setNetworkCommState(false);

        echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "there is no window");

        Components.drain(2);

        LogTap.listen();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;

        if (model != null) model.clearAutoLayout();
    }

    @AfterMethod(alwaysRun = true)
    public void takeDownDialogs() throws Exception
    {
        Questions.closeAll();

        if (model.getRoute(ROUTE) != null) model.deleteRoute(ROUTE);
        if (model.getRoute(STOP_ROUTE) != null) model.deleteRoute(STOP_ROUTE);
    }

    /**
     * Fired by its sensor while a train holds switch A: nothing is asked, switch A is not thrown, switch B is, the
     * power goes off, the log names switch A as held back (MT-506), and the stop route's notice is shown (Adam: "As
     * before, notify the user in a popup when the emergency stop route fires.").
     *
     * MUTATION: have the automatic door ask, refuse the whole route, throw the held switch, or fire a chained route
     * without saying it was fired by its sensor, and this fails.
     */
    @Test
    public void testFiredByItsSensorItSkipsOnlyTheSwitchUnderTheTrain() throws Exception
    {
        final boolean[][] after = new boolean[1][];
        final boolean[] noticed = new boolean[1];
        final String[] asked = new String[1];

        reportClear(ROUTE_S88);

        int from = LogTap.loggedEntries().size();

        onARouteOverATrain((underTheTrain, otherSwitch) ->
        {
            MarklinRoute route = new MarklinRoute(model, ROUTE, 84907, Arrays.asList(commands(true)),
                Integer.parseInt(ROUTE_S88), MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);

            assertTrue(model.newRoute(route), "precondition: the route could not be added to the route list");

            try
            {
                assertTrue(Components.waitFor(() -> RouteMonitor.watching(route), 10000), "precondition: the armed"
                    + " route is not watching its sensor");

                model.setFeedbackState(ROUTE_S88, true);

                asked[0] = questionWhileThePowerGoes();

                after[0] = switchesAndPower(underTheTrain, otherSwitch);

                String notice = I18n.f("route.ui.infoPowerAutomaticallyTurnedOffBecauseRouteTriggered", STOP_ROUTE);

                noticed[0] = Components.waitFor(() -> messageShowing(notice), 5000);
            }
            finally
            {
                route.disable();

                model.setFeedbackState(ROUTE_S88, false);
            }
        });

        assertNull(asked[0], "a route fired by its sensor put a question up (MT-506): " + asked[0]);

        assertFalse(after[0][0], "the route fired by its sensor threw switch A, under the train (MT-506)");
        assertTrue(after[0][1], "the route fired by its sensor did not throw switch B (MT-506)");
        assertFalse(after[0][2], "the route fired by its sensor did not cut the power (MT-506)");
        assertTrue(noticed[0], "the route fired by its sensor cut the power through its stop route and said nothing - the"
            + " notice that a route cut the power was not shown");

        String held = I18n.f("route.refusedAccessoryOnActivePath", ROUTE, accessoryName(SWITCH_A));

        List<String> entries = LogTap.loggedEntries();
        List<String> since = entries.subList(from, entries.size());

        assertTrue(since.contains(held), "the log does not name switch A as held back (MT-506): " + since);
    }

    /**
     * From the route list and from its tile, the route over the train is asked about with one question (it would switch
     * track a train is on, run anyway?) and Cancel or the close box runs none of it: no switch thrown, the power still
     * on (MT-507).  The same route with its emergency stop is asked about at neither door and runs guarded.
     *
     * MUTATION: have either door fire on Cancel or on the close box, or ask a route with a stop, or drop the log line at
     * `REFUSED` in `RouteListPanel.executeRoute`, and this fails.
     */
    @Test
    public void testCancelAtEitherDoorRunsNothing() throws Exception
    {
        final LayoutLabel tile = aRouteTile();

        assertNotNull(tile, "precondition: his diagram has no route tile to fire the route from");

        final Route tileWas = tile.getComponent().getRoute();

        final List<Answering.Question> questions = new ArrayList<>();
        final List<boolean[]> after = new ArrayList<>();
        final String[] withAStop = new String[2];
        final boolean[][] guarded = new boolean[2][];
        final int from = LogTap.loggedEntries().size();

        try
        {
            // WITHOUT THE STOP: the question, and Cancel.
            onARouteOverATrain((underTheTrain, otherSwitch) ->
            {
                tile.getComponent().setRoute(add(ROUTE, 84907, "the route could not be added to the route list",
                    commands(false)));

                // Each door twice: Cancel, then the question's close box
                for (int time = 0; time < 4; time++)
                {
                    final int door = time % 2;

                    if (time >= 2)
                    {
                        String title = I18n.t("layout.ui.dialogPleaseConfirm");

                        fire(door, tile);

                        JDialog question = Questions.awaitTitled(title, null, "the " + doorName(door)
                            + " did not ask about the route over the train again");

                        SwingUtilities.invokeAndWait(() -> question.dispatchEvent(new WindowEvent(question,
                            WindowEvent.WINDOW_CLOSING)));

                        Questions.awaitGone(title, "the question did not close");
                    }
                    else try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
                    {
                        fire(door, tile);

                        assertTrue(answering.awaitAsked(1, 10000), "the " + doorName(door)
                            + " did not ask about the route over the train (MT-507)");

                        questions.add(answering.questions().get(0));
                    }

                    // As long as a route that did run would need to reach the switches and the power
                    Thread.sleep(1000);

                    after.add(switchesAndPower(underTheTrain, otherSwitch));
                }
            });

            // WITH THE STOP, AS THE ENTRY'S ROUTE HAS IT: no question at either door, and it runs guarded.
            for (int door = 0; door < 2; door++)
            {
                final int which = door;

                onARouteOverATrain((underTheTrain, otherSwitch) ->
                {
                    tile.getComponent().setRoute(add(ROUTE, 84907, "the route could not be added to the route list",
                        commands(true)));

                    fire(which, tile);

                    withAStop[which] = questionWhileThePowerGoes();

                    guarded[which] = switchesAndPower(underTheTrain, otherSwitch);

                    model.deleteRoute(ROUTE);
                });
            }
        }
        finally
        {
            tile.getComponent().setRoute(tileWas);
        }

        List<String> entries = LogTap.loggedEntries();

        assertEquals(Collections.frequency(entries.subList(from, entries.size()), I18n.f("route.cancelledByOperator", ROUTE)),
            4, "Cancel and the close box at each door are not in the log once for each");

        String expected = I18n.f("layout.ui.confirmRouteActiveRoute", ROUTE, accessoryName(SWITCH_A));

        for (int door = 0; door < 2; door++)
        {
            assertEquals(questions.get(door).message, expected, "the " + doorName(door) + " does not ask whether to run a"
                + " route that would switch track a train is on (MT-507)");

            assertEquals(questions.get(door).startsOn, I18n.t("ui.cancel"), "the " + doorName(door) + "'s question does"
                + " not start on Cancel");

            for (int time = door; time < 4; time += 2)
            {
                String when = "after " + (time < 2 ? "Cancel" : "the close box") + " at the " + doorName(door);

                assertFalse(after.get(time)[0], when + ", switch A was thrown (MT-507)");
                assertFalse(after.get(time)[1], when + ", switch B was thrown (MT-507)");
                assertTrue(after.get(time)[2], when + ", the power is off (MT-507)");
            }

            assertNull(withAStop[door], "the " + doorName(door) + " asked about a route carrying an emergency stop - Adam,"
                + " 2026-09-01: \"Emergency stop should never conflict or prompt.\": " + withAStop[door]);

            assertNotNull(guarded[door], "precondition: the route with a stop was not fired at the " + doorName(door));

            assertFalse(guarded[door][0], "the route with a stop, fired at the " + doorName(door) + ", threw switch A under"
                + " the train");
            assertTrue(guarded[door][1], "the route with a stop, fired at the " + doorName(door) + ", did not throw switch B");
            assertFalse(guarded[door][2], "the route with a stop, fired at the " + doorName(door) + ", did not cut the"
                + " power");
        }
    }

    /**
     * A stop reached through a chain of routes still cuts the power: a route that fires a split route (one that fires
     * its stop route in the stop's place) reaches the stop two routes down, where a chained route may otherwise go no
     * further.  A route that is only a stop fires nothing further, so it runs at any depth, and the route at the top
     * counts as cutting the power, so it is never asked about either.
     *
     * MUTATION: hold a stop-only route to the chain's limit, or count only a stop one route down, and this fails.
     */
    @Test
    public void testAStopReachedThroughAChainStillCutsThePower() throws Exception
    {
        final String stop = "MT-507 chain - the stop";
        final String split = "MT-507 chain - split";
        final String top = "MT-507 chain - fires it";

        try
        {
            add(stop, 84911, "the stop route was not added", RouteCommand.RouteCommandStop());
            add(split, 84912, "the split route was not added", AccessoryCommands.turn(SWITCH_B), RouteCommand.RouteCommandRoute(stop));
            add(top, 84913, "the chain's top was not added", RouteCommand.RouteCommandRoute(split));

            switchAt(SWITCH_B).setSwitched(false);

            model.go();

            assertTrue(model.waitForPowerState(true, POWER_PATIENCE_MS), "precondition: the power has to be ON, or the"
                + " stop has nothing to turn off");

            model.getRoute(top).execRoute(false);

            assertTrue(model.waitForPowerState(false, POWER_PATIENCE_MS), "a stop two routes down a chain did not cut the"
                + " power - the chain's limit refused the stop route (RLA5-A1)");

            assertTrue(model.getRoute(top).hasEmergencyStop(), "the route at the top of the chain cuts the power and is not"
                + " counted as one that does, so it would be asked about");
        }
        finally
        {
            model.go();

            model.waitForPowerState(true, POWER_PATIENCE_MS);

            switchAt(SWITCH_B).setSwitched(false);

            for (String each : new String[] {top, split, stop})
            {
                if (model.getRoute(each) != null) model.deleteRoute(each);
            }
        }
    }

    // ---------------------------------------------------------------- the fixture

    /** What is done with the route, from inside the dispatch that holds switch A. */
    private interface WithTheTrainOnA
    {
        void run(MarklinAccessory underTheTrain, MarklinAccessory otherSwitch) throws Exception;
    }

    /**
     * A train dispatched over switch A, and inside that dispatch `probe`: the power on before and put back after, both
     * switches straight before.
     */
    private static void onARouteOverATrain(WithTheTrainOnA probe) throws Exception
    {
        reportClear(S88);

        model.clearAutoLayout();

        Layout layout = model.getAutoLayout();

        layout.setSimulate(true);

        layout.createPoint("RD_A", false, null);
        layout.createPoint("RD_B", true, S88);

        Edge ab = layout.createEdge("RD_A", "RD_B");

        final MarklinAccessory underTheTrain = switchAt(SWITCH_A);
        final MarklinAccessory otherSwitch = switchAt(SWITCH_B);

        underTheTrain.setSwitched(false);
        otherSwitch.setSwitched(false);

        ab.addConfigCommand(underTheTrain.getName(), Accessory.accessorySetting.STRAIGHT);

        Locomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.getPoint("RD_A").setLocomotive(loc);

        model.go();

        assertTrue(model.waitForPowerState(true, POWER_PATIENCE_MS), "precondition: the power has to be ON, or the"
            + " route's stop has nothing to turn off");

        final Throwable[] failed = new Throwable[1];

        // ONCE PER DISPATCH: the layout calls back more than once with the dispatch started.
        final boolean[] ran = new boolean[1];

        layout.setCallback("route doors probe", (edges, l, started) ->
        {
            if (!Boolean.TRUE.equals(started) || ran[0]) return null;

            ran[0] = true;

            try
            {
                probe.run(underTheTrain, otherSwitch);
            }
            catch (Exception | Error e)
            {
                failed[0] = e;
            }

            return null;
        });

        try
        {
            assertTrue(layout.executePath(Arrays.asList(ab), loc, 30, null),
                "the dispatch did not complete, so nothing below tests anything");
        }
        finally
        {
            model.go();

            model.waitForPowerState(true, POWER_PATIENCE_MS);

            otherSwitch.setSwitched(false);
            underTheTrain.setSwitched(false);

            if (model.getRoute(ROUTE) != null) model.deleteRoute(ROUTE);
            if (model.getRoute(STOP_ROUTE) != null) model.deleteRoute(STOP_ROUTE);

            model.clearAutoLayout();
        }

        assertTrue(ran[0], "precondition: the dispatch never called back, so nothing was fired");

        if (failed[0] instanceof Error) throw (Error) failed[0];
        if (failed[0] != null) throw (Exception) failed[0];
    }

    /**
     * A, B and, where asked, an emergency stop as a route must now carry one: a Route command firing a route that is
     * only the stop, made here if it is not in the route list.
     */
    private static RouteCommand[] commands(boolean stop) throws Exception
    {
        if (!stop) return new RouteCommand[] {AccessoryCommands.turn(SWITCH_A), AccessoryCommands.turn(SWITCH_B)};

        if (model.getRoute(STOP_ROUTE) == null)
        {
            add(STOP_ROUTE, 84908, "the stop route could not be added to the route list",
                RouteCommand.RouteCommandStop());
        }

        return new RouteCommand[] {AccessoryCommands.turn(SWITCH_A), AccessoryCommands.turn(SWITCH_B), RouteCommand.RouteCommandRoute(STOP_ROUTE)};
    }

    /** Puts a route of these commands, fired by hand only, in the route list; `missing` is said when it is refused. */
    private static MarklinRoute add(String name, int id, String missing, RouteCommand... commands) throws Exception
    {
        MarklinRoute route = new MarklinRoute(model, name, id, new ArrayList<>(Arrays.asList(commands)), 0,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        assertTrue(model.newRoute(route), "precondition: " + missing);

        return route;
    }

    /** A sensor the station has reported, and reported clear. */
    private static void reportClear(String sensor)
    {
        if (!model.isFeedbackSet(sensor)) model.newFeedback(Integer.parseInt(sensor), null);

        model.setFeedbackState(sensor, false);
    }

    /** Whether switch A is thrown, whether switch B is, and whether the power is on. */
    private static boolean[] switchesAndPower(MarklinAccessory underTheTrain, MarklinAccessory otherSwitch)
    {
        return new boolean[] {underTheTrain.isSwitched(), otherSwitch.isSwitched(), model.getPowerState()};
    }

    /** Waits for the route to cut the power, and a little for its last switch; the question put up meanwhile, or null. */
    private static String questionWhileThePowerGoes() throws Exception
    {
        final String[] asked = new String[1];

        Components.waitFor(() ->
        {
            if (asked[0] == null) asked[0] = questionShowing();

            return !model.getPowerState();
        }, POWER_PATIENCE_MS);

        Thread.sleep(600);

        return asked[0] != null ? asked[0] : questionShowing();
    }

    /** Whether a message showing exactly this text is on screen. */
    private static boolean messageShowing(String text)
    {
        for (Window window : Window.getWindows())
        {
            if (window instanceof JDialog && window.isShowing() && text.equals(textOf((JDialog) window))) return true;
        }

        return false;
    }

    private static MarklinAccessory switchAt(int address)
    {
        MarklinAccessory present = model.getAccessoryByAddressIfPresent(address, Accessory.accessoryDecoderType.MM2);

        return present != null ? present : model.newSwitch(address, Accessory.accessoryDecoderType.MM2, false);
    }

    private static String accessoryName(int address)
    {
        return switchAt(address).getName();
    }

    // ---------------------------------------------------------------- the doors

    /** Door 0 is the route list's, door 1 the route's tile on the track diagram. */
    private static void fire(int door, LayoutLabel tile) throws Exception
    {
        if (door == 0)
        {
            SwingUtilities.invokeLater(() -> ui.routeListPanel().executeRoute(ROUTE));
        }
        else
        {
            Mouse.click(tile);
        }
    }

    private static String doorName(int door)
    {
        return door == 0 ? "route list" : "route's tile on the track diagram";
    }

    /** One of his route tiles on the main window's diagram. */
    private static LayoutLabel aRouteTile() throws Exception
    {
        AutonomySession session = ui.getAutonomySession();

        if (session == null || session.getGraph() == null) return null;

        List<TileKey> routes = new ArrayList<>();

        for (Map.Entry<TileKey,
            LayoutDiagramComponent> entry : session.getGraph().getTiles().entrySet())
        {
            if (entry.getValue() != null && entry.getValue().isRoute()) routes.add(entry.getKey());
        }

        routes.sort(Comparator.comparing(Object::toString));

        for (TileKey key : routes)
        {
            for (LayoutLabel label : ui.getDiagramTileRegistry().labelsFor(key))
            {
                if (label.getComponent() != null && label.getComponent().isRoute()) return label;
            }
        }

        return null;
    }

    /** What the question over a train says, while it is on screen, or null. */
    private static String questionShowing()
    {
        JDialog question = Questions.titled(I18n.t("layout.ui.dialogPleaseConfirm"));

        return question == null ? null : textOf(question);
    }

    private static String textOf(JDialog dialog)
    {
        JOptionPane pane = Questions.pane(dialog);

        return pane == null ? null : String.valueOf(pane.getMessage());
    }
}
