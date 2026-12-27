package unit;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.base.DeviceTile;

/**
 * `DeviceTile.forgetReplaced` and `DeviceTile.updateAll` on their own, with fake tiles: the arriving tile decides what it replaces.  The integration
 * test, with the track diagram's own labels, is `core.testLayoutTiles.testARebuiltSquareDropsTheLabelItReplaces`.
 */
public class testDeviceTile
{
    /** A tile that replaces exactly the tiles it is told to. */
    private static final class Fake implements DeviceTile
    {
        private final Set<DeviceTile> replaced = new HashSet<>();
        private final boolean open;
        private String drawn = "";

        Fake()
        {
            this(true);
        }

        Fake(boolean open)
        {
            this.open = open;
        }

        Fake replacing(DeviceTile... older)
        {
            replaced.addAll(Arrays.asList(older));
            return this;
        }

        @Override
        public void updateImage(boolean highlight)
        {
            drawn += highlight ? "!" : ".";
        }

        @Override
        public boolean isParentVisible()
        {
            return open;
        }

        @Override
        public boolean replaces(DeviceTile older)
        {
            return replaced.contains(older);
        }
    }

    private static Set<DeviceTile> registered(DeviceTile... tiles)
    {
        return new HashSet<>(Arrays.asList(tiles));
    }

    /**
     * Every tile the arriving one replaces goes; the rest stay, and so does the arriving one even when it says it
     * replaces itself (a label registered again is already in the set).
     *
     * MUTATION: in `DeviceTile.forgetReplaced`, leave out `existing != arriving`, or the `i.remove()`, or ask
     * `existing.replaces(arriving)`, or `return` after the first `i.remove()`, and this fails.
     */
    @Test
    public void testAReplacedTileGoesAndTheArrivingOneStays()
    {
        Fake older = new Fake();
        Fake older2 = new Fake();
        Fake elsewhere = new Fake();
        Fake arriving = new Fake();

        arriving.replacing(older, older2, arriving);

        Set<DeviceTile> tiles = registered(older, older2, elsewhere, arriving);

        DeviceTile.forgetReplaced(tiles, arriving);

        assertEquals(tiles, registered(elsewhere, arriving), "only the replaced tiles go");
    }

    /**
     * A tile the arriving one cannot place is kept, even where the older tile would claim the arriving one: a missed
     * prune is a slow leak, a wrong one a dead tile.
     *
     * MUTATION: in `DeviceTile.forgetReplaced`, remove where `replaces` answers false, or ask the older tile, and this
     * fails.
     */
    @Test
    public void testATileThatCannotTellIsKept()
    {
        Fake arriving = new Fake();
        Fake older = new Fake().replacing(arriving);
        Fake other = new Fake();

        Set<DeviceTile> tiles = registered(older, other);

        DeviceTile.forgetReplaced(tiles, arriving);

        assertEquals(tiles, registered(older, other), "a tile the arriving one does not replace was dropped");
    }

    /**
     * No set, or no arriving tile, changes nothing and throws nothing (an export grid registers with no window).
     *
     * MUTATION: in `DeviceTile.forgetReplaced`, leave out the null check, and this fails.
     */
    @Test
    public void testNullArgumentsDoNothing()
    {
        Fake kept = new Fake();
        Set<DeviceTile> tiles = registered(kept);

        DeviceTile.forgetReplaced(null, new Fake().replacing(kept));
        DeviceTile.forgetReplaced(tiles, null);

        assertEquals(tiles, registered(kept), "a null arrival changed the set");
    }

    /**
     * An update redraws every tile, as highlighted as it is told, and drops those whose window is closed.
     *
     * MUTATION: in `DeviceTile.updateAll`, leave out the `i.remove()`, or the `updateImage`, or hand on `false`, and
     * this fails.
     */
    @Test
    public void testAnUpdateRedrawsAllAndDropsTheClosed()
    {
        Fake open = new Fake();
        Fake closed = new Fake(false);
        Set<DeviceTile> tiles = registered(open, closed);

        DeviceTile.updateAll(tiles, false);

        assertEquals(tiles, registered(open), "the closed window's tile goes, the other stays");

        DeviceTile.updateAll(tiles, true);

        assertEquals(open.drawn + " " + closed.drawn, ".! .");
    }
}
