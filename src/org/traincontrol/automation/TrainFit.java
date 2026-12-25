package org.traincontrol.automation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.I18n;
import java.util.LinkedHashMap;

/**
 * Whether a train fits a route: the room at its end, a berth that would leave it across another road, and a loop
 * that would run it into its own tail (FR-136).  It takes no lock.
 */
public final class TrainFit
{
    private final Layout owner;

    TrainFit(Layout owner)
    {
        this.owner = owner;
    }

    /**
     * Why a parking berth cannot hold this train: it would lie across somebody else's road (Adam: "make a rule that
     * parking berths cant block any other edges, but not make that check for active stations.").  The places claimed
     * use the tail walk's arithmetic, written separately, so a change to one must check the other.  Shared metal only;
     * null when it can, and where the build gave no places.  Pure, so the staging planner asks it too.
     */
    public static String whyABerthCannotHoldIt(List<Edge> path, Locomotive loc)
    {
        if (path == null || path.isEmpty() || loc == null) return null;

        if (loc.getTrainLength() == null || loc.getTrainLength() <= 0) return null;

        Edge approach = path.get(path.size() - 1);

        Point berth = approach.getEnd();

        // STATIONS ARE EXEMPT.
        if (berth == null || berth.isAutoDestination()) return null;

        List<String> ids = approach.getPlaceIds();

        List<Integer> spans = approach.getPlaceLengths();

        if (ids.isEmpty() || ids.size() != spans.size()) return null;

        // AND NOTHING IS KNOWN ABOUT AN APPROACH NOBODY HAS MEASURED: the walk below spends the train's length
        // backwards and, against all zeroes, never runs out, so it would refuse the berth from the absence of a
        // measurement.  This is the room rule's own answer and Adam's ruling on MT-364: "a stretch is only
        // indeterminate when ALL of it is zero".  THE BERTH'S OWN SQUARE COUNTS (OB-278): it is rail the train stands
        // on and is spent first.
        boolean anyMeasured = false;

        for (int n = 0; n < spans.size(); n++)
        {
            Integer span = spans.get(n);

            if (span != null && span > 0) anyMeasured = true;
        }

        // AND AN APPROACH ANSWERED 0 THROUGHOUT IS KNOWN, at no length: the walk claims it all for nothing and refuses
        // where it reaches another road.  The room walk and the route in read it the same way (`Edge.isMeasured`).
        boolean answeredThroughout = true;

        for (String id : ids)
        {
            if (!approach.isPlaceAnswered(id)) answeredThroughout = false;
        }

        if (!anyMeasured && !answeredThroughout) return null;

        Set<String> claimed = new LinkedHashSet<>();

        // HOW MUCH OF WHAT IS CLAIMED WAS NEVER MEASURED: an unmeasured place costs the walk nothing and is claimed
        // anyway, so the refusal also says so, pointing the operator at the piece Mass Assign Lengths left at zero.
        int unmeasured = 0;

        int left = loc.getTrainLength();

        for (int n = ids.size() - 1; n >= 0; n--)
        {
            claimed.add(ids.get(n));

            // THE BERTH'S OWN SQUARE FIRST, and spent like the rest (OB-278), in the order and arithmetic of
            // `walkOneTail`.  AN ANSWERED 0 IS NOT COUNTED AS MISSING: it is read as nothing, and claimed.
            if ((spans.get(n) == null || spans.get(n) <= 0) && !approach.isPlaceAnswered(ids.get(n))) unmeasured++;

            left -= spans.get(n) == null ? 0 : Math.max(0, spans.get(n));

            if (left <= 0) break;
        }

        for (Edge sharing : approach.getLockEdges())
        {
            if (sharing == null || !sharing.getLockEdges().contains(approach)) continue;

            if (berth.isSamePlaceAs(sharing.getStart()) || berth.isSamePlaceAs(sharing.getEnd())) continue;

            for (String place : sharing.getPlaceIds())
            {
                if (!claimed.contains(place)) continue;

                String why = I18n.f("autolayout.errorBerthWouldFoulAnotherRoad", loc.getName(),
                    Layout.placeNameOf(berth), Layout.placeNameOf(sharing), loc.getTrainLength());

                // AND WHY THE WHOLE APPROACH WAS CLAIMED, when that is what happened.
                return unmeasured > 0
                    ? why + ". " + I18n.f("autolayout.errorBerthApproachPartlyUnmeasured", unmeasured)
                    : why;
            }
        }

        return null;
    }

