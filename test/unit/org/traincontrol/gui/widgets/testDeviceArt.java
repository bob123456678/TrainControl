package org.traincontrol.gui.widgets;

import java.awt.image.BufferedImage;
import static org.testng.Assert.*;
import static org.traincontrol.gui.widgets.testTilePen.argb;
import static org.traincontrol.gui.widgets.testTilePen.drawn;
import org.testng.annotations.Test;

/**
 * `DeviceArt` on its own (FR-232): the signal, the route button and the turntable, each unturned on a clear square.  Its
 * integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testDeviceArt
{
    private static final DeviceArt ART = new DeviceArt();

    /**
     * The signal: a black head on a post beside the rail; green, its lamp is lit at the head's right end and the bar on
     * the rail is green; red, the lamp at the left end and the bar are red.
     *
     * MUTATION: in `DeviceArt.signal`, light the red lamp at the right end (`aspect == RED ? 39 : 21`).
     */
    @Test
    public void testTheSignal()
    {
        argb(drawn(ART, "signal", 0, 60), "green", "30,30 ff00ff00 39,11 ff00ff00 21,11 ff000000 58,5 ff000000 "
            + "52,12 ff000000 52,5 0 30,40 0");
        argb(drawn(ART, "signal", 1, 60), "red", "30,30 ffff0000 21,11 ffff0000 39,11 ff000000");
    }

    /**
     * The route: an S broken in its middle between two open boxes, ending flat in their walls so the holes stay clear;
     * lit, the S is yellow inside its black line, and at 30 its gap is narrower and higher, a clear row, as today's.
     *
     * MUTATION: in `DeviceArt.route`, fill the boxes (leave out `open.subtract`) or narrow their holes, or draw the lit
     * 30 as the others (`small = false`); in `DeviceArt.broken`, the stroke's default square cap.
     */
    @Test
    public void testTheRoute()
    {
        assertEquals(drawn(ART, "route", 1, 30).getRGB(15, 15), 0, "lit at 30, the S breaks at (15,15)");
        assertTrue(drawn(ART, "route", 1, 30).getRGB(15, 16) >>> 24 > 0x80, "lit at 30, the S runs on at (15,16)");
        argb(drawn(ART, "route", 0, 60), "unlit", "40,21 ff000000 31,31 0 50,20 ff000000 52,20 0 54,20 0 5,41 0");
        argb(drawn(ART, "route", 1, 60), "lit", "40,21 ffffff00 50,20 ff000000 52,20 0 31,31 0");
    }

    /**
     * The turntable: spokes to the corners, a light pit on a black disc, and the bridge across it with its dash; at 30
     * the disc's ring stays 1.9 px wide, as the 30 art's.
     *
     * MUTATION: in `DeviceArt.turntable`, drop the ring's 1.9 px least width (`p.u(2.6)` alone).
     */
    @Test
    public void testTheTurntable()
    {
        argb(drawn(ART, "turntable", 0, 60), "at 60", "2,2 ff000000 57,2 ff000000 30,17 ffe6e6e6 "
            + "30,30 ff999999 22,5 ff666666 14,3 0");
        BufferedImage small = drawn(ART, "turntable", 0, 30);
        argb(small, "at 30", "15,6 ff000000 15,9 ffe6e6e6");
        int ring = small.getRGB(15, 7);
        assertTrue((ring & 0xff) < 0x80, "at 30, (15,7) is mostly ring: " + Integer.toHexString(ring));
    }

    /**
     * It draws the signal, the route and the turntable, and nothing else.
     *
     * MUTATION: drop "turntable" from `DeviceArt.draws`.
     */
    @Test
    public void testItDrawsTheDevices()
    {
        testTilePen.draws(ART, "signal route turntable", "straight s88 lamp switch_left");
    }
}
