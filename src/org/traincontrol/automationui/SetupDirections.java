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
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.Landing;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.Run;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.automation.Point;

/** The directions of the setup's roads: one-way runs, a direction carried along the line, the marks drawn. */
public final class SetupDirections
{
    private final AutonomySession owner;

    SetupDirections(AutonomySession owner)
    {
        this.owner = owner;
    }

    /**
     * Whether a square can meaningfully be given a direction.  False for a link: its route is a stub, so "toward A" and
     * "toward B" are the same place; a one-way link would need the jump to carry it.
     */
    public boolean canCarryDirection(TileKey tile)
    {
        if (owner.graph == null || tile == null) return false;

        LayoutDiagramComponent component = owner.graph.getTiles().get(tile);

        if (component == null) return false;

        if (TilePorts.hasPortal(component.getType())) return false;

        return !getRoutes(tile).isEmpty();
    }

    public void setDirection(TileKey tile, RouteId routeId, Direction direction)
    {
        recordSquare(tile, Collections.singletonMap(routeId, direction));
        directionsTouched();
    }

    /**
     * Records directions wanted on one square's roads as its arms can hold them, without re-deriving (OB-351): every
     * door comes through here, so none stores a road closed where the arrow shows it open.
     */
    void recordSquare(TileKey tile, Map<RouteId, Direction> wanted)
    {
        Map<RouteId, Route> routes = owner.graph.getRoutes(tile);

        for (Map.Entry<RouteId, Direction> answer : owner.graph.armAnswersFor(tile, wanted).entrySet())
        {
            Route route = routes.get(answer.getKey());

            if (!wanted.containsKey(answer.getKey()) && route != null
                && TileGraph.inForce(owner.graph.getDirection(tile, answer.getKey()), route) == answer.getValue()) continue;

            record(tile, answer.getKey(), answer.getValue());
        }
    }

    /** Records a direction without re-deriving, for callers that are about to set several. */
    void record(TileKey tile, RouteId routeId, Direction direction)
    {
        apply(tile, routeId, direction);

        // One track, two squares (OB-320): a two-square crossing's direction is set on both, in each square's terms.
        RouteId across = owner.graph == null ? null : owner.graph.crossingRouteOnPartner(tile, routeId);

        if (across != null)
        {
            apply(owner.graph.crossingPartner(tile), across, owner.graph.crossingDirectionOnPartner(tile, routeId, direction));
        }
    }

    /**
     * The directions recorded, re-derived, never refused under a standing train.  Trains the change leaves on no copy
     * are first written into the setup where they stand.
     */
    boolean directionsTouched()
    {
        owner.trains().recordTrainsTheRailwayCannotHold();

        owner.touched();

        return true;
    }

    private void apply(TileKey tile, RouteId routeId, Direction direction)
    {
        owner.graph.setDirection(tile, routeId, direction);

        // stored only where it differs from the graph's default, so a default never looks like a decision
        owner.store.setTileDirection(tile, routeId,
            direction == owner.graph.defaultDirection(tile, routeId) ? null : direction);
    }

    /**
     * Every route whose setting shuts a move the hardware allows (one-way, closed, switches at base-to-forks), for
     * Allow Every Path (FR-108).  A turnout with no address counts only if closed.
     */
    public Map<TileKey, List<RouteId>> routesNotOpenBothWays()
    {
        Map<TileKey, List<RouteId>> out = new LinkedHashMap<>();

        if (owner.graph == null) return out;

        for (TileKey tile : owner.graph.getTiles().keySet())
        {
            for (Map.Entry<RouteId, Route> route : owner.graph.getRoutes(tile).entrySet())
            {
                if (route.getValue().getA() == route.getValue().getB()) continue;

                if (owner.graph.getDirection(tile, route.getKey()) == Direction.BOTH) continue;

                if (shutsAMoveTheHardwareAllows(tile, route.getKey(), route.getValue()))
                {
                    out.computeIfAbsent(tile, k -> new ArrayList<RouteId>()).add(route.getKey());
                }
            }
        }

        return out;
    }

    /** Whether a route's setting refuses a move the hardware allows, as `TileGraph.exits` answers. */
    private boolean shutsAMoveTheHardwareAllows(TileKey tile, RouteId routeId, Route route)
    {
        for (Side entry : new Side[] {route.getA(), route.getB()})
        {
            if (!route.isTraversableFrom(entry)) continue;

            boolean allowed = false;

            for (TileGraph.Exit exit : owner.graph.exits(tile, entry))
            {
                if (routeId.equals(exit.getRouteId())) allowed = true;
            }

            if (!allowed) return true;
        }

        return false;
    }