    /** Where a train's body lies: how far behind the head each place begins, and which two squares its road joins there, where sure; else by each way in. */
    static final class Body
    {
        final Map<String, Integer> reach = new LinkedHashMap<>();
        final Map<String, Set<String>> legs = new HashMap<>();
        final List<Body> ways = new ArrayList<>();
        /** The same body, had the train come in by this rail (OB-761). */
        Body cameBy(Edge rail, int length)
        {
            Body way = new Body();
            way.reach.putAll(this.reach);
            for (int at = rail.getPlaceIds().size() - 1; at >= 0 && length > 0; at--)
            {
                way.legs.put(rail.getPlaceIds().get(at), legsAt(rail, at));
                length -= Math.max(0, rail.getPlaceLengths().get(at));
            }
            return way;
        }
    }

    /** The two squares an edge's road joins at one of its places, or null at its end or where the start's square is not known. */
    static Set<String> legsAt(Edge edge, int at)
    {
        List<String> ids = edge.getPlaceIds();
        Point start = edge.getStart();
        String from = at > 0 ? ids.get(at - 1) : start.getSquare() != null ? start.getSquare() : start.getBlock();
        if (from == null || at + 1 >= ids.size()) return null;
        return new HashSet<>(Arrays.asList(StandingTrains.tileOf(from), StandingTrains.tileOf(ids.get(at + 1))));
    }

    /** The same rule, with the cars' own switches: all are set as it leaves, so by no other leg of one they lie on (OB-741, OB-745). */
    static String whyItWouldMeetItsOwnTail(List<Edge> path, Locomotive loc, Body body)
    {
        boolean overItsCars = true;
        Set<String> ahead = new HashSet<>(body.reach.keySet());
        for (Edge edge : path)
        {
            for (int at = 0; at < edge.getPlaceIds().size(); at++)
            {
                String place = edge.getPlaceIds().get(at);
                overItsCars &= ahead.remove(place);
                // Where nothing is ever set, only a turned train is held to its leg, as it leaves over its cars (OB-760)
                if (!overItsCars && edge.neverSet.contains(place)) continue;
                Set<String> lies = body.legs.get(place), goes = lies == null ? null : legsAt(edge, at);
                // Two roads that share neither square cross, on one setting
                if (goes != null && !goes.equals(lies) && !Collections.disjoint(goes, lies))
                    return I18n.f("autolayout.errorTrackCoveredByStandingTrain", loc.getName(), Layout.placeNameOf(edge));
            }
        }

        String why = null;
        for (Body way : body.ways) if ((why = whyItWouldMeetItsOwnTail(path, loc, way)) == null) return null;
        return why != null ? why : whyItWouldMeetItsOwnTail(path, loc, body.reach);
    }

