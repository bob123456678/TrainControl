package org.traincontrol.automation;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.traincontrol.base.Locomotive;
import java.util.HashMap;
import java.util.Map.Entry;
import java.util.HashSet;
import java.util.LinkedHashMap;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.LinkedList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Where each standing train's body lies: the walk behind every standing or running train, one train's tail, and
 * whether a tail lies on a piece of track.
 *
 * The railway keeps its fields, its monitor and every `synchronized` method.  Nothing here takes a lock: the walks run
 * under the railway's monitor where their callers hold it, and a call back into the railway re-enters it.
 */
public final class StandingTrains
{
    private final Layout owner;

    StandingTrains(Layout owner)
    {
        this.owner = owner;
    }

    /**
     * The end by which a train came into this square along a rail of its road, or null where the road does not lead on: at
     * rest by the side recorded, behind that straight on from the rail walked last, not past a turn.  A road given on a
     * one-way rail laid the other way comes in at its start.
     */
    private Point cameInAt(Edge rail, Point here, String side, Edge walkedLast)
    {
        Point end = rail.getEnd().isSamePlaceAs(here) ? rail.getEnd() : rail.getStart();

        return end.isSamePlaceAs(here) && (walkedLast != null ? goesOn(rail, end, walkedLast, here)
            : side == null || side.equalsIgnoreCase(entrySideOf(rail, end))) ? end : null;
    }

    /** One square, whatever copy of it this is: the block a split square's copies share, or the Point's own name. */
    private static String placeKey(Point point)
    {
        // A turning copy runs on the lane of the copy it turns and is the same road.  A square's two arrival sides are
        // its two ends, which a balloon reaches from one junction by different track: a split, where the tail stops.
        if (point.getBlock() == null) return "point " + point.getName();

        String lane = point.getName() == null ? "" : point.getName().replace(", reverse)", ")").replace(" (reverse)", "");

        return "block " + point.getBlock() + " lane " + lane;
    }

    /**
     * Whether the walk has been on this square under any of its names: `walked` holds Point names and a split square is
     * several Points, so a name test would call a sibling copy new ground.
     */
    private boolean walkedAPlaceLike(Point point, Set<String> walked)
    {
        if (point == null) return false;

        if (walked.contains(point.getName())) return true;

        for (String name : walked)
        {
            Point there = owner.getPoint(name);

            if (there != null && there.isSamePlaceAs(point)) return true;
        }

        return false;
    }

    /** The one walk behind both answers above, so the two can never disagree about where a tail is. */
    void walkStandingTrains(Map<Edge, Locomotive> covered, Map<String, Locomotive> places)
    {
        walkStandingTrains(covered, places, null);
    }

    /**
     * The same walk, over only the trains asked for: its own tail is no obstacle (behaviour/tail.md 5c).
     */
    void walkStandingTrains(Map<Edge, Locomotive> covered, Map<String, Locomotive> places,
        java.util.function.Predicate<Locomotive> which)
    {
        // ONE TAIL PER TRAIN, AND A RUNNING ONE IS ANCHORED WHERE IT IS (MT-438): a locked path reserves every point on
        // it, so walking a tail from each anchored phantom claims at a destination the train has not reached.
        Set<Locomotive> alreadyWalked = new LinkedHashSet<>();

        for (Point standing : owner.points.values())
        {
            Locomotive loc = standing.getCurrentLocomotive();

            if (loc == null || loc.getTrainLength() == null || loc.getTrainLength() <= 0) continue;

            if (which != null && !which.test(loc)) continue;

            // ONCE EACH: a train that is not running occupies one Point, so only a running one's reserved Points are
            // walked twice.
            if (!alreadyWalked.add(loc)) continue;

            // THE PATH IT IS TAKING, WHICHEVER MAP HOLDS IT YET: `configureAndLockPath` reserves every Point before
            // `activeLocomotives` is written, so in that window the locomotive holds several Points and has no path
            // here (`getActiveAccs` has the same union).  The claims first, see `pathHeldBy`.
            List<Edge> running = owner.explanations().pathHeldBy(loc);

            // ANCHORED AT THE HEAD, not at another Point it has reserved.
            Point anchor = running == null || running.isEmpty() ? standing : theHeadOfTheRun(loc, running);
            Map.Entry<String, List<Edge>> tail = tailAt(loc, anchor);

            // EVERY SQUARE THE BODY LIES OVER IS CHARGED, the one it stands on first (OB-278), so a running train
            // anchored at a milestone and a train at rest at its destination are walked alike.
            walkTail(anchor, loc, tail.getKey(), tail.getValue(), covered, places, null);
        }
    }

    /**
     * The side a train came to a point of its trip by and the road behind it there, else what the point records (MT-438):
     * under way, and what a journey leaves its train with, arrived or failed part way (OB-493) or let go of (OB-718).
     */
    public Map.Entry<String, List<Edge>> tailAt(Locomotive loc, Point at)
    {
        Trip trip = owner.trips.get(loc);
        List<Edge> driven = whatItHasDriven(owner.explanations().pathHeldBy(loc, trip), at, owner.getReachedMilestones(loc));
        List<Edge> before = trip == null ? null : trip.roadBefore;

        // Its start, given back since, records nothing
        if (trip != null && driven.isEmpty() && at == trip.path.get(0).getStart() && !loc.equals(at.getCurrentLocomotive()))
            return new AbstractMap.SimpleImmutableEntry<>(trip.sideBefore, before);

        if (driven.isEmpty()) return new AbstractMap.SimpleImmutableEntry<>(at.getArrivedFrom(), at.getArrivedAlong());

        Edge last = driven.get(driven.size() - 1);

        return new AbstractMap.SimpleImmutableEntry<>(entrySideOf(last, last.getEnd()), roadBehind(before, driven));
    }

