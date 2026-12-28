package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagramComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession.WhichTrains;

/** A session's stations: their flags, presets, train lists and point properties, and the names the build gives them. */
public final class SetupStations
{
    private final AutonomySession owner;

    SetupStations(AutonomySession owner)
    {
        this.owner = owner;
    }

    /** Which sides each station refuses to let trains arrive by; only the squares that restrict anything. */
    public Map<TileKey, Set<Side>> barredArrivals()
    {
        return owner.guards().stationsOnly(owner.store.getBarredArrivals());
    }

    /** The sides trains may not arrive by at a station; empty when it takes them from anywhere. */
    public Set<Side> getBarredArrivals(TileKey tile)
    {
        Set<Side> barred = owner.store.isStation(tile) ? owner.store.getBarredArrivals(tile) : new LinkedHashSet<Side>();

        if (barred.isEmpty()) return barred;

        // Only sides that still exist: a stale one would count toward the menu's last-open-side rule, unseen.
        barred.retainAll(arrivalSides(tile));

        return barred;
    }

    /** Sets the sides trains may not arrive by at a station. */
    public void setBarredArrivals(TileKey tile, Set<Side> barred)
    {
        owner.store.setBarredArrivals(tile, barred);
        owner.touched();
    }

    /** Sets the squares that make a station unavailable while occupied; none clears it, the same ones are no edit. */
    public void setBlockingPoints(TileKey tile, List<TileKey> blockers)
    {
        if (new HashSet<>(blockers).equals(new HashSet<>(owner.store.getBlockingPoints(tile)))) return;
        owner.store.setBlockingPoints(tile, blockers);
        owner.touched();
    }

    /**
     * The sides a train can arrive at a square by, from the split, in the build's order: a side no copy exists for
     * cannot be restricted.
     */
    public List<Side> arrivalSides(TileKey tile)
    {
        return owner.getStationIndex().arrivalSidesAt(tile);
    }

    /**
     * The sides a train may have ARRIVED by (OB-204): `arrivalSides` less the barred ones, in the build's order.  The
     * geometry is for the "Trains May Arrive" menu, which must offer a barred side to un-bar it.
     */
    public List<Side> unbarredArrivalSides(TileKey tile)
    {
        List<Side> sides = new ArrayList<>(arrivalSides(tile));

        sides.removeAll(getBarredArrivals(tile));

        // Every side barred (a diagram edit can do it): the geometry, not an empty list
        return sides.isEmpty() ? arrivalSides(tile) : sides;
    }

    /** The diagram's name for a running Point: a split tile's copies share the base name its caption carries. */
    public String baseNameOf(String pointName)
    {
        return pointName == null ? null : owner.getStationIndex().baseNameOf(pointName);
    }

    /**
     * Every copy of a station and which way a train on it would face, in build order; the first copy may be one that
     * cannot leave.  Empty when not a Point.  While its piece lies turned, the railway's own, which turned along (OB-689).
     */
    public Map<String, Side> facingsFor(TileKey tile)
    {
        Map<String, Side> turned = owner.edits().copiesTurned(tile);
        return turned.isEmpty() ? owner.getStationIndex().facingsAt(tile) : turned;
    }

    /**
     * Whether two Points were built from one square (copies facing apart are no journey).  Asked here: the running
     * layout's obvious key, the sensor, is shared by a station and its approach guard.
     */
    public boolean sameSquare(String a, String b)
    {
        if (a == null || b == null) return false;

        return a.equals(b) || owner.getStationIndex().sameSquare(a, b);
    }

    /** Every running Point that stands for one square of the diagram, by its caption, in emission order. */
    public List<String> pointNamesFor(String baseName)
    {
        return owner.getStationIndex().pointNamesFor(baseName);
    }

    /** The square a running Point stands on, split copies included; null if this setup never emitted that name. */
    public TileKey tileForPointName(String pointName)
    {
        return owner.getStationIndex().squareOf(pointName);
    }

    /** The BASE name the build gives a square's Point, not the authored name; null when the square is not a Point. */
    public String pointNameForTile(TileKey tile)
    {
        return owner.getStationIndex().nameOf(tile);
    }

    /** What to call a square in front of the user: its authored name, then its sensor, then where it is. */
    public String describeTile(TileKey tile)
    {
        String named = owner.store == null ? null : owner.store.getPointName(tile);

        if (named != null && !named.trim().isEmpty()) return named.trim();

        LayoutDiagramComponent component = owner.getGraph() == null ? null : owner.getGraph().getTiles().get(tile);

        return component != null && component.isFeedback()
            ? "s88 " + component.getRawAddress() : tile.getX() + "," + tile.getY();
    }

