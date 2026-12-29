package org.traincontrol.automation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.I18n;
import org.traincontrol.base.Accessory.accessorySetting;

/** How a route is set and locked for a train, and the signals that protect where trains stand. */
public final class PathLocks
{
    private final Layout owner;

    /** The stops counted when the route being set was chosen; under the Layout monitor. */
    private int stopsAtChoice;

    PathLocks(Layout owner)
    {
        this.owner = owner;
    }

    /**
     * Used to preview conflicting edge configuration
     */
    class EdgeConfigurationState
    {
        public boolean configIsValid;
        public final Map<Accessory, Accessory.accessorySetting> configHistory;
        public final List<String> invalidConfigs;

        // Set when the preview failed for a reason more specific than conflicting commands, so that
        // isPathClear can report what actually went wrong instead of a generic conflict message
        public String errorMessage;

        public EdgeConfigurationState()
        {
            this.configIsValid = true;
            this.configHistory = new HashMap<>();
            this.invalidConfigs = new LinkedList<>();
            this.errorMessage = null;
        }
    }

    /**
     * Every accessory along an active route with the setting its route holds it at: true for TURN and RED; null where
     * two routes ask different settings.  A path's first edge also holds its station's exit guards at GREEN (OB-340).
     * Not synchronized, as for getActiveAccs.
     */
    public Map<Accessory, Boolean> getActiveAccSettings()
    {
        Map<Accessory, Boolean> activeAccessories = new HashMap<>();

        // Every train underway, including one still being dispatched; activeLocomotives wins where both hold one.
        Map<Locomotive, List<Edge>> underway = owner.runs().claimedPaths();

        for (Map.Entry<Locomotive, List<Edge>> journey : owner.activeLocomotives.entrySet())
        {
            if (journey.getValue() != null) underway.put(journey.getKey(), journey.getValue());
        }

        for (Map.Entry<Locomotive, List<Edge>> active : underway.entrySet())
        {
            Trip trip = owner.trips.get(active.getKey());

            for (Edge e : active.getValue())
            {
                // Only the part the train has not finished with: not an edge given up (atomicRoutes off), nor one its
                // tail has provably passed (Trip.cleared), so a turnout under the middle of a train is still refused.
                if (!e.isLockHeld(active.getKey())) continue;

                if (trip != null && trip.isDoneWith(e, trip.cleared)) continue;

                for (Map.Entry<String, Accessory.accessorySetting> acc : e.getConfigCommands().entrySet())
                {
                    Accessory a = owner.control.getAccessoryByName(acc.getKey());

                    if (a == null) continue;

                    Boolean setting = Accessory.isThrow(acc.getValue());

                    // Two routes asking different settings of one accessory: neither is the one it is held at
                    if (activeAccessories.containsKey(a) && !setting.equals(activeAccessories.get(a)))
                    {
                        activeAccessories.put(a, null);
                    }
                    else if (!activeAccessories.containsKey(a))
                    {
                        activeAccessories.put(a, setting);
                    }
                }

                // AND THE EXIT GUARDS ITS FIRST EDGE SETS GREEN, held with that edge's own accessories (OB-340)
                if (e == active.getValue().get(0))
                {
                    for (Accessory guard : this.exitGuardsLeftBy(e))
                    {
                        activeAccessories.put(guard, activeAccessories.containsKey(guard)
                            && !Boolean.FALSE.equals(activeAccessories.get(guard)) ? null : Boolean.FALSE);
                    }
                }
            }
        }

        return activeAccessories;
    }

    /** The exit guards of the station a path's first edge leaves, minus any the edge commands itself (OB-340). */
    private Set<Accessory> exitGuardsLeftBy(Edge first)
    {
        Set<Accessory> guards = new LinkedHashSet<>();

        for (String name : first.getStart().getProtectingSignals())
        {
            Accessory guard = owner.control.getAccessoryByName(name);

            if (guard != null) guards.add(guard);
        }

        for (String name : first.getConfigCommands().keySet()) guards.remove(owner.control.getAccessoryByName(name));

        return guards;
    }