    /**
     * The road behind a train standing at a point: the one recorded, if it came by that side, else the rails it is sure to
     * lie on however long it is made (OB-715); null for none.
     */
    List<Edge> roadRecordedAt(Point start, Locomotive loc)
    {
        if (!loc.equals(start.getCurrentLocomotive())) return null;

        List<Edge> road = start.getArrivedAlong();
        String side = start.getArrivedFrom();
        Edge last = road == null || road.isEmpty() ? null : road.get(road.size() - 1);

        if (side == null || last != null && side.equalsIgnoreCase(entrySideOf(last, last.getEnd()))) return road;

        return loc.getTrainLength() == null ? null
            : walkOneTail(copyItCameInto(start, side), loc, Integer.MAX_VALUE, side, null, new HashMap<>(), new HashMap<>(), null);
    }

    /**
     * The road behind a train over its trips (OB-695): this one and, in front, the road before back to a turn or to a place
     * met twice.  Whole, not only what its cars reach: its length can be raised (OB-717).
     */
    static List<Edge> roadBehind(List<Edge> before, List<Edge> driven)
    {
        if (before == null) return driven;

        List<Edge> road = new ArrayList<>(before);
        road.addAll(driven);

        int from = road.size();
        Set<Object> been = new HashSet<>();

        while (from > 0 && been.add(placeOf(road.get(from - 1).getEnd())) && (from == road.size()
            || goesOn(road.get(from - 1), road.get(from - 1).getEnd(), road.get(from), road.get(from).getStart()))) from--;

        return road.subList(Math.min(from, before.size()), road.size());
    }

    /** Whether a train that came to a square by the one edge goes on by the other, not turned between them. */
    private static boolean goesOn(Edge in, Point inAt, Edge out, Point outAt)
    {
        // By the track: a train turned twice leaves from a turning copy.  A graph with no copies has only the point to ask
        return inAt.isSamePlaceAs(outAt) && (outAt.getBlock() != null || isPlainCopy(outAt))
            && !LaterSensors.tileBeside(in, inAt).equals(LaterSensors.tileBeside(out, outAt));
    }

    /**
     * Where a running train is now: its last milestone, by place (MT-438).  Falls back to the Point of the path's first
     * edge where nothing has been reported yet.
     */
    private Point theHeadOfTheRun(Locomotive loc, List<Edge> path)
    {
        Point reached = lastMilestone(loc);

        // ITS OWN FALLBACK, not `whereTheTrainIs`'s, which would hand back one of the reservations the path just took.
        return reached != null ? reached : path.get(0).getStart();
    }

    /**
     * The part of a path a train has driven, to its last visit of the head: a trip has one milestone for each edge's end,
     * after the start's (OB-651).  Empty where nothing is driven yet, or the milestones are another path's.
     */
    private List<Edge> whatItHasDriven(List<Edge> path, Point head, List<Point> milestones)
    {
        int driven = path == null || milestones == null ? 0 : milestones.lastIndexOf(head);

        if (driven < 1 || driven > path.size() || path.get(driven - 1).getEnd() != head) return new ArrayList<>();

        return new ArrayList<>(path.subList(0, driven));
    }

    /**
     * One standing train's tail, its side and road handed in so the Return Home planner can ask about an imagined train.
     * A turn moves a train to another copy of its square and not its cars, so it is walked from the copy it came into,
     * and from its own, whose rail out names squares the rail in does not (OB-711).
     *
     * @return the rails it is sure to lie on, in the order a train drives them
     */
    List<Edge> walkTail(Point standing, Locomotive loc, String arrivedFrom, List<Edge> arrivedAlong,
        Map<Edge, Locomotive> covered, Map<String, Locomotive> places, TrainFit.Body body)
    {
        Point into = copyItCameInto(standing, arrivedFrom);
        List<Edge> rails = walkOneTail(into, loc, loc.getTrainLength(), arrivedFrom, arrivedAlong, covered, places, body);
        if (into == standing || rails.isEmpty()) return rails;

        // Out only by the rail to where it came from: any other is a guess (OB-739)
        Point from = rails.get(rails.size() - 1).getStart();
        for (Edge out : owner.getNeighbors(standing))
        {
            if (out.getEnd().isSamePlaceAs(from) && arrivedFrom.equalsIgnoreCase(entrySideOf(out, standing)))
                walkOneTail(standing, loc, loc.getTrainLength(), arrivedFrom, Collections.singletonList(out), covered, places, body);
        }
        return rails;
    }

    /** The copy of this square that rails reach by this side: itself where one does, or where none does. */
    private Point copyItCameInto(Point standing, String side)
    {
        Point into = standing;
        for (Edge rail : owner.edges.values())
        {
            Point end = rail.getEnd();
            if (side == null || !end.isSamePlaceAs(standing) || !side.equalsIgnoreCase(entrySideOf(rail, end))) continue;
            if (end == standing) return standing;
            into = end;
        }
        return into;
    }

