package org.traincontrol.automationui;

import org.traincontrol.base.Locomotive;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.traincontrol.automationui.GraphReducer.ReducedEdge;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;

/** An editing session's memory: what undo and Cancel put back, and the stored names carried across a rename. */
public final class SessionEdits
{
    private final AutonomySession owner;

    SessionEdits(AutonomySession owner)
    {
        this.owner = owner;
    }

    /** What an edit of the track changes outside its page's setup; each is put back with the setup (undo, Cancel). */
    private static final class Remembered
    {
        private final Map<String, TileKey> squares;
        private final Map<String, String> bases;
        private final Map<String, Side> facings;
        private final Map<Point, String> railway;
        private final Map<String, Map<String, String[]>> legs;
        private final Map<Point, Integer> turned;

        Remembered(Map<String, TileKey> squares, Map<String, String> bases, Map<String, Side> facings,
            Map<Point, String> railway, Map<String, Map<String, String[]>> legs, Map<Point, Integer> turned)
        {
            this.squares = squares;
            this.bases = bases;
            this.facings = facings;
            this.railway = railway;
            this.legs = legs;
            this.turned = turned;
        }
    }

    private static final String REMEMBERED = "session";

    /** A page snapshot's `turnsSoFar`. */
    private static final String TURNS = "turns";

    /** The carry and the railway's squares as the edit began, for a Cancel; taken at the first move only. */
    Remembered asTheEditBegan;

    /** Whether a square moved since then, so the carry's memory no longer names the squares of the setup as it began. */
    boolean squareMovedInTheEdit;

    Remembered remembered()
    {
        Map<Point, String> railway = new IdentityHashMap<>();

        Layout running = owner.runningLayout == null ? null : owner.runningLayout.get();

        for (Point point : running == null
            ? Collections.<Point>emptyList() : running.getPoints())
        {
            if (point.getSquare() != null) railway.put(point, point.getSquare());
        }

        Map<String, Map<String, String[]>> legs = new LinkedHashMap<>();

        for (String name : owner.store.getConfigurationNames())
        {
            JSONObject configuration = owner.store.getConfiguration(name);

            if (configuration == null) continue;

            Map<String, String[]> names = new LinkedHashMap<>();

            for (Map.Entry<String, NamedLeg> leg : keyedLegsOf(configuration).entrySet())
            {
                names.put(leg.getKey(), new String[] {leg.getValue().get(0), leg.getValue().get(1)});
            }

            legs.put(name, names);
        }

        return new Remembered(new HashMap<>(squareOfNameSeen), new HashMap<>(baseOfNameSeen),
            new HashMap<>(facingOfNameSeen), railway, legs, new IdentityHashMap<>(turned));
    }

    /** How far each Point of the railway was turned with its square, in quarters clockwise. */
    private final Map<Point, Integer> turned = Collections.synchronizedMap(new IdentityHashMap<>());

    /** Turns the railway's copies of squares turned in the setup, and the way their trains came in. */
    void turnTheRailway(Map<TileKey, Integer> turns)
    {
        Layout running = owner.runningLayout == null ? null : owner.runningLayout.get();
        if (running == null) return;

        for (Point point : running.getPoints())
        {
            Integer by = point.getSquare() == null ? null : turns.get(AutonomyCompanionStore.parseTileKey(point.getSquare()));
            if (by != null) turn(point, by);
        }
    }

    /** The railway's copies of a square whose piece lies turned, with their facings now; none for any other square. */
    Map<String, Side> copiesTurned(TileKey square)
    {
        Map<String, Side> copies = new LinkedHashMap<>();

        synchronized (turned)
        {
            turned.forEach((copy, by) ->
            {
                if (by % 4 != 0 && copy.getCopyFacing() != null && String.valueOf(square).equals(copy.getSquare()))
                    copies.put(copy.getName(), sideNamed(copy.getCopyFacing()));
            });
        }

        return copies;
    }

    private void turn(Point point, int by)
    {
        point.setCopyFacing(TilePorts.turned(point.getCopyFacing(), by));
        point.setArrivedFrom(TilePorts.turned(point.getArrivedFrom(), by));
        turned.merge(point, by, Integer::sum);
    }

