package org.traincontrol.automationui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.TileGraph.DirectionKey;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import static org.testng.Assert.*;

/**
 * `StoreCollections` on its own: the kinds of collection the companion store keeps, each built here over a bare store
 * with no page index.  The store's registry walks them in `regression.testStoreCollectionsAreHandledEverywhere`,
 * `regression.testAutonomyStoreSettingsMatrix`, `regression.testAutonomyTileMove` and `core.testAutonomyDiagramStore`.
 */
public class testStoreCollections
{
    private final AutonomyCompanionStore store = new AutonomyCompanionStore(null);

    private static TileKey at(String page, int x, int y)
    {
        return new TileKey(page, x, y);
    }

    private static Map<TileKey, TileKey> mapOf(TileKey from, TileKey to)
    {
        Map<TileKey, TileKey> out = new LinkedHashMap<>();
        out.put(from, to);
        return out;
    }

    /**
     * A square-keyed map forgets gone squares and says whether it forgot anything, and its keys follow a move.
     *
     * MUTATION: in `StoreCollections.MapKept.forget`, drop `any |=` so the removal is not counted, and it answers false.
     */
    @Test
    public void testAMapForgetsGoneSquaresAndSaysSo()
    {
        Map<TileKey, String> names = new LinkedHashMap<>();
        names.put(at("A", 1, 1), "one");
        names.put(at("A", 2, 2), "two");
        StoreCollections.MapKept<TileKey, String> kept = new StoreCollections.MapKept<>(store, "pointNames", names,
            map -> Collections.<String, Object>emptyMap(), (root, field, into) -> { });

        assertTrue(kept.forget(Collections.singleton(at("A", 1, 1)), null));
        assertFalse(kept.forget(Collections.singleton(at("B", 9, 9)), null), "nothing there");
        assertEquals(names.keySet(), Collections.singleton(at("A", 2, 2)));

        kept.move(mapOf(at("A", 2, 2), at("A", 3, 3)));

        assertEquals(names.get(at("A", 3, 3)), "two");
        assertEquals(names.size(), 1);
    }

    /**
     * A direction is keyed by a square AND a route, so a gone square takes every route's direction with it.
     *
     * MUTATION: in `StoreCollections.DirectionMapKept.forget`, test `squares.contains(keys.next())` (the key, not its
     * square), and nothing is forgotten.
     */
    @Test
    public void testAGoneSquareTakesEveryRoutesDirection()
    {
        Map<DirectionKey, String> directions = new LinkedHashMap<>();
        directions.put(new DirectionKey(at("A", 1, 1), new RouteId(0, 0)), "N");
        directions.put(new DirectionKey(at("A", 1, 1), new RouteId(1, 0)), "S");
        directions.put(new DirectionKey(at("A", 2, 2), new RouteId(0, 0)), "E");
        StoreCollections.DirectionMapKept kept = new StoreCollections.DirectionMapKept(store, "tileDirections",
            directions);

        assertTrue(kept.forget(Collections.singleton(at("A", 1, 1)), null));
        assertEquals(directions.size(), 1);
        assertEquals(directions.keySet().iterator().next().square(), at("A", 2, 2));
    }

    /**
     * A pairing goes when either end does: a portal whose far end is gone is dropped too, and a caption landed on by
     * the station it names is spared.
     *
     * MUTATION: in `StoreCollections.PairMapKept.forget`, drop the `pairs.remove()` of the loop over values, and the
     * portal pointing at the gone square stays.
     */
    @Test
    public void testAPairingGoesWithEitherEnd()
    {
        Map<TileKey, TileKey> portals = mapOf(at("A", 1, 1), at("B", 1, 1));
        StoreCollections.PairMapKept kept = new StoreCollections.PairMapKept(store, "portals", portals, false);
        portals.put(at("B", 1, 1), at("A", 1, 1));
        portals.put(at("A", 5, 5), at("B", 5, 5));

        assertTrue(kept.forget(Collections.singleton(at("B", 1, 1)), null));
        assertEquals(portals.keySet(), Collections.singleton(at("A", 5, 5)), "both halves of the pair are gone");

        Map<TileKey, TileKey> captions = mapOf(at("A", 4, 1), at("A", 3, 1));
        StoreCollections.PairMapKept labels = new StoreCollections.PairMapKept(store, "captions", captions, true);

        assertFalse(labels.forget(Collections.singleton(at("A", 4, 1)), mapOf(at("A", 3, 1), at("A", 4, 1))),
            "the station it names is landing on it");
        assertEquals(captions.size(), 1);
    }

