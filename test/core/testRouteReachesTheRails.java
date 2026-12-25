package core;

import java.util.Arrays;
import java.util.LinkedList;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.CommandRow;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import support.Settle;
import support.TestStation;

/**
 * A route built the way the new editor builds one, executed, and checked where it lands: the rails.
 *
 * The rest of the route editor is tested one layer up: a command survives being shown as columns, a row rebuilds the
 * command it came from.  This asks whether, when the route runs, the right accessory moves, after the right pause.
 *
 * What it rests on: MM2 and DCC are separate address spaces (`UIDfromAddress`), so a protocol dropped by `CommandRow`
 * on the way through moves the wrong twin, which is what is read here, and a dropped delay is timed.  It does not rest
 * on the echo `DEBUG_SIMULATE_PACKETS` gives, since `MarklinAccessory.turn()` sets the state itself; the echo only makes
 * a command take the way it takes with a station.  No hardware is proved to obey.
 */
public class testRouteReachesTheRails
{
    private static MarklinControlStation model;
    private static boolean wasSimulating;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        wasSimulating = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        // Echo outgoing CAN messages back as received ones: needs debug mode, and the network off
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        model = TestStation.simulatedInDebug();

        model.setNetworkCommState(false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        // One flag for the whole process
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = wasSimulating;

        if (model != null) model.stop();
    }

    /**
     * A DCC accessory commanded through a route moves the DCC one, not the MM2 one.
     *
     * Otherwise a route holding "Switch 3 DCC, turn", opened in the editor and saved unchanged, would throw MM2 switch 3.
     */
    @Test
    public void testADccRouteCommandMovesTheDccAccessory() throws Exception
    {
        straightTwinsAt(240);

        assertFalse(model.getAccessoryState(240, Accessory.accessoryDecoderType.DCC),
            "the DCC switch should start straight");
        assertFalse(model.getAccessoryState(240, Accessory.accessoryDecoderType.MM2),
            "and so should the MM2 one");

        runAsRoute("DCC reaches the rails", turned(240, Accessory.accessoryDecoderType.DCC, 0));

        assertTrue(model.getAccessoryState(240, Accessory.accessoryDecoderType.DCC),
            "the DCC switch at 240 was not thrown, so the route did not reach the accessory it names");

        assertFalse(model.getAccessoryState(240, Accessory.accessoryDecoderType.MM2),
            "the MM2 switch at 240 moved instead.  MM2 and DCC are separate address spaces - this is "
            + "not a switch failing to throw, it is the WRONG switch throwing, on a layout where both "
            + "exist");
    }

    /**
     * And an MM2 command still moves the MM2 one, so the test above is not passing by accident.
     */
    @Test
    public void testAnMm2RouteCommandMovesTheMm2Accessory() throws Exception
    {
        straightTwinsAt(241);

        runAsRoute("MM2 reaches the rails", turned(241, Accessory.accessoryDecoderType.MM2, 0));

        assertTrue(model.getAccessoryState(241, Accessory.accessoryDecoderType.MM2),
            "the MM2 switch at 241 was not thrown");

        assertFalse(model.getAccessoryState(241, Accessory.accessoryDecoderType.DCC),
            "the DCC switch at 241 moved instead");
    }

