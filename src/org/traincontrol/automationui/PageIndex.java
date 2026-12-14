package org.traincontrol.automationui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automationui.AutonomyCompanionStore.Held;
import org.traincontrol.automationui.TileGraph.DirectionKey;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.SquareKeyed;
import org.traincontrol.automationui.TileGraph.TileKey;
import static org.traincontrol.automationui.AutonomyCompanionStore.HELD_FIELDS;
import static org.traincontrol.automationui.AutonomyCompanionStore.memberSquare;
import static org.traincontrol.automationui.AutonomyCompanionStore.parseTileKey;

/** The store's page index (OB-067): page ids, keys as stored, the fields read in, and what is held for absent pages. */
public final class PageIndex
{
    private final AutonomyCompanionStore owner;

    PageIndex(AutonomyCompanionStore owner)
    {
        this.owner = owner;
    }

    /**
     * Tells the store each page name's id.  Entries are stored against the id, not trusted alone (a reorder could
     * reattach settings), so each id's name is recorded and a mismatch reported at load.
     */
    public void setPageIds(Map<String, String> nameToId)
    {
        owner.pageNameToId.clear();
        owner.pageIdToName.clear();

        if (nameToId == null) return;

        for (Map.Entry<String, String> entry : nameToId.entrySet())
        {
            if (entry.getValue() == null) continue;

            owner.pageNameToId.put(entry.getKey(), entry.getValue());
            owner.pageIdToName.put(entry.getValue(), entry.getKey());
        }
    }

    /** The highest page id ever recorded, live or absent, so no new page reuses a retired one (OB-067); 0 if none. */
    public int highestPageIdSeen()
    {
        int highest = 0;

        for (Collection<String> ids
            : Arrays.asList(owner.pageNamesWhenWritten.keySet(), owner.pageIdToName.keySet()))
        {
            for (String id : ids)
            {
                try
                {
                    highest = Math.max(highest, Integer.parseInt(id.trim()));
                }
                catch (NumberFormatException ignored)
                {
                    // Not a number, so not an id this method can reason about.
                }
            }
        }

        return highest;
    }

    /** The known page names not in `loaded`.  A caller with an incomplete picture must save but not prune (OB-068). */
    public List<String> pagesNotLoaded(Collection<String> loaded)
    {
        List<String> missing = new ArrayList<>();

        if (loaded == null) return missing;

        for (Map.Entry<String, String> written : owner.pageNamesWhenWritten.entrySet())
        {
            String name = written.getValue();

            if (name == null || loaded.contains(name)) continue;

            // Ask by id too, as `resolvePage` does: a page renamed outside TrainControl keeps its id (MT-135).
            String nowCalled = resolvePage(written.getKey());

            if (nowCalled != null && loaded.contains(nowCalled)) continue;

            missing.add(name);
        }

        return missing;
    }

    /**
     * Drops all held for pages the operator called gone for good (FR-018), never inferred (OB-067); returns the count.
     */
    public int forgetHeldPages(Collection<String> goneByName)
    {
        if (goneByName == null || goneByName.isEmpty()) return 0;

        // The ids, not the names: a page may legally be called "5" (OB-092).
        Set<String> parts = new LinkedHashSet<>();

        for (Map.Entry<String, String> was : owner.pageNamesWhenWritten.entrySet())
        {
            if (goneByName.contains(was.getValue())) parts.add(was.getKey());
        }

        int dropped = 0;

        for (Map.Entry<String, Object> field : new LinkedHashMap<>(owner.heldForAbsentPages).entrySet())
        {
            Object holding = field.getValue();

            if (holding instanceof JSONObject)
            {
                JSONObject src = (JSONObject) holding;
                JSONObject keep = new JSONObject();

                for (String key : src.keySet())
                {
                    if (mentionsAny(key, parts) || mentionsAny(src.get(key), parts))
                    {
                        dropped++;
                    }
                    else
                    {
                        keep.put(key, src.get(key));
                    }
                }

                if (keep.length() > 0) owner.heldForAbsentPages.put(field.getKey(), keep);
                else owner.heldForAbsentPages.remove(field.getKey());
            }
            else if (holding instanceof JSONArray)
            {
                JSONArray src = (JSONArray) holding;
                JSONArray keep = new JSONArray();

                for (int at = 0; at < src.length(); at++)
                {
                    if (mentionsAny(src.get(at), parts)) dropped++;
                    else keep.put(src.get(at));
                }

                if (keep.length() > 0) owner.heldForAbsentPages.put(field.getKey(), keep);
                else owner.heldForAbsentPages.remove(field.getKey());
            }
        }

        // Removed by value because the caller knows names and the map is keyed by id.
        owner.pageNamesWhenWritten.values().removeAll(goneByName);

        return dropped;
    }