    /**
     * Orders accessory commands releases first, throws after, alphabetically within each: a three-way turnout is two
     * drives, and throwing the diverging one before the other is released routes nowhere.
     */
    public static int releasesBeforeThrows(boolean aThrows, boolean bThrows, String a, String b)
    {
        return aThrows == bThrows ? a.compareTo(b) : (aThrows ? 1 : -1);
    }

    /**
     * Function to configure an accessory.  This is called from the edge configuration lambda (instead of calling control directly) as defined in layout.createEdge 
     * so that the graph can keep track of conflicting configuration commands, and invalidate those paths accordingly
     * @param e - the edge
     * @param preConfigure - when set, simulate sequence of commands and record validity status
     * @return false if the edge could not be configured, or - when previewing - cannot be
     */
    boolean configureEdge(Edge e, EdgeConfigurationState preConfigure)
    {
        boolean result = true;

        // Released before thrown (see releasesBeforeThrows), for every edge: a turnout pair cannot be recognized here.
        // Both commands of one turnout must sit on one edge, since edges are configured in path order.
        List<String> names = new ArrayList<>(e.getConfigCommands().keySet());

        names.sort((a, b) ->
        {
            boolean aThrows = Accessory.isThrow(e.getConfigCommands().get(a));
            boolean bThrows = Accessory.isThrow(e.getConfigCommands().get(b));

            return releasesBeforeThrows(aThrows, bThrows, a, b);
        });

        for (String name : names)
        {
            // A stop ends the setting of switches (OB-805); configureAndLockPath gives the route back.
            if (preConfigure == null && owner.stopsOrdered.get() != this.stopsAtChoice) break;

            Accessory.accessorySetting state = e.getConfigCommands().get(name);

            // Sanity check
            Accessory acc = owner.control.getAccessoryByName(name);

            if (acc == null)
            {
                String errorMessage = I18n.f("autolayout.errorAccessoryDoesNotExist", name, state);
                owner.control.log(errorMessage);

                if (preConfigure != null)
                {
                    // A path whose accessory we do not have cannot be set up, so it must not be
                    // offered.  Carry on checking so that every missing accessory is reported at once.
                    preConfigure.invalidConfigs.add(name + " " + state);
                    preConfigure.configIsValid = false;
                    preConfigure.errorMessage = errorMessage;
                    result = false;
                    continue;
                }

                owner.invalidate();
                Layout.lastError = errorMessage;
                owner.control.logf("autolayout.errorInvalidatingAutoLayoutState");

                return false;
            }

            if (preConfigure != null)
            {   
                // An opposite configuration was already issued - invalidate!
                if (preConfigure.configHistory.containsKey(acc) && !preConfigure.configHistory.get(acc).equals(state))
                {
                    if (!preConfigure.invalidConfigs.contains(acc.getName())) preConfigure.invalidConfigs.add(acc.getName());
                    preConfigure.configIsValid = false;
                }
                else
                {
                    preConfigure.configHistory.put(acc, state);
                }
            }
            else
            {
                owner.logStep(
                    "autolayout.infoConfiguringAccessory",
                    acc.getName(),
                    state.toString().toLowerCase()
                );

                boolean commanded;

                // Under the accessory's signal lock, as the exit guards are (see signalLocks).
                synchronized (this.signalLock(acc))
                {
                    commanded = acc.setState(state);
                }

                if (!commanded)
                {
                    // This should never happen - but if it does the accessory was not commanded, so
                    // the edge is not configured and the caller must not release the locomotive
                    owner.control.logf(
                        "autolayout.errorInvalidConfigurationCommand",
                        name,
                        state.toString()
                    );

                    result = false;
                }

                // Sleep between commands
                try
                {
                    Thread.sleep(Layout.CONFIGURE_SLEEP);
                }
                catch (InterruptedException ex)
                {
                    Thread.currentThread().interrupt();
                }
            }
        }

        return result;
    }

