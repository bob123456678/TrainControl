package org.traincontrol.automationui;

import org.traincontrol.base.Locomotive;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;

/** What standing trains cover and block, for the diagram's orange and gray; asked on CoveredTrackRenderer's worker. */
public final class CoveredSquares
{
    private final AutonomySession owner;

    CoveredSquares(AutonomySession owner)
    {
        this.owner = owner;
    }

    /**
     * The diagram tiles a standing train is lying across, for graying out.
     *
     * Asked of the railway: `Layout` decides which edges a train covers, joined back by square, both directions, end
     * squares excluded (the points are technically unoccupied).  Walked only as far as the train's length reaches
     * (MT-309), a subset of what the railway holds, the safe direction.  Where the train IS, not what is unavailable
     * (`tilesBlockedByStandingTrains`).
     *
     * @param running the layout, which is what knows where the trains are
     * @return the squares to draw as covered, empty when nothing is
     */
    public Set<TileKey> tilesCoveredByStandingTrains(Layout running)
    {
        return routesCoveredByStandingTrains(running).keySet();
    }

    /** The same, saying which road of each square the train is on (MT-309): a line is drawn, not the whole tile. */
    public Map<TileKey, Set<RouteId>> routesCoveredByStandingTrains(
        Layout running)
    {
        Map<TileKey, Set<RouteId>> out = new LinkedHashMap<>();

        if (running == null || owner.reducer == null || owner.getStationIndex() == null) return out;

        // By train, as the walk goes back from each, and kept as the reduction's own edges (OB-239): the end squares
        // alone cannot tell two roads between one pair of sensors apart.
        Map<Locomotive, List<GraphReducer.ReducedEdge>> reach = new LinkedHashMap<>();

        for (Map.Entry<Edge, Locomotive> covered
            : running.edgesCoveredByStandingTrains().entrySet())
        {
            Edge edge = covered.getKey();

            if (edge == null || edge.getStart() == null || edge.getEnd() == null) continue;

            GraphReducer.ReducedEdge rail = reducedEdgeOf(edge);

            if (rail == null) continue;

            List<GraphReducer.ReducedEdge> rails = reach.get(covered.getValue());

            if (rails == null)
            {
                rails = new ArrayList<>();

                reach.put(covered.getValue(), rails);
            }

            // Once each: several railway copies of a rail are one reduced edge
            if (!rails.contains(rail)) rails.add(rail);
        }

        for (Map.Entry<Locomotive, List<GraphReducer.ReducedEdge>> train : reach.entrySet())
        {
            walkBackFrom(running, train.getKey(), train.getValue(), out);
        }

        drawTheTrainsThatCoverNoEdge(running, reach.keySet(), out);

        return out;
    }