    /**
     * Squares where a train may turn around, emitted as several Points each: a TERMINUS station (as one Point it would
     * block every path through it), and anything marked CAN REVERSE.
     */
    public Set<TileKey> reversibleTiles()
    {
        return owner.pointsWhere(this::isTurnAround);
    }

    public Set<TileKey> parkingTiles()
    {
        return owner.pointsWhere(this::isParking);
    }

    /** Whether every train arriving here must turn around, rather than merely being able to. */
    public boolean isMustTurnAround(TileKey tile)
    {
        return Boolean.TRUE.equals(getPointProperty(tile, AutonomyBuilder.MUST_REVERSE));
    }

    /** Whether `mayTurnTiles` holds this square, asked without building the set. */
    public boolean isMayTurn(TileKey tile)
    {
        return owner.reducer != null && owner.reducer.getPoints().containsKey(tile) && isTurnAround(tile) && !isMustTurnAround(tile);
    }

    /** Where a run may change direction: reversible minus compulsory; one source for the path test and reachability. */
    public Set<TileKey> mayTurnTiles()
    {
        Set<TileKey> out = new LinkedHashSet<>(reversibleTiles());
        out.removeAll(mandatoryTurnTiles());
        return out;
    }

    /** Every station on a page autonomy runs. */
    public Set<TileKey> allStations()
    {
        return owner.pointsWhere(owner.store::isStation);
    }

    /**
     * The stations autonomy never chooses (OB-195), by the square's clauses of `Layout.isSendableDestination`:
     * `isAutoDestination` (**Can Be Chosen in Full Autonomy**) and `isActive`.  `isMustTurnAround` is not a clause.
     */
    public Set<TileKey> stationsAutonomyWillNotChoose()
    {
        // The runtime's clauses only (OB-195): `isMustTurnAround` decides no destination.  Shut counts too:
        // `isSendableDestination` requires `isActive()`.
        return owner.pointsWhere(tile -> owner.store.isStation(tile)
            && (Boolean.FALSE.equals(getPointProperty(tile, "active")) || !isAutoDestination(tile)));
    }

    /** The stations autonomy leaves alone that a person can still drive to: manual-only, not shut. */
    public Set<TileKey> manualOnlyStations()
    {
        Set<TileKey> out = new LinkedHashSet<>(stationsAutonomyWillNotChoose());

        out.removeAll(owner.guards().shutTiles());

        return out;
    }

    public Set<TileKey> mandatoryTurnTiles()
    {
        return owner.pointsWhere(this::isMustTurnAround);
    }

    /**
     * Whether trains may turn around on this square, reading the older "terminus" and "reversing" keys too, or an older
     * setup would lose its termini at the first rebuild.  The first edit writes the new spelling.
     */
    public boolean isTurnAround(TileKey tile)
    {
        if (isMustTurnAround(tile)) return true;

        if (Boolean.TRUE.equals(getPointProperty(tile, AutonomyBuilder.CAN_REVERSE))) return true;

        // A terminus turns trains only while the square is a station; the flag is kept for promotion
        if (owner.store.isStation(tile) && Boolean.TRUE.equals(getPointProperty(tile, "terminus"))) return true;

        // A non-station "reversing" point turned trains on the way past
        return Boolean.TRUE.equals(getPointProperty(tile, "reversing")) && !owner.store.isStation(tile);
    }

    /** Whether this station is a parking berth: never chosen by autonomy, never routed through. */
    public boolean isParking(TileKey tile)
    {
        if (!owner.store.isStation(tile)) return false;

        // The switch as stored now (written only when off), then the older "parking", then a reversing STATION
        if (Boolean.FALSE.equals(getPointProperty(tile, AutonomyBuilder.AUTO_DESTINATION))) return true;

        if (Boolean.TRUE.equals(getPointProperty(tile, AutonomyBuilder.PARKING))) return true;

        return Boolean.TRUE.equals(getPointProperty(tile, "reversing"));
    }

    /** Whether full autonomy may choose this station: the switch the user sees. */
    public boolean isAutoDestination(TileKey tile)
    {
        return !isParking(tile);
    }

