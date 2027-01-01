package org.traincontrol.automation;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.traincontrol.automation.Layout.TriFunction;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;

/** A run's claims, stops and waits: claiming the railway, stopping its trains and pacing them (FR-343). */
public final class RunControl
{
    private final Layout owner;

    RunControl(Layout owner)
    {
        this.owner = owner;
    }
    
    /**
     * Retires every Layout, so a path's thread on any of them stops its train at its next check.  Unload calls this.
     */
    public static void retireEveryLayout()
    {
        synchronized (Layout.VERSIONS)
        {
            Layout.layoutVersion += 1;
        }

        // A journey left waiting on a sensor its stopped train will not reach would stop the next occupant.
        Locomotive.wakeEveryWait();
    }

    /**
     * Makes this the current Layout, retiring every other.  The parse builds this first and the model takes it after.
     */
    public void makeCurrent()
    {
        synchronized (Layout.VERSIONS)
        {
            Layout.layoutVersion += 1;
            owner.version = Layout.layoutVersion;
        }

        // As in retireEveryLayout.
        Locomotive.wakeEveryWait();
    }

    /**
     * Whether full autonomy is running: the railway choosing its own destinations.  Not isAutoRunning, which a
     * timetable (Return Home included) also sets; behaviour/tiers-and-choice.md 1 puts a timetable with manual.
     */
    public boolean isFullAutonomyRunning()
    {
        return owner.running && !owner.timetableExecuting;
    }
    /** Ends the journeys a stop left waiting, as a retirement would, on a railway still in use (OB-564). */
    public void endTheStoppedJourneys()
    {
        owner.stopsEnded = owner.stopsOrdered.get();
        Locomotive.wakeEveryWait();
    }
    /** For the window's doors that replace the railway after a stop: returns once each route still being set or checked, or
     * of a train pausing before it sets off turned, is given back and its signals are red, which a railway replaced can no
     * longer do, or after half a second (OB-849). */
    public void awaitTheGiveBack()
    {
        final List<Trip> trips = new java.util.ArrayList<>(owner.trips.values());
        final long until = System.currentTimeMillis() + 500;
        synchronized (Accessory.actuationConfirmedMonitor)
        {
            for (Trip trip : trips) trip.replaced = true;
            // The check and a train's pause look when woken
            Accessory.actuationConfirmedMonitor.notifyAll();
            try
            {
                while (trips.stream().anyMatch(trip -> trip.claimed && !trip.ended) && System.currentTimeMillis() < until)
                {
                    Accessory.actuationConfirmedMonitor.wait(10);
                }
            }
            catch (InterruptedException ex)
            {
                Thread.currentThread().interrupt();
            }
        }
    }
    /** The pause of a train turned to set off: false once its railway is being replaced (OB-849). */
    boolean pauseUnlessReplaced(Trip mine)
    {
        final long until = System.currentTimeMillis() + (owner.getMaxDelay() == 0 ? 0 : pacedWaitMillis());
        synchronized (Accessory.actuationConfirmedMonitor)
        {
            try
            {
                for (long left; !mine.replaced && (left = until - System.currentTimeMillis()) > 0;)
                {
                    Accessory.actuationConfirmedMonitor.wait(left);
                }
            }
            catch (InterruptedException ex)
            {
                Thread.currentThread().interrupt();
            }
        }
        return !mine.replaced;
    }
    /** Ends the run now, power off only (FR-330): each journey under way arrives; a train never set off stays. */
    public void endTheRunNow()
    {
        if (owner.control.getPowerState())
        {
            owner.control.logf(java.util.logging.Level.WARNING, "autolayout.log.runNotEndedPowerOn");
            return;
        }
        owner.stopEveryTrainWhereItIs();
        owner.epochAtEnd = owner.control.getPowerEpoch();
        owner.stopsArrived = owner.stopsOrdered.get();
        Locomotive.wakeEveryWait();
        owner.control.logf(java.util.logging.Level.WARNING, "autolayout.log.runEndedNow");
    }
    /** A sensor wait: given up on a retired railway or an ended stop; a press at a `later` sensor answers with its point. */
    int awaitTheSensor(Locomotive loc, String s88, int stopsAtDispatch, int setOffAt, LaterSensors later)
    {
        owner.updatePendingS88(loc, s88);
        java.util.function.BooleanSupplier over = () -> !owner.isCurrentLayout() || stopsAtDispatch < owner.stopsEnded
            || stopsAtDispatch < owner.stopsArrived;
        int reached = LaterSensors.NONE;
        for (later.look(false); reached == LaterSensors.NONE; reached = later.held(s88, over))
        {
            loc.waitForOccupiedFeedback(s88, Locomotive.FEEDBACK_DURATION_THRESHOLD, Locomotive.FEEDBACK_ADVISORY_MS,
                () -> over.getAsBoolean() || later.sees(s88));
        }
        if (stopsAtDispatch < owner.stopsEnded) throw new Journeys.JourneyEnded();
        if (stopsAtDispatch < owner.stopsArrived && (setOffAt < 0 || setOffAt == owner.epochAtEnd))
            throw new Journeys.JourneyNeverSetOff();
        return reached;
    }
    /** The Graceful Stop button's stop, counted under stopLock: a run starting sees it or is stopped by it. */
    public void stopGracefully()
    {
        synchronized (owner.stopLock)
        {
            owner.stopLocomotives();
            owner.gracefulStops.incrementAndGet();
        }
    }
    /** How long after a cut of the track power a train may roll onto its next sensor (FR-373); tests lengthen it. */
    static volatile long ROLLING_MS = 2000;
    /** Ends the run as Graceful Stop does, for this sensor tripped while the track power is off: trains under way finish
     * once it is back.  Not for the next one of a train still rolling, nor for a simulated train's own, which are
     * announced under the sensor's epoch (FR-373). */
    public void stopForATrip(String s88, long msSinceTheCut)
    {
        Object announcing = owner.simFeedbackEpochs.get(s88);
        if (owner.control.getPowerState() || announcing != null && Thread.holdsLock(announcing)
            || msSinceTheCut < ROLLING_MS && isNextOfATrain(s88, msSinceTheCut)) return;
        synchronized (owner.stopLock)
        {
            if (!owner.running) return;
            this.stopGracefully();
        }
        owner.control.logf("autolayout.infoStoppingSensorPowerOff");
    }
    /** Whether a train under way was last counted at this sensor (its next axle), waits for it now, or will once its
     * journey has read those before it, which are occupied: it moves on only once each has held; or one arrived at it
     * just before the cut, its trip over.  Takes no lock of the railway's. */
    private boolean isNextOfATrain(String s88, long msSinceTheCut)
    {
        for (Map.Entry<Locomotive, Trip> each : owner.trips.entrySet())
        {
            Trip trip = each.getValue();
            String awaited = owner.locomotivePendingS88.get(each.getKey());
            if (s88.equals(owner.getLatestMilestoneS88(each.getKey()))) return true;
            if (awaited == null || trip.milestones == null) continue;
            for (Edge e : trip.path.subList(trip.milestones.size() - 1, trip.path.size()))
            {
                String next = e.getEnd().getS88();
                // Not past a turn it has yet to make
                if (!awaited.equals(next) && owner.journeys().mayTurnHere(e.getStart(), trip.reversals)) break;
                if (s88.equals(next)) return true;
                if (next != null && !owner.control.getFeedbackState(next)) break;
            }
        }
        for (Point at : owner.points.values())
        {
            Long arrived = s88.equals(at.getS88()) ? owner.lastArrival.get(owner.routes().recencyKeyOf(at)) : null;
            if (arrived != null && System.currentTimeMillis() - arrived - msSinceTheCut < ROLLING_MS) return true;
        }
        return false;
    }
    /** Graceful Stops pressed, read with stopsOrdered where a timetable run is chosen. */
    public int gracefulStops()
    {
        return owner.gracefulStops.get();
    }

