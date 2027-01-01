package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Layout;

/** Folds the running railway into the setup, and stores the run-wide settings. */
public final class RailwayFold
{
    private final AutonomySession owner;

    RailwayFold(AutonomySession owner)
    {
        this.owner = owner;
    }

    /**
     * The per-point keys a configuration owns.  Terminus and reversing are absent: both are derived at build, and
     * capturing one would make a may-turn square reverse every train.
     */
    private static final List<String> POINT_OPERATIONAL_KEYS = Arrays.asList(
        "loc", "active", "maxTrainLength", "speedMultiplier",
        "priority", "home", "excludedLocs",
        // with its mode (FR-121), or a capture writes the list back read the other way
        "excludedLocsMode",
        // Where a standing train's tail lies, which a run writes only on the running layout
        "arrivedFrom", "arrivedAlong");

    /** The keys that say where a train stands: the train and its tail's side and road. */
    private static final List<String> PLACEMENT_KEYS = Arrays.asList("loc", "arrivedFrom", "arrivedAlong");

    /**
     * Lifts what the running layout knows into the active configuration (placements, homes, termini, pace), so what was
     * set while running loads next time.  Takes `toJSON`'s output, the trusted serialization.  Keyed by square, so a
     * renamed Point keeps its placements; names matching no square are dropped.
     */
    public void captureFromLayout(String layoutJson)
    {
        captureFromLayout(layoutJson, owner.store.getActiveConfiguration());
    }

    /** The same, into a named configuration: after a refused load the store's active one never ran. */
    public void captureFromLayout(String layoutJson, String configurationName)
    {
        capture(layoutJson, configurationName, false, null);
    }

    /** The same, bringing `asBuilt` (the railway's settings as built, or null) up to what the fold wrote (OB-343). */
    public void captureFromLayout(String layoutJson, String configurationName, JSONObject asBuilt)
    {
        capture(layoutJson, configurationName, false, asBuilt);
    }