    /** Sets whether autonomy may choose this station, clearing the two older spellings of the same idea. */
    public void setAutoDestination(TileKey tile, boolean on)
    {
        setPointProperty(tile, AutonomyBuilder.AUTO_DESTINATION, on ? null : Boolean.FALSE);
        setPointProperty(tile, AutonomyBuilder.PARKING, null);
        setPointProperty(tile, "reversing", null);
    }

    /**
     * Whether this square is a stop-only station: in service, trains stop here and none may run through (FR-111).  An
     * old station reads false with no conversion, as the setting is stored only when off.
     */
    public boolean isStopOnly(TileKey tile)
    {
        return owner.store.isStation(tile) && !Boolean.FALSE.equals(getPointProperty(tile, "active"))
            && Boolean.FALSE.equals(getPointProperty(tile, Point.RUN_THROUGH));
    }

    /**
     * Sets the two boxes of a square's use (FR-111): both ticked a station, only `stops` a stop-only station, only
     * `runsThrough` a pass-through, neither Nothing Can Pass, which leaves what the square is alone so that ticking a
     * box again brings it back.  Names nothing: a square becoming a station needs its name set first by whoever asks.
     *
     * @param tile the square, a sensor where `stops` is set
     */
    public void setStopsAndRunsThrough(TileKey tile, boolean stops, boolean runsThrough)
    {
        if (!stops && !runsThrough)
        {
            setPointProperty(tile, "active", Boolean.FALSE);

            return;
        }

        setStation(tile, stops);

        setPointProperty(tile, "active", null);

        setPointProperty(tile, Point.RUN_THROUGH, runsThrough ? null : Boolean.FALSE);
    }

    /** Sets everything a preset names (FR-176); a square becoming a station must already have a name. */
    public void applyPreset(TileKey tile, StationPreset preset)
    {
        setStopsAndRunsThrough(tile, preset.stops, preset.runsThrough);
        if (preset.fullAutonomy != null) setAutoDestination(tile, preset.fullAutonomy);
        setTurning(tile, preset.may, preset.must);
    }

    /** The turning answer, clearing both flags and writing only what is meant, so "may" and "must" agree. */
    public void setTurning(TileKey tile, boolean may, boolean must)
    {
        setPointFlag(tile, AutonomyBuilder.CAN_REVERSE, may && !must);
        setPointProperty(tile, AutonomyBuilder.MUST_REVERSE, must ? Boolean.TRUE : null);
    }

    /** Opens or shuts one side of a station to arriving trains, stored as barred sides. */
    public void setArrivalAllowed(TileKey tile, Side side, boolean allowed)
    {
        Set<Side> barred = new LinkedHashSet<>(getBarredArrivals(tile));
        if (allowed) barred.remove(side);
        else barred.add(side);
        setBarredArrivals(tile, barred);
    }

    /** Why this number cannot be stored under this key, or null: maximum train length floors at 0 (`Layout.fromJSON`). */
    private static String whyNotThisNumber(String key, int value)
    {
        if ("maxTrainLength".equals(key) && value < 0) return I18n.t("autosetup.ui.errorMaxTrainLengthNegative");
        return null;
    }

    /** Stores a whole-number point property, `unset` as nothing; returns why it was refused, or null. */
    public String setPointNumber(TileKey tile, String key, int value, int unset)
    {
        String refused = whyNotThisNumber(key, value);
        if (refused == null) setPointProperty(tile, key, value == unset ? null : value);
        return refused;
    }

    /** The speed multiplier as a percentage; the model stores a factor in (0, 2] and refuses anything else. */
    public int getSpeedPercent(TileKey tile)
    {
        Object stored = getPointProperty(tile, "speedMultiplier");
        return stored instanceof Number ? (int) Math.round(((Number) stored).doubleValue() * 100) : 100;
    }

    /** Sets the speed multiplier as a percentage, 100% as nothing; returns why it was refused, or null. */
    public String setSpeedPercent(TileKey tile, int percent)
    {
        if (percent <= 0 || percent > 200) return I18n.t("autolayout.ui.errorInvalidSpeedMultiplier");
        setPointProperty(tile, "speedMultiplier", percent == 100 ? null : percent / 100.0);
        return null;
    }

    /** Which locomotive calls this point home, or null; one, as Point.homeLoc is a single String. */
    public String getHome(TileKey tile)
    {
        Object stored = getPointProperty(tile, "home");
        return stored instanceof String && !((String) stored).trim().isEmpty() ? (String) stored : null;
    }

    /** @return which trains this square lets in; a square with no list in force reads ALL */
    public WhichTrains getWhichTrains(TileKey tile)
    {
        return whichIn(listOf(tile));
    }