    /**
     * Why this train would run into its own tail on this route, given where its body lies (OB-294; Adam: "the check
     * should pass if the train would be gone").  The head may come back to a place only once the tail has left it;
     * only measured track binds.
     */
    static String whyItWouldMeetItsOwnTail(List<Edge> path, Locomotive loc, Map<String, Integer> reach)
    {
        if (path == null || path.isEmpty() || loc == null || loc.getTrainLength() == null || loc.getTrainLength() <= 0)
        {
            return null;
        }

        int length = loc.getTrainLength();

        // Indexed below, and the planner hands in linked lists.
        if (!(path instanceof java.util.RandomAccess)) path = new ArrayList<>(path);

        // Where the tail must have reached, along the journey, before each place is free of the train again.
        Map<String, Integer> freeOnceTheTailPasses = new HashMap<>();

        // And how far the ROUTE had run when the head left each place, and in which of its edges. A place of the body
        // was left before the journey began, in no edge (-1).
        Map<String, Integer> routeRunWhenLeft = new HashMap<>();
        Map<String, Integer> edgeWhenLeft = new HashMap<>();

        // And where in that edge the head left each place - after any repeats of the same square that follow it.
        Map<String, Integer> leftAt = new HashMap<>();

        // WHAT MASS ASSIGN WOULD ASK FOR, place by place along the route (OB-297): the key of the piece, switch or
        // shared square each place lies in that the build marked as still wanting a length, or one key per edge with
        // nothing measured on it on a configuration built before the marks.  NOT THE SQUARE: a square with no length
        // inside a measured piece is how a short piece drawn over several squares is stored.  The note counts the keys
        // once each.
        List<String> askedAlong = new ArrayList<>();

        // Where each edge's places start in that list.
        List<Integer> startsAt = new ArrayList<>();

        // AND WHETHER EACH PLACE IS MEASURED (OB-300), in the same order: a length, or answered 0 on purpose.
        List<Boolean> measuredAlong = new ArrayList<>();

        // LEAVING OVER ITS OWN BODY: the first place the route goes to, other than the square the train stands on, is
        // one its body lies on (a train turned where it stands).  The first only, or a route looping back within one
        // edge would match.
        String firstOut = null;

        for (String place : path.get(0).getPlaceIds())
        {
            if (!StandingTrains.isTheSquareOf(place, path.get(0).getStart()))
            {
                firstOut = place;

                break;
            }
        }

        boolean leavesOverItsBody = reach != null && firstOut != null && reach.containsKey(firstOut);

        if (reach != null && !leavesOverItsBody)
        {
            for (Map.Entry<String, Integer> lying : reach.entrySet())
            {
                freeOnceTheTailPasses.put(lying.getKey(), -lying.getValue());
                routeRunWhenLeft.put(lying.getKey(), 0);
                edgeWhenLeft.put(lying.getKey(), -1);
                leftAt.put(lying.getKey(), -1);
            }
        }

        int travelled = 0;

        String previous = null;

        // THE TIGHTEST RETURN, and where, and how much of its way round has no length.
        Integer tightest = null;
        Edge tightestOn = null;
        int tightestUnmeasured = 0;

        for (int i = 0; i < path.size(); i++)
        {
            Edge edge = path.get(i);

            List<String> ids = edge.getPlaceIds();
            List<Integer> spans = edge.getPlaceLengths();

            // A configuration that describes no places says nothing about where the train is.
            if (ids.size() != spans.size()) return null;

            startsAt.add(askedAlong.size());

            for (int at = 0; at < ids.size(); at++) askedAlong.add(askedFor(edge, i, at));

            for (int at = 0; at < ids.size(); at++)
            {
                measuredAlong.add((spans.get(at) != null && spans.get(at) > 0) || edge.isPlaceAnswered(ids.get(at)));
            }

            for (int at = 0; at < ids.size(); at++)
            {
                String place = ids.get(at);

                // The same square twice in a row is one hop ending where the next begins, not a return to it.
                if (place.equals(previous)) continue;

                previous = place;

                Integer free = freeOnceTheTailPasses.get(place);

                // JUDGED WHERE THE WAY ROUND IS MEASURED (OB-300): some length run on it since the head left the place,
                // or every place on it answered 0 on purpose (a loop answered 0 all the way round is refused to any
                // train lying on it).
                if (free != null && (travelled - routeRunWhenLeft.get(place) > 0
                    || measuredThroughout(measuredAlong, edgeWhenLeft.get(place) < 0 ? -1
                        : startsAt.get(edgeWhenLeft.get(place)) + leftAt.get(place), startsAt.get(i) + at)))
                {
                    int wayRound = travelled - free;

                    if (tightest == null || wayRound < tightest)
                    {
                        tightest = wayRound;
                        tightestOn = edge;
                        tightestUnmeasured = 0;

                        // What Mass Assign would ask for on the way round (OB-297).
                        int leftIn = edgeWhenLeft.get(place);

                        tightestUnmeasured = askedForOnTheWayRound(askedAlong,
                            leftIn < 0 ? -1 : startsAt.get(leftIn) + leftAt.get(place), startsAt.get(i) + at);
                    }
                }

                travelled += spans.get(at) == null ? 0 : Math.max(0, spans.get(at));

                freeOnceTheTailPasses.put(place, travelled);
                routeRunWhenLeft.put(place, travelled);
                edgeWhenLeft.put(place, i);

                // Left after the last of any repeats of the same square that follow it here.
                int leftAtIndex = at;

                while (leftAtIndex + 1 < ids.size() && ids.get(leftAtIndex + 1).equals(place)) leftAtIndex++;

                leftAt.put(place, leftAtIndex);
            }

            // A TURN ON THE WAY: the body is ahead of the train from here, and the question starts again.
            Point turn = edge.getEnd();

            if (i + 1 < path.size() && turn != null && turn.isReversing())
            {
                freeOnceTheTailPasses.clear();
                routeRunWhenLeft.clear();
                edgeWhenLeft.clear();
                leftAt.clear();
            }
        }

        if (tightest == null || length <= tightest) return null;

        String why = I18n.f("autolayout.errorWouldMeetItsOwnTail", loc.getName(), Layout.placeNameOf(tightestOn), tightest, length);

        // AND WHAT IS NOT MEASURED ON THE WAY ROUND: measured, it may be long enough.  After a full stop: the sentence
        // before it has none.
        return tightestUnmeasured > 0 ? why + ". " + I18n.f("autolayout.errorOwnTailPartlyUnmeasured", tightestUnmeasured)
            : why;
    }