    /** configureAndLockPath for `mine`, which it claims, if the train is still on `stood`, whence it is moved to the start;
     * null, from a program's own lock, asks nothing.  A stop beyond `stops`, as counted at the choice, ends it (OB-805). */
    boolean configureAndLockPath(Trip mine, Locomotive loc, Point stood, int stops)
    {
        final List<Edge> path = mine.path;
        // Lock the path and send the accessory commands under the Layout monitor.  Holding it here is
        // fine - path locking must be atomic - but the validation wait below must NOT hold it, so other
        // locomotives' path checks are not blocked for the (possibly multi-second, scales with path size -
        // see validatePathActuation) validation wait.
        boolean configureFailed = false;
        int edgesLocked = 0;

        // Before the first switch: a replacement from here on loses switch frames, which the validation wait would
        // miss.
        final int replacements = owner.control.getReplacementEpoch();
        final int power = owner.control.getPowerEpoch();

        // A throw out of the lock loop, rethrown once the track is given back: the edges taken would stay occupied.
        Throwable lockFailure = null;

        synchronized (owner)
        {
            // Already out, asked again in the monitor that takes the claim: the outer check can be seconds stale.
            if (owner.runs().isAlreadyUnderway(loc))
            {
                return owner.routes().notSent(mine, "autolayout.errorLocomotiveBusy", loc.getName());
            }

            // Retired since the outer check
            if (!owner.isCurrentLayout())
            {
                return owner.routes().notSent(mine, "autolayout.log.notSentReloaded", loc.getName());
            }
            // Sent only from where this dispatch found it: gone or moved since, the start may be another's (OB-666).
            if (stood != null && !loc.equals(stood.getCurrentLocomotive()))
            {
                return owner.routes().notSent(mine, "autolayout.errorLocomotiveNotAtPathStart", loc.getName());
            }

            // Stopped while it waited for another train's switches
            if (owner.stopsOrdered.get() != stops)
            {
                return owner.routes().notSent(mine, "autolayout.log.notSentAfterTheStop", loc.getName());
            }

            // Claimed in the same monitor as the cap check, so another thread's check cannot fall between them.  And before
            // the sensors are looked at: from the claim on no answer sets one, and none is being set as it is made (FR-372).
            synchronized (Locomotive.monitor)
            {
                owner.trips.put(loc, mine);
            }
            this.stopsAtChoice = stops;

            // Return if this path isn't clear
            if (!owner.isPathClear(path, loc))
            {
                owner.routes().logRefusal(mine, "autolayout.log.notSent", loc.getName(), owner.routes().whyRefused());
                owner.journeys().endTrip(loc, mine);
                return false;
            }

            try
            {
            // Stood on the path's start by the claim's holder.
            if (stood != null && stood != path.get(0).getStart()) owner.journeys().moveToCopy(stood, path.get(0).getStart(), loc);

            // Now: the start may be given back on the way
            mine.roadBefore = owner.standingTrains().roadRecordedAt(path.get(0).getStart(), loc);
            mine.sideBefore = path.get(0).getStart().getArrivedFrom();

            for (Edge e : path)
            {
                // Counted before it is taken, so a throw out of setOccupied or reserve still falls inside the release
                // of path.subList(0, edgesLocked).  setOccupied increments first, so only untaken lock siblings could
                // be over-released, and nothing throws inside the loop.
                edgesLocked++;

                e.setOccupied();

                // Reserved, not placed: a locked path holds all its points for this train; setLocomotive would sweep
                // the train off each point as the next is reserved.
                e.getEnd().reserve(loc);

                // isPathClear already previewed the configuration, so this should not fail - but if an
                // accessory went missing in between, the locomotive must not be released onto a path we
                // were unable to set up.  Stop here and let the caller below release the locks.
                if (!this.configureEdge(e, null))
                {
                    configureFailed = true;
                    break;
                }

                // And the first edge sets the exit guards of the station it leaves green (OB-340), under signalLocks.
                if (e == path.get(0))
                {
                    for (Accessory guard : this.exitGuardsLeftBy(e))
                    {
                        if (owner.stopsOrdered.get() != stops) break;

                        synchronized (this.signalLock(guard))
                        {
                            guard.setState(Accessory.accessorySetting.GREEN);
                        }
                    }
                }

                if (owner.stopsOrdered.get() != stops) break;

                loc.delay(Layout.CONFIGURE_SLEEP);
            }
            }
            catch (RuntimeException | Error e)
            {
                // Released outside the monitor, like the configureFailed path below.
                lockFailure = e;
            }

            // In this monitor, for a load that waits on it: the train stands and its signals are red by then.
            if (lockFailure == null && !configureFailed && owner.stopsOrdered.get() != stops)
            {
                owner.runs().giveBackUnrun(mine, path.subList(0, edgesLocked), loc, stood, "autolayout.log.notSentAfterTheStop");
                return false;
            }
        }

        boolean confirmed = true;
        String why = null;
        // The wait does not hold the Layout monitor.  Pure simulation actuates nothing (see setSimulate), so there is
        // nothing to validate.
        try
        {
            if (lockFailure == null && !configureFailed && !owner.isSimulate() && Layout.PATH_INTEGRITY_VALIDATION)
            {
                confirmed = this.validatePathActuation(path, stops, power, replacements);
                // A Stop, power change or replaced connection ended the wait: the train goes back unrun, nothing counted.
                if (!confirmed) why = owner.stopsOrdered.get() != stops ? "autolayout.log.notSentAfterTheStop"
                    : owner.control.getPowerEpoch() != power ? "autolayout.log.notSentPowerOff"
                    : owner.control.getReplacementEpoch() != replacements ? "autolayout.log.notSentReconnecting" : null;
            }
        }
        catch (RuntimeException | Error e)
        {
            lockFailure = e;
        }

        if (lockFailure != null)
        {
            // As a configuration failure does, and only the edges actually taken (releasing others clears lock edges
            // that may be another train's); none taken would make handleMisconfiguredPath throw.
            try
            {
                if (edgesLocked > 0) this.handleMisconfiguredPath(path.subList(0, edgesLocked), mine, loc, stood);
                else owner.journeys().endTrip(loc, mine);
            }
            catch (RuntimeException | Error releaseFailure)
            {
                owner.runs().logFailure(releaseFailure);
            }

            // Rethrown, not turned into false: nobody can act on a fault reported as "the path was occupied".
            if (lockFailure instanceof Error) throw (Error) lockFailure;
            if (lockFailure instanceof RuntimeException) throw (RuntimeException) lockFailure;
            throw new IllegalStateException(lockFailure);
        }

        if (configureFailed)
        {
            // Only the edges we actually took.  Releasing the rest would call setUnoccupied on edges we
            // never locked, and that also clears their lock edges - which, precisely because we never
            // held them, may belong to another locomotive by now.
            this.handleMisconfiguredPath(path.subList(0, edgesLocked), mine, loc, stood);
            return false;
        }

        if (confirmed) return true;

        // The locomotive stops and its locks go; power stays on and autonomy retries on its next cycle.
        if (why != null) owner.runs().giveBackUnrun(mine, loc, stood, why);
        else this.handleMisconfiguredPath(path, mine, loc, stood);
        return false;
    }

