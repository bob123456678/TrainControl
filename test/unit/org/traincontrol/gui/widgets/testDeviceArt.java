package org.traincontrol.gui.widgets;

import java.awt.image.BufferedImage;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `DeviceArt` on its own (FR-232): the signal, the route button and the turntable, each unturned on a clear square.  Its
 * integration test is `ui.testTilesLookAsTheyDid`.
 */
public class testDeviceArt
{
    private static final DeviceArt ART = new DeviceArt();

    private static BufferedImage drawn(String kind, int state, int s)
    {
        return testTilePen.drawn(s, p -> ART.draw(p, kind, state));
    }

    /**
     * It draws the signal, the route and the turntable, and nothing else.
     *
     * MUTATION: drop "turntable" from `DeviceArt.draws`.
     */
    @Test
    public void testItDrawsTheDevices()
    {
        for (String kind : new String[] {"signal", "route", "turntable"}) assertTrue(ART.draws(kind), kind);
        for (String kind : new String[] {"straight", "s88", "lamp", "switch_left"}) assertFalse(ART.draws(kind), kind);
    }

    /**
     * The signal: a black head on a post beside the rail; green, its lamp is lit at the head's right end and the bar on
     * the rail is green; red, the lamp at the left end and the bar are red.
     *
     * MUTATION: in `DeviceArt.signal`, light the red lamp at the right end (`aspect == RED ? 39 : 21`).
     */
    @Test
    public void testTheSignal()
    {
        testSensorArt.argb(drawn("signal", 0, 60), "green", "30,30 ff00ff00 39,11 ff00ff00 21,11 ff000000 58,5 ff000000 "
            + "52,12 ff000000 52,5 0 30,40 0");
        testSensorArt.argb(drawn("signal", 1, 60), "red", "30,30 ffff0000 21,11 ffff0000 39,11 ff000000");
    }

    /**
     * The route: an S broken in its middle between two open boxes; lit, the S is yellow inside its black line.
     *
     * MUTATION: in `DeviceArt.route`, fill the boxes (leave out `open.subtract`).
     */
    @Test
    public void testTheRoute()
    {
        testSensorArt.argb(drawn("route", 0, 60), "unlit", "40,21 ff000000 31,31 0 50,20 ff000000 53,20 0 5,41 0");
        testSensorArt.argb(drawn("route", 1, 60), "lit", "40,21 ffffff00 50,20 ff000000 31,31 0");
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
        testSensorArt.argb(drawn("turntable", 0, 60), "at 60", "2,2 ff000000 57,2 ff000000 30,17 ffe6e6e6 "
            + "30,30 ff999999 22,5 ff666666 14,3 0");
        BufferedImage small = drawn("turntable", 0, 30);
        testSensorArt.argb(small, "at 30", "15,6 ff000000 15,9 ffe6e6e6");
        int ring = small.getRGB(15, 7);
        assertTrue((ring & 0xff) < 0x80, "at 30, (15,7) is mostly ring: " + Integer.toHexString(ring));
    }
}