    /**
     * The walk from one copy of the square, also recording how far behind the head each claimed place begins (OB-294),
     * for whyItWouldMeetItsOwnTail.
     */
    private List<Edge> walkOneTail(Point standing, Locomotive loc, int remaining, String arrivedFrom, List<Edge> arrivedAlong,
        Map<Edge, Locomotive> covered, Map<String, Locomotive> places, TrainFit.Body body)
    {
        Point here = standing;

        Set<String> walked = new LinkedHashSet<>();

        walked.add(here.getName());

        // WHAT THIS TRAIN HAS ALREADY PAID FOR: two hops share the square the walk turned at; charged twice, the tail
        // stops short and the track under its back end is claimed by nobody.
        Set<String> spent = new LinkedHashSet<>();

        // The rails of its road not walked yet, and the one walked last
        int along = arrivedAlong == null ? 0 : arrivedAlong.size();
        Edge last = null;
        LinkedList<Edge> rails = new LinkedList<>();
        boolean sure = true;

        while (remaining > 0)
        {
            // EVERY WAY IN, in both directions: a tail is not directional (the graph encodes facing as one-way edges,
            // and a TURNED train lies across track no incoming edge names, e.g. a 2-8-4 turned to face east has its
            // tail on the westbound rail), so every edge touching this point is a candidate and `arrivedFrom` picks.
            List<Edge> back = owner.getNeighborsAndIncoming(here);

            if (back == null || back.isEmpty()) break;

            Edge segment = null;
            Point cameIn = along == 0 ? null : cameInAt(arrivedAlong.get(along - 1), here, arrivedFrom, last);

            // THE ROAD IT DROVE, RAIL BY RAIL (MT-335), over the very copies it was on: at a station trains may turn at, no
            // rail leads on from the others (OB-714).  Where the road ends, the graph says what it can.
            if (cameIn != null)
            {
                segment = arrivedAlong.get(--along);
                here = cameIn;
            }
            else if (last == null && arrivedFrom != null)
            {
                // The first rail arriving by that side, kept in case none comes from a plain copy (below).
                Edge arriving = null;

                for (Edge candidate : back)
                {
                    Point other = candidate.getStart() == here
                        ? candidate.getEnd() : candidate.getStart();

                    if (other == null) continue;

                    // THE BUILD'S SIDE where there is one (`entrySideOf`): the written value and this comparison must
                    // come from the same place.
                    String cameInBy = entrySideOf(candidate, here);

                    if (cameInBy == null
                        || !arrivedFrom.equalsIgnoreCase(cameInBy))
                    {
                        continue;
                    }

                    // AND THE COPY THAT ARRIVES HERE, where the rail is written both ways: at a berth both `Edge`
                    // objects can report the same way in, `getNeighborsAndIncoming` lists OUTGOING ones first, and the
                    // copy running away from the berth never reaches the berth itself, leaving the square a train
                    // stands on claimed by nobody.  The train arrived along the copy that ENDS here; the other is still
                    // taken when there is no arriving one, as at a square a train was turned on.
                    //
                    // AND FROM THE NEIGHBOR'S PLAIN COPY: where trains may turn, its plain and turning copies both have
                    // a rail in here, and every rail from the turning copy leads back here, so the walk would stop at
                    // it.  The plain copy first, the rule `copyFacing` and `placementCopy` use.
                    if (candidate.getEnd() == here)
                    {
                        if (isPlainCopy(candidate.getStart()))
                        {
                            segment = candidate;
                            arriving = null;

                            break;
                        }

                        if (arriving == null) arriving = candidate;

                        continue;
                    }

                    if (segment == null) segment = candidate;
                }

                // No arriving rail from a plain copy: the first arriving rail, over one running away.
                if (arriving != null) segment = arriving;

                // NO ROAD, AND THE RAILS BY THAT SIDE PART BEHIND THE PLATFORM: STOP AT THE SWITCH (MT-477; Adam: "stop
                // at the switch").  The side rule would take the first rail and claim track the train may not be on; so
                // the squares every such rail shares are claimed, up to and including the switch.
                // Every rail arriving by that side - gathered apart from the loop above, which stops at the first.
                List<Edge> arrivingBySide = new ArrayList<>();
                for (Edge candidate : back)
                {
                    if (candidate.getEnd() != here || candidate.getStart() == null) continue;

                    String cameInBy = entrySideOf(candidate, here);

                    if (cameInBy != null && arrivedFrom.equalsIgnoreCase(cameInBy)) arrivingBySide.add(candidate);
                }

                if (claimUpToWhereTheRailsPart(arrivingBySide, loc, places, spent, remaining, body))
                {
                    if (body != null) for (Edge rail : arrivingBySide) body.ways.add(body.cameBy(rail, remaining));
                    break;
                }

                // Not all measured: the first is taken here, which is a guess, and is no part of a road (OB-715)
                for (Edge rail : arrivingBySide) sure &= rail.getStart().isSamePlaceAs(arrivingBySide.get(0).getStart());

                // Recorded, but naming a side no track leaves by (stale after an edit): guessing would block the wrong
                // rail.
                if (segment == null) break;
            }
            else
            {
                // THE FORK RULE, for every later hop and for a train nobody told us about.  One way back means the tail
                // certainly lies there; several means the graph cannot say, and blocking either would stop a train that
                // could have run.  Counted over DISTINCT neighbors: a square joined to one other by a pair of one-way
                // rails is one way back.
                Set<String> neighbours = new LinkedHashSet<>();

                for (Edge candidate : back)
                {
                    Point other = candidate.getStart() == here
                        ? candidate.getEnd() : candidate.getStart();

                    if (other == null) continue;

                    // NOT THE WAY WE CAME: counting it would make every ordinary tile a fork.  BY PLACE: the walk has
                    // been on a split square if it has been on any of its copies.
                    if (walkedAPlaceLike(other, walked)) continue;

                    // COUNTED BY PLACE.  Adam's rule is to stop where the track SPLITS ("end locking at the switch"); a
                    // square's lane copy and turning copy are one piece of track.
                    if (neighbours.add(placeKey(other))) segment = candidate;
                }

                // The one way there is may lead off ahead, where it did not come from (OB-746)
                boolean ahead = neighbours.size() == 1 && last != null
                    && LaterSensors.tileBeside(segment, here).equals(LaterSensors.tileBeside(last, here));
                if (neighbours.size() != 1 || ahead)
                {
                    // Whichever way it came, it lies on the squares every way in shares (OB-715), or on the one way there is,
                    // whatever leads off ahead (OB-738), or from a place it has been on: almost as long as its loop (OB-716)
                    List<Edge> ways = last == null || last.getStart() != here ? new ArrayList<>() : waysInto(here, last);

                    if (ways.size() != 1)
                    {
                        // On this square itself it may lie still
                        if (ahead && segment.getEnd() == here && !segment.getPlaceIds().isEmpty())
                        {
                            String own = segment.getPlaceIds().get(segment.getPlaceIds().size() - 1);
                            reachedAt(body, own, loc.getTrainLength() - remaining);
                            places.put(own, loc);
                        }
                        claimUpToWhereTheRailsPart(ways, loc, places, spent, remaining, body);
                        if (!sure && body != null) body.legs.clear();
                        break;
                    }

                    segment = ways.get(0);
                }

                // AT THE SQUARE IT STANDS ON, THE RAIL THAT ARRIVES THERE: `getNeighborsAndIncoming` lists rails
                // LEAVING a Point first, whose places begin after the standing square, so it would be neither claimed
                // nor spent and the tail would reach one square further back than the train lies.  The arriving rail is
                // read from the end, the square spent first.
                if (last == null && segment != null && segment.getEnd() != here)
                {
                    Point towards = segment.getStart() == here ? segment.getEnd() : segment.getStart();

                    Edge fromATwin = null;

                    for (Edge candidate : back)
                    {
                        if (candidate.getEnd() == here && candidate.getStart() != null
                            && candidate.getStart().isSamePlaceAs(towards))
                        {
                            // THE PLAIN COPY FIRST, as the side rule above takes it.
                            if (isPlainCopy(candidate.getStart()))
                            {
                                segment = candidate;
                                fromATwin = null;

                                break;
                            }

                            if (fromATwin == null) fromATwin = candidate;
                        }
                    }

                    if (fromATwin != null) segment = fromATwin;
                }
            }

            // THE SQUARE IT STANDS ON, WHERE THE RAIL TAKEN DOES NOT ARRIVE AT IT, is read off a rail that does arrive
            // here, at whichever copy (OB-750), claimed and spent first, and only where that place is provably this square (OB-278).
            if (last == null && segment.getEnd() != here && here.getBlock() != null)
            {
                for (Edge arriving : owner.edges.values())
                {
                    if (!arriving.getEnd().isSamePlaceAs(here)) continue;

                    List<String> in = arriving.getPlaceIds();
                    List<Integer> inSpans = arriving.getPlaceLengths();

                    if (in.isEmpty() || in.size() != inSpans.size()) continue;

                    String own = in.get(in.size() - 1);

                    if (!StandingTrains.isTheSquareOf(own, here)) continue;

                    reachedAt(body, own, loc.getTrainLength() - remaining);

                    places.put(own, loc);

                    if (spent.add(own)) remaining -= Math.max(0, inSpans.get(inSpans.size() - 1));

                    break;
                }

                // A train no longer than its own square lies on nothing behind it.
                if (remaining <= 0) break;
            }

            if (sure) rails.addFirst(segment);

            // THE MEASUREMENT RULE.  Nothing can be said about an unmeasured segment; one answered 0 throughout is
            // measured, at no length (`Edge.isMeasured`): claimed, free, and the walk goes on behind it (OB-278).
            if (segment.getLength() <= 0 && !segment.isMeasured()) break;

            // BOTH DIRECTIONS OF THE SAME RAIL: the graph writes a rail as two `Edge` objects and `isPathClear` looks
            // the covered set up by Edge identity, so covering A -> B alone left B -> A clear (`behaviour/tail.md` 5c:
            // a tail fouls the rail whichever way traffic runs).  On a built graph the two directions usually run
            // between different COPIES of the squares, so the reverse rail is refused by place instead
            // (`anotherTailOn`).
            covered.put(segment, loc);

            for (Edge sameRail : owner.edges.values())
            {
                if (sameRail == segment) continue;

                if (sameRail.getStart() == segment.getEnd()
                    && sameRail.getEnd() == segment.getStart())
                {
                    covered.put(sameRail, loc);
                }
            }

            // AND HOW FAR ALONG IT THE TAIL REACHES (OB-207): spend the remaining length across the edge's places from
            // the end the tail comes in by.  A place is claimed BEFORE its length is spent, so an unmeasured place the
            // train lies over is claimed too.
            List<String> ids = segment.getPlaceIds();

            List<Integer> spans = segment.getPlaceLengths();

            // What the places walk charged: negative until they are walked, so the edge's own length stands in for a
            // configuration that does not carry them.
            int chargedHere = -1;

            if (!ids.isEmpty() && ids.size() == spans.size())
            {
                boolean fromTheEnd = (segment.getEnd() == here);

                int left = remaining;

                chargedHere = 0;

                for (int step = 0; step < ids.size(); step++)
                {
                    int at = fromTheEnd ? ids.size() - 1 - step : step;

                    reachedAt(body, ids.get(at), loc.getTrainLength() - left);

                    places.put(ids.get(at), loc);

                    // THE SQUARE THE TRAIN STANDS ON IS SPENT FIRST, like every square behind it (OB-278; Adam: "the 2
                    // length tile with the s88 consumes 2 units of the train").  The station's SIZE is the allowance
                    // `whyTooLongForThisRoute` asks; the length measured on the square is rail.  AND NOT TWICE: the
                    // square the walk turned at is the end of the last edge and a place on this one.
                    if (!spent.add(ids.get(at))) continue;

                    left -= Math.max(0, spans.get(at));

                    chargedHere += Math.max(0, spans.get(at));

                    if (left <= 0) break;
                }
            }

            // ONE BUDGET, NOT TWO: what the finer places walk charged IS what the hop costs; the edge's own length is
            // kept for a configuration that carries no places.
            remaining -= chargedHere >= 0 ? chargedHere : segment.getLength();

            Point next = segment.getStart() == here ? segment.getEnd() : segment.getStart();

            // A loop of track would otherwise be walked for ever by a long enough train.
            if (next == null || !walked.add(next.getName())) break;

            here = next;
            last = segment;
        }

        return rails;
    }