    /**
     * What Mass Assign Lengths would ask a length for at this place of an edge, as a key, or null (OB-297).
     *
     * @param index the edge's place in the route, which keys an edge of the old reading
     * @param at the place's index in the edge
     */
    static String askedFor(Edge edge, int index, int at)
    {
        if (edge.knowsPiecesToMeasure()) return edge.pieceToMeasure(edge.getPlaceIds().get(at));

        // NOR ON A LEG ANSWERED THROUGHOUT (OB-300): measured track of no length, which a refusal must not send the
        // operator to measure again.
        if (edge.isMeasured()) return null;

        for (Integer span : edge.getPlaceLengths())
        {
            if (span != null && span > 0) return null;
        }

        return "edge " + index;
    }

    /**
     * Whether the way round between two points of the route is measured throughout (OB-300): at least one place
     * strictly between them, every one with a length or answered 0 on purpose.
     *
     * @param left where the place was left, -1 for before the journey began
     * @param back where the route comes back to it
     */
    static boolean measuredThroughout(List<Boolean> measuredAlong, int left, int back)
    {
        int from = Math.max(0, left + 1);

        if (from >= back) return false;

        for (int g = from; g < back; g++)
        {
            if (g >= measuredAlong.size() || !measuredAlong.get(g)) return false;
        }

        return true;
    }

    /**
     * How many things Mass Assign would ask for over the places strictly between two points of the route, each once
     * (OB-297).
     *
     * @param left where the place was left, -1 for before the journey began
     * @param back where the route comes back to it
     */
    static int askedForOnTheWayRound(List<String> askedAlong, int left, int back)
    {
        Set<String> keys = new java.util.HashSet<>();

        for (int g = Math.max(0, left + 1); g < back && g < askedAlong.size(); g++)
        {
            if (askedAlong.get(g) != null) keys.add(askedAlong.get(g));
        }

        return keys.size();
    }

