package org.traincontrol.automation;

import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.I18n;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;

/**
 * Why a train cannot start, and why a station is not offered to it or cannot be reached: the sentences Why not Moving?
 * shows (FR-136).
 *
 * Nothing here takes a lock: a caller holding the railway's monitor still holds it.  A call from one of these methods
 * to another stays here, never out through the railway's delegator, which would come straight back.
 */
public final class LayoutExplanations
{
    private final Layout owner;

    LayoutExplanations(Layout owner)
    {
        this.owner = owner;
    }

    /** Why this locomotive cannot leave, for the tier asking (null when it is free to be given a route). */
    public String explainCannotStart(Locomotive loc, boolean byHand)
    {
        if (!byHand) return explainCannotStart(loc);

        // BY HAND, ONLY WHAT STOPS A HAND ROUTE.  A route picked by hand may start from a copy that is no station and
        // from a square switched off while autonomy is not running (`isPathClear` fences both behind `isAutoRunning`),
        // so then they are autonomy's reasons, not the operator's (OB-225).  While autonomy runs they are the hand's
        // too.  The pause is autonomy's alone.
        if (loc == null) return null;

        if (owner.getLocomotiveLocation(loc) == null) return I18n.t("autolayout.why.notOnGraph");

        return owner.isAutoRunning() ? whyTheStartIsRefused(loc)
            : whyItCannotGoOnNorTurn(owner.getLocomotiveLocation(loc), loc);
    }

    /** Why a train may neither carry on out of the copy it stands on nor turn on its square (FR-260), or null. */
    private String whyItCannotGoOnNorTurn(Point at, Locomotive loc)
    {
        return owner.journeys().turningCopyBarring(at, loc) == null || owner.journeys().setsOffFrom(at, loc) != at ? null
            : I18n.f("autolayout.why.startMayNotRunThroughNorTurn", Layout.placeNameOf(at));
    }

    /** The body of `Layout.explainCannotStart(Locomotive)`. */
    String explainCannotStart(Locomotive loc)
    {
        if (loc == null) return null;

        if (loc.isAutonomyPaused()) return I18n.t("autolayout.why.paused");

        String refused = whyTheStartIsRefused(loc);

        if (refused != null) return refused;

        return whyItReachesNoStation(owner.journeys().setsOffFrom(owner.getLocomotiveLocation(loc), loc));
    }

    /**
     * Why autonomy will never start a train standing here: nothing it may choose can be reached from this copy
     * (OB-299).  Autonomy's reason only: a train sent by hand may go to a berth autonomy never chooses.
     *
     * @return the reason, or null where a station can be reached
     */
    String whyItReachesNoStation(Point at)
    {
        if (at == null || owner.standingTrains().canReachAnyDestination(at)) return null;

        // THE OTHER WAY, where it reaches a station: turn it round where a train may be started there; otherwise say
        // why not, and only what would help.
        Point refused = null;

        for (Point other : owner.getPoints())
        {
            if (other == at || !other.isSamePlaceAs(at) || !owner.standingTrains().canReachAnyDestination(other)) continue;

            // The start rules asked of the square a train stands on (`whyNoTrainIsStartedFrom`)
            if (whyNoTrainIsStartedFrom(other) == null) return I18n.f("autolayout.why.startReachesNoStation", Layout.placeNameOf(at));

            if (refused == null) refused = other;
        }

        if (refused != null)
        {
            // Switched off, or no station: autonomy starts no train that way
            if (!owner.journeys().isABarredCopyOfAStation(refused))
            {
                return I18n.f("autolayout.why.startReachesNoStationOtherWayRefused", Layout.placeNameOf(at));
            }

            // BARRED WHERE EVERY TRAIN TURNS: the reason said, and not "open that side": opened there, a terminus
            // reached two ways is the error that refuses the whole setup.
            if (owner.journeys().turnsEveryTrainAt(refused))
            {
                return I18n.f("autolayout.why.startReachesNoStationOtherWayBarredMustTurn", Layout.placeNameOf(at));
            }

            return I18n.f("autolayout.why.startReachesNoStationOtherWayBarred", Layout.placeNameOf(at),
                I18n.t("autosetup.ui.menuArrivalsGroup"));
        }

        // NEITHER WAY: what a reachable station needs - switched on, Can Be Chosen ticked, and the side a train would
        // arrive on open, unless every train turns around there.  The exception is in the words because this sentence
        // does not know which station is meant.
        return I18n.f("autolayout.why.startReachesNoStationEitherWay", Layout.placeNameOf(at),
            I18n.t("autosetup.ui.menuAutoDestination"), I18n.t("autosetup.ui.menuArrivalsGroup"));
    }

