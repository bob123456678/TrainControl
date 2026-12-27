package org.traincontrol.automation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.logging.Level;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.I18n;

/** How a train finds its routes: the path preference, the searches, and whether a route is clear to take. */
public final class RouteSearch
{
    private final Layout owner;

    RouteSearch(Layout owner)
    {
        this.owner = owner;
    }

    /** A route's cost under the current preference, lower being better; 0 where the preference does not rank. */
    int costOf(List<Edge> path)
    {
        switch (owner.pathPreference)
        {
            case FEWEST_POINTS:
                return sensorsOn(path);

            case MOST_POINTS:
                return -sensorsOn(path);

            case LEAST_RECENTLY_VISITED:
                return recencyOf(path);

            case SHORTEST_LENGTH:
                return lengthOf(path);

            case LONGEST_LENGTH:
                return -lengthOf(path);

            case FEWEST_STATIONS:
                return stationsOn(path);

            case BALANCED_PRIORITY:
                return -ratioOf(path);

            case MOST_STATIONS:
                return -stationsOn(path);

            default:
                return 0;
        }
    }

    /**
     * Priority per unit of track (BALANCED_PRIORITY), larger being better.  Divides by at least 1, so a route measured
     * 0 ties here with one measured 1, where SHORTEST_LENGTH prefers the 0.
     */
    private int ratioOf(List<Edge> path)
    {
        if (path == null || path.isEmpty()) return 0;

        Point end = path.get(path.size() - 1).getEnd();

        int length = Math.max(1, lengthOf(path));

        // What a station is worth, always positive: (priority + 1) million at or above the default 0, so an
        // unprioritized railway ranks by 1/distance; below zero, 1/(1 - priority) of an ordinary station, since a
        // negative numerator over a longer route would grow.  A million, in long, because the division is integer.
        long worth = end.getPriority() >= 0
            ? (end.getPriority() + 1L) * 1000000L
            : 1000000L / (1L - end.getPriority());

        // Clamped, not wrapped: a huge priority must not come back as a negative cost.
        return (int) Math.min(Integer.MAX_VALUE, worth / length);
    }

    /**
     * Track length of a route from its tiles' lengths.  An edge with no length counts 1 (Adam: "where we count each s88
     * as length 1 by default"), which keeps the length rules from tying at zero; the flat floor assumes small units.
     * An edge answered 0 is a measurement (Edge.isMeasured) and counts 0.
     */
    private int lengthOf(List<Edge> path)
    {
        int total = 0;

        for (Edge e : path) total += e.getLength() > 0 ? e.getLength() : e.isMeasured() ? 0 : 1;

        return total;
    }

    /**
     * How many distinct SENSORS a route crosses: by block where a Point has one (the several copies of one square),
     * else by the Point itself.  The destination is not counted, as in stationsOn, since it would add one to every
     * candidate.
     */
    private int sensorsOn(List<Edge> path)
    {
        java.util.Set<String> crossed = new java.util.HashSet<>();

        for (int i = 0; i < path.size() - 1; i++)
        {
            Point at = path.get(i).getEnd();

            if (at == null) continue;

            crossed.add(at.getBlock() != null ? at.getBlock() : at.getUniqueId());
        }

        return crossed.size();
    }

    /**
     * How recently a route's destination last had a train, as a cost where lower is better.
     *
     * Seconds since the last arrival, negated - so a station that has waited longer costs less. A
     * station with no recorded arrival at all is treated as having waited forever, which is what sends
     * the first few runs of an evening out to the parts of the railway nobody has used yet.
     */
    private int recencyOf(List<Edge> path)
    {
        if (path == null || path.isEmpty()) return 0;

        Point destination = path.get(path.size() - 1).getEnd();

        if (destination == null) return 0;

        Long last = owner.lastArrival.get(recencyKeyOf(destination));

        if (last == null) return Integer.MIN_VALUE;

        long waited = (System.currentTimeMillis() - last) / 1000L;

        // Clamped, because a long-running session can put a station's wait beyond what an int holds
        // once negated, and an overflow here would silently reverse the ordering
        if (waited > Integer.MAX_VALUE) waited = Integer.MAX_VALUE;

        return (int) -waited;
    }