    /**
     * Puts back what was remembered and, if asked, the stored legs: a road's by square and step, the timetable's by
     * entry and leg.  Never by position, which writes roads whose squares share a bucket into each other.
     */
    private void putBack(Remembered was, boolean legsToo)
    {
        squareOfNameSeen.clear();
        squareOfNameSeen.putAll(was.squares);

        baseOfNameSeen.clear();
        baseOfNameSeen.putAll(was.bases);

        facingOfNameSeen.clear();
        facingOfNameSeen.putAll(was.facings);

        for (Map.Entry<Point, String> said : was.railway.entrySet())
        {
            said.getKey().setSquare(said.getValue());
        }

        for (Point point : new ArrayList<>(turned.keySet()))
        {
            turn(point, was.turned.getOrDefault(point, 0) - turned.get(point));
        }

        if (!legsToo) return;

        for (Map.Entry<String, Map<String, String[]>> each : was.legs.entrySet())
        {
            JSONObject configuration = owner.store.getConfiguration(each.getKey());

            Map<String, NamedLeg> now = configuration == null ? Collections.<String, NamedLeg>emptyMap()
                : keyedLegsOf(configuration);

            boolean sameTimetable = timetableLegs(now.keySet()) == timetableLegs(each.getValue().keySet());

            for (Map.Entry<String, String[]> leg : each.getValue().entrySet())
            {
                NamedLeg there = now.get(leg.getKey());

                if (there == null || leg.getKey().startsWith("t") && !sameTimetable) continue;

                there.set(0, leg.getValue()[0]);
                there.set(1, leg.getValue()[1]);

                owner.noteEdited();
            }
        }
    }

    /** Every Point name a build has emitted, to its square, so a leg naming one now gone can follow the square. */
    final Map<String, TileKey> squareOfNameSeen = new HashMap<>();

    /** And the square's own name in that build, which the rest of the Point's name follows. */
    final Map<String, String> baseOfNameSeen = new HashMap<>();

    /** And the way a train standing on it faced, where that build said. */
    private final Map<String, Side> facingOfNameSeen = new HashMap<>();

    Map<String, TileKey> squareOfNameNow = Collections.emptyMap();

    private Map<TileKey, String> nameOfSquareNow = Collections.emptyMap();

    Map<String, Side> facingOfNameNow = Collections.emptyMap();

    private Set<String> turningNow = Collections.emptySet();

    /** Its Points, to their squares' own names, which a carried leg follows (OB-343). */
    private Map<String, String> baseOfNameNow = Collections.emptyMap();

    /** Names of the edit's last build that Cancel put in the carry's memory (OB-343); forgotten when the edit ends. */
    private final Map<String, TileKey> keptSquares = new HashMap<>();

    private final Map<String, String> keptBases = new HashMap<>();

    /**
     * The name the latest build gives an old Point, found by its square and facing: the name itself if still that
     * square's, else the same copy under the square's name now, else the copy facing the same way, a turning copy last;
     * none if no copy faces that way.  By square, not name, as a renamed station can take another's name (OB-183).
     */
    public String pointNamedNow(String name, String square, String facing)
    {
        TileKey at = square == null ? null : AutonomyCompanionStore.parseTileKey(square);

        if (at == null) return pointNamedByName(name);

        if (name == null) return null;

        if (at.equals(squareOfNameNow.get(name))) return name;

        String own = nameOfSquareNow.get(at);

        // The square gone: none, and not the name, which may be another square's now
        if (own == null) return null;

        String base = baseOfNameSeen.get(name);

        if (base != null && name.startsWith(base))
        {
            String same = own + name.substring(base.length());

            if (at.equals(squareOfNameNow.get(same))) return same;
        }

        Side way = sideNamed(facing);

        if (way == null) way = facingOfNameSeen.get(name);

        String facingSo = null;
        String only = null;
        int copies = 0;

        for (Map.Entry<String, TileKey> copy : squareOfNameNow.entrySet())
        {
            if (!at.equals(copy.getValue())) continue;

            copies++;
            only = copy.getKey();

            if (way == null || way != facingOfNameNow.get(copy.getKey())) continue;

            if (facingSo == null || turningNow.contains(facingSo) && !turningNow.contains(copy.getKey()))
            {
                facingSo = copy.getKey();
            }
        }

        if (facingSo != null) return facingSo;

        // A square of one copy that records no facing: that copy
        if (copies == 1 && facingOfNameNow.get(only) == null) return only;

        // No copy faces its way: none, since the copy is the direction; the check reports the train as an error
        return null;
    }

    static Side sideNamed(String name)
    {
        for (Side side : Side.values())
        {
            if (side.name().equals(name)) return side;
        }

        return null;
    }