    /**
     * Draws the trains the walk above cannot (a tail stopping at a fork covers no edge, OB-290) from their claimed
     * places (MT-477), along the road every rail over the claims agrees on (OB-348); where they disagree, no line.
     */
    private void drawTheTrainsThatCoverNoEdge(Layout running,
        Set<Locomotive> drawn, Map<TileKey, Set<RouteId>> out)
    {
        Map<Locomotive, Set<String>> claimedBy = new LinkedHashMap<>();

        for (Map.Entry<String, Locomotive> claim
            : running.placesCoveredByStandingTrains().entrySet())
        {
            if (drawn.contains(claim.getValue())) continue;

            Set<String> claims = claimedBy.get(claim.getValue());

            if (claims == null)
            {
                claims = new HashSet<>();

                claimedBy.put(claim.getValue(), claims);
            }

            claims.add(claim.getKey());
        }

        for (Map.Entry<Locomotive, Set<String>> train : claimedBy.entrySet())
        {
            Set<String> claimed = train.getValue();

            // Every road each claimed square is run along: a step by its route, the arrival square by the side reached.
            Map<TileKey, Set<RouteId>> seen = new LinkedHashMap<>();

            Map<TileKey, Integer> back = new LinkedHashMap<>();

            List<GraphReducer.ReducedEdge> rails = railsATailLiesAlong(running, train.getKey(), claimed);

            // Measured only on rails into the platform; on the every-edge fallback nothing is cut
            boolean fromThePlatform = rails != null;

            for (GraphReducer.ReducedEdge edge : fromThePlatform ? rails : owner.reducer.getEdges())
            {
                List<GraphReducer.Place> places = owner.reducer.placesAlong(edge);

                List<GraphReducer.TileStep> path = edge.getPath();

                // One place per step, then the arrival square: `placesAlong`'s shape.
                if (places.size() != path.size() + 1) continue;

                for (int at = 0; at < places.size(); at++)
                {
                    if (!claimed.contains(places.get(at).getId())) continue;

                    boolean onTheWay = at < path.size();

                    TileKey tile = onTheWay ? path.get(at).getTile() : edge.getEnd();

                    if (tile == null) continue;

                    RouteId road = onTheWay ? path.get(at).getRouteId() : roadOn(edge.getEnd(), edge.getEntrySide());

                    Set<RouteId> roads = seen.get(tile);

                    if (roads == null)
                    {
                        roads = new LinkedHashSet<>();

                        seen.put(tile, roads);
                    }

                    if (road != null) roads.add(road);

                    int behind = places.size() - 1 - at;

                    Integer was = back.get(tile);

                    if (was == null || behind < was) back.put(tile, behind);
                }
            }

            // Nothing past the first square whose road is unknown; a switch every rail crosses on one arm is known.
            int stop = Integer.MAX_VALUE;

            for (Map.Entry<TileKey, Set<RouteId>> square : seen.entrySet())
            {
                if (fromThePlatform && square.getValue().size() > 1) stop = Math.min(stop, back.get(square.getKey()));
            }

            for (Map.Entry<TileKey, Set<RouteId>> square : seen.entrySet())
            {
                if (back.get(square.getKey()) > stop) continue;

                Set<RouteId> roads = out.get(square.getKey());

                if (roads == null)
                {
                    roads = new LinkedHashSet<>();

                    out.put(square.getKey(), roads);
                }

                // One road or none: two would put the train on both legs.
                if (square.getValue().size() == 1) roads.addAll(square.getValue());
            }
        }
    }

    /**
     * The rails a train with no covered edge can lie along (OB-348): every reduced rail into its square, by arrival
     * side where known, over every claimed place, including rails the build leaves out.  Null means every edge.
     */
    private List<GraphReducer.ReducedEdge> railsATailLiesAlong(Layout running,
        Locomotive train, Set<String> claimed)
    {
        Point standing = running.whereTheTrainIs(train);

        TileKey at = standing == null ? null : owner.getStationIndex().squareOf(standing.getName());

        String side = standing == null ? null : standing.getArrivedFrom();

        List<GraphReducer.ReducedEdge> bySide = new ArrayList<>();
        List<GraphReducer.ReducedEdge> overAll = new ArrayList<>();

        boolean sideRunsOverAll = false;

        for (GraphReducer.ReducedEdge edge : at == null ? Collections.<GraphReducer.ReducedEdge>emptyList()
            : owner.reducer.getEdges())
        {
            if (!at.equals(edge.getEnd())) continue;

            Set<String> along = new HashSet<>();

            for (GraphReducer.Place place : owner.reducer.placesAlong(edge)) along.add(place.getId());

            boolean all = along.containsAll(claimed);

            if (all) overAll.add(edge);

            if (side != null && edge.getEntrySide() != null && side.equalsIgnoreCase(edge.getEntrySide().name()))
            {
                bySide.add(edge);

                sideRunsOverAll |= all;
            }
        }

        if (sideRunsOverAll) return bySide;

        return overAll.isEmpty() ? null : overAll;
    }