    /** Opens both ways every route that can be, re-deriving once (FR-108); returns how many squares were opened. */
    public int allowEveryPath()
    {
        Map<TileKey, List<RouteId>> shut = routesNotOpenBothWays();

        if (shut.isEmpty()) return 0;

        for (Map.Entry<TileKey, List<RouteId>> square : shut.entrySet())
        {
            Map<RouteId, Direction> open = new LinkedHashMap<>();

            for (RouteId routeId : square.getValue()) open.put(routeId, Direction.BOTH);

            recordSquare(square.getKey(), open);
        }

        directionsTouched();

        return shut.size();
    }

    public void setDirection(Set<TileKey> tiles, Direction direction)
    {
        // Recorded first, re-derived once: one rebuild per route would be forty on the event thread.
        for (TileKey tile : tiles)
        {
            Map<RouteId, Direction> every = new LinkedHashMap<>();

            for (RouteId routeId : owner.graph.getRoutes(tile).keySet()) every.put(routeId, direction);

            recordSquare(tile, every);
        }

        directionsTouched();
    }

    /**
     * Applies a direction to each of one tile's routes, re-deriving once: a junction's branches need different
     * constants for one meaning (TOWARD_A names a route's own first side).
     */
    public void setDirections(TileKey tile, Map<RouteId, Direction> directions)
    {
        recordSquare(tile, directions);

        directionsTouched();
    }

    /** Tells autonomy to use, or to ignore (`disabled`: leave out of the railway entirely), a link. */
    public void setPortalDisabled(TileKey tile, boolean disabled)
    {
        owner.store.setPortalDisabled(tile, disabled);

        // Not refused under a standing train: it is recorded where it stands and the check reports it
        owner.trains().recordTrainsTheRailwayCannotHold();

        owner.touched();
    }

    /**
     * Sets one direction along the track from one square to another, found ignoring directions, so a one-way run can be
     * reversed by drawing it the other way.  Returns how many tiles changed, or -1 if no continuous track joins them.
     */
    public int setOneWayRun(TileKey from, TileKey to)
    {
        List<TileKey> path = owner.graph.findUndirectedPath(from, to);

        if (path == null) return -1;

        Set<TileKey> changed = recordAlong(path, 1, path.size() - 2);

        // And the runs of the two squares clicked, if plain track (OB-361), or a run would say two things.
        TileKey first = path.get(0);
        TileKey last = path.get(path.size() - 1);

        changed.addAll(recordTheRunOf(first, owner.graph.sideTowardNeighbour(first, path.get(1))));

        Route lastRoad = firstRoute(last);
        Side cameBy = owner.graph.sideTowardNeighbour(last, path.get(path.size() - 2));

        if (lastRoad != null && cameBy != null) changed.addAll(recordTheRunOf(last, lastRoad.other(cameBy)));

        return directionsTouched() ? changed.size() : 0;
    }

    /** Records one way along the run of a plain-track square, without re-deriving (OB-361); returns the squares set. */
    private Set<TileKey> recordTheRunOf(TileKey square, Side toward)
    {
        TileGraph.Run run = owner.graph.runOf(square);

        if (run == null || toward == null) return new LinkedHashSet<>();

        // The squares either side along the run, a boundary past either end; none where the track stops.
        List<TileKey> tiles = run.getTiles();

        int at = tiles.indexOf(square);

        TileKey next = at + 1 < tiles.size() ? tiles.get(at + 1) : run.getEnd();
        TileKey previous = at > 0 ? tiles.get(at - 1) : at == 0 ? run.getStart() : null;

        boolean along = next != null ? toward == owner.graph.sideTowardNeighbour(square, next)
            : !(previous != null && toward == owner.graph.sideTowardNeighbour(square, previous));

        return recordAlongTheRun(run, along);
    }

