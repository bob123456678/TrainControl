package org.traincontrol.automationui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automationui.AutonomyCompanionStore.Held;
import org.traincontrol.automationui.TileGraph.TileKey;
import static org.traincontrol.automationui.AutonomyCompanionStore.EXPORT_CONFIGURATION;
import static org.traincontrol.automationui.AutonomyCompanionStore.EXPORT_SHARED;
import static org.traincontrol.automationui.AutonomyCompanionStore.HELD_FIELDS;
import static org.traincontrol.automationui.AutonomyCompanionStore.memberSquare;
import static org.traincontrol.automationui.AutonomyCompanionStore.parseTileKey;

/** The store's export bundles: a configuration with the track decisions it refers to, and importing one (MT-380). */
public final class SetupBundles
{
    private final AutonomyCompanionStore owner;

    SetupBundles(AutonomyCompanionStore owner)
    {
        this.owner = owner;
    }

    /** The pages the last `importBundle` left out because this layout does not have them (MT-380). */
    private final List<String> pagesLeftOutOfLastImport = new ArrayList<>();

    /** The pages the last import left out because this layout does not have them; empty before any import. */
    public List<String> getPagesLeftOutOfLastImport()
    {
        return Collections.unmodifiableList(new ArrayList<>(pagesLeftOutOfLastImport));
    }

    /** A configuration with the track decisions it refers to, ready to write to a file; null when there is none. */
    public JSONObject exportBundle(String name)
    {
        JSONObject configuration = owner.configurations.get(name);

        if (configuration == null) return null;

        JSONObject bundle = new JSONObject();

        bundle.put("version", owner.versionWritten());
        bundle.put(EXPORT_CONFIGURATION, new JSONObject(configuration.toString()));
        bundle.put(EXPORT_SHARED, owner.sharedFields());

        return bundle;
    }

    /**
     * Brings in an exported file, bundled or the bare older configuration.  The shared half is merged, filling only
     * gaps, so a working setup's stations are not renamed.  Left out: pages this layout lacks
     * (`getPagesLeftOutOfLastImport`) and fields a NEWER build wrote.  Returns the shared entries filled in.  An import
     * that fails anywhere leaves the setup, its configurations included, as it was.
     */
    public int importBundle(String name, JSONObject file) throws IOException
    {
        JSONObject was = owner.snapshotSetup();
        Map<String, String> conflicts = new LinkedHashMap<>(owner.pageIdConflicts);
        try
        {
            return mergeBundle(name, file);
        }
        catch (IOException | RuntimeException e)
        {
            owner.readSnapshot(was);
            // The renumber warning is not in the snapshot: put back as it was, so a save still declines to tidy
            owner.pageIdConflicts.clear();
            owner.pageIdConflicts.putAll(conflicts);
            throw e;
        }
    }

