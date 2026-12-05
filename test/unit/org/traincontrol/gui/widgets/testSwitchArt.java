package org.traincontrol.gui.widgets;

import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `SwitchArt` on its own (FR-232): the switch kinds it draws, unturned on a clear square, set roads as track over the
 * unset roads' light gray bands; and the two `TilePen` parts it adds.  Its integration test is
 * `ui.testTilesLookAsTheyDid`.
 */
public class testSwitchArt
{
    private static final SwitchArt ART = new SwitchArt();

    private static final int UNSET = 0xffcccccc;

    private static BufferedImage drawn(String kind, int state, int s)
    {
        return testTilePen.drawn(s, p -> ART.draw(p, kind, state));
    }

    /** As testTilePen.pixels, and each "x,y" in {@code unset} has the unset road's gray. */
    private static void pixels(BufferedImage image, String what, String spec, String unset)
    {
        testTilePen.pixels(image, what, spec);

        for (String xy : unset.isEmpty() ? new String[0] : unset.split(" "))
        {
            String[] at = xy.split(",");
            assertEquals(Integer.toHexString(image.getRGB(Integer.parseInt(at[0]), Integer.parseInt(at[1]))),
                Integer.toHexString(UNSET), what + " at (" + xy + ")");
        }
    }

    private static void pixels(String kind, int state, int s, String spec, String unset)
    {
        pixels(drawn(kind, state, s), kind + " in state " + state + " at " + s, spec, unset);
    }

    private static void pen(int s, Consumer<TilePen> draw, String what, String spec, String unset)
    {
        pixels(testTilePen.drawn(s, draw), what, spec, unset);
    }

    /**
     * It draws the switches, the three-way, the double slip, the scissors and the five fixed custom kinds, and nothing
     * else.
     *
     * MUTATION: drop "custom_perm_y" from `SwitchArt.ROADS`.
     */
    @Test
    public void testItDrawsTheSwitchKinds()
    {
        for (String kind : new String[] {"switch_left", "switch_right", "switch_y", "threeway", "crossswitch",
            "custom_scissors", "custom_perm_left", "custom_perm_right", "custom_perm_y", "custom_perm_threeway",
            "custom_perm_scissors"}) assertTrue(ART.draws(kind), kind);

        for (String kind : new String[] {"straight", "curve", "signal", "s88", "turntable", "lamp"})
        {
            assertFalse(ART.draws(kind), kind);
        }
    }

    /**
     * An unset road is a plain band in #cccccc as wide as the rail, a straight or a chord, with no edge lines.
     *
     * MUTATION: in `TilePen.unset`, draw the straight band with edge lines (`rail(road, 0, s)`).
     */
    @Test
    public void testAnUnsetRoadIsAPlainLightBand()
    {
        pen(60, p -> p.unset("WE", "NE"), "unset roads west-east and north-east at 60", "30,21 . 30,38 . 55,5 . 5,50 .",
            "0,22 30,37 30,30 59,22 45,15");
    }

    /**
     * Set roads draw the chords' rails and dashes first, then the straights', so a chord's dash ends at the straight's
     * edge line as in the 120 art.
     *
     * MUTATION: in `TilePen.roads`, draw all rails then all dashes (`rails(roads); dashes(roads)`).
     */
    @Test
    public void testAChordsDashEndsUnderTheStraight()
    {
        pen(120, p -> p.roads("NS", "SW"), "a straight over a chord with its dash at 120", "44,98 E 45,98 E 40,98 D",
            "");
    }

    /**
     * A switch's set road is track over its unset road: unset, the straight's edge line covers the light band; set,
     * the chord's black covers it.
     *
     * MUTATION: in `SwitchArt.draw`, draw the unset roads after the set ones.
     */
    @Test
    public void testTheSetRoadLiesOverTheUnset()
    {
        pixels("switch_left", 0, 30, "11,22 E 14,22 E 13,15 D 11,0 E", "2,15 10,22");
        pixels("switch_left", 1, 30, "1,15 B 10,22 B 6,22 D", "13,5 13,22");
    }

    /**
     * Each state sets its own roads: the three-way's second sets south-east, the double slip's active sets the two
     * chords over the light cross, the scissors' active sets the chevron over the light straight.
     *
     * MUTATION: in `SwitchArt.ROADS`, make the three-way's second state set south-west.
     */
    @Test
    public void testEachStateSetsItsRoads()
    {
        pixels("threeway", 2, 30, "28,15 B 19,22 B", "13,5 2,15 15,22");
        pixels("crossswitch", 1, 30, "0,15 B 27,15 B 13,0 B", "15,15 13,22");
        pixels("custom_scissors", 1, 30, "17,5 B 28,15 B 19,5 D", "13,5 13,15");
    }

    /**
     * A state the kind lacks draws its first: a fixed custom kind looks the same in any state, and so does a switch
     * asked for a three-way's second state.
     *
     * MUTATION: in `SwitchArt.draw`, draw the kind's last state instead (`: states.length - 1`).
     */
    @Test
    public void testAStateTheKindLacksDrawsItsFirst()
    {
        for (String[] each : new String[][] {{"custom_perm_left", "1"}, {"switch_left", "2"}, {"switch_y", "2"}})
        {
            BufferedImage first = drawn(each[0], 0, 30), other = drawn(each[0], Integer.parseInt(each[1]), 30);

            for (int y = 0; y < 30; y++) for (int x = 0; x < 30; x++)
            {
                assertEquals(other.getRGB(x, y), first.getRGB(x, y),
                    each[0] + " in state " + each[1] + " at " + x + "," + y);
            }
        }
    }
}