    /**
     * What "this station" means when recording a visit: the SQUARE, not the arrival-side copy.
     *
     * By block where a Point has one, as sensorsOn counts.  By uniqueId, an arrival by the north copy would leave the
     * south copy "never visited".
     */
    String recencyKeyOf(Point point)
    {
        if (point == null) return "";

        return point.getBlock() != null ? point.getBlock() : point.getUniqueId();
    }

    /**
     * The visit history, for restoreVisitHistory after a rebuild: parseAuto replaces the Layout on every setup gesture.
     * Keyed by point name, since unique ids do not survive a rebuild.  A copy.
     *
     * @return where trains have been, by point name
     */
    public java.util.Map<String, Long> getVisitHistory()
    {
        java.util.Map<String, Long> out = new java.util.HashMap<>();

        for (Point point : owner.getPoints())
        {
            Long last = owner.lastArrival.get(recencyKeyOf(point));

            if (last != null) out.put(point.getName(), last);
        }

        return out;
    }

    /**
     * Puts a previous layout's visit history back after a rebuild.  A name this layout does not have is dropped.
     *
     * @param history what the outgoing layout knew, by point name
     */
    public void restoreVisitHistory(java.util.Map<String, Long> history)
    {
        if (history == null || history.isEmpty()) return;

        for (java.util.Map.Entry<String, Long> been : history.entrySet())
        {
            Point here = owner.getPoint(been.getKey());

            if (here != null) owner.lastArrival.put(recencyKeyOf(here), been.getValue());
        }
    }

    /** How many stations a route runs past; not the destination, which would add one to every candidate. */
    private int stationsOn(List<Edge> path)
    {
        int stations = 0;

        for (int i = 0; i < path.size() - 1; i++)
        {
            if (path.get(i).getEnd().isDestination()) stations++;
        }

        return stations;
    }

    /**
     * Helper class for BFS
     */
    private class PointPath
    {
        public Point start;
        public List<Edge> path;

        public PointPath(Point start, List<Edge> path)
        {
            this.start = start;
            this.path = path;
        }
    }

    /** This thread's last refusal: `lastError` is every train's (OB-776). */
    final ThreadLocal<String> whyRefused = new ThreadLocal<>();
    /** The level a timetable's entry says it at. */
    final ThreadLocal<Level> refusedAt = new ThreadLocal<>();

    /**
     * Records why a path was refused, and optionally says so in the log.
     *
     * lastError is set either way; the flag silences the log line for callers enumerating candidate paths, where a
     * refusal is the ordinary answer.
     */
    private void logPathError(Locomotive loc, List<Edge> path, boolean log, String message)
    {
        Layout.lastError = message;
        whyRefused.set(message);
        if (log && owner.control.isDebug())
        {
            owner.control.logf("autolayout.errorLocomotivePathInvalid", loc.getName(), message, owner.pathToString(path));
        }
    }

    /** Why this thread's last dispatch was refused, ready to show. */
    public String whyRefused()
    {
        return whyRefused.get();
    }

    /** Refuses a dispatch: answers false, its reason kept and logged. */
    boolean notSent(Trip mine, String key, Object... args)
    {
        whyRefused.set(I18n.f(key, args));
        logRefusal(mine, key, args);
        return false;
    }

    /** Logs a refused dispatch; a timetable's entry says its reason itself, so its tries are a step (OB-785). */
    void logRefusal(Trip mine, String key, Object... args)
    {
        Level level = I18n.levelOf(key) == Level.INFO ? Level.WARNING : Level.SEVERE;
        // Waiting for track, or for its own train's earlier trip, is no fault
        refusedAt.set(key.equals("autolayout.log.notSent") || key.equals("autolayout.errorLocomotiveBusy") ? Level.INFO : level);
        if (!mine.ofATimetable || owner.control.isDebug()) owner.control.logf(level, key, args);
    }

    /** logPathError, then false: each refusal in isPathClear is one `return refuse(...)`. */
    private boolean refuse(Locomotive loc, List<Edge> path, boolean log, String message)
    {
        logPathError(loc, path, log, message);
        return false;
    }