    /**
     * How many times every train has been stopped where it stood; a journey carries the count from its dispatch, and
     * one chosen before a stop sends nothing after it.
     */
    public int stopsOrdered()
    {
        return owner.stopsOrdered.get();
    }

    /**
     * Whether this locomotive is already out: running, or claiming a route it has not set off on yet.  A dispatch must
     * refuse both, since a locomotive joins activeLocomotives only after configureAndLockPath returns, seconds later,
     * and a second dispatch in that window would drive one train from two threads.
     */
    public boolean isAlreadyUnderway(Locomotive loc)
    {
        return this.claimedPaths().containsKey(loc) || owner.activeLocomotives.containsKey(loc);
    }

    /** Whether a trip drives this locomotive, alone or in the train's multi-unit.  Takes no lock of the railway's. */
    public boolean isOnATrip(Locomotive loc)
    {
        return owner.trips.keySet().stream().anyMatch(
            train -> train == loc || train.getLinkedLocomotives().containsKey(loc));
    }

    /** Whether any train is on a trip, its route still being set included.  Takes no lock of the railway's. */
    public boolean isAnyTripOpen()
    {
        return !owner.trips.isEmpty();
    }

    /** Whether the route of a trip, until its end, has this switch or signal.  Takes no lock of the railway's. */
    public boolean isOnATrip(Accessory accessory)
    {
        for (Trip trip : owner.trips.values()) for (Edge e : trip.path)
        {
            if (owner.locks().names(e.getConfigCommands().keySet(), accessory)
                || owner.locks().names(e.getStart().getProtectingSignals(), accessory)
                || owner.locks().names(e.getEnd().getProtectingSignals(), accessory)
                || owner.locks().names(e.getEnd().getEntrySignals(), accessory)) return true;
        }

        return false;
    }

