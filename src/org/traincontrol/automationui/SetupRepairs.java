package org.traincontrol.automationui;

import org.traincontrol.util.I18n;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Layout;
import static org.traincontrol.automationui.AutonomyCompanionStore.CONFIGURATION_PREFIX;
import static org.traincontrol.automationui.AutonomyCompanionStore.ENTRIES_SET_ASIDE;
import static org.traincontrol.automationui.AutonomyCompanionStore.ERROR_NOT_LOCAL;
import org.traincontrol.automationui.AutonomyCompanionStore.NotWritten;

/** The store's repairs: a rename or renumber carried into its configurations, on disk too, and what files still lack. */
public final class SetupRepairs
{
    private final AutonomyCompanionStore owner;

    SetupRepairs(AutonomyCompanionStore owner)
    {
        this.owner = owner;
    }

    /** Per configuration file, the locomotive repairs ({from, to}, to null: deleted) and route renumbers ({from, to,
     * ROUTE}) a failed save left it lacking, in order; one per window, shared by its stores, so a load applies them and
     * a write of the file clears them.  Also the configurations each setup folder held when last read or written, to
     * name when it cannot be reached. */
    public static final class Lacking
    {
        final Map<File, List<String[]>> files = Collections.synchronizedMap(new LinkedHashMap<>());
        final Map<File, List<String>> read = Collections.synchronizedMap(new LinkedHashMap<>());
        /** Per setup folder out of reach at a rename (D224's held folder), the repairs all its configurations lack. */
        final Map<File, List<String[]>> folders = Collections.synchronizedMap(new LinkedHashMap<>());
        /** Per setup file a save could not write, what it is to say, read in its place (OB-777). */
        final Map<File, JSONObject> unsaved = Collections.synchronizedMap(new LinkedHashMap<>());
        /** Per setup file, a hash of what was last read from it or written to it. */
        final Map<File, Integer> known = new java.util.concurrent.ConcurrentHashMap<>();
        /** The layout folders whose files were changed by others and taken instead of what was kept, until said. */
        final java.util.Queue<File> overtaken = new java.util.concurrent.ConcurrentLinkedQueue<>();
    }
    /** Uses a window's record of what its files lack (see `Lacking`); null keeps this store's own. */
    public void shareLacking(Lacking record)
    {
        if (record != null) owner.lacking = record;
    }

