package org.traincontrol.automation;

import org.traincontrol.base.Locomotive;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import org.traincontrol.util.I18n;

/** The timetable's run: recording its entries and sending them, each train on its own thread. */
public final class TimetableRun
{
    private static final long PROGRAM_START = java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime();

    private final Layout owner;

    private volatile int stoppedAt;

    TimetableRun(Layout owner)
    {
        this.owner = owner;
    }

    /**
     * Adds a new locomotive to the timetable
     */
    boolean addTimetableEntry(Locomotive loc, List<Edge> path)
    {
        return addTimetableEntry(loc, path, System.currentTimeMillis());
    }

    /**
     * Adds a path to the history list
     */
    private boolean addTimetableEntry(Locomotive loc, List<Edge> path, long timestamp)
    {
        synchronized (owner)
        {
            // Not while a timetable runs: the dispatch loop re-reads the list's size and would execute its own captures.
            if (!path.isEmpty() && loc != null && owner.timetableCapture && !owner.timetableExecuting)
            {
                owner.timetable.add(new TimetablePath(loc, path, timestamp)); 

                // Calculate the delay time
                if (owner.timetable.size() > 1)
                {
                    TimetablePath second = owner.timetable.get(owner.timetable.size() - 1);
                    TimetablePath first = owner.timetable.get(owner.timetable.size() - 2);

                    // Stored on the later entry: the field is the delay BEFORE that entry runs.  None after an entry
                    // that has not run, whose time is 0 (OB-638), or that ran in an earlier session (OB-676).
                    if (first.getExecutionTime() >= PROGRAM_START) second.setSecondsToNext(second.getExecutionTime() - first.getExecutionTime());
                }

                return true;
            }

            return false;
        }
    }

    /** Marks whether the arrival turns the train on the newest entry recorded for this train and path. */
    void answerTheEntryRecorded(Locomotive loc, List<Edge> path, boolean turn)
    {
        synchronized (owner)
        {
            for (int i = owner.timetable.size() - 1; i >= 0; i--)
            {
                TimetablePath entry = owner.timetable.get(i);

                if (entry.getLoc() == loc && entry.getPath() == path)
                {
                    entry.setTurnAtTheEnd(turn);

                    return;
                }
            }
        }
    }

    /**
     * Checks whether the timetable has any unfinished paths
     */
    private boolean timetableHasUnfinishedPaths()
    {
        // >= 0, matching the -1 sentinel: any non-negative index names a real unfinished entry
        return owner.getUnfinishedTimetablePathIndex() >= 0;
    }

