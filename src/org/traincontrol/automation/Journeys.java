package org.traincontrol.automation;

import org.traincontrol.base.Locomotive;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.CopyOnWriteArrayList;

/** How a train is driven along its route, and where it stands and faces once it has turned. */
public final class Journeys
{
    private final Layout owner;

    Journeys(Layout owner)
    {
        this.owner = owner;
    }

    /** Thrown to leave through executePath's cleanup. */
    static class JourneyEnded extends RuntimeException
    {
    }
    /** A journey `endTheRunNow` ended while its train stood: its timetable entry runs again on a resume. */
    static final class JourneyNeverSetOff extends JourneyEnded
    {
    }

    /** Follows a locomotive rename in the records kept by name: where the railway turned it, and the cells per side. */
    public void locRenamed(String from, String to)
    {
        if (from == null || to == null) return;

        String turnedAt = owner.reversedOnArrival.remove(from);

        if (turnedAt != null) owner.reversedOnArrival.put(to, turnedAt);

        for (Point p : owner.getPoints()) p.listedLocRenamed(from, to);
    }

    /** What the turned-on-arrival record holds for this train, for tests: the square it was turned at, or null. */
    public String turnedOnArrivalAt(String name)
    {
        return name == null ? null : owner.reversedOnArrival.get(name);
    }
    /**
     * The locomotives turned around at their destination since this was last asked, each against the Point it stood on;
     * drained, so the caller puts back what it could not write.  Removed by key and value, so a turn recorded
     * meanwhile survives.
     *
     * @return the names against the Points they turned at, possibly empty, never null
     */
    public java.util.Map<String, String> takeReversalsOnArrival()
    {
        java.util.Map<String, String> taken = new java.util.LinkedHashMap<>(owner.reversedOnArrival);

        for (java.util.Map.Entry<String, String> turn : taken.entrySet())
        {
            owner.reversedOnArrival.remove(turn.getKey(), turn.getValue());
        }

        return taken;
    }

    /**
     * The free plain copy of the same square that a train coming in by this path's last leg would have driven onto, or
     * null (a real terminus, or no plain copy for this approach).
     */
    Point plainSiblingFor(Point arrived, List<Edge> path)
    {
        if (arrived == null || path == null || path.isEmpty()) return null;

        if (!arrived.isTerminus() && !arrived.isReversing()) return null;

        Point cameFrom = path.get(path.size() - 1).getStart();

        if (cameFrom == null) return null;

        for (Point sibling : owner.points.values())
        {
            if (sibling == arrived || !arrived.isSamePlaceAs(sibling)) continue;

            if (sibling.isTerminus() || sibling.isReversing()) continue;

            // Reachable from the same approach: the copy this train would have driven onto.
            if (owner.getEdge(cameFrom.getName(), sibling.getName()) == null) continue;

            if (sibling.getCurrentLocomotive() != null) continue;

            return sibling;
        }

        return null;
    }

    /**
     * Moves a train that declined to turn off the turning copy of its square onto the plain copy its approach reaches,
     * since the two copies face opposite ways.  The tail comes with it: the carriages have not moved.  A compulsory
     * turn has no plain copy, so the train stays.
     */
    private void standOnTheCopyItDidNotTurnOn(Point arrived, Locomotive loc, List<Edge> path)
    {
        if (arrived == null || loc == null || path == null || path.isEmpty()) return;

        // A real terminus passes this test too; it has no plain sibling, so the search below finds nothing.
        if (!arrived.isTerminus() && !arrived.isReversing()) return;

        // Asked ahead of the arrival too, by copyItWillStandOn (OB-314).
        Point sibling = plainSiblingFor(arrived, path);

        if (sibling != null)
        {
            // The route with it (MT-335).
            moveToCopy(arrived, sibling, loc);

            // The station, not the copy (see placeNameOf).
            owner.control.logf("autolayout.log.stoodOnTheCopyItFaces", Layout.placeNameOf(arrived));

            return;
        }

        // Nothing to move it to: expected at a real terminus, logged on a may-turn square.
        if (!mustTurnAt(arrived)) owner.control.logf("autolayout.log.noPlainCopyToStandOn", Layout.placeNameOf(arrived));
    }

    /**
     * Whether a train arriving on this turning copy from that Point has no copy of its square to stand facing on (the
     * end of a "may change direction" line is one: kept facing on there, a train would stand facing back out).
     */
    public boolean noCopyFacesOnFrom(Point arrived, Point cameFrom)
    {
        if (arrived == null || cameFrom == null) return false;

        if (!arrived.isTerminus() && !arrived.isReversing()) return false;

        // A copy with no block counts: the build gives a single-copy square no block.

        for (Point sibling : owner.points.values())
        {
            if (sibling == arrived || !arrived.isSamePlaceAs(sibling)) continue;

            if (sibling.isTerminus() || sibling.isReversing()) continue;

            if (owner.getEdge(cameFrom.getName(), sibling.getName()) != null) return false;
        }

        return true;
    }

    /** noCopyFacesOnFrom asked of every Point an edge reaches this copy from; false for a copy nothing reaches. */
    boolean noCopyFacesOnFromAnyWayIn(Point arrived)
    {
        boolean reached = false;

        for (Edge edge : owner.edges.values())
        {
            if (edge.getEnd() != arrived) continue;

            reached = true;

            if (!noCopyFacesOnFrom(arrived, edge.getStart())) return false;
        }

        return reached;
    }

    /**
     * The copy of its square a train that turned on arriving here is stood on: one facing the way it came in,
     * preferring a destination, then one that does not turn trains.  Null if the square is not split or none faces it.
     */
    Point copyAfterTheTurn(Point arrived, String cameInBy)
    {
        if (arrived == null || cameInBy == null || arrived.getCopyFacing() == null) return null;

        // Already facing that way, on a copy trains may arrive at: it stays.
        if (cameInBy.equals(arrived.getCopyFacing()) && arrived.isDestination()) return arrived;

        Point best = null;

        int rank = Integer.MAX_VALUE;

        for (Point copy : owner.points.values())
        {
            if (!arrived.isSamePlaceAs(copy) || !cameInBy.equals(copy.getCopyFacing())) continue;

            int r = (copy.isDestination() ? 0 : 2) + (copy.isTerminus() || copy.isReversing() ? 1 : 0);

            if (r < rank)
            {
                rank = r;
                best = copy;
            }
        }

        return best;
    }