    /** The same by name alone, for a railway that does not say which square each Point copies. */
    private String pointNamedByName(String name)
    {
        if (name == null || squareOfNameNow.containsKey(name)) return name;

        TileKey square = squareOfNameSeen.get(name);
        String base = baseOfNameSeen.get(name);
        String own = square == null ? null : nameOfSquareNow.get(square);

        if (own == null || base == null || !name.startsWith(base)) return name;

        String same = own + name.substring(base.length());

        if (square.equals(squareOfNameNow.get(same))) return same;

        Side facing = facingOfNameSeen.get(name);

        String facingSo = null;

        for (Map.Entry<String, TileKey> copy : squareOfNameNow.entrySet())
        {
            if (facing == null || !square.equals(copy.getValue()) || facing != facingOfNameNow.get(copy.getKey())) continue;

            if (facingSo == null || turningNow.contains(facingSo) && !turningNow.contains(copy.getKey()))
            {
                facingSo = copy.getKey();
            }
        }

        return facingSo != null ? facingSo : name;
    }

    /**
     * Carries stored names (timetable legs, trains' roads) to this build's Point names, so a rename or a changed copy
     * count drops no entry: the in-use configuration by its build, the others across a renamed square only.
     */
    void carryTheNamesAcross(AutonomyBuilder naming)
    {
        if (owner.store == null) return;

        Map<String, TileKey> tiles = naming.tilesByName();
        Map<TileKey, String> bases = naming.uniqueNames();
        Map<String, ReducedEdge> rails = naming.edgesByName();

        try
        {
            String active = owner.store.getActiveConfiguration();

            for (String name : owner.store.getConfigurationNames())
            {
                JSONObject configuration = owner.store.getConfiguration(name);

                if (configuration == null) continue;

                List<NamedLeg> legs = legsOf(configuration);

                if (name.equals(active) ? carry(legs, tiles, bases, rails, squareOfNameSeen, baseOfNameSeen)
                    : rename(legs, tiles, bases, squareOfNameSeen, baseOfNameSeen))
                {
                    owner.noteEdited();
                }

                // And the timetable legs the edit's folds took from the railway (OB-343), carried every build so they
                // name the latest Points when Cancel writes them back
                carryTheLegsTaken(name, naming, squareOfNameSeen, baseOfNameSeen);
            }
        }
        finally
        {
            squareOfNameSeen.putAll(tiles);
            baseOfNameSeen.putAll(naming.baseNames());

            Map<String, Side> facings = naming.facingByName();

            facingOfNameSeen.putAll(facings);

            squareOfNameNow = tiles;
            baseOfNameNow = naming.baseNames();
            nameOfSquareNow = bases;
            facingOfNameNow = facings;
            turningNow = naming.turningNames();
        }
    }

    /** The timetable legs the edit's folds took for one configuration, carried to this build's names, as read by `seen`. */
    private void carryTheLegsTaken(String configuration, AutonomyBuilder naming, Map<String, TileKey> seen,
        Map<String, String> basesSeen)
    {
        JSONObject taken = takenFromTheRailway == null ? null : takenFromTheRailway.get(configuration);

        if (taken == null || !taken.has("timetable")) return;

        List<NamedLeg> legs = legsOf(new JSONObject().put("globals", taken));

        if (configuration.equals(owner.store.getActiveConfiguration()))
        {
            carry(legs, naming.tilesByName(), naming.uniqueNames(), naming.edgesByName(), seen, basesSeen);
        }
        else
        {
            rename(legs, naming.tilesByName(), naming.uniqueNames(), seen, basesSeen);
        }
    }

    /** A pair of stored Point names: a timetable leg's two ends, or one step of a train's road. */
    static final class NamedLeg
    {
        private final JSONObject leg;
        private final JSONArray step;
        /** The path or road it is part of, and where in it. */
        private final JSONArray of;
        private final int at;

        NamedLeg(JSONObject leg, JSONArray step, JSONArray of, int at)
        {
            this.leg = leg;
            this.step = step;
            this.of = of;
            this.at = at;
        }

        String rail()
        {
            return get(0) + " -> " + get(1);
        }

        /** @param end 0 for its start, 1 for its end */
        String get(int end)
        {
            return leg != null ? leg.optString(end == 0 ? "start" : "end") : step.optString(end);
        }

        void set(int end, String name)
        {
            if (leg != null) leg.put(end == 0 ? "start" : "end", name);
            else step.put(end, name);
        }
    }

    /** Every stored name pair; a load drops the entry whole where one names a Point it does not build. */
    static List<NamedLeg> legsOf(JSONObject configuration)
    {
        return new ArrayList<>(keyedLegsOf(configuration).values());
    }