    /** `captureFromLayout`; with `placementsOnly`, just each square's train, tail and facing. */
    private void capture(String layoutJson, String configurationName, boolean placementsOnly, JSONObject asBuilt)
    {
        if (layoutJson == null || owner.reducer == null || configurationName == null) return;

        // Not after a rename or move (MT-135): this session's naming is stale and would place every train twice.
        // The settings name no square, so they are folded still (OB-657).
        if (owner.railwayHasOtherSquares())
        {
            if (!placementsOnly) captureTheRailwaysSettings(layoutJson, configurationName, asBuilt);
            return;
        }

        JSONObject configuration = owner.store.getConfiguration(configurationName);

        if (configuration == null) return;

        JSONObject root = new JSONObject(layoutJson);

        Map<String, TileKey> tilesByName = new LinkedHashMap<>();

        AutonomyBuilder naming = owner.builder(null);

        tilesByName.putAll(naming.tilesByName());

        Map<String, TilePorts.Side> facings = naming.facingByName();

        Set<TileKey> diagram = squaresOfTheDiagram();
        Set<String> lifted = placementsOnly ? owner.trains().placementsStillLifted() : Collections.<String>emptySet();

        JSONObject points = new JSONObject();

        if (root.has("points"))
        {
            for (Object o : root.getJSONArray("points"))
            {
                JSONObject point = (JSONObject) o;

                // By the square the running Point copies, not today's naming of its name, which may have moved.
                TileKey tile = squareOf(point, diagram);

                if (tile == null) tile = tilesByName.get(point.optString("name"));

                if (tile == null) continue;

                JSONObject extras = new JSONObject();

                for (String key : placementsOnly ? PLACEMENT_KEYS : POINT_OPERATIONAL_KEYS)
                {
                    if (!point.has(key) || point.isNull(key)) continue;

                    // Only WHICH locomotive: `Point.toJSON`'s length, speed and functions would revert LocDB edits.
                    if ("loc".equals(key) && point.get(key) instanceof JSONObject)
                    {
                        JSONObject loc = point.getJSONObject(key);

                        if (!loc.has("name")) continue;

                        extras.put(key, new JSONObject().put("name", loc.getString("name")));

                        continue;
                    }

                    // A tail belongs to the copy the train stands on; the other copies keep a departed train's.
                    if (("arrivedFrom".equals(key) || "arrivedAlong".equals(key)) && !point.has("loc")) continue;

                    extras.put(key, point.get(key));
                }

                // A train a program took off and has not saved yet stays off
                if (lifted.contains(AutonomySession.nameOfPlacedLocomotive(extras.opt("loc"))))
                    for (String key : PLACEMENT_KEYS) extras.remove(key);
                // The facing: the copy's own where the railway says, else the naming's.
                TilePorts.Side facing = AutonomySession.sideNamed(point.optString(AutonomyBuilder.COPY_FACING, null));

                if (facing == null && tile.equals(tilesByName.get(point.optString("name"))))
                {
                    facing = facings.get(point.optString("name"));
                }

                if (facing != null && extras.has("loc")) extras.put(AutonomyBuilder.FACING, facing.name());

                // And a home's facing where the railway holds the home to a copy (OB-282)
                if (facing != null && extras.has("home") && point.optBoolean(AutonomyBuilder.HOME_FACING_FIXED, false))
                {
                    extras.put(AutonomyBuilder.HOME_FACING, facing.name());
                }

                // Recorded even empty, so the merge removes a train that drove away.  Merged, not replaced: a split
                // square is visited once per copy and only one carries the locomotive.
                String id = tile.toString();

                JSONObject into = points.has(id) ? points.getJSONObject(id) : new JSONObject();

                for (String key : extras.keySet()) into.put(key, extras.get(key));

                points.put(id, into);
            }
        }

        // Merged per point: the running layout predates the editor's edits, which must survive.
        JSONObject existing = configuration.has("points") ? configuration.getJSONObject("points") : new JSONObject();

        // A train the railway cannot stand (its facing has no copy) stays where the setup has it, unless the railway
        // has it elsewhere.
        Set<TileKey> unheld = configurationName.equals(owner.store.getActiveConfiguration())
            ? owner.guards().facingsThatCannotBeHeld().keySet() : Collections.<TileKey>emptySet();

        Set<String> capturedTrains = new HashSet<>();

        for (String id : points.keySet())
        {
            String there = AutonomySession.nameOfPlacedLocomotive(points.getJSONObject(id).opt("loc"));

            if (there != null) capturedTrains.add(there);
        }

        for (String id : points.keySet())
        {
            JSONObject captured = points.getJSONObject(id);
            JSONObject before = existing.has(id) ? existing.getJSONObject(id) : new JSONObject();

            String recorded = AutonomySession.nameOfPlacedLocomotive(before.opt("loc"));

            if (!captured.has("loc") && recorded != null && !capturedTrains.contains(recorded)
                && unheld.contains(AutonomyCompanionStore.parseTileKey(id)))
            {
                continue;
            }

            // And an old occupant's tail leaves with it: read before `loc` is replaced.
            String occupantWas = AutonomySession.nameOfPlacedLocomotive(before.opt("loc"));
            String occupantNow = AutonomySession.nameOfPlacedLocomotive(captured.opt("loc"));

            if (occupantWas != null && !occupantWas.equals(occupantNow))
            {
                before.remove("arrivedFrom");
                before.remove("arrivedAlong");
            }

            // Replaced, or removed where the layout no longer carries them (back to default).
            for (String key : placementsOnly ? PLACEMENT_KEYS : POINT_OPERATIONAL_KEYS)
            {
                if (captured.has(key)) before.put(key, captured.get(key));
                else before.remove(key);
            }

            // Facing, from which copy the train was found on; never cleared, as the best guess for the next train.
            if (captured.has(AutonomyBuilder.FACING))
            {
                before.put(AutonomyBuilder.FACING, captured.get(AutonomyBuilder.FACING));
            }

            // And a home's facing (OB-282): kept where the layout's home has none, gone with the home.
            if (captured.has(AutonomyBuilder.HOME_FACING))
            {
                before.put(AutonomyBuilder.HOME_FACING, captured.get(AutonomyBuilder.HOME_FACING));
            }
            else if (!before.has("home") && !placementsOnly)
            {
                before.remove(AutonomyBuilder.HOME_FACING);
            }

            existing.put(id, before);
        }

        // Only a square whose TILE is gone loses its entry; a disconnected station keeps its placement for when the
        // track is joined again, and the check reports it.
        Set<TileKey> stillThere = owner.squaresThere();

        // Squares on pages out of autonomy are not judged: excluding a page must be reversible.
        Set<String> pagesInPlay = new LinkedHashSet<>();

        for (LayoutDiagram page : owner.pages)
        {
            // Nor a stand-in for an unreadable page, whose squares would all look gone (MT-135).
            if (page.isUnreadable()) continue;

            if (!owner.store.getExcludedPages().contains(page.getName())) pagesInPlay.add(page.getName());
        }

        List<String> gone = new ArrayList<>();

        for (String id : existing.keySet())
        {
            TileKey tile = AutonomyCompanionStore.parseTileKey(id);

            if (tile == null || stillThere.contains(tile) || !pagesInPlay.contains(tile.getPage())) continue;

            gone.add(id);
        }

        if (!placementsOnly) for (String id : gone) existing.remove(id);

        configuration.put("points", existing);

        if (placementsOnly)
        {
            owner.noteEdited();

            return;
        }

        JSONObject globals = globalsOf(root);

        configuration.put("globals", globals);

        // And the record of how the railway was built is the railway's settings now (OB-343)
        if (asBuilt != null)
        {
            for (String key : new ArrayList<>(asBuilt.keySet())) asBuilt.remove(key);

            for (String key : globals.keySet()) asBuilt.put(key, SessionEdits.copyOfSetting(globals.get(key)));
        }

        owner.noteEdited();
    }

