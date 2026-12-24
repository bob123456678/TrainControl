package regression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.udp.CS2Message;
import support.Components;
import support.MainWindow;
import support.Railway;
import support.Reflect;
import support.Rendered;
import support.Settle;

/**
 * A train reversed on the throttle turns around in autonomy, from the throttle's call to the setup's facing (MT-488).
 *
 * Adam: *"reversing it on the throttle has no effect on autonomy.  when no autonomy or manual path is running, have
 * the throttle change its autonomy direction."*  The window follows a turn from the direction MESSAGE
 * (`followDirectionChanges`), which a simulation sends back only if it echoes packets (Adam: *"You don't need to add
 * that workaround - we can just require the test to echo packets."*).
 *
 * On the frozen `live-snapshot`, at BottomMainA, this class's own train facing east.  A reversal made while a route
 * runs with autonomy idle is followed once the route has finished; two reversals leave the facing as it was; a followed
 * turn turns the icon too (MT-759).  While autonomy or Return Home runs, a direction command from the throttle or the
 * Central Station changes neither.
 *
 * MUTATION: take `followDirectionChanges` out of `TrainControlUI.repaintLoc`; the `routeFinished` call out of
 * `MarklinRoute` or `turnsHeldByARoute` out of `followTheTurn` (route tests); the `refreshUI` out of
 * `SetupTrains.moveOntoFacingCopy` (icon left facing east in three).
 *
 * @author Adam
 */
public class testAThrottleReversalIsFollowedFromItsEcho
{
    private static final String PROBE = "throttle follow probe";

    /** BottomMainA's square. */
    private static final TileKey MAIN_A = new TileKey("1 - Main", 20, 12);

    private static Railway railway;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static boolean echoWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        railway = Railway.open("live-snapshot");
        model = railway.model;
        ui = railway.ui;
        session = railway.session();

        // ECHOED, as a Central Station answers every command.
        echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        assertNotNull(model.newMM2Locomotive(PROBE, 2397), "could not create this class's train");

        assertNotNull(session, "the sandbox copy holds no autonomy setup");

        assertEquals(session.getStationIndex().nameOf(MAIN_A), "BottomMainA",
            "the snapshot no longer calls " + MAIN_A + " BottomMainA, so this class is about a railway that has moved");

        Components.run(() -> session.trains().placeLocomotive(MAIN_A, PROBE));

        standEast();

        assertFalse(model.getAutoLayout().isRunning(), "precondition: something is running, and a turn is not followed"
            + " while it is");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;