    /** The same, keyed "t" + entry and leg of the timetable, or "r" + square and step of a road. */
    private static Map<String, NamedLeg> keyedLegsOf(JSONObject configuration)
    {
        Map<String, NamedLeg> legs = new LinkedHashMap<>();

        JSONObject globals = configuration.optJSONObject("globals");

        JSONArray table = globals == null ? null : globals.optJSONArray("timetable");

        for (int i = 0; table != null && i < table.length(); i++)
        {
            JSONObject entry = table.optJSONObject(i);

            JSONArray path = entry == null ? null : entry.optJSONArray("path");

            for (int j = 0; path != null && j < path.length(); j++)
            {
                JSONObject leg = path.optJSONObject(j);

                if (leg != null && leg.has("start") && leg.has("end")) legs.put("t" + i + "." + j, new NamedLeg(leg, null, path, j));
            }
        }

        JSONObject points = configuration.optJSONObject("points");

        for (String id : points == null ? Collections.<String>emptySet() : points.keySet())
        {
            JSONObject point = points.optJSONObject(id);

            JSONArray road = point == null ? null : point.optJSONArray("arrivedAlong");

            for (int j = 0; road != null && j < road.length(); j++)
            {
                JSONArray step = road.optJSONArray(j);

                if (step != null && step.length() == 2 && step.opt(0) instanceof String && step.opt(1) instanceof String)
                {
                    legs.put("r" + id + "." + j, new NamedLeg(null, step, road, j));
                }
            }
        }

        return legs;
    }

    private static int timetableLegs(Set<String> keys)
    {
        int legs = 0;

        for (String key : keys)
        {
            if (key.startsWith("t")) legs++;
        }

        return legs;
    }

    /** The square an older name stands for, with its name: the longest own name it is, whole or with a heading. */
    private static Map.Entry<TileKey, String> squareCalled(String name, Map<TileKey, String> bases)
    {
        Map.Entry<TileKey, String> best = null;

        for (Map.Entry<TileKey, String> own : bases.entrySet())
        {
            String called = own.getValue();

            if ((name.equals(called) || name.startsWith(called + " ("))
                && (best == null || called.length() > best.getValue().length()))
            {
                best = own;
            }
        }

        return best;
    }

    /**
     * Carries another configuration's names across a renamed square, in place, keeping the heading.  A name no build
     * gave is remembered by the square whose name it begins with, for a later rename.  Returns whether any changed.
     */
    private boolean rename(List<NamedLeg> legs, Map<String, TileKey> tiles, Map<TileKey, String> bases,
        Map<String, TileKey> seen, Map<String, String> basesSeen)
    {
        boolean changed = false;

        for (NamedLeg leg : legs)
        {
            for (int end = 0; end < 2; end++)
            {
                String name = leg.get(end);

                TileKey square = seen.get(name);
                String base = basesSeen.get(name);

                // Still built on the square it named, or on one no build of this session placed
                if (tiles.containsKey(name) && (square == null || square.equals(tiles.get(name)))) continue;

                if (square == null)
                {
                    Map.Entry<TileKey, String> called = squareCalled(name, bases);

                    if (called != null)
                    {
                        seen.put(name, called.getKey());
                        basesSeen.put(name, called.getValue());
                    }

                    continue;
                }

                String own = bases.get(square);

                if (own == null || base == null || own.equals(base) || !name.startsWith(base)) continue;

                leg.set(end, own + name.substring(base.length()));

                changed = true;
            }
        }

        return changed;
    }

    /** Carries the in-use configuration's names to this build's names, in place; returns whether any changed. */
    private boolean carry(List<NamedLeg> legs, Map<String, TileKey> tiles, Map<TileKey, String> bases,
        Map<String, ReducedEdge> rails, Map<String, TileKey> seen, Map<String, String> basesSeen)
    {
        // Every name this build lacks, or gives another square, traced to its square
        Map<String, TileKey> stale = new LinkedHashMap<>();
        Map<String, String> carried = new LinkedHashMap<>();

        for (NamedLeg leg : legs)
        {
            for (String name : new String[] {leg.get(0), leg.get(1)})
            {
                if (stale.containsKey(name)) continue;

                TileKey square = seen.get(name);
                String base = basesSeen.get(name);

                // Still built on the square it named, by the previous build's memory (written after this carry)
                if (tiles.containsKey(name) && (square == null || square.equals(tiles.get(name)))) continue;

                // Older than this session: the longest own name it is, whole or with a heading
                if (square == null)
                {
                    Map.Entry<TileKey, String> called = squareCalled(name, bases);

                    if (called != null)
                    {
                        square = called.getKey();
                        base = called.getValue();
                    }
                }

                if (square == null || base == null || !bases.containsKey(square) || !name.startsWith(base)) continue;

                stale.put(name, square);

                // The same copy under the square's name now
                String same = bases.get(square) + name.substring(base.length());

                if (square.equals(tiles.get(same))) carried.put(name, same);
            }
        }

        // That copy gone (a square split, or one copy fewer): the one copy every leg through it runs along
        for (Map.Entry<String, TileKey> each : stale.entrySet())
        {
            if (carried.containsKey(each.getKey())) continue;

            String fits = null;
            int fitting = 0;

            for (Map.Entry<String, TileKey> copy : tiles.entrySet())
            {
                if (!copy.getValue().equals(each.getValue())) continue;

                boolean every = true;

                for (NamedLeg leg : legs)
                {
                    String start = leg.get(0);
                    String end = leg.get(1);

                    if (!start.equals(each.getKey()) && !end.equals(each.getKey())) continue;

                    String from = start.equals(each.getKey()) ? copy.getKey() : carried.getOrDefault(start, start);
                    String to = end.equals(each.getKey()) ? copy.getKey() : carried.getOrDefault(end, end);

                    if (!rails.containsKey(from + " -> " + to)) every = false;
                }

                if (every)
                {
                    fits = copy.getKey();
                    fitting++;
                }
            }

            if (fitting == 1) carried.put(each.getKey(), fits);
        }

        boolean changed = false;
        for (NamedLeg leg : legs)
        {
            for (int end = 0; end < 2; end++)
            {
                String now = carried.get(leg.get(end));

                if (now != null)
                {
                    leg.set(end, now);

                    changed = true;
                }
            }
        }

        return joinAlongTheOtherCurve(legs, bases, rails) || changed;
    }

