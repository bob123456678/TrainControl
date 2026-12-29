package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import java.awt.EventQueue;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.traincontrol.automationui.TileGraph.Landing;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.Run;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;
import org.json.JSONArray;
import org.json.JSONObject;

/** A session's findings: the check, the findings it keeps across events, and the inspections of the built setup. */
public final class SetupChecks
{
    private final AutonomySession owner;

    SetupChecks(AutonomySession owner)
    {
        this.owner = owner;
    }

    /**
     * Whether a square is track that reaches no station, however its switches lie: its directions are not drawn and it
     * is grayed (OB-353).  False everywhere while the setup has no station at all.
     */
    public boolean reachesNoStation(TileKey tile)
    {
        return tile != null && owner.stationless.contains(tile);
    }

    /** Track with no station, by piece; none while no square is a station, so a new setup is not gray. */
    Set<TileKey> squaresNoStationReaches(TileGraph built)
    {
        Map<TileKey, Set<TileKey>> joined = new LinkedHashMap<>();

        boolean anyStation = false;

        for (TileKey tile : built.getTiles().keySet())
        {
            Map<RouteId, Route> roads = built.getRoutes(tile);

            if (roads.isEmpty()) continue;

            anyStation |= owner.store.isStation(tile);

            Set<Side> sides = new LinkedHashSet<>();

            for (Route road : roads.values())
            {
                sides.add(road.getA());
                sides.add(road.getB());
            }

            // A link's way through, to its partner, is the side no grid square has
            sides.add(null);

            for (Side side : sides)
            {
                Landing landing = built.landing(tile, side);

                if (landing == null || landing.getTile().equals(tile)) continue;

                joined.computeIfAbsent(tile, k -> new LinkedHashSet<>()).add(landing.getTile());
                joined.computeIfAbsent(landing.getTile(), k -> new LinkedHashSet<>()).add(tile);
            }

            joined.computeIfAbsent(tile, k -> new LinkedHashSet<>());
        }

        if (!anyStation) return Collections.emptySet();

        Set<TileKey> out = new HashSet<>();
        Set<TileKey> seen = new HashSet<>();

        for (TileKey start : joined.keySet())
        {
            if (!seen.add(start)) continue;

            List<TileKey> piece = new ArrayList<>();
            ArrayDeque<TileKey> next = new ArrayDeque<>();

            next.add(start);

            boolean station = false;

            while (!next.isEmpty())
            {
                TileKey at = next.poll();

                piece.add(at);

                station |= owner.store.isStation(at);

                for (TileKey beside : joined.getOrDefault(at, Collections.<TileKey>emptySet()))
                {
                    if (seen.add(beside)) next.add(beside);
                }
            }

            if (!station) out.addAll(piece);
        }

        return Collections.unmodifiableSet(out);
    }

    /**
     * Squares with an arrival copy a train can be sent to and never leave, read off the graph as built (square-level
     * checks pass while one copy is stuck).  Maps each to the copy at fault.
     */
    public Map<TileKey, String> destinationCopiesWithNoWayOut()
    {
        return badCopies(true, builtForInspection(), null);
    }

    /** The same, over a graph somebody has already built (a null `built` or `byName` is built or asked for here). */
    Map<TileKey, String> destinationCopiesWithNoWayOut(JSONObject built,
        Map<String, TileKey> byName)
    {
        return badCopies(true, built, byName);
    }

    /**
     * The same for a copy nothing can reach: a train left there by hand is one Return Home never moves, so on a through
     * route it blocks everything behind it.
     */
    public Map<TileKey, String> destinationCopiesWithNoWayIn()
    {
        return badCopies(false, builtForInspection(), null);
    }

    /** The same, over a graph somebody has already built (a null `built` or `byName` is built or asked for here). */
    Map<TileKey, String> destinationCopiesWithNoWayIn(JSONObject built,
        Map<String, TileKey> byName)
    {
        return badCopies(false, built, byName);
    }

    /** Reads the built configuration for destination copies with no way out (`wantNoWayOut`) or none in. */
    private Map<TileKey, String> badCopies(boolean wantNoWayOut,
        JSONObject built, Map<String, TileKey> named)
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        if (owner.reducer == null) return out;

        if (built == null || !built.has("points") || !built.has("edges")) return out;

        Set<String> stations = new HashSet<>();

        JSONArray points = built.getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            JSONObject p = points.getJSONObject(i);