    /**
     * Why this train does not fit anywhere this path would put it to rest, or null (MT-262): the destination and any
     * square it turns at (MT-333).  The one predicate for "it does not fit", over the station's stated capacity and
     * the measured track into it.
     */
    public static String whyTooLongForThisRoute(List<Edge> path, Locomotive loc)
    {
        if (path == null || path.isEmpty() || loc == null) return null;

        Point ending = path.get(path.size() - 1).getEnd();

        if (ending == null) return null;

        // THE STATION'S STATED CAPACITY.  `Point.validateTrainLength` is the rule; it answers true for anything that is
        // not a destination and for a limit of zero.
        if (!ending.validateTrainLength(loc))
        {
            return I18n.f("autolayout.errorTrainLengthTooLong", Layout.placeNameOf(ending));
        }

        // The track where the train comes to rest (MT-333); applies only where lengths are specified.  The room is
        // asked of every prefix path[0..i], the destination being the last, so the two cannot disagree.  A null
        // answer means "cannot judge" and is passed over; the message names the square that is short.  The prefix
        // is copied into an ArrayList because callers hand in linked lists and `subList` is asked path.size() times.
        if (loc.getTrainLength() == null || loc.getTrainLength() <= 0) return null;

        List<Edge> ordered = new ArrayList<>(path);

        for (int i = 0; i < ordered.size(); i++)
        {
            boolean berth = i == ordered.size() - 1;

            Point here = ordered.get(i).getEnd();

            // A SQUARE THE TRAIN TURNS AT IS JUDGED LIKE A BERTH (Adam: "Refused both because of the berth (3<4) and
            // the track length that potentially couldn't fit the train while reversing").  The train stands still at
            // the reversing point with its body stretched back over the approach, so a shorter approach leaves it
            // hanging off the measured track.
            boolean comesToRest = berth || (here != null && here.isReversing());

            // A SQUARE THE TRAIN ONLY PASSES IS NOT JUDGED (MT-333): what is judged is where a train comes to rest.
            if (!comesToRest) continue;

            Integer room = measuredRoomAtTheEndOf(ordered.subList(0, i + 1), loc);

            if (room == null || loc.getTrainLength() <= room) continue;

            // A station autonomy may choose takes a train its measured route in holds (FR-087; OB-207): it only ever
            // ALLOWS, the room rule above having already refused.  `whyABerthCannotHoldIt` is the other half.
            if (berth && TrainFit.theApproachItselfHoldsIt(ordered.subList(0, i + 1), loc)) continue;

            if (here == null || berth)
            {
                // THE BOUND THAT REFUSED: at a station autonomy may choose, the route in was asked too, and it is the
                // larger of the two; quoting the room past the switch said the square holds less than it does.
                int refusedAt = berth && ending != null && ending.isAutoDestination()
                    ? Math.max(room, TrainFit.measuredRouteIn(ordered)) : room;

                return I18n.f("autolayout.errorTrainTooLongForBerth", loc.getName(),
                    Layout.placeNameOf(ending), refusedAt, loc.getTrainLength());
            }

            return I18n.f("autolayout.errorTrainTooLongOnTheWay", loc.getName(), Layout.placeNameOf(here),
                room, loc.getTrainLength(), Layout.placeNameOf(ending));
        }

        return null;
    }

    /**
     * The measured room a train has to stand in at the end of this path (MT-262), prefixes included, so a mid-route
     * turn is asked by the same walk.  Pure.  Null where the question does not arise: unmeasured is unknown, not zero.
     */
    public static Integer measuredRoomAtTheEndOf(List<Edge> path, Locomotive loc)
    {
        if (loc == null || loc.getTrainLength() == null || loc.getTrainLength() <= 0) return null;

        if (path == null || path.isEmpty()) return null;
        // FROM THE LAST SWITCH, NOT FROM THE START OF THE ROUTE: between the switch and the station the length must be
        // >= the length of the train, in any direction over the points, to be safe.  So this walks the route BACKWARDS
        // and stops at the first edge that crosses a switch, adding only the part of that edge after it.  An unmeasured
        // edge still answers null (this guard acts on measurements, not their absence).
        int room = 0;

        // WHETHER ANY MEASURED TRACK WAS COUNTED: a room of 0 answered on purpose is a room, not an unknown (Adam: "We
        // need to find a way to allow trains in atomic mode in as well if the total track lengths allow").
        boolean counted = false;

        for (int i = path.size() - 1; i >= 0; i--)
        {
            Edge segment = path.get(i);

            // AND A REVERSAL STOPS THE COUNT, exactly as a switch does: a train that turns part way along comes to rest
            // on the track after the turn only, and both the reversal and the berth need to be long enough.  The second
            // bound is at the turn itself, in `whyTooLongForThisRoute` (`core.testNonReversibleTrains` carries the
            // figures).  The last edge of whatever list is handed in is exempt, because its end is the square being
            // asked about.  ANY reversing point counts.
            if (i < path.size() - 1 && segment.getEnd() != null && segment.getEnd().isReversing())
            {
                return counted ? room : null;
            }

            if (segment.crossesASwitch())
            {
                // BOUNDED BUT UNMEASURED (-1), and what has already been counted still stands: two units of measured
                // berth prove a four-unit train does not fit; an unmeasured stretch behind them cannot unprove it.
                // `room > 0` separates the halves of the ruling.
                if (segment.getRoomAtTheEnd() < 0)
                {
                    // THE SEGMENT BOUNDS THE STRETCH INSIDE IT: the room that matters is the track after the last
                    // switch, which is part of this segment and so cannot be longer than it.  The bound over-states the
                    // real room, so it only ever REFUSES more and never admits anything new.
                    int bound = room + segment.getLength();

                    return bound > 0 ? bound : null;
                }

                return room + segment.getRoomAtTheEnd();
            }

            // AN UNMEASURED SEGMENT ENDS THE COUNT, it does not cancel it: it contributes no room and no answer.  A
            // SEGMENT ANSWERED 0 ON PURPOSE IS MEASURED: it adds nothing and the count walks on.
            if (segment.getLength() <= 0 && !segment.isMeasured()) return counted ? room : null;

            room += Math.max(0, segment.getLength());

            counted = true;
        }

        // No switch anywhere on the route, so nothing bounds where the train may stand except the route itself.
        return room;
    }