    /**
     * After a save that stopped partway: every read takes the setup as it is in memory, until written (OB-777).  False
     * when the last save wrote everything.
     */
    public boolean keepUnsaved()
    {
        if (!owner.stoppedPartway) return false;
        JSONObject now = owner.snapshotSetup(), configurations = now.getJSONObject("configurations");
        owner.lacksNothing(true);
        owner.lacking.unsaved.put(owner.setupFile(),
            now.getJSONObject("shared").put("activeConfiguration", owner.activeConfiguration));
        for (String name : configurations.keySet())
        {
            owner.lacking.unsaved.put(owner.configurationFile(name),
                configurations.getJSONObject(name).put("name", name));
        }
        return true;
    }
    /** What is kept for this setup goes when a file it is kept for holds what TrainControl neither read nor wrote. */
    void letTheirFilesWin() throws IOException
    {
        for (File file : unsavedFiles(owner.lacking))
        {
            if (!owner.folder().equals(file.getParentFile())) continue;
            int there;
            try { there = Arrays.hashCode(Files.readAllBytes(file.toPath())); }
            catch (IOException goneOrHeld) { continue; }
            if (!Integer.valueOf(there).equals(owner.lacking.known.get(file)))
            {
                owner.lacking.unsaved.keySet().removeIf(kept -> owner.folder().equals(kept.getParentFile()));
                owner.lacking.overtaken.add(owner.folder().getParentFile().getParentFile());
                return;
            }
        }
    }
    /** The next layout folder whose files won over what was kept, each named once; null when all were. */
    public static File nextOvertaken(Lacking record)
    {
        return record.overtaken.poll();
    }
    /** The files a save writes. */
    public List<File> files()
    {
        List<File> out = new ArrayList<>(Collections.singletonList(owner.setupFile()));
        for (String name : owner.configurations.keySet()) out.add(owner.configurationFile(name));
        return out;
    }
    /** Whether a file of this setup still lacks what `keepUnsaved` kept. */
    public boolean hasUnsaved()
    {
        return unsavedFiles(owner.lacking).stream().anyMatch(file -> owner.folder().equals(file.getParentFile()));
    }
    /** The files `record` keeps the text of (see `keepUnsaved`). */
    public static List<File> unsavedFiles(Lacking record)
    {
        synchronized (record.unsaved)
        {
            return new ArrayList<>(record.unsaved.keySet());
        }
    }
    /** Notes in `record` that these configurations' files lack a repair. */
    public void lacks(Lacking record, List<String> configurations, String from, String to)
    {
        for (String name : configurations)
        {
            record.files.computeIfAbsent(owner.configurationFile(name), k -> new ArrayList<>()).add(new String[] {from, to});
        }
    }
    /** Notes in `record` that these configurations' files lack a route's new id (OB-579); null: every configuration in
     * this setup, whose folder cannot be read now. */
    public void lacks(Lacking record, List<String> configurations, int from, int to)
    {
        String[] renumber = {String.valueOf(from), String.valueOf(to), ROUTE};
        if (configurations == null) record.folders.computeIfAbsent(owner.folder(), k -> new ArrayList<>()).add(renumber);
        for (String name : configurations == null ? Collections.<String>emptyList() : configurations)
        {
            record.files.computeIfAbsent(owner.configurationFile(name), k -> new ArrayList<>()).add(renumber);
        }
    }
    private static final String ROUTE = "route";
    /** The configuration files, and setup folders, `record` says lack a route's new id. */
    public static List<String> routesLacking(Lacking record)
    {
        List<String> out = new ArrayList<>();
        for (Map<File, List<String[]>> kind : Arrays.asList(record.files, record.folders))
        {
            synchronized (kind)
            {
                kind.forEach((file, owed) ->
                {
                    if (owed.stream().anyMatch(r -> r.length > 2)) out.add(file.getPath());
                });
            }
        }
        return out;
    }
    /** Notes in `record` that every configuration in this setup lacks a repair (its folder cannot be read now). */
    public void lacksAll(Lacking record, String from, String to)
    {
        record.folders.computeIfAbsent(owner.folder(), k -> new ArrayList<>()).add(new String[] {from, to});
    }
    /** The layout folders whose setups `record` says still lack a repair or a page edit. */
    public static Set<File> layoutsLacking(Lacking record)
    {
        Set<File> out = new LinkedHashSet<>();
        // FOLDER is two deep: a configuration file is three below its layout folder
        synchronized (record.files)
        {
            for (File file : record.files.keySet()) out.add(file.getParentFile().getParentFile().getParentFile());
        }
        for (File file : unsavedFiles(record)) out.add(file.getParentFile().getParentFile().getParentFile());
        synchronized (record.folders)
        {
            for (File folder : record.folders.keySet()) out.add(folder.getParentFile().getParentFile());
        }
        return out;
    }
    /** Per file (or folder) whose setup `record` says lacks a rename, the new names (FR-261), as `joined` lists them. */
    public static Map<File, String> renamesLacking(Lacking record, Function<List<String>, String> joined)
    {
        Map<File, List<String[]>> all = new LinkedHashMap<>();
        synchronized (record.files)
        {
            all.putAll(record.files);
        }
        synchronized (record.folders)
        {
            all.putAll(record.folders);
        }
        Map<File, String> out = new LinkedHashMap<>();
        for (Map.Entry<File, List<String[]>> e : all.entrySet())
        {
            String names = joined.apply(e.getValue().stream().filter(r -> r.length == 2).map(r -> r[1])
                .filter(java.util.Objects::nonNull)
                .distinct().collect(Collectors.toList()));
            if (!names.isEmpty()) out.put(e.getKey(), names);
        }
        return out;
    }
    /** Those of these configurations whose files `record` says lack a repair, or all of the setup as it is. */
    public List<String> lacking(Lacking record, List<String> configurations)
    {
        List<String> out = new ArrayList<>(configurations);
        out.removeIf(name -> !record.files.containsKey(owner.configurationFile(name))
            && !record.unsaved.containsKey(owner.configurationFile(name)));
        return out;
    }