    /** The start rules alone - where the train is, and what the square it stands on allows - without the pause. */
    private String whyTheStartIsRefused(Locomotive loc)
    {
        Point at = owner.getLocomotiveLocation(loc);

        if (at == null) return I18n.t("autolayout.why.notOnGraph");

        String stuck = whyItCannotGoOnNorTurn(at, loc);
        return stuck != null ? stuck : whyNoTrainIsStartedFrom(at);
    }

    /**
     * Why autonomy starts no train from this copy of a square, or null where it may: the square's own start rules,
     * asked of a train standing there and of the copy Why not Moving? would turn one round onto - one rule for both.
     */
    String whyNoTrainIsStartedFrom(Point at)
    {
        // FACING THE WAY TRAINS MAY NOT ARRIVE, AT A STATION: named as the square, with what to do - turn it round, or
        // open that side.
        if (owner.journeys().isABarredCopyOfAStation(at))
        {
            // NOT "OPEN THAT SIDE" WHERE EVERY TRAIN TURNS: a terminus reached from two
            // sides is the terminus error, whose own remedy is to close one.
            if (owner.journeys().turnsEveryTrainAt(at)) return I18n.f("autolayout.why.startFacingBarredMustTurn", Layout.placeNameOf(at));

            return I18n.f("autolayout.why.startFacingBarred", Layout.placeNameOf(at), I18n.t("autosetup.ui.menuArrivalsGroup"));
        }

        if (!at.isDestination()) return I18n.f("autolayout.why.startNotStation", Layout.placeNameOf(at));

        if (!at.isActive()) return I18n.f("autolayout.why.startInactive", Layout.placeNameOf(at));

        return null;
    }

    /** Why the right-click menu leaves this station out for this train, or null; Why Not Moving? asks the same. */
    String whyNotOfferedToOperator(Point end, Locomotive loc)
    {
        if (end == null || !end.isActive()) return I18n.t("autolayout.why.inactive");

        if (loc != null && end.excludes(loc)) return I18n.f("autolayout.why.excluded", loc.getName());

        if (loc != null && !loc.isReversible() && strandsATrainThatCannotReverse(end))
        {
            return I18n.f("autolayout.errorTerminusNotAllowedForNonReversibleLoc", loc.getName());
        }

        return null;
    }

    /**
     * A terminus a train that cannot reverse would be stranded at (OB-205), unless it is a berth.  Asks whether any way of
     * standing on the square does not turn a train round, as `isTerminus()` is per copy (MT-367).
     */
    boolean strandsATrainThatCannotReverse(Point end)
    {
        return (end.isTerminus() || end.isReversing())
            && end.isAutoDestination()
            && (!hasAWayThrough(end) || owner.journeys().noCopyFacesOnFromAnyWayIn(end));
    }