    /**
     * Moves a train that has just turned onto the copy of its square it now faces on from, as
     * standOnTheCopyItDidNotTurnOn does, and points the turn record at it.
     */
    private void standOnTheCopyItFacesAfterTheTurn(Point arrived, Locomotive loc)
    {
        if (arrived == null || loc == null || arrived.getCurrentLocomotive() != loc) return;

        Point onto = copyAfterTheTurn(arrived, arrived.getArrivedFrom());

        if (onto == null || onto == arrived) return;

        if (onto.getCurrentLocomotive() != null && onto.getCurrentLocomotive() != loc) return;

        moveToCopy(arrived, onto, loc);

        if (loc.getName() != null && arrived.getName().equals(owner.reversedOnArrival.get(loc.getName())))
        {
            owner.reversedOnArrival.put(loc.getName(), onto.getName());
        }

        // Nothing logged: the turn itself is, and the copy is bookkeeping the operator cannot see.
    }

    /**
     * The path a timetable entry runs from where its train stands: as recorded if it stands on the start copy; if it
     * stands on another copy of that square facing the same way, with the start copy free, the same path with its first
     * edge swapped for that copy's edge to the same next Point; otherwise null.  The train is not moved.
     */
    public List<Edge> pathFromWhereItStands(List<Edge> path, Locomotive loc)
    {
        if (path == null || path.isEmpty() || loc == null) return null;

        Point start = path.get(0).getStart();

        if (loc.equals(start.getCurrentLocomotive())) return path;

        if (start.getCopyFacing() == null || start.getCurrentLocomotive() != null) return null;

        Point next = path.get(0).getEnd();

        for (Point copy : owner.points.values())
        {
            if (copy == start || !loc.equals(copy.getCurrentLocomotive()) || !copy.isSamePlaceAs(start)
                || !start.getCopyFacing().equals(copy.getCopyFacing()))
            {
                continue;
            }

            Edge first = owner.edges.get(Edge.getEdgeName(copy, next));

            if (first == null) return null;

            List<Edge> from = new java.util.ArrayList<>(path);

            from.set(0, first);

            return from;
        }

        return null;
    }

    /** Whether every copy of this square turns trains, so turning there was compulsory, not the operator's choice. */
    private boolean mustTurnAt(Point square)
    {
        for (Point copy : owner.points.values())
        {
            if (!square.isSamePlaceAs(copy)) continue;

            if (!copy.isTerminus() && !copy.isReversing()) return false;
        }

        return true;
    }

    /**
     * Puts back reversals that were drained but not written (may be null or empty).  putIfAbsent, so a newer record of
     * a train that has since arrived elsewhere is not overwritten.
     */
    public void restoreReversalsOnArrival(java.util.Map<String, String> unwritten)
    {
        if (unwritten == null) return;

        for (java.util.Map.Entry<String, String> turn : unwritten.entrySet())
        {
            if (turn.getKey() != null && turn.getValue() != null)
            {
                owner.reversedOnArrival.putIfAbsent(turn.getKey(), turn.getValue());
            }
        }
    }

    /**
     * Waits, at most `atMostMs`, while a running train stands on the sensor its run is waiting for and has not yet
     * recorded (OB-250): a route fired by that sensor asks "where is the train" in the gap.
     */
    public void waitForTheRunToRecord(Locomotive l, long atMostMs)
    {
        if (l == null) return;
        long until = System.currentTimeMillis() + atMostMs;
        boolean interrupted = false;
        while (true)
        {
            String pending = owner.locomotivePendingS88.get(l);
            // Read outside the monitor: the feedback store has a lock of its own.  Recorded already: still pending
            // through a turn.
            boolean onIt = pending != null && !pending.equals(owner.getLatestMilestoneS88(l))
                && owner.control.getFeedbackState(pending);
            long left = until - System.currentTimeMillis();

            // Longer than a press at a later sensor takes to count, it was none (FR-320).
            if (!onIt && (atMostMs - left > 3 * Locomotive.FEEDBACK_DURATION_THRESHOLD || !aLaterSensorIsPressed(l))) break;
            if (left <= 0) break;
            synchronized (owner.pendingS88Monitor)
            {
                if (!java.util.Objects.equals(pending, owner.locomotivePendingS88.get(l))) continue;
                try
                {
                    // Woken when the run moves on, and asked again within 50 ms for a sensor that clears unrecorded.
                    owner.pendingS88Monitor.wait(Math.min(left, 50));
                }
                catch (InterruptedException e)
                {
                    interrupted = true;
                    break;
                }
            }
        }

        if (interrupted) Thread.currentThread().interrupt();
    }

    /** Whether a sensor this train's run has yet to reach reads occupied, with the option on that may count it (FR-320). */
    private boolean aLaterSensorIsPressed(Locomotive l)
    {
        Trip trip = owner.trips.get(l);
        if (!Layout.COUNT_LATER_SENSORS || trip == null || trip.milestones == null) return false;
        // One passed since its last turn never counts, though the route comes back to it (OB-726).
        int turned = Math.max(0, trip.milestonesAtTurn - 1);
        List<Point> reached = new ArrayList<>(trip.milestones);
        for (Edge e : trip.path.subList(reached.size() - 1, trip.path.size()))
        {
            if (reached.lastIndexOf(e.getEnd()) < turned && owner.isFeedbackOccupied(e.getEnd().getS88())) return true;
        }
        return false;
    }

    /**
     * Whether a train that has just arrived here is turned around (MT-368).  A square the door asks about is the
     * operator's call (Adam: "may reverse should always prompt in manual mode"); a terminus nobody is asked about turns
     * the train (MT-245); everything else is shouldReverseAt.  A null policy is autonomy.
     */
    public boolean turnsOnArrival(Point arrived, Locomotive loc, Layout.ReversalPolicy reversals)
    {
        if (arrived == null) return false;

        // Nowhere on the square to stand facing on from the way it came: no choice, or the train stands facing back out
        // and its next journey drives into the end of the line.
        if (loc != null && reversals != null && reversals != Layout.ALWAYS_REVERSE)
        {
            List<Edge> held = owner.explanations().pathHeldBy(loc);

            if (held != null && !held.isEmpty() && held.get(held.size() - 1).getEnd() == arrived
                && noCopyFacesOnFrom(arrived, held.get(held.size() - 1).getStart()))
            {
                return true;
            }
        }

        // A train that cannot reverse is never turned where turning is optional (MT-368); a terminus still turns one
        // that backed into it (MT-245).  Not where a plan decided (ALWAYS_REVERSE, or null).
        if (loc != null && !loc.isReversible() && reversals != null && reversals != Layout.ALWAYS_REVERSE
            && owner.explanations().hasAWayThrough(arrived))
        {
            return false;
        }

        // A square the door asks about is the operator's call, terminus flag or not (asksAbout comes from
        // mayTurnTiles()).
        if (reversals != null && reversals != Layout.ALWAYS_REVERSE && reversals.asksAbout(arrived))
        {
            return reversals.shouldReverse(loc, arrived);
        }

        return arrived.isTerminus() || shouldReverseAt(arrived, arrived, loc, reversals);
    }