    /** Whether an older name stands for this square, one that is no Point now by the name given to it. */
    private boolean isCalled(TileKey tile, String name, Map<TileKey, String> bases)
    {
        String called = bases.getOrDefault(tile, owner.store.getPointName(tile));
        if (called == null) called = GraphReducer.generatedName(tile);
        return name.equals(called) || name.startsWith(called + " (");
    }

    /** Joins legs by way of an s88 double curve's other curve, which 3.1.7 built as a Point, into the one rail along it (OB-770). */
    private boolean joinAlongTheOtherCurve(List<NamedLeg> legs, Map<TileKey, String> bases, Map<String, ReducedEdge> rails)
    {
        boolean joined = false;
        for (int i = legs.size() - 1; i >= 0; i--)
        {
            NamedLeg first = legs.get(i);
            for (int last = i + 1; !rails.containsKey(first.rail()) && last < legs.size() && legs.get(last).of == first.of
                && !rails.containsKey(legs.get(last).rail()); last++)
            {
                ReducedEdge rail = rails.get(first.get(0) + " -> " + legs.get(last).get(1));
                if (rail == null || rail.getPath().stream().noneMatch(step -> isCalled(step.getTile(), first.get(1), bases))) continue;

                first.set(1, legs.get(last).get(1));
                for (; last > i; last--) first.of.remove(legs.get(last).at);
                joined = true;
                break;
            }
        }
        return joined;
    }

    /** `choicesWhereTrainsStand` as the edit began: the build the crash note goes back to. */
    Map<TileKey, List<Side>> choicesAsTheEditBegan = Collections.emptyMap();

    /** Everything the setup holds, for a caller that may have to put it all back (`restoreSetup`). */
    public JSONObject snapshotSetup()
    {
        return owner.store.snapshotSetup();
    }

    /** Notes the setup now so a dead editing session can be undone (OB-108); true if the note reached the disk. */
    public boolean beginEditSession()
    {
        // Not the names a last edit's Cancel kept (`restoreSetup`)
        forgetTheNamesKept();

        asTheEditBegan = remembered();

        choicesAsTheEditBegan = owner.trains().choicesWhereTrainsStand();

        squareMovedInTheEdit = false;

        // And what the railway changes alone from here, which Cancel keeps (OB-343)
        takenFromTheRailway = new LinkedHashMap<>();

        pausesTakenFromTheRailway = new LinkedHashMap<>();
        return owner.store.editNote().rememberBeforeEdit(owner.store.snapshotSetup());
    }

    /** Whether an editor's edit is open. */
    boolean isUnderWay()
    {
        return takenFromTheRailway != null;
    }

    /** The editing session ended properly, so there is nothing to undo. */
    public boolean endEditSession()
    {
        takenFromTheRailway = null;

        pausesTakenFromTheRailway = null;

        forgetTheNamesKept();
        return owner.store.editNote().forgetBeforeEdit();
    }

    /**
     * What the settings folds took from the railway during an edit, by configuration (JSON null: the railway stopped
     * writing one); null while none is open.  The railway's facts, so Cancel keeps them (OB-343).
     */
    private Map<String, JSONObject> takenFromTheRailway;

    /**
     * The same for paused trains, by train: each one the railway's list gained or lost against the record as built
     * (OB-343).  By name, followed through renames (`followALocomotiveName`).
     */
    private Map<String, Map<String, Boolean>> pausesTakenFromTheRailway;