    /**
     * Why no route from start to end can hold this train, or null when one can (MT-262): the one refusal that is a
     * fact about the railway, tried over every alternative route.  Free on a railway with no lengths.
     */
    String whyNoRouteFitsTo(Locomotive loc, Point start, Point end)
    {
        if (loc == null || loc.getTrainLength() == null || loc.getTrainLength() <= 0) return null;

        java.util.TreeMap<String, String> whys = new java.util.TreeMap<>();

        try
        {
            List<Edge> path;
            List<List<Edge>> seenPaths = new LinkedList<>();

            do
            {
                path = owner.bfs(start, end, seenPaths);

                if (path == null) break;

                seenPaths.add(path);

                String why = owner.routes().whyItCannotFit(path, loc);

                // A route that can hold it is a route the operator can be sent along, whatever the others say.
                if (why == null) return null;

                whys.put(rankOf(path, 1), why);
            } while (path != null);
        }
        catch (Exception e)
        {
            // The caller is explaining, not deciding: a search that threw is reported by the reason the caller already
            // had.
            return null;
        }

        return whys.isEmpty() ? null : whys.firstEntry().getValue();
    }

    /**
     * What a square's standing rules let a train do (FR-111), from its copies on this railway (`copies` as
     * `StationIndex.pointNamesAt` gives them); null when none is on it.  Takes no lock, since holding the monitor for a
     * search over every station would stop every running train; never on the event thread.
     */
    public StandingRules standingRulesAt(java.util.Collection<String> copies)
    {
        return standingRulesAt(copies, java.util.Collections.<Locomotive>emptyList());
    }

    /**
     * `standingRulesAt` for these trains (FR-325): each Some trains is settled by their length, the train lists and
     * reversing, not by their routes; none is any train.
     */
    public StandingRules standingRulesAt(java.util.Collection<String> copies, java.util.Collection<Locomotive> trains)
    {
        List<Point> found = pointsNamed(copies);
        return found.isEmpty() ? null : new LayoutStandingRules(owner, this, trains).at(found);
    }

    /**
     * How many lines each row of `standingRulesAt` may draw, for any trains chosen, read from these copies' settings
     * without a route search (D367); none where no copy is on this railway.
     */
    public Map<StandingRules.Row, Integer> standingLinesAt(java.util.Collection<String> copies)
    {
        List<Point> found = pointsNamed(copies);
        return found.isEmpty() ? new HashMap<>()
            : new LayoutStandingRules(owner, this, java.util.Collections.<Locomotive>emptyList()).lines(found);
    }

    private List<Point> pointsNamed(java.util.Collection<String> names)
    {
        List<Point> found = new ArrayList<>();
        for (String name : names)
        {
            if (owner.getPoint(name) != null) found.add(owner.getPoint(name));
        }
        return found;
    }

    /** The standing bar on this square, for no train in particular, or null. */
    String whyBarredFromAutonomy(Point end)
    {
        return barredFromAutonomy(end, null);
    }

    /**
     * Whether a train can stand on this square without being turned around (MT-367): a plain copy answers true about
     * itself, every copy of a compulsory turn false, a may-turn square true from either copy.  False with no block.
     */
    public boolean hasAWayThrough(Point square)
    {
        if (square == null) return false;

        // The copy asked about counts: a plain copy is itself the way through.
        for (Point copy : owner.points.values())
        {
            if (!square.isSamePlaceAs(copy)) continue;

            if (!copy.isTerminus() && !copy.isReversing()) return true;
        }

        return false;
    }

    /**
     * pickPath's clauses on where a trip may end, but for the list; a null `loc` is a reversible train of no length
     * (FR-111).
     */
    boolean autonomyMayEndAt(Point end, Locomotive loc)
    {
        return owner.isSendableDestination(end)
            && (!end.isTerminus() || ((loc == null || loc.isReversible()) && this.leavesForAStationItFits(end, loc)));
    }