    /** The rails by which a train may have come to this point that went on by this one: one for each piece of track,
     * from a plain copy where there is one (OB-738). */
    private List<Edge> waysInto(Point here, Edge wentOn)
    {
        Map<Object, Edge> ways = new LinkedHashMap<>();

        for (Edge way : owner.getIncomingEdges(here))
        {
            if (goesOn(way, here, wentOn, here)) ways.merge(way.getPlaceIds().isEmpty() ? placeKey(way.getStart())
                : placeOf(way.getStart()) + " over " + way.getPlaceIds(), way, (a, b) -> isPlainCopy(a.getStart()) ? a : b);
        }

        return new ArrayList<>(ways.values());
    }

    /** The tail a train would leave standing at the end of this road, its side the road's last rail (OB-228). */
    void tailAlong(Point standing, Locomotive loc, List<Edge> road, Map<Edge, Locomotive> covered,
        Map<String, Locomotive> places)
    {
        if (standing == null || loc == null || loc.getTrainLength() == null || loc.getTrainLength() <= 0) return;

        if (road == null || road.isEmpty()) return;

        walkTail(standing, loc, entrySideOf(road.get(road.size() - 1), standing), road, covered, places, null);
    }

    /**
     * The train, other than the one being routed, whose tail lies over metal this edge runs on, or null: by place, so
     * every copy and both directions of a rail answer alike.
     */
    static Locomotive anotherTailOn(Edge edge, Locomotive mover, Map<String, Locomotive> claimed)
    {
        for (String place : edge.getPlaceIds())
        {
            Locomotive on = claimed.get(place);

            if (on != null && !on.equals(mover)) return on;
        }

        return null;
    }