    /**
     * The length of the square an edge arrives on, which its sensor reports the head entering: the edge's last place,
     * 0 where it records none, never more than the edge.
     */
    static int arrivingSquare(Edge edge)
    {
        List<Integer> lengths = edge == null ? null : edge.getPlaceLengths();

        if (lengths == null || lengths.isEmpty()) return 0;

        Integer last = lengths.get(lengths.size() - 1);

        return last == null ? 0 : Math.max(0, Math.min(last, edge.getLength()));
    }

    /**
     * Whether an edge the head has passed may be handed back: reported clear, and unlocked.  Neither may rest on a
     * guess about the tail: "cannot be known" means "the train is still there", except on a path with nothing measured.
     *
     * @param pathIsUnmeasured whether nothing on this path is measured (`pathIsUnmeasured`), computed over the whole
     *        path before the run
     * @param behind how far the head has traveled since the END of the edge in question
     * @param trainLength the train's length, or null
     * @return whether the tail is provably clear of it
     */
    public static boolean tailHasProvablyPassed(boolean pathIsUnmeasured, int behind,
        Integer trainLength)
    {
        // A property of the whole path, asked once: a running total would read unmeasured until the first measured
        // edge.
        if (pathIsUnmeasured) return true;

        int length = trainLength == null ? 0 : trainLength;

        return behind >= length;
    }

    /**
     * Whether nothing on this path is measured (Edge.isMeasured), so such a path holds its edges, the safe direction.
     */
    static boolean pathIsUnmeasured(List<Edge> path)
    {
        for (Edge edge : path)
        {
            if (edge != null && edge.isMeasured()) return false;
        }

        return true;
    }

    /**
     * The track non-atomic mode could release under a train: the atomic-routes gate's question.  Non-atomic mode is
     * unsafe only where a whole path is unmeasured, so these are the unmeasured rails from whose far end an active
     * destination is reachable over unmeasured track alone.  An answered 0 is a measure (Adam: "0 lengths count as
     * measures, so non-atomic should be allowed").  Relies on every path ending at a destination (bfs,
     * HomeStaging.firstClearRoute).  Returns the rails named by the two places each joins,
     */
    public java.util.List<String> unmeasuredTrackThatCouldBeReleased()
    {
        java.util.List<Edge> unmeasured = new java.util.ArrayList<>();

        for (Edge edge : owner.edges.values())
        {
            if (edge == null || edge.getStart() == null || edge.getEnd() == null) continue;

            if (edge.isMeasured()) continue;

            unmeasured.add(edge);
        }

        // The points from which an active destination is reachable over unmeasured track, walked back from each
        // destination.
        Set<String> reaches = new LinkedHashSet<>();

        java.util.List<Point> frontier = new java.util.ArrayList<>();

        for (Point p : owner.points.values())
        {
            if (p != null && p.isDestination() && p.isActive() && reaches.add(p.getName())) frontier.add(p);
        }

        while (!frontier.isEmpty())
        {
            Point here = frontier.remove(frontier.size() - 1);

            for (Edge edge : unmeasured)
            {
                if (edge.getEnd() != here) continue;

                Point back = edge.getStart();

                // Not through a point a path may not run through.
                if (back == null || !back.isActive()) continue;

                if (reaches.add(back.getName())) frontier.add(back);
            }
        }

        Set<String> rails = new LinkedHashSet<>();

        for (Edge edge : unmeasured)
        {
            // The rail can be released only if the rest of the way to a destination is unmeasured too.
            if (!reaches.contains(edge.getEnd().getName())) continue;

            String from = Layout.placeNameOf(edge.getStart());
            String to = Layout.placeNameOf(edge.getEnd());

            rails.add(from.compareTo(to) <= 0 ? from + " - " + to : to + " - " + from);
        }

        java.util.List<String> out = new java.util.ArrayList<>(rails);

        java.util.Collections.sort(out);

        return out;
    }