    /**
     * Repairs a setup nothing has open, on disk, so a locomotive rename reaches the placement, home and exclusions
     * (OB-062).  A bare store, not a session, which would fabricate a setup.json.
     *
     * @param to the new name, or null when the locomotive is being deleted
     * @return true when a setup was found and rewritten, false when there was nothing to repair
     * @throws IOException if the setup exists but cannot be read or written
     */
    public static boolean repairLocomotiveOnDisk(File layoutFolder, String from, String to,
        Lacking lacking) throws IOException
    {
        if (from == null) return false;

        return repairOnDisk(layoutFolder, lacking, store ->
        {
            if (to == null) store.repairs().locomotiveDeleted(from);
            else store.repairs().locomotiveRenamed(from, to);
        });
    }

    /** Carries a page rename into a setup nothing has open, through a bare store (see repairLocomotiveOnDisk). */
    public static boolean renamePageOnDisk(File layoutFolder, String from, String to)
        throws IOException
    {
        if (from == null || to == null) return false;

        return repairOnDisk(layoutFolder, null, store -> store.renamePage(from, to));
    }

    /** A route's new id into a setup nothing has open, after what `lacking` says it lacks (see renamePageOnDisk). */
    public static boolean renumberRouteOnDisk(File layoutFolder, int from, int to, Lacking lacking) throws IOException
    {
        return repairOnDisk(layoutFolder, lacking, store ->
        {
            store.repairs().routeRenumbered(from, to);
            store.editNote().routeRenumberedInTheNote(from, to);
        });
    }

    /** Forgets a deleted page in a setup nothing has open (see renamePageOnDisk). */
    public static boolean deletePageOnDisk(File layoutFolder, String page) throws IOException
    {
        if (page == null) return false;

        return repairOnDisk(layoutFolder, null, store -> store.deletePage(page));
    }

    /** Writes a setup nothing has open again, with what its files lack (see `Lacking`). */
    public static boolean saveOnDisk(File layoutFolder, Lacking lacking) throws IOException
    {
        return repairOnDisk(layoutFolder, lacking, store -> { });
    }

    /** Something that can be done to a store. */
    private interface Repair
    {
        void apply(AutonomyCompanionStore store);
    }

    /** Opens a setup nothing has open, changes one thing about it, and puts it back; true when one was rewritten. */
    private static boolean repairOnDisk(File layoutFolder, Lacking lacking, Repair what)
        throws IOException
    {
        if (layoutFolder == null) return false;

        AutonomyCompanionStore store = new AutonomyCompanionStore(layoutFolder);
        store.repairs().shareLacking(lacking);

        // Nothing is created for a layout that never had a setup; one out of reach now is left, by its configurations
        // if read before, or by its folder if none was read this run (it may hold one)
        if (!store.exists())
        {
            List<String> held = store.lacking.read.get(store.folder());
            boolean noSetup = new File(layoutFolder, "config").isDirectory();
            if (noSetup) store.lacking.folders.remove(store.folder());
            if (noSetup || held != null && held.isEmpty()) return false;
            throw new NotWritten(held != null ? held : Collections.singletonList(layoutFolder.getPath()),
                new IOException(I18n.t(ERROR_NOT_LOCAL)));
        }

        try
        {
            store.load();
            // Restore the numbering the FILE was written under, or saving replaces its id-to-name record with {}.
            Map<String, String> nameToId = new LinkedHashMap<>();
            for (Map.Entry<String, String> page : store.pageNamesWhenWritten.entrySet())
            {
                nameToId.put(page.getValue(), page.getKey());
            }
            store.pages().setPageIds(nameToId);
            // Read AGAIN now that pages have names: the first read returned id-form keys that name-based edits ignore.
            store.load();
            what.apply(store);
            store.save();
        }
        catch (IOException e)
        {
            // A read that failed wrote nothing, so every configuration in the folder is left
            throw new NotWritten(store.unwritten.isEmpty() ? store.repairs().namesOnDisk() : store.getUnwritten(), e);
        }
        return true;
    }

    /** The configurations in the folder, by their file names. */
    private List<String> namesOnDisk()
    {
        List<String> out = new ArrayList<>();
        File[] files = owner.folder().listFiles();
        for (File file : files == null ? new File[0] : files)
        {
            String name = file.getName();
            if (name.startsWith(CONFIGURATION_PREFIX) && name.endsWith(".json"))
                out.add(name.substring(CONFIGURATION_PREFIX.length(), name.length() - 5));
        }
        return out;
    }