    /**
     * Whether a train reaching this point is turned around here.  A point trains do not reverse at: no.  On a journey
     * whose destination is a terminus, a reversing point turns the train without asking, so it backs in (MT-245).
     * Anywhere else the caller's policy decides; a null policy means yes.
     */
    public boolean shouldReverseAt(Point current, Point destination, Locomotive loc,
        Layout.ReversalPolicy reversals)
    {
        if (current == null) return false;

        // Nobody to ask means autonomy; ALWAYS_REVERSE counts as nobody (Adam: "no prompting in return home or auto.").
        if (reversals == null || reversals == Layout.ALWAYS_REVERSE) return current.isReversing();

        // A journey ending at a terminus the door does not ask about turns where the flag says (MT-245): a may-turn
        // square's turning copy is also marked a terminus (OB-205), and only mayTurnTiles() knows which are optional.
        if (destination != null && destination.isTerminus() && !reversals.asksAbout(destination))
        {
            return current.isReversing();
        }

        // In manual mode the door decides which squares are asked about; a reversing copy it does not ask about is a
        // compulsory turn, in every mode.
        if (current.isReversing() && !reversals.asksAbout(current)) return true;

        // mayReverseAt covers the plain copy of a split square, where the default asksAbout answers false.
        if (!mayReverseAt(current) && !reversals.asksAbout(current)) return false;

        return reversals.shouldReverse(loc, current);
    }

    /** Whether a journey could turn at this point, asked without asking the operator, who may not yet be asked. */
    private boolean mayTurnHere(Point point, Layout.ReversalPolicy reversals)
    {
        return point.isReversing()
            || reversals != null && reversals != Layout.ALWAYS_REVERSE && (mayReverseAt(point) || reversals.asksAbout(point));
    }

    /** Logs a press at point `to` counting points `from` up to it as passed, and returns `to`. */
    private int countedAhead(List<Edge> path, int from, int to, Locomotive loc)
    {
        List<String> passed = new ArrayList<>();
        for (Edge e : path.subList(from, to)) if (e.getEnd().getS88() != null) passed.add(e.getEnd().getS88());
        owner.control.logf("autolayout.log.countedAtALaterSensor", loc.getName(), path.get(to).getEnd().getS88(),
            String.join(", ", passed));
        return to;
    }

    /**
     * Whether a point's square is a station (any copy a destination), which decides how a locomotive list is read.  Not
     * the copy's own flag: a barred arrival side's copy is built as no destination.
     */
    public boolean isAStationSquare(Point point)
    {
        return onAnyCopy(point, Point::isDestination);
    }

    /**
     * Whether a locomotive may not run over this point, nor carry on out of it once stopped: the copy's through cell
     * where its square has cells per side (FR-260), else the one list, which on a station bars only stopping.
     */
    public boolean barsPassing(Point point, Locomotive loc)
    {
        return point.hasCellsBySide() ? point.barsPassingBySide(loc) : point.excludes(loc) && !isAStationSquare(point);
    }

    /**
     * Where a train here sets off: its side's turning copy if this copy's through cell bars it and it may turn (D222).
     */
    Point setsOffFrom(Point standing, Locomotive loc)
    {
        Point turning = turningCopyBarring(standing, loc);
        return turning != null && (loc.isReversible() || !turning.isTerminus()) ? turning : standing;
    }

    /** The turning copy for the same side of a copy whose through cell bars this train, or null. */
    Point turningCopyBarring(Point standing, Locomotive loc)
    {
        if (standing == null || loc == null || !standing.barsPassingBySide(loc)) return null;
        for (Point copy : owner.points.values())
        {
            if (copy != standing && copy.isSamePlaceAs(standing) && (copy.isTerminus() || copy.isReversing())
                && java.util.Objects.equals(copy.getArrivalSide(), standing.getArrivalSide()))
            {
                return copy;
            }
        }
        return null;
    }

    /** The copy a train stands on if its route sets off turned from another copy (`setsOffFrom`), else null. */
    private Point turnsToSetOff(Point start, Locomotive loc)
    {
        Point standing = owner.getLocomotiveLocation(loc);
        return standing == null || standing == start || setsOffFrom(standing, loc) != start ? null : standing;
    }

    /** Ends an unrun trip in one step: gives back its track and reserves its start for the train, moved back to `stood` if
     * it stood there.  For a train a program deleted meanwhile, the track alone: its points went then (OB-589, OB-633). */
    void standBack(List<Edge> path, Point stood, Locomotive loc, Trip mine)
    {
        synchronized (owner)
        {
            final boolean here = owner.trips.get(loc) == mine;

            for (Edge e : path)
            {
                e.setUnoccupied();

                if (here && loc.equals(e.getEnd().getCurrentLocomotive())) e.getEnd().setLocomotive(null);
            }

            if (here)
            {
                // Reserved, not placed, so a train on several points is not swept down to this one.
                final Point start = path.get(0).getStart();
                start.reserve(loc);
                if (stood != null && stood != start) moveToCopy(start, stood, loc);
            }
            this.endTrip(loc, mine);
        }
    }

    /** Whether the train is out on another trip by now, which `mine` leaves alone (OB-666). */
    private boolean isOnAnotherTrip(Locomotive loc, Trip mine)
    {
        Trip held = owner.trips.get(loc);
        return held != null && held != mine;
    }

    /** Stops the train, unless it is out on another trip. */
    void stop(Locomotive loc, Trip mine)
    {
        if (!isOnAnotherTrip(loc, mine)) loc.setSpeed(0);
    }

    /** Ends `mine`, not another trip of the train (OB-631), and says whether it was still the train's. */
    boolean endTrip(Locomotive loc, Trip mine)
    {
        if (!isOnAnotherTrip(loc, mine))
        {
            // A route condition waiting on this sensor would wait forever; this notifies any waiter.
            owner.updatePendingS88(loc, null);
            owner.activeLocomotives.remove(loc);
        }
        // Not by train alone: once off that list, another dispatch may have claimed it.
        final boolean wasIts = owner.trips.remove(loc, mine);

        // Its route holds no signal green now (OB-340), and a train on it is no longer only passing (OB-315).
        for (Edge on : mine.path)
        {
            owner.locks().refreshProtectingSignal(on.getStart(), true);
            owner.locks().refreshProtectingSignal(on.getEnd(), true);
            // One it set may protect a station elsewhere (OB-662).
            owner.locks().refreshSignals(on.getConfigCommands().keySet(), true);
        }
        return wasIts;
    }

    /**
     * Moves a standing train onto another copy of its square with its tail and route, never leaving the square empty.
     */
    void moveToCopy(Point from, Point onto, Locomotive loc)
    {
        // Read first: the move clears them on the copy it leaves.
        String tail = from.getArrivedFrom();
        java.util.List<Edge> along = from.getArrivedAlong();

        // Onto the new copy before off the old: an empty square could let the exit guard be commanded green over it.
        onto.reserve(loc);
        onto.setArrivedFrom(tail);
        onto.setArrivedAlong(along);
        owner.standingTrains().clearLocomotiveExcept(loc, onto);
    }