            if (p.optBoolean("station", false)) stations.add(p.getString("name"));
        }

        Set<String> hasOut = new HashSet<>();
        Set<String> hasIn = new HashSet<>();

        JSONArray edges = built.getJSONArray("edges");

        for (int i = 0; i < edges.length(); i++)
        {
            JSONObject e = edges.getJSONObject(i);

            hasOut.add(e.getString("start"));
            hasIn.add(e.getString("end"));
        }

        // The builder's own mapping: a copy name taken apart finds nothing on an unnamed square.
        Map<String, TileKey> byName = named != null ? named : owner.builder(null).tilesByName();

        Set<String> good = wantNoWayOut ? hasOut : hasIn;

        for (String copy : stations)
        {
            if (good.contains(copy)) continue;

            TileKey tile = byName.get(copy);

            if (tile == null || out.containsKey(tile)) continue;

            // Only where the square is otherwise healthy: an all-stuck square is the square-level checks' to report.
            if (!hasAHealthySibling(copy, tile, good, stations, byName)) continue;

            out.put(tile, copy);
        }

        return out;
    }

    /**
     * Stations whose arrival copy has no outgoing edge, for arrivals a train can make (OB-361), with the sides those
     * arrivals come in by (OB-201).  Empty when the setup will not build.
     */
    private Map<TileKey, Set<Side>> tilesWithATrappedArrival(JSONObject built,
        Map<String, TileKey> named, Map<String, Side> arrivals)
    {
        Map<TileKey, Set<Side>> out = new LinkedHashMap<>();

        if (built == null || !built.has("points") || !built.has("edges")) return out;

        Set<String> hasOut = new HashSet<>();

        JSONArray edges = built.getJSONArray("edges");

        for (int i = 0; i < edges.length(); i++)
        {
            hasOut.add(edges.getJSONObject(i).getString("start"));
        }

        Map<String, TileKey> byName = named != null ? named : owner.builder(null).tilesByName();

        JSONArray points = built.getJSONArray("points");

        Set<String> reached = copiesATrainReaches(built);

        for (int i = 0; i < points.length(); i++)
        {
            String name = points.getJSONObject(i).getString("name");

            if (hasOut.contains(name)) continue;

            TileKey tile = byName.get(name);

            if (tile == null) continue;

            // Not a plain point, nor an arrival no train makes (OB-361)
            if (!owner.store.isStation(tile) || !reached.contains(name)) continue;

            // Turning is the way out of a square trains may turn at.
            if (owner.stations().isTurnAround(tile)) continue;

            // A square never split has no arrival to trap: with no way out it is a dead end.
            if (owner.stations().arrivalSides(tile).isEmpty()) continue;

            Side side = arrivals == null ? null : arrivals.get(name);

            // A barred side is no trap: closing it is advice the finding gives, and must silence it.
            if (side != null && owner.stations().getBarredArrivals(tile).contains(side)) continue;

            Set<Side> sides = out.computeIfAbsent(tile, k -> new LinkedHashSet<Side>());

            if (side != null) sides.add(side);
        }

        // A copy with no side named takes the square's ways in
        for (Map.Entry<TileKey, Set<Side>> square : out.entrySet())
        {
            if (square.getValue().isEmpty()) square.getValue().addAll(owner.stations().arrivalSides(square.getKey()));
        }

        return out;
    }

    /** The copies a train can arrive at on the built railway, walking on from stations and standing trains (OB-361). */
    private static Set<String> copiesATrainReaches(JSONObject built)
    {
        Map<String, List<String>> onward = new HashMap<>();

        JSONArray edges = built.getJSONArray("edges");

        for (int i = 0; i < edges.length(); i++)
        {
            JSONObject edge = edges.getJSONObject(i);

            onward.computeIfAbsent(edge.getString("start"), k -> new ArrayList<String>()).add(edge.getString("end"));
        }

        Set<String> reached = new HashSet<>();
        Set<String> seen = new HashSet<>();
        Deque<String> toVisit = new ArrayDeque<>();

        JSONArray points = built.getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            JSONObject point = points.getJSONObject(i);

            boolean standing = point.has(AutonomyBuilder.LOCOMOTIVE);

            if (standing) reached.add(point.getString("name"));

            if ((standing || point.optBoolean("station", false)) && seen.add(point.getString("name")))
            {
                toVisit.add(point.getString("name"));
            }
        }

        while (!toVisit.isEmpty())
        {
            List<String> next = onward.get(toVisit.poll());

            if (next == null) continue;

            for (String copy : next)
            {
                reached.add(copy);

                if (seen.add(copy)) toVisit.add(copy);
            }
        }

        return reached;
    }

    /** The trapped squares whose trapped sides the arrivals menu can close (`arrivalsCanBeClosed`). */
    private Set<TileKey> arrivalsClosableAt(Map<TileKey, Set<Side>> trapped)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (Map.Entry<TileKey, Set<Side>> square : trapped.entrySet())
        {
            if (arrivalsCanBeClosed(square.getKey(), square.getValue())) out.add(square.getKey());
        }

        return out;
    }

    /**
     * Whether the arrivals menu can close these sides too: a station with more than one way in keeps one open.  The
     * menu's rule, asked by the trapped-arrival finding too, so its advice is advice the menu takes.
     */
    public boolean arrivalsCanBeClosed(TileKey tile, Collection<Side> sides)
    {
        if (!owner.store.isStation(tile)) return false;

        List<Side> ways = owner.stations().arrivalSides(tile);

        Set<Side> closed = new LinkedHashSet<>(owner.stations().getBarredArrivals(tile));

        closed.addAll(sides);
        closed.retainAll(ways);

        return ways.size() > 1 && closed.size() < ways.size();
    }

    /**
     * The termini a train that cannot reverse can be backed into: reached after an odd number of turns.  A train rested
     * on a terminus sets off turned, and each reversing point turns it again (MT-245); never through a terminus or a
     * square out of service, never straight back from a reversing point (a stub).  Null with no build to walk.
     */
    public static Set<TileKey> berthsATrainCanBackInto(JSONObject built,
        Map<String, TileKey> tiles)
    {
        if (built == null || tiles == null) return null;

        JSONArray points = built.optJSONArray("points");
        JSONArray edges = built.optJSONArray("edges");

        if (points == null || edges == null) return null;

        Map<String, JSONObject> byName = new LinkedHashMap<>();

        for (int i = 0; i < points.length(); i++)
        {
            JSONObject point = points.optJSONObject(i);

            if (point != null && point.has("name")) byName.put(point.getString("name"), point);
        }

        Map<String, List<String>> onwards = new HashMap<>();

        for (int i = 0; i < edges.length(); i++)
        {
            JSONObject edge = edges.optJSONObject(i);

            if (edge == null) continue;

            onwards.computeIfAbsent(edge.optString("start"), k -> new ArrayList<>()).add(edge.optString("end"));
        }

        Set<TileKey> out = new LinkedHashSet<>();

        for (JSONObject start : byName.values())
        {
            if (!start.optBoolean("active", true)) continue;

            String from = start.getString("name");

            TileKey setOffFrom = tiles.get(from);

            boolean turned = start.optBoolean("terminus", false);

            // each state: where, turned an odd number of times, and the square before it
            Set<String> seen = new HashSet<>();
            Deque<Object[]> queue = new ArrayDeque<>();

            queue.add(new Object[] {from, turned, null});
            seen.add(from + "|" + turned + "|null");

            while (!queue.isEmpty())
            {
                Object[] at = queue.poll();

                String here = (String) at[0];
                boolean odd = (Boolean) at[1];
                TileKey before = (TileKey) at[2];

                boolean turnsHere = byName.get(here).optBoolean("reversing", false);

                for (String name : onwards.getOrDefault(here, Collections.emptyList()))
                {
                    JSONObject next = byName.get(name);

                    if (next == null || !next.optBoolean("active", true)) continue;

                    TileKey square = tiles.get(name);

                    // Not straight back from a reversing point: a stub
                    if (turnsHere && before != null && before.equals(square)) continue;

                    if (next.optBoolean("terminus", false))
                    {
                        if (odd && square != null && !square.equals(setOffFrom)) out.add(square);

                        continue;
                    }

                    boolean onwardOdd = odd ^ next.optBoolean("reversing", false);

                    String key = name + "|" + onwardOdd + "|" + tiles.get(here);

                    if (seen.add(key)) queue.add(new Object[] {name, onwardOdd, tiles.get(here)});
                }
            }
        }

        return out;
    }

    /**
     * The built graph as JSON for the copy checks, or null when the setup will not build (its louder problems are
     * reported already).
     */
    JSONObject builtForInspection()
    {
        try
        {
            return new JSONObject(owner.buildConfigurationForInspection());
        }
        catch (RuntimeException malformed)
        {
            return null;
        }
    }

    /**
     * Station copies a train can leave but from which it reaches no other station square (its own turning twin does not
     * count).  Copies with no way out at all are left to the check above.  Empty when the setup will not build.
     */
    public Map<TileKey, String> destinationCopiesReachingNoStation()
    {
        return destinationCopiesReachingNoStation(builtForInspection(), null);
    }

    /** The same, over a graph somebody has already built (a null `built` or `named` is built or asked for here). */
    Map<TileKey, String> destinationCopiesReachingNoStation(JSONObject built,
        Map<String, TileKey> named)
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        if (owner.reducer == null) return out;

        if (built == null || !built.has("points") || !built.has("edges")) return out;

        Map<String, TileKey> byName = named != null ? named : owner.builder(null).tilesByName();

        BuiltReach reach = BuiltReach.of(built, byName);

        Set<String> stations = new HashSet<>();

        JSONArray points = built.getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            String copy = points.getJSONObject(i).getString("name");

            if (reach.isStation(copy)) stations.add(copy);
        }

        for (String copy : stations)
        {
            if (!reach.leaves(copy)) continue;

            TileKey here = byName.get(copy);

            if (here == null || out.containsKey(here)) continue;

            // Not stopped by a square out of service: this finding is a WARNING, and a closure is the operator's to make
            // and undo.
            if (reach.reachesAStation(copy)) continue;

            // Only where a sibling copy does get somewhere (`badCopies`).
            boolean healthySquare = false;

            for (String sibling : stations)
            {
                if (sibling.equals(copy) || !here.equals(byName.get(sibling))) continue;

                if (reach.leaves(sibling) && reach.reachesAStation(sibling))
                {
                    healthySquare = true;
                    break;
                }
            }

            if (healthySquare) out.put(here, copy);
        }

        return out;
    }

    /**
     * Each square to the other stations a train there can be sent to, off the build (`BuiltReach.bySquare`): the one
     * answer every reachability finding reads.  Null where the setup does not build.
     */
    Map<TileKey, Set<TileKey>> reachForInspection(JSONObject built, Map<String, TileKey> named)
    {
        if (owner.reducer == null || built == null) return null;

        BuiltReach reach = BuiltReach.of(built, named != null ? named : owner.builder(null).tilesByName());

        return reach == null ? null : reach.bySquare();
    }

    /**
     * For the editor's path test: each split square to the arrival sides of the copies the findings start a train from
     * there (`BuiltReach.startsOf`).  A square left out, or every square when the setup does not build, faces every
     * way.
     */
    public Map<TileKey, Set<Side>> startingArrivals()
    {
        Map<TileKey, Set<Side>> out = new LinkedHashMap<>();

        JSONObject built = owner.reducer == null ? null : builtForInspection();

        if (built == null) return out;

        AutonomyBuilder named = owner.builder(null);

        BuiltReach reach = BuiltReach.of(built, named.tilesByName());

        if (reach == null) return out;

        Map<String, Side> arrivals = named.arrivalByName();

        for (TileKey square : owner.reducer.getPoints().keySet())
        {
            // One copy, or one per way out that together face every way
            if (named.arrivalSidesOf(square).isEmpty()) continue;

            Set<Side> sides = new LinkedHashSet<>();

            for (String copy : reach.startsOf(square)) sides.add(arrivals.get(copy));

            if (!sides.isEmpty() && !sides.contains(null)) out.put(square, sides);
        }

        return out;
    }

    /** Whether another copy of the square is in `good` (copies with a way out, or in). */
    private boolean hasAHealthySibling(String copy, TileKey tile, Set<String> good,
        Set<String> stations, Map<String, TileKey> byName)
    {
        for (String sibling : stations)
        {
            if (sibling.equals(copy)) continue;

            if (tile.equals(byName.get(sibling)) && good.contains(sibling)) return true;
        }

        return false;
    }

    /**
     * Pairs of s88 squares joined with no track square between them, a link's or tunnel's jump counting as none
     * (OB-472): the join between them has no square to carry a direction.
     */
    private List<List<TileKey>> sensorSquaresTouching()
    {
        List<List<TileKey>> out = new ArrayList<>();

        Set<TileKey> done = new HashSet<>();

        for (TileKey sensor : sensorSquaresInReadingOrder())
        {
            done.add(sensor);

            Set<TileKey> beside = new LinkedHashSet<>();

            for (Route road : owner.directions().getRoutes(sensor).values())
            {
                for (Side side : new Side[] {road.getA(), road.getB()}) beside.add(squareBeyond(sensor, side));
            }

            for (TileKey other : beside)
            {
                if (owner.stations().isSensorSquare(other) && !done.contains(other)) out.add(Arrays.asList(sensor, other));
            }
        }

        return out;
    }

    /** The square leaving by a side lands on, through a link's or tunnel's jump where it lands on one; or null. */
    private TileKey squareBeyond(TileKey tile, Side side)
    {
        Landing next = owner.graph.landing(tile, side);

        if (next == null) return null;

        if (!TilePorts.hasPortal(owner.graph.getTiles().get(next.getTile()).getType())) return next.getTile();

        Landing jump = owner.directions().isDisabledLink(next.getTile()) ? null : owner.graph.landing(next.getTile(), null);

        if (jump == null || owner.directions().isDisabledLink(jump.getTile()) || owner.directions().getRoutes(jump.getTile()).isEmpty()) return null;

        Landing out = owner.graph.landing(jump.getTile(), owner.directions().getRoutes(jump.getTile()).values().iterator().next().getA());

        return out == null ? null : out.getTile();
    }

    private List<TileKey> sensorSquaresInReadingOrder()
    {
        List<TileKey> sensors = owner.graph == null ? new ArrayList<>() : owner.graph.getFeedbackTiles();

        sensors.sort(Comparator.comparing(TileKey::getPage).thenComparingInt(TileKey::getY)
            .thenComparingInt(TileKey::getX));

        return sensors;
    }

    /**
     * Whether every train arriving here must turn around (OB-123), so "may change direction here" offers no choice.
     * Departures as `departureSides` gathers them, as the trapped-arrival check does.
     */
    private boolean everyArrivalMustTurn(TileGraph graph, GraphReducer reducer, TileKey tile)
    {
        Set<Side> departures = new LinkedHashSet<>();

        for (GraphReducer.ReducedEdge edge : reducer.getEdges())
        {
            if (edge.getStart().equals(tile) && edge.getExitSide() != null) departures.add(edge.getExitSide());
        }

        Collection<Side> arrivals = owner.stations().arrivalSides(tile);

        // Nothing arrives: the unreachable-square checks' business.
        if (arrivals.isEmpty()) return false;

        for (Side arrival : arrivals)
        {
            Set<Side> onwards = new LinkedHashSet<>();

            for (TileGraph.Exit exit : graph.exits(tile, arrival))
            {
                if (exit.getSide() != null && departures.contains(exit.getSide())) onwards.add(exit.getSide());
            }

            onwards.remove(arrival);

            if (!onwards.isEmpty()) return false;
        }

        return true;
    }

    /** What the check read for the kept findings, kept across events until it changes (OB-459). */
    private List<Object> findingsKey;

    /** The kept findings; copied out, so each caller's list is its own. */
    private List<AutonomyChecks.Finding> findingsKept;

    /** Everything check() and its callees read that can change; a new input to the check belongs here too. */
    private List<Object> whatTheCheckReads()
    {
        List<Object> key = new ArrayList<>();

        // Only `rebuild` replaces the graph and the reduction; point-property doors derive the index anew too
        key.add(new Same(owner.graph));
        key.add(new Same(owner.stationIndex));
        key.add(owner.store.snapshotSetup().toString());
        key.add(owner.pagesStale);
        key.add(I18n.getLocale());

        // The railway is read only through `railwayTrains`
        StringBuilder trains = new StringBuilder();
        Map<String, Object[]> railway = owner.railwayTrains();

        for (Map.Entry<String, Object[]> train : railway.entrySet())
        {
            trains.append(train.getKey()).append(Arrays.deepToString(train.getValue())).append('\n');
        }

        // Placed trains a railway train hides still count for `modelsAnyLength`
        Set<String> named = new LinkedHashSet<>(railway.keySet());

        named.addAll(owner.placedLocomotives().values());

        named.remove(null);

        for (String train : owner.trainLengths == null ? Collections.<String>emptySet() : named)
        {
            trains.append(train).append('=').append(owner.trainLengths.apply(train)).append('\n');
        }

        key.add(trains.toString());

        StringBuilder squares = new StringBuilder();

        for (LayoutDiagram page : owner.pages)
        {
            squares.append(page.getName()).append('\n');

            for (LayoutDiagramComponent square : page.getAll())
            {
                squares.append(square.getX()).append(',').append(square.getY()).append(' ').append(square.getType())
                    .append(' ').append(square.getOrientation()).append(' ').append(square.getState()).append(' ')
                    .append(square.getRawAddress()).append(' ').append(square.getLabel()).append(' ')
                    .append(square.getAccessory() == null ? null : square.getAccessory().getName()).append('\n');
            }
        }

        key.add(squares.toString());

        return key;
    }

    /** An object in a key by identity: the same one, not an equal one. */
    private static final class Same
    {
        private final Object what;

        Same(Object what)
        {
            this.what = what;
        }

        @Override
        public boolean equals(Object other)
        {
            return other instanceof Same && ((Same) other).what == what;
        }

        @Override
        public int hashCode()
        {
            return System.identityHashCode(what);
        }
    }

    /** Everything wrong or worth knowing about the setup as it stands. */
    public List<AutonomyChecks.Finding> check()
    {
        if (!EventQueue.isDispatchThread() || owner.graph == null || owner.reducer == null) return checkAfresh();

        List<Object> key = whatTheCheckReads();

        if (!key.equals(findingsKey))
        {
            findingsKept = checkAfresh();
            findingsKey = key;
        }

        return new ArrayList<>(findingsKept);
    }

    /** The check itself, every time: the findings, most severe first. */
    private List<AutonomyChecks.Finding> checkAfresh()
    {
        List<AutonomyChecks.Finding> found = new ArrayList<>();

        // A panel asks in its constructor, before open(); an empty list reads better than a throw.
        if (owner.graph == null || owner.reducer == null) return found;

        GraphReducer reducer = owner.reducer;

        // The terminus flag lives in the configuration, so the checks are told it
        Set<TileKey> termini = new LinkedHashSet<>();

        for (TileKey tile : owner.reducer.getPoints().keySet())
        {
            if (owner.store.isStation(tile) && Boolean.TRUE.equals(owner.stations().getPointProperty(tile, "terminus"))) termini.add(tile);
        }

        // "May turn around here" where no arriving train could do anything else (OB-123), judged per ARRIVAL against
        // the build's own sides: it tests for two outgoing paths, not two incoming.
        Set<TileKey> pointless = new LinkedHashSet<>();

        for (TileKey tile : owner.reducer.getPoints().keySet())
        {
            if (!owner.stations().isTurnAround(tile) || owner.stations().isMustTurnAround(tile)) continue;

            if (everyArrivalMustTurn(owner.graph, owner.reducer, tile)) pointless.add(tile);
        }

        // Built once: the checks ask the build rather than derive a second answer.  With an ERROR there is no build,
        // and those checks reason about the diagram.
        JSONObject inspected = builtForInspection();

        Map<String, TileKey> namesForInspection = inspected == null ? null : owner.builder(null).tilesByName();

        SetupGuards.GuardNotices guards = owner.guards().guardNotices(inspected, namesForInspection);

        // and each copy's arrival side, which names a trapped arrival (OB-201)
        Map<String, Side> arrivalsForInspection = inspected == null ? null : owner.builder(null).arrivalByName();

        // Squares a train can reach and then not leave, off the built graph
        Map<TileKey, Set<Side>> trapped = tilesWithATrappedArrival(inspected, namesForInspection, arrivalsForInspection);

        // Captions sitting over the user's own text, which the grid hides (MT-017)
        Map<TileKey, TileKey> covered = new LinkedHashMap<>();

        for (Map.Entry<TileKey, TileKey> caption : owner.store.getCaptions().entrySet())
        {
            // Not one kept for a non-station: it is not drawn
            if (caption.getValue() == null || !owner.store.isStation(caption.getValue())) continue;

            LayoutDiagram page = owner.pageOf(caption.getKey());

            if (page == null) continue;

            LayoutDiagramComponent component =
                page.getComponent(caption.getKey().getX(), caption.getKey().getY());

            if (component == null || component.getLabel() == null) continue;

            if (!component.getLabel().trim().isEmpty()) covered.put(caption.getKey(), caption.getValue());
        }

        Set<TileKey> givenNoRoom = new LinkedHashSet<>();

        Map<TileKey, int[]> runIns = owner.lengths().runInFigures(givenNoRoom, inspected, namesForInspection);

        // Where trains can get to, off the same build, red arrows (OB-120) and shut squares included
        Map<TileKey, Set<TileKey>> reach = reachForInspection(inspected, namesForInspection);

        Set<TileKey> mustTurn = owner.stations().mandatoryTurnTiles();

        // Stations never chosen, so a pocket of only those still leads nowhere
        Set<TileKey> neverChosen = owner.stations().stationsAutonomyWillNotChoose();

        // In this order: findings of one severity are listed as they are added
        found.addAll(AutonomyChecks.checkFacings(reducer, owner.guards().facingsThatCannotBeHeld()));
        found.addAll(AutonomyChecks.checkDuplicateLocomotives(owner.placedLocomotives()));
        // The length rule's two halves (FR-046), and their disagreements
        found.addAll(AutonomyChecks.checkLengths(reducer, owner.lengths().placedTrainsWithoutLength(),
            owner.lengths().stationsWithoutMaxLength(), runIns, givenNoRoom,
            owner.lengths().stationsWithAHalfMeasuredApproach(), neverChosen));
        found.addAll(AutonomyChecks.checkRepeatedSensorPages(repeatedSensorPages()));
        found.addAll(AutonomyChecks.checkTermini(reducer, owner.lengths().terminiWithTwoWaysIn()));
        found.addAll(AutonomyChecks.checkArrivalsLeft(reducer, owner.directions().shutStations()));
        found.addAll(AutonomyChecks.checkProblems(owner.graph.getProblems()));
        found.addAll(AutonomyChecks.checkProblems(reducer.getProblems()));
        found.addAll(AutonomyChecks.checkNames(reducer));
        found.addAll(AutonomyChecks.checkTurning(reducer, pointless));
        found.addAll(AutonomyChecks.checkReversingGoesSomewhere(reducer, owner.stations().mayTurnTiles(), mustTurn,
            reach, neverChosen));
        found.addAll(AutonomyChecks.checkTrappedArrivals(trapped, arrivalsClosableAt(trapped)));
        found.addAll(AutonomyChecks.checkCoveredCaptions(reducer, covered));
        found.addAll(AutonomyChecks.checkStations(reducer, termini, mustTurn, owner.guards().shutTiles(), reach));
        found.addAll(AutonomyChecks.checkStationLabels(reducer, owner.captions().getLabelledStationTiles()));
        found.addAll(AutonomyChecks.checkIsolatedPoints(reducer));
        found.addAll(AutonomyChecks.checkClosedRuns(owner.graph));
        found.addAll(AutonomyChecks.checkHomesThatNeedReversing(reducer, owner.trains().homeTiles(), mustTurn,
            neverChosen, berthsATrainCanBackInto(inspected, namesForInspection)));
        found.addAll(AutonomyChecks.checkReversalsWithoutLength(reducer, owner.lengths().reversalsWithoutLength()));
        // Per-copy checks, all off one build: three builds per right-click would be too slow
        found.addAll(AutonomyChecks.checkBadCopies(destinationCopiesWithNoWayOut(inspected, namesForInspection),
            AutonomyChecks.COPY_NO_WAY_OUT));
        found.addAll(AutonomyChecks.checkBadCopies(destinationCopiesWithNoWayIn(inspected, namesForInspection),
            AutonomyChecks.COPY_NO_WAY_IN));
        found.addAll(AutonomyChecks.checkBadCopies(destinationCopiesReachingNoStation(inspected, namesForInspection),
            AutonomyChecks.COPY_REACHES_NOTHING));
        found.addAll(AutonomyChecks.checkProtectingSignals(reducer, owner.guards().signalsThatAreGone()));
        found.addAll(AutonomyChecks.checkStationsWithoutSignals(reducer, owner.guards().stationsWithNoSignal()));
        found.addAll(AutonomyChecks.checkGuards(owner.guards().guardsOnBothLists(), AutonomyChecks.GUARD_IS_BOTH,
            AutonomyChecks.Severity.WARNING));
        found.addAll(AutonomyChecks.checkGuards(guards.entryOffTheWayIn, AutonomyChecks.GUARD_OFF_THE_WAY_IN,
            AutonomyChecks.Severity.NOTICE));
        found.addAll(AutonomyChecks.checkGuards(guards.exitOnNoRoute, AutonomyChecks.EXIT_GUARD_OFF_THE_WAY,
            AutonomyChecks.Severity.NOTICE));
        found.addAll(AutonomyChecks.checkGuards(guards.exitCrossed, AutonomyChecks.EXIT_GUARD_CROSSED,
            AutonomyChecks.Severity.NOTICE));
        found.addAll(AutonomyChecks.checkGuards(guards.exitOnTheWayIn, AutonomyChecks.EXIT_GUARD_ON_THE_WAY_IN,
            AutonomyChecks.Severity.NOTICE));
        found.addAll(AutonomyChecks.checkRestrictions(restrictionsToList()));
        found.addAll(owner.guards().guardsNotOnTheDiagram());

        // Said, not refused
        found.addAll(AutonomyChecks.checkTrainsFacingTrackTowardsThem(reducer, trainsFacingTrackTowardsThem()));

        Set<TileKey> endsOfLines = stationsAtTheEndOfALine();

        found.addAll(AutonomyChecks.checkStationsAtTheEndOfALine(reducer, endsOfLines));
        found.addAll(AutonomyChecks.checkTrainsThatCannotTurn(trainsThatCannotTurn()));
        found.addAll(AutonomyChecks.checkStationsNamedTwice(stationsShownMoreThanOnce()));
        found.addAll(AutonomyChecks.checkRunsPointingOppositeWays(runsPointingOppositeWays()));
        found.addAll(AutonomyChecks.checkSensorAddressesShared(sensorAddressesSharedByPlaces()));
        found.addAll(AutonomyChecks.checkSensorsTouching(sensorSquaresTouching(), owner.stations()::describeTile));

        // One finding for a station at the end of a line: "may" would draw a notice saying "must", and its error
        // already says no train sent there can leave
        found.removeIf(finding -> (AutonomyChecks.isArrivalTrapped(finding.getMessageKey())
            || AutonomyChecks.STATION_REACHES_NOTHING.equals(finding.getMessageKey())
            || AutonomyChecks.TERMINUS_STRANDED.equals(finding.getMessageKey()))
            && endsOfLines.contains(finding.getTile()));

        AutonomyChecks.bySeverity(found);

        return found;
    }

    /** Stations' trains a side lets stop, not run through, that cannot turn there (FR-260). */
    private Map<TileKey, String> trainsThatCannotTurn()
    {
        Map<TileKey, String> out = new LinkedHashMap<>();
        for (TileKey tile : owner.reducer == null ? Collections.<TileKey>emptySet() : owner.reducer.getPoints().keySet())
        {
            if (!owner.stations().hasTrainsBySide(tile) || !owner.store.isStation(tile) || owner.stations().isMustTurnAround(tile)) continue;
            boolean mayTurn = owner.stations().isTurnAround(tile);
            Set<String> names = new TreeSet<>();
            for (Side side : owner.getStationIndex().arrivalSidesAt(tile))
            {
                if (owner.stations().getBarredArrivals(tile).contains(side)
                    || owner.stations().getWhichTrains(tile, side, false) != AutonomySession.WhichTrains.WHITELIST) continue;
                AutonomySession.WhichTrains through = owner.stations().getWhichTrains(tile, side, true);
                List<String> listed = owner.stations().getTrainList(tile, side, true);
                for (String name : owner.stations().getTrainList(tile, side, false))
                {
                    Locomotive loc = owner.locomotives == null ? null : owner.locomotives.apply(name);
                    if ((!mayTurn || loc != null && !loc.isReversible()) && through != AutonomySession.WhichTrains.ALL
                        && listed.contains(name) == (through == AutonomySession.WhichTrains.BLACKLIST))
                    {
                        names.add(name);
                    }
                }
            }
            if (!names.isEmpty()) out.put(tile, String.join(", ", names));
        }
        return out;
    }

    /** Runs whose squares point opposite ways, first square to squares, off stationless track (OB-361). */
    private Map<TileKey, List<TileKey>> runsPointingOppositeWays()
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();

        if (owner.graph == null) return out;

        for (Map.Entry<TileKey, Run> run : owner.graph.runsPointingOppositeWays().entrySet())
        {
            if (!reachesNoStation(run.getKey())) out.put(run.getKey(), run.getValue().getTiles());
        }

        return out;
    }

    /**
     * Stations whose name is drawn twice on one page (OB-341), by `drawnCaptionsFor`; the editor prevents it, so a
     * hand-edited or older file.  Maps each to the squares of the pages that draw it more than once.
     */
    private Map<TileKey, List<TileKey>> stationsShownMoreThanOnce()
    {
        Comparator<TileKey> readingOrder = Comparator.comparing(TileKey::getPage)
            .thenComparingInt(TileKey::getY).thenComparingInt(TileKey::getX);

        List<TileKey> stations = new ArrayList<>(new LinkedHashSet<>(owner.store.getCaptions().values()));

        stations.sort(readingOrder);

        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();

        for (TileKey station : stations)
        {
            // Drawn is drawn, Point or not (OB-341).
            Map<String, List<TileKey>> onPage = new LinkedHashMap<>();

            for (TileKey square : owner.captions().drawnCaptionsFor(station))
            {
                onPage.computeIfAbsent(square.getPage(), k -> new ArrayList<>()).add(square);
            }

            List<TileKey> twice = new ArrayList<>();

            for (List<TileKey> squares : onPage.values())
            {
                if (squares.size() > 1) twice.addAll(squares);
            }

            if (twice.isEmpty()) continue;

            twice.sort(readingOrder);

            out.put(station, twice);
        }

        return out;
    }

    /** Every square held back while another is occupied, to the names it watches; not on excluded pages. */
    private Map<TileKey, String> restrictionsToList()
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        if (owner.store == null) return out;

        for (Map.Entry<TileKey, List<TileKey>> held : owner.store.getBlockingPoints().entrySet())
        {
            if (owner.store.getExcludedPages().contains(held.getKey().getPage())) continue;

            List<String> names = new ArrayList<>();

            for (TileKey watched : held.getValue())
            {
                String name = owner.getStationIndex() == null ? null : owner.getStationIndex().nameOf(watched);

                names.add(name == null ? String.valueOf(watched) : name);
            }

            out.put(held.getKey(), String.join(", ", names));
        }

        return out;
    }

    /**
     * How many ERROR findings must be dealt with before this setup will run: the one definition of "broken", the same
     * count that refuses a start (OB-057), so the strip never offers a Start that is refused.
     */
    public int errorCount()
    {
        int errors = 0;

        for (AutonomyChecks.Finding finding : check())
        {
            if (finding.getSeverity() == AutonomyChecks.Severity.ERROR) errors++;
        }

        return errors;
    }

    /**
     * Whether the setup can be RUN (`errorCount`).  Not the load door's question, `hasBlockingProblems`: loading is how
     * somebody gets at the errors to fix them.
     */
    public boolean hasErrors()
    {
        return hasBlockingProblems() || errorCount() > 0;
    }

    public boolean hasBlockingProblems()
    {
        return owner.graph != null && owner.graph.hasBlockingProblems();
    }

    /** How many blocking problems there are, for the doors that pick singular or plural by it; zero with no graph. */
    public int blockingProblemCount()
    {
        if (owner.graph == null) return 0;

        int blocking = 0;

        for (TileGraph.Problem problem : owner.graph.getProblems())
        {
            if (problem.isBlocking()) blocking++;
        }

        return blocking;
    }

    /** Squares where a standing train faces track that only runs towards it (a warning). */
    private Set<TileKey> trainsFacingTrackTowardsThem()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        if (owner.reducer == null) return out;

        for (Object[] train : owner.trains().standingTrains().values())
        {
            TileKey square = (TileKey) train[0];
            Side facing = (Side) train[1];

            if (square == null || facing == null) continue;

            if (!leavesBy(owner.reducer, square, facing) && arrivesBy(owner.reducer, square, facing)) out.add(square);
        }

        return out;
    }

    /** Stations at the end of a line that trains may not turn at (an error): a train sent there could never leave. */
    private Set<TileKey> stationsAtTheEndOfALine()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        if (owner.reducer == null) return out;

        for (TileKey tile : owner.reducer.getPoints().keySet())
        {
            if (!owner.store.isStation(tile) || Boolean.FALSE.equals(owner.stations().getPointProperty(tile, "active")) || owner.stations().isTurnAround(tile))
            {
                continue;
            }

            Set<Side> sides = java.util.EnumSet.noneOf(Side.class);

            for (GraphReducer.ReducedEdge edge : owner.reducer.getEdges())
            {
                if (tile.equals(edge.getStart()) && edge.getExitSide() != null) sides.add(edge.getExitSide());
                if (tile.equals(edge.getEnd()) && edge.getEntrySide() != null) sides.add(edge.getEntrySide());
            }

            if (sides.size() == 1) out.add(tile);
        }

        return out;
    }

    private static boolean leavesBy(GraphReducer reduction, TileKey square, Side side)
    {
        for (GraphReducer.ReducedEdge edge : reduction.getEdges())
        {
            if (square.equals(edge.getStart()) && edge.getExitSide() == side) return true;
        }

        return false;
    }

    private static boolean arrivesBy(GraphReducer reduction, TileKey square, Side side)
    {
        for (GraphReducer.ReducedEdge edge : reduction.getEdges())
        {
            if (square.equals(edge.getEnd()) && edge.getEntrySide() == side) return true;
        }

        return false;
    }

    /**
     * Sensor addresses two or more squares share, each to its squares in reading order (FR-139), on included pages and
     * not on pages `repeatedSensorPages` already reports (OB-150).
     */
    private Map<Integer, List<TileKey>> sensorAddressesSharedByPlaces()
    {
        Map<Integer, Set<TileKey>> squaresByAddress = new LinkedHashMap<>();

        if (owner.pages == null) return new LinkedHashMap<>();

        Set<String> repeating = new HashSet<>();

        for (TileKey square : repeatedSensorPages().keySet()) repeating.add(square.getPage());

        for (LayoutDiagram page : owner.pages)
        {
            if (owner.store.getExcludedPages().contains(page.getName()) || repeating.contains(page.getName())) continue;

            for (LayoutDiagramComponent component : page.getAll())
            {
                if (component == null || !component.isFeedback()) continue;

                int address = component.getRawAddress();

                if (address <= 0) continue;

                squaresByAddress.computeIfAbsent(address, k -> new LinkedHashSet<>())
                    .add(new TileKey(page.getName(), component.getX(), component.getY()));
            }
        }

        Comparator<TileKey> readingOrder = Comparator.comparing(TileKey::getPage)
            .thenComparingInt(TileKey::getY).thenComparingInt(TileKey::getX);

        Map<Integer, List<TileKey>> shared = new LinkedHashMap<>();

        for (Map.Entry<Integer, Set<TileKey>> entry : squaresByAddress.entrySet())
        {
            if (entry.getValue().size() < 2) continue;

            List<TileKey> squares = new ArrayList<>(entry.getValue());

            squares.sort(readingOrder);

            shared.put(entry.getKey(), squares);
        }

        return shared;
    }

    /**
     * Included pages that repeat an s88 an earlier included page uses (OB-150), by `excludeRepeatedSensorPages`'s walk,
     * so the error names the page it would shut.
     */
    private Map<TileKey, String> repeatedSensorPages()
    {
        // Keyed by square, so the finding can go to it (MT-223).
        Map<TileKey, String> repeats = new LinkedHashMap<>();

        if (owner.pages == null) return repeats;

        // Which sensor, and where first seen (MT-223), so the error says which is the duplicate.
        Map<Integer, String> seen = new LinkedHashMap<>();

        for (LayoutDiagram page : owner.pages)
        {
            if (owner.store.getExcludedPages().contains(page.getName())) continue;

            Map<Integer, String> here = new LinkedHashMap<>();

            boolean repeated = false;

            for (LayoutDiagramComponent component : page.getAll())
            {
                if (component == null || !component.isFeedback()) continue;

                int sensor = component.getRawAddress();

                if (sensor <= 0) continue;

                if (seen.containsKey(sensor))
                {
                    // One per repeated sensor, on the repeating page's square; the first page is named in the message.
                    repeats.put(new TileKey(page.getName(), component.getX(), component.getY()),
                        I18n.f("autosetup.ui.duplicateSensorSubject",
                            sensor, page.getName(), seen.get(sensor)));

                    // And the page stops counting (MT-223), so a third page is not blamed against it; flagged, not
                    // broken out of, so the rest of the page is still reported.
                    repeated = true;
                }

                here.put(sensor, page.getName());
            }

            if (!repeated) seen.putAll(here);
        }

        return repeats;
    }
}