    /** @return this square's one list of locomotives, by name, whichever of the three is chosen */
    public List<String> getTrainList(TileKey tile)
    {
        return listIn(listOf(tile));
    }

    /** Whether this square's Allowed trains differ by arrival side or by stopping and running through (FR-260). */
    public boolean hasTrainsBySide(TileKey tile)
    {
        return getPointProperty(tile, Point.TRAINS_BY_SIDE) instanceof JSONObject;
    }

    /**
     * Which trains may stop, or run through, arriving by a side (FR-260).  Without cells per side the one list reads
     * as it always has: on a station it bars stopping and every train runs through; elsewhere it bars running through.
     */
    public WhichTrains getWhichTrains(TileKey tile, Side side, boolean through)
    {
        return whichIn(cellAt(tile, side, through));
    }

    /** @return one cell's list, by name, whichever of the three it chooses */
    public List<String> getTrainList(TileKey tile, Side side, boolean through)
    {
        return listIn(cellAt(tile, side, through));
    }

    /**
     * Sets one cell, keeping the others.  Cells that read as one list are written as it, without the grid, so a setup
     * whose cells agree saves as an older build reads it.
     */
    public void setWhichTrains(TileKey tile, Side side, boolean through, WhichTrains which, Collection<String> names)
    {
        List<Side> sides = new ArrayList<>(owner.getStationIndex().arrivalSidesAt(tile));
        if (!sides.contains(side)) sides.add(side);
        JSONObject grid = new JSONObject();
        for (Side each : sides)
        {
            grid.put(each.name(), new JSONObject().put(Point.STOP, cellAt(tile, each, false))
                .put(Point.THROUGH, cellAt(tile, each, true)));
        }
        grid.getJSONObject(side.name()).put(through ? Point.THROUGH : Point.STOP, cellOf(which, names));
        storeGrid(tile, grid);
    }

    /**
     * What this square's Allowed trains mean, for squares to compare: the one choice, or each cell's choice and set
     * (a list kept under All reads nothing, nor a non-station's Stop column), so grids that mean the same compare equal.
     */
    public Object trainsRule(TileKey tile)
    {
        if (!hasTrainsBySide(tile)) return getWhichTrains(tile);
        Map<String, List<Object>> rule = new LinkedHashMap<>();
        for (Side side : arrivalSides(tile))
        {
            List<Object> cells = new ArrayList<>();
            for (boolean through : owner.store.isStation(tile) ? new boolean[] {false, true} : new boolean[] {true})
            {
                WhichTrains which = getWhichTrains(tile, side, through);
                cells.add(which);
                cells.add(which == WhichTrains.ALL ? Collections.emptySet() : new HashSet<>(getTrainList(tile, side, through)));
            }
            rule.put(side.name(), cells);
        }
        return rule;
    }

    /** A grid, or the one list where its cells read as one. */
    void storeGrid(TileKey tile, JSONObject grid)
    {
        boolean station = owner.store.isStation(tile);
        JSONObject one = grid.getJSONObject(grid.keys().next()).getJSONObject(station ? Point.STOP : Point.THROUGH);
        boolean uniform = true;
        for (String each : grid.keySet())
        {
            JSONObject row = grid.getJSONObject(each);
            uniform &= sameCell(row.getJSONObject(Point.THROUGH), station ? new JSONObject() : one)
                && (!station || sameCell(row.getJSONObject(Point.STOP), one));
        }

        JSONObject base = cellOf(whichIn(one), listIn(one));
        if (uniform) for (String key : AutonomySession.LIST_KEYS) setPointProperty(tile, key, base.opt(key));
        setPointProperty(tile, Point.TRAINS_BY_SIDE, uniform ? null : grid);
    }

    /** One cell, a copy: the grid's, or else the one list as it reads there. */
    private JSONObject cellAt(TileKey tile, Side side, boolean through)
    {
        Object grid = getPointProperty(tile, Point.TRAINS_BY_SIDE);
        JSONObject row = grid instanceof JSONObject ? ((JSONObject) grid).optJSONObject(side.name()) : null;
        JSONObject cell = row == null ? null : row.optJSONObject(through ? Point.THROUGH : Point.STOP);

        if (cell != null) return new JSONObject(cell.toString());
        return through && owner.store.isStation(tile) ? new JSONObject() : listOf(tile);
    }

    private static boolean sameCell(JSONObject one, JSONObject other)
    {
        return whichIn(one) == whichIn(other)
            && (whichIn(one) == WhichTrains.ALL || new HashSet<>(listIn(one)).equals(new HashSet<>(listIn(other))));
    }