    /** Whether a stored key, or a value that may be one or a list of them, names a page in {@code parts}. */
    private boolean mentionsAny(Object held, Set<String> parts)
    {
        if (held instanceof JSONArray)
        {
            JSONArray each = (JSONArray) held;

            for (int at = 0; at < each.length(); at++)
            {
                if (mentionsAny(each.get(at), parts)) return true;
            }

            return false;
        }

        if (held instanceof JSONObject) return mentionsAny(((JSONObject) held).opt("square"), parts);
        if (!(held instanceof String)) return false;

        String stored = (String) held;

        int colon = stored.lastIndexOf(':');

        // A bare page name, for excludedPages, which is a list of whole pages rather than of squares.
        return parts.contains(colon < 0 ? stored : stored.substring(0, colon));
    }

    /** Whether keys mean the pages they name; false while a renumber is outstanding, when nothing may delete. */
    public boolean isPageNumberingSuspect()
    {
        return !owner.pageIdConflicts.isEmpty();
    }

    /**
     * Pages whose id now has a different name than when written, old name to current: only a renumbered page, as a
     * rename keeps the id.
     */
    public Map<String, String> getPageIdConflicts()
    {
        return Collections.unmodifiableMap(owner.pageIdConflicts);
    }

    /** The shared object less every entry naming an absent page, which is held; a copy, safe to read in. */
    JSONObject withoutAbsentPages(JSONObject root)
    {
        owner.heldForAbsentPages.clear();

        // Only once a numbering is known: the on-disk repair path's first read knows no page.
        if (owner.pageIdToName.isEmpty()) return root;

        JSONObject out = new JSONObject();

        for (String field : root.keySet()) out.put(field, root.get(field));

        for (Map.Entry<String, Held> field : HELD_FIELDS.entrySet())
        {
            switch (field.getValue())
            {
                case PLAIN:
                    holdEntries(out, field.getKey(), false, false);
                    break;

                case SQUARE_VALUE:
                    holdEntries(out, field.getKey(), true, false);
                    break;

                case SQUARE_LIST_VALUE:
                    holdEntries(out, field.getKey(), false, true);
                    break;

                case SQUARE_LIST:
                    holdElements(out, field.getKey(), false);
                    break;

                case PAGE_LIST:
                    holdElements(out, field.getKey(), true);
                    break;
            }
        }

        return out;
    }

    /** Moves the entries of one keyed field whose squares are not all here into the held set. */
    private void holdEntries(JSONObject root, String field, boolean valueIsASquare,
        boolean valueIsSquares)
    {
        JSONObject src = root.optJSONObject(field);

        if (src == null) return;

        JSONObject keep = new JSONObject();
        JSONObject held = new JSONObject();

        for (String key : src.keySet())
        {
            Object value = src.get(key);

            boolean here = allHere(key);

            if (here && valueIsASquare && value instanceof String) here = allHere((String) value);

            if (here && valueIsSquares)
            {
                if (value instanceof String)
                {
                    here = allHere((String) value);
                }
                else if (value instanceof JSONArray)
                {
                    JSONArray each = (JSONArray) value;

                    for (int at = 0; here && at < each.length(); at++) here = allHere(memberSquare(each.get(at)));
                }
            }

            if (here) keep.put(key, value); else held.put(key, value);
        }

        if (held.length() > 0) owner.heldForAbsentPages.put(field, held);

        root.put(field, keep);
    }

    /** The same for a bare-list field; `wholePages` is true when the elements are page names, not squares. */
    private void holdElements(JSONObject root, String field, boolean wholePages)
    {
        JSONArray src = root.optJSONArray(field);

        if (src == null) return;

        JSONArray keep = new JSONArray();
        JSONArray held = new JSONArray();

        for (int at = 0; at < src.length(); at++)
        {
            String element = String.valueOf(src.get(at));

            boolean here = wholePages ? pageIsHere(element) : allHere(element);

            if (here) keep.put(src.get(at)); else held.put(src.get(at));
        }

        if (held.length() > 0) owner.heldForAbsentPages.put(field, held);

        root.put(field, keep);
    }

    /** Puts a field's held entries into what is about to be written, never over a live one: a returned page wins. */
    void mergeHeld(JSONObject root, String field)
    {
        Object held = owner.heldForAbsentPages.get(field);

        if (held instanceof JSONObject && root.optJSONObject(field) != null)
        {
            JSONObject into = root.getJSONObject(field);
            JSONObject from = (JSONObject) held;

            for (String key : from.keySet())
            {
                if (!into.has(key)) into.put(key, from.get(key));
            }
        }
        else if (held instanceof JSONArray && root.optJSONArray(field) != null)
        {
            JSONArray into = root.getJSONArray(field);
            JSONArray from = (JSONArray) held;

            Set<String> seen = new LinkedHashSet<>();

            for (int at = 0; at < into.length(); at++) seen.add(String.valueOf(into.get(at)));

            for (int at = 0; at < from.length(); at++)
            {
                if (seen.add(String.valueOf(from.get(at)))) into.put(from.get(at));
            }
        }
    }