    /** Asks the station for a route's sensors as it starts and ends, up to `waitMs` (FR-372).  None that a train on its way
     * waits for: an answer is a state, and would read as its arrival. */
    void askTheSensors(List<Edge> path, long waitMs)
    {
        if (!owner.isSimulate() && owner.isCurrentLayout()) owner.control.askSensors(path.stream().flatMap(e -> Stream
            .of(e.getStart(), e.getEnd())).filter(Point::hasS88).map(p -> Integer.valueOf(p.getS88().trim()))
            .collect(Collectors.toSet()), s88 -> java.util.Optional.ofNullable(whoseJourneyAwaits(Integer.toString(s88),
            null)).map(owner.trips::get).orElse(null), waitMs);
    }

    /** The route each train is still locking, a copy.  Ask it BEFORE activeLocomotives: the hand-over drops a claim
     * only once the train is there, so it is then found in one of the two. */
    Map<Locomotive, List<Edge>> claimedPaths()
    {
        Map<Locomotive, List<Edge>> claimed = new java.util.HashMap<>();
        owner.trips.forEach((loc, trip) -> { if (trip.claimed) claimed.put(loc, trip.path); });
        return claimed;
    }

    /**
     * How many distinct trains are out, counting those that have claimed a route but not set off.  Not trains sent by
     * hand, which the cap neither counts nor refuses.
     */
    int trainsUnderway()
    {
        Set<Locomotive> both = Collections.newSetFromMap(
            new java.util.IdentityHashMap<Locomotive, Boolean>());

        both.addAll(this.claimedPaths().keySet());
        both.addAll(owner.activeLocomotives.keySet());

        synchronized (owner.sentByHand)
        {
            both.removeAll(owner.sentByHand);
        }

        return both.size();
    }

    /**
     * The other train whose journey still waits on this sensor, or null: a claimed or running route waits on every
     * sensor it has not reached, and keeps one it has reached until the rail to it is given back.
     */
    Locomotive whoseJourneyAwaits(String s88, Locomotive asking)
    {
        if (s88 == null) return null;

        for (Map.Entry<Locomotive, List<Edge>> claim : this.claimedPaths().entrySet())
        {
            if (claim.getKey() == asking) continue;

            for (Edge e : claim.getValue())
            {
                if (s88.equals(e.getEnd().getS88())) return claim.getKey();
            }
        }

        for (Map.Entry<Locomotive, List<Edge>> journey : owner.activeLocomotives.entrySet())
        {
            if (journey.getKey() == asking) continue;

            Trip trip = owner.trips.get(journey.getKey());
            List<Point> reached = trip == null ? null : trip.milestones;

            for (Edge e : journey.getValue())
            {
                if (!s88.equals(e.getEnd().getS88())) continue;

                // Held until the rail to it is given back, not only until the head reaches it: a gap between two axles
                // reads clear.
                boolean reachedIt = reached != null && reached.contains(e.getEnd());
                boolean released = trip != null && trip.isDoneWith(e, trip.releasedEarly);

                if (!reachedIt || !released) return journey.getKey();
            }
        }

        return null;
    }