    /** Replaces this square's one list, under whichever of the three is chosen. */
    public void setTrainList(TileKey tile, Collection<String> names)
    {
        storeTrains(tile, getWhichTrains(tile), names);
    }

    /**
     * Chooses which trains this square lets in, keeping its one list: All keeps it under a key the build leaves out and
     * an older build does not read, so a list held back is never a list in force.  Blacklist with an empty list reads
     * All again, as nothing distinguishes the two; a window asks for a list first.
     */
    public void setWhichTrains(TileKey tile, WhichTrains which)
    {
        storeTrains(tile, which, getTrainList(tile));
    }

    /** Chooses which trains this square lets in and its list, together. */
    public void setWhichTrains(TileKey tile, WhichTrains which, Collection<String> names)
    {
        storeTrains(tile, which, names);
    }

    /** The one list; a grid per side keeps its other column, the cells the one list stands for set to it (FR-260). */
    private void storeTrains(TileKey tile, WhichTrains which, Collection<String> names)
    {
        JSONObject cell = cellOf(which, names);
        for (String key : AutonomySession.LIST_KEYS) setPointProperty(tile, key, cell.opt(key));
        Object grid = getPointProperty(tile, Point.TRAINS_BY_SIDE);
        if (!(grid instanceof JSONObject)) return;
        JSONObject kept = new JSONObject(grid.toString());
        for (String side : kept.keySet())
        {
            kept.getJSONObject(side).put(owner.store.isStation(tile) ? Point.STOP : Point.THROUGH, new JSONObject(cell.toString()));
        }
        storeGrid(tile, kept);
    }

    /** A list in its keys, held back under All as `setWhichTrains` says. */
    private static JSONObject cellOf(WhichTrains which, Collection<String> names)
    {
        JSONArray listed = names == null || names.isEmpty() ? null : new JSONArray(names);
        JSONObject cell = new JSONObject();
        String key = which == WhichTrains.ALL ? AutonomyBuilder.REMEMBERED_LOCS : "excludedLocs";
        if (listed != null) cell.put(key, listed);
        if (which == WhichTrains.WHITELIST) cell.put(Point.EXCLUDED_LOCS_MODE, Point.ALLOW_ONLY_LISTED);

        return cell;
    }

    /** The square's one list in its keys, a copy. */
    private JSONObject listOf(TileKey tile)
    {
        JSONObject out = new JSONObject();

        for (String key : AutonomySession.LIST_KEYS) out.putOpt(key, getPointProperty(tile, key));
        return new JSONObject(out.toString());
    }

    private static WhichTrains whichIn(JSONObject cell)
    {
        if (Point.ALLOW_ONLY_LISTED.equals(cell.opt(Point.EXCLUDED_LOCS_MODE))) return WhichTrains.WHITELIST;
        return namesUnder(cell, "excludedLocs").isEmpty() ? WhichTrains.ALL : WhichTrains.BLACKLIST;
    }

    private static List<String> listIn(JSONObject cell)
    {
        List<String> inForce = namesUnder(cell, "excludedLocs");
        return !inForce.isEmpty() || whichIn(cell) != WhichTrains.ALL
            ? inForce : namesUnder(cell, AutonomyBuilder.REMEMBERED_LOCS);
    }

    /** The names stored under a key of a list, in order; empty where there are none. */
    private static List<String> namesUnder(JSONObject cell, String key)
    {
        List<String> out = new ArrayList<>();

        Object value = cell.opt(key);

        if (value instanceof JSONArray)
        {
            for (Object name : (JSONArray) value)
            {
                if (name instanceof String) out.add((String) name);
            }
        }

        return out;
    }

    /** Sets one of the three switches (CAN_REVERSE or PARKING), clearing the older spellings. */
    public void setPointFlag(TileKey tile, String key, boolean on)
    {
        setPointProperty(tile, key, on ? Boolean.TRUE : null);

        // Derived at build now; one left behind would outlive the switch that set it.
        setPointProperty(tile, "terminus", null);
        setPointProperty(tile, "reversing", null);
    }

    /** @return every stop-only station (`isStopOnly`): somewhere to stop, never a way through */
    public Set<TileKey> stopOnlyTiles()
    {
        return owner.pointsWhere(this::isStopOnly);
    }