    /**
     * Whether trains may turn around at this piece of track, on any of its copies: a may-turn square is expressed by a
     * split, with only the turning copy marked reversing.
     */
    public boolean mayReverseAt(Point point)
    {
        return onAnyCopy(point, Point::isReversing);
    }

    /** Whether a point or another copy of its square says yes; a point with no block is its square's only copy. */
    private boolean onAnyCopy(Point point, java.util.function.Predicate<Point> says)
    {
        if (point == null) return false;

        if (says.test(point)) return true;

        final String place = point.getBlock();

        if (place == null) return false;

        for (Point other : owner.points.values())
        {
            if (other != point && place.equals(other.getBlock()) && says.test(other)) return true;
        }

        return false;
    }

    /**
     * The policy a timetable entry is played back with: autonomy's, unless the entry recorded its arrival's answer,
     * replayed at its destination only, and only where the square can still turn trains.
     */
    Layout.ReversalPolicy playedBack(TimetablePath ttp)
    {
        final Boolean recorded = ttp == null ? null : ttp.getTurnAtTheEnd();

        if (recorded == null || ttp.getPath().isEmpty()) return Layout.ALWAYS_REVERSE;

        final Point end = ttp.getPath().get(ttp.getPath().size() - 1).getEnd();

        boolean turnsTrains = false;

        for (Point copy : owner.points.values())
        {
            if ((copy == end || end.isSamePlaceAs(copy)) && (copy.isTerminus() || copy.isReversing())) turnsTrains = true;
        }

        final boolean turn = recorded && turnsTrains;

        return new Layout.ReversalPolicy()
        {
            @Override
            public boolean shouldReverse(Locomotive loc, Point at)
            {
                return turn && at == end;
            }

            @Override
            public boolean asksAbout(Point at)
            {
                return at != null && at == end;
            }
        };
    }

    /**
     * The same, with a say in whether an intermediate reversal happens: `reversals` is asked at each may-reverse point.
     */
    public boolean executePath(List<Edge> path, Locomotive loc, int speed, TimetablePath ttp,
        Layout.ReversalPolicy reversals)
    {
        return executePath(path, loc, speed, ttp, reversals, -1);
    }

    /**
     * A journey sent by hand: executePath, with the train marked as a hand send for its length, which the cap on
     * trains out neither counts nor refuses (behaviour/tiers-and-choice.md 1).  Every hand door comes here.
     * `stopsAtChoice` is `stopsOrdered()` as read at the click, or -1 to read it now.
     */
    public boolean executePathByHand(List<Edge> path, Locomotive loc, int speed, Layout.ReversalPolicy reversals,
        int stopsAtChoice)
    {
        // Marked only if not already, so a refused second hand send cannot take the first one's mark away.
        boolean marked = loc != null && owner.sentByHand.add(loc);

        try
        {
            return executePath(path, loc, speed, null, reversals, stopsAtChoice);
        }
        finally
        {
            if (marked) owner.sentByHand.remove(loc);
        }
    }

    /**
     * The same, carrying the stops counted where the journey was chosen (`stopsAtChoice`, or -1 to read it now): a stop
     * ordered since sends nothing.  `reversals` is asked at each may-reverse point on the way (see ReversalPolicy).
     */
    public boolean executePath(List<Edge> path, Locomotive loc, int speed, TimetablePath ttp,
        Layout.ReversalPolicy reversals, int stopsAtChoice)
    {
        // A timetable entry runs from the copy its train stands on, so the cleanup unlocks the path that was locked.
        if (ttp != null)
        {
            List<Edge> from = this.pathFromWhereItStands(path, loc);

            if (from != null) path = from;
        }

        // Marked only if not already, as a hand send is.
        final boolean homeBound = ttp != null && ttp.isReturnHome() && loc != null && owner.returningHome.add(loc);
        // This dispatch's own, to tell its trip from another's: the maps are by train (OB-631).
        final Trip mine = new Trip(path, reversals);

        // Every dispatch is counted, by hand too: activeLocomotives is written only after the lock phase, and
        // isRunning() must hold through it.
        owner.locomotiveThreads.incrementAndGet();

        try
        {
            try
            {
                return executePathInternal(path, loc, speed, ttp, reversals, stopsAtChoice, mine);
            }
            catch (RuntimeException | Error e)
            {
                // A failure part way must not leave the locomotive in activeLocomotives.  Not a finally: the version
                // fence returns normally and leaves its entry on purpose.  Rethrown: a false would feed
                // executeTimetable's retry loop.

                // And the run stops itself gracefully (Adam: "Autonomy gracefully stopping itself so that it can be
                // resumed is the right approach."); `running` is read before the stop clears it.
                final boolean wasRunning = owner.running;
                final boolean ended = e instanceof JourneyEnded;

                // Then the track goes back (Adam: "Force a graceful stop, alert the user, then unlock."), after the
                // train is stopped.  Each guarded, so a second failure neither replaces the first nor skips the rest.
                try
                {
                    owner.stopLocomotives();

                    // The sentence for whichever it was: a hand dispatch also fails here, with autonomy stopped.
                    if (!ended && !isOnAnotherTrip(loc, mine)) owner.control.logf(wasRunning
                        ? "autolayout.errorRunStoppedByFailure"
                        : "autolayout.errorHandDispatchFailed", loc.getName());
                }
                catch (RuntimeException | Error logFailure)
                {
                    owner.runs().logFailure(logFailure);
                }
                try
                {
                    this.stop(loc, mine);
                }
                catch (RuntimeException | Error stopFailure)
                {
                    owner.runs().logFailure(stopFailure);
                }
                // To the end, so no path can reserve `reached` between the unlock and the placement.
                synchronized (owner)
                {
                    try
                    {
                        // Locked and never under way: given back as for a stop, with its claim (OB-631).
                        if (mine.unrunAt != null) owner.runs().giveBackUnrun(mine, loc, mine.unrunAt, null);
                        // Only a path this locomotive actually got: configureAndLockPath recovers a lock-phase failure.
                        else if (!mine.claimed)
                        {
                            // Where the train really stands (whereTheTrainIs's rule); null once a program deleted it (OB-633).
                            final Point reached = owner.trips.get(loc) != mine ? null
                                : owner.standingTrains().lastMilestone(loc);
                            // The side and road the running walk claims track by, read before the unlock clears the start.
                            Map.Entry<String, List<Edge>> tail = reached == null ? null
                                : owner.standingTrains().tailAt(loc, reached);

                            owner.unlockPath(path, loc, mine);

                            // Recorded where it last reached, not at the destination its path reserved (OB-493); or there,
                            // if it failed as it passed it on the way (OB-651).
                            if (reached != null && (reached.getCurrentLocomotive() == null
                                || loc.equals(reached.getCurrentLocomotive()) && reached.getArrivedAlong() == null))
                            {
                                reached.setLocomotive(loc).setArrivedAlong(tail.getValue());
                                reached.setArrivedFrom(tail.getKey());

                                // A turn there stands it on the copy it now faces, as at a destination (MT-368).
                                if (mine.milestonesAtTurn == mine.milestones.size() && loc.getName() != null)
                                {
                                    owner.reversedOnArrival.put(loc.getName(), reached.getName());
                                    standOnTheCopyItFacesAfterTheTurn(reached, loc);
                                }
                            }
                        }
                    }
                    finally
                    {
                        // Last, whatever threw: until here another dispatch of the train is refused (OB-632).
                        this.endTrip(loc, mine);
                    }
                }

                if (ttp != null && e instanceof JourneyNeverSetOff) ttp.setExecutionTime(0);
                if (ended) return true;
                owner.runs().logFailure(e);
                throw e;
            }
        }
        finally
        {
            if (homeBound) owner.returningHome.remove(loc);

            // In a finally, as in runLocomotive: otherwise the layout reads as running for the rest of the session.
            if (owner.locomotiveThreads.decrementAndGet() == 0) owner.announceRunFinished();
        }
    }