    /**
     * Whether a train at this terminus could be sent on again by autonomy, to a station it fits; else a reversible
     * train sent to turn there never moves again.  Standing clauses only, one hop, true on doubt; a null `loc` is a
     * reversible train of no length.
     */
    boolean leavesForAStationItFits(Point from, Locomotive loc)
    {
        for (Point d : owner.points.values())
        {
            if (d.equals(from) || !owner.isSendableDestination(d) || d.excludes(loc)) continue;

            if (loc != null && d.isTerminus() && !loc.isReversible()) continue;

            // Another copy of the square it is standing on is not somewhere else
            if (from.getBlock() != null && from.getBlock().equals(d.getBlock())) continue;

            try
            {
                List<List<Edge>> seenPaths = new LinkedList<>();
                List<Edge> path;

                while ((path = owner.bfs(from, d, seenPaths)) != null)
                {
                    seenPaths.add(path);

                    if (owner.routes().reversesAlongTheWay(path) || TrainFit.whyTooLongForThisRoute(path, loc) != null) continue;

                    boolean switchedOff = false;

                    for (Edge e : path)
                    {
                        if (!e.getStart().isActive() || !e.getEnd().isActive()) switchedOff = true;
                    }

                    if (switchedOff) continue;

                    // The same preview isPathClear makes: no command is sent
                    PathLocks.EdgeConfigurationState validity = owner.locks().new EdgeConfigurationState();

                    for (Edge e : path) owner.locks().configureEdge(e, validity);

                    if (validity.configIsValid) return true;
                }
            }
            catch (Exception e)
            {
                return true;
            }
        }

        return false;
    }

    /**
     * Why autonomy will never choose this point for this locomotive, or null: the standing bars only, not what is
     * happening this minute.  The one list, so the window's grouping and its reasons cannot disagree.
     */
    String barredFromAutonomy(Point end, Locomotive loc)
    {
        if (!end.isActive()) return I18n.t("autolayout.why.inactive");

        if (end.isReversing()) return I18n.t("autolayout.why.reversing");

        if (!end.isAutoDestination()) return I18n.t("autolayout.why.notAutoDestination");

        if (loc != null && end.excludes(loc)) return I18n.f("autolayout.why.excluded", loc.getName());

        // A terminus this locomotive could not leave: standing, and the one list pickPath filters by too.
        if (loc != null && end.isTerminus() && !loc.isReversible())
        {
            return I18n.f("autolayout.errorTerminusNotAllowedForNonReversibleLoc", loc.getName());
        }

        // And one a reversible train could not leave at its length, pickPath's clause through the same method.
        if (loc != null && end.isTerminus() && !this.leavesForAStationItFits(end, loc))
        {
            return I18n.f("autolayout.why.terminusItCouldNotLeave", loc.getName());
        }

        return null;
    }

    /** The same, also filling `routes`, when given, with the route each available point was found by. */
    java.util.Map<String, String> explainDestinations(Locomotive loc, boolean byHand,
        java.util.Map<String, List<Edge>> routes)
    {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();

        if (loc == null) return out;

        Point start = owner.journeys().setsOffFrom(owner.getLocomotiveLocation(loc), loc);

        if (start == null) return out;

        // The same order pickPath walks, so the first available entry here is the one it would have
        // taken - which makes this readable as "what it decided" and not merely "what is true"
        List<Point> ends = new LinkedList<>(owner.points.values());

        Collections.sort(ends, (Point p1, Point p2) ->
            p1.getPriority() == p2.getPriority() ? 0 : (p2.getPriority() < p1.getPriority() ? -1 : 1));

        for (Point end : ends)
        {
            // Not a station: not a candidate.  Nor any copy of the square this train already stands on.
            if (!end.isDestination() || end.equals(start)) continue;

            if (start.getBlock() != null && start.getBlock().equals(end.getBlock())) continue;

            // The standing bar first, so a station autonomy never chooses is not reported "occupied" (FR-017).  By
            // hand, the menu's own reasons instead, so the button and its explanation agree (OB-057).
            String reason = byHand ? whyNotOfferedToOperator(end, loc) : barredFromAutonomy(end, loc);

            if (reason == null && end.getBlockLocomotive() != null)
            {
                // The BLOCK, not the point: a train on another arrival-side copy of this square is
                // standing on this platform, and naming the copy would be telling the user about the
                // model rather than about their railway
                reason = I18n.f("autolayout.why.occupied", end.getBlockLocomotive().getName());
            }
            else if (reason == null)
            {
                // Every alternative is tried, as pickPath does: the first being blocked says nothing about the second.
                List<List<Edge>> accepted = routes == null ? null : new LinkedList<>();

                reason = firstClearOrWhyNot(loc, start, end, byHand, accepted);

                if (reason == null && routes != null && !accepted.isEmpty()) routes.put(end.getName(), accepted.get(0));
            }
            else
            {
                // A physical refusal outranks a preference (MT-262): a too-long train sent to a parking berth must be
                // told the length.  Not by hand, where the station is not offered at all.
                String cannotFit = byHand ? null : whyNoRouteFitsTo(loc, start, end);

                if (cannotFit != null) reason = cannotFit;
            }
            out.put(end.getName(), reason);
        }

        return out;
    }