    /** Reads a square-keyed field, translating each key on arrival (FR-013, OB-067); an unparsable key is dropped. */
    void readSquareMap(JSONObject root, String field, Map<TileKey, String> into)
    {
        readSquareValues(root, field, into, JSONObject::getString);
    }

    /** The same, for the one field whose values are numbers. */
    void readSquareIntMap(JSONObject root, String field, Map<TileKey, Integer> into)
    {
        readSquareValues(root, field, into, JSONObject::getInt);
    }

    /** The square-keyed readers but the pair map: a value read only where its key parses; null drops the entry. */
    private <V> void readSquareValues(JSONObject root, String field, Map<TileKey, V> into,
        java.util.function.BiFunction<JSONObject, String, V> value)
    {
        JSONObject object = root.optJSONObject(field);

        if (object == null) return;

        for (String key : object.keySet())
        {
            TileKey tile = parseTileKey(fromStored(key));
            V read = tile == null ? null : value.apply(object, key);

            if (read != null) into.put(tile, read);
        }
    }

    /** The same for a square VALUE, dropped where it will not parse; read even under a bad key, as it always was. */
    void readSquarePairMap(JSONObject root, String field, Map<TileKey, TileKey> into)
    {
        JSONObject object = root.optJSONObject(field);

        if (object == null) return;

        for (String key : object.keySet())
        {
            TileKey tile = parseTileKey(fromStored(key));
            TileKey value = parseTileKey(fromStored(object.getString(key)));

            if (tile != null && value != null) into.put(tile, value);
        }
    }

    /** The same where the value is one square or an array; a bad member is dropped and the rest kept. */
    void readSquareListMap(JSONObject root, String field, Map<TileKey, List<TileKey>> into)
    {
        readSquareValues(root, field, into, (object, key) ->
        {
            List<TileKey> values = new ArrayList<>();

            Object raw = object.get(key);

            if (raw instanceof JSONArray)
            {
                JSONArray each = (JSONArray) raw;

                for (int i = 0; i < each.length(); i++)
                {
                    TileKey member = parseTileKey(fromStored(each.getString(i)));

                    if (member != null) values.add(member);
                }
            }
            else
            {
                TileKey only = parseTileKey(fromStored(String.valueOf(raw)));

                if (only != null) values.add(only);
            }

            // An entry whose members ALL failed is dropped, not stored empty: `"key": []` is version 2's array form.
            return values.isEmpty() ? null : values;
        });
    }

    /** A set of squares, translated as it is read. */
    void readSquareSet(JSONObject root, String field, Set<TileKey> into)
    {
        JSONArray array = root.optJSONArray(field);

        if (array == null) return;

        for (int i = 0; i < array.length(); i++)
        {
            TileKey tile = parseTileKey(fromStored(array.getString(i)));

            if (tile != null) into.add(tile);
        }
    }

    static void readStringMap(JSONObject root, String field, Map<String, String> into)
    {
        JSONObject object = root.optJSONObject(field);

        if (object == null) return;

        for (String key : object.keySet()) into.put(key, object.getString(key));
    }

    static void readStringSet(JSONObject root, String field, Set<String> into)
    {
        JSONArray array = root.optJSONArray(field);

        if (array == null) return;

        for (int i = 0; i < array.length(); i++) into.add(array.getString(i));
    }

    /** A key as it is stored: the page id where known, else the name, so a page added since still round trips. */
    String toStored(String key)
    {
        // The LAST colon, as in parseTileKey, isOnPage and rekeyOne (OB-071): a page may be called "Yard: Upper".
        int colon = key.lastIndexOf(':');

        if (colon < 0) return key;

        // Every in-memory key belongs to a loaded page (the rest was held back at read time, OB-067).
        // A page NAME equal to another's ID misroutes this and pageOf (OB-067); FR-013 replaces these keys.
        String id = owner.pageNameToId.get(key.substring(0, colon));

        return id == null ? key : id + key.substring(colon);
    }

    String fromStored(String key)
    {
        // The LAST colon - see toStored above.
        int colon = key.lastIndexOf(':');

        if (colon < 0) return key;

        return pageOf(key.substring(0, colon)) + key.substring(colon);
    }

    /** The page a stored key's page part (an id or old file's name) names, or null; the ONE answer to "which page". */
    private String resolvePage(String stored)
    {
        String whenWritten = owner.pageNamesWhenWritten.get(stored);

        // RENUMBERED: the name the file recorded is still in the index, under whatever number.
        if (whenWritten != null && owner.pageNameToId.containsKey(whenWritten)) return whenWritten;

        // RENAMED, or simply unmoved: the index knows this id (leaving it out would hold back a renamed page, MT-135).
        return owner.pageIdToName.get(stored);
    }