    /** Whether a square is an s88 sensor's: a click on it opens Station Settings (OB-472). */
    public boolean isSensorSquare(TileKey tile)
    {
        LayoutDiagramComponent component = owner.graph == null || tile == null ? null : owner.graph.getTiles().get(tile);

        return component != null && component.isFeedback();
    }

    /** Renames a station; captions point at its square, so they follow. */
    public void setPointName(TileKey tile, String name)
    {
        // Refused, the guard behind every door that asks `whyNotAPointName` first; stored and imported names pass.
        String why = whyNotAPointName(name);

        if (why != null) throw new IllegalArgumentException(why);

        owner.store.setPointName(tile, name);
        owner.touched();
    }

    /** Whether a square other than `except` already has this name, in any case (FR-120). */
    public boolean isPointNameTaken(String name, TileKey except)
    {
        if (name == null || name.trim().isEmpty()) return false;

        String wanted = name.trim();

        for (TileKey tile : owner.store.getNamedTiles())
        {
            if (tile.equals(except)) continue;

            String other = owner.store.getPointName(tile);

            if (other != null && other.trim().equalsIgnoreCase(wanted)) return true;
        }

        return false;
    }

    /**
     * Why a typed name may not be given to a square, or null: one ending in the builder's own heading ("Main
     * (eastbound)") reads as another square's copy.  Only `StationIndex.endsWithAnArrivalHeading`'s form is refused.
     */
    public static String whyNotAPointName(String name)
    {
        if (!StationIndex.endsWithAnArrivalHeading(name)) return null;

        return I18n.f("autosetup.ui.errorNameEndsWithAHeading", name.trim());
    }

    /** A typed name as stored: trimmed, without quotation marks, which the running layout drops. */
    public static String asAName(String typed)
    {
        return typed.replace("\"", "").trim();
    }

    /** Why a typed name may not go on this square, as unusable or as another square's (FR-120), or null. */
    public String whyNotNamed(TileKey tile, String name)
    {
        String refused = whyNotAPointName(name);
        if (refused == null && isPointNameTaken(name, tile)) refused = I18n.f("autosetup.ui.errorPointNameTaken", name.trim());
        return refused;
    }

    public void setStation(TileKey tile, boolean station)
    {
        // A demoted square keeps its station settings (maximum train length, caption, barred arrivals, guards, the old
        // "terminus" flag) for promotion, ignored where read while it is not a station (OB-291).
        owner.store.setStation(tile, station);

        // Not unavailable-while-occupied, which stays in force on any square.

        owner.touched();
    }

    /**
     * Sets one of a Point's operational properties in the active configuration, under the key parseAuto reads
     * (terminus, reversing, active, maxTrainLength, speedMultiplier, priority, home, excludedLocs, excludedLocsMode);
     * a null value removes it.
     */
    public void setPointProperty(TileKey tile, String key, Object value)
    {
        owner.writePointProperty(tile, key, value);

        // The split names are computed from these properties; this does not rebuild.
        owner.deriveStationIndex();
    }

    /**
     * {@link #updateStoredRecord} for the preset speed: 0 removes it, so a load gives the layout's default.
     *
     * @return true when a stored speed was changed
     */
    public boolean updateStoredSpeed(String locomotive, int speed)
    {
        return updateStoredRecord(locomotive, "speed", speed > 0 ? speed : null);
    }

    /**
     * Puts a value saved for a locomotive (its Settings window, Save Current Speed as Preset) over the stale copy an
     * old-format setup keeps of a standing train under `key` (as `Point.toJSON` names it), which a load would otherwise
     * read back.  Every configuration is walked, excluded pages included; a record that stores no such key, or already
     * stores this value, is left alone.
     *
     * @param value the value, or null to remove the key, which a load reads as "keep the train's own"
     */
    public boolean updateStoredRecord(String locomotive, String key, Object value)
    {
        boolean changed = false;

        for (String name : owner.store.getConfigurationNames())
        {
            JSONObject configuration = owner.store.getConfiguration(name);
            JSONObject points = configuration == null ? null : configuration.optJSONObject("points");

            changed |= SetupRepairs.updateRecordInPoints(points, locomotive, key, value);
        }

        if (changed) owner.noteEdited();

        return changed;
    }

    /** @return the stored value, or null when this Point has no such property */
    public Object getPointProperty(TileKey tile, String key)
    {
        JSONObject points = owner.activeSection("points");

        if (points == null) return null;

        String id = tile.toString();

        if (!points.has(id)) return null;

        JSONObject point = points.getJSONObject(id);

        return point.has(key) ? point.get(key) : null;
    }
}