    /**
     * The square holding this destination back right now, or null (FR-001): the runtime's live-occupancy name for
     * Point.heldBackBy, shared by isPathClear and the explanation.  No tier fence.
     */
    private Point blockingOccupantOf(Point destination, Locomotive loc)
    {
        return Point.heldBackBy(destination, loc);
    }

    /**
     * The first square this route arrives at that is held back by an occupied one, with the square holding it, or null
     * (FR-001, OB-295).  Every square, not only the destination.
     */
    Point[] heldBackAlong(List<Edge> path, Locomotive loc)
    {
        for (Edge edge : path)
        {
            Point watched = edge == null ? null : blockingOccupantOf(edge.getEnd(), loc);

            if (watched != null) return new Point[] {edge.getEnd(), watched};
        }

        return null;
    }

    /**
     * Whether this rail is held by the asking train's own path (OB-269): a train never blocks itself (behaviour/tail.md
     * 5c), and occupancy counters record no owner.
     */
    boolean railHeldByThisTrain(Edge rail, Locomotive loc)
    {
        if (rail == null || loc == null) return false;

        List<Edge> mine = this.pathHeldBy(loc);

        return mine != null && mine.contains(rail);
    }

    /** The path a train is under way on or still claiming; the claim first, as in `claimedPaths`. */
    List<Edge> pathHeldBy(Locomotive loc)
    {
        return this.pathHeldBy(loc, owner.trips.get(loc));
    }

    /** The same by the caller's one read of its trip. */
    List<Edge> pathHeldBy(Locomotive loc, Trip trip)
    {
        return trip != null && trip.claimed && !trip.path.isEmpty() ? trip.path : owner.activeLocomotives.get(loc);
    }

    /** The refused route that sorts first tells why: one this train could take (0), one it never can (1), one that
     * reverses (2), then the most direct, then by name, so the answer stays the same (OB-786). */
    private static String rankOf(List<Edge> path, int closed)
    {
        return String.format("%d %5d %s", closed, path.size(), path);
    }

    /** The most direct way autonomy may run without a reversing point on it, the same at every ask, or null. */
    private List<Edge> wayAroundReversing(Point start, Point end)
    {
        java.util.Set<Point> reached = new java.util.HashSet<>();
        LinkedList<List<Edge>> ways = new LinkedList<>();
        ways.add(new LinkedList<>());

        while (!ways.isEmpty())
        {
            List<Edge> way = ways.remove();
            List<Edge> onward = owner.getNeighbors(way.isEmpty() ? start : way.get(way.size() - 1).getEnd());
            onward.sort(java.util.Comparator.comparing(Edge::getName));

            for (Edge next : onward)
            {
                Point to = next.getEnd();
                List<Edge> longer = new LinkedList<>(way);
                longer.add(next);

                if (to.equals(end)) return longer;
                if (to.isReversing() || to.isTerminus() || to.isStopOnly() || to.isSamePlaceAs(start)
                    || to.isSamePlaceAs(end) || !reached.add(to)) continue;
                ways.add(longer);
            }
        }

        return null;
    }