    /** Whether a named locomotive's tail lies over any of the metal this edge runs on (OB-207). */
    static boolean tailLiesOn(Edge edge, Locomotive who, Map<String, Locomotive> claimed)
    {
        for (String place : edge.getPlaceIds())
        {
            if (who.equals(claimed.get(place))) return true;
        }

        return false;
    }

    /** Claims the rails' shared squares up to where they part (MT-477), with the leg of each that all of them take (OB-752). */
    static boolean claimUpToWhereTheRailsPart(List<Edge> rails, Locomotive loc, Map<String, Locomotive> places,
        Set<String> spent, int remaining, TrainFit.Body body)
    {
        Set<List<String>> roads = new LinkedHashSet<>();

        for (Edge rail : rails)
        {
            List<String> ids = rail.getPlaceIds();

            if (ids.isEmpty() || ids.size() != rail.getPlaceLengths().size() || !rail.isMeasured()) return false;

            // The square it starts on too: a switch may have the sensors right on its legs
            List<String> road = new ArrayList<>(ids);
            road.add(0, "from " + placeOf(rail.getStart()));
            roads.add(road);
        }

        if (roads.size() < 2) return false;

        List<String> ids = rails.get(0).getPlaceIds();
        List<Integer> spans = rails.get(0).getPlaceLengths();

        int left = remaining;

        for (int step = 0; step < ids.size() && left > 0; step++)
        {
            int at = ids.size() - 1 - step;

            String place = ids.get(at);

            for (List<String> road : roads)
            {
                if (road.size() <= step || !road.get(road.size() - 1 - step).equals(place)) return true;
            }

            reachedAt(body, place, loc.getTrainLength() - left);
            Set<Set<String>> legs = new LinkedHashSet<>();
            if (body != null) for (Edge rail : rails) legs.add(TrainFit.legsAt(rail, rail.getPlaceIds().size() - 1 - step));
            if (legs.size() == 1) body.legs.put(place, legs.iterator().next());

            places.put(place, loc);

            if (spent.add(place)) left -= Math.max(0, spans.get(at));
        }

        return true;
    }

    /**
     * Records how far behind the head a claimed place begins, the first time it is claimed (OB-294); `body` is null
     * when nobody asked.
     */
    private static void reachedAt(TrainFit.Body body, String place, int behindTheHead)
    {
        if (body != null) body.reach.putIfAbsent(place, behindTheHead);
    }