    /** The top of a running layout's file: pace, speeds, the rest of the settings panel, and the timetable. */
    public static JSONObject globalsOf(JSONObject root)
    {
        JSONObject globals = new JSONObject();

        for (String key : root.keySet())
        {
            if (!"points".equals(key) && !"edges".equals(key)) globals.put(key, root.get(key));
        }

        return globals;
    }

    /**
     * Folds what the railway owns and nothing the setup gained since it was built: train placements and the settings
     * and timetable a run writes.  For a setup newer than the railway.  A null `asBuilt` takes every setting.
     */
    public void captureWhatTheRailwayOwns(String layoutJson, String configurationName, JSONObject asBuilt)
    {
        capture(layoutJson, configurationName, true, null);

        captureTheRailwaysSettings(layoutJson, configurationName, asBuilt);
    }

    /**
     * Folds the railway's settings and timetable alone, before a rebuild throws them away.  With a record of how the
     * railway was built, only those it changed since (OB-343); a null `asBuilt` takes every setting.
     */
    public void captureTheRailwaysSettings(String layoutJson, String configurationName, JSONObject asBuilt)
    {
        if (layoutJson == null || configurationName == null) return;

        JSONObject configuration = owner.store.getConfiguration(configurationName);

        if (configuration == null) return;

        JSONObject root = new JSONObject(layoutJson);

        JSONObject now = globalsOf(root);

        JSONObject globals = AutonomySession.storedGlobals(configuration);
        boolean changed = false;

        for (String key : now.keySet())
        {
            if (asBuilt != null && asBuilt.has(key) && sameSetting(asBuilt.get(key), now.get(key))) continue;

            // While pages are stale the railway still has the old Point names
            if (owner.railwayHasOtherSquares() && "timetable".equals(key))
            {
                changed |= takeTheTimetableInTheSetupsNames(now.getJSONArray(key), asBuilt, globals);
                continue;
            }

            changed = true;

            if (Layout.PAUSED_LOCOMOTIVES.equals(key))
            {
                owner.edits().takePausesByTrain(configurationName, globals, asBuilt == null ? null : asBuilt.opt(key), now.get(key),
                    asBuilt == null);
            }
            else
            {
                Object taken = "timetable".equals(key) ? inTheNamesNow(now.get(key), root) : now.get(key);

                globals.put(key, taken);

                owner.edits().takenFromTheRailway(configurationName, key, taken);
            }

            if (asBuilt != null) asBuilt.put(key, SessionEdits.copyOfSetting(now.get(key)));
        }

        // And one the railway stopped writing (the sequential flag is written only while on)
        if (asBuilt != null)
        {
            for (String key : new ArrayList<>(asBuilt.keySet()))
            {
                if (now.has(key)) continue;

                changed = true;

                if (Layout.PAUSED_LOCOMOTIVES.equals(key))
                {
                    owner.edits().takePausesByTrain(configurationName, globals, asBuilt.opt(key), JSONObject.NULL, false);
                }
                else
                {
                    globals.remove(key);

                    owner.edits().takenFromTheRailway(configurationName, key, JSONObject.NULL);
                }

                asBuilt.remove(key);
            }
        }

        // Only a real change: a read's fold must not make the next configuration step rebuild the railway
        if (changed) owner.noteEdited();
    }