    /**
     * Null when some route from start to end is clear, and otherwise why the one `rankOf` puts first was not.  Where
     * `accepted` is given, the route taken goes into it: the first clear one by hand, else the one `pickPath` would run.
     *
     * The reason comes from isPathClear itself, through whyRefused, which it sets whether or not it is
     * logging.  Enumerating the alternatives matters: a layout with a train parked across one way
     * round is the ordinary case, and reporting that first blocked route as though it were the only
     * one would tell the user their railway is broken when it is merely busy.
     */
    private String firstClearOrWhyNot(Locomotive loc, Point start, Point end, boolean byHand,
        List<List<Edge>> accepted)
    {
        List<Edge> path;
        List<List<Edge>> seenPaths = new LinkedList<>();

        java.util.TreeMap<String, String> whys = new java.util.TreeMap<>();
        RouteSearch.OnePass pass = owner.routes().new OnePass(loc);
        boolean turns = false, around = false;

        try
        {
            do
            {
                path = owner.bfs(start, end, seenPaths);

                // A longer way the search passes over by chance, a shorter one that reverses having led there first
                if (path == null && turns && !around)
                {
                    around = true;
                    path = wayAroundReversing(start, end);
                    if (seenPaths.contains(path)) path = null;
                }

                if (path == null) break;

                seenPaths.add(path);

                // Autonomy's rule, not a hand send's: isPathClear does not ask reversesAlongTheWay.
                boolean reverses = !byHand && owner.routes().reversesAlongTheWay(path);
                turns |= reverses;

                if (!reverses && owner.routes().isPathClear(path, loc, false, byHand, false, pass))
                {
                    // Clear, but not found by the search autonomy sends by
                    if (around) break;

                    if (accepted != null) accepted.add(byHand ? path : owner.routes().rankedFrom(path, loc, start, end, seenPaths));

                    return null;
                }

                // FR-001 before any other reason, by the rule isPathClear refuses on, in every tier (OB-295).
                Point[] held = heldBackAlong(path, loc);

                // For a train on its way the route in progress is its own
                String why = reverses ? I18n.t("autolayout.why.throughReversing")
                    : held != null ? I18n.f("autolayout.errorDestinationBlockedByPoint",
                        Layout.placeNameOf(held[0]), Layout.placeNameOf(held[1]))
                    : owner.isAutoRunning() && pathHeldBy(loc) != null
                        ? I18n.t("autolayout.why.blockedWhileRunning") : owner.routes().whyRefused();

                whys.put(rankOf(path, reverses ? 2 : owner.routes().isNeverOpenTo(path, loc, pass) ? 1 : 0), why);

            } while (path != null);
        }
        catch (Exception e)
        {
            return String.valueOf(e.getMessage());
        }

        // No route at all is a different answer from every route blocked.  But the search above never passes a
        // terminus or a copy of either end, so ask the track once more: if a route exists that way, name what is in it.
        if (whys.isEmpty())
        {
            try
            {
                List<Edge> anyTrack = owner.routes().bfs(start, end, null, true, true);

                if (anyTrack != null)
                {
                    boolean passesATerminus = false;
                    boolean passesACopy = false;

                    for (int at = 0; at + 1 < anyTrack.size(); at++)
                    {
                        Point midway = anyTrack.get(at).getEnd();

                        if (midway.isTerminus()) passesATerminus = true;

                        if (midway.isSamePlaceAs(start) || midway.isSamePlaceAs(end)) passesACopy = true;
                    }

                    // The terminus first: it has a remedy on the diagram.
                    if (passesATerminus) return I18n.t("autolayout.errorIntermediateTerminusStation");

                    // And the station the operator asked trains to stop at (FR-111)
                    Point mustStopAt = owner.routes().stopOnlyStationRunThrough(anyTrack);

                    if (mustStopAt != null) return RouteSearch.whyNotThroughStopOnly(mustStopAt);

                    if (passesACopy) return I18n.t("autolayout.why.onlyALapLeadsThere");
                }
            }
            catch (Exception unsearchable)
            {
                return String.valueOf(unsearchable.getMessage());
            }
        }

        return whys.isEmpty() ? I18n.t("autolayout.why.noRoute") : whys.firstEntry().getValue();
    }
}