    /**
     * Every command in a route arrives, in order, when they are a mixture of protocols.
     *
     * The realistic shape: a layout with both kinds of decoder, and a route that sets several of each.
     * A protocol carried per command has to stay attached to ITS command - carrying one protocol for
     * the whole route would pass both tests above and fail here.
     */
    @Test
    public void testAMixedProtocolRouteArrivesWhole() throws Exception
    {
        for (int address = 242; address <= 245; address++) straightTwinsAt(address);

        runAsRoute("mixed protocols", turned(242, Accessory.accessoryDecoderType.DCC, 0),
            turned(243, Accessory.accessoryDecoderType.MM2, 0), turned(244, Accessory.accessoryDecoderType.DCC, 0),
            turned(245, Accessory.accessoryDecoderType.MM2, 0));

        assertTrue(model.getAccessoryState(242, Accessory.accessoryDecoderType.DCC), "242 DCC");
        assertTrue(model.getAccessoryState(243, Accessory.accessoryDecoderType.MM2), "243 MM2");
        assertTrue(model.getAccessoryState(244, Accessory.accessoryDecoderType.DCC), "244 DCC");
        assertTrue(model.getAccessoryState(245, Accessory.accessoryDecoderType.MM2), "245 MM2");

        assertFalse(model.getAccessoryState(242, Accessory.accessoryDecoderType.MM2),
            "242's MM2 twin moved, so the protocol did not stay attached to its own command");
        assertFalse(model.getAccessoryState(243, Accessory.accessoryDecoderType.DCC),
            "243's DCC twin moved");
    }

    /**
     * A per-command delay is honored rather than dropped.
     *
     * Timed rather than inspected, because "the field survived" is what the round-trip tests already
     * cover.  What a user cares about is that the route takes longer to run - which is the whole point
     * of a delay: a slow point motor settling before the next command draws current.
     *
     * Generous bounds.  This is asserting that the delays happen at all, not that they are precise:
     * three commands at 400ms cannot finish in under a second, and a machine under load must not make
     * the test fail.
     */
    @Test
    public void testDelaysAreActuallyWaited() throws Exception
    {
        for (int address = 246; address <= 248; address++)
        {
            model.newSwitch(address, Accessory.accessoryDecoderType.MM2, false);
        }

        long start = System.currentTimeMillis();

        runAsRoute("delays are waited", turned(246, Accessory.accessoryDecoderType.MM2, 400),
            turned(247, Accessory.accessoryDecoderType.MM2, 400), turned(248, Accessory.accessoryDecoderType.MM2, 400));

        long took = System.currentTimeMillis() - start;

        assertTrue(took >= 1000,
            "three commands with 400ms delays ran in " + took + "ms.  The delays were dropped, which "
            + "is a route that still lists and still runs and now fires everything at once - the "
            + "timing a layout depends on to keep a slow point motor from being overtaken");

        for (int address = 246; address <= 248; address++)
        {
            assertTrue(model.getAccessoryState(address, Accessory.accessoryDecoderType.MM2),
                address + " did not throw, so the delay stopped the command rather than spacing it");
        }
    }

    /** A DCC and an MM2 switch at this address, both straight: the case that tells the two apart. */
    private static void straightTwinsAt(int address) throws Exception
    {
        model.newSwitch(address, Accessory.accessoryDecoderType.DCC, false);
        model.newSwitch(address, Accessory.accessoryDecoderType.MM2, false);
    }

    /** The command to turn an accessory, as the editor builds it: a row, carrying its protocol, turned back into one. */
    private static RouteCommand turned(int address, Accessory.accessoryDecoderType protocol, int delay)
    {
        return new CommandRow(CommandRow.Kind.ACCESSORY, String.valueOf(address), "turn", protocol, delay).toCommand();
    }

    /** Builds a route from commands, runs it, and waits for it to finish. */
    private static void runAsRoute(String name, RouteCommand... commands) throws Exception
    {
        if (model.getRouteList().contains(name)) model.deleteRoute(name);

        model.newRoute(name, new LinkedList<>(Arrays.asList(commands)), 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null);

        model.getRoute(name).execRoute(false);

        // First until it has started: execRoute raises the flag on a thread of its own, and a route deleted before
        // that never runs.
        Settle.until(() -> model.getRoute(name).isExecuting(), 5000);

        // Bounded: a route that never finishes must fail the assertions rather than hang the suite
        Settle.until(() -> !model.getRoute(name).isExecuting(), 30000);

        model.deleteRoute(name);
    }
}