    /** Carries a locomotive rename into every configuration, inactive too: a stale name voids parseAuto's layout. */
    public void locomotiveRenamed(String from, String to)
    {
        if (from == null || to == null || from.equals(to)) return;

        repairLocomotive(from, to);
    }

    /** Takes a deleted locomotive out of every configuration (placement, home, exclusion): each would name nothing. */
    public void locomotiveDeleted(String name)
    {
        if (name == null) return;

        repairLocomotive(name, null);
    }

    /** Renames the locomotive in every configuration; a null `to` removes it. */
    private void repairLocomotive(String from, String to)
    {
        for (JSONObject configuration : owner.configurations.values()) repairLocomotiveIn(configuration, from, to);

        owner.editNote().repairTheUnfinishedEditNote(from, to);
    }

    /**
     * Follows a route's new id into each configuration's activation list (OB-577); for the note:
     * `routeRenumberedInTheNote`.
     *
     * @return whether a configuration here named the route
     */
    public boolean routeRenumbered(int from, int to)
    {
        boolean named = false;
        for (JSONObject configuration : owner.configurations.values()) named |= renumberRouteIn(configuration, from, to);
        return named;
    }

    /** The same over a setup in snapshotSetup's shape: an editor's Cancel snapshot, the pre-edit note. */
    public static boolean renumberRouteInSetup(JSONObject setup, int from, int to)
    {
        JSONObject copies = setup == null ? null : setup.optJSONObject("configurations");
        boolean named = false;
        for (String name : copies == null ? Collections.<String>emptySet() : copies.keySet())
        {
            named |= renumberRouteIn(copies.optJSONObject(name), from, to);
        }
        return named;
    }

    /** One list; an entry already naming `to` names a deleted route (the database refused a taken id) and goes. */
    static boolean renumberRouteIn(JSONObject configuration, int from, int to)
    {
        JSONObject globals = configuration == null ? null : configuration.optJSONObject("globals");
        JSONArray ids = globals == null ? null : globals.optJSONArray("activateRouteIDs");
        boolean changed = false;
        for (int i = ids == null ? -1 : ids.length() - 1; i >= 0; i--)
        {
            if (ids.optInt(i, -1) == to) ids.remove(i);
            else if (ids.optInt(i, -1) == from) ids.put(i, to);
            else continue;
            changed = true;
        }
        return changed;
    }

    /**
     * The same repair on the Cancel snapshot (snapshotSetup's shape); public static for a holder in another package.
     *
     * @param setup changed in place
     */
    public static void repairLocomotiveInSetup(JSONObject setup, String from, String to)
    {
        if (setup == null || from == null || from.equals(to)) return;

        JSONObject copies = setup.optJSONObject("configurations");

        if (copies == null) return;

        for (String name : copies.keySet())
        {
            JSONObject configuration = copies.optJSONObject(name);

            if (configuration != null) repairLocomotiveIn(configuration, from, to);
        }
    }

    /** `SetupStations.updateStoredRecord`'s write on a snapshotSetup-shaped snapshot, in place; true if changed. */
    public static boolean updateRecordInSetup(JSONObject setup, String locomotive, String key, Object value)
    {
        JSONObject copies = setup == null ? null : setup.optJSONObject("configurations");

        if (copies == null) return false;

        boolean changed = false;

        for (String name : copies.keySet())
        {
            JSONObject configuration = copies.optJSONObject(name);

            if (configuration == null) continue;

            changed |= updateRecordInPoints(configuration.optJSONObject("points"), locomotive, key, value);
        }

        return changed;
    }

    /** The same over a page snapshot (what snapshotPage returns and the editor's undo holds), changed in place. */
    @SuppressWarnings("unchecked")
    public static void updateRecordInPageSnapshot(Map<String, Object> snapshot, String locomotive, String key,
        Object value)
    {
        Object configurations = snapshot == null ? null : snapshot.get("configurations");

        if (!(configurations instanceof Map)) return;

        for (Object points : ((Map<String, JSONObject>) configurations).values())
        {
            if (points instanceof JSONObject) updateRecordInPoints((JSONObject) points, locomotive, key, value);
        }
    }