    /**
     * The first stop-only station this route would run through, or null (FR-111): the one question every door asks,
     * and the matrix may.  Its ends are never run through: a trip may end at one and may leave one.
     */
    public Point stopOnlyStationRunThrough(List<Edge> path)
    {
        if (path == null) return null;

        // As in isPathClear: the end of every edge but the last visits each intermediate once.
        for (int i = 0; i < path.size() - 1; i++)
        {
            if (path.get(i).getEnd().isStopOnly()) return path.get(i).getEnd();
        }

        return null;
    }

    /**
     * Why this route runs through or ends on a square switched off, or null; `isPathClear` asks it, and the matrix
     * (FR-111).  The start is exempt: that is how a train is driven out of a square closed around it.
     */
    private static String whySwitchedOffAlong(List<Edge> path)
    {
        // An inactive intermediate point may never be driven through, whatever asked for the route (Adam: "Inactive
        // really means nothing can pass").  Intermediates are exactly the END of every edge but the last.
        for (int i = 0; i < path.size() - 1; i++)
        {
            if (!path.get(i).getEnd().isActive())
            {
                return I18n.f("autolayout.errorInactiveIntermediatePoint", Layout.placeNameOf(path.get(i).getEnd()));
            }
        }

        // At every door, not only under autonomy (Adam: "In manual mode, inactive endpoints and intermediates should
        // be refused as well.  Just not inactive start points.").
        if (!path.get(path.size() - 1).getEnd().isActive())
        {
            return I18n.f("autolayout.errorInactiveStation", Layout.placeNameOf(path.get(path.size() - 1).getEnd()));
        }

        return null;
    }

    /** The switch settings this route would set, previewed: no command is sent. */
    private PathLocks.EdgeConfigurationState previewConfiguration(List<Edge> path)
    {
        PathLocks.EdgeConfigurationState validity = owner.locks().new EdgeConfigurationState();

        for (Edge e : path) owner.locks().configureEdge(e, validity);

        return validity;
    }

    /** `isPathClear`'s standing clauses alone, for a route the search gave: nobody on the track, no list or length. */
    private boolean isClearByStandingRules(List<Edge> path)
    {
        return whySwitchedOffAlong(path) == null && stopOnlyStationRunThrough(path) == null
            && previewConfiguration(path).configIsValid;
    }

    /** Whether this train could not take the route on empty track: barred, too long, or a switch needed two ways. */
    boolean isNeverOpenTo(List<Edge> path, Locomotive loc, OnePass pass)
    {
        Map<String, Accessory.accessorySetting> commands = new HashMap<>();

        for (Edge e : path)
        {
            commands = HomeStaging.withCommandsOf(e, commands);

            if (commands == null || owner.journeys().barsPassing(e.getStart(), loc)) return true;
        }

        return whySwitchedOffAlong(path) != null || whyItCannotFit(path, loc, pass) != null;
    }

    /** The sentence for a route refused at a stop-only station (FR-111). */
    static String whyNotThroughStopOnly(Point station)
    {
        return I18n.f("autolayout.errorThroughStopOnlyStation", Layout.placeNameOf(station));
    }

    /** The tails, own body and reversed rails isPathClear reads, taken at first use; one per pickPath pass (FR-203). */
    final class OnePass
    {
        private final Locomotive loc;
        private Map<Edge, Locomotive> coveredTrack;
        private final Map<String, Locomotive> coveredPlaces = new LinkedHashMap<>();
        private final Map<Edge, List<Edge>> railsBack = new java.util.IdentityHashMap<>();
        private final Map<Point, TrainFit.Body> bodies = new java.util.IdentityHashMap<>();

        OnePass(Locomotive loc)
        {
            this.loc = loc;
        }

        /** The track behind every standing train but this one; coveredPlaces is filled by the same walk. */
        Map<Edge, Locomotive> coveredTrack()
        {
            if (coveredTrack == null)
            {
                coveredTrack = new LinkedHashMap<>();

                // Every train but this one: the maps keep one train per place, and this train's own claim could hide
                // another's.
                owner.standingTrains().walkStandingTrains(coveredTrack, coveredPlaces, other -> !other.equals(loc));
            }

            return coveredTrack;
        }