    /**
     * Follows a locomotive's rename or deletion (`to` null) into the trains the folds noted (OB-343), or it would come
     * out paused after Cancel.
     */
    public void followALocomotiveName(String from, String to)
    {
        if (pausesTakenFromTheRailway == null || from == null) return;

        for (Map<String, Boolean> pauses : pausesTakenFromTheRailway.values())
        {
            Boolean paused = pauses.remove(from);

            if (paused != null && to != null) pauses.put(to, paused);
        }
    }

    /**
     * Notes the pause of each of these trains that `asBuilt` does not hold: a card's, no fold has noted it, and the door
     * about to write the train would lose it from what Cancel keeps (OB-346).  Nothing while no edit is open.
     */
    public void noteTheCardsPausesADoorOvertakes(Collection<Locomotive> trains, String configurationName,
        JSONObject asBuilt)
    {
        if (pausesTakenFromTheRailway == null || configurationName == null || asBuilt == null) return;

        Set<String> held = namesIn(asBuilt.opt(Layout.PAUSED_LOCOMOTIVES));

        for (Locomotive train : trains)
        {
            if (train == null || train.getName() == null || train.isAutonomyPaused() == held.contains(train.getName())) continue;

            pausesTakenFromTheRailway.computeIfAbsent(configurationName, name -> new TreeMap<>())
                .put(train.getName(), train.isAutonomyPaused());
        }
    }

    /** A train's pause or going pressed alone (its card) over one already noted: Cancel keeps the last press (OB-346). */
    public void notePressAlone(Locomotive train)
    {
        if (pausesTakenFromTheRailway == null || train == null || train.getName() == null) return;

        for (Map<String, Boolean> pauses : pausesTakenFromTheRailway.values())
        {
            pauses.replace(train.getName(), train.isAutonomyPaused());
        }
    }

    /**
     * A pause or going saved in Locomotive Settings: the train's, not the open editor's, whose Cancel (OB-655) and crash
     * note keep it.
     */
    public void keepAPressFromOutside(Locomotive train)
    {
        String inUse = owner.store.getActiveConfiguration();

        if (pausesTakenFromTheRailway == null || inUse == null) return;

        boolean paused = train.isAutonomyPaused();
        Set<String> name = Collections.singleton(train.getName()), none = Collections.emptySet();

        pausesTakenFromTheRailway.computeIfAbsent(inUse, configuration -> new TreeMap<>()).put(train.getName(), paused);
        owner.store.editNote().changeSettingsInTheUnfinishedEditNote(inUse,
            globals -> applyPauses(globals, paused ? name : none, paused ? none : name));
    }

    /**
     * Whether the setup now says other than a pause Cancel would keep from the railway: a gesture overtook it, and
     * Cancel has that to discard even where the setup reads as the editor opened it (OB-346).
     */
    public boolean aGestureOvertookTheRailwaysPause()
    {
        if (pausesTakenFromTheRailway == null) return false;

        for (Map.Entry<String, Map<String, Boolean>> pauses : pausesTakenFromTheRailway.entrySet())
        {
            JSONObject configuration = owner.store.getConfiguration(pauses.getKey());

            if (configuration == null) continue;

            JSONObject globals = configuration.optJSONObject("globals");

            Set<String> listed = namesIn(globals == null ? null : globals.opt(Layout.PAUSED_LOCOMOTIVES));

            for (Map.Entry<String, Boolean> pause : pauses.getValue().entrySet())
            {
                if (pause.getValue() != listed.contains(pause.getKey())) return true;
            }
        }

        return false;
    }

    private void forgetTheNamesKept()
    {
        for (Map.Entry<String, TileKey> kept : keptSquares.entrySet())
        {
            squareOfNameSeen.remove(kept.getKey(), kept.getValue());
        }

        for (Map.Entry<String, String> kept : keptBases.entrySet())
        {
            baseOfNameSeen.remove(kept.getKey(), kept.getValue());
        }

        keptSquares.clear();
        keptBases.clear();
    }

    private void putBackWhatTheRailwayChangedAlone()
    {
        if (takenFromTheRailway == null) return;

        for (Map.Entry<String, Map<String, Boolean>> pauses : pausesTakenFromTheRailway.entrySet())
        {
            JSONObject configuration = owner.store.getConfiguration(pauses.getKey());

            if (configuration == null) continue;

            JSONObject globals = AutonomySession.storedGlobals(configuration);

            Set<String> gained = new TreeSet<>();
            Set<String> lost = new TreeSet<>();

            for (Map.Entry<String, Boolean> pause : pauses.getValue().entrySet())
            {
                if (pause.getValue()) gained.add(pause.getKey());
                else lost.add(pause.getKey());
            }

            applyPauses(globals, gained, lost);
        }

        for (Map.Entry<String, JSONObject> taken : takenFromTheRailway.entrySet())
        {
            JSONObject configuration = owner.store.getConfiguration(taken.getKey());

            if (configuration == null) continue;

            JSONObject globals = AutonomySession.storedGlobals(configuration);

            for (String key : taken.getValue().keySet())
            {
                Object value = taken.getValue().get(key);

                if (JSONObject.NULL.equals(value)) globals.remove(key);
                else globals.put(key, copyOfSetting(value));
            }
        }
    }