    /** What page a stored id means, as resolvePage answers (a renumber follows the name, a rename the id). */
    private String pageOf(String id)
    {
        String resolved = resolvePage(id);

        // The id itself when nothing resolves it; pageIsHere exists because an id is a legal page name.
        return resolved == null ? id : resolved;
    }

    /** Whether a stored page part names a page here; `pageOf`'s return cannot say (an id is a legal page name). */
    private boolean pageIsHere(String stored)
    {
        if (resolvePage(stored) != null) return true;

        // The file names this id and neither question found it: the page is genuinely not loaded.
        if (owner.pageNamesWhenWritten.get(stored) != null) return false;

        // Otherwise it is an unambiguous NAME: older files, or a page added since the index was read, have no id.
        return true;
    }

    /** Whether each square a stored entry names (`parts`) is on a page here: VALUES matter as much as the key. */
    private boolean allHere(String... parts)
    {
        for (String part : parts)
        {
            if (part == null) continue;

            int colon = part.lastIndexOf(':');

            if (!pageIsHere(colon < 0 ? part : part.substring(0, colon))) return false;
        }

        return true;
    }

    /** A collection's keys as they go on disk (page ID, not name); generic over {@link SquareKeyed} (FR-013). */
    <K extends SquareKeyed<K>> Map<String, String> translateKeys(Map<K, String> map)
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (Map.Entry<K, String> entry : map.entrySet())
        {
            out.put(toStored(entry.getKey().toString()), entry.getValue());
        }

        return out;
    }

    /** Reads the directions, the one collection keyed by a square AND a route; an unparsable key is dropped. */
    void readDirectionMap(JSONObject root, String field, Map<DirectionKey, String> into)
    {
        JSONObject object = root.optJSONObject(field);

        if (object == null) return;

        // Each key translated as read, in one pass: `Map.get` takes Object, so a stored key would silently miss.
        for (String key : object.keySet())
        {
            String memory = fromStored(key);

            int hash = memory.lastIndexOf('#');

            if (hash < 0) continue;

            TileKey tile = parseTileKey(memory.substring(0, hash));

            if (tile == null) continue;

            String[] route = memory.substring(hash + 1).split(",");

            if (route.length != 2) continue;

            try
            {
                into.put(new DirectionKey(tile,
                    new RouteId(Integer.parseInt(route[0]), Integer.parseInt(route[1]))),
                    object.getString(key));
            }
            catch (NumberFormatException notARoute)
            {
                // A key whose route part is not two numbers is not one this build wrote.
            }
        }
    }

    Map<String, Object> translateTileListMap(Map<TileKey, List<TileKey>> map)
    {
        Map<String, Object> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, List<TileKey>> entry : map.entrySet())
        {
            List<String> values = new ArrayList<>();

            for (TileKey value : entry.getValue()) values.add(toStored(value.toString()));

            // A bare string, as every earlier version wrote; an array only where a second signal is paired.
            out.put(toStored(entry.getKey().toString()), values.size() == 1 ? values.get(0) : new JSONArray(values));
        }

        return out;
    }

    Map<String, String> translateTileMap(Map<TileKey, TileKey> map)
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, TileKey> entry : map.entrySet())
        {
            out.put(toStored(entry.getKey().toString()), toStored(entry.getValue().toString()));
        }

        return out;
    }

    /** The same for a set of whole PAGES; a bare page name passes unchanged, as does a page the index does not know. */
    Set<String> translatePages(Set<String> pages)
    {
        Set<String> out = new LinkedHashSet<>();

        for (String page : pages)
        {
            String id = owner.pageNameToId.get(page);

            out.add(id == null ? page : id);
        }

        return out;
    }

    void untranslatePages(Set<String> pages)
    {
        Set<String> out = new LinkedHashSet<>();

        for (String stored : pages)
        {
            // As fromStored: excluded pages are named by id ONLY when the file recorded that id (OB-092), as
            // `translatePages` falls back to a bare NAME that may look like a number.
            out.add(owner.pageNamesWhenWritten.containsKey(stored) ? pageOf(stored) : stored);
        }

        pages.clear();
        pages.addAll(out);
    }

    Set<String> translateSet(Set<TileKey> set)
    {
        Set<String> out = new LinkedHashSet<>();

        for (TileKey key : set) out.add(toStored(key.toString()));

        return out;
    }

    /** Takes the map, not the field, so a second int-valued collection is not written under the first one's name. */
    Map<String, Integer> translateLengths(Map<TileKey, Integer> lengths)
    {
        Map<String, Integer> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, Integer> entry : lengths.entrySet())
        {
            out.put(toStored(entry.getKey().toString()), entry.getValue());
        }

        return out;
    }
}
