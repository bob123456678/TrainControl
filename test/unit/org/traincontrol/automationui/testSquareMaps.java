package org.traincontrol.automationui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import static org.testng.Assert.*;

/**
 * `SquareMaps` on its own: the companion store's helpers over maps and sets of squares.  The store's doors are claimed
 * in `regression.testAutonomyTileMove`, `regression.testStationLabelsFollowMoves`,
 * `regression.testAutonomyStoreSettingsMatrix` and `regression.testDiagramShiftKeepsSetup`.
 */
public class testSquareMaps
{
    private static TileKey at(String page, int x, int y)
    {
        return new TileKey(page, x, y);
    }

    /**
     * A stored key is on the page it parses to: a page named "Yard: Upper" is not the page "Yard", and a direction key
     * with a `#` suffix is on its square's page.
     *
     * MUTATION: in `SquareMaps.isOnPage(String, String)`, drop the `#` branch, and the suffixed key is on no page.
     */
    @Test
    public void testAKeyIsOnThePageItParsesTo()
    {
        assertTrue(SquareMaps.isOnPage("Yard:1,2", "Yard"));
        assertFalse(SquareMaps.isOnPage("Yard: Upper:1,2", "Yard"), "a page whose name starts with another's");
        assertTrue(SquareMaps.isOnPage("Yard: Upper:1,2", "Yard: Upper"));
        assertTrue(SquareMaps.isOnPage("Yard:1,2#S,0", "Yard"), "a direction key");
        assertFalse(SquareMaps.isOnPage("Yard", "Yard"), "a key that is not a square");
        assertFalse(SquareMaps.isOnPage((String) null, "Yard"));
        assertTrue(SquareMaps.isOnPage(at("Yard", 1, 2), "Yard"));
        assertFalse(SquareMaps.isOnPage((TileKey) null, "Yard"));
    }

    /**
     * A page rename rewrites only that page's keys, carrying a direction key's suffix across; a page whose name starts
     * with the old one keeps its keys.
     *
     * MUTATION: in `SquareMaps.rekeyOne(String, String, String)`, leave `suffix` off the result, and the direction key
     * loses its state.
     */
    @Test
    public void testARenameReachesOnlyThatPage()
    {
        assertEquals(SquareMaps.rekeyOne("Yard:1,2#S,0", "Yard", "Main"), "Main:1,2#S,0");
        assertEquals(SquareMaps.rekeyOne("Yard: Upper:1,2", "Yard", "Main"), "Yard: Upper:1,2");
        assertEquals(SquareMaps.rekeyOne("not a square", "Yard", "Main"), "not a square");
        assertNull(SquareMaps.rekeyOne((String) null, "Yard", "Main"));
        assertEquals(SquareMaps.rekeyOne(at("Yard", 3, 4), "Yard", "Main"), at("Main", 3, 4));
        assertEquals(SquareMaps.rekeyOne(at("Other", 3, 4), "Yard", "Main"), at("Other", 3, 4));

        Map<TileKey, String> names = new LinkedHashMap<>();
        names.put(at("Yard", 1, 1), "a");
        names.put(at("Other", 1, 1), "b");

        SquareMaps.rekey(names, "Yard", "Main");

        assertEquals(names.get(at("Main", 1, 1)), "a");
        assertEquals(names.get(at("Other", 1, 1)), "b");
        assertEquals(names.size(), 2);
    }

    /**
     * Squares dragged to new places take their entries along; an entry moving onto a square being vacated is not
     * overwritten by the one leaving it, and a moved entry wins over one that stayed.
     *
     * MUTATION: in `SquareMaps.moveKeys`, put each moved entry in the first loop (one pass), and the entry moved onto a
     * square that stayed loses to it.
     */
    @Test
    public void testMovedSquaresTakeTheirEntries()
    {
        Map<TileKey, String> swap = new LinkedHashMap<>();
        swap.put(at("P", 0, 0), "a");
        swap.put(at("P", 1, 0), "b");

        Map<TileKey, TileKey> moves = new LinkedHashMap<>();
        moves.put(at("P", 0, 0), at("P", 1, 0));
        moves.put(at("P", 1, 0), at("P", 0, 0));

        SquareMaps.moveKeys(swap, moves);

        assertEquals(swap.get(at("P", 1, 0)), "a");
        assertEquals(swap.get(at("P", 0, 0)), "b");

        Map<TileKey, String> onto = new LinkedHashMap<>();
        onto.put(at("P", 0, 0), "moved");
        onto.put(at("P", 1, 0), "stayed");

        SquareMaps.moveKeys(onto, Collections.singletonMap(at("P", 0, 0), at("P", 1, 0)));

        assertEquals(onto, Collections.singletonMap(at("P", 1, 0), "moved"));

        Set<TileKey> members = new LinkedHashSet<>(Arrays.asList(at("P", 0, 0), at("P", 5, 5)));

        SquareMaps.moveMembers(members, Collections.singletonMap(at("P", 0, 0), at("P", 2, 2)));

        assertEquals(members, new LinkedHashSet<>(Arrays.asList(at("P", 2, 2), at("P", 5, 5))));
    }

    /**
     * File keys sort by page id as text, then row, then column, with a key that is not a square after them all.
     *
     * MUTATION: in `SquareMaps.bySquare`, compare the column before the row, and the first two keys swap.
     */
    @Test
    public void testFileKeysSortBySquare()
    {
        List<String> keys = new ArrayList<>(Arrays.asList("x", "2:0,0", "1:0,2", "1:5,1", "10:9,9"));

        keys.sort(SquareMaps::bySquare);

        assertEquals(keys, Arrays.asList("1:5,1", "1:0,2", "10:9,9", "2:0,0", "x"));
    }