    /**
     * Waits up to PATH_VALIDATION_MS * (accessories on the path + 1) for every accessory to reach its CS-confirmed
     * state, with no earlier command to it left unanswered (OB-679); while the station still answers it waits on, up to
     * PATH_VALIDATION_BUSY_MAX (a CS3 switches one at a time, OB-425).  Unanswered commands do not hold the path once
     * the station falls quiet: their echoes are lost.  A Stop, power change or replaced connection ends the wait.  Call
     * WITHOUT holding the Layout monitor.
     *
     * @param stops `stopsOrdered()` as read before the path was configured
     * @param power the power epoch as read then
     * @param replacements the connection's replacement epoch as read then
     * @return true if all accessories on the path are confirmed at their commanded state
     */
    private boolean validatePathActuation(List<Edge> path, int stops, int power, int replacements)
    {
        List<Accessory> accessories = new ArrayList<>();
        List<Boolean> desired = new ArrayList<>();

        for (Edge e : path)
        {
            for (String name : e.getConfigCommands().keySet())
            {
                Accessory acc = owner.control.getAccessoryByName(name);

                if (acc != null)
                {
                    accessorySetting state = e.getConfigCommands().get(name);
                    accessories.add(acc);
                    desired.add(Accessory.isThrow(state));
                }
            }
        }

        if (accessories.isEmpty()) return true;

        // Woken by every CS echo, and every STOP_CHECK_MS so a Stop, power change or replaced connection ends it.
        long start = System.currentTimeMillis();
        long deadline = start + Layout.PATH_VALIDATION_MS + Layout.PATH_VALIDATION_MS * accessories.size();
        long cap = start + (long) Layout.PATH_VALIDATION_MS * Layout.PATH_VALIDATION_BUSY_MAX;
        int fewest = unanswered(accessories);
        boolean quiet = false;

        synchronized (Accessory.actuationConfirmedMonitor)
        {
            while (!allConfirmed(accessories, desired) || unanswered(accessories) > 0)
            {
                long remaining = deadline - System.currentTimeMillis();

                if (owner.stopsOrdered.get() != stops || owner.control.getPowerEpoch() != power
                    || owner.control.getReplacementEpoch() != replacements) return false;

                quiet = remaining <= 0 && deadline < cap;
                if (remaining <= 0) break;

                long echoesBefore = Accessory.echoes;

                try
                {
                    Accessory.actuationConfirmedMonitor.wait(Math.min(remaining, Layout.STOP_CHECK_MS));
                }
                catch (InterruptedException ex)
                {
                    // Interrupted: ask rather than assume everything actuated (OB-080); the interrupt is preserved.
                    Thread.currentThread().interrupt();

                    return allConfirmed(accessories, desired) && unanswered(accessories) == 0;
                }

                // The station answered, so it is still working: two more periods; one of ours answering wrong does not
                // count, unless it was an earlier command's turn.
                Accessory echoed = Accessory.lastEchoed;
                int ours = accessories.indexOf(echoed);
                int left = unanswered(accessories);

                if (Accessory.echoes != echoesBefore && (ours < 0 || left < fewest || echoed.isConfirmedAt(desired.get(ours))))
                {
                    deadline = Math.max(deadline, Math.min(cap, System.currentTimeMillis() + 2L * Layout.PATH_VALIDATION_MS));
                }
                fewest = Math.min(fewest, left);
            }
        }

        if (quiet && allConfirmed(accessories, desired)) accessories.forEach(Accessory::forgetUnanswered);

        return allConfirmed(accessories, desired) && unanswered(accessories) == 0;
    }