        /** The same rail the other way (OB-269): every other edge between the same two squares reversed, in map order. */
        List<Edge> railsBack(Edge e)
        {
            return railsBack.computeIfAbsent(e, key ->
            {
                List<Edge> back = new ArrayList<>();

                for (Edge other : owner.edges.values())
                {
                    if (other != e && other.getStart() != null && other.getEnd() != null
                        && other.getStart().isSamePlaceAs(e.getEnd()) && other.getEnd().isSamePlaceAs(e.getStart()))
                    {
                        back.add(other);
                    }
                }

                return back;
            });
        }

        /** See RouteSearch.whyItWouldMeetItsOwnTail(List, Locomotive); the body is walked once per start. */
        String whyItWouldMeetItsOwnTail(List<Edge> path)
        {
            if (path == null || path.isEmpty() || loc == null || loc.getTrainLength() == null
                || loc.getTrainLength() <= 0)
            {
                return null;
            }

            return TrainFit.whyItWouldMeetItsOwnTail(path, loc, bodies.computeIfAbsent(path.get(0).getStart(), start ->
            {
                // Where it stands: the route's first square, on whichever copy of it holds the train.
                for (Point standing : owner.points.values())
                {
                    if (start == null || !loc.equals(standing.getCurrentLocomotive())) continue;

                    if (standing != start && !standing.isSamePlaceAs(start)) continue;

                    return owner.fit().bodyOfATrainAt(standing, loc, null);
                }

                return new TrainFit.Body();
            }));
        }
    }

    /**
     * The same, saying whether a person would send it by hand, which the cap on trains out does not refuse, and whether
     * it is asked as a leg of Return Home, which a stop-only station lets through (FR-111).
     */
    boolean isPathClear(List<Edge> path, Locomotive loc, boolean logFailures, boolean byHand, boolean goingHome,
        OnePass pass)
    {
        if (!byHand && !owner.sentByHand.contains(loc)
            && owner.maxActiveTrains > 0 && owner.isAutoRunning()
            && owner.runs().trainsUnderway() >= owner.maxActiveTrains)
        {
            return refuse(loc, path, logFailures, I18n.f("autolayout.errorMaxActiveTrainsExceeded",
                owner.maxActiveTrains));
        }

        for (Edge e : path)
        {
            if (e.isOccupied(loc))
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorEdgeOccupied", Layout.placeNameOf(e)));
            }

            Edge back = owner.getEdge(e.getOppositeName());

            if (back != null && back.isOccupied(loc))
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorEdgeOccupied", Layout.placeNameOf(back)));
            }