    /**
     * A station's list is stored without duplicates, nulls, or what the caller refuses, and an empty one clears the
     * entry; it is read back as a copy without nulls, and stations with nothing are left out of the whole.
     *
     * MUTATION: in `SquareMaps.putList`, drop `!keys.contains(one)`, and the repeated square is kept twice.
     */
    @Test
    public void testAStationsListIsKeptClean()
    {
        TileKey station = at("P", 0, 0);
        TileKey one = at("P", 1, 0);
        TileKey two = at("P", 2, 0);

        Map<TileKey, List<TileKey>> map = new LinkedHashMap<>();

        SquareMaps.putList(map, station, Arrays.asList(one, null, one, station, two), square -> square.equals(station));

        assertEquals(map.get(station), Arrays.asList(one, two));

        map.get(station).add(null);

        assertEquals(SquareMaps.listOf(map, station), Arrays.asList(one, two), "read back without nulls");
        assertTrue(SquareMaps.listOf(map, null).isEmpty());

        map.put(at("P", 9, 9), new ArrayList<>());

        assertEquals(SquareMaps.listsOf(map).keySet(), Collections.singleton(station), "an empty list is left out");

        SquareMaps.putList(map, station, Collections.<TileKey>emptyList(), square -> false);

        assertFalse(map.containsKey(station), "an empty list clears the entry");
    }

    /**
     * A page's snapshot of a paired map takes every entry with either end on the page, and putting it back first
     * removes every entry mentioning the page, so no pair is left half restored.
     *
     * MUTATION: in `SquareMaps.onPageEitherEnd(Map, String)`, test only the key, and the pair whose far end is on the
     * page is missed.
     */
    @Test
    public void testAPageSnapshotTakesEitherEnd()
    {
        Map<TileKey, TileKey> pairs = new LinkedHashMap<>();
        pairs.put(at("A", 0, 0), at("B", 0, 0));
        pairs.put(at("C", 0, 0), at("A", 1, 1));
        pairs.put(at("C", 2, 2), at("C", 3, 3));

        Map<TileKey, TileKey> onA = SquareMaps.onPageEitherEnd(pairs, "A");

        assertEquals(onA.keySet(), new LinkedHashSet<>(Arrays.asList(at("A", 0, 0), at("C", 0, 0))));

        pairs.put(at("A", 5, 5), at("C", 9, 9));

        SquareMaps.putBackEitherEnd(pairs, "A", onA);

        assertEquals(pairs.keySet(), new LinkedHashSet<>(Arrays.asList(at("C", 2, 2), at("A", 0, 0), at("C", 0, 0))));

        Map<TileKey, List<TileKey>> lists = new LinkedHashMap<>();
        lists.put(at("C", 0, 0), Arrays.asList(at("C", 1, 1), at("A", 2, 2)));
        lists.put(at("C", 5, 5), Arrays.asList(at("C", 6, 6)));

        assertEquals(SquareMaps.onPageEitherEnd(lists, "A", true).keySet(), Collections.singleton(at("C", 0, 0)));

        SquareMaps.putBackEitherEnd(lists, "A", null, true);

        assertEquals(lists.keySet(), Collections.singleton(at("C", 5, 5)));
    }

    /**
     * Pointers at gone squares leave each list, which is replaced rather than changed, and an emptied entry goes;
     * each dropped pointer is told, and the answer says whether anything went.
     *
     * MUTATION: in `SquareMaps.dropPointers`, drop `pairs.remove()`, and the emptied entry stays.
     */
    @Test
    public void testGonePointersAreDroppedAndTold()
    {
        TileKey gone = at("P", 9, 9);

        List<TileKey> mixed = new ArrayList<>(Arrays.asList(at("P", 1, 1), gone));

        Map<TileKey, List<TileKey>> map = new LinkedHashMap<>();
        map.put(at("P", 0, 0), mixed);
        map.put(at("P", 5, 5), new ArrayList<>(Collections.singletonList(gone)));

        List<TileKey> told = new ArrayList<>();

        assertTrue(SquareMaps.dropPointers(map, gone::equals, told::add));

        assertEquals(map, Collections.singletonMap(at("P", 0, 0), Collections.singletonList(at("P", 1, 1))));
        assertEquals(told, Arrays.asList(gone, gone));
        assertEquals(mixed.size(), 2, "the list is replaced, not changed in place");
        assertFalse(SquareMaps.dropPointers(map, gone::equals, told::add), "nothing more to drop");
    }

    /**
     * Entries whose square left the diagram are forgotten and named, as the report shows them.
     *
     * MUTATION: in `SquareMaps.dropMissing`, test `existing.contains` without the `!`, and the wrong entry goes.
     */
    @Test
    public void testMissingSquaresAreForgotten()
    {
        Map<TileKey, Integer> lengths = new LinkedHashMap<>();
        lengths.put(at("P", 0, 0), 10);
        lengths.put(at("P", 1, 0), 20);

        Set<TileKey> existing = Collections.singleton(at("P", 0, 0));

        assertEquals(SquareMaps.asStrings(SquareMaps.dropMissing(lengths, existing)),
            Collections.singletonList(at("P", 1, 0).toString()));
        assertEquals(lengths.keySet(), existing);

        Set<TileKey> members = new LinkedHashSet<>(Arrays.asList(at("P", 0, 0), at("P", 3, 3)));

        assertEquals(SquareMaps.dropMissingMembers(members, existing), Collections.singletonList(at("P", 3, 3)));
        assertEquals(members, existing);
    }
}