    /** A pre-edit note of the right shape that still would not read (`unusableEditNote`). */
    private boolean editNoteWouldNotRead;

    /** Whether a pre-edit note on disk could not be used; asked after `revertUnfinishedEdit` returns false. */
    public boolean unusableEditNote()
    {
        return owner.store.editNote().hasUnfinishedEditNote() && (editNoteWouldNotRead || owner.store.editNote().unfinishedEdit() == null);
    }

    /**
     * Puts the setup back to before an editing session that never ended (the process died with the editor open).
     * Called whenever a session is built, never while an editor is open (`TrainControlUI.getAutonomySession`).
     */
    public boolean revertUnfinishedEdit()
    {
        JSONObject was = owner.store.editNote().unfinishedEdit();

        if (was == null) return false;

        // A note that will not read inside (a wrong-typed value) is refused and kept, like one of the wrong shape:
        // letting it throw would leave autonomy unopenable at every start.
        try
        {
            restoreSetup(was);
        }
        catch (RuntimeException noteWillNotRead)
        {
            editNoteWouldNotRead = true;
            return false;
        }

        owner.store.editNote().forgetBeforeEdit();
        return true;
    }

    /** Puts back a whole `snapshotSetup` and writes it out; returns whether it reached the file. */
    public boolean restoreSetup(JSONObject was)
    {
        if (was == null) return true;

        owner.store.restoreSetup(was);

        // What the railway changed alone during the edit stays changed (OB-343)
        putBackWhatTheRailwayChangedAlone();

        // Its legs name the last build's squares, so they are read by the memory as the edit left it, not as it began
        // (OB-345).  Not after a move: that memory's squares are not the restored setup's.
        boolean legsBySquare = asTheEditBegan != null && !squareMovedInTheEdit && aTimetableWasTaken();

        Map<String, TileKey> squaresLeft = legsBySquare ? new HashMap<>(squareOfNameSeen) : null;
        Map<String, String> basesLeft = legsBySquare ? new HashMap<>(baseOfNameSeen) : null;

        // And the carry's memory and the railway's squares as before the first move.  But the names the edit's LAST
        // build gave are kept until the session ends (`keptSquares`, OB-343): the railway's timetable names them, and
        // forgetting them would make the next load drop those legs.
        if (asTheEditBegan != null)
        {
            Map<String, TileKey> lastSquares = squareOfNameNow;
            Map<String, String> lastBases = baseOfNameNow;

            putBack(asTheEditBegan, false);

            forgetTheNamesKept();

            for (Map.Entry<String, TileKey> named : lastSquares.entrySet())
            {
                if (squareOfNameSeen.containsKey(named.getKey())) continue;

                squareOfNameSeen.put(named.getKey(), named.getValue());
                keptSquares.put(named.getKey(), named.getValue());
            }

            for (Map.Entry<String, String> named : lastBases.entrySet())
            {
                if (baseOfNameSeen.containsKey(named.getKey())) continue;

                baseOfNameSeen.put(named.getKey(), named.getValue());
                keptBases.put(named.getKey(), named.getValue());
            }
        }

        asTheEditBegan = null;

        squareMovedInTheEdit = false;

        if (legsBySquare)
        {
            rebuildAndCarryTheLegsTaken(squaresLeft, basesLeft);
        }
        else
        {
            owner.rebuild();
        }

        return owner.saveQuietly();
    }

    /** Whether a fold of this edit took a timetable from the railway. */
    private boolean aTimetableWasTaken()
    {
        if (takenFromTheRailway == null) return false;

        for (JSONObject taken : takenFromTheRailway.values())
        {
            if (taken.has("timetable")) return true;
        }

        return false;
    }

    /** The rebuild of a Cancel, with the legs taken kept from its carry, then carried by the memory given and put back. */
    private void rebuildAndCarryTheLegsTaken(Map<String, TileKey> seen, Map<String, String> basesSeen)
    {
        Map<String, JSONObject> taken = takenFromTheRailway;

        takenFromTheRailway = null;

        try
        {
            owner.rebuild();
        }
        finally
        {
            takenFromTheRailway = taken;
        }

        AutonomyBuilder naming = owner.builder(null);

        for (String configuration : taken.keySet()) carryTheLegsTaken(configuration, naming, seen, basesSeen);

        putBackWhatTheRailwayChangedAlone();
    }