            // Excluded points cannot be traversed, nor left onward from (see HomeStaging.canEnter)
            if (owner.journeys().barsPassing(e.getStart(), loc))
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorIntermediatePointExcluded",
                    Layout.placeNameOf(e.getStart())));
            }

            if (e.getStart().isTerminus() && !e.getStart().equals(path.get(0).getStart()))
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorIntermediateTerminusStation"));
            }

            if (owner.isAutoRunning() && (!e.getStart().isActive() || !e.getEnd().isActive()))
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorInactivePointInAutoRun"));
            }

            if (owner.isAutoRunning() && !e.getStart().isDestination() && e.getStart().equals(path.get(0).getStart()))
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorStartWithNonStation"));
            }

            if (owner.control.getFeedbackState(e.getEnd().getS88()) != false)
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorFeedbackNotClear", e.getEnd().getS88()));
            }

            // Nor a sensor another train's journey waits on: two places on one sensor (OB-238) would take two trains.
            Locomotive awaiting = owner.runs().whoseJourneyAwaits(e.getEnd().getS88(), loc);

            if (awaiting != null)
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorFeedbackAwaitedByAnotherTrain",
                    e.getEnd().getS88(), awaiting.getName()));
            }

            // No lock edge another route is running over: run over, not held (OB-269), or a candidate sharing no rail
            // with the path would be refused.
            for (Edge e2 : e.getLockEdges())
            {
                if (e2.isRunOver(loc))
                {
                    return refuse(loc, path, logFailures, I18n.f("autolayout.errorLockEdgeOccupied", Layout.placeNameOf(e2)));
                }
            }

            // And the same rail the other way (OB-269): its two directions are two Edges deriveLocks does not lock
            // against each other.
            for (Edge sameRailBack : pass.railsBack(e))
            {
                if (!sameRailBack.isRunOver(loc)) continue;

                // A train never blocks itself (behaviour/tail.md 5c): Return Home holds the rail its earlier legs took.
                if (owner.explanations().railHeldByThisTrain(sameRailBack, loc)) continue;

                return refuse(loc, path, logFailures, I18n.f("autolayout.errorLockEdgeOccupied",
                    Layout.placeNameOf(sameRailBack)));
            }
        }

        String switchedOff = whySwitchedOffAlong(path);

        if (switchedOff != null) return refuse(loc, path, logFailures, switchedOff);

        // The station's own capacity is asked with the track room further down (MT-262), so a berth both switched off
        // and too short reports as switched off.

        // Trains must stop here (FR-111).  Past the inactive rules, so a square switched off reports as switched off.
        Point mustStopAt = goingHome || owner.returningHome.contains(loc) ? null : stopOnlyStationRunThrough(path);

        if (mustStopAt != null) return refuse(loc, path, logFailures, whyNotThroughStopOnly(mustStopAt));

        // No terminus rule here (Adam: "In manual operation, non reversing trains must be able to back into a terminus
        // if the graph makes that possible."): pickPath filters at selection, and HomeStaging keeps a stricter rule.

        // A train too long for the track it would reverse into, where that track is measured; on a built configuration
        // the room counted is the stretch after the last switch (roomAtTheEnd).
        //
        // And nothing runs over track a standing train lies across, which point occupancy cannot see.
        Map<Edge, Locomotive> coveredTrack = pass.coveredTrack();

        Map<String, Locomotive> coveredPlaces = pass.coveredPlaces;

        for (Edge e : path)
        {
            // Only other trains' tails are in the maps (OB-285): a train turned where it stands leaves over its own.
            Locomotive lyingAcross = coveredTrack.get(e);

            // And the track it shares with something covered: lock edges name every edge sharing metal with it.
            if (lyingAcross == null)
            {
                for (Edge sharing : e.getLockEdges())
                {
                    Locomotive onShared = coveredTrack.get(sharing);

                    if (onShared == null) continue;

                    // Shared metal only: one-way lock edges for FR-001 restrictions share none; told apart by symmetry.
                    if (!sharing.getLockEdges().contains(e)) continue;

                    // And only over the part the tail lies on (OB-207); the direct case above stays whole.
                    if (!e.getPlaceIds().isEmpty() && !sharing.getPlaceIds().isEmpty()
                        && !StandingTrains.tailLiesOn(e, onShared, coveredPlaces))
                    {
                        continue;
                    }

                    lyingAcross = onShared;

                    break;
                }
            }

            // And every other copy of the same metal, which are not lock partners (OB-280).
            if (lyingAcross == null) lyingAcross = StandingTrains.anotherTailOn(e, loc, coveredPlaces);

            if (lyingAcross == null) continue;

            return refuse(loc, path, logFailures, I18n.f("autolayout.errorTrackCoveredByStandingTrain",
                lyingAcross.getName(), Layout.placeNameOf(e)));
        }

        String cannotFit = whyItCannotFit(path, loc, pass);

        if (cannotFit != null) return refuse(loc, path, logFailures, cannotFit);

        // A square held back while another has a train standing on it (FR-001, OB-295), for every square the route
        // arrives at; the route half is lock edges.  Two restrictions set against each other hold both trains until one
        // is cleared, in every tier.
        {
            // The train leaving the watched point is exempt (Adam: "The condition should not apply to trains leaving -
            // only departing."), or the one move that clears the condition would be forbidden.
            Point[] held = owner.explanations().heldBackAlong(path, loc);

            if (held != null)
            {
                return refuse(loc, path, logFailures, I18n.f("autolayout.errorDestinationBlockedByPoint",
                    Layout.placeNameOf(held[0]), Layout.placeNameOf(held[1])));
            }
        }

        PathLocks.EdgeConfigurationState validity = previewConfiguration(path);

        // Conflicting commands, or an accessory we lack: the path would not work, so it is not offered.
        if (!validity.configIsValid)
        {
            return refuse(loc, path, logFailures, validity.errorMessage != null ? validity.errorMessage
                : I18n.f("autolayout.errorConflictingAccessoryCommands", String.join(", ", validity.invalidConfigs)));
        }

        return true;
    }

    /** The same search, for a trip that is a leg of Return Home, which a stop-only station lets through (FR-111). */
    List<Edge> bfsGoingHome(Point start, Point end, List<List<Edge>> excludePaths) throws Exception
    {
        return bfs(start, end, excludePaths, false, true);
    }

    /**
     * Whether the track connects these two squares at all, including through a terminus or round a lap no train may
     * take.  For firstClearOrWhyNot and HomeStaging.auditAgainstRuntime; nothing that sends a train asks it.
     */
    public boolean anyTrackRouteBetween(Point start, Point end) throws Exception
    {
        return bfs(start, end, null, true, true) != null;
    }

    /**
     * The same search; throughTermini asks about the track alone, so Why Not Moving? can say a terminus is in the way.
     */
    List<Edge> bfs(Point start, Point end, List<List<Edge>> excludePaths, boolean throughTermini,
        boolean throughStopOnly) throws Exception
    {
        start = owner.getPoint(start.getName());
        end = owner.getPoint(end.getName());

        if (start == null || end == null)
        {
            throw new Exception(
                I18n.f("autolayout.errorInvalidPointsSpecified")
            );
        }

        if (!end.isDestination())
        {
            return null;
        }

        // Unless asking about the track alone, searched by square and switch settings (see bfsBySettings).
        //
        // Below, marked on dequeue, not enqueue: finding a route that is not excluded needs a point reached by several.
        if (!throughTermini) return bfsBySettings(start, end, excludePaths, throughStopOnly);

        Set<Point> visited = new HashSet<>();
        Queue<PointPath> queue = new LinkedList<>();

        queue.add(new PointPath(start, new LinkedList<>()));

        while (!queue.isEmpty())
        {
            PointPath current = queue.remove();
            Point point = current.start;
            List<Edge> path = current.path;

            visited.add(point);

            // By name, not shuffled: Why Not Moving? names what is on the route found (OB-786).
            List<Edge> onward = owner.getNeighbors(point);
            onward.sort(java.util.Comparator.comparing(Edge::getName));
            for (Edge next : onward)
            {
                if (next.getEnd().equals(end))
                {
                    path.add(next);

                    // Path is not within the list of disallowed paths - return it
                    if (excludePaths == null || !excludePaths.contains(path))
                    {                                  
                        //this.control.log("Path: " + this.pathToString(path));
                        return path;
                    }
                    // Path is disallowed - continue and get another one
                    else
                    {
                        path.remove(path.size() - 1);
                    }
                }
                // Not on through a terminus (OB-229), nor another copy of the square it starts or ends at (Adam: "A
                // copy makes a cycle."), except when asking about the track.
                else if (!visited.contains(next.getEnd()) && (throughTermini || !next.getEnd().isTerminus())
                    && (throughTermini || !next.getEnd().isSamePlaceAs(start))
                    && (throughTermini || !next.getEnd().isSamePlaceAs(end)))
                {
                    List<Edge> newPath = new LinkedList<>(path);
                    newPath.add(next);
                    queue.add(new PointPath(next.getEnd(), newPath));
                }
            }
        }

        return null;   
    }

    /** One step of bfsBySettings; commands is null once two of the route's switch commands have disagreed. */
    private static final class SettingsStep
    {
        final Point at;
        final List<Edge> path;
        final Map<String, Accessory.accessorySetting> commands;

        SettingsStep(Point at, List<Edge> path, Map<String, Accessory.accessorySetting> commands)
        {
            this.at = at;
            this.path = path;
            this.commands = commands;
        }
    }

    /** bfs by square and the switch settings on the way; see the note in bfs. */
    private List<Edge> bfsBySettings(Point start, Point end, List<List<Edge>> excludePaths, boolean throughStopOnly)
    {
        // Marked once every step of that length is taken, so excluded routes still lead on, and so does a way that joins
        // another a square later, whichever of the two squares the shuffled railway gives first (OB-802).
        Map<String, List<Map<String, Accessory.accessorySetting>>> seen = new HashMap<>();
        List<SettingsStep> taken = new ArrayList<>();
        Set<Point> left = new HashSet<>();
        Queue<SettingsStep> queue = new LinkedList<>();

        queue.add(new SettingsStep(start, new LinkedList<>(), new HashMap<>()));

        while (!queue.isEmpty())
        {
            SettingsStep current = queue.remove();

            left.add(current.at);

            if (!taken.isEmpty() && taken.get(0).path.size() < current.path.size())
            {
                for (SettingsStep step : taken)
                {
                    if (!HomeStaging.alreadyReached(seen, step.at.getUniqueId(), step.commands))
                        seen.computeIfAbsent(step.at.getUniqueId(), k -> new ArrayList<>()).add(step.commands);
                }
                taken.clear();
            }
            if (current.commands != null) taken.add(current);

            for (Edge next : owner.getNeighbors(current.at))
            {
                Map<String, Accessory.accessorySetting> commands = current.commands == null ? null
                    : HomeStaging.withCommandsOf(next, current.commands);

                if (next.getEnd().equals(end))
                {
                    List<Edge> path = new LinkedList<>(current.path);
                    path.add(next);

                    if (excludePaths == null || !excludePaths.contains(path)) return path;

                    continue;
                }

                // Never through a terminus that is not the end (OB-229), nor round onto another copy of either end
                if (next.getEnd().isTerminus() || next.getEnd().isSamePlaceAs(start)
                    || next.getEnd().isSamePlaceAs(end)) continue;

                // Nor through a stop-only station (FR-111), the rule of stopOnlyStationRunThrough, step by step
                if (!throughStopOnly && next.getEnd().isStopOnly()) continue;

                // Passed over when this square was left already under settings that leave as much freedom; a route
                // already in conflict keeps the square-alone rule, so it cannot go round loops.
                if (commands == null ? left.contains(next.getEnd())
                    : HomeStaging.alreadyReached(seen, next.getEnd().getUniqueId(), commands)) continue;

                List<Edge> path = new LinkedList<>(current.path);
                path.add(next);

                queue.add(new SettingsStep(next.getEnd(), path, commands));
            }
        }

        return null;
    }

    /**
     * Whether a path would turn the train round on its way somewhere else.
     *
     * The rule (Adam's): in full autonomy a train is only ever reversed at a terminus.
     *
     * Asked where full autonomy chooses (pickPath, its probe, and the "why is it not moving" explanation), not by
     * isPathClear, so a hand-driven move and the staging planner may still use a headshunt.
     *
     * Only the end of each edge is tested: a train may leave the reversing point it stands on.
     */
    boolean reversesAlongTheWay(List<Edge> path)
    {
        for (Edge e : path)
        {
            if (e.getEnd().isReversing()) return true;
        }

        return false;
    }

    /**
     * Whether full autonomy would actually have somewhere to send this locomotive.
     *
     * getPossiblePaths answers the manual question, which includes destinations pickPath never chooses; yielding on it
     * would stop every running train for a dispatch that never happens.
     *
     * pickPath cannot be the probe (it sleeps when it finds nothing), so its candidates' clauses are mirrored here.
     *
     * Anything added to pickPath's selection belongs here too.
     */
    boolean hasAutonomousDestination(Locomotive loc)
    {
        // uniqueDest false: one path per start/end pair could keep the one crossing a berth.
        java.util.Map<Point, Boolean> leaves = new java.util.HashMap<>();

        for (List<Edge> path : owner.getPossiblePaths(loc, false))
        {
            Point end = path.get(path.size() - 1).getEnd();

            // The shared clauses through isSendableDestination, mirroring pickPath.
            if (owner.isSendableDestination(end)
                    && (!end.isTerminus()
                        || (loc.isReversible() && leaves.computeIfAbsent(end, t -> owner.explanations().leavesForAStationItFits(t, loc))))
                    && !end.excludes(loc)
                    && !this.reversesAlongTheWay(path))
            {
                return true;
            }
        }

        return false;
    }

    /**
     * The route `pickPath` would run to this end, given the first clear one: that one under a random Routing Logic,
     * otherwise the cheapest clear alternative by `costOf`, the first on a tie, as `pickPath` keeps it.
     */
    List<Edge> rankedFrom(List<Edge> first, Locomotive loc, Point start, Point end, List<List<Edge>> seenPaths)
        throws Exception
    {
        if (owner.pathPreference == Layout.PathPreference.RANDOM || owner.pathPreference == Layout.PathPreference.RANDOM_ANY_STATION)
        {
            return first;
        }

        List<Edge> best = first;
        int bestCost = this.costOf(first);
        List<Edge> path;

        while ((path = owner.bfs(start, end, seenPaths)) != null)
        {
            seenPaths.add(path);

            if (!this.reversesAlongTheWay(path) && owner.isPathClear(path, loc, false) && this.costOf(path) < bestCost)
            {
                bestCost = this.costOf(path);
                best = path;
            }
        }

        return best;
    }

    List<List<Edge>> getPossiblePaths(Locomotive loc, boolean uniqueDest, boolean goingHome)
    {
        List<List<Edge>> output = new LinkedList<>();
        if (loc == null) return output;
        // If the locomotive is currently running, it has no possible paths
        if (!owner.activeLocomotives.containsKey(loc))
        {
            for (Point start : owner.points.values())
            {
                if (loc.equals(start.getCurrentLocomotive()))
                {
                    final Point from = owner.journeys().setsOffFrom(start, loc);
                    final OnePass pass = new OnePass(loc);
                    // The same block rule as above - a copy of an occupied square is occupied.
                    routesFrom(from, goingHome, uniqueDest, end -> end.getBlockLocomotive() == null,
                        path -> this.isPathClear(path, loc, false, false, goingHome, pass), path ->
                        {
                            output.add(path);

                            return false;
                        }, loc.getName());

                    break;
                }
            }
        }

        return output;
    }

    /**
     * getPossiblePaths' search from one start: every route to every other station `ends` accepts, the alternatives
     * too, each `clear` accepts handed to `take` until it answers true; with `oneEach` no more than one to a station,
     * whose others are then not searched for (OB-787).  Returns whether it did.
     */
    private boolean routesFrom(Point start, boolean goingHome, boolean oneEach, java.util.function.Predicate<Point> ends,
        java.util.function.Predicate<List<Edge>> clear, java.util.function.Predicate<List<Edge>> take, String asking)
    {
        for (Point end : new ArrayList<>(owner.points.values()))
        {
            if (end.equals(start) || !end.isDestination() || !ends.test(end)) continue;

            try
            {
                List<Edge> path;
                List<List<Edge>> seenPaths = new LinkedList<>();

                do
                {
                    path = this.bfs(start, end, seenPaths, false, goingHome);

                    if (path != null && clear.test(path))
                    {
                        if (take.test(path)) return true;
                        if (oneEach) break;
                    }
                    if (path != null) seenPaths.add(path);
                } while (path != null);
            }
            catch (Exception e)
            {
                // Not silent, as in pickPath.
                owner.control.logf("autolayout.errorPathSelectionFailed", asking);
                owner.control.log(e);
            }
        }

        return false;
    }

    /**
     * Whether the path search gives a route from `start`, to a station `ends` accepts, that `wanted` accepts: as
     * getPossiblePaths would with nobody on the track and no list or length (FR-111).  Takes no lock.
     */
    boolean anyStandingRoute(Point start, java.util.function.Predicate<Point> ends,
        java.util.function.Predicate<List<Edge>> wanted)
    {
        // The train stands on its own square, so no copy of that is an end, as getPossiblePaths finds it occupied
        return routesFrom(start, false, false, ends.and(end -> !end.isSamePlaceAs(start)), this::isClearByStandingRules,
            wanted, Layout.placeNameOf(start));
    }

    /**
     * Why this train fits no such path whatever others do, or null: its length (MT-262), a road its cars block, its
     * own tail (OB-294).  Not synchronized: the hand doors ask it on the event thread.  The path starts at the train.
     */
    public String whyItCannotFit(List<Edge> path, Locomotive loc)
    {
        return whyItCannotFit(path, loc, new OnePass(loc));
    }

    /** The same, within a pass over many routes. */
    String whyItCannotFit(List<Edge> path, Locomotive loc, OnePass pass)
    {
        String why = TrainFit.whyTooLongForThisRoute(path, loc);
        if (why == null) why = TrainFit.whyABerthCannotHoldIt(path, loc);
        return why != null ? why : pass.whyItWouldMeetItsOwnTail(path);
    }

    /** The last of those questions alone: why this train would run into its own tail on this route, or null. */
    public String whyItWouldMeetItsOwnTail(List<Edge> path, Locomotive loc)
    {
        return new OnePass(loc).whyItWouldMeetItsOwnTail(path);
    }
}