    /**
     * The body of executePath.  Call executePath, which adds the cleanup this cannot do for itself.
     */
    private boolean executePathInternal(List<Edge> path, Locomotive loc, int speed, TimetablePath ttp,
        Layout.ReversalPolicy reversals, int stopsAtChoice, Trip mine)
    {    
        // The stops counted where this journey was chosen, or now: before the claim, which can wait seconds.
        final int stopsAtDispatch = stopsAtChoice < 0 ? owner.stopsOrdered.get() : stopsAtChoice;

        // The power's epoch before the route's first switch: odd means off now, a change later means a cut in between.
        final int powerAtDispatch = owner.control.getPowerEpoch();

        // And the connection's replacements, for the same reason
        final int replacementsAtDispatch = owner.control.getReplacementEpoch();

        // A stop ordered already sends nothing, and says so.
        if (owner.stopsOrdered.get() != stopsAtDispatch)
        {
            owner.control.logf(java.util.logging.Level.WARNING, "autolayout.log.notSentAfterTheStop", loc.getName());

            return false;
        }

        // Sanity check
        if (!owner.isValid())
        {
            // With the reason this layout recorded when invalidated, not lastError, which names the latest failure.
            owner.control.logf("autolayout.errorConfigurationInvalidMustReload");

            if (owner.invalidReason != null) owner.control.log(owner.invalidReason);

            return false;
        }

        // Retired graph: refuse before configureAndLockPath throws switches on a replaced layout's path.
        if (!owner.isCurrentLayout()) return false;

        // A speed of 0 is not a dispatch: the thread would wait forever on a sensor a stationary train never reaches.
        if (speed < 1 || speed > 100)
        {
            owner.control.logf("autolayout.errorInvalidSpeedSpecified");
            return false;
        }

        if (path.isEmpty())
        {
            owner.control.logf("autolayout.errorPathEmpty");
            return false;
        }

        if (loc == null)
        {
            owner.control.logf("autolayout.errorLocomotiveIsNull");
            return false;
        }

        // Already out, in either sense.
        if (owner.runs().isAlreadyUnderway(loc))
        {
            owner.control.logf("autolayout.errorLocomotiveBusy", loc.getName());
            return false;
        }

        Point start = path.get(0).getStart();

        // A train that sets off turned (D222) is stood on the turning copy by the lock that claims it, and turned once
        // nothing can refuse the route: a refused one stands back where it stood, unturned.
        final Point stood = loc.equals(start.getCurrentLocomotive()) ? start : turnsToSetOff(start, loc);

        if (stood == null)
        {
            owner.control.logf("autolayout.errorLocomotiveNotAtPathStart", loc.getName());
            return false;
        }

        // A lap is refused: its arrival would take the train off the station it had just reached.
        if (start == path.get(path.size() - 1).getEnd())
        {
            owner.control.logf("autolayout.errorPathEndsWhereItStarts", start.getName());
            return false;
        }

        // No signal sweep here (OB-166): see runLocomotives.

        // No new route while the connection to the station is replaced; trains on their way carry on (FR-186).
        if (owner.control.isReplacingConnection())
        {
            owner.control.logf(java.util.logging.Level.WARNING, "autolayout.log.notSentReconnecting", loc.getName());
            return false;
        }

        if (!owner.locks().configureAndLockPath(mine, loc, stood))
        {
            // configureAndLockPath has already logged the reason; every refusal inside it dropped its own claim.
            return false;
        }
        else
        {
            mine.unrunAt = stood;
            // While its route was set, a stop was ordered, the track power went off, even briefly (by epoch), or the
            // connection was replaced: a switch frame written into the lost one is not sent again (FR-186).
            String why = owner.stopsOrdered.get() != stopsAtDispatch ? "autolayout.log.notSentAfterTheStop"
                : !owner.control.getPowerState() || owner.control.getPowerEpoch() != powerAtDispatch
                    ? "autolayout.log.notSentPowerOff"
                : owner.control.isReplacingConnection() || owner.control.getReplacementEpoch() != replacementsAtDispatch
                    ? "autolayout.log.notSentReconnecting" : null;

            // Given back unrun, the train standing where it was, and only once, though the log of it fails.
            if (why != null)
            {
                mine.unrunAt = null;
                owner.runs().giveBackUnrun(mine, loc, stood, why);
                return false;
            }

            // The turn it sets off by, settled before it drives as a turn part-way is.
            if (stood != start)
            {
                final boolean forward = loc.goingForward();
                try
                {
                    loc.switchDirection();
                }
                finally
                {
                    // Turned, though sending it may have failed: it stands on the copy facing the way it now drives.
                    if (loc.goingForward() != forward) mine.unrunAt = start;
                }
                loc.delay(owner.getMinDelay(), owner.getMaxDelay());
            }

            final boolean gone;
            synchronized (owner.activeLocomotives)
            {                
                // CopyOnWriteArrayList: only appended to and read by the UI, so reads iterate a snapshot with no lock.
                mine.milestones = new CopyOnWriteArrayList<>(Collections.singletonList(start));
                final List<Edge> others = owner.activeLocomotives.put(loc, path);
                // After the put, for readers (`claimedPaths`).  Then the trip is asked for, which locDeleted takes first:
                // gone, the journey ends unrun, stamped so the next timetable entry goes (OB-581).
                mine.claimed = false;
                gone = owner.trips.get(loc) != mine;
                if (gone)
                {
                    // Sent again since, it is that trip's entry (OB-633).
                    if (others != null) owner.activeLocomotives.put(loc, others);
                    else owner.activeLocomotives.remove(loc);
                }
                else
                {
                    mine.unrunAt = null;
                    // Fire callbacks
                    for (Layout.TriFunction<List<Edge>, Locomotive, Boolean, Void> callback : owner.callbacks.values())
                    {
                        owner.runs().fireCallback(callback, path, loc, true);
                    }
                }
            }

            // Only now, out of that lock (OB-778)
            if (gone) synchronized (owner)
            {
                owner.unlockPath(path, loc, mine);
                mine.unrunAt = null;
                this.endTrip(loc, mine);
            }

            if (ttp != null) ttp.setExecutionTime(System.currentTimeMillis());
            if (gone) return true;

            owner.control.logf(
                "autolayout.infoExecutingPathForLocomotive",
                owner.pathToString(path),
                loc.getName()
            );
            // And what its arrival is told, for a send by hand, so playback turns or keeps the train as recorded.
            if (owner.timetable().addTimetableEntry(loc, path) && reversals != null && reversals != Layout.ALWAYS_REVERSE)
            {
                owner.timetable().answerTheEntryRecorded(loc, path, turnsOnArrival(path.get(path.size() - 1).getEnd(), loc, reversals));
            }
        }

        if (loc.hasCallback(Layout.CB_ROUTE_START))
        {
            loc.getCallback(Layout.CB_ROUTE_START).accept(loc);
        }

        // Fenced as every speed below is: a stop since dispatch, or a retired railway, keeps the train standing.
        int setOffAt = owner.runs().drive(loc, speed, stopsAtDispatch) ? owner.control.getPowerEpoch() : -1;
        if (setOffAt >= 0) owner.control.logf("autolayout.infoLocomotiveStarted", loc.getName());

        // When !this.atomicRoutes: track edges to unlock based on length of train
        // Edges waiting to be released, each { index into path, distance the head has gone since its end, where it ends
        // }: per edge, not a running total, which would release the whole batch at once.
        List<int[]> waitingToClear = new LinkedList<>();

        // Asked of the whole path, once, before anything is handed back (see tailHasProvablyPassed).
        boolean pathIsUnmeasured = TrainFit.pathIsUnmeasured(path);

        // The length as dispatched: a change while the train runs must not shorten what it holds.
        final Integer lengthAtDispatch = loc.getTrainLength();

        // Distances from the path's start: to the far end of the edge reached, and to where a sensor last saw the head.
        int pathRunTo = path.get(0).getLength();
        int headSeenAt = 0;

        // The furthest point a later sensor's press counted the train at (FR-320): points up to it are not waited for.
        int reachedBy = -1;
        LaterSensors later = new LaterSensors(owner, path.get(0), loc, lengthAtDispatch);

        for (int i = 0; i < path.size(); i++)
        {
            Point current = path.get(i).getEnd();

            // Recorded when its sensor answers, so not again at the end of this step.
            boolean recordedAlready = false;

            // Whether this point's sensor answered for the head: the only proof of where the head is.
            boolean seenHere = i == reachedBy;
            later.lookPast(path, i, p -> mayTurnHere(p, reversals));

            if (i != path.size() - 1)
            {
                // Adjust speed based on multiplier
                if (owner.isCurrentLayout())
                {
                    int calculatedSpeed = (int) Math.ceil((double) speed * current.getSpeedMultiplier());
                    calculatedSpeed = Math.min(calculatedSpeed, 100);

                    // Not after a stop since dispatch: a stopped train braking onto the next sensor gets no speed back.
                    if (loc.getSpeed() != calculatedSpeed && owner.runs().drive(loc, calculatedSpeed, stopsAtDispatch))
                    {
                        owner.control.logf(
                            "autolayout.infoAdjustingSpeedForLocomotive",
                            calculatedSpeed,
                            loc.getName()
                        );
                    }
                }

                // Intermediate points - wait for feedback to be triggered and to clear
                if (current.hasS88() && owner.isCurrentLayout() && i > reachedBy)
                {
                    // Already occupied when its wait begins, the answer is no proof of where the head is.
                    boolean occupiedAlready = loc.isFeedbackSet(current.getS88()) && loc.getFeedbackState(current.getS88());
                    long simEpoch = 0;
                    if (owner.isSimulate())
                    {
                        loc.delay(owner.getMinDelay(), owner.getMaxDelay());
                        simEpoch = owner.simAnnounce(current.getS88());
                    }

                    // With an advisory: the wait that means "a train was sent and has not got there".
                    int pressed = owner.runs().awaitTheSensor(loc, current.getS88(), stopsAtDispatch, setOffAt, later);
                    if (pressed >= 0) reachedBy = countedAhead(path, i, pressed, loc);

                    // Seen here, unless the wait was given up or the sensor was occupied already; then the next sensor
                    // credits it.
                    seenHere = owner.isCurrentLayout() && !occupiedAlready;

                    if (owner.isSimulate())
                    {            
                        final long announcedEpoch = simEpoch;
                        new Thread(() -> 
                        {
                            loc.delay(owner.getMinDelay(), owner.getMaxDelay());
                            owner.simClearBehind(current.getS88(), announcedEpoch);
                        }).start();
                    }
                }    

                // Reached, and recorded as soon as its sensor answers, before any turn here.
                synchronized (owner.activeLocomotives)
                {
                    mine.milestones.add(current);
                }

                recordedAlready = true;

                // Reverse here if shouldReverseAt says so.  Asked before stopping, which is safe because the policy
                // never blocks, so a train stops only to turn.  Not mayReverseAt, which would stop autonomy dead at
                // every plain copy.
                if (owner.isCurrentLayout()
                    && shouldReverseAt(current, path.get(path.size() - 1).getEnd(), loc, reversals))
                {
                    loc.setSpeed(0).waitForSpeedBelow(1);

                    // Standing again, unless a forced end has already answered this journey, which then arrives.
                    if (stopsAtDispatch >= owner.stopsArrived) setOffAt = -1;

                    // And redrawn now, or a train turning with nothing else moving is drawn running until the step
                    // ends.
                    synchronized (owner.activeLocomotives)
                    {
                        for (Layout.TriFunction<List<Edge>, Locomotive, Boolean, Void> callback : owner.callbacks.values())
                        {
                            owner.runs().fireCallback(callback, path, loc, true);
                        }
                    }

                    owner.control.logf(
                        "autolayout.infoIntermediateReversingForLocomotive",
                        loc.getName()
                    );

                    loc.switchDirection()
                    .delay(owner.getMinDelay(), owner.getMaxDelay()); // a more realistic appearance

                    mine.milestonesAtTurn = mine.milestones.size();
                    // Its cars now lie ahead: rails under a train are the only way it can leave, so their press is true.
                    later = new LaterSensors(owner, path.get(i + 1), loc, lengthAtDispatch);

                    // At this point's own speed, not the journey's, keeping the square's multiplier.
                    int resume = Math.min((int) Math.ceil(
                        (double) speed * current.getSpeedMultiplier()), 100);

                    // Not after a stop since dispatch, and then not waited for either.
                    if (owner.runs().drive(loc, resume, stopsAtDispatch))
                    {
                        setOffAt = owner.control.getPowerEpoch();
                        // Given up on a stop or a retired railway, or a Yes landing between the write and this wait
                        // would hang it.
                        loc.waitForSpeedAtOrAbove(resume, () -> owner.stopsOrdered.get() != stopsAtDispatch
                            || !owner.isCurrentLayout());
                    }
                }

                // We can also clear the edges dynamically 
                // This can be useful, but extra care needs to be taken if any paths cross over
                // Therefore, we use setLockedEdgeUnoccupied and unlock 1 edge prior to the current one
                // path.get(i).setUnoccupied();
                //
                // Runs in both modes, so the tail is always known: cleared (both modes) and unlocked (non-atomic only).
                if (owner.isCurrentLayout())
                {
                    if (i > 0)
                    {       
                        // The head has finished edge i: once its end sensor answers, edge i-1 is edge i's length behind
                        // it.  Not the sensor's own square, which the head has only entered (arrivingSquare); and only
                        // as far as a sensor has seen the head.  A release must never be early (Adam chose releasing
                        // track "earlier, never unsafe").
                        int edgeLeftEndsAt = pathRunTo;

                        pathRunTo += path.get(i).getLength();

                        if (seenHere) headSeenAt = pathRunTo - TrainFit.arrivingSquare(path.get(i));

                        waitingToClear.add(new int[] { i - 1, 0, edgeLeftEndsAt });

                        for (int[] waiting : waitingToClear) waiting[1] = Math.max(0, headSeenAt - waiting[2]);

                        for (java.util.Iterator<int[]> pending = waitingToClear.iterator();
                            pending.hasNext();)
                        {
                            int[] waiting = pending.next();

                            // The tail is the train's length behind the head, unless nothing on the path is measured.
                            // One proof for clearing and unlocking: an early clear would let a route throw a turnout
                            // under the train.
                            if (!TrainFit.tailHasProvablyPassed(pathIsUnmeasured, waiting[1],
                                lengthAtDispatch))
                            {
                                // Still under the train; only reported where it could have been unlocked.
                                if (owner.control.isDebug() && !owner.atomicRoutes)
                                {
                                    owner.control.logf(
                                        "autolayout.infoNotUnlockingTraversedEdgeDueToTrainLength",
                                        lengthAtDispatch,
                                        waiting[1],
                                        path.get(waiting[0]).getName()
                                    );
                                }

                                continue;
                            }

                            // Cleared, by the same proof unlocking uses: a signal or turnout behind the train may move.
                            mine.cleared.add(path.get(waiting[0]));

                            if (owner.atomicRoutes)
                            {
                                pending.remove();
                                continue;
                            }

                            pending.remove();

                            synchronized (owner.activeLocomotives)
                            {
                                // Everything this edge took, lock edges included (OB-164), since setUnoccupied
                                // releases each lock edge once and unlockPath must not do it again.
                                path.get(waiting[0]).setUnoccupied();
                                Edge givenBack = path.get(waiting[0]);
                                // Not once its train is deleted: the point may be another's (OB-633).  Nor a point the
                                // route comes back to: it goes once the train is past it for the last time (OB-651).
                                if (owner.trips.get(loc) == mine && path.subList(waiting[0], path.size()).stream()
                                    .noneMatch(e -> e.getEnd() == givenBack.getStart())) givenBack.getStart().setLocomotive(null);
                                // the far end is not cleared: that unlocks the next edge early

                                // What this run no longer holds, for unlockPath.
                                mine.releasedEarly.add(givenBack);
                            }

                            if (owner.control.isDebug())
                            {
                                owner.control.logf(
                                    "autolayout.infoUnlockingTraversedEdge",
                                    path.get(waiting[0]).getName()
                                );
                            }
                        }
                    }
                }

                // Route is in progress but not yet complete
                if (loc.hasCallback(Layout.CB_ROUTE_PROG))
                {
                    loc.getCallback(Layout.CB_ROUTE_PROG).accept(loc);
                }
            }
            else
            {           
                // Since we cannot interrupt the Locomotive thread, abort the route here if we need to
                if (owner.isCurrentLayout())
                {        
                    // Destination is next - reduce speed and wait for occupied feedback
                    // Not after a stop ordered since dispatch
                    if (owner.runs().drive(loc, (int) Math.ceil((double) speed * Math.min(owner.preArrivalSpeedReduction,
                        current.getSpeedMultiplier())), stopsAtDispatch))
                    {
                        owner.control.logf(
                            "autolayout.infoPreArrivalSpeedForLocomotive",
                            loc.getSpeed(),
                            loc.getName()
                        );
                    }

                    if (loc.hasCallback(Layout.CB_PRE_ARRIVAL))
                    {
                        loc.getCallback(Layout.CB_PRE_ARRIVAL).accept(loc);
                    }

                    long simEpoch = 0;
                    if (owner.isSimulate())
                    {
                        loc.delay(owner.getMinDelay(), owner.getMaxDelay());
                        simEpoch = owner.simAnnounce(current.getS88());
                    }

                    // With an advisory - see the intermediate points above; not again for a press already counted.
                    if (i > reachedBy) owner.runs().awaitTheSensor(loc, current.getS88(), stopsAtDispatch, setOffAt, later);

                    if (owner.isSimulate())
                    {            
                        final long announcedEpoch = simEpoch;
                        new Thread( () -> 
                        {
                            loc.delay(owner.getMinDelay(), owner.getMaxDelay());
                            owner.simClearBehind(current.getS88(), announcedEpoch);
                        }).start();
                    }

                    this.stop(loc, mine);
                    owner.control.logf(
                        "autolayout.infoLocomotiveStopping",
                        loc.getName()
                    );
                }
            }  

            // Since we cannot interrupt the Locomotive thread, abort the route here if we need to
            if (!owner.isCurrentLayout())
            {
                // Stop before abandoning the path: the layout was retired, so nothing else would ever stop this train.
                loc.setSpeed(0);

                if (owner.control.isDebug())
                {
                    owner.control.logf(
                        "autolayout.debugLocomotivePathExecutionHaltedFromPriorLayoutVersion",
                        loc.getName()
                    );
                }

                return true;
            }

            owner.control.logf(
                "autolayout.infoLocomotiveReachedMilestone",
                loc.getName(),
                current.toString()
            );

            synchronized (owner.activeLocomotives)
            {
                if (!recordedAlready) mine.milestones.add(current);

                // Fire callbacks
                for (Layout.TriFunction<List<Edge>, Locomotive, Boolean, Void> callback : owner.callbacks.values())
                {
                    if (callback != null)
                    {
                        owner.runs().fireCallback(callback, path, loc, true);

                        // Repaint other routes in non-atomic route mode
                        if (!owner.atomicRoutes)
                        {
                            // Entries, which keep their path though the train arrives meanwhile
                            for (Map.Entry<Locomotive, List<Edge>> other : owner.activeLocomotives.entrySet())
                            {
                                // Our loc is still active, so skip repainting it
                                if (!other.getKey().equals(loc))
                                {
                                    owner.runs().fireCallback(callback, other.getValue(), other.getKey(), true);
                                }
                            }
                        }     
                    }
                }   
            }

            owner.updatePendingS88(loc, null);
        }

        // Recorded HERE, at the point the train has actually stopped at its destination, rather than
        // when the route was chosen - LEAST_RECENTLY_VISITED ranks by where trains have BEEN.
        owner.lastArrival.put(owner.routes().recencyKeyOf(path.get(path.size() - 1).getEnd()),
            System.currentTimeMillis());

        // Reverse at the destination: a terminus turns the train, and a may-reverse point asks first (Adam: "explicitly
        // ask the user if the train should change direction.").
        final Point arrived = path.get(path.size() - 1).getEnd();

        // And its entry guard goes red (FR-096), at the journey's end in every tier.  Nothing here turns it green.
        owner.locks().throwEntryGuard(arrived);

        // Its own train's tail alone (OB-666).  Not under the railway's monitor: a dispatch can hold that for seconds.
        if (owner.trips.get(loc) == mine)
        {
            // And the railway remembers which way it came in (OB-182), before any turn.
            arrived.setArrivedFrom(owner.standingTrains().entrySideOf(path.get(path.size() - 1), arrived));

            // AND THE ROUTE ITSELF, so the tail can be followed past a junction (Adam, MT-335: "keep claiming along the road
            // it actually arrived on").
            arrived.setArrivedAlong(owner.standingTrains().tailAt(loc, arrived).getValue());

            // AND THE SQUARE IT LEFT NO LONGER HAS A TAIL ON IT, or the track behind an empty platform stays blocked.
            if (loc.equals(start.getCurrentLocomotive())) path.get(0).getStart().setArrivedFrom(null);
        }

        // Set when the arrival declined a turn at a square that may turn; acted on after the unlock.
        boolean restandAfterUnlocking = false;

        // Set when the arrival turned the train; acted on after the unlock, likewise.
        boolean restandAfterTheTurn = false;

        // Asked once, in this one expression: testTheRunAsksThatRule reads this file and asserts this statement.
        if (turnsOnArrival(arrived, loc, reversals))
        {
            owner.control.logf(
                "autolayout.infoLocomotiveReachedTerminusOrFinalReversingStation",
                loc.getName()
            );
            loc.delay(owner.getMinDelay(), owner.getMaxDelay());

            // Not on a railway retired on the way: the fold that retired it recorded the train unturned.
            final boolean stillThisRailway = owner.isCurrentLayout();

            if (stillThisRailway) loc.switchDirection().delay(1000); // pause to avoid network issues

            // Re-stood at once only for a turn the operator answered: a plan has already routed its next leg.
            restandAfterTheTurn = stillThisRailway && reversals != null && reversals != Layout.ALWAYS_REVERSE;

            // And the graph is told, by square, so the window writes the facing absolutely (see reversedOnArrival).
            if (stillThisRailway && loc.getName() != null) owner.reversedOnArrival.put(loc.getName(), arrived.getName());
        }
        else
        {
            if (loc.getName() != null)
            {
                // An arrival that did not turn clears it: a stale record would be applied to a square the train has
                // left.
                owner.reversedOnArrival.remove(loc.getName());
            }

            // And it must not stay on the copy that expected it to turn (MT-368): that copy faces the other way.
            // Re-stood after the unlock, since setLocomotive sweeps the run's remaining reservations.
            restandAfterUnlocking = true;
        }

        if (loc.hasCallback(Layout.CB_ROUTE_END))
        {
            loc.getCallback(Layout.CB_ROUTE_END).accept(loc);
        }

        // One step: no dispatch or deletion comes between (OB-666).  Not in the trains' lock: a dispatch can keep this
        // waiting for seconds (OB-778).
        synchronized (owner)
        {
            owner.unlockPath(path, loc, mine);

            // A train a program deleted on the way is not this trip's to move (OB-633).
            final boolean wasIts = this.endTrip(loc, mine);

            // It may now be moved onto the copy it faces.
            if (wasIts && restandAfterUnlocking) standOnTheCopyItDidNotTurnOn(arrived, loc, path);

            // And a train that turned, onto the copy it now faces on from, here: a timetable never reaches the idle
            // drain.
            else if (wasIts && restandAfterTheTurn) standOnTheCopyItFacesAfterTheTurn(arrived, loc);
        }

        synchronized (owner.activeLocomotives)
        {
            // Fire callbacks
            for (Layout.TriFunction<List<Edge>, Locomotive, Boolean, Void> callback : owner.callbacks.values())
            {
                if (callback != null)
                {
                    owner.runs().fireCallback(callback, path, loc, false);

                    // Repaint other routes in non-atomic route mode
                    if (!owner.atomicRoutes)
                    {
                        for (Map.Entry<Locomotive, List<Edge>> other : owner.activeLocomotives.entrySet())
                        {
                            owner.runs().fireCallback(callback, other.getValue(), other.getKey(), true);
                        }
                    }                    
                }
            }
        }

        owner.control.logf(
            "autolayout.infoLocomotiveFinishedPath",
            loc.getName(),
            owner.pathToString(path)
        );

        // Track number of completed paths
        loc.incrementNumPaths();

        return true;
    }