    /**
     * The tiles standing trains have BLOCKED, for graying (OB-280): the places `Layout.placesCoveredByStandingTrains`
     * claims, as squares.  Whether autonomy is running is the caller's question.
     */
    public Set<TileKey> tilesBlockedByStandingTrains(Layout running)
    {
        return routesBlockedByStandingTrains(running).keySet();
    }

    /**
     * The same, saying which road of each square is blocked (OB-280): grey what routing actually refuses.  Translated
     * by the ids `GraphReducer.placesAlong` built; per road where the place is per road (double curve, overpass), else
     * the whole square, no road named.
     */
    public Map<TileKey, Set<RouteId>> routesBlockedByStandingTrains(Layout running)
    {
        Map<TileKey, Set<RouteId>> out = new LinkedHashMap<>();

        if (running == null || owner.reducer == null || owner.getStationIndex() == null) return out;

        Set<String> claimed = running.placesCoveredByStandingTrains().keySet();

        if (claimed.isEmpty()) return out;

        for (GraphReducer.ReducedEdge edge : owner.reducer.getEdges())
        {
            List<GraphReducer.Place> places = owner.reducer.placesAlong(edge);

            List<GraphReducer.TileStep> path = edge.getPath();

            if (places.size() != path.size() + 1) continue;

            for (int at = 0; at < places.size(); at++)
            {
                String id = places.get(at).getId();

                if (!claimed.contains(id)) continue;

                boolean onTheWay = at < path.size();

                TileKey tile = onTheWay ? path.get(at).getTile() : edge.getEnd();

                Set<RouteId> roads = out.get(tile);

                if (roads == null)
                {
                    roads = new LinkedHashSet<>();

                    out.put(tile, roads);
                }

                // A place naming a road blocks that road; one naming the square, all of it.
                if (onTheWay && id.indexOf('/') >= 0 && path.get(at).getRouteId() != null)
                {
                    roads.add(path.get(at).getRouteId());
                }
            }
        }

        return out;
    }

    /**
     * Paints one train's length back along the edges the railway holds covered (MT-309, OB-239), square by square,
     * spending each square's length until it is used up; unmeasured squares cost nothing.
     */
    private void walkBackFrom(Layout running,
        Locomotive train, List<GraphReducer.ReducedEdge> covered,
        Map<TileKey, Set<RouteId>> out)
    {
        if (train == null || train.getTrainLength() == null) return;

        int remaining = train.getTrainLength();

        if (remaining <= 0) return;

        // Where the train IS (`whereTheTrainIs`), not the first Point of its locked path
        Point standing = running.whereTheTrainIs(train);

        if (standing == null) return;

        TileKey at = owner.getStationIndex().squareOf(standing.getName());

        if (at == null) return;

        Set<TileKey> walked = new LinkedHashSet<>();

        walked.add(at);

        // The standing square is spent first, as the guard spends it (OB-278).
        while (remaining > 0)
        {
            // The next covered edge along (OB-239); `walked` stops a loop of track doubling back.
            GraphReducer.ReducedEdge rail = nextCoveredEdge(covered, at, walked);

            if (rail == null) return;

            TileKey next = at.equals(rail.getEnd()) ? rail.getStart() : rail.getEnd();

            // Sensor squares are drawn too (OB-277); the standing square only once the first hop
            // says which side the body leaves by.
            if (walked.size() == 1)
            {
                markTheSensor(out, at, rail);

                remaining -= owner.store.getTileLength(at);

                if (remaining <= 0) return;
            }

            List<GraphReducer.TileStep> between = stepsFrom(rail, at);

            for (GraphReducer.TileStep step : between)
            {
                Set<RouteId> roads = out.get(step.getTile());

                if (roads == null)
                {
                    roads = new LinkedHashSet<>();

                    out.put(step.getTile(), roads);
                }

                // Null for a portal hop: covered, road unknown.
                if (step.getRouteId() != null) roads.add(step.getRouteId());

                remaining -= owner.store.getTileLength(step.getTile());

                if (remaining <= 0) return;
            }

            // The far end is the next square back, drawn along the road facing the track just walked (OB-277)
            markTheSensor(out, next, rail);

            remaining -= owner.store.getTileLength(next);

            walked.add(next);

            at = next;
        }
    }

