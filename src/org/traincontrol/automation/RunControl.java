package org.traincontrol.automation;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    /**
     * A sensor wait: given up on a retired railway or an ended stop; after `endTheRunNow`, answered once set off.  A
     * press of a sensor `ahead` (null entries skipped) held as long also answers: its index, the furthest, or -1.
     */
    int awaitTheSensor(Locomotive loc, String s88, int stopsAtDispatch, int setOffAt, List<String> ahead)
    {
        owner.updatePendingS88(loc, s88);

        // Only a press counts: a sensor occupied as the wait begins must read clear first.
        Set<String> armed = new HashSet<>();
        pressedAhead(loc, ahead, armed);

        while (true)
        {
            loc.waitForOccupiedFeedback(s88, Locomotive.FEEDBACK_DURATION_THRESHOLD, Locomotive.FEEDBACK_ADVISORY_MS,
                () -> !owner.isCurrentLayout() || stopsAtDispatch < owner.stopsEnded || stopsAtDispatch < owner.stopsArrived
                    || pressedAhead(loc, ahead, armed) >= 0);
            if (stopsAtDispatch < owner.stopsEnded) throw new Journeys.JourneyEnded();
            if (stopsAtDispatch < owner.stopsArrived && (setOffAt < 0 || setOffAt == owner.epochAtEnd))
                throw new Journeys.JourneyNeverSetOff();

            int pressed = owner.isCurrentLayout() ? pressedAhead(loc, ahead, armed) : -1;

            if (pressed < 0) return -1;

            loc.delay(Locomotive.FEEDBACK_DURATION_THRESHOLD);

            if (loc.isFeedbackSet(ahead.get(pressed)) && loc.getFeedbackState(ahead.get(pressed))) return pressed;
        }
    }

    /** The furthest armed sensor `ahead` reading occupied, or -1; arms each that reads clear. */
    private static int pressedAhead(Locomotive loc, List<String> ahead, Set<String> armed)
    {
        int furthest = -1;

        for (int k = 0; k < ahead.size(); k++)
        {
            String s88 = ahead.get(k);

            if (s88 == null) continue;

            if (!loc.isFeedbackSet(s88) || !loc.getFeedbackState(s88)) armed.add(s88);
            else if (armed.contains(s88)) furthest = k;
        }

        return furthest;
    }
    /** The Graceful Stop button's stop, counted under stopLock: a timetable starting sees it or is stopped by it. */
    public void stopGracefully()
    {
        synchronized (owner.stopLock)
        {
            owner.stopLocomotives();
            owner.gracefulStops.incrementAndGet();
        }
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
        // Claims first: the hand-over writes the journey before dropping the claim.
        return owner.takingPath.containsKey(loc) || owner.activeLocomotives.containsKey(loc);
    }

    /**
     * How many distinct trains are out, counting those that have claimed a route but not set off.  Not trains sent by
     * hand, which the cap neither counts nor refuses.
     */
    int trainsUnderway()
    {
        Set<Locomotive> both = Collections.newSetFromMap(
            new java.util.IdentityHashMap<Locomotive, Boolean>());

        // Claims first, as in isAlreadyUnderway.
        both.addAll(owner.takingPath.keySet());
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

        // Claims first, as in pathHeldBy.
        for (Map.Entry<Locomotive, List<Edge>> claim : owner.takingPath.entrySet())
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

            List<Point> reached = owner.locomotiveMilestones.get(journey.getKey());

            Set<Edge> givenBack = owner.releasedEarly.get(journey.getKey());

            for (Edge e : journey.getValue())
            {
                if (!s88.equals(e.getEnd().getS88())) continue;

                // Held until the rail to it is given back, not only until the head reaches it: a gap between two axles
                // reads clear.
                boolean reachedIt = reached != null && reached.contains(e.getEnd());
                boolean released = givenBack != null && givenBack.contains(e);

                if (!reachedIt || !released) return journey.getKey();
            }
        }

        return null;
    }

    /**
     * Writes a journey's speed unless a stop was ordered since its dispatch or its railway retired; asked again once
     * the command has gone, so a stop ordered meanwhile puts the train back to a stand.  Returns whether it stands.
     */
    boolean drive(Locomotive loc, int speed, int stopsAtDispatch)
    {
        if (owner.stopsOrdered.get() != stopsAtDispatch || !owner.isCurrentLayout()) return false;

        loc.setSpeed(speed);

        if (owner.stopsOrdered.get() == stopsAtDispatch) return true;

        loc.setSpeed(0);

        return false;
    }

    /**
     * Gives back a route a stop has overtaken before the train moved, as handleMisconfiguredPath does: track and
     * squares released, the train reserved where it stands, or stood back on `stood` (`standBack`), before the claim
     * goes.  `why` is the log key naming the train.
     */
    void giveBackUnrun(List<Edge> path, Locomotive loc, Point stood, String why)
    {
        forgetConfirmations(path);
        synchronized (owner)
        {
            for (Edge e : path)
            {
                e.setUnoccupied();

                if (loc.equals(e.getEnd().getCurrentLocomotive())) e.getEnd().setLocomotive(null);
            }

            owner.journeys().standBack(path.get(0).getStart(), stood, loc);
        }

        owner.takingPath.remove(loc);

        // A hand send answers a false with "check log".
        owner.control.logf(java.util.logging.Level.WARNING, why, loc.getName());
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
        catch (RuntimeException e)
        {
            owner.control.log(e);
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