    /**
     * Whether a Point is a copy of a station square that trains may not arrive at: another copy is a station, and none
     * faces this one's way.
     */
    public boolean isABarredCopyOfAStation(Point point)
    {
        if (point == null || point.isDestination()) return false;

        // Where a station copy faces this way (a turning copy at a may-turn square), the train can start from there.
        if (startableTwinOf(point) != null) return false;

        for (Point other : owner.points.values())
        {
            if (other != point && other.isDestination() && other.isSamePlaceAs(point)) return true;
        }

        return false;
    }

    /** Whether every copy of this Point's square turns a train round: a compulsory turn, or a terminus. */
    public boolean turnsEveryTrainAt(Point point)
    {
        if (point == null) return false;

        for (Point other : owner.points.values())
        {
            if (other.isSamePlaceAs(point) && !other.isTerminus() && !other.isReversing()) return false;
        }

        return true;
    }

    /** A copy of the same square that is a station and faces the same way as this one, or null. */
    public Point startableTwinOf(Point point)
    {
        if (point == null || point.isDestination() || point.getCopyFacing() == null) return null;

        for (Point other : owner.points.values())
        {
            if (other != point && other.isDestination() && other.isSamePlaceAs(point)
                && point.getCopyFacing().equals(other.getCopyFacing()))
            {
                return other;
            }
        }

        return null;
    }
}