    /**
     * The reduction's own edge for a covered railway edge, matched by its places in order (OB-239), or by squares and
     * direction where it carries none; null where none matches (a railway built before a redraw), not drawn.
     */
    private GraphReducer.ReducedEdge reducedEdgeOf(Edge covered)
    {
        TileKey from = owner.getStationIndex().squareOf(covered.getStart().getName());
        TileKey to = owner.getStationIndex().squareOf(covered.getEnd().getName());

        if (from == null || to == null || owner.reducer == null) return null;

        for (GraphReducer.ReducedEdge edge : owner.reducer.getEdges())
        {
            if (!from.equals(edge.getStart()) || !to.equals(edge.getEnd())) continue;

            if (covered.getPlaceIds().isEmpty()) return edge;

            List<String> places = new ArrayList<>();

            for (GraphReducer.Place place : owner.reducer.placesAlong(edge)) places.add(place.getId());

            if (places.equals(covered.getPlaceIds())) return edge;
        }

        return null;
    }

    /**
     * The covered edge the walk goes on along, or null (OB-239): one ending here first (as `Layout.walkOneTail`), then
     * one starting here; never back to a square walked.
     */
    private static GraphReducer.ReducedEdge nextCoveredEdge(List<GraphReducer.ReducedEdge> covered, TileKey at,
        Set<TileKey> walked)
    {
        for (GraphReducer.ReducedEdge edge : covered)
        {
            if (at.equals(edge.getEnd()) && !walked.contains(edge.getStart())) return edge;
        }

        for (GraphReducer.ReducedEdge edge : covered)
        {
            if (at.equals(edge.getStart()) && !walked.contains(edge.getEnd())) return edge;
        }

        return null;
    }

    /**
     * A covered edge's steps, ends excluded, in the order the body lies from this end: the order the length is spent
     * in, each step naming its road (MT-309).
     */
    private static List<GraphReducer.TileStep> stepsFrom(GraphReducer.ReducedEdge rail, TileKey from)
    {
        List<GraphReducer.TileStep> steps = new ArrayList<>();

        for (GraphReducer.TileStep step : rail.getPath())
        {
            if (step.getTile() == null) continue;

            if (step.getTile().equals(rail.getStart()) || step.getTile().equals(rail.getEnd())) continue;

            steps.add(step);
        }

        if (from.equals(rail.getEnd())) Collections.reverse(steps);

        return steps;
    }

    /**
     * Puts a sensor square a train lies on into the covered set with its road (OB-277), or with none for a portal hop.
     * @param rail the covered edge the body lies along there, whose own side names the road (OB-239)
     */
    private void markTheSensor(Map<TileKey, Set<RouteId>> out, TileKey sensor, GraphReducer.ReducedEdge rail)
    {
        Set<RouteId> roads = out.get(sensor);

        if (roads == null)
        {
            roads = new LinkedHashSet<>();

            out.put(sensor, roads);
        }

        RouteId road = roadOn(sensor, sensor.equals(rail.getEnd()) ? rail.getEntrySide() : rail.getExitSide());

        if (road != null) roads.add(road);
    }

    /** Which road of a square uses this side, or null: that edge's own road, even on a double curve (OB-239). */
    private RouteId roadOn(TileKey sensor, Side side)
    {
        if (sensor == null || side == null || owner.graph == null) return null;

        for (Map.Entry<RouteId, Route> road : owner.graph.getRoutes(sensor).entrySet())
        {
            if (road.getValue().getA() == side || road.getValue().getB() == side) return road.getKey();
        }

        return null;
    }
}