    /**
     * Every locomotive autonomy would run, with its train length, 0 where it has none (MT-533); by name,
     * alphabetically.
     */
    public java.util.Map<String, Integer> trainLengths()
    {
        java.util.Map<String, Integer> out = new java.util.TreeMap<>();

        for (Locomotive loc : owner.getLocomotivesToRun())
        {
            if (loc == null) continue;

            out.put(loc.getName(), loc.getTrainLength() == null ? 0 : loc.getTrainLength());
        }

        return new java.util.LinkedHashMap<>(out);
    }

    /**
     * The locomotives autonomy would run that have no train length: the other half of what makes non-atomic mode
     * unsafe, since with a length of 0 an edge is handed back with the whole train on it.  Names, alphabetically.
     */
    public java.util.List<String> trainsWithNoLength()
    {
        java.util.List<String> out = new java.util.ArrayList<>();

        for (Locomotive loc : owner.getLocomotivesToRun())
        {
            if (loc == null) continue;

            if (loc.getTrainLength() == null || loc.getTrainLength() <= 0) out.add(loc.getName());
        }

        java.util.Collections.sort(out);

        return out;
    }

    /**
     * Whether a station autonomy may choose takes this train because the measured route in holds it (FR-087).  It only
     * allows, where the room rule refused, never beyond measuredRouteIn.  `path` ends at the square the train rests on.
     */
    public static boolean theApproachItselfHoldsIt(List<Edge> path, Locomotive loc)
    {
        if (path == null || path.isEmpty() || loc == null) return false;

        if (loc.getTrainLength() == null || loc.getTrainLength() <= 0) return false;

        Point ending = path.get(path.size() - 1).getEnd();

        // isAutoDestination is "Can Be Chosen In Full Autonomy".
        if (ending == null || !ending.isAutoDestination()) return false;

        return loc.getTrainLength() <= measuredRouteIn(path);
    }

    /**
     * How much measured track the route in holds, counted back from where it ends (FR-087): leg by leg while each is
     * measured, an answered 0 counting nothing (Adam: "we can't possibly have positive lengths everywhere because the
     * tracks just aren't that long."), and never back past a square the train turns at.  0 for none.
     */
    public static int measuredRouteIn(List<Edge> path)
    {
        if (path == null) return 0;

        int held = 0;

        for (int i = path.size() - 1; i >= 0; i--)
        {
            if (i < path.size() - 1 && path.get(i).getEnd() != null && path.get(i).getEnd().isReversing()) break;

            int leg = path.get(i).getLength();

            if (leg <= 0 && !path.get(i).isMeasured()) break;

            held += Math.max(0, leg);
        }

        return held;
    }

    /**
     * Where a train's body lies at a Point, with how far behind the head each place begins (OB-294): along the road
     * given (a Return Home plan's), else what the Point records.
     */
    Body bodyOfATrainAt(Point standing, Locomotive loc, List<Edge> road)
    {
        Body body = new Body();
        if (standing == null || loc == null || loc.getTrainLength() == null || loc.getTrainLength() <= 0) return body;

        boolean given = road != null && !road.isEmpty();
        List<Edge> rails = owner.standingTrains().walkTail(standing, loc, given
            ? owner.standingTrains().entrySideOf(road.get(road.size() - 1), standing) : standing.getArrivedFrom(),
            given ? road : standing.getArrivedAlong(), new LinkedHashMap<>(), new LinkedHashMap<>(), body);

        // A first rail that only leaves here was picked by where it points, a guess
        if (!rails.isEmpty() && !rails.get(rails.size() - 1).getEnd().isSamePlaceAs(standing))
        {
            body.legs.clear();
            return body;
        }
        for (Edge rail : rails)
        {
            for (int at = 0; at < rail.getPlaceIds().size(); at++)
            {
                String place = rail.getPlaceIds().get(at);
                if (body.reach.containsKey(place)) body.legs.put(place, legsAt(rail, at));
            }
        }

        return body;
    }
}