    private int mergeBundle(String name, JSONObject file) throws IOException
    {
        pagesLeftOutOfLastImport.clear();

        JSONObject configuration = file.optJSONObject(EXPORT_CONFIGURATION);

        // The bare form, written before exporting carried the shared half
        if (configuration == null)
        {
            owner.configurationFiles().importConfiguration(name, file);
            return 0;
        }

        owner.configurationFiles().importConfiguration(name, configuration);

        JSONObject incoming = file.optJSONObject(EXPORT_SHARED);

        if (incoming == null) return 0;

        // THEIR PAGE IDS, mapped to mine BY NAME before merging (an export keys squares by the EXPORTER's ids, so their
        // "Yard" (1) would land on my "Main" (1)); a name not here maps to nothing.  Only when both sides have ids (a
        // OneDrive start has none).
        JSONObject theirPages = incoming.optJSONObject("pages");

        boolean iKnowMyPages = !owner.pageIdToName.isEmpty() || !owner.pageNamesWhenWritten.isEmpty();

        Map<String, String> theirIdToMine = theirPages == null || !iKnowMyPages
            ? null : new java.util.HashMap<String, String>();

        if (theirIdToMine != null)
        {
            for (String id : theirPages.keySet())
            {
                Object called = theirPages.get(id);

                if (!(called instanceof String)) continue;

                String mine = owner.pageNameToId.get(called);

                if (mine == null)
                {
                    for (Map.Entry<String, String> known : owner.pageNamesWhenWritten.entrySet())
                    {
                        if (called.equals(known.getValue())) mine = known.getKey();
                    }
                }

                // A null value is a page this layout does not have: `containsKey` still answers true.
                theirIdToMine.put(id, mine);

                if (mine == null && !pagesLeftOutOfLastImport.contains(called))
                {
                    pagesLeftOutOfLastImport.add((String) called);
                }
            }
        }

        JSONObject merged = owner.sharedFields();
        // A station guarded here keeps its guards each way, those typed by address too, as 3.1.5 kept its square guards
        Map<String, Set<String>> guardedHere = new java.util.HashMap<>();
        Set<String> exitFilled = new LinkedHashSet<>();
        Set<String> entryFilled = new LinkedHashSet<>();
        for (String field : new String[] {"stationSignal", "entrySignal"})
        {
            JSONObject mine = merged.optJSONObject(field + "Addresses");
            Set<String> stations = mine == null ? Collections.<String>emptySet() : new LinkedHashSet<>(mine.keySet());
            guardedHere.put(field + "s", stations);
            guardedHere.put(field + "Addresses", stations);
        }
        int filled = 0;

        for (String key : incoming.keySet())
        {
            if ("version".equals(key)) continue;

            // Their page record is how their ids were translated, not a setting to adopt.
            if (theirIdToMine != null && "pages".equals(key)) continue;

            // A field this version does not model is left out when translating: its shape is unknown.
            if (theirIdToMine != null && !owner.knownShared().contains(key)) continue;

            Object value = intoThisLayoutsPages(key, incoming.get(key), theirIdToMine);

            // THEIR PAGE RECORD, ADOPTED: only for a store that knows no page by number, so theirs wins per id.
            if ("pages".equals(key) && value instanceof JSONObject)
            {
                JSONObject mine = merged.optJSONObject(key);

                if (mine == null)
                {
                    merged.put(key, value);
                }
                else
                {
                    for (String id : ((JSONObject) value).keySet()) mine.put(id, ((JSONObject) value).get(id));
                }

                continue;
            }

            if (value instanceof JSONObject)
            {
                JSONObject mine = merged.optJSONObject(key);

                if (mine == null)
                {
                    merged.put(key, value);
                    filled += ((JSONObject) value).length();
                    continue;
                }

                // ONE CAPTION PER STATION PER PAGE (OB-341): take only stations not yet captioned ON THEIR PAGE.
                Set<String> captioned = null;

                List<String> inners = new ArrayList<>(((JSONObject) value).keySet());

                if ("captions".equals(key))
                {
                    captioned = new LinkedHashSet<>();

                    for (String held : mine.keySet()) captioned.add(SquareMaps.captionedOnItsPage(held,
                        mine.get(held)));

                    inners.sort(SquareMaps::bySquare);
                }

                for (String inner : inners)
                {
                    // Kept, not replaced: this is a merge.
                    if (mine.has(inner) || guardedHere.getOrDefault(key, Collections.<String>emptySet()).contains(inner))
                    {
                        continue;
                    }

                    if (captioned != null
                        && !captioned.add(SquareMaps.captionedOnItsPage(inner, ((JSONObject) value).get(inner))))
                    {
                        continue;
                    }

                    mine.put(inner, ((JSONObject) value).get(inner));
                    filled++;
                    if (guardedHere.containsKey(key)) (key.startsWith("entry") ? entryFilled : exitFilled).add(inner);
                }
            }
            else if (value instanceof JSONArray)
            {
                JSONArray mine = merged.optJSONArray(key);

                if (mine == null)
                {
                    merged.put(key, value);
                    filled += ((JSONArray) value).length();
                    continue;
                }

                Set<Object> already = new LinkedHashSet<>();

                for (int i = 0; i < mine.length(); i++) already.add(mine.get(i));

                for (int i = 0; i < ((JSONArray) value).length(); i++)
                {
                    Object entry = ((JSONArray) value).get(i);

                    if (already.contains(entry)) continue;

                    mine.put(entry);
                    filled++;
                }
            }
            else if (!merged.has(key))
            {
                merged.put(key, value);
                filled++;
            }
        }

        if (filled > 0)
        {
            // Through the same door load() uses, so the page-id translation happens once and here.
            owner.clearShared();
            owner.readShared(merged);
            // One decoder never guards a station both ways: a list filled from the file gives way to the other list
            for (boolean entry : new boolean[] {false, true})
            {
                for (String stored : entry ? entryFilled : exitFilled)
                {
                    TileKey station = parseTileKey(owner.pages().fromStored(stored));
                    owner.setGuards(station, entry, owner.getGuards(station, entry));
                }
            }
        }

        return filled;
    }