    /**
     * Records one way along a run's OWN tiles, not a path re-derived from its ends (see `recordAlong`): its boundaries
     * say which way the end tiles go, and one that is null (track that simply stops) is left out (OB-361).
     */
    Set<TileKey> recordAlongTheRun(TileGraph.Run run, boolean towardEnd)
    {
        List<TileKey> path = new ArrayList<>();

        if (run.getStart() != null) path.add(run.getStart());

        int first = path.size();

        path.addAll(run.getTiles());

        int last = path.size() - 1;

        if (run.getEnd() != null) path.add(run.getEnd());

        if (!towardEnd)
        {
            Collections.reverse(path);

            int was = first;

            first = path.size() - 1 - last;
            last = path.size() - 1 - was;
        }

        return recordAlong(path, first, last);
    }

    /**
     * Records one direction along a known path from `first` to `last` without re-deriving: a shortest-path search could
     * pick the other chain of a passing loop.  The rest are neighbors, for the path's way; an end square takes its way
     * from its one neighbor (OB-361).  Returns the squares recorded.
     */
    Set<TileKey> recordAlong(List<TileKey> path, int first, int last)
    {
        Set<TileKey> changed = new LinkedHashSet<>();

        for (int i = Math.max(first, 0); i <= last && i < path.size(); i++)
        {
            TileKey tile = path.get(i);

            Side cameFrom = i > 0 ? owner.graph.sideTowardNeighbour(tile, path.get(i - 1)) : null;
            Side goingTo = i + 1 < path.size() ? owner.graph.sideTowardNeighbour(tile, path.get(i + 1)) : null;

            // The path's own end, on a one-road square: the road's other side (not beside a link's jump).
            Route only = owner.graph.getRoutes(tile).size() == 1 ? firstRoute(tile) : null;

            if (only != null && only.getA() == only.getB()) only = null;

            boolean firstOfAll = i == 0, lastOfAll = i == path.size() - 1;

            if (firstOfAll && cameFrom == null && goingTo != null && only != null) cameFrom = only.other(goingTo);
            if (lastOfAll && goingTo == null && cameFrom != null && only != null) goingTo = only.other(cameFrom);

            if (cameFrom == null || goingTo == null) continue;

            Map<RouteId, Direction> ways = new LinkedHashMap<>();

            for (Map.Entry<RouteId, Route> entry : owner.graph.getRoutes(tile).entrySet())
            {
                Route route = entry.getValue();

                if (!route.touches(cameFrom) || !route.touches(goingTo)) continue;

                ways.put(entry.getKey(), route.getA() == goingTo ? Direction.TOWARD_A : Direction.TOWARD_B);
            }

            recordSquare(tile, ways);

            if (!ways.isEmpty()) changed.add(tile);
        }

        return changed;
    }

    /**
     * One arrow per run between two sensors, mid-run, so an unrestricted layout is not bare; facing runs collapse into
     * one double-headed arrow.
     */
    public Map<TileKey, TileAnnotation.Mark> flowMarks()
    {
        Map<TileKey, TileAnnotation.Mark> out = new LinkedHashMap<>();

        if (owner.reducer == null || owner.graph == null) return out;

        for (GraphReducer.ReducedEdge edge : owner.reducer.getEdges())
        {
            List<GraphReducer.TileStep> path = edge.getPath();

            if (path.isEmpty()) continue;

            // the middle of the run, so the arrow is not crowded against either sensor
            int at = path.size() / 2;

            TileKey tile = path.get(at).getTile();

            // where a train standing here is heading next
            TileKey next = at + 1 < path.size() ? path.get(at + 1).getTile() : edge.getEnd();
            TileKey previous = at > 0 ? path.get(at - 1).getTile() : edge.getStart();

            Side toward = owner.graph.sideTowardNeighbour(tile, next);
            Side from = owner.graph.sideTowardNeighbour(tile, previous);

            if (toward == null || from == null) continue;

            Route route = owner.graph.getRoutes(tile).get(path.get(at).getRouteId());

            if (route == null || !route.touches(toward) || !route.touches(from)) continue;

            Direction direction = route.getA() == toward ? Direction.TOWARD_A : Direction.TOWARD_B;

            TileAnnotation.Mark existing = out.get(tile);

            // the opposing run over the same track: one arrow with two heads, not two arrows
            out.put(tile, existing != null && existing.getDirection() != direction
                ? new TileAnnotation.Mark(route.getA(), route.getB(), Direction.BOTH)
                : new TileAnnotation.Mark(route.getA(), route.getB(), direction));
        }

        return out;
    }