        try
        {
            if (model != null) model.deleteLoc(PROBE);
        }
        catch (Exception alreadyGone)
        {
        }
        finally
        {
            if (railway != null) railway.close();
        }
    }

    /**
     * Reversed as the throttle reverses it, and the setup follows.
     */
    @Test
    public void testTheThrottleTurnsTheTrainRoundInAutonomy() throws Exception
    {
        standEast();

        assertEquals(setupFacing(), Side.E, "precondition: the train is not recorded facing east");

        reverse();

        comesTrue(() -> setupFacing() == Side.W);

        assertEquals(setupFacing(), Side.W, "reversed on the throttle at BottomMainA, with its command echoed as a Central"
            + " Station echoes it, the train is still recorded facing east - Adam, 2026-09-24: \"reversing it on the"
            + " throttle has no effect on autonomy\"");

        assertTheDiagramShows(Side.W);
    }

    /**
     * Reversed while a route runs, the train is not turned in the setup then, and is once the route has finished.  The route
     * is marked running as `execRoute` marks it, and ended as its `finally` ends it.
     */
    @Test
    public void testAReversalDuringARouteIsFollowedWhenItEnds() throws Exception
    {
        standEast();

        Route hold = aHeldRoute();

        try
        {
            reverse();

            waitFor(() -> held().contains(PROBE), "the reversal was not seen by the window while a route runs");

            Components.drain(4);

            assertEquals(setupFacing(), Side.E, "the setup was turned while a route runs - Adam: \"There"
                + " should be no setup edit possible during a run\"");

            assertEquals(iconFacing(), Side.E, "the diagram turned the train while a route runs");

            endTheRoute(hold);

            waitFor(() -> setupFacing() == Side.W, "the reversal made during a route was never followed: the"
                + " setup still has the train facing " + setupFacing() + " after the route ended");

            assertFalse(held().contains(PROBE), "the turn is still held after it was followed");

            assertTheDiagramShows(Side.W);
        }
        finally
        {
            endTheRoute(hold);

            standEast();
        }
    }

    /**
     * Two reversals while the route runs leave the setup as it was: it ends facing the way the last direction says, not
     * turned twice and not once.
     */
    @Test
    public void testTwoReversalsDuringARouteLeaveTheFacingAsTheLastOneSays() throws Exception
    {
        standEast();

        Route hold = aHeldRoute();

        try
        {
            reverse();

            waitFor(() -> held().contains(PROBE), "the first reversal was not seen by the window while a route runs");

            reverse();

            waitFor(() -> !held().contains(PROBE), "the second reversal did not cancel the first");

            endTheRoute(hold);

            lookForAWhile();

            assertEquals(setupFacing(), Side.E, "reversed twice during a route, the train runs the way it did,"
                + " and the setup turned it");
        }
        finally
        {
            endTheRoute(hold);

            standEast();
        }
    }

    /**
     * A route's own locomotive direction command is followed, with the route running on for a second after it: the whole
     * path, from `MarklinRoute` to the setup.
     */
    @Test
    public void testARoutesOwnDirectionCommandIsFollowedWhenItEnds() throws Exception
    {
        standEast();

        final String name = "reversing route";

        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandLocomotiveDirection(PROBE, theOtherWay()));

        for (int i = 0; i < 8; i++) commands.add(aSwitchThrown(i % 2 == 0));

        try
        {
            assertTrue(model.newRoute(name, commands, 0, Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "could not make the route");

            model.execRoute(name);

            waitFor(() -> model.getRoute(name).isExecuting(), "the route did not start");

            waitFor(() -> !model.getRoute(name).isExecuting(), "the route did not finish");

            waitFor(() -> setupFacing() == Side.W, "the route turned the train and the setup still has it"
                + " facing " + setupFacing() + " after the route ended");

            assertTheDiagramShows(Side.W);
        }
        finally
        {
            if (model.getRoute(name) != null)
            {
                model.getRoute(name).stopExecuting();

                model.deleteRoute(name);
            }

            standEast();
        }
    }

    /**
     * While autonomy runs, a direction command from the throttle or from the Central Station changes nothing: not the
     * setup, not the copy the train stands on, not the icon, then or after the run (MT-759).  A hand send runs the
     * railway as autonomy does (`Layout.isRunning`), so this is its guard too.
     */
    @Test
    public void testADirectionCommandWhileAutonomyRunsChangesNothing() throws Exception
    {
        ignoredWhile(runs -> Reflect.set(Layout.class, model.getAutoLayout(), "running", runs), "autonomy runs");
    }

    /**
     * And while Return Home stages the trains, the same.
     */
    @Test
    public void testADirectionCommandWhileReturnHomeRunsChangesNothing() throws Exception
    {
        ignoredWhile(runs -> Reflect.setRun(ui, "stagingFlowActive", runs), "Return Home runs");
    }

    /** Has the railway taken up, or let go again. */
    private interface Holding
    {
        void set(boolean held) throws Exception;
    }

    /**
     * Reverses the train from the throttle and then from the Central Station while the railway is held, and asks the setup,
     * the railway and the diagram, then and once it has been let go and another message has come in.
     */
    private static void ignoredWhile(Holding railwayHeld, String what) throws Exception
    {
        standEast();

        Locomotive train = model.getLocByName(PROBE);

        final boolean forwardWas = train.goingForward();

        Components.run(() -> railwayHeld.set(true));

        try
        {
            // THE THROTTLE, echoed; THE CENTRAL STATION'S OWN COMMAND, turning it back; and the throttle again, so that it
            // ends turned around and a turn left over would show after the run
            reverse();

            lookForAWhile();

            fromTheCentralStation(train, forwardWas);

            lookForAWhile();

            assertEquals(train.goingForward(), forwardWas, "precondition: the Central Station's command was not read");

            reverse();

            lookForAWhile();

            assertNothingTurned("a direction command while " + what);
        }
        finally
        {
            Components.run(() -> railwayHeld.set(false));
        }

        // AND NOTHING LEFT TO FOLLOW AFTERWARDS: the idle refresh, then another message about the train
        Components.run(ui::updateVisiblePoints);

        train.setSpeed(0);

        lookForAWhile();

        assertNothingTurned("a direction command made while " + what + ", once it was over,");

        assertFalse(held().contains(PROBE), "a direction command while " + what + " is held for later");

        standEast();
    }

    /** The setup, the copy the train stands on and the icon, all still facing east. */
    private static void assertNothingTurned(String what) throws Exception
    {
        assertEquals(setupFacing(), Side.E, what + " turned the train in the setup");

        assertEquals(session.trains().facingOnTheRailway(MAIN_A, model.getAutoLayout()), Side.E, what + " turned the train on the"
            + " railway, which the caption's arrow reads");

        assertEquals(iconFacing(), Side.E, what + " turned the train's icon on the diagram");
    }

    /** A direction command as a Central Station sends one, read as every message from it is. */
    private static void fromTheCentralStation(Locomotive train, boolean forward)
    {
        int uid = ((MarklinLocomotive) train).getIntUID();

        CS2Message command = new CS2Message(CS2Message.CMD_LOCO_DIRECTION,
            new byte[] {(byte) (uid >> 24), (byte) (uid >> 16), (byte) (uid >> 8), (byte) uid, (byte) (forward ? 1 : 2)});

        model.receiveMessage(new CS2Message(command.getCommand(), command.getHash(), true, command.getData()));
    }

    /**
     * The facing the diagram's icon, the station caption's arrow and the setup show for the train at BottomMainA, all one
     * (MT-759; Adam: "make sure the icon matches the label").
     */
    private static void assertTheDiagramShows(Side facing) throws Exception
    {
        // WAITED FOR, NOT READ AT ONCE: `flipFacing` writes the setup and then, a statement later on the event thread,
        // stands the train on the other copy, and a caller that has just seen the setup turn can read the railway between
        // the two - which a loaded machine makes likely.
        waitFor(() -> railwayFacing() == facing, "the railway, which the caption's arrow reads, does not have the train"
            + " facing " + facing + ": it has it facing " + railwayFacing());

        assertEquals(railwayFacing(), facing, "the railway, which the caption's arrow reads, does not have the train"
            + " facing " + facing);

        waitFor(() -> iconFacing() == facing, "the train was turned to face " + facing + " and its icon on the diagram"
            + " still faces " + iconFacing() + " - Adam, on MT-759: \"the label's arrow direction changes, but it does not"
            + " match the locomotive icon direction on the track diagram\"");
    }

    /** The way the railway has the train at BottomMainA facing (the caption's arrow), read on the event thread. */
    private static Side railwayFacing()
    {
        return Components.onTheEventThread(() -> session.trains().facingOnTheRailway(MAIN_A, model.getAutoLayout()));
    }

    /** The way the setup has it facing. */
    private static Side setupFacing()
    {
        return session.trains().getFacing(MAIN_A);
    }

    /** Which way the diagram draws the train standing at BottomMainA, as its squares were last told, or null. */
    private static Side iconFacing()
    {
        final TileOverlay drawn = Components.onTheEventThread(() -> ui.getDiagramTileRegistry().overlayAt(MAIN_A));

        return drawn == null || !drawn.isParked() ? null : drawn.getFacing();
    }

    private static final String HOLD = "held route";

    /** A route marked running as `execRoute` marks it, with nothing sent. */
    private static Route aHeldRoute()
    {
        assertTrue(model.newRoute(HOLD, Collections.singletonList(aSwitchThrown(true)), 0,
            Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "could not make the route");

        assertTrue(model.getRoute(HOLD).setExecuting(), "the route would not run");

        assertFalse(model.isAutonomyRunning(), "precondition: autonomy is running, so this is not a route alone");

        return model.getRoute(HOLD);
    }

    private static RouteCommand aSwitchThrown(boolean turned)
    {
        return RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, turned);
    }

    /** The route's `finally`: no longer executing, and the window told; then the route is deleted. */
    private static void endTheRoute(Route route)
    {
        if (route.stopExecuting()) ui.routeFinished(route);

        if (model.getRoute(HOLD) != null) model.deleteRoute(HOLD);
    }

    /** The train, standing at BottomMainA facing east on the running layout, with what the window has seen leveled. */
    private static void standEast() throws Exception
    {
        Components.run(() ->
        {
            session.trains().setFacing(MAIN_A, Side.E);

            model.parseAuto(session.buildConfiguration());

            // AND THE DIAGRAM WATCHING THE RAILWAY JUST BUILT, as the window's own loads leave it (`autonomyLoadedFromDiagram`)
            ui.getDiagramMonitorDriver().bind(session);
        });

        Components.drain(4);

        // What the window has seen, as a refresh at idle leaves it - otherwise the next reversal is a first sighting
        Components.run(() -> ui.diagramLocGestures().reconcileFacingWhenIdle());

        // DRAWN FROM THE RAILWAY JUST BUILT, and nothing left for the diagram to look at: a look still owed would redraw the
        // icon after the turn whether or not the turn asked for it
        waitFor(() -> !Rendered.owesALook(ui), "the diagram never looked at the railway just built");

        waitFor(() -> iconFacing() == Side.E, "the train stood facing east is drawn facing " + iconFacing());
    }

    /** The throttle's own call: `TrainControlUI.switchDirection` stops the locomotive and sets the other direction. */
    private static void reverse()
    {
        model.getLocByName(PROBE).stop().setDirection(theOtherWay());
    }

    private static Locomotive.locDirection theOtherWay()
    {
        return model.getLocByName(PROBE).goingForward() ? Locomotive.locDirection.DIR_BACKWARD
            : Locomotive.locDirection.DIR_FORWARD;
    }

    /** The turns the window is holding for a route to end. */
    private static Set<String> held()
    {
        return MainWindow.part(ui, "turnsHeldByARoute");
    }

    private static void waitFor(BooleanSupplier condition, String otherwise)
    {
        if (!comesTrue(condition)) fail(otherwise);
    }

    /** Whether this comes true within ten seconds, looked at each time the event thread has run dry. */
    private static boolean comesTrue(BooleanSupplier condition)
    {
        return Settle.until(() ->
        {
            Components.settle();

            return condition.getAsBoolean();
        }, 10000);
    }

    /** Gives an echo, and whatever it might set off, the time to come: nothing says that nothing will. */
    private static void lookForAWhile() throws Exception
    {
        Components.drain(4);

        Thread.sleep(500);

        Components.drain(4);
    }
}