    /**
     * Whether a Point is a copy trains pass through without turning.  The build emits the turning copy of a square as a
     * terminus, so this tells a plain copy from its turning twin (as `SetupTrains.copyFacing` and `placementCopy`
     * do).
     */
    private static boolean isPlainCopy(Point point)
    {
        return point != null && !point.isTerminus() && !point.isReversing();
    }

    /**
     * Where each train under way is last known to be: the last station on its path whose sensor it tripped, or where it
     * set off.  No two trains are kept on one square (keptApart).  Read without the railway's monitor: the maps are
     * concurrent.
     *
     * @return each train under way, or still locking its path, against that point; a copy
     */
    public Map<Locomotive, Point> getLastPointsReached()
    {
        Map<Locomotive, Point> out = new HashMap<>();

        // Still locking its path: points reserved, none reached
        owner.runs().claimedPaths().forEach((loc, path) -> { if (!path.isEmpty()) out.put(loc, path.get(0).getStart()); });

        for (Entry<Locomotive, List<Edge>> running : owner.activeLocomotives.entrySet())
        {
            Point known = this.lastKnownPoint(owner.getReachedMilestones(running.getKey()), running.getValue());

            if (known != null) out.put(running.getKey(), known);
        }

        return this.keptApart(out);
    }

    /**
     * Keeps trains under way apart: none on a standing train's square, no two on one square (any copy).  A train that
     * cannot keep its point takes the first station ahead it holds that is free, or one whose holder can itself move
     * on, along the chain; with nothing left it stays.  Ties go by name, not map order.
     */
    private Map<Locomotive, Point> keptApart(Map<Locomotive, Point> read)
    {
        Set<Object> standing = new HashSet<>();

        for (Point p : owner.getPoints())
        {
            Locomotive there = p.getCurrentLocomotive();

            if (there != null && !read.containsKey(there)) standing.add(placeOf(p));
        }

        List<Locomotive> order = new ArrayList<>(read.keySet());

        order.sort((x, y) ->
        {
            boolean xOwn = read.get(x).getCurrentLocomotive() == x;
            boolean yOwn = read.get(y).getCurrentLocomotive() == y;

            if (xOwn != yOwn) return xOwn ? -1 : 1;

            return String.valueOf(x.getName()).compareTo(String.valueOf(y.getName()));
        });

        Map<Locomotive, Point> out = new HashMap<>();
        Map<Object, Locomotive> keptThere = new HashMap<>();
        List<Locomotive> goingOn = new ArrayList<>();

        for (Locomotive loc : order)
        {
            Object place = placeOf(read.get(loc));

            if (standing.contains(place) || keptThere.containsKey(place))
            {
                goingOn.add(loc);
            }
            else
            {
                out.put(loc, read.get(loc));
                keptThere.put(place, loc);
            }
        }

        for (Locomotive loc : goingOn)
        {
            if (!this.movedOn(loc, read.get(loc), standing, keptThere, out, new HashSet<Locomotive>()))
            {
                out.put(loc, read.get(loc));
            }
        }

        return out;
    }

    /**
     * Moves a train on to a station ahead that it holds, if the whole chain of kept trains can move; `moving` stops
     * loops.
     */
    private boolean movedOn(Locomotive loc, Point from, Set<Object> standing, Map<Object, Locomotive> keptThere,
        Map<Locomotive, Point> out, Set<Locomotive> moving)
    {
        if (!moving.add(loc)) return false;

        List<Point> ahead = this.stationsAheadItHolds(loc, from);

        Point chosen = null;

        for (Point station : ahead)
        {
            Object place = placeOf(station);

            if (chosen == null && !standing.contains(place) && !keptThere.containsKey(place)) chosen = station;
        }

        for (Point station : chosen != null ? Collections.<Point>emptyList() : ahead)
        {
            Object place = placeOf(station);
            Locomotive other = keptThere.get(place);

            if (chosen == null && other != null && !standing.contains(place)
                && this.movedOn(other, out.get(other), standing, keptThere, out, moving))
            {
                chosen = station;
            }
        }

        if (chosen == null) return false;

        Point was = out.get(loc);

        if (was != null && keptThere.get(placeOf(was)) == loc) keptThere.remove(placeOf(was));

        out.put(loc, chosen);
        keptThere.put(placeOf(chosen), loc);

        return true;
    }

    /** The square a point is part of: the block its copies share, or the point itself where it has none. */
    private static Object placeOf(Point point)
    {
        return point.getBlock() != null ? "block:" + point.getBlock() : point;
    }

    /** The stations after its last visit of this point (OB-726) that the train still holds, in path order. */
    private List<Point> stationsAheadItHolds(Locomotive loc, Point from)
    {
        List<Point> ahead = new ArrayList<>();
        List<Edge> path = owner.explanations().pathHeldBy(loc);

        if (path == null) return ahead;

        List<Point> reached = owner.getReachedMilestones(loc);
        int at = reached == null ? 0 : Math.max(0, reached.lastIndexOf(from));
        boolean past = false;

        for (Edge e : path.subList(Math.min(at, path.size()), path.size()))
        {
            if (e.getStart() == from) past = true;

            if (!past) continue;

            Point end = e.getEnd();

            if (end.getCurrentLocomotive() == loc && (end.isDestination() || owner.journeys().isABarredCopyOfAStation(end)))
            {
                ahead.add(end);
            }
        }

        return ahead;
    }