    /** @return every run of plain track, by the tile that speaks for it (`TileGraph.runs`) */
    public Map<TileKey, Run> runs()
    {
        return owner.graph == null ? Collections.<TileKey, Run>emptyMap() : owner.graph.runs();
    }

    /** @return every tile of every run, mapped to the tile that speaks for it */
    public Map<TileKey, TileKey> runLeaders()
    {
        Map<TileKey, TileKey> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, Run> entry : runs().entrySet())
        {
            for (TileKey tile : entry.getValue().getTiles()) out.put(tile, entry.getKey());
        }

        return out;
    }

    /** Whether a run can be made one way: a lone square, or a run with track between its ends (FR-112). */
    public boolean canRunOneWay(TileKey leader)
    {
        Run run = runs().get(leader);

        if (run == null) return true;

        int path = run.getTiles().size() + (run.getStart() != null ? 1 : 0) + (run.getEnd() != null ? 1 : 0);

        return path >= 3;
    }

    /** Sets a direction on every tile of a square's run, in that square's sense; returns how many tiles changed. */
    public int setRunDirection(TileKey leader, RouteId routeId, Direction direction)
    {
        return setRunDirection(leader, routeId, direction, false);
    }

    /** The same, carried on along the line past the run where `alongTheLine` says (MT-1068). */
    public int setRunDirection(TileKey leader, RouteId routeId, Direction direction, boolean alongTheLine)
    {
        Run run = owner.graph == null ? null : owner.graph.runOf(leader);

        // Not part of a run at all - a lone tile, or a point.  Set it and nothing else.
        if (run == null)
        {
            setDirection(leader, routeId, direction);
            return 1;
        }
        Map<TileKey, Map<RouteId, Direction>> further = alongTheLine
            ? alongTheLine(leader, routeId, direction) : Collections.<TileKey, Map<RouteId, Direction>>emptyMap();
        further.forEach(this::recordSquare);

        // Both ways and closed mean the same on every tile, so they go on directly.
        if (direction == Direction.BOTH || direction == Direction.NONE)
        {
            setDirection(new LinkedHashSet<>(run.getTiles()), direction);
            return run.getTiles().size() + further.size();
        }

        Route route = owner.graph.getRoutes(leader).get(routeId);
        if (route == null) return 0;
        Side toward = direction == Direction.TOWARD_A ? route.getA() : route.getB();
        Landing landing = owner.graph.landing(leader, toward);

        // Which way along the run the user pointed.
        boolean towardEnd = landing == null
            || !run.getTiles().isEmpty() && landing.getTile().equals(nextAfter(run, leader));

        int changed = recordAlongTheRun(run, towardEnd).size() + further.size();
        return directionsTouched() ? changed : 0;
    }

    /** What setting a run's direction carries on to past the run, each road by square; empty for none (MT-1068). */
    public Map<TileKey, Map<RouteId, Direction>> alongTheLine(TileKey clicked, RouteId routeId, Direction direction)
    {
        Map<TileKey, Map<RouteId, Direction>> out = new LinkedHashMap<>();
        Route road = owner.graph == null || owner.graph.runOf(clicked) == null ? null
            : owner.graph.getRoutes(clicked).get(routeId);
        if (road == null) return out;
        // Each way along the run, named by the end of the square clicked it leaves by: allowed before, now, newly
        Side[] ends = {road.getA(), road.getB()};
        Landing[] past = new Landing[2];
        boolean[] was = {true, true};
        Set<TileKey> seen = new HashSet<>();
        for (int i = 0; i < 2; i++)
        {
            List<Step> half = new ArrayList<>();
            past[i] = plainTrack(new Step(clicked, routeId, road, ends[1 - i]), half, seen);
            for (Step step : half)
            {
                was[i] &= step.lets(true, false);
                was[1 - i] &= step.lets(false, true);
            }
        }
        boolean[] now = {direction == Direction.BOTH || direction == Direction.TOWARD_A,
            direction == Direction.BOTH || direction == Direction.TOWARD_B};
        boolean[] fresh = {now[0] && !was[0], now[1] && !was[1]};
        for (int i = 0; i < 2 && (fresh[0] || fresh[1]); i++)
        {
            carryOn(past[i], seen, new boolean[] {fresh[i], fresh[1 - i]}, now[i], now[1 - i], out);
        }
        return out;
    }

    /** Walks from a run's end to a station or a split, setting in `plan` each road forbidding a way `need` names. */
    private void carryOn(Landing at, Set<TileKey> seen, boolean[] need, boolean out, boolean back,
        Map<TileKey, Map<RouteId, Direction>> plan)
    {
        while (at != null && !seen.contains(at.getTile()))
        {
            TileKey tile = at.getTile();
            LayoutDiagramComponent part = owner.graph.getTiles().get(tile);
            Side toe = part == null ? null : TilePorts.deriveToe(part.getType(), part.getOrientation());
            List<Step> piece = new ArrayList<>();
            Landing next;
            if (owner.graph.runOf(tile) != null)
            {
                next = plainTrack(entering(tile, at.getEntrySide(), null), piece, seen);
            }
            else if (part != null && part.isFeedback() && (!owner.store.isStation(tile)
                || TilePorts.passesTheSensor(part, at.getEntrySide())))
            {
                // A plain sensor, or a station's road without the contact, is passed where it lets the way through; its
                // own direction is its window's to set
                Step through = entering(tile, at.getEntrySide(), null);
                if (through == null || !through.lets(need)) return;
                seen.add(tile);
                at = owner.graph.landing(tile, through.out);
                continue;
            }
            else if (toe != null && toe != at.getEntrySide() && !part.isFeedback() && !part.isThreeWay()
                && owner.graph.getRoutes(tile).size() == 2 && owner.graph.crossingPartner(tile) == null)
            {
                // A switch entered by a branch: the one road on to its toe
                piece.add(entering(tile, at.getEntrySide(), toe));
                seen.add(tile);
                next = owner.graph.landing(tile, toe);
            }
            else return;
            if (piece.contains(null)) return;
            // Track that already lets the way is passed as it is; only a switch's blades can refuse a direction
            for (Step step : piece.stream().allMatch(s -> s.lets(need)) ? Collections.<Step>emptyList() : piece)
            {
                if (!TileGraph.directionIsPossible(step.direction(out, back), step.road)) return;
                plan.computeIfAbsent(step.tile, k -> new LinkedHashMap<>()).put(step.roadId, step.direction(out, back));
            }
            at = next;
        }
    }

    /** Adds `first` and the plain track after it to `steps`, to a square no plain track or seen: where it lands. */
    private Landing plainTrack(Step first, List<Step> steps, Set<TileKey> seen)
    {
        for (Step step = first; step != null; )
        {
            steps.add(step);
            seen.add(step.tile);
            Landing next = owner.graph.landing(step.tile, step.out);
            if (next == null || seen.contains(next.getTile()) || owner.graph.runOf(next.getTile()) == null) return next;
            step = entering(next.getTile(), next.getEntrySide(), null);
        }
        return null;
    }

    /** A square's one road entered by a side (and left by `exit` when given), as a step; null if not exactly one. */
    private Step entering(TileKey tile, Side entry, Side exit)
    {
        Step found = null;
        for (Map.Entry<RouteId, Route> each : owner.graph.getRoutes(tile).entrySet())
        {
            Route r = each.getValue();
            if (r.getA() == r.getB() || !r.touches(entry) || exit != null && r.other(entry) != exit) continue;
            if (found != null) return null;
            found = new Step(tile, each.getKey(), r, entry);
        }
        return found;
    }

    /** A square of the line and the road it is crossed by, walking away from the square clicked. */
    private final class Step
    {
        final TileKey tile;
        final RouteId roadId;
        final Route road;
        final Side in;
        final Side out;

        Step(TileKey tile, RouteId roadId, Route road, Side in)
        {
            this.tile = tile;
            this.roadId = roadId;
            this.road = road;
            this.in = in;
            this.out = road.other(in);
        }

        /** Whether trains may cross here each way `need` names: {outward, back}. */
        boolean lets(boolean... need)
        {
            for (int way = 0; way < 2; way++)
            {
                Side to = way == 0 ? out : in;
                if (need[way] && owner.graph.exits(tile, to == out ? in : out).stream()
                    .noneMatch(exit -> exit.getSide() == to)) return false;
            }
            return true;
        }

        /** This road's direction for trains allowed outward, back, or both. */
        Direction direction(boolean outward, boolean back)
        {
            Side toward = outward ? out : in;
            return outward && back ? Direction.BOTH : road.getA() == toward ? Direction.TOWARD_A : Direction.TOWARD_B;
        }
    }

    /**
     * The tile after this one along a run, or the run's far boundary when it is the last.
     */
    private TileKey nextAfter(Run run, TileKey tile)
    {
        int at = run.getTiles().indexOf(tile);

        if (at < 0) return run.getEnd();

        return at + 1 < run.getTiles().size() ? run.getTiles().get(at + 1) : run.getEnd();
    }

    /** Whether a square follows its run (not its first square), and so draws no arrows of its own (OB-321, OB-361). */
    public boolean followsItsRun(TileKey tile)
    {
        TileKey leader = tile == null ? null : owner.leadersNow.get(tile);

        return leader != null && !leader.equals(tile);
    }

    /** @return the run's direction, as its first square's (`TileGraph.runsAs`), or null */
    private Direction runsAs(TileKey leader)
    {
        return owner.graph == null ? null : owner.graph.runsAs(leader);
    }

    /** The direction a square's road is drawn with: the run's for its first square, else what is stored (OB-361). */
    public Direction directionAsDrawn(TileKey tile, RouteId routeId)
    {
        Direction run = runsAs(tile);

        return run != null ? run : owner.graph.getDirection(tile, routeId);
    }

    /**
     * Which way each route across a square runs, as marks (FR-037), shared by the editor and the track diagram.  The
     * editor's own reasons for silence are not shared; the hardware correction is.  Never null.
     */
    public List<TileAnnotation.Mark> directionMarks(TileKey tile)
    {
        List<TileAnnotation.Mark> marks = new ArrayList<>();

        if (owner.graph == null || tile == null || owner.checks().reachesNoStation(tile)) return marks;

        for (Map.Entry<TileGraph.RouteId, TilePorts.Route> entry : getRoutes(tile).entrySet())
        {
            TilePorts.Route route = entry.getValue();

            TileGraph.Direction direction = owner.graph.getDirection(tile, entry.getKey());

            // The blades make a route one-way whatever was authored; a shut route draws nothing (on a permanent
            // turnout `TOWARD_A` is a closure).
            if (!TileGraph.isPassable(direction, route))
            {
                direction = TileGraph.Direction.NONE;
            }
            else if (route.getDirectedToward() != null)
            {
                direction = route.getDirectedToward() == route.getA()
                    ? TileGraph.Direction.TOWARD_A : TileGraph.Direction.TOWARD_B;
            }

            TileGraph.Direction run = runsAs(tile);

            if (run != null) direction = run;

            marks.add(new TileAnnotation.Mark(route.getA(), route.getB(), direction));
        }

        return marks;
    }

    /**
     * What the track diagram draws on each square, in one pass (OB-321, FR-110): a following square draws none, a run's
     * first square draws the run.  Restrictions (`arrows`, with the station ingress arrows) and allowances
     * (`allowedToo`, the green arrows) are chosen apart (MT-675).  Null where a square has nothing to say.
     */
    public Map<TileKey, TileAnnotation> staticAnnotations(Collection<TileKey> squares, boolean arrows,
        boolean allowedToo)
    {
        Map<TileKey, TileAnnotation> out = new LinkedHashMap<>();

        boolean either = arrows || allowedToo;

        for (TileKey tile : squares)
        {
            // NOT A SQUARE THAT FOLLOWS ITS RUN, as the editor draws none there (OB-361)
            boolean follows = either && followsItsRun(tile);

            boolean drawn = either && !follows;

            TileAnnotation annotation = staticAnnotationFor(tile, drawn, arrows && !follows);

            if (annotation != null && drawn)
            {
                if (allowedToo) annotation.withAllowedDirections();

                if (!arrows) annotation.withoutRestrictions();
            }

            out.put(tile, annotation);
        }

        return out;
    }

    /** What the setup says about one square for the track diagram, restriction arrows (FR-037) on plain track too. */
    public TileAnnotation staticAnnotationFor(TileKey tile)
    {
        return staticAnnotationFor(tile, org.traincontrol.util.Preference.RESTRICTION_ARROWS.flag());
    }

    /** The same, with the arrows option read once by a caller describing many squares (it reads Windows settings). */
    public TileAnnotation staticAnnotationFor(TileKey tile, boolean arrows)
    {
        return staticAnnotationFor(tile, arrows, arrows);
    }

    /** The same, with the ingress arrows asked apart from the direction arrows (MT-675). */
    public TileAnnotation staticAnnotationFor(TileKey tile, boolean arrows, boolean arrivals)
    {
        return withoutTheCrossingsMiddle(tile, staticAnnotationOf(tile, arrows, arrivals));
    }

    /** Leaves out the arrows where a two-square crossing's squares meet (OB-322): a redundant set in the middle. */
    public TileAnnotation withoutTheCrossingsMiddle(TileKey tile, TileAnnotation annotation)
    {
        TileKey partner = owner.graph == null || annotation == null ? null : owner.graph.crossingPartner(tile);

        if (partner != null) annotation.withoutArrowsAt(owner.graph.sideTowardNeighbour(tile, partner));

        return annotation;
    }

    /** What `staticAnnotationFor` answers, before a crossing's middle is left out. */
    private TileAnnotation staticAnnotationOf(TileKey tile, boolean arrows, boolean arrivals)
    {
        if (owner.graph == null || owner.reducer == null) return null;

        // A disabled link is grayed (its art does not show it), before the Point test: a link may lack a sensor.
        if (isDisabledLink(tile))
        {
            return new TileAnnotation(new ArrayList<TileAnnotation.Mark>(), -1, false, null, true);
        }

        // The one-way arrows (FR-037), before the Point test: restrictions are about track, not sensors.
        List<TileAnnotation.Mark> marks = arrows ? directionMarks(tile)
            : new ArrayList<TileAnnotation.Mark>();

        // Restricted track that is not a Point; null when there is nothing to say.
        if (!owner.reducer.getPoints().containsKey(tile))
        {
            return marks.isEmpty() ? null
                : new TileAnnotation(marks, -1, false, null, false, isCurveSquare(tile), false, null, arrows, null);
        }

        // A plain point draws no badge: its art says it.  A shut square still draws its cross, as in the editor.
        TileAnnotation.Badge badge = badgeOf(tile);

        boolean worthABadge = badge.isStation() || badge.isReversing() || badge.isImpassable();

        // The marks go over whole with `blockedOnly` saying which to draw, so the two drawings cannot disagree.
        return new TileAnnotation(marks, -1, false, worthABadge ? badge : null, false, isCurveSquare(tile), false, null,
            // Restricted only: open both ways is the default and nearly every square
            arrows,
            // Ingress arrows follow the same switch, and show only where something is barred (D488 A).
            arrivals ? arrivalMarks(tile)
                : new ArrayList<TileAnnotation.Arrival>());
    }

    /**
     * What a sensor's badge says, the same on the track diagram and in the autonomy editor, which draws it on a plain
     * point too; null for a square that is no Point.
     */
    public TileAnnotation.Badge badgeOf(TileKey tile)
    {
        if (owner.reducer == null || !owner.reducer.getPoints().containsKey(tile)) return null;

        String name = owner.store.getPointName(tile);
        Route road = stationRoad(tile);
        boolean station = owner.store.isStation(tile);
        boolean turns = owner.stations().isTurnAround(tile);
        boolean shut = Boolean.FALSE.equals(owner.stations().getPointProperty(tile, "active"));

        return new TileAnnotation.Badge(station, station && turns, !station && turns,
            shut || !owner.stations().isAutoDestination(tile), name != null && !name.trim().isEmpty(),
            road == null ? null : road.getA(), road == null ? null : road.getB(),
            turns && !owner.stations().isMustTurnAround(tile), shut, station ? deadEndSide(tile) : null,
            owner.stations().isStopOnly(tile));
    }

    /**
     * The one way trains can leave a station's road where its track runs out on the other side (OB-472), which May
     * depart grays; null where it is free, or where an old arrow shuts that way, so it can be changed.
     */
    public Direction departForced(TileKey tile, RouteId routeId)
    {
        Route route = getRoutes(tile).get(routeId);
        Side end = deadEndSide(tile);
        Direction only = route == null || end == null ? null
            : end == route.getA() ? Direction.TOWARD_B : end == route.getB() ? Direction.TOWARD_A : null;
        Direction current = only == null ? null : TileGraph.inForce(directionAsDrawn(tile, routeId), route);
        return current == Direction.BOTH || current == only ? only : null;
    }

    /**
     * The side of a square's road whose drawn track runs out before another sensor, or null (FR-118): a station there
     * is drawn as a terminus against it.  Asked of the track as drawn, not the built edges.
     */
    public Side deadEndSide(TileKey tile)
    {
        if (owner.graph == null || owner.reducer == null || tile == null) return null;

        Route road = stationRoad(tile);

        if (road == null || road.getA() == null || road.getB() == null || road.getA() == road.getB()) return null;

        Set<TileKey> sensors = owner.reducer.getPoints().keySet();

        boolean outA = owner.graph.runsOutLeaving(tile, road.getA(), sensors);
        boolean outB = owner.graph.runsOutLeaving(tile, road.getB(), sensors);

        return outA == outB ? null : outA ? road.getA() : road.getB();
    }

    /** Stations whose every way in is barred, to true; one with no arrival sides never splits, so is not shut. */
    public Map<TileKey, Boolean> shutStations()
    {
        Map<TileKey, Boolean> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, Set<Side>> entry : owner.stations().barredArrivals().entrySet())
        {
            if (!owner.store.isStation(entry.getKey())) continue;

            List<Side> ways = owner.stations().arrivalSides(entry.getKey());

            if (ways.isEmpty()) continue;

            boolean open = false;

            for (Side side : ways)
            {
                if (!entry.getValue().contains(side)) open = true;
            }

            if (!open) out.put(entry.getKey(), Boolean.TRUE);
        }

        return out;
    }

    /**
     * A station's arrival marks in the order the build emits the copies, or none where there is nothing to say: only
     * stations that restrict something, in every view (D488 A).
     */
    public List<TileAnnotation.Arrival> arrivalMarks(TileKey tile)
    {
        List<TileAnnotation.Arrival> out = new ArrayList<>();

        if (tile == null || !owner.store.isStation(tile)) return out;

        Set<Side> barred = owner.stations().getBarredArrivals(tile);

        if (barred.isEmpty()) return out;

        for (Side side : owner.stations().arrivalSides(tile)) out.add(new TileAnnotation.Arrival(side, !barred.contains(side)));

        return out;
    }

    /** Whether this square is a link autonomy leaves alone: still a link, and switched off. */
    public boolean isDisabledLink(TileKey tile)
    {
        if (owner.graph == null || tile == null) return false;

        LayoutDiagramComponent component = owner.graph.getTiles().get(tile);

        return component != null && TilePorts.hasPortal(component.getType())
            && owner.store.isPortalDisabled(tile);
    }

    /**
     * The road a Point's badge is drawn on: its sensor's contact road (`TilePorts.contactRoad`, MT-712), else the
     * first; null where the square has none in the graph.
     */
    public Route stationRoad(TileKey tile)
    {
        LayoutDiagramComponent square = owner.graph == null ? null : owner.graph.getTiles().get(tile);

        if (square != null && square.isFeedback())
        {
            Route contact = TilePorts.contactRoad(square.getType(), square.getOrientation());

            Map<RouteId, Route> routes = owner.graph.getRoutes(tile);

            for (Route road : routes == null ? Collections.<Route>emptyList() : routes.values())
            {
                if (contact != null && (road.getA() == contact.getA() && road.getB() == contact.getB()
                    || road.getA() == contact.getB() && road.getB() == contact.getA()))
                {
                    return road;
                }
            }
        }

        return firstRoute(tile);
    }

    /** Whether a square is one of the four curved types, whose arrows lie along their chords (MT-712). */
    public boolean isCurveSquare(TileKey tile)
    {
        LayoutDiagramComponent square = owner.graph == null ? null : owner.graph.getTiles().get(tile);

        if (square == null) return false;

        LayoutDiagramComponent.componentType type = square.getType();

        return type == LayoutDiagramComponent.componentType.CURVE
            || type == LayoutDiagramComponent.componentType.DOUBLE_CURVE
            || type == LayoutDiagramComponent.componentType.FEEDBACK_CURVE
            || type == LayoutDiagramComponent.componentType.FEEDBACK_DOUBLE_CURVE;
    }

    /** The tile's first route, where a non-sensor's badge is drawn. */
    private Route firstRoute(TileKey tile)
    {
        Map<RouteId, Route> routes = owner.graph == null ? null : owner.graph.getRoutes(tile);

        return routes == null || routes.isEmpty() ? null : routes.values().iterator().next();
    }

    /** Every route of a tile, so the panel can offer a switch's branches individually. */
    public Map<RouteId, Route> getRoutes(TileKey tile)
    {
        return owner.graph == null ? new LinkedHashMap<RouteId, Route>() : owner.graph.getRoutes(tile);
    }
}