    /** One incoming shared field in this layout's page ids, only the pieces naming a page not here taken out. */
    private static Object intoThisLayoutsPages(String field, Object value, Map<String, String> theirIdToMine)
    {
        // Read by its shape in `HELD_FIELDS` (a station named "2" is not a page id); a null map translates nothing
        Held shape = theirIdToMine == null ? null : HELD_FIELDS.get(field);

        if (shape == null) return value;

        // Lists translate each member, dropping a foreign one; keyed fields drop an entry with a foreign KEY
        if (shape == Held.SQUARE_LIST || shape == Held.PAGE_LIST)
        {
            if (!(value instanceof JSONArray)) return value;

            JSONArray src = (JSONArray) value;
            JSONArray keep = new JSONArray();

            for (int at = 0; at < src.length(); at++)
            {
                String each = String.valueOf(src.get(at));

                String mine = shape == Held.PAGE_LIST
                    ? pageIntoMine(each, theirIdToMine) : squareIntoMine(each, theirIdToMine);

                if (mine != null) keep.put(mine);
            }

            return keep;
        }

        if (!(value instanceof JSONObject)) return value;

        JSONObject src = (JSONObject) value;
        JSONObject keep = new JSONObject();

        for (String key : src.keySet())
        {
            String mineKey = squareIntoMine(key, theirIdToMine);

            if (mineKey == null) continue;

            Object entry = src.get(key);

            if (shape == Held.SQUARE_VALUE && entry instanceof String)
            {
                entry = squareIntoMine((String) entry, theirIdToMine);

                if (entry == null) continue;
            }
            else if (shape == Held.SQUARE_LIST_VALUE)
            {
                if (entry instanceof String)
                {
                    entry = squareIntoMine((String) entry, theirIdToMine);

                    if (entry == null) continue;
                }
                else if (entry instanceof JSONArray)
                {
                    JSONArray members = new JSONArray();

                    for (int at = 0; at < ((JSONArray) entry).length(); at++)
                    {
                        Object raw = ((JSONArray) entry).get(at);
                        String member = squareIntoMine(memberSquare(raw), theirIdToMine);

                        // A guard by address (FR-326) keeps its address where its square is not here
                        if (raw instanceof JSONObject) members.put(new JSONObject(raw.toString()).put("square", member));
                        else if (member != null) members.put(member);
                    }

                    if (members.length() == 0) continue;

                    entry = members;
                }
            }

            keep.put(mineKey, entry);
        }

        return keep;
    }

    /** A stored square in their numbering, in mine; null for none or when its page is not here; as it was when unknown. */
    private static String squareIntoMine(String stored, Map<String, String> theirIdToMine)
    {
        if (stored == null) return null;

        int colon = stored.lastIndexOf(':');

        if (colon < 0) return stored;

        String page = pageIntoMine(stored.substring(0, colon), theirIdToMine);

        return page == null ? null : page + stored.substring(colon);
    }

    /** A page id in their numbering, in mine; null when the page is not here; as it was when the file's record does not name it. */
    private static String pageIntoMine(String theirs, Map<String, String> theirIdToMine)
    {
        return theirIdToMine.containsKey(theirs) ? theirIdToMine.get(theirs) : theirs;
    }
}