    /** Folds what was deleted or changed in the railway's timetable, each road as the setup names it (OB-659), if it can. */
    private static boolean takeTheTimetableInTheSetupsNames(JSONArray now, JSONObject asBuilt, JSONObject globals)
    {
        JSONArray built = asBuilt == null ? null : asBuilt.optJSONArray("timetable");
        JSONArray setup = globals.optJSONArray("timetable");

        // Matched by place in the timetable as built; an emptied one names nothing
        if (built == null || now.length() > 0 && (setup == null || setup.length() != built.length())) return false;

        JSONArray table = new JSONArray();

        // What is left over was captured since, and is known in the old names only
        for (int at = 0; at < built.length() && table.length() < now.length(); at++)
        {
            JSONObject entry = now.getJSONObject(table.length());

            if (sameSetting(built.getJSONObject(at).get("path"), entry.get("path")))
            {
                table.put(new JSONObject(entry.toString()).put("path", setup.getJSONObject(at).get("path")));
            }
        }

        globals.put("timetable", table);

        return true;
    }

    /**
     * The railway's timetable, as a copy, with each name the carry's memory would read as another square than the
     * railway's own Point stands on written in the latest build's name (OB-345).  Every other name is the carry's.
     */
    private Object inTheNamesNow(Object timetable, JSONObject railway)
    {
        Object table = SessionEdits.copyOfSetting(timetable);

        JSONArray built = railway.optJSONArray("points");

        Map<String, JSONObject> points = new HashMap<>();

        for (int i = 0; built != null && i < built.length(); i++)
        {
            JSONObject point = built.optJSONObject(i);

            if (point != null) points.put(point.optString("name"), point);
        }

        JSONObject globals = new JSONObject().put("timetable", table);

        for (SessionEdits.NamedLeg leg : SessionEdits.legsOf(new JSONObject().put("globals", globals)))
        {
            for (int end = 0; end < 2; end++)
            {
                String name = leg.get(end);
                JSONObject point = points.get(name);
                String square = point == null ? null : point.optString("square", null);
                TileKey at = square == null ? null : AutonomyCompanionStore.parseTileKey(square);
                TileKey read = owner.edits().squareOfNameSeen.get(name);

                if (at == null || read == null || read.equals(at)) continue;

                String now = owner.edits().pointNamedNow(name, square, point.optString(AutonomyBuilder.COPY_FACING, null));

                if (now != null) leg.set(end, now);
            }
        }

        return table;
    }

    private static boolean sameSetting(Object a, Object b)
    {
        if (a instanceof JSONObject && b instanceof JSONObject)
        {
            return ((JSONObject) a).similar(b);
        }

        if (a instanceof JSONArray && b instanceof JSONArray)
        {
            return ((JSONArray) a).similar(b);
        }

        return String.valueOf(a).equals(String.valueOf(b));
    }

    /** The square of the diagram a running Point says it is a copy of, where the diagram has it, or null. */
    private static TileKey squareOf(JSONObject point, Set<TileKey> diagram)
    {
        String square = point.optString("square", null);

        TileKey tile = square == null ? null : AutonomyCompanionStore.parseTileKey(square);

        return tile != null && diagram.contains(tile) ? tile : null;
    }

    /** Every square of the diagram, including pages out of autonomy. */
    private Set<TileKey> squaresOfTheDiagram()
    {
        Set<TileKey> out = new HashSet<>();

        for (LayoutDiagram page : owner.pages)
        {
            for (LayoutDiagramComponent component : page.getAll())
            {
                out.add(new TileKey(page.getName(), component.getX(), component.getY()));
            }
        }

        return out;
    }