    /**
     * Sets `key` to `value` in each `points` standing-train record naming `locomotive` and holding `key`; null removes.
     */
    public static boolean updateRecordInPoints(JSONObject points, String locomotive, String key, Object value)
    {
        if (points == null) return false;

        boolean changed = false;

        for (String id : new ArrayList<>(points.keySet()))
        {
            JSONObject point = points.optJSONObject(id);
            JSONObject stored = point == null ? null : point.optJSONObject("loc");

            if (stored == null || !locomotive.equals(stored.optString("name", null)) || !stored.has(key)) continue;

            if (value != null)
            {
                if (String.valueOf(stored.opt(key)).equals(String.valueOf(value))) continue;

                stored.put(key, value);
            }
            else
            {
                stored.remove(key);
            }

            changed = true;
        }

        return changed;
    }

    /** One configuration's placements, homes and exclusion lists. */
    static void repairLocomotiveIn(JSONObject configuration, String from, String to)
    {
        if (configuration == null) return;

        if (configuration.has("points")) repairLocomotiveInPoints(configuration.getJSONObject("points"), from, to);

        repairLocomotiveInTimetable(configuration, from, to);

        repairLocomotiveInPausedTrains(configuration, from, to);
    }

    /**
     * Fifth holder of a locomotive's name: paused trains in "globals" (FR-117); rename carries over, delete removes.
     */
    private static void repairLocomotiveInPausedTrains(JSONObject configuration, String from, String to)
    {
        repairLocomotiveInPausedList(configuration.optJSONObject("globals"), from, to);
    }

    /** The same for any settings with the list: a configuration's "globals" or the window's record of them (OB-343). */
    public static void repairLocomotiveInPausedList(JSONObject globals, String from, String to)
    {
        JSONArray list = globals == null ? null : globals.optJSONArray(Layout.PAUSED_LOCOMOTIVES);

        if (list == null) return;

        Set<String> names = new java.util.TreeSet<>();

        boolean named = false;

        for (Object name : list)
        {
            if (from.equals(name))
            {
                named = true;

                if (to != null) names.add(to);
            }
            else if (name instanceof String)
            {
                names.add((String) name);
            }
        }

        if (!named) return;

        if (names.isEmpty()) globals.remove(Layout.PAUSED_LOCOMOTIVES);
        else globals.put(Layout.PAUSED_LOCOMOTIVES, new JSONArray(names));
    }

    /** The fourth holder, the timetable in "globals": a rename reaches every entry (OB-069); POINT names are not. */
    private static void repairLocomotiveInTimetable(JSONObject configuration, String from, String to)
    {
        if (!configuration.has("globals")) return;

        JSONObject globals = configuration.optJSONObject("globals");

        if (globals == null || !globals.has("timetable")) return;

        JSONArray timetable = globals.optJSONArray("timetable");

        if (timetable == null) return;

        JSONArray kept = new JSONArray();

        for (int at = 0; at < timetable.length(); at++)
        {
            JSONObject entry = timetable.optJSONObject(at);

            if (entry == null) continue;

            if (from.equals(entry.optString(AutonomyBuilder.LOCOMOTIVE, null)))
            {
                // A delete takes the entry out
                if (to == null) continue;

                entry.put(AutonomyBuilder.LOCOMOTIVE, to);
            }

            kept.put(entry);
        }

        globals.put("timetable", kept);
    }

    /** Follows a rename into a page snapshot (the editor's undo): the holder that reaches DISK, as Ctrl+Z saves. */
    @SuppressWarnings("unchecked")
    public static void repairLocomotiveInPageSnapshot(Map<String, Object> snapshot, String from,
        String to)
    {
        if (snapshot == null || from == null || from.equals(to)) return;

        Object configurations = snapshot.get("configurations");

        if (!(configurations instanceof Map)) return;

        for (Object points : ((Map<String, JSONObject>) configurations).values())
        {
            if (points instanceof JSONObject) repairLocomotiveInPoints((JSONObject) points, from, to);
        }
    }