    /**
     * A list of squares follows a page rename on both halves: the station keyed and every square in its list.
     *
     * MUTATION: in `StoreCollections.ListMapKept.followValues`, drop `.map(to)`, and the listed squares keep the old
     * page.
     */
    @Test
    public void testAListFollowsARenameOnBothHalves()
    {
        Map<TileKey, List<TileKey>> blockers = new LinkedHashMap<>();
        blockers.put(at("A", 1, 1), new ArrayList<>(Arrays.asList(at("A", 2, 2), at("B", 3, 3))));
        StoreCollections.ListMapKept kept = new StoreCollections.ListMapKept(store, "blockedPoints", blockers);

        kept.renamePage("A", "Z");

        assertEquals(blockers.keySet(), Collections.singleton(at("Z", 1, 1)));
        assertEquals(blockers.get(at("Z", 1, 1)), Arrays.asList(at("Z", 2, 2), at("B", 3, 3)));

        Set<TileKey> onB = new LinkedHashSet<>();
        kept.squaresOn("B", onB);

        assertEquals(onB, Collections.singleton(at("B", 3, 3)), "a listed square on another page counts there");
    }

    /**
     * Guards written and read back keep their address and protocol, and one known only by address (no square)
     * survives too.
     *
     * MUTATION: in `StoreCollections.GuardMapKept.write`, put null for "protocol", and the DCC guard reads back as MM2.
     */
    @Test
    public void testGuardsComeBackWithTheirAddresses()
    {
        Map<TileKey, List<GuardSignal>> guards = new LinkedHashMap<>();
        guards.put(at("A", 1, 1), new ArrayList<>(Arrays.asList(
            new GuardSignal(12, Accessory.accessoryDecoderType.DCC, at("A", 2, 1)),
            new GuardSignal(40, Accessory.accessoryDecoderType.MM2, null))));
        StoreCollections.GuardMapKept kept = new StoreCollections.GuardMapKept(store, "stationSignals",
            "stationSignalAddresses", guards);

        JSONObject root = new JSONObject();
        kept.write(root);
        guards.clear();
        kept.read(new JSONObject(root.toString()));

        List<GuardSignal> back = guards.get(at("A", 1, 1));

        assertNotNull(back, "nothing read back from " + root);
        assertEquals(back.size(), 2, root.toString());
        assertEquals(back.get(0).address, 12);
        assertEquals(back.get(0).protocol, Accessory.accessoryDecoderType.DCC);
        assertEquals(back.get(0).square, at("A", 2, 1));
        assertEquals(back.get(1).address, 40);
        assertNull(back.get(1).square);
    }

    /**
     * A set of squares follows a page rename, members on other pages untouched.
     *
     * MUTATION: in `StoreCollections.SquareSetKept.renamePage`, add `key` instead of its rekeyed square, and the
     * station stays on the old page.
     */
    @Test
    public void testASetOfSquaresFollowsARename()
    {
        Set<TileKey> stations = new LinkedHashSet<>(Arrays.asList(at("A", 1, 1), at("B", 1, 1)));
        StoreCollections.SquareSetKept kept = new StoreCollections.SquareSetKept(store, "stations", stations);

        kept.renamePage("A", "Z");

        assertEquals(stations, new LinkedHashSet<>(Arrays.asList(at("Z", 1, 1), at("B", 1, 1))));
        assertTrue(kept.forget(Collections.singleton(at("B", 1, 1)), null));
        assertEquals(stations, Collections.singleton(at("Z", 1, 1)));
    }

    /**
     * A set of whole pages follows a page rename and ignores the square-level sites.
     *
     * MUTATION: in `StoreCollections.PageSetKept.renamePage`, drop `set.add(to)`, and the renamed page leaves the set.
     */
    @Test
    public void testASetOfPagesFollowsARename()
    {
        Set<String> excluded = new LinkedHashSet<>(Arrays.asList("A", "B"));
        StoreCollections.PageSetKept kept = new StoreCollections.PageSetKept(store, "excludedPages", excluded);

        kept.renamePage("A", "Z");
        kept.renamePage("Q", "R");

        assertEquals(excluded, new LinkedHashSet<>(Arrays.asList("B", "Z")));
        assertFalse(kept.forget(Collections.singleton(at("B", 1, 1)), null));
        assertNull(kept.snapshotOf("B"));
        assertEquals(excluded.size(), 2);
    }
}