    /** Clears the in-use configuration's timetable and saves; false if there was no configuration. */
    public boolean clearTheTimetable() throws IOException
    {
        return setGlobal("timetable", new JSONArray());
    }

    /**
     * Writes one run-wide setting into the active configuration and saves at once.  Targeted: `captureFromLayout` would
     * copy every train's place too.  False when there was no configuration to write to; callers must check the answer
     * before dropping their own copy.
     */
    public boolean setGlobal(String key, Object value) throws IOException
    {
        if (!putGlobal(key, value)) return false;
        // Not a pause, which may be the open editor's own tick (`SessionEdits.keepAPressFromOutside`)
        if (!Layout.PAUSED_LOCOMOTIVES.equals(key)) owner.store.editNote().changeSettingsInTheUnfinishedEditNote(
            owner.store.getActiveConfiguration(), globals -> globals.put(key, value));
        owner.saveWithoutReconciling(owner.isDirty());
        return true;
    }

    /** `setGlobal` without the save, for a caller that saves later; false when no configuration is active. */
    boolean putGlobal(String key, Object value)
    {
        JSONObject configuration = owner.activeConfiguration();
        if (configuration == null) return false;
        AutonomySession.storedGlobals(configuration).put(key, value);
        return true;
    }

    /** The active configuration's stored globals, or null when none is active. */
    JSONObject activeGlobals()
    {
        return owner.activeSection("globals");
    }

    /**
     * The trains this configuration pauses, by name, sorted (FR-117).  Kept under `Layout.PAUSED_LOCOMOTIVES`, so build
     * and fold carry it like any setting.  Empty where no configuration is active or it pauses nobody.
     */
    public Set<String> getPausedLocomotives()
    {
        Set<String> names = new TreeSet<>();

        JSONObject configuration = owner.activeConfiguration();

        JSONObject globals = configuration == null ? null : configuration.optJSONObject("globals");

        JSONArray list = globals == null ? null : globals.optJSONArray(Layout.PAUSED_LOCOMOTIVES);

        for (int i = 0; list != null && i < list.length(); i++)
        {
            Object name = list.opt(i);

            if (name instanceof String && !((String) name).trim().isEmpty()) names.add((String) name);
        }

        return names;
    }

    /** Records a train paused or going in the active configuration and saves (FR-117); false if none is active. */
    public boolean setLocomotivePaused(String name, boolean paused) throws IOException
    {
        if (name == null) return false;

        return setLocomotivesPaused(Collections.singletonList(name), paused);
    }

    /** The same for several trains, saved once (FR-126). */
    public boolean setLocomotivesPaused(Collection<String> names, boolean paused) throws IOException
    {
        Set<String> listed = getPausedLocomotives();

        for (String name : names)
        {
            if (name == null) continue;

            if (paused) listed.add(name);
            else listed.remove(name);
        }

        return setGlobal(Layout.PAUSED_LOCOMOTIVES, listed.isEmpty() ? null : new JSONArray(listed));
    }

    /**
     * Pauses a train or sets it going (FR-117): the train and this configuration's record together, so a fold between
     * them cannot take one for the other.
     */
    public void setActive(Locomotive train, boolean active) throws IOException
    {
        if (train == null) return;

        setTrainsActive(Collections.singletonList(train), active);
    }

    /** The same for several trains, saved once (FR-126). */
    public void setTrainsActive(Collection<Locomotive> trains, boolean active) throws IOException
    {
        List<String> names = new ArrayList<>();

        for (Locomotive train : trains)
        {
            if (train == null) continue;

            train.setAutonomyPaused(!active);

            names.add(train.getName());
        }

        setLocomotivesPaused(names, !active);
    }

    /**
     * What the active configuration STORES for a global as text, or null.  Not the live Layout, which answers with
     * whatever was last pushed into it, so a migration would be told yes by its own write.
     */
    public String getGlobal(String key)
    {
        JSONObject configuration = owner.activeConfiguration();

        if (configuration == null) return null;

        JSONObject globals = configuration.optJSONObject("globals");

        if (globals == null) return null;

        return globals.optString(key, null);
    }
}
