package org.traincontrol.automationui;

import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;

/**
 * `AutonomyCompanionStore.GuardSignal` on its own (FR-326): a station's guard, kept by address and protocol, with the
 * square it was picked on for show.  Its integration tests are the FR-326 claims in
 * `core.testASignalGuardsItsStationAndTheNoticeNamesIt`.
 */
public class testGuardSignal
{
    private static final TileKey HERE = new TileKey("1 - Main", 4, 4);
    private static final TileKey THERE = new TileKey("2 - Bottom", 9, 2);

    /**
     * No protocol is MM2, as an accessory with none is, and an address below 1 is "none yet".
     *
     * MUTATION: drop the MM2 default, and this fails.
     */
    @Test
    public void testNoProtocolIsMm2AndNoAddressIsZero()
    {
        GuardSignal guard = new GuardSignal(-3, null, HERE);

        assertEquals(guard.protocol, accessoryDecoderType.MM2);
        assertEquals(guard.address, 0);
        assertEquals(guard.square, HERE);
    }

    /**
     * Two guards throw one decoder when address and protocol match, wherever they were picked; MM2 88 and DCC 88 are
     * two decoders.
     *
     * MUTATION: have `sameDecoder` compare addresses only, and this fails.
     */
    @Test
    public void testOneDecoderIsOneAddressAndProtocol()
    {
        assertTrue(new GuardSignal(88, accessoryDecoderType.MM2, HERE).sameDecoder(new GuardSignal(88, null, THERE)));
        assertTrue(new GuardSignal(88, accessoryDecoderType.DCC, null).sameDecoder(new GuardSignal(88, accessoryDecoderType.DCC, HERE)));
        assertFalse(new GuardSignal(88, accessoryDecoderType.MM2, HERE).sameDecoder(new GuardSignal(88, accessoryDecoderType.DCC, HERE)),
            "MM2 88 and DCC 88 were taken for one decoder");
        assertFalse(new GuardSignal(88, null, HERE).sameDecoder(new GuardSignal(89, null, HERE)),
            "two addresses on one square were taken for one decoder");
    }

    /**
     * A guard with no address yet is matched by its square, and by nothing once it has none.
     *
     * MUTATION: have `sameDecoder` answer true for two guards with no address, and this fails.
     */
    @Test
    public void testAGuardWithNoAddressIsMatchedBySquare()
    {
        assertTrue(new GuardSignal(0, null, HERE).sameDecoder(new GuardSignal(88, null, HERE)));
        assertFalse(new GuardSignal(0, null, HERE).sameDecoder(new GuardSignal(0, null, THERE)));
        assertFalse(new GuardSignal(0, null, null).sameDecoder(new GuardSignal(0, null, null)),
            "two guards with neither address nor square were taken for one decoder");
    }

    /**
     * The name the running layout commands a guard by is an accessory's: the protocol is named only for DCC.
     *
     * MUTATION: drop the protocol from `accessoryName`, and this fails.
     */
    @Test
    public void testItsNameIsTheAccessorysName()
    {
        assertEquals(new GuardSignal(88, null, HERE).accessoryName(), "Signal 88");
        assertEquals(new GuardSignal(88, accessoryDecoderType.DCC, null).accessoryName(), "Signal 88 DCC");
    }

    /**
     * The same guard on another square, or on none, keeps its address and protocol.
     *
     * MUTATION: have `at` drop the protocol, and this fails.
     */
    @Test
    public void testMovedItKeepsItsAddressAndProtocol()
    {
        GuardSignal moved = new GuardSignal(88, accessoryDecoderType.DCC, HERE).at(null);

        assertEquals(moved.address, 88);
        assertEquals(moved.protocol, accessoryDecoderType.DCC);
        assertNull(moved.square);
    }
}
