package org.traincontrol.automationui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.json.JSONObject;
import org.traincontrol.automationui.TileGraph.SquareKeyed;
import org.traincontrol.automationui.TileGraph.TileKey;

/** The companion store's static helpers over maps and sets of squares: by page, moved, renamed and dropped. */
final class SquareMaps
{
    private SquareMaps()
    {
    }

    /** A station's list in one of the square-to-squares maps, as a copy without nulls; empty for none. */
    static List<TileKey> listOf(Map<TileKey, List<TileKey>> map, TileKey station)
    {
        List<TileKey> out = new ArrayList<>();

        if (station == null) return out;

        List<TileKey> keys = map.get(station);

        if (keys != null) for (TileKey key : keys) if (key != null) out.add(key);

        return out;
    }

    /** Every station with a list in one of the square-to-squares maps, against that list as `listOf` gives it. */
    static Map<TileKey, List<TileKey>> listsOf(Map<TileKey, List<TileKey>> map)
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();

        for (TileKey station : map.keySet())
        {
            if (station == null) continue;

            List<TileKey> squares = listOf(map, station);

            if (!squares.isEmpty()) out.put(station, squares);
        }

        return out;
    }

    /** Stores a station's list de-duplicated, without nulls or what `refused` turns away; empty clears it. */
    static void putList(Map<TileKey, List<TileKey>> into, TileKey station, List<TileKey> given,
        Predicate<TileKey> refused)
    {
        if (station == null) return;

        List<TileKey> keys = new ArrayList<>();

        if (given != null)
        {
            for (TileKey one : given) if (one != null && !keys.contains(one) && !refused.test(one)) keys.add(one);
        }

        if (keys.isEmpty()) into.remove(station);
        else into.put(station, keys);
    }

    /** Renames, in place, the Point names a configuration stores by name (timetable legs, standing trains). */
    static void renameStoredPoints(JSONObject configuration, java.util.function.UnaryOperator<String> rename)
    {
        for (AutonomySession.NamedLeg leg : AutonomySession.legsOf(configuration))
        {
            for (int end = 0; end < 2; end++)
            {
                String name = leg.get(end), renamed = rename.apply(name);

                if (!renamed.equals(name)) leg.set(end, renamed);
            }
        }
    }

    static Set<TileKey> asKeys(Collection<TileKey> tiles)
    {
        Set<TileKey> keys = new LinkedHashSet<>();

        if (tiles == null) return keys;

        for (TileKey tile : tiles)
        {
            if (tile != null) keys.add(tile);
        }

        return keys;
    }

    /** Whether a square is on a page (FR-013): a field comparison, not a split of the string on a colon (OB-071). */
    static boolean isOnPage(TileKey key, String page)
    {
        return key != null && key.getPage().equals(page);
    }

    /** Adds the squares of `from` on this page to `into`, read from a copy of `from`. */
    static void addOnPage(Collection<TileKey> from, String page, Set<TileKey> into)
    {
        for (TileKey key : new ArrayList<>(from)) if (isOnPage(key, page)) into.add(key);
    }

    /** Whether a stored key is on this page by what it PARSES to: a page may be called "Yard: Upper". */
    static boolean isOnPage(String key, String page)
    {
        TileKey parsed = key == null ? null : AutonomyCompanionStore.parseTileKey(key);

        // A suffixed direction key ("page:x,y#state,index") belongs to the page of its square.
        if (parsed == null && key != null && key.lastIndexOf('#') > 0)
        {
            parsed = AutonomyCompanionStore.parseTileKey(key.substring(0, key.lastIndexOf('#')));
        }

        return parsed != null && parsed.getPage().equals(page);
    }

    /** The same map with each list copied, so that nothing which edits a list in place can reach it. */
    static Map<TileKey, List<TileKey>> copyLists(Map<TileKey, List<TileKey>> from)
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();

        if (from == null) return out;

        for (Map.Entry<TileKey, List<TileKey>> entry : from.entrySet())
        {
            out.put(entry.getKey(), entry.getValue() == null
                ? null : new ArrayList<>(entry.getValue()));
        }

        return out;
    }

    /** The entries of one collection on one page. */
    static <K extends SquareKeyed<K>, T> Map<K, T> onPage(Map<K, T> from, String page)
    {
        Map<K, T> out = new LinkedHashMap<>();

        for (Map.Entry<K, T> entry : from.entrySet())
        {
            if (isOnPage(entry.getKey().square(), page)) out.put(entry.getKey(), entry.getValue());
        }

        return out;
    }

    /** One page's entries of a map whose VALUES are squares too: every entry that MENTIONS the page. */
    static Map<TileKey, TileKey> onPageEitherEnd(Map<TileKey, TileKey> from, String page)
    {
        Map<TileKey, TileKey> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, TileKey> entry : from.entrySet())
        {
            if (isOnPage(entry.getKey(), page)
                || (entry.getValue() != null && isOnPage(entry.getValue(), page)))
            {
                out.put(entry.getKey(), entry.getValue());
            }
        }

        return out;
    }

    /** Whether a square, or any square on its list, is on the page. */
    static boolean mentionsPage(TileKey key, List<TileKey> held, String page)
    {
        if (isOnPage(key, page)) return true;

        if (held != null) for (TileKey one : held) if (isOnPage(one, page)) return true;

        return false;
    }

    /** The same, for a map of squares to LISTS of squares. */
    static Map<TileKey, List<TileKey>> onPageEitherEnd(
        Map<TileKey, List<TileKey>> from, String page, boolean lists)
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, List<TileKey>> entry : from.entrySet())
        {
            if (mentionsPage(entry.getKey(), entry.getValue(), page)) out.put(entry.getKey(), entry.getValue());
        }

        return out;
    }

    /** Puts back a page's entries where values are squares too: all MENTIONING the page go, then the snapshot. */
    static void putBackEitherEnd(Map<TileKey, TileKey> into, String page,
        Map<TileKey, TileKey> was)
    {
        for (Iterator<Map.Entry<TileKey, TileKey>> pairs = into.entrySet().iterator();
            pairs.hasNext();)
        {
            Map.Entry<TileKey, TileKey> pair = pairs.next();

            if (isOnPage(pair.getKey(), page)
                || (pair.getValue() != null && isOnPage(pair.getValue(), page)))
            {
                pairs.remove();
            }
        }

        if (was != null) into.putAll(was);
    }

    /** The same, for a map of squares to LISTS of squares. */
    static void putBackEitherEnd(Map<TileKey, List<TileKey>> into, String page,
        Map<TileKey, List<TileKey>> was, boolean lists)
    {
        for (Iterator<Map.Entry<TileKey, List<TileKey>>> pairs
            = into.entrySet().iterator(); pairs.hasNext();)
        {
            Map.Entry<TileKey, List<TileKey>> pair = pairs.next();

            if (mentionsPage(pair.getKey(), pair.getValue(), page)) pairs.remove();
        }

        if (was != null) into.putAll(was);
    }

    static Set<TileKey> membersOnPage(Set<TileKey> from, String page)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey key : from)
        {
            if (isOnPage(key, page)) out.add(key);
        }

        return out;
    }

    /** Replaces one page's entries with what a snapshot remembered of them (null leaves it empty). */
    static <K extends SquareKeyed<K>, T> void putBack(Map<K, T> into, String page,
        Map<K, T> was)
    {
        for (Iterator<K> keys = into.keySet().iterator(); keys.hasNext();)
        {
            if (isOnPage(keys.next().square(), page)) keys.remove();
        }

        if (was != null) into.putAll(was);
    }

    static void putMembersBack(Set<TileKey> into, String page, Set<TileKey> was)
    {
        for (Iterator<TileKey> keys = into.iterator(); keys.hasNext();)
        {
            if (isOnPage(keys.next(), page)) keys.remove();
        }

        if (was != null) into.addAll(was);
    }

    /** Follows dragged squares (FR-013) in two passes, so an entry moving ONTO a vacated square wins. */
    static <K extends SquareKeyed<K>, T> void moveKeys(Map<K, T> map,
        Map<TileKey, TileKey> moves)
    {
        Map<K, T> out = new LinkedHashMap<>();

        for (Map.Entry<K, T> entry : map.entrySet())
        {
            if (!moves.containsKey(entry.getKey().square())) out.put(entry.getKey(), entry.getValue());
        }

        for (Map.Entry<K, T> entry : map.entrySet())
        {
            TileKey to = moves.get(entry.getKey().square());

            if (to != null) out.put(entry.getKey().withSquare(to), entry.getValue());
        }

        map.clear();
        map.putAll(out);
    }

    /** The same for a set of squares. */
    static void moveMembers(Set<TileKey> set, Map<TileKey, TileKey> moves)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey key : set)
        {
            TileKey moved = moves.get(key);

            out.add(moved == null ? key : moved);
        }

        set.clear();
        set.addAll(out);
    }

    /** A station together with the page a caption of it sits on, as one value to be compared. */
    static String captionedOnItsPage(String captionKey, Object station)
    {
        TileKey square = AutonomyCompanionStore.parseTileKey(captionKey);

        return station + "\n" + (square == null ? "" : square.getPage());
    }

    /** File keys in square order: page id as text ("10" before "2"), row, column; non-square keys last. */
    static int bySquare(String a, String b)
    {
        TileKey first = AutonomyCompanionStore.parseTileKey(a);
        TileKey second = AutonomyCompanionStore.parseTileKey(b);

        if (first == null || second == null)
        {
            return first == null && second == null ? a.compareTo(b) : first == null ? 1 : -1;
        }

        int byPage = first.getPage().compareTo(second.getPage());

        if (byPage != 0) return byPage;

        int byRow = Integer.compare(first.getY(), second.getY());

        return byRow != 0 ? byRow : Integer.compare(first.getX(), second.getX());
    }

    /** The same square on a renamed page, or the square unchanged (FR-013). */
    static TileKey rekeyOne(TileKey key, String fromPage, String toPage)
    {
        if (key == null) return null;

        return key.getPage().equals(fromPage) ? new TileKey(toPage, key.getX(), key.getY()) : key;
    }

    /**
     * The same key on a renamed page, by isOnPage's rule: renaming "Yard" must not rewrite the keys of "Yard: Upper".
     */
    static String rekeyOne(String key, String fromPage, String toPage)
    {
        if (key == null) return null;

        // The suffix, where there is one, is carried across untouched
        int hash = key.lastIndexOf('#');

        String square = hash > 0 ? key.substring(0, hash) : key;
        String suffix = hash > 0 ? key.substring(hash) : "";

        TileKey parsed = AutonomyCompanionStore.parseTileKey(square);

        if (parsed == null || !parsed.getPage().equals(fromPage)) return key;

        return toPage + ":" + parsed.getX() + "," + parsed.getY() + suffix;
    }

    /** Moves a collection's entries from one page name to another. */
    static <K extends SquareKeyed<K>, T> void rekey(Map<K, T> map, String fromPage,
        String toPage)
    {
        Map<K, T> renamed = new LinkedHashMap<>();

        for (Map.Entry<K, T> entry : map.entrySet())
        {
            renamed.put(
                entry.getKey().withSquare(rekeyOne(entry.getKey().square(), fromPage, toPage)),
                entry.getValue());
        }

        map.clear();
        map.putAll(renamed);
    }

    /** Keys, as the strings a report shows a person (FR-013): the one door where a key becomes its printed form. */
    static <K> List<String> asStrings(List<K> keys)
    {
        List<String> out = new ArrayList<>();

        for (K key : keys) out.add(key.toString());

        return out;
    }

    /** The same, for a plain set of squares: the ones that were dropped. */
    static List<TileKey> dropMissingMembers(Set<TileKey> members, Set<TileKey> existing)
    {
        List<TileKey> gone = new ArrayList<>();

        for (TileKey key : members)
        {
            if (!existing.contains(key)) gone.add(key);
        }

        members.removeAll(gone);

        return gone;
    }

    /** Forgets a collection's entries whose square is no longer on the diagram, answering the keys dropped. */
    static <K extends SquareKeyed<K>, T> List<K> dropMissing(Map<K, T> map,
        Set<TileKey> existing)
    {
        List<K> gone = new ArrayList<>();

        for (K key : map.keySet())
        {
            if (!existing.contains(key.square())) gone.add(key);
        }

        for (K key : gone) map.remove(key);

        return gone;
    }

    /** Drops pointers at gone squares, and entries left empty, telling `dropped` each; true if any went. */
    static boolean dropPointers(Map<TileKey, List<TileKey>> map,
        Predicate<TileKey> gone, java.util.function.Consumer<TileKey> dropped)
    {
        boolean any = false;

        for (Iterator<Map.Entry<TileKey, List<TileKey>>> pairs
            = map.entrySet().iterator(); pairs.hasNext();)
        {
            Map.Entry<TileKey, List<TileKey>> pair = pairs.next();

            List<TileKey> kept = new ArrayList<>();

            for (TileKey pointer : pair.getValue())
            {
                if (!gone.test(pointer)) kept.add(pointer);
                else
                {
                    dropped.accept(pointer);
                    any = true;
                }
            }

            if (kept.isEmpty())
            {
                pairs.remove();
                any = true;
            }
            else pair.setValue(kept);
        }

        return any;
    }
}