    /**
     * Pauses between polls of a condition the dispatch loop is waiting on.
     *
     * Honors the operator's action delays, but never spins when both are zero.
     *
     * Any stop cuts it short, or the loop could live on into the next run.
     */
    private void pacedWait()
    {
        try
        {
            owner.runs().pauseUnlessStopped(owner.runs().pacedWaitMillis());
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Why this timetable entry can never run, or null: one the railway cannot build, or one recorded through a station
     * trips must now stop at (FR-111).  Waiting would not help, so the run stops at it.  A leg of Return Home may pass.
     */
    private String whyEntryCannotRun(TimetablePath ttp)
    {
        if (!ttp.isRunnable()) return ttp.whyNotRunnable();

        Point mustStopAt = ttp.isReturnHome() ? null : owner.routes().stopOnlyStationRunThrough(ttp.getPath());

        return mustStopAt == null ? null : RouteSearch.whyNotThroughStopOnly(mustStopAt);
    }

    /** The entry the last run gave up at, from 0: an error may end one already marked as run (OB-774). */
    public int stoppedAt()
    {
        return this.stoppedAt;
    }

    /** Why its own length or cars keep the train standing at this entry's start from it, which no wait changes, or null (OB-769). */
    private String whyItsTrainCannotFit(TimetablePath ttp)
    {
        synchronized (owner)
        {
            // Not while it is still on its way there
            List<Edge> path = owner.trips.containsKey(ttp.getLoc()) ? null
                : owner.journeys().pathFromWhereItStands(ttp.getPath(), ttp.getLoc());
            return path == null ? null
                : owner.routes().whyItCannotFit(path, ttp.getLoc());
        }
    }

    /** The entries a run started now sends, by index: those not yet run (all once each has), up to where it stops. */
    private boolean[] entriesTheRunSends()
    {
        boolean[] sends = new boolean[owner.timetable.size()];
        boolean fresh = !this.timetableHasUnfinishedPaths();
        for (int i = 0; i < sends.length; i++)
        {
            sends[i] = fresh || !owner.timetable.get(i).isExecuted();
            if (sends[i] && whyEntryCannotRun(owner.timetable.get(i)) != null) break;
        }

        return sends;
    }

    /** The first entry the run would set off whose train is not at its start, or null: Start Timetable refuses it. */
    public TimetablePath aTrainNotAtItsStart()
    {
        List<Locomotive> seen = new ArrayList<>();
        boolean[] sends = entriesTheRunSends();

        for (int i = 0; i < sends.length; i++)
        {
            TimetablePath ttp = owner.timetable.get(i);
            if (!sends[i] || seen.contains(ttp.getLoc()) || whyEntryCannotRun(ttp) != null) continue;

            // Its start copy, or another copy of that square facing the same way (the entry may name the turning one)
            if (owner.journeys().pathFromWhereItStands(ttp.getPath(), ttp.getLoc()) == null) return ttp;

            seen.add(ttp.getLoc());
        }

        return null;
    }

    boolean executeTimetableInternal(int stopsAtChoice, int gracefulAtChoice)
    {
        // With no entry no thread would give the claim back.
        if (owner.timetable.isEmpty())
        {
            owner.stopLocomotives();
            owner.control.logf("autolayout.infoTimetableExecutionFinished");
            return true;
        }

        owner.timetableStoppedBecause = null;

        // Not after a stop since the run was chosen: the counts are asked under stopLock, so no stop falls between.
        synchronized (owner.stopLock)
        {
            if (owner.stopsOrdered.get() != stopsAtChoice || owner.gracefulStops.get() != gracefulAtChoice)
            {
                owner.stopLocomotives();

                return true;
            }
        }

        // No signal sweep: see runLocomotives.

        // Written from an entry's own thread, read here once they have all finished
        final AtomicBoolean abandoned = new AtomicBoolean(false);

        // Ends the run at an entry, for a reason or none that can be named; the first of two to give up is kept
        final BiConsumer<TimetablePath, String> giveUp = (entry, because) ->
        {
            synchronized (owner.activeLocomotives)
            {
                if (!abandoned.getAndSet(true))
                {
                    this.stoppedAt = owner.timetable.indexOf(entry);
                    owner.timetableStoppedBecause = because;
                }
                owner.stopLocomotives();
            }
        };

        // Capture start time
        long startTime = System.currentTimeMillis();

        // Reset all timestamps in the timetable
        if (!this.timetableHasUnfinishedPaths())
        {
            // this.control.log("Starting fresh timetable execution.");

            for (TimetablePath ttp : owner.timetable)
            {
                ttp.setExecutionTime(0);
            }
        }

        // Resume after a graceful stop; clamped, since the index is -1 when nothing is unfinished.
        int startIndex = Math.max(0, owner.getUnfinishedTimetablePathIndex());

        // Decided once here, since an entry listed twice is stamped by its first run; the last one sent ends the run.  On
        // the run's own copy, as a deleted train's entries leave the live list (FR-335).
        final boolean[] sends;
        final List<TimetablePath> entries;
        synchronized (owner)
        {
            sends = entriesTheRunSends();
            entries = new ArrayList<>(owner.timetable);
        }
        int last = sends.length - 1;
        while (!sends[last]) last--;
        final int lastToRun = last;
        final Runnable finish = () ->
        {
            synchronized (owner.activeLocomotives)
            {
                owner.stopLocomotives();
            }
            owner.control.logf("autolayout.infoTimetableExecutionFinished");
        };
        TimetablePath previous = null;

        owner.control.logf(
            "autolayout.infoExecutionStartedFromIndex",
            startIndex + 1
        );        

        // The loop is counted while it dispatches, as each entry is (see timetableEntries).
        owner.timetableEntries.incrementAndGet();

      try
      {
        for (int i = startIndex; i < entries.size(); i++)
        {
            TimetablePath ttp = entries.get(i);
            if (!sends[i]) continue;
            final int index = i;

            // Until a graceful stop, or until this Layout is retired: nothing can stop a retired Layout after a reload.
            while (owner.running && owner.isCurrentLayout())
            {
                // No entry started while the track power is off; the run waits, then asks again.
                if (owner.runs().waitWhileThePowerIsOff()) continue;

                if (previous != null && (System.currentTimeMillis() - startTime) < ttp.getSecondsToNext())
                {
                    owner.logStep(
                        "autolayout.infoWaitingForNextTimetableEntry",
                        (ttp.getSecondsToNext() - (System.currentTimeMillis() - startTime)) / 1000
                    );
                }
                else if (previous != null && !previous.isExecuted())
                {
                    owner.logStep(
                        "autolayout.infoWaitingForPreviousRouteToStart"
                    );
                }
                else if (previous != null && owner.timetableSequential
                    && owner.activeLocomotives.containsKey(previous.getLoc()))
                {
                    // Sequential mode waits for the train ahead to ARRIVE, not merely to set off
                    owner.logStep(
                        "autolayout.infoWaitingForPreviousRouteToFinish"
                    );
                }
                else if (!owner.timetable.contains(ttp))
                {
                    // Its train was deleted: skipped, and said as a saved entry naming a missing train is.
                    owner.control.logf("autolayout.warnTimetableEntry",
                        I18n.f("autolayout.errorLocomotiveDoesNotExist", ttp.getLoc().getName()));
                    if (index == lastToRun) finish.run();
                    break;
                }
                else if (whyEntryCannotRun(ttp) != null)
                {
                    // A path through a point the railway does not have stops the run, and says why (Adam: "stop the
                    // timetable run upon encountering an invalid path, and let the user know").
                    owner.control.logf("autolayout.errorTimetableEntryNotRun", ttp.toString(), whyEntryCannotRun(ttp));

                    giveUp.accept(ttp, whyEntryCannotRun(ttp));
                    break;
                }
                else
                {
                    owner.logStep(
                        "autolayout.infoStartingTimetableRoute",
                        ttp
                    );
                    startTime = System.currentTimeMillis();

                    // Counted before it starts, until it leaves (see timetableEntries).
                    owner.timetableEntries.incrementAndGet();

                    new Thread(() ->
                    {
                      try
                      {
                        try
                        {
                            int attempts = 0;
                            String saidWhy = null;

                            // When this entry first refused, so a parallel run can give up on time
                            long refusingSince = 0;

                            // The power's and the connection's epochs as this attempt began; see below.
                            int powerAtAttempt = owner.control.getPowerEpoch();
                            int replacementsAtAttempt = owner.control.getReplacementEpoch();

                            while (owner.running && !owner.journeys().executePath(ttp.getPath(), ttp.getLoc(),
                                ttp.getLoc().getPreferredSpeed(), ttp, owner.journeys().playedBack(ttp), stopsAtChoice))
                            {
                                // A bad speed is not a busy track: skip this locomotive and say so, as runLocomotives
                                // does.
                                if (ttp.getLoc().getPreferredSpeed() < 1
                                    || ttp.getLoc().getPreferredSpeed() > 100)
                                {
                                    owner.control.logf("autolayout.errorInvalidSpeedSpecified");
                                    owner.control.logf("autolayout.errorFailedToRunLocomotive",
                                        ttp.getLoc().getName());

                                    // Stamped, or the next entry would wait forever on "the previous route has not
                                    // started yet"; playing it all again, and naming the entry a run stops at, need
                                    // it too.
                                    ttp.setExecutionTime(System.currentTimeMillis());

                                    break;
                                }

                                // An attempt the power cut, or a connection being replaced held (FR-186), is no
                                // refusal, nor the start of a parallel run's clock.
                                boolean cut = owner.control.getPowerEpoch() != powerAtAttempt || !owner.control.getPowerState()
                                    || owner.control.isReplacingConnection()
                                    || owner.control.getReplacementEpoch() != replacementsAtAttempt;

                                if (!cut)
                                {
                                    attempts++;

                                    // It starts once its own train is free of an earlier trip (OB-775)
                                    if (refusingSince == 0 || owner.trips.containsKey(ttp.getLoc())) refusingSince = System.currentTimeMillis();
                                }

                                // A parallel timetable gives up on time, a sequential one on attempts: the pause
                                // between attempts follows the user's delay settings, so attempts would bound different
                                // waits.
                                boolean stuck = !cut && (owner.timetableSequential
                                    ? attempts >= Layout.STAGING_MAX_ATTEMPTS
                                    : System.currentTimeMillis() - refusingSince >= Layout.TIMETABLE_STUCK_MS);

                                final String cannotFit = cut ? null : whyItsTrainCannotFit(ttp);
                                final String why = owner.routes().whyRefused();
                                final Level level = owner.routes().refusedAt.get();
                                // Once, and again when the reason changes; every try only in debug mode (OB-780, OB-785)
                                if (cannotFit == null && !owner.running)
                                {
                                    // Stopped, it waits no more
                                    if (level != Level.INFO) owner.control.log(why, level);
                                }
                                else if (cannotFit == null && !java.util.Objects.equals(why, saidWhy))
                                {
                                    owner.control.logf(level, "autolayout.infoTimetableEntryNotYetExecutable", ttp.toString(), why);
                                }
                                else if (cannotFit == null && !stuck)
                                {
                                    owner.logStep("autolayout.infoTimetableEntryNotYetExecutable", ttp, why);
                                }
                                saidWhy = why;
                                if (stuck || cannotFit != null)
                                {
                                    // Nothing will free the path: stop and say so rather than spin.
                                    if (cannotFit != null) owner.control.logf("autolayout.errorTimetableEntryNotRun",
                                        ttp.toString(), cannotFit);
                                    else owner.control.logf(
                                        owner.timetableSequential
                                            ? "autolayout.errorReturnToHomeEntryStuck"
                                            : "autolayout.errorTimetableEntryStuck",
                                        ttp.toString()
                                    );

                                    giveUp.accept(ttp, cannotFit);
                                    break;
                                }

                                // A pause any stop cuts short.  A sequential run is paced on its own, as the delay
                                // settings may be zero.
                                try
                                {
                                    owner.runs().pauseUnlessStopped(owner.timetableSequential ? Layout.STAGING_RETRY_PAUSE
                                        : owner.runs().pacedWaitMillis());
                                }
                                catch (InterruptedException ie)
                                {
                                    Thread.currentThread().interrupt();
                                    break;
                                }

                                // Nor tried again with the power off; that wait is not refusing, so the giving-up clock
                                // restarts.
                                if (owner.runs().waitWhileThePowerIsOff()) refusingSince = 0;

                                powerAtAttempt = owner.control.getPowerEpoch();
                                replacementsAtAttempt = owner.control.getReplacementEpoch();
                            }

                            owner.logStep("autolayout.infoTimetablePathFinished");
                        }
                        // Throwable: an Error escaping here would skip the block below that clears `running`.
                        catch (Throwable e)
                        {
                            String failed = I18n.f("autolayout.errorTimetableExecutionFailed", e.toString());
                            owner.control.log(failed);
                            giveUp.accept(ttp, failed);

                            owner.control.log(e instanceof Exception ? (Exception) e : new Exception(e));
                        }

                        // When we are done, exit in this thread to avoid disrupting the final path
                        if (index == lastToRun) finish.run();
                      }
                      finally
                      {
                        owner.timetableEntries.decrementAndGet();
                      }
                    }).start();

                    previous = ttp;
                    break;
                }  

                this.pacedWait();
            }                
        }
      }
      finally
      {
        owner.timetableEntries.decrementAndGet();
      }

        // Wait for every train to finish before returning, since callers re-enable their buttons on return.
        // isCurrentLayout too: a fence-abandoned path leaves its entry on a retired Layout on purpose.
        while (owner.isRunning() && owner.isCurrentLayout())
        {
            try
            {
                Thread.sleep(Layout.COMPLETION_POLL);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                break;
            }
        }

        // Now the railway is idle, so say so: a turn recorded on a Return Home arrival would otherwise never be
        // reconciled into the setup.  Not gated on `abandoned`: a run that gave up part way still moved trains.
        owner.announceRunFinished();

        return !abandoned.get();
    }
}