    /** The accessories' commanded changes of position the station has not answered, together. */
    private static int unanswered(List<Accessory> accessories)
    {
        return accessories.stream().mapToInt(Accessory::getUnanswered).sum();
    }

    /**
     * Whether every accessory in the list is confirmed at its corresponding desired state.
     */
    private boolean allConfirmed(List<Accessory> accessories, List<Boolean> desired)
    {
        for (int i = 0; i < accessories.size(); i++)
        {
            if (!accessories.get(i).isConfirmedAt(desired.get(i))) return false;
        }

        return true;
    }

    /**
     * Stops the locomotive and releases the locks it just acquired (leaving it at its start point, or stood back on
     * `stood`) when a path's accessories could not be confirmed.  Power stays on.  The UI alert comes only once
     * failures reach PATH_VALIDATION_ALERT_THRESHOLD.
     */
    private void handleMisconfiguredPath(List<Edge> path, Trip mine, Locomotive loc, Point stood)
    {
        // LinkedHashSet: if a path repeats the same accessory across edges (e.g. a shared throat switch
        // referenced by two consecutive edges), isPathClear already guarantees it's commanded to the same
        // state at every occurrence, so the resulting string is identical each time and collapses here -
        // the operator-facing message names each misconfigured accessory once, in first-seen order.
        Set<String> misconfigured = new LinkedHashSet<>();

        // Guarded, so working out what to say cannot stop the release below.
        try
        {
            for (Edge e : path)
            {
                for (String name : e.getConfigCommands().keySet())
                {
                    Accessory acc = owner.control.getAccessoryByName(name);
                    accessorySetting state = e.getConfigCommands().get(name);
                    boolean d = Accessory.isThrow(state);

                    // An accessory missing from the database is named too.
                    if (acc == null || !acc.isConfirmedAt(d) || acc.getUnanswered() > 0)
                    {
                        misconfigured.add(name + " (" + state.toString().toLowerCase() + ")");
                    }
                }
            }
            // After the naming, so a switch on two edges is not named for having been forgotten at the first
            owner.runs().forgetConfirmations(path);
        }
        catch (RuntimeException | Error e)
        {
            owner.runs().logFailure(e);
        }

        try
        {
            owner.journeys().stop(loc, mine);
        }
        finally
        {
            // Release only the locks configureAndLockPath just took; the loco stays at its start (it never departed).
            owner.journeys().standBack(path, stood, loc, mine);
        }

        String accList = String.join(", ", misconfigured);

        owner.routes().notSent(mine, "autolayout.errorPathMisconfigured", loc.getName(), accList);

        // A popup only once failures cross the threshold, and at most once per Layout; the log suffices after.
        boolean alert;

        synchronized (owner)
        {
            owner.pathValidationFailureCount++;
            alert = !owner.pathValidationAlertShown && owner.pathValidationFailureCount >= Layout.PATH_VALIDATION_ALERT_THRESHOLD;

            if (alert) owner.pathValidationAlertShown = true;
        }

        if (alert)
        {
            owner.control.showAutonomyAlert(
                I18n.f("autolayout.errorPathMisconfiguredDialog", loc.getName(), accList)
            );
        }
    }