    /** The last milestone after the start that is a station whose sensor was tripped, else the start; may be null. */
    private Point lastKnownPoint(List<Point> milestones, List<Edge> path)
    {
        if (milestones != null && !milestones.isEmpty())
        {
            for (int i = milestones.size() - 1; i > 0; i--)
            {
                Point reached = milestones.get(i);

                if (reached.hasS88() && (reached.isDestination() || owner.journeys().isABarredCopyOfAStation(reached)))
                {
                    return reached;
                }
            }

            return milestones.get(0);
        }

        return path == null || path.isEmpty() ? null : path.get(0).getStart();
    }

    /** The last Point a run has reported reaching, or null (MT-438). */
    Point lastMilestone(Locomotive loc)
    {
        if (loc == null) return null;

        // Through the accessor, not the field: DiagramMonitor's test double overrides getReachedMilestones.
        List<Point> milestones = owner.getReachedMilestones(loc);

        if (milestones == null || milestones.isEmpty()) return null;

        return milestones.get(milestones.size() - 1);
    }

    /**
     * Where a train's body is (MT-438): its last milestone, else the start of the path it holds, else the Point
     * holding it.  getLocomotiveLocation answers "which Point holds it", and during a run a locked path holds several.
     * Null when nothing holds it.
     */
    public Point whereTheTrainIs(Locomotive loc)
    {
        Point reached = this.lastMilestone(loc);

        if (reached != null) return reached;

        // Then the start of the road it holds: a train that has locked its path has reported nothing yet.
        List<Edge> given = owner.explanations().pathHeldBy(loc);

        if (given != null && !given.isEmpty() && given.get(0).getStart() != null) return given.get(0).getStart();

        return owner.getLocomotiveLocation(loc);
    }

    /**
     * The copy of its destination a train will stand on, on its way or while its route is set (OB-314), or null for a
     * train holding no path: a train that will not turn is moved to the plain copy only on arrival.  Changes nothing.
     */
    public Point copyItWillStandOn(Locomotive loc)
    {
        // Both from one read: a trip that ended between two would leave the route without its answer.
        Trip trip = loc == null ? null : owner.trips.get(loc);
        List<Edge> path = loc == null ? null : owner.explanations().pathHeldBy(loc, trip);

        if (path == null || path.isEmpty()) return null;

        Point end = path.get(path.size() - 1).getEnd();

        Layout.ReversalPolicy policy = trip == null ? null : trip.reversals;

        // Turned: the copy it will face on from, for a turn the operator answered; a plan's turned train stays put.
        if (owner.journeys().turnsOnArrival(end, loc, policy))
        {
            if (policy == null || policy == Layout.ALWAYS_REVERSE) return end;

            Point onto = owner.journeys().copyAfterTheTurn(end, entrySideOf(path.get(path.size() - 1), end));

            return onto != null ? onto : end;
        }

        Point plain = owner.journeys().plainSiblingFor(end, path);

        return plain != null ? plain : end;
    }

    /**
     * Whether a locomotive holds a point only because its locked path runs through it, neither its start nor its
     * destination (OB-315, OB-316).  Includes a path still being locked: the reservation refreshes the signal first.
     */
    boolean onlyPassing(Locomotive loc, Point point)
    {
        // Through pathHeldBy, claims first, as every reader of one train's path.
        List<Edge> path = owner.explanations().pathHeldBy(loc);

        if (path == null || path.isEmpty()) return false;

        if (point == path.get(0).getStart() || point == path.get(path.size() - 1).getEnd()) return false;

        for (Edge e : path)
        {
            if (e.getEnd() == point) return true;
        }

        return false;
    }

    /** A road as the file writes it: [start, end] point-name pairs, in the order driven; null when there is none. */
    public static String namesOfRoad(List<Edge> road)
    {
        if (road == null || road.isEmpty()) return null;

        JSONArray pairs = new JSONArray();

        for (Edge edge : road)
        {
            if (edge == null || edge.getStart() == null || edge.getEnd() == null) return null;

            pairs.put(new JSONArray().put(edge.getStart().getName()).put(edge.getEnd().getName()));
        }

        return pairs.toString();
    }

    /**
     * A road written by namesOfRoad, looked up on this layout (a JSON array of [start, end] point-name pairs, its
     * string form, or null), from after the last edge this layout does not have (OB-717).  Null for none.
     */
    public List<Edge> roadNamed(Object named)
    {
        if (named == null) return null;

        JSONArray pairs;

        try
        {
            pairs = named instanceof JSONArray ? (JSONArray) named : new JSONArray(named.toString());
        }
        catch (JSONException notARoad)
        {
            return null;
        }

        List<Edge> road = new ArrayList<>();

        for (int i = 0; i < pairs.length(); i++)
        {
            JSONArray pair = pairs.optJSONArray(i);
            Edge edge = null;

            try
            {
                if (pair != null && pair.length() == 2) edge = owner.getEdge(pair.optString(0, null), pair.optString(1, null));
            }
            catch (RuntimeException noSuchEdge)
            {
                // as one that is not there
            }

            if (edge == null) road.clear();
            else road.add(edge);
        }

        return road.isEmpty() ? null : road;
    }

    /**
     * Which side of its end point an edge comes in by, for the arrival that writes it and the tail walk that reads it:
     * the build's recorded side, else the compass direction of the neighboring point; null when neither can say.
     */
    public String entrySideOf(Edge edge, Point at)
    {
        if (edge == null || at == null) return null;

        // The stored side describes the END of the edge, so it only answers for a train arriving.
        if (edge.getEnd() == at && edge.getEntrySide() != null) return edge.getEntrySide();

        Point other = edge.getStart() == at ? edge.getEnd() : edge.getStart();

        return other == null ? null : owner.sideTowards(at, other);
    }

