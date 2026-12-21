package org.traincontrol.automation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import org.traincontrol.base.Locomotive;

/** The sensors past its next one that a run's train counts at when pressed (FR-320), from where it sets off or turns. */
final class LaterSensors
{
    // What `held` answers besides a point: every press was let go, and the next sensor answered
    static final int NONE = -2, NEXT = -1;
    // The rails back a train with a length may lie where the track's is unknown (behaviour/tail.md 5d)
    private static final int RAILS_BACK = 4;
    private final Locomotive loc;
    /** In milliseconds; the unit test sets it. */
    LongSupplier clock = () -> System.nanoTime() / 1000000;
    /** The sensors the train may lie over, which its own cars trip as they roll on: around its start, and each passed. */
    private final Set<String> under = new HashSet<>();
    /** The sensors looked at, and where on the route. */
    final Map<String, Integer> ahead = new LinkedHashMap<>();
    private final Map<String, Reading> readings = new HashMap<>();
    /** The furthest point whose press has held, whether another has begun, and whether the wait ended for one. */
    private int counted = NEXT;
    private boolean pressed = false, seen = false;

    /** A sensor as it last settled, occupied until known clear, and since when it has read otherwise, or -1. */
    private static final class Reading
    {
        private boolean occupied = true;
        private long since = -1;
    }

    /** @param out the rail it leaves by: cars on that side, as after a turn, are ahead, and a press of theirs is true */
    LaterSensors(Layout rail, Edge out, Locomotive loc, Integer length)
    {
        this.loc = loc;
        // With no length, only the start's own: no guess at how far back it reaches (Adam, D516)
        if (length == null || length <= 0) under.add(out.getStart().getS88());
        else lieOver(rail, out.getStart(), tileBeside(out, out.getStart()), length * RAILS_BACK, length, new HashMap<>());
    }
    /** Adds the sensor here and those reached by any rail not on this side, `left` RAILS_BACKths of a unit back. */
    private void lieOver(Layout rail, Point here, String side, int left, int length, Map<String, Integer> walked)
    {
        String key = tileOf(here) + " from " + side;
        if (left < 0 || left <= walked.getOrDefault(key, -1)) return;

        // The first square costs nothing: the head may have only just entered it
        int square = walked.isEmpty() ? 0 : squareOf(rail, here);
        walked.put(key, left);
        under.add(here.getS88());
        for (Edge e : rail.getEdges())
        {
            boolean arrives = e.getEnd().isSamePlaceAs(here);
            Point back = arrives ? e.getStart() : e.getEnd();
            // On a hand-written graph, which gives no sides, only rails arriving are behind
            if (arrives == e.getStart().isSamePlaceAs(here) || !arrives && e.getPlaceIds().isEmpty()
                || tileBeside(e, arrives ? e.getEnd() : e.getStart()).equals(side)) continue;

            int between = e.isMeasured() ? (e.getLength() - TrainFit.arrivingSquare(e)) * RAILS_BACK
                : back.hasS88() ? length : 0;
            lieOver(rail, back, tileBeside(e, back), left - square * RAILS_BACK - between, length, walked);
        }
    }
    /** The length of a point's own square, as the rails arriving there record it. */
    private static int squareOf(Layout rail, Point here)
    {
        int least = Integer.MAX_VALUE;
        for (Edge e : rail.getEdges()) if (e.getEnd().isSamePlaceAs(here)) least = Math.min(least, TrainFit.arrivingSquare(e));
        return least == Integer.MAX_VALUE ? 0 : least;
    }
    /** The tile an edge runs over beside one of its ends: the side of that square it is on. */
    private static String tileBeside(Edge e, Point end)
    {
        List<String> places = e.getPlaceIds();
        if (e.getStart() == end) return places.isEmpty() ? tileOf(e.getEnd()) : StandingTrains.tileOf(places.get(0));
        return places.size() < 2 ? tileOf(e.getStart()) : StandingTrains.tileOf(places.get(places.size() - 2));
    }
    private static String tileOf(Point point)
    {
        return point.getBlock() == null ? point.getName() : StandingTrains.tileOf(point.getBlock());
    }
    /** Moves on to the end of edge `i`, to look at the sensors past it up to a point it may turn at. */
    void lookPast(List<Edge> path, int i, Predicate<Point> mayTurn)
    {
        under.add(path.get(i).getEnd().getS88());
        ahead.clear();
        for (int j = i; j < path.size() - 1 && !mayTurn.test(path.get(j).getEnd()); j++)
        {
            Point later = path.get(j + 1).getEnd();
            if (later.hasS88() && !under.contains(later.getS88())) ahead.putIfAbsent(later.getS88(), j + 1);
        }
    }
    /** Reads the sensors ahead: a change counts once held; a clear begins again where not `watched` since the last. */
    void look(boolean watched)
    {
        long now = clock.getAsLong();
        pressed = false;
        for (Map.Entry<String, Integer> each : ahead.entrySet())
        {
            Reading r = readings.computeIfAbsent(each.getKey(), s88 -> new Reading());
            boolean occupied = isOccupied(each.getKey());
            if (r.occupied && !watched) r.since = -1;

            // With the option off a press is none, and none later either once the option is on
            if (occupied && !Layout.COUNT_LATER_SENSORS) r.occupied = true;
            else if (r.since >= 0 && now - r.since >= Locomotive.FEEDBACK_DURATION_THRESHOLD && (r.occupied || occupied))
            {
                r.occupied = !r.occupied;
                r.since = -1;
                if (r.occupied) counted = Math.max(counted, each.getValue());
            }
            if (occupied == r.occupied) r.since = -1;
            else if (r.since < 0) r.since = now;
            pressed |= occupied && !r.occupied;
        }
    }
    /** Whether a wait for the next sensor is over for a press seen here, which `held` then follows; the option on. */
    boolean sees(String next)
    {
        look(true);
        return seen |= Layout.COUNT_LATER_SENSORS && (counted >= 0 || pressed || !ahead.isEmpty() && isOccupied(next));
    }
    /** Follows what `sees` saw: the furthest point whose press holds, NEXT for the next sensor's, NONE once all let go. */
    int held(String next, BooleanSupplier over)
    {
        if (!seen) return NEXT;
        seen = false;
        for (long since = -1; !over.getAsBoolean(); loc.delay(10))
        {
            look(true);
            int point = counted;
            counted = NEXT;
            if (point >= 0) return point;

            long now = clock.getAsLong();
            if (!isOccupied(next))
            {
                if (!pressed) return NONE;
                since = -1;
            }
            else if (since < 0) since = now;
            else if (now - since >= Locomotive.FEEDBACK_DURATION_THRESHOLD) return NEXT;
        }
        return NEXT;
    }
    private boolean isOccupied(String s88)
    {
        return loc.isFeedbackSet(s88) && loc.getFeedbackState(s88);
    }
}