    /**
     * Writes a journey's speed unless a stop was ordered since its dispatch or its railway retired; asked again once
     * the command has gone, so a stop ordered meanwhile puts the train back to a stand.  Returns whether it stands.
     *
     * Nor is it written to a train that stands since a route or a person turned it, which would drive back onto track
     * it may have given up (OB-863); one driven on by hand since gets it, or it would reach its stop too fast.
     */
    boolean drive(Trip trip, Locomotive loc, int speed, int stopsAtDispatch)
    {
        if (owner.stopsOrdered.get() != stopsAtDispatch || !owner.isCurrentLayout()) return false;

        if (trip.forward == null) trip.forward = loc.goingForward();
        if (trip.forward != loc.goingForward() && loc.getSpeed() == 0) return false;

        loc.setSpeed(speed);

        if (owner.stopsOrdered.get() == stopsAtDispatch) return true;

        loc.setSpeed(0);

        return false;
    }

    /**
     * Gives back a route a stop has overtaken before the train moved, as handleMisconfiguredPath does: track and
     * squares released, the train reserved where it stands, or stood back on `stood`, and the trip ended (`standBack`).
     * `why` is the log key naming the train, or null to say nothing.
     */
    void giveBackUnrun(Trip mine, Locomotive loc, Point stood, String why)
    {
        giveBackUnrun(mine, mine.path, loc, stood, why);
    }

    /** The same, of a route whose setting a stop cut short: only the track it had taken. */
    void giveBackUnrun(Trip mine, List<Edge> taken, Locomotive loc, Point stood, String why)
    {
        forgetConfirmations(taken);
        owner.journeys().standBack(taken, stood, loc, mine);

        if (why != null) owner.routes().notSent(mine, why, loc.getName());
    }

    /** A path given up or given back may still have its commands queued at the station: the next path waits for an
     * echo after its own command (OB-567). */
    void forgetConfirmations(List<Edge> path)
    {
        // Guarded, so it cannot stop the release that follows it.
        try
        {
            for (Edge e : path)
            {
                for (String name : e.getConfigCommands().keySet())
                {
                    Accessory acc = owner.control.getAccessoryByName(name);
                    if (acc != null) acc.forgetConfirmation();
                }
            }
        }
        catch (RuntimeException | Error e)
        {
            logFailure(e);
        }
    }

    /** Logs a failure from inside a cleanup, which a log that fails too must not cut short (OB-630). */
    void logFailure(Throwable e)
    {
        try
        {
            owner.control.log(e instanceof Exception ? (Exception) e : new Exception(e));
        }
        catch (RuntimeException | Error unsaid)
        {
            // Nowhere left to say it
        }
    }

    /** Ends a run its railway can no longer dispatch, saying why unless stopped already. */
    void endTheRun(String why)
    {
        synchronized (owner.stopLock)
        {
            if (!owner.running) return;
            owner.stopLocomotives();
        }
        owner.control.logf(why);
    }

    /**
     * Waits while the track power is off, before a run chooses or sends a train.  Reads on until a GO, STOP or Overload
     * is heard (OB-251); also waits while the connection to the station is replaced (FR-186).  It sleeps, so never call
     * it holding this monitor or `activeLocomotives`.
     *
     * @return whether it waited, so the caller asks again whether its run still goes
     */
    boolean waitWhileThePowerIsOff()
    {
        boolean waited = false;
        boolean interrupted = false;

        while (owner.running && owner.isCurrentLayout()
            && (!owner.control.getPowerState() || owner.control.isReplacingConnection()))
        {
            if (!owner.control.getPowerState() && owner.waitingForThePower.compareAndSet(false, true))
            {
                owner.control.logf("autolayout.infoWaitingForTrackPower");
            }

            if (owner.control.isReplacingConnection() && owner.routesHeld.compareAndSet(false, true))
            {
                owner.control.logf("autolayout.infoRoutesHeld");
            }

            waited = true;

            try
            {
                Thread.sleep(Layout.COMPLETION_POLL);
            }
            catch (InterruptedException e)
            {
                // Put back on the way out: re-armed here, the next sleep would throw at once and spin.
                interrupted = true;
            }
        }

        if (owner.control.getPowerState()) owner.waitingForThePower.set(false);

        // A stopped run holds nothing, so the next one does not say the connection is back
        if (!owner.running) owner.routesHeld.set(false);
        else if (!owner.control.isReplacingConnection() && owner.routesHeld.compareAndSet(true, false))
        {
            owner.control.logf("autolayout.infoRoutesResumed");
        }

        if (interrupted) Thread.currentThread().interrupt();

        return waited;
    }