    /** One square-keyed set of point properties: the placements, homes and exclusion lists in it. */
    private static void repairLocomotiveInPoints(JSONObject points, String from, String to)
    {
        if (points == null) return;

        for (String key : points.keySet())
        {
            JSONObject point = points.optJSONObject(key);

            if (point == null) continue;

            JSONObject placed = point.optJSONObject(AutonomyBuilder.LOCOMOTIVE);

            if (placed != null && from.equals(placed.optString("name", null)))
            {
                // With where it faced and came from, which the next train there would take (OB-682)
                if (to == null) point.keySet().removeAll(TRAIN_KEYS);
                else placed.put("name", to);
            }

            if (from.equals(point.optString(HOME_KEY, null)))
            {
                if (to == null) point.keySet().removeAll(Arrays.asList(HOME_KEY, AutonomyBuilder.HOME_FACING));
                else point.put(HOME_KEY, to);
            }

            // The square's lists and its cells per side, with any remembered while one says All (FR-111)
            for (JSONObject list : org.traincontrol.automation.Point.listsIn(point))
            {
                renameInList(list, EXCLUDED_LOCS_KEY, from, to);
                renameInList(list, AutonomyBuilder.REMEMBERED_LOCS, from, to);
            }
        }
    }

    /** One square's list of locomotives under a key, with `from` renamed to `to`, or dropped for a null `to`. */
    private static void renameInList(JSONObject point, String key, String from, String to)
    {
        JSONArray listed = point.optJSONArray(key);

        if (listed == null) return;

        JSONArray kept = new JSONArray();

        for (int at = 0; at < listed.length(); at++)
        {
            String was = listed.optString(at, null);

            if (was == null) continue;

            if (!from.equals(was)) kept.put(was);
            else if (to != null) kept.put(to);
        }

        point.put(key, kept);
    }

    /** What a square holds of the train standing there. */
    private static final List<String> TRAIN_KEYS = Arrays.asList(AutonomyBuilder.LOCOMOTIVE, AutonomyBuilder.FACING,
        "arrivedFrom", "arrivedAlong");

    /** Named here rather than borrowed: AutonomyBuilder keeps its copy private. */
    private static final String HOME_KEY = "home";

    private static final String EXCLUDED_LOCS_KEY = "excludedLocs";

    /** Folds the timetable entries an earlier build set aside back in, each after the one it followed. */
    static void bringBackTheEntriesSetAside(JSONObject configuration)
    {
        JSONArray aside = configuration.optJSONArray(ENTRIES_SET_ASIDE);

        configuration.remove(ENTRIES_SET_ASIDE);

        if (aside == null || aside.length() == 0) return;

        JSONObject globals = AutonomySession.storedGlobals(configuration);

        JSONArray table = globals.optJSONArray("timetable");

        List<Object> kept = new ArrayList<>();

        for (int i = 0; table != null && i < table.length(); i++) kept.add(table.get(i));

        Set<Object> broughtBack = Collections.newSetFromMap(new java.util.IdentityHashMap<>());

        for (int i = 0; i < aside.length(); i++)
        {
            JSONObject item = aside.optJSONObject(i);

            JSONObject entry = item == null ? null : item.optJSONObject("entry");

            if (entry == null) continue;

            JSONObject after = item.optJSONObject("after");

            // First when it followed none, last when the one it followed is gone
            int at = after == null ? 0 : kept.size();

            for (int j = 0; after != null && j < kept.size(); j++)
            {
                Object candidate = kept.get(j);

                if (candidate instanceof JSONObject && !broughtBack.contains(candidate)
                    && sameRun(after, (JSONObject) candidate))
                {
                    at = j + 1;

                    break;
                }
            }

            while (at < kept.size() && broughtBack.contains(kept.get(at))) at++;

            kept.add(at, entry);

            broughtBack.add(entry);
        }

        globals.put("timetable", new JSONArray(kept));
    }

    /** Whether two timetable entries send the same train the same way. */
    private static boolean sameRun(JSONObject a, JSONObject b)
    {
        if (a == null || b == null || !a.optString("loc").equals(b.optString("loc"))) return false;

        JSONArray p = a.optJSONArray("path");
        JSONArray q = b.optJSONArray("path");

        if (p == null || q == null || p.length() != q.length()) return false;

        for (int i = 0; i < p.length(); i++)
        {
            JSONObject x = p.optJSONObject(i);
            JSONObject y = q.optJSONObject(i);

            if (x == null || y == null || !x.optString("start").equals(y.optString("start"))
                || !x.optString("end").equals(y.optString("end")))
            {
                return false;
            }
        }

        return true;
    }
}