    /**
     * Whether a place an edge runs over is the square a Point stands on, compared by tile.  A Point with no block
     * cannot say, so nothing is.
     */
    static boolean isTheSquareOf(String placeId, Point point)
    {
        String block = point == null ? null : point.getBlock();

        if (placeId == null || block == null) return false;

        return tileOf(placeId).equals(tileOf(block));
    }

    /** The tile part of a place or block id; looked for after the last colon, as a page name may contain a slash. */
    static String tileOf(String id)
    {
        int slash = id.indexOf('/', Math.max(0, id.lastIndexOf(':')));

        return slash < 0 ? id : id.substring(0, slash);
    }

    /**
     * Whether this square is a parking berth, by Adam's ruling on FR-060: "For now, we consider anything with
     * autodestination=false and only one way in/out as a parking square."  Ways are counted in squares, not copies.
     * Not the berth rule's gate, which whyABerthCannotHoldIt applies more widely.
     */
    public boolean isParkingSquare(Point square)
    {
        if (square == null || square.isAutoDestination()) return false;

        List<Point> ways = new LinkedList<>();

        for (Point copy : owner.points.values())
        {
            if (!copy.isSamePlaceAs(square)) continue;

            for (Edge touching : owner.getNeighborsAndIncoming(copy))
            {
                Point other = touching.getStart() == copy
                    ? touching.getEnd() : touching.getStart();

                if (other == null || other.isSamePlaceAs(square)) continue;

                boolean known = false;

                for (Point already : ways)
                {
                    if (already.isSamePlaceAs(other)) known = true;
                }

                if (!known) ways.add(other);
            }
        }

        return ways.size() == 1;
    }

    /** Rebuilds the copies from the points in one pass and swaps them in whole, so a missed hook lasts until then. */
    void reindexBlocks()
    {
        Map<String, List<Point>> copies = new ConcurrentHashMap<>();
        for (Point p : owner.points.values()) if (p.getBlock() != null) copies.computeIfAbsent(p.getBlock(),
            b -> new CopyOnWriteArrayList<>()).add(p);
        owner.copiesByBlock = copies;
    }

    /** Moves a Point of this layout from one block's copies to another's; either block may be null. */
    void reblock(Point p, String from, String to)
    {
        if (from != null) owner.copiesByBlock.computeIfPresent(from, (b, copies) ->
            copies.removeIf(c -> c == p) && copies.isEmpty() ? null : copies);
        if (to != null) owner.copiesByBlock.computeIfAbsent(to, b -> new CopyOnWriteArrayList<>()).add(p);
    }

    /** Whoever is standing on a copy of this block, or null. */
    Locomotive locomotiveInBlock(String block)
    {
        if (block == null) return null;

        for (Point other : owner.copiesByBlock.getOrDefault(block, Collections.emptyList()))
        {
            Locomotive there = other.getCurrentLocomotive();

            if (there != null) return there;
        }
        return null;
    }

    /**
     * Whether a train standing here could be sent anywhere at all: some destination is reachable by edges.  A copy of
     * a split square can have somewhere to go and nowhere to be sent.  Occupancy and locking are not considered.
     */
    public boolean canReachAnyDestination(Point from)
    {
        if (from == null) return false;

        Set<Point> seen = new HashSet<>();
        java.util.ArrayDeque<Point> queue = new java.util.ArrayDeque<>();

        seen.add(from);
        queue.add(from);

        while (!queue.isEmpty())
        {
            Point at = queue.poll();

            List<Edge> away = this.owner.getNeighbors(at);

            for (Edge e : away)
            {
                Point end = e.getEnd();

                if (end == null || !seen.add(end)) continue;

                // Somewhere a train can be sent, by the shared clauses only: no locomotive here to ask the rest of.
                if (!end.equals(from) && owner.isSendableDestination(end)) return true;

                // No further than a station trips must end at (FR-111).
                if (!end.isStopOnly()) queue.add(end);
            }
        }

        return false;
    }

    /**
     * Takes every other locomotive off the square this Point belongs to, so two trains are never in one place.  Only
     * from hand placement and the file load: in the shared setter it would sweep a locked path's reservations.
     */
    void clearBlockExcept(Point claiming)
    {
        if (claiming == null) return;

        String block = claiming.getBlock();

        if (block == null) return;

        for (Point other : owner.points.values())
        {
            if (other == claiming) continue;

            if (!block.equals(other.getBlock())) continue;

            Locomotive displaced = other.getCurrentLocomotive();

            if (displaced == null) continue;

            other.setLocomotive(null);

            // Said out loud: the displaced train may now be nowhere on the graph.
            owner.control.logf("autolayout.infoLocomotiveDisplacedFromSquare",
                displaced.getName(), claiming.getName());
        }
    }

    /**
     * Takes a locomotive off every Point except the one claiming it, every copy included.  Not synchronized:
     * setLocomotive holds the Point's monitor, and taking the layout's here would invert the lock order.
     */
    void clearLocomotiveExcept(Locomotive l, Point claiming)
    {
        if (l == null) return;

        for (Point other : owner.points.values())
        {
            if (other == claiming) continue;

            if (l.equals(other.getCurrentLocomotive())) other.setLocomotive(null);
        }
    }
}