    /**
     * Throws a station's entry-guard signals red as a train arrives at the end of its journey (FR-096): a command on
     * an event, never undone; the next route sets it green.  Quiet about failures, since it runs on the driving thread.
     */
    void throwEntryGuard(Point arrived)
    {
        if (arrived == null || owner.control == null || !owner.isCurrentLayout()) return;

        for (String accessory : arrived.getEntrySignals())
        {
            try
            {
                Accessory acc = owner.control.getAccessoryByName(accessory);

                if (acc != null) acc.setState(Accessory.accessorySetting.RED);
            }
            catch (Exception e)
            {
                owner.control.log(e);
            }
        }
    }

    /**
     * Sets a station's protecting signal to match whether its platform is claimed: red when a train stands there or a
     * locked path reserves it, unless an active path holds it green (OB-340).  Derived, so nothing has to undo it.
     * Quiet about failures.
     */
    void refreshProtectingSignal(Point point)
    {
        this.refreshProtectingSignal(point, false);
    }

    /** The same; `onlyToRed` leaves a red one, which may since be an entry guard or another route's (OB-662). */
    void refreshProtectingSignal(Point point, boolean onlyToRed)
    {
        if (point != null) this.refreshSignals(point.getProtectingSignals(), onlyToRed);
    }

    /** The same by name: an accessory that protects no station, such as a turnout, gets no command if `onlyToRed`. */
    void refreshSignals(java.util.Collection<String> accessories, boolean onlyToRed)
    {
        if (owner.control == null) return;

        // Only while trains are being run on the railway in use, so arranging it by hand throws no real signals.
        // isRunning: a hand-driven train's arrival still protects its platform.
        if (!owner.isRunning() || !owner.isCurrentLayout()) return;

        try
        {
            for (String accessory : accessories) refreshOneSignal(accessory, onlyToRed);
        }
        catch (Exception e)
        {
            owner.control.log(e);
        }
    }

    /** The lock of one signal, or of any accessory a path commands: see signalLocks. */
    private Object signalLock(Accessory signal)
    {
        return owner.signalLocks.computeIfAbsent(signal, any -> new Object());
    }