    /** Everything the setup holds about one page, for the diagram editor's undo (restorePage). */
    public Map<String, Object> snapshotPage(String page)
    {
        Map<String, Object> snapshot = owner.store.snapshotPage(page);

        // And what an edit of the page changes outside it (`Remembered`)
        snapshot.put(REMEMBERED, remembered());

        snapshot.put(TURNS, owner.trains().turnsSoFar());
        return snapshot;
    }

    /**
     * Puts a page back as `snapshotPage` found it, but each train turned since keeps its turns, as Cancel does: turned
     * after the rebuild, by the build the page goes back to, and stood so on the railway.
     */
    public void restorePage(String page, Map<String, Object> snapshot)
    {
        if (snapshot == null) return;

        Set<String> turned = owner.trains().turnedSince(snapshot.get(TURNS));

        // Once, however often it is put back
        snapshot.put(TURNS, owner.trains().turnsSoFar());

        owner.store.restorePage(page, snapshot);

        Object remembered = snapshot.get(REMEMBERED);

        if (remembered instanceof Remembered) putBack((Remembered) remembered, true);

        owner.touched();

        Layout running = owner.runningLayout == null ? null : owner.runningLayout.get();

        for (Map.Entry<TileKey, String> placed : owner.placedLocomotives().entrySet())
        {
            TileKey square = placed.getKey();
            Side other = page.equals(square.getPage()) ? owner.trains().theOtherFacing(square, owner.trains().getFacing(square)) : null;

            if (other == null || !turned.remove(placed.getValue())) continue;

            owner.trains().setFacing(square, other);

            owner.trains().moveOntoFacingCopy(running, placed.getValue(), square, other);
        }
    }

    /**
     * Takes the railway's paused trains into the setup's list by train (OB-343); `wholesale` (no record) takes the
     * railway's list as it is.
     */
    void takePausesByTrain(String configurationName, JSONObject globals, Object recorded, Object value,
        boolean wholesale)
    {
        Set<String> before = namesIn(recorded);
        Set<String> after = namesIn(value);

        Set<String> gained = new TreeSet<>(after);
        Set<String> lost = new TreeSet<>(before);

        gained.removeAll(before);
        lost.removeAll(after);

        if (wholesale) putPausedNames(globals, after);
        else applyPauses(globals, gained, lost);

        if (pausesTakenFromTheRailway == null) return;

        Map<String, Boolean> pauses = pausesTakenFromTheRailway.get(configurationName);

        if (pauses == null)
        {
            pauses = new TreeMap<>();

            pausesTakenFromTheRailway.put(configurationName, pauses);
        }

        for (String name : gained) pauses.put(name, Boolean.TRUE);

        for (String name : lost) pauses.put(name, Boolean.FALSE);
    }

    private static void applyPauses(JSONObject globals, Set<String> gained, Set<String> lost)
    {
        Set<String> names = namesIn(globals.opt(Layout.PAUSED_LOCOMOTIVES));

        names.addAll(gained);
        names.removeAll(lost);

        putPausedNames(globals, names);
    }

    /** The setup's list of the paused, as the railway writes it: sorted, and not at all while it names nobody. */
    private static void putPausedNames(JSONObject globals, Set<String> names)
    {
        if (names.isEmpty()) globals.remove(Layout.PAUSED_LOCOMOTIVES);
        else globals.put(Layout.PAUSED_LOCOMOTIVES, new JSONArray(names));
    }

    /** Notes a setting a fold took during an edit session; JSON null where the railway stopped writing it. */
    void takenFromTheRailway(String configurationName, String key, Object value)
    {
        if (takenFromTheRailway == null) return;

        value = copyOfSetting(value);

        JSONObject taken = takenFromTheRailway.get(configurationName);

        if (taken == null)
        {
            taken = new JSONObject();

            takenFromTheRailway.put(configurationName, taken);
        }

        taken.put(key, value);
    }

    /** The names in a list of trains as the setup keeps it, sorted; none for anything else. */
    private static Set<String> namesIn(Object list)
    {
        Set<String> names = new TreeSet<>();

        if (list instanceof JSONArray)
        {
            for (Object name : (JSONArray) list)
            {
                if (name instanceof String) names.add((String) name);
            }
        }

        return names;
    }

    /** A setting's value as a copy, so the record never shares an array with the setup. */
    static Object copyOfSetting(Object value)
    {
        if (value instanceof JSONObject) return new JSONObject(value.toString());

        if (value instanceof JSONArray) return new JSONArray(value.toString());
        return value;
    }
}