    /** A timetable's pause between refusals, which any stop cuts short so the entry cannot wake into the next run. */
    void pauseUnlessStopped(long ms) throws InterruptedException
    {
        final long until = System.currentTimeMillis() + ms;

        synchronized (owner.entryPause)
        {
            while (owner.running)
            {
                long left = until - System.currentTimeMillis();

                if (left <= 0) return;

                owner.entryPause.wait(left);
            }
        }
    }

    /** pacedWait's pause: a random time between the operator's delays, or the poll where both are zero. */
    long pacedWaitMillis()
    {
        if (owner.getMinDelay() == 0 && owner.getMaxDelay() == 0) return Layout.COMPLETION_POLL;

        int least = Math.abs(owner.getMinDelay());
        int most = Math.abs(owner.getMaxDelay());

        return (least + Math.round(Math.random() * (most - least))) * 1000L;
    }

    /**
     * Claims the railway in one step: 0 while a run, a train or (unless `staging`) a staging flow holds it.  A run's
     * claim sets `running`, so a graceful stop counts from then on, and is numbered for the door's run to take up
     * (OB-576); a staging flow claims to plan (-1), then its run.
     */
    public int claimTheRun(boolean staging)
    {
        synchronized (owner.stopLock)
        {
            return this.claimTheRun(staging, this.gracefulStops());
        }
    }
    /** The same, 0 also where a Graceful Stop was counted since the door's press read `gracefulAtPress` (OB-615). */
    public int claimTheRun(boolean staging, int gracefulAtPress)
    {
        synchronized (owner.stopLock)
        {
            if (this.gracefulStops() != gracefulAtPress) return 0;
            if (owner.isRunning() || owner.stagingInProgress && !staging) return 0;
            if (staging && !owner.stagingInProgress)
            {
                owner.stagingInProgress = true;
                return -1;
            }
            owner.running = true;
            return ++owner.claims;
        }
    }

    /** Takes up the door's claim `claim` while no stop or newer claim came since, or for 0 claims now; false if not. */
    boolean takeTheClaim(int claim)
    {
        final boolean now;
        synchronized (owner.stopLock)
        {
            now = claim == 0 ? this.claimTheRun(false) != 0 : owner.running && claim == owner.claims;
            // Used up once taken up, so one claim runs once
            if (now && claim != 0) owner.claims++;
        }
        if (claim == 0 && !now) owner.control.logf("autolayout.ui.infoWaitForActiveLocomotivesToStop");
        if (!now) return false;
        boolean applied = false;
        try
        {
            owner.standingTrains().reindexBlocks();
            // Every run holds to the configuration's route list, unless its Activate Routes box is off
            if (owner.control != null) owner.control.applyAutonomyRouteActivations();
            applied = true;
        }
        finally
        {
            // A route list that threw gives the claim back: nothing would run to clear it
            if (!applied) owner.stopLocomotives();
        }
        return true;
    }

    /**
     * Fires one repaint callback on the driving thread, so that a failure in the UI cannot kill the thread and strand
     * the train with its track locked.  Every callback goes through here.
     */
    void fireCallback(TriFunction<List<Edge>, Locomotive, Boolean, Void> callback,
        List<Edge> edges, Locomotive loc, boolean flag)
    {
        if (callback == null) return;

        try
        {
            callback.apply(edges, loc, flag);
        }
        catch (Throwable e)
        {
            // Throwable: even an Error out of a repaint is no reason to strand a railway.
            owner.control.log(e instanceof Exception ? (Exception) e : new Exception(e));
        }
    }
}