    /**
     * Throws one protecting signal to whatever the platforms behind it now say: per signal, since a signal may protect
     * several platforms and a platform have several signals.
     */
    private void refreshOneSignal(String accessory, boolean onlyToRed)
    {
        try
        {
            Accessory acc = owner.control.getAccessoryByName(accessory);

            if (acc == null) return;

            // One step from the read to the command (see signalLocks).
            synchronized (this.signalLock(acc))
            {
                // Red if any platform this signal protects is claimed, which covers every copy of a square.
                boolean claimed = false;

                for (Point other : owner.points.values())
                {
                    if (!other.getProtectingSignals().contains(accessory)) continue;

                    Locomotive holding = other.getCurrentLocomotive();

                    // Not by a train only passing through (OB-315, OB-316); its own start and destination still count.
                    if (holding != null && !owner.standingTrains().onlyPassing(holding, other))
                    {
                        claimed = true;
                        break;
                    }
                }

                if (onlyToRed && (!claimed || acc.isRed())) return;

                // Only when it changes: this fires on every reservation while configureAndLockPath holds the monitor.
                // Remembered per signal, not per copy.  Not red under a path that holds it green (OB-340).
                if (claimed && Boolean.FALSE.equals(this.getActiveAccSettings().get(acc))) return;

                Boolean showing = owner.signalAspects.get(accessory);

                // The memo and the signal itself: a path across a SIGNAL tile can drive it green without protection
                // knowing.
                if (showing != null && showing == claimed && acc.isRed() == claimed) return;

                owner.signalAspects.put(accessory, claimed);

                // Through Accessory.setState, the same door the edge configuration uses.
                acc.setState(claimed
                    ? Accessory.accessorySetting.RED : Accessory.accessorySetting.GREEN);
            }
        }
        // An Error too: every unlock comes through here, and one cut short holds its track (OB-630).
        catch (RuntimeException | Error e)
        {
            owner.runs().logFailure(e);
        }
    }

    /**
     * Whether this accessory is a signal protecting a square a locomotive is standing on: the half of the route guard
     * getActiveAccs cannot see, since protecting signals are driven by occupancy.  Names are resolved, so "Signal 12"
     * and "Switch 12" match.
     *
     * Not synchronized, as for getActiveAccs.
     */
    public boolean protectsAnOccupiedSquare(Accessory accessory)
    {
        if (accessory == null || owner.control == null) return false;

        for (Point point : owner.getPoints())
        {
            if (point.getCurrentLocomotive() != null && this.names(point.getProtectingSignals(), accessory)) return true;
        }

        return false;
    }

    /**
     * Whether a train stands at a platform this signal protects, rather than a locked path only having reserved it.
     * Not synchronized, as for protectsAnOccupiedSquare.
     */
    public boolean protectsAStandingTrain(Accessory accessory)
    {
        if (accessory == null || owner.control == null) return false;

        for (Point point : owner.getPoints())
        {
            Locomotive holding = point.getCurrentLocomotive();

            if (holding == null || !this.names(point.getProtectingSignals(), accessory)) continue;

            if (point.isSamePlaceAs(owner.standingTrains().whereTheTrainIs(holding))) return true;
        }

        return false;
    }

    /** Whether one of these is the accessory, by name or by the accessory the name resolves to. */
    boolean names(java.util.Collection<String> names, Accessory accessory)
    {
        for (String name : names)
        {
            if (name == null) continue;

            if (name.equals(accessory.getName())) return true;

            Accessory named = owner.control.getAccessoryByName(name);

            if (named != null && named.equals(accessory)) return true;
        }

        return false;
    }

    /**
     * Whether commanding this accessory that way would take protection off an occupied platform.  Only the green
     * command can; the caller supplies the direction.  True when a person should be asked first.
     */
    public boolean clearsProtection(Accessory accessory, boolean commandingGreen)
    {
        return accessory != null && commandingGreen && protectsAnOccupiedSquare(accessory);
    }

    /**
     * Brings every protecting signal into line with where the trains are, clearing the signalAspects memo.  Nothing
     * calls this, and nothing should (OB-166).
     */
    public void refreshAllProtectingSignals()
    {
        owner.signalAspects.clear();

        if (owner.control == null) return;

        java.util.Set<String> seen = new LinkedHashSet<>();

        for (Point point : owner.points.values()) seen.addAll(point.getProtectingSignals());

        for (String accessory : seen) refreshOneSignal(accessory, false);
    }
}
