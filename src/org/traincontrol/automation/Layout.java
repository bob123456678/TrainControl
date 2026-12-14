package org.traincontrol.automation;

import org.traincontrol.base.Accessory;
import org.traincontrol.base.Accessory.accessorySetting;
import org.traincontrol.base.Locomotive;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.traincontrol.model.ViewListener;
import org.json.JSONArray;
import org.json.JSONException;
import org.traincontrol.util.I18n;

/**
 * Represent layout as a directed graph to support fully automated train operation
 * @author Adam
 */
public class Layout
{
    // Callback names
    public static final String CB_ROUTE_END = "routeEnd";
    public static final String CB_ROUTE_PROG = "routeProg";
    public static final String CB_ROUTE_START = "routeStart";
    public static final String CB_PRE_ARRIVAL = "preArrival";
    
    // Whether TrainControl answers for the sensors; null follows the simulation (FR-267)
    private Boolean simulate;

    // ms to wait between configuration commands
    public static final int CONFIGURE_SLEEP = 150;

    // Path validation's first deadline is PATH_VALIDATION_MS * (accessories on the path + 1), longer while the station
    // is busy (validatePathActuation).  Not final so tests can shorten it.
    public static int PATH_VALIDATION_MS = 1000;

    // The longest path validation waits on a station still busy switching, in PATH_VALIDATION_MS periods
    public static final int PATH_VALIDATION_BUSY_MAX = 30;

    // How often path validation looks for a Stop or a power change while it waits, in ms
    static final long STOP_CHECK_MS = 250;

    // When true, a locomotive departs only once the CS echo shows every accessory on its path set.  Tied to the
    // "Path Integrity Validation" preference in the UI, but respected headless via this flag.  Default on.
    public static boolean PATH_INTEGRITY_VALIDATION = true;

    // Failures are always logged; a UI popup comes once this many have accumulated, at most once per Layout.
    public static int PATH_VALIDATION_ALERT_THRESHOLD = 3;

    // Never reset.  Guarded by this Layout, since its locomotives validate paths concurrently.
    int pathValidationFailureCount = 0;

    // Whether the one-time UI alert has already been shown for this Layout instance.  Guarded by this
    // Layout, same as pathValidationFailureCount.
    boolean pathValidationAlertShown = false;

    // Maximum number of seconds another locomotive should yield for to the inactive locomotive
    public static final int YIELD_SECONDS = 30;

    /** A boxed-in locomotive's wait between path searches when no delay is set: retrying flat out pegs a core. */
    private static final long NO_PATH_IDLE_MS = 250;

    /**
     * How autonomy chooses between the routes a train could take.  Each rule ranks routes by a cost, lower is better.
     */
    public enum PathPreference
    {
        /** The route past the fewest other stations: stations are where trains stop, so the fewest trains disturbed. */
        FEWEST_STATIONS,

        /** The route over the shortest track, from the tiles' lengths; an unmeasured section counts one. */
        SHORTEST_LENGTH,

        /**
         * The route crossing the fewest SENSORS.
         *
         * Counted by distinct sensor, not by hops of the running graph.  On a derived graph a square is
         * several Points - one per arrival side - so a hop count is a count of the model's internal
         * structure and not of anything on the railway: two routes crossing exactly the same physical
         * s88s could come out with different numbers, and the one that "won" would have won for a
         * reason nobody could see on the diagram.
         */
        FEWEST_POINTS,

        /** The route past the MOST other stations; this and the two below mirror the three rules above. */
        MOST_STATIONS,

        LONGEST_LENGTH,

        MOST_POINTS,

        /**
         * The route to whichever station has gone longest without a train.
         * On a layout with a favorite loop every other rule can leave the far corner untouched all evening.
         *
         * Ranked by when the destination last had an arrival, so a station never visited wins outright.  Station
         * PRIORITY still applies first.
         */
        LEAST_RECENTLY_VISITED,

        /**
         * Whatever is found first, which with the destinations shuffled is effectively random.  The default, and the
         * cheapest: the ranked rules enumerate every alternative first.
         */
        RANDOM,

        /**
         * Whatever is found first, with station priority ignored, so every reachable destination is equally likely
         * (OB-156).  The priority comparator answers "equal" for this rule and Collections.sort is stable, so the
         * shuffle survives.
         */
        RANDOM_ANY_STATION,

        /**
         * Priority weighed against distance.  The only rule that sees past the top priority band (pickPath settles the
         * highest band first for every other rule), so a nearer, less important station can win.
         */
        BALANCED_PRIORITY
    }

    /** Per layout, not per program: toJSON writes it into the autonomy config, so it travels with the configuration. */
    volatile PathPreference pathPreference = PathPreference.RANDOM;

    public void setPathPreference(PathPreference preference)
    {
        if (preference != null) this.pathPreference = preference;
    }

    public PathPreference getPathPreference()
    {
        return this.pathPreference;
    }

    /**
     * When each Point last had a train arrive, for LEAST_RECENTLY_VISITED.
     *
     * Kept in memory rather than saved: it describes this session's running, and a layout switched on
     * tomorrow has not been anywhere yet.
     */
    final java.util.concurrent.ConcurrentHashMap<String, Long> lastArrival =
        new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Records an arrival at a point, for a test that needs a known visit history without driving a train.
     *
     * @param pointName the point that has just had a train
     */
    public void noteArrivalForTest(String pointName)
    {
        Point at = this.getPoint(pointName);

        if (at != null) this.lastArrival.put(routeSearch.recencyKeyOf(at), System.currentTimeMillis());
    }

    // Set to false to disable locomotives
    volatile boolean running = false;

    /**
     * How many locomotive threads are alive, including any between one path and the next.
     *
     * Counted from thread start to exit, so isRunning() has no window between a thread's `while (running)` check and
     * its entry into activeLocomotives in which a graceful stop could report itself finished.
     */
    final java.util.concurrent.atomic.AtomicInteger locomotiveThreads =
        new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Timetable entries alive, from before each thread starts until it leaves, plus the timetable's own dispatch loop.
     * Uncounted, a stopped run would read idle while an entry paused, and the entry would wake into the next run.
     */
    private final java.util.concurrent.atomic.AtomicInteger timetableEntries =
        new java.util.concurrent.atomic.AtomicInteger();

    /** Timetable pauses wait here so any stop wakes them.  Held only to wait or notify, never with another lock. */
    private final Object entryPause = new Object();

    /**
     * Held by the Yes across `running` cleared and the stop counted, and by a timetable start across `running` set and
     * the count read, so neither pair falls between the other's.  No journey takes it and neither holder waits inside
     * it except on `entryPause`, so the event thread making the Yes never waits behind a journey.
     */
    private final Object stopLock = new Object();
    
    // Volatile: set on the thread that loads or invalidates, read by every driving thread.
    private volatile boolean isValid = true;
       
    final ViewListener control;
    final Map<String, Edge> edges;
    final Map<String, Point> points;
    private final Map<String, List<Edge>> adjacency;
    
    // Custom callbacks before/after path execution
    protected Map<String, TriFunction<List<Edge>, Locomotive, Boolean, Void>> callbacks;
        
    // List of all / active locomotives
    private final Set<Locomotive> locomotivesToRun;
    final Map<Locomotive, List<Edge>> activeLocomotives;

    /**
     * Locomotives that have locked a path but are not yet in activeLocomotives, so the cap counts them and
     * getActiveAccs sees their accessories.
     */
    final Map<Locomotive, List<Edge>> takingPath;

    /** The reversal answer each run was dispatched with, read only while its path is in activeLocomotives (OB-314). */
    final Map<Locomotive, java.util.Optional<ReversalPolicy>> runPolicies = new ConcurrentHashMap<>();
    final Map<Locomotive, List<Point>> locomotiveMilestones;

    /**
     * Edges of a running path the train has finished with, tail and all; separate from the lock, which atomic routes
     * hold to the end.
     */
    final Map<Locomotive, Set<Edge>> clearedEdges;

    /**
     * Edges each running train has released early as its tail cleared them.  Not clearedEdges, which atomic routes
     * also fill but never release before the end: unlockPath needs to know what the run still holds.
     */
    final Map<Locomotive, Set<Edge>> releasedEarly;
    final Map<Locomotive, String> locomotivePendingS88;

    /** The point each running train last turned at part way, for a failure that stops it there (OB-493). */
    final Map<Locomotive, Point> turnedPartWay = new ConcurrentHashMap<>();

    /**
     * The pending-s88 monitor, not the layout's: a train blocked in updatePendingS88 behind configureAndLockPath
     * could cross the sensor it was about to wait for.  waitForTheRunToRecord waits here briefly, never while reading
     * the feedback store.
     */
    final Object pendingS88Monitor = new Object();
    
    // Execution history
    final List<TimetablePath> timetable;

    // Where each locomotive belongs: the station it occupied when it first appeared on this graph.
    // Injective by construction - see claimHome.
    private final Map<Locomotive, Point> homeStations;
    
    /** Where a blank railway, a new configuration and a file leaving them out start. */
    public static final int DEFAULT_MIN_DELAY = 1, DEFAULT_MAX_DELAY = 5, DEFAULT_LOC_SPEED = 35;
    public static final boolean DEFAULT_FUNCTIONS_ON_DEPARTURE = true;
    // Additional configuration
    private int minDelay = DEFAULT_MIN_DELAY;
    private int maxDelay = DEFAULT_MAX_DELAY;
    private int defaultLocSpeed = DEFAULT_LOC_SPEED;
    private boolean turnOffFunctionsOnArrival;
    private boolean turnOnFunctionsOnDeparture = DEFAULT_FUNCTIONS_ON_DEPARTURE;
    double preArrivalSpeedReduction = 0.5;
    int maxLocInactiveSeconds = 0; // Locomotives that have not run for at least this many seconds will be prioritized
    // Volatile: read by every running train at every sensor, written on the event thread while trains run.
    volatile boolean atomicRoutes = true; // if false, routes will be unlocked as milestones are passed
    private boolean timetableCapture = false;

    // Staging plans are only valid executed one train at a time.  Set by loadReturnToHomeTimetable and
    // cleared by any other timetable load - see executeTimetable.
    boolean timetableSequential = false;

    // The timetable a staging plan has borrowed while it occupies it, so a fold during Return Home writes the
    // railway's own.  Set and cleared with timetableSequential.
    volatile List<TimetablePath> timetableOnLoan = null;

    /** Why the last timetable run stopped at an entry it cannot run, or null. */
    private volatile String timetableStoppedBecause;

    // Set for as long as executeTimetable is driving.  Capture records what the OPERATOR drives; a
    // timetable run recording itself appends to the very list being walked, and the dispatch loop
    // re-reads its own size.  Staging was only one of the two entrances into that.
    private volatile boolean timetableExecuting = false;

    // A staging entry that cannot run will not become runnable by waiting: nothing else is moving.  A
    // few retries ride out a sensor settling; beyond that the assumption is wrong and it must say so.
    /**
     * How long a timetable entry may stay unexecutable before the run gives up, in ms.  A time, not a count, since the
     * pause between attempts is the user's delay setting; minutes, since a parallel entry may wait long for its way.
     * Not final so a test can shorten it.
     */
    public static volatile long TIMETABLE_STUCK_MS = 180000;

    private static final int STAGING_MAX_ATTEMPTS = 3;
    private static final int STAGING_RETRY_PAUSE = 2000;

    // How often executeTimetable checks whether the run it dispatched has actually finished
    private static final int COMPLETION_POLL = 250;
    private int maxLatency = 0;
    int maxActiveTrains = 0;

    // Trains on a journey sent by hand: the cap on trains out neither counts nor refuses them
    // (behaviour/tiers-and-choice.md 1).
    final Set<Locomotive> sentByHand = Collections.synchronizedSet(Collections.newSetFromMap(
        new java.util.IdentityHashMap<Locomotive, Boolean>()));

    // Trains on a leg of Return Home, the one kind of trip a stop-only station lets through (FR-111).
    final Set<Locomotive> returningHome = Collections.synchronizedSet(Collections.newSetFromMap(
        new java.util.IdentityHashMap<Locomotive, Boolean>()));

    /**
     * Where each locomotive stood when this railway last turned it at a destination, by square; dropped when it
     * arrives without turning.  Kept here because nothing in this class may call the window, which drains it when the
     * railway goes idle.  Concurrent: one locomotive's arrivals are all on its own thread, so no key races.
     */
    final java.util.Map<String, String> reversedOnArrival =
        new java.util.concurrent.ConcurrentHashMap<>();
    
    // Route-related settings
    private boolean activateRoutes = false;
    List<Integer> activateRouteIDs;

    // Track the layout version so we know whether an orphan instance of this class is stale
    // Volatile: written by whichever thread loads a layout, read by every driving thread.
    private static volatile int layoutVersion = 0;

    // Whether a staging flow owns this Layout, from the commit point until it unwinds.  On the model because guards
    // with no UI access ask it, and isRunning() alone reads a plan being derived as idle.
    private volatile boolean stagingInProgress = false;

    // This instance's version, fixed at construction.  Compared against layoutVersion to answer "am I
    // still the current Layout?" - see isCurrentLayout
    private volatile int version;

    // What the version counter is ticked under: a construction, a retirement and a load made current.
    private static final Object VERSIONS = new Object();
    
    // The last error message - useful for debugging the JSON parse result
    static String lastError = "";

    /** Why a train cannot start, and why a station is not offered or reached. */
    private final LayoutExplanations layoutExplanations = new LayoutExplanations(this);

    /** Where each standing train's body lies: the tail walks behind the covered track and places. */
    private final StandingTrains standingTrains = new StandingTrains(this);

    /** Whether a train fits a route, and the lengths it is judged by. */
    private final TrainFit trainFit = new TrainFit(this);

    private final RouteSearch routeSearch = new RouteSearch(this);

    private final PathLocks pathLocks = new PathLocks(this);

    /** Why a train cannot start, and why a station is not offered or reached. */
    public LayoutExplanations explanations()
    {
        return layoutExplanations;
    }

    /** Where each standing train's body lies, and where trains under way have reached. */
    public StandingTrains standingTrains()
    {
        return standingTrains;
    }

    /** Whether a train fits a route, and the lengths it is judged by. */
    public TrainFit fit()
    {
        return trainFit;
    }

    /** How a train finds its routes, and whether a route is clear to take. */
    public RouteSearch routes()
    {
        return routeSearch;
    }

    /** How a route is set and locked for a train, and the signals that protect where trains stand. */
    public PathLocks locks()
    {
        return pathLocks;
    }

    private final Journeys journeys = new Journeys(this);

    /** How a train is driven along its route, and where it stands and faces once it has turned. */
    public Journeys journeys()
    {
        return journeys;
    }

    /**
     * Initialize the layout model 
     * @param control Reference to the CS2 controller
     */
    public Layout(ViewListener control)
    {
        this(control, true);
    }

    /** A blank Layout to try settings on (`AutonomySetup`): it retires no other, and is never the current one. */
    public static Layout forSettings()
    {
        return new Layout(null, false);
    }

    private Layout(ViewListener control, boolean current)
    {
        this.control = control;
        this.edges = new HashMap<>();
        this.points = new HashMap<>();
        this.adjacency = new HashMap<>();    
        // These four are read by the UI without the writers' synchronized(activeLocomotives) lock, so each must be
        // thread-safe; ConcurrentHashMap rejects nulls, so accessors taking a Locomotive null-guard first.
        this.locomotivesToRun = ConcurrentHashMap.<Locomotive>newKeySet();
        // ConcurrentHashMap: setCallback (e.g. opening the graph view) puts on the EDT while
        // executePath iterates callbacks.values() on loco threads - a plain HashMap would CME.
        this.callbacks = new ConcurrentHashMap<>();
        this.activeLocomotives = new ConcurrentHashMap<>();
        this.takingPath = new ConcurrentHashMap<>();
        this.locomotiveMilestones = new ConcurrentHashMap<>();
        // Written on locomotive threads, read by the UI and the route guard without a lock.
        this.clearedEdges = new ConcurrentHashMap<>();
        this.releasedEarly = new ConcurrentHashMap<>();
        // Copy on write: getTimetable hands out the list, read on the event thread while a train's capture appends.
        this.timetable = new java.util.concurrent.CopyOnWriteArrayList<>();
        this.homeStations = new LinkedHashMap<>();
        this.locomotivePendingS88 = new ConcurrentHashMap<>();
        this.activateRouteIDs = new LinkedList<>();

        if (!current) this.version = -1;
        else
        {
            synchronized (VERSIONS)
            {
                Layout.layoutVersion += 1;
                this.version = Layout.layoutVersion;
            }

            // Every journey of a railway this retires asks again whether to go on waiting, as `retireEveryLayout` says.
            Locomotive.wakeEveryWait();
            Layout.lastError = "";
        }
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
    synchronized private boolean addTimetableEntry(Locomotive loc, List<Edge> path, long timestamp)
    {
        // Not while a timetable runs: the dispatch loop re-reads the list's size and would execute its own captures.
        if (!path.isEmpty() && loc != null && this.timetableCapture && !this.timetableExecuting)
        {
            timetable.add(new TimetablePath(loc, path, timestamp)); 
            
            // Calculate the delay time
            if (timetable.size() > 1)
            {
                TimetablePath second = timetable.get(timetable.size() - 1);
                TimetablePath first = timetable.get(timetable.size() - 2);

                // Stored on the later entry: the field is the delay BEFORE that entry runs.
                second.setSecondsToNext(second.getExecutionTime() - first.getExecutionTime());
            }
            
            return true;
        }
        
        return false;
    }
    
    /** Marks whether the arrival turns the train on the newest entry recorded for this train and path. */
    synchronized void answerTheEntryRecorded(Locomotive loc, List<Edge> path, boolean turn)
    {
        for (int i = this.timetable.size() - 1; i >= 0; i--)
        {
            TimetablePath entry = this.timetable.get(i);

            if (entry.getLoc() == loc && entry.getPath() == path)
            {
                entry.setTurnAtTheEnd(turn);

                return;
            }
        }
    }

    /**
     * Returns the timetable/path history
     */
    public List<TimetablePath> getTimetable()
    {
        return this.timetable;
    }
            
    /**
     * Sets the list of locomotives that will be run
     */
    public void setLocomotivesToRun(List<Locomotive> locs)
    {
        this.locomotivesToRun.clear();
        this.locomotivesToRun.addAll(locs);
    }
      
    /**
     * Gets the locomotives that will be run
     */
    public Set<Locomotive> getLocomotivesToRun()
    {
        return this.locomotivesToRun;
    }
    
    /**
     * Sets the maximum allowed network latency. (minimum of 100ms)
     */
    public void setMaxLatency(int latency)
    {
        latency = Math.abs(latency);
        
        if (latency < 100)
        {
            latency = 0; // disable setting
        }
        
        this.maxLatency = latency;
    }
    
    public int getMaxLatency()
    {
        return this.maxLatency;
    }
    
    /**
     * Every accessory along active routes, including the exit guards each path's first edge sets (OB-340).
     *
     * Not synchronized: the event thread reads it while configureAndLockPath holds this monitor across its sleeps, so
     * taking it would freeze the window, Stop included.  Safe without it, as activeLocomotives is concurrent and its
     * lists are replaced whole.
     */
    public Set<Accessory> getActiveAccs()
    {
        return new HashSet<>(pathLocks.getActiveAccSettings().keySet());
    }

    /**
     * To be called externally when a locomotive is deleted from the database
     */
    synchronized public void locDeleted(Locomotive l)
    {
        if (l == null) return;

        this.locomotivesToRun.remove(l);
        this.activeLocomotives.remove(l);

        this.runPolicies.remove(l);
        this.locomotiveMilestones.remove(l);
        this.turnedPartWay.remove(l);
        this.clearedEdges.remove(l);
        this.releasedEarly.remove(l);

        // A claim left behind would lower the cap on trains out for the rest of the session.
        this.takingPath.remove(l);

        this.sentByHand.remove(l);

        this.returningHome.remove(l);

        // A route condition waiting on this sensor would wait forever; updatePendingS88 notifies any waiter.
        updatePendingS88(l, null);

        // TimetablePath holds the locomotive itself: left in, a run or a save would name a locomotive that is gone.
        this.timetable.removeIf(entry -> l.equals(entry.getLoc()));

        // Keyed by name: left behind, a new locomotive of the same name would inherit the deleted one's facing.
        if (l.getName() != null) this.reversedOnArrival.remove(l.getName());

        // Points hold their own references: a deleted locomotive would otherwise stay excluded, and be saved so.
        for (Point p : this.getPoints())
        {
            p.removeExcludedLoc(l);
            p.removeListedLoc(l);

            if (l.equals(p.getHomeLoc())) p.setHomeLoc(null);

            // Left standing here, Point.toJSON would save a locomotive the next load cannot resolve, failing the load.
            if (l.equals(p.getCurrentLocomotive())) p.setLocomotive(null);
        }

        // Otherwise the station stays claimed by a locomotive that is gone, and nothing placed there gets a home.
        this.homeStations.remove(l);
    }

    /**
     * Records where a locomotive belongs, the first time it is placed on this graph.  First claim wins and a station
     * can be claimed only once, so the map stays injective (two locomotives wanting one station makes returning home
     * unsatisfiable); a locomotive placed on a claimed station becomes a free agent, whose spare room breaks cycles.
     *
     * Called when the graph is loaded and when a locomotive is placed by hand, never on arrival at the end of a path.
     */
    private void claimHome(Locomotive l, Point p)
    {
        if (l == null || p == null) return;

        // A split square may hold a positional home (MT-165): the copy under the wheels is known.

        // Already has a home: keep it.  Moving a locomotive by hand does not re-home it.
        if (this.homeStations.containsKey(l)) return;

        // Station already spoken for: a free agent.  By square, not Point (MT-165), or two trains would be homed on
        // one piece of track, which Return Home cannot satisfy.
        for (Point taken : this.homeStations.values())
        {
            if (taken.isSamePlaceAs(p)) return;
        }

        this.homeStations.put(l, p);
    }

    /**
     * Recomputes every home from the assignments and the placements, so loading and editing derive them alike:
     * assignments win, the rest fall back to the station a locomotive stands on.  Synchronized on this Layout.
     */
    synchronized public void rebuildHomeStations()
    {
        this.homeStations.clear();

        for (Point p : this.points.values())
        {
            Locomotive l = p.getHomeLoc();

            if (l == null) continue;

            if (this.homeStations.containsKey(l))
            {
                // Dropped: one locomotive has one station, and keeping the loser would re-warn and re-save on every
                // load.  Only a hand-edited file gets here.
                this.control.logf("autolayout.warnHomeLocomotiveAssignedTwice", l.getName(), p.getName());
                p.setHomeLoc(null);
                continue;
            }

            // One home per square, as claimHome.  isSamePlaceAs is the block, so two squares sharing a detection
            // section are not caught (open under MT-187).
            Point sameSquare = null;

            for (Point taken : this.homeStations.values())
            {
                if (taken.isSamePlaceAs(p))
                {
                    sameSquare = taken;
                    break;
                }
            }

            if (sameSquare != null)
            {
                this.control.logf("autolayout.warnHomeSquareAssignedTwice",
                    p.getName(), sameSquare.getName(), l.getName());

                p.setHomeLoc(null);
                continue;
            }

            this.homeStations.put(l, p);
        }

        // Then positional homes; claimHome refuses a locomotive with a home and a station spoken for.
        for (Point p : this.points.values())
        {
            if (p.getCurrentLocomotive() != null) this.claimHome(p.getCurrentLocomotive(), p);
        }
    }

    /**
     * Assigns a station to a locomotive by name, or clears it when the name is blank; throws if either does not exist.
     * Synchronized on this Layout.
     */
    synchronized public void setHomeLocomotive(String pointName, String locName) throws Exception
    {
        Point p = this.getPoint(pointName);

        if (p == null) throw new Exception(I18n.f("autolayout.errorPointDoesNotExist", pointName));

        Locomotive loc = locName == null || locName.trim().isEmpty()
            ? null : this.control.getLocByName(locName);

        if (locName != null && !locName.trim().isEmpty() && loc == null)
        {
            throw new Exception(I18n.f("autolayout.warnHomeLocomotiveNotInDatabase", locName,
                p.getName()));
        }

        // Nothing is refused here (Adam: "the home should just be the logical point"); an impossible assignment is
        // warned about.

        // One station per locomotive, or two stations would wait for one train.
        if (loc != null)
        {
            for (Point other : this.points.values())
            {
                if (other != p && loc.equals(other.getHomeLoc())) other.setHomeLoc(null);
            }
        }

        // And one home per square: two copies are two Points, each with its own homeLoc.  Displaced, not refused: the
        // operator is saying this train lives here now.
        if (loc != null)
        {
            for (Point other : this.points.values())
            {
                if (other != p && other.isSamePlaceAs(p)) other.setHomeLoc(null);
            }
        }

        p.setHomeLoc(loc);

        // The copy is the facing, and the operator chose this one (OB-282; Adam: "it should accomplish the facing").
        p.setHomeFacingFixed(loc != null);

        this.rebuildHomeStations();
    }

    /** Drops every assignment, so homes come purely from where trains stand.  Synchronized on this Layout. */
    synchronized public void clearHomeLocomotives()
    {
        for (Point p : this.points.values()) p.setHomeLoc(null);

        this.rebuildHomeStations();
    }

    /** Whether any station has been assigned a home locomotive.  Synchronized on this Layout. */
    synchronized public boolean hasHomeLocomotives()
    {
        for (Point p : this.points.values())
        {
            if (p.getHomeLoc() != null) return true;
        }

        return false;
    }

    /**
     * The station this locomotive belongs at, or null if it has none
     */
    synchronized public Point getHomeStation(Locomotive l)
    {
        if (l == null) return null;

        return this.homeStations.get(l);
    }

    /**
     * Every locomotive that has a home, and where.  A copy taken under this Layout's monitor, since the map is
     * rebuilt and written from several threads.
     */
    synchronized public Map<Locomotive, Point> getHomeStations()
    {
        return Collections.unmodifiableMap(new LinkedHashMap<>(this.homeStations));
    }
    
    /**
     * Gets the destination of this active locomotive
     */
    public Point getDestination(Locomotive locomotive)
    {
        if (locomotive == null) return null;

        List<Edge> path = getActiveLocomotives().get(locomotive);

        if (path == null || path.isEmpty())
        {
            return null;
        }

        return path.get(path.size() - 1).getEnd();
    }
    
    /**
     * Gets the starting point of this active locomotive
     */
    public Point getStart(Locomotive locomotive)
    {
        if (locomotive == null) return null;

        List<Edge> path = getActiveLocomotives().get(locomotive);

        if (path == null || path.isEmpty())
        {
            return null;
        }

        return path.get(0).getStart();
    }
    
    /**
     * Gets the destination of this active locomotive
     */
    public Set<Point> getPointsInActivePath(Locomotive locomotive)
    {
        Set<Point> output = new HashSet<>();

        if (locomotive == null) return output;

        List<Edge> path = getActiveLocomotives().get(locomotive);

        if (path != null && !path.isEmpty())
        {
            for (Edge e : path)
            {
                output.add(e.getStart());
                output.add(e.getEnd());
            }
        }
        
        return output;
    }
           
    /**
     * Gets locomotives currently running
     */
    public Map<Locomotive, List<Edge>> getActiveLocomotives()
    {
        return this.activeLocomotives;
    }
    
    /**
     * Gets milestones already reached by a locomotive
     */
    public List<Point> getReachedMilestones(Locomotive loc)
    {
        if (loc == null) return null;

        return this.locomotiveMilestones.get(loc);
    }
    
    /**
     * Gets the S88 of the latest milestone reached by a locomotive
     * @param loc the locomotive to check.
     * @return the S88 sensor of the latest milestone, or null if none found.
     */
    public String getLatestMilestoneS88(Locomotive loc)
    {
       if (loc == null) return null;

       List<Point> milestones = this.locomotiveMilestones.get(loc);

       if (milestones == null || milestones.isEmpty()) return null;

       // Iterate backwards through the list
       for (int i = milestones.size() - 1; i >= 0; i--)
       {
            Point point = milestones.get(i);

            if (point.hasS88())
            {
                return point.getS88();
            }
       }

       return null;
    }
    
    /**
     * Retires every Layout, so a path's thread on any of them stops its train at its next check.  Unload calls this.
     */
    public static void retireEveryLayout()
    {
        synchronized (VERSIONS)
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
        synchronized (VERSIONS)
        {
            Layout.layoutVersion += 1;
            this.version = Layout.layoutVersion;
        }

        // As in retireEveryLayout.
        Locomotive.wakeEveryWait();
    }

    /**
     * Whether this Layout is still the one in use, or has been superseded by a newer one.
     *
     * Unlike a version captured when a run began, the answer does not depend on when it is asked.
     */
    public boolean isCurrentLayout()
    {
        return this.version == Layout.layoutVersion;
    }

    /**
     * Whether a staging flow currently owns this Layout, planning or executing.
     */
    public boolean isStagingInProgress()
    {
        return this.stagingInProgress;
    }

    /**
     * Marks this Layout as owned by a staging flow, or releases it.
     */
    public void setStagingInProgress(boolean stagingInProgress)
    {
        this.stagingInProgress = stagingInProgress;
    }

    /**
     * Marks the layout state as invalid
     * Used to show error message in UI
     */
    public void invalidate()
    {
        this.isValid = false;

        if (this.invalidReason == null) this.invalidReason = NO_REASON_RECORDED;
    }

    /** What `invalidReason` says where the layout was invalidated without one, until a reason is given. */
    private static final String NO_REASON_RECORDED = "(no reason was recorded)";

    /** Why this layout was invalidated; not lastError, which every later failure overwrites. */
    String invalidReason;
    
    /**
     * Marks the layout state as invalid
     * Prints and logs the error
     */
    public void invalidate(String message)
    {
        this.isValid = false;

        // Every reason, first first (OB-266): later refusals often follow from the first, which is the cause.
        if (this.invalidReason == null || NO_REASON_RECORDED.equals(this.invalidReason))
        {
            this.invalidReason = message;
        }
        else if (!java.util.Arrays.asList(this.invalidReason.split(NL_REASONS)).contains(message))
        {
            this.invalidReason = this.invalidReason + NL_REASONS + message;
        }

        Layout.lastError = message;
        this.control.log(message);
    }

    private static final String NL_REASONS = "\n";

    /**
     * @return every reason this layout was invalidated for, in the order they were found, one per line - or null while
     *     it is still valid
     */
    public String getInvalidReason()
    {
        return this.invalidReason;
    }
    
    /**
     * Returns validity status
     */
    public boolean isValid()
    {
        return this.isValid;
    }
    
    /**
     * Overrides, in memory, whether TrainControl answers for the sensors (FR-267).
     * @throws Exception while trains run, or for true outside debug or while connected
     */
    public void setSimulate(boolean simulate) throws Exception
    {
        if (this.isRunning())
        {
            throw new Exception(
                I18n.f("autolayout.errorSimulationModeNoTrains")
            );
        }

        if ((!control.isDebug() || control.getNetworkCommState()) && simulate)
        {
            throw new Exception(
                I18n.f("autolayout.errorSimulationModeDebugOnly")
            );
        }

        this.simulate = simulate;

        if (simulate)
        {
            control.logf("autolayout.warningSimulationModeEnabled");
        }
    }

    public double getPreArrivalSpeedReduction()
    {
        return preArrivalSpeedReduction;
    }

    public int getMaxLocInactiveSeconds()
    {
        return maxLocInactiveSeconds;
    }

    /**
     * Per-sensor announcement epochs for simulation mode, so a stale clear-behind cannot destroy a
     * later announcement on the same sensor: two consecutive path points can share one s88, and a stale clear landing
     * after the next announcement would stall the waiter for good.
     */
    private final Map<String, AtomicLong> simFeedbackEpochs = new ConcurrentHashMap<>();

    /** Announces a point's sensor in simulation and returns the epoch the clear must present. */
    long simAnnounce(String s88)
    {
        AtomicLong epoch = this.simFeedbackEpochs.computeIfAbsent(s88, k -> new AtomicLong());

        synchronized (epoch)
        {
            long stamp = epoch.incrementAndGet();
            this.control.setFeedbackState(s88, true);
            return stamp;
        }
    }

    /** Clears a sensor behind the train, unless a later announcement has re-armed it. */
    void simClearBehind(String s88, long stamp)
    {
        // Clears run detached, so a reload may have replaced this Layout; an orphan's epoch map would pass the check.
        if (!this.isCurrentLayout()) return;

        AtomicLong epoch = this.simFeedbackEpochs.get(s88);

        synchronized (epoch)
        {
            if (epoch.get() == stamp) this.control.setFeedbackState(s88, false);
        }
    }

    /** As `setSimulate` last said, else whether this is a simulation. */
    public boolean isSimulate()
    {
        return this.simulate != null ? this.simulate : control.isSimulation();
    }

    /** @return why the last timetable run stopped short, or null */
    public String whyTheTimetableStopped()
    {
        return this.timetableStoppedBecause;
    }
    
    /**
     * Returns auto or manual running status
     */
    public boolean isRunning()
    {
        return this.running || !this.getActiveLocomotives().isEmpty()
            || this.locomotiveThreads.get() > 0 || this.timetableEntries.get() > 0;
    }
    
    /**
     * Returns auto running status
     */
    public boolean isAutoRunning()
    {
        return this.running;
    }

    /**
     * Whether full autonomy is running: the railway choosing its own destinations.  Not isAutoRunning, which a
     * timetable (Return Home included) also sets; behaviour/tiers-and-choice.md 1 puts a timetable with manual.
     */
    public boolean isFullAutonomyRunning()
    {
        return this.running && !this.timetableExecuting;
    }
    
    /** Stops ordered by stopEveryTrainWhereItIs; each journey reads it at dispatch and around every speed it writes. */
    final java.util.concurrent.atomic.AtomicInteger stopsOrdered = new java.util.concurrent.atomic.AtomicInteger();

    /** Journeys dispatched before this stop count are ended (`endTheStoppedJourneys`). */
    private volatile int stopsEnded;
    /** Ends the journeys a stop left waiting, as a retirement would, on a railway still in use (OB-564). */
    public void endTheStoppedJourneys()
    {
        this.stopsEnded = this.stopsOrdered.get();
        Locomotive.wakeEveryWait();
    }
    /** Journeys dispatched before this stop count are taken to their destinations unseen (`endTheRunNow`). */
    volatile int stopsArrived;
    /** The power's epoch when `endTheRunNow` ran: a journey whose speed went out at it never set off. */
    private volatile int epochAtEnd;
    /** Ends the run now, power off only (FR-330): each journey under way arrives; a train never set off stays. */
    public void endTheRunNow()
    {
        if (this.control.getPowerState())
        {
            this.control.logf(java.util.logging.Level.WARNING, "autolayout.log.runNotEndedPowerOn");
            return;
        }
        stopEveryTrainWhereItIs();
        this.epochAtEnd = this.control.getPowerEpoch();
        this.stopsArrived = this.stopsOrdered.get();
        Locomotive.wakeEveryWait();
        this.control.logf(java.util.logging.Level.WARNING, "autolayout.log.runEndedNow");
    }
    /** A sensor wait: given up on a retired railway or an ended stop; after `endTheRunNow`, answered once set off. */
    void awaitTheSensor(Locomotive loc, String s88, int stopsAtDispatch, int setOffAt)
    {
        this.updatePendingS88(loc, s88);
        loc.waitForOccupiedFeedback(s88, Locomotive.FEEDBACK_DURATION_THRESHOLD, Locomotive.FEEDBACK_ADVISORY_MS,
            () -> !this.isCurrentLayout() || stopsAtDispatch < this.stopsEnded || stopsAtDispatch < this.stopsArrived);
        if (stopsAtDispatch < this.stopsEnded) throw new Journeys.JourneyEnded();
        if (stopsAtDispatch < this.stopsArrived && (setOffAt < 0 || setOffAt == this.epochAtEnd))
            throw new Journeys.JourneyNeverSetOff();
    }

    /**
     * Stops every train where it is, now: the reload's and Unload's Yes.  Unlike the graceful stopLocomotives, it also
     * counts a stop, which every journey checks around each speed it writes (`drive`).
     *
     * Takes only `stopLock`, never the journeys' lock or this monitor: an arrival holds the journeys' lock while it
     * waits for this monitor, so taking either here deadlocks.  The event thread calls it.
     */
    public void stopEveryTrainWhereItIs()
    {
        // `running` cleared, then the stop counted, under stopLock: a timetable starting sees both or neither.
        synchronized (this.stopLock)
        {
            stopLocomotives();

            this.stopsOrdered.incrementAndGet();
        }

        for (Locomotive active : this.activeLocomotives.keySet()) active.setSpeed(0);
    }

    private final java.util.concurrent.atomic.AtomicInteger gracefulStops =
        new java.util.concurrent.atomic.AtomicInteger();
    /** The Graceful Stop button's stop, counted under stopLock: a timetable starting sees it or is stopped by it. */
    public void stopGracefully()
    {
        synchronized (this.stopLock)
        {
            stopLocomotives();
            this.gracefulStops.incrementAndGet();
        }
    }
    /** Graceful Stops pressed, read with stopsOrdered where a timetable run is chosen. */
    public int gracefulStops()
    {
        return this.gracefulStops.get();
    }

    /**
     * How many times every train has been stopped where it stood; a journey carries the count from its dispatch, and
     * one chosen before a stop sends nothing after it.
     */
    public int stopsOrdered()
    {
        return this.stopsOrdered.get();
    }

    /**
     * The other train whose journey still waits on this sensor, or null: a claimed or running route waits on every
     * sensor it has not reached, and keeps one it has reached until the rail to it is given back.
     */
    Locomotive whoseJourneyAwaits(String s88, Locomotive asking)
    {
        if (s88 == null) return null;

        // Claims first, as in pathHeldBy.
        for (Map.Entry<Locomotive, List<Edge>> claim : this.takingPath.entrySet())
        {
            if (claim.getKey() == asking) continue;

            for (Edge e : claim.getValue())
            {
                if (s88.equals(e.getEnd().getS88())) return claim.getKey();
            }
        }

        for (Map.Entry<Locomotive, List<Edge>> journey : this.activeLocomotives.entrySet())
        {
            if (journey.getKey() == asking) continue;

            List<Point> reached = this.locomotiveMilestones.get(journey.getKey());

            Set<Edge> givenBack = this.releasedEarly.get(journey.getKey());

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
        if (this.stopsOrdered.get() != stopsAtDispatch || !isCurrentLayout()) return false;

        loc.setSpeed(speed);

        if (this.stopsOrdered.get() == stopsAtDispatch) return true;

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
        synchronized (this)
        {
            for (Edge e : path)
            {
                e.setUnoccupied();

                if (loc.equals(e.getEnd().getCurrentLocomotive())) e.getEnd().setLocomotive(null);
            }

            journeys.standBack(path.get(0).getStart(), stood, loc);
        }

        this.takingPath.remove(loc);

        // A hand send answers a false with "check log".
        this.control.logf(java.util.logging.Level.WARNING, why, loc.getName());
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
                    Accessory acc = control.getAccessoryByName(name);
                    if (acc != null) acc.forgetConfirmation();
                }
            }
        }
        catch (RuntimeException e)
        {
            this.control.log(e);
        }
    }

    /**
     * Stops locomotives gracefully (i.e., at their next station for those that are running)
     */
    public void stopLocomotives()
    {
        this.running = false;

        // Wakes every timetable pause to leave; `running` is cleared first and a pause checks it under the monitor, so
        // no wake is lost.
        synchronized (this.entryPause)
        {
            this.entryPause.notifyAll();
        }
    }

    /** Ends a run its railway can no longer dispatch, saying why unless stopped already. */
    private void endTheRun(String why)
    {
        synchronized (this.stopLock)
        {
            if (!this.running) return;
            this.stopLocomotives();
        }
        this.control.logf(why);
    }

    /** Set by the first train to find the track power off, so the wait is logged once; cleared when it reads on. */
    private final java.util.concurrent.atomic.AtomicBoolean waitingForThePower =
        new java.util.concurrent.atomic.AtomicBoolean();

    /** Set by the first train to find new routes held for the connection, so the hold and its end are logged once. */
    private final java.util.concurrent.atomic.AtomicBoolean routesHeld = new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Waits while the track power is off, before a run chooses or sends a train.  Reads on until a GO, STOP or Overload
     * is heard (OB-251); also waits while the connection to the station is replaced (FR-186).  It sleeps, so never call
     * it holding this monitor or `activeLocomotives`.
     *
     * @return whether it waited, so the caller asks again whether its run still goes
     */
    private boolean waitWhileThePowerIsOff()
    {
        boolean waited = false;
        boolean interrupted = false;

        while (this.running && this.isCurrentLayout()
            && (!this.control.getPowerState() || this.control.isReplacingConnection()))
        {
            if (!this.control.getPowerState() && this.waitingForThePower.compareAndSet(false, true))
            {
                this.control.logf("autolayout.infoWaitingForTrackPower");
            }

            if (this.control.isReplacingConnection() && this.routesHeld.compareAndSet(false, true))
            {
                this.control.logf("autolayout.infoRoutesHeld");
            }

            waited = true;

            try
            {
                Thread.sleep(COMPLETION_POLL);
            }
            catch (InterruptedException e)
            {
                // Put back on the way out: re-armed here, the next sleep would throw at once and spin.
                interrupted = true;
            }
        }

        if (this.control.getPowerState()) this.waitingForThePower.set(false);

        // A stopped run holds nothing, so the next one does not say the connection is back
        if (!this.running) this.routesHeld.set(false);
        else if (!this.control.isReplacingConnection() && this.routesHeld.compareAndSet(true, false))
        {
            this.control.logf("autolayout.infoRoutesResumed");
        }

        if (interrupted) Thread.currentThread().interrupt();

        return waited;
    }

    /** A timetable's pause between refusals, which any stop cuts short so the entry cannot wake into the next run. */
    private void pauseUnlessStopped(long ms) throws InterruptedException
    {
        final long until = System.currentTimeMillis() + ms;

        synchronized (this.entryPause)
        {
            while (this.running)
            {
                long left = until - System.currentTimeMillis();

                if (left <= 0) return;

                this.entryPause.wait(left);
            }
        }
    }

    /** pacedWait's pause: a random time between the operator's delays, or the poll where both are zero. */
    private long pacedWaitMillis()
    {
        if (this.getMinDelay() == 0 && this.getMaxDelay() == 0) return COMPLETION_POLL;

        int least = Math.abs(this.getMinDelay());
        int most = Math.abs(this.getMaxDelay());

        return (least + Math.round(Math.random() * (most - least))) * 1000L;
    }
    
    /** Run claims made and taken up (a take-up uses one up, so one claim runs once); guarded by stopLock. */
    private int claims;

    /**
     * Claims the railway in one step: 0 while a run, a train or (unless `staging`) a staging flow holds it.  A run's
     * claim sets `running`, so a graceful stop counts from then on, and is numbered for the door's run to take up
     * (OB-576); a staging flow claims to plan (-1), then its run.
     */
    public int claimTheRun(boolean staging)
    {
        synchronized (this.stopLock)
        {
            if (this.isRunning() || this.stagingInProgress && !staging) return 0;
            if (staging && !this.stagingInProgress)
            {
                this.stagingInProgress = true;
                return -1;
            }
            this.running = true;
            return ++this.claims;
        }
    }

    /** Takes up the door's claim `claim` while no stop or newer claim came since, or for 0 claims now; false if not. */
    private boolean takeTheClaim(int claim)
    {
        final boolean now;
        synchronized (this.stopLock)
        {
            now = claim == 0 ? this.claimTheRun(false) != 0 : this.running && claim == this.claims;
            // Used up once taken up, so one claim runs once
            if (now && claim != 0) this.claims++;
        }
        if (claim == 0 && !now) this.control.logf("autolayout.ui.infoWaitForActiveLocomotivesToStop");
        if (!now) return false;
        boolean applied = false;
        try
        {
            this.standingTrains.reindexBlocks();
            // Every run holds to the configuration's route list, unless its Activate Routes box is off
            if (this.control != null) this.control.applyAutonomyRouteActivations();
            applied = true;
        }
        finally
        {
            // A route list that threw gives the claim back: nothing would run to clear it
            if (!applied) this.stopLocomotives();
        }
        return true;
    }

    /**
     * Starts locomotives as configured, on a claim made here
     */
    public void runLocomotives()
    {
        this.runLocomotives(0);
    }
    /** The same, on the door's claim numbered by claimTheRun, or 0 to claim here. */
    public void runLocomotives(int claim)
    {
        if (!this.takeTheClaim(claim)) return;
        final java.util.concurrent.atomic.AtomicInteger started =
            new java.util.concurrent.atomic.AtomicInteger();

        // No signal sweep here (OB-166, Adam: "Signals should only be touched when a route activates").
        
        // Start locomotives
        this.locomotivesToRun.forEach(loc ->
        {
            Point locLocation = this.getLocomotiveLocation(loc);
            
            // Optimization - avoid starting inactive locomotives
            if (locLocation != null && !locLocation.isActive())
            {
                control.logf("autolayout.warningSkipAutonomousInactiveLoc", loc.getName());
                return;
            }
            else
            {
                // Skipped here: runLocomotive's throw would invalidate the whole layout.
                if (loc.getPreferredSpeed() < 1 || loc.getPreferredSpeed() > 100)
                {
                    control.logf("autolayout.errorFailedToRunLocomotive", loc.getName());
                    return;
                }

                control.logf("autolayout.infoAutonomousLocomotiveStarted", loc.getName());            
            }
            
            try 
            {
                runLocomotive(loc, loc.getPreferredSpeed());

                started.incrementAndGet();
            } 
            catch (Exception ex)
            {
                this.invalidate(
                    I18n.f("autolayout.errorFailedToRunLocomotive", loc.getName())
                );
                this.stopLocomotives();
            }
        });

        // Both skips return without a thread; only for a non-empty list (tests start an empty one).
        if (!this.locomotivesToRun.isEmpty() && started.get() == 0)
        {
            synchronized (this.activeLocomotives)
            {
                this.running = false;
            }

            control.logf("autolayout.errorNoLocomotivesCouldBeStarted");
        }
    }     
    
    /**
     * Retrieves a saved point by its name
     */
    public Point getPoint(String name)
    {
        return this.points.get(name);
    }
    
    /**
     * Retrieves a saved point by its unique id
     */
    public Point getPointById(String id)
    {
        for (Point p : this.getPoints())
        {
            if (p.getUniqueId().equals(id))
            {
                return p;
            }
        }
        
        return null;
    }
    
    /**
     * Retrieves a saved edge by its unique id
     */
    public Edge getEdgeById(String id)
    {
        for (Edge e : this.getEdges())
        {
            if (e.getUniqueId().equals(id))
            {
                return e;
            }
        }
        
        return null;
    }
    
    /**
     * Change how much locomotives are slowed one edge prior to arrival
     * @throws java.lang.Exception 
     */
    public void setPreArrivalSpeedReduction(double preArrivalSpeedReduction) throws Exception
    {
        if (preArrivalSpeedReduction > 0 && preArrivalSpeedReduction <= 1)
        {
            this.preArrivalSpeedReduction = preArrivalSpeedReduction;
        }
        else
        {
            throw new Exception(
                I18n.f("autolayout.errorPreArrivalSpeedReductionRange")
            );
        }
    }
    
    /**
     * Retrieves a saved edge by its name 
     */
    public Edge getEdge(String name)
    {
        return this.edges.get(name);
    }
    
    /**
     * Retrieve a saved edge by its start and end points
     */
    public Edge getEdge(String startPointName, String endPointName)
    {
        Point start = this.getPoint(startPointName);
        Point end = this.getPoint(endPointName);
        
        if (start == null || end == null) return null;
        
        return this.edges.get(Edge.getEdgeName(start, end));
    }
        
    /**
     * Creates a new point (i.e., a station or other landmark on your layout)
     * Synchronized on this Layout, as every door that changes the graph is.
     *
     * @param name a unique identifier for the point
     * @param isDest are trains allowed to stop at this point?  Requires s88 feedback to work properly.
     * @param feedback address of the corresponding feedback module, or null if none
     * @throws Exception
     */
    synchronized public Point createPoint(String name, boolean isDest, String feedback) throws Exception
    {        
        if (feedback != null && !this.control.isFeedbackSet(feedback))
        {
            throw new Exception(
                I18n.f("autolayout.errorFeedbackDoesNotExist", feedback)
            );
        }

        if (name == null || "".equals(name))
        {
            throw new Exception(
                I18n.f("autolayout.errorPointMustHaveName")
            );
        }

        if (this.points.containsKey(name))
        {
            throw new Exception(
                I18n.f("autolayout.errorPointAlreadyExists", name)
            );
        }
        
        Point p = new Point(name, isDest, feedback);
        
        p.setLayout(this);

        this.points.put(p.getName(), p);
        
        return p;
    }
    
    /**
     * Adds a (directed) Edge to the graph and updates adjacency list
     * Requires points to be added first
     * @param startPoint name of the starting point
     * @param endPoint name of the ending point
     * @throws java.lang.Exception 
     */
    synchronized public Edge createEdge(String startPoint, String endPoint) throws Exception
    {
        if (!this.points.containsKey(startPoint) || !this.points.containsKey(endPoint))
        {
            throw new Exception(
                I18n.f("autolayout.errorStartOrEndPointDoesNotExist")
            );
        }
        
        Edge newEdge = new Edge(this.points.get(startPoint), this.points.get(endPoint));
        
        if (this.edges.containsKey(newEdge.getName()))
        {
            throw new Exception(
                I18n.f("autolayout.errorEdgeAlreadyExists", newEdge.getName())
            );
        }
      
        this.edges.put(newEdge.getName(), newEdge);
           
        if (!this.adjacency.containsKey(newEdge.getStart().getName()))
        {
            List<Edge> newList = new LinkedList<>();
            newList.add(newEdge);
            this.adjacency.put(newEdge.getStart().getName(), newList);
        }
        else
        {
            this.adjacency.get(newEdge.getStart().getName()).add(newEdge);
        }
        
        return newEdge;
    }
    
    /**
     * Returns false if any of the given point's incoming edges are from non-reversing points
     */
    public boolean hasOnlyReversingIncoming(Point p)
    {        
        for (Edge e : this.getIncomingEdges(p))
        {
            if (!e.getStart().isReversing()) return false;
        }
        
        return true;
    }
    
    /**
     * Returns false if any of the given point's incoming edges are from active points
     */
    public boolean hasOnlyInactiveIncoming(Point p)
    {        
        for (Edge e : this.getIncomingEdges(p))
        {
            if (e.getStart().isActive()) return false;
        }
        
        return true;
    }
    
    /**
     * Returns false if any of the given point's neighbors are active points
     */
    public boolean hasOnlyInactiveNeighbors(Point p)
    {               
        for (Edge e : this.getNeighbors(p))
        {
            if (e.getEnd().isActive()) return false;
        }
        
        return true;
    }
    
    /**
     * Returns false if any of the given point's neighbors are reversing points
     */
    public boolean hasOnlyReversingNeighbors(Point p)
    {               
        for (Edge e : this.getNeighbors(p))
        {
            if (!e.getEnd().isReversing()) return false;
        }
        
        return true;
    }
    
    /**
     * Gets all incoming edges connected to the given point
     */
    public List<Edge> getIncomingEdges(Point p)
    {
        List<Edge> edgeList = new LinkedList<>();
        
        for (Edge e : this.getEdges())
        {
            if (e.getEnd().equals(p))
            {
                edgeList.add(e);
            }
        }
        
        return edgeList;
    }

    /**
     * Gets all edges neighboring a point
     */
    public List<Edge> getNeighbors(Point p)
    {
        List<Edge> out = this.adjacency.get(p.getName());
        List<Edge> neighbors = out == null ? new ArrayList<>() : new ArrayList<>(out);

        // Randomize order to allow for variation in paths
        // Collections.shuffle draws the same random numbers whatever the list type.
        Collections.shuffle(neighbors);

        return neighbors;
    }
    
    /**
     * Gets all edges neighboring and incoming to a point
     */
    public List<Edge> getNeighborsAndIncoming(Point p)
    {
        List<Edge> neighbors = new LinkedList<>();

        // Separate outgoing and incoming edges
        List<Edge> outgoing = new ArrayList<>();
        List<Edge> incoming = new ArrayList<>();

        for (Edge e : this.getEdges())
        {
            if (e.getStart().equals(p))
            {
                outgoing.add(e);
            }
            
            if (e.getEnd().equals(p))
            {
                incoming.add(e);
            }
        }

        // Sort outgoing edges by e.getEnd().getName()
        outgoing.sort(Comparator.comparing(e -> e.getEnd().getName()));

        // Sort incoming edges by e.getStart().getName()
        incoming.sort(Comparator.comparing(e -> e.getStart().getName()));

        // Combine sorted outgoing and incoming edges
        neighbors.addAll(outgoing);
        neighbors.addAll(incoming);

        return neighbors;
    }

    /**
     * Checks if the provided path is unoccupied
     */
    public boolean isPathClear(List<Edge> path, Locomotive loc)
    {
        return isPathClear(path, loc, true);
    }

    /**
     * Whether this locomotive is already out: running, or claiming a route it has not set off on yet.  A dispatch must
     * refuse both, since a locomotive joins activeLocomotives only after configureAndLockPath returns, seconds later,
     * and a second dispatch in that window would drive one train from two threads.
     */
    public boolean isAlreadyUnderway(Locomotive loc)
    {
        // Claims first: the hand-over writes the journey before dropping the claim.
        return this.takingPath.containsKey(loc) || this.activeLocomotives.containsKey(loc);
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
        both.addAll(this.takingPath.keySet());
        both.addAll(this.activeLocomotives.keySet());

        synchronized (this.sentByHand)
        {
            both.removeAll(this.sentByHand);
        }

        return both.size();
    }

    /**
     * @param logFailures false when enumerating candidate paths, where a refusal is the ordinary
     *                    answer rather than something worth a log line.  lastError is still set.
     */
    public boolean isPathClear(List<Edge> path, Locomotive loc, boolean logFailures)
    {
        return routeSearch.isPathClear(path, loc, logFailures, false, false, routeSearch.new OnePass(loc));
    }

    /**
     * Returns the length of the given path
     */
    public int getPathLength(List<Edge> path)
    {
        int pathLength = 0;
        
        for (Edge e : path)
        {
            pathLength += e.getLength();
        }
        
        return pathLength;
    }
    /**
     * Deletes a point from the graph.  Requires that no edges connect it.
     * @throws Exception 
     */
    synchronized public void deletePoint(String name) throws Exception
    {
        Point p = this.getPoint(name);
        
        if (p == null)
        {
            throw new Exception(
                I18n.f("autolayout.errorPointDoesNotExist", name)
            );
        }

        // Not while the railway uses the graph, as in renamePoint (live visited sets); staging counts too.
        if (this.isRunning() || this.isStagingInProgress())
        {
            throw new Exception(I18n.f("autolayout.errorCannotEditWhileRunning"));
        }

        if (!this.getNeighbors(p).isEmpty())
        {
            throw new Exception(
                I18n.f("autolayout.errorPointConnectedDeleteEdgesFirst", name)
            );
        }

        for (Edge e : this.getEdges())
        {
            if (e.getStart().equals(p) || e.getEnd().equals(p))
            {
                throw new Exception(
                    I18n.f("autolayout.errorPointHasIncomingEdgesDeleteFirst", name)
                );
            }
        }
        
        // Releases any home claim on it, or Return Home would keep naming a station that no longer exists.
        this.homeStations.values().removeIf(home -> home != null && home.getName().equals(name));

        // And every other point watching this one (OB-080): a ghost in blockedBy would refuse its station for the
        // session.  The occupant goes too.
        for (Point other : this.points.values())
        {
            if (other == p) continue;

            if (other.getBlockedBy().isEmpty()) continue;

            // Through setBlockedBy, because getBlockedBy hands back an unmodifiable view.
            List<Point> keeping = new LinkedList<>();

            for (Point watched : other.getBlockedBy())
            {
                if (watched != null && watched.getName().equals(name)) continue;

                keeping.add(watched);
            }

            other.setBlockedBy(keeping);
        }

        if (p.getCurrentLocomotive() != null) p.setLocomotive(null);

        this.standingTrains.reblock(p, p.getBlock(), null);
        this.points.remove(name);
    }
    
    /**
     * Creates a new edge with a different start ending point
     * @param changeEnd true to change end, otherwise will change start
     * @throws Exception 
     */
    synchronized public Edge copyEdge(Edge original, String newPoint, boolean changeEnd) throws Exception
    {
        Edge newEdge;
        
        if (changeEnd)
        {
            newEdge = this.createEdge(original.getStart().getName(), newPoint);
        }
        else
        {
            newEdge = this.createEdge(newPoint, original.getEnd().getName());
        }
        
        // Copy lock edges
        for (Edge e : original.getLockEdges())
        {
            newEdge.addLockEdge(e);
        }
        
        // Copy config commands
        for (Entry <String, accessorySetting> m : original.getConfigCommands().entrySet())
        {
            newEdge.addConfigCommand(m.getKey(), m.getValue());   
        }
        
        // Copy length
        newEdge.setLength(original.getLength());
        
        return newEdge;
    }
    
    /**
     * Deletes an edge from the graph
     * @throws Exception 
     */
    synchronized public void deleteEdge(String start, String end) throws Exception
    {
        Edge e = this.getEdge(start, end);
        
        if (e == null)
        {
            throw new Exception(I18n.f("autolayout.errorEdgeDoesNotExist", start, end));                    
        }

        // Not while the railway uses the graph, as in deletePoint.
        if (this.isRunning() || this.isStagingInProgress())
        {
            throw new Exception(I18n.f("autolayout.errorCannotEditWhileRunning"));
        }
        
        // Remove from adjacency list
        this.adjacency.get(e.getStart().getName()).remove(e);
        
        // Remove from db
        this.edges.remove(e.getName());
        
        // Remove from lock edge lists
        for (Edge e2 : this.getEdges())
        {
            e2.removeLockEdge(e);
        }
    }
   
    /**
     * Renames a point
     * @throws Exception 
     */
    synchronized public void renamePoint(String name, String newName) throws Exception
    {
        Point p = this.getPoint(name);
        
        if (p == null)
        {
            throw new Exception(I18n.f("autolayout.errorPointDoesNotExist2", name));
        }

        // The preconditions live here, not only in the dialog: points.put would overwrite a point of the new name.
        if (!newName.equals(name) && this.getPoint(newName) != null)
        {
            throw new Exception(I18n.f("autolayout.errorPointAlreadyExists", newName));
        }

        // isRunning, not isAutoRunning: it covers the graceful-stop wind-down; staging, since the planner walks the
        // graph.
        if (this.isRunning() || this.isStagingInProgress())
        {
            throw new Exception(I18n.f("autolayout.errorCannotEditWhileRunning"));
        }
        
        // Update the point name
        p.rename(newName);
        
        // Update points map key
        this.points.put(newName, p);
        this.points.remove(name);
        
        // Update adjacency list keys
        if (this.adjacency.containsKey(name))
        {
            this.adjacency.put(newName, this.adjacency.get(name));
            this.adjacency.remove(name);
        }
        
        // Add keys corresponding to new edge name
        List<Edge> edgeList = new ArrayList(this.getEdges());
        
        for (Edge e : edgeList)
        {
            if (!this.edges.containsKey(e.getName()))
            {
                this.edges.put(e.getName(), e);
            }
        }
        
        // Delete old invalid keys
        Iterator<Map.Entry<String, Edge>> it = this.edges.entrySet().iterator();
        while (it.hasNext())
        {
            Map.Entry<String,Edge> entry = it.next();
            
            if (!entry.getKey().equals(entry.getValue().getName()))
            {
                it.remove();
            }
        }
        
        this.refreshUI();
    }
    
    /** What a person calls the track an edge runs over: "From -> To" by square, without the builder's headings. */
    static String placeNameOf(Edge edge)
    {
        if (edge == null) return "";

        // An edge between two copies of ONE square - a turn in place - is that square, not "X -> X".
        if (edge.getStart() != null && edge.getStart().isSamePlaceAs(edge.getEnd()))
        {
            return placeNameOf(edge.getStart());
        }

        return placeNameOf(edge.getStart()) + " -> " + placeNameOf(edge.getEnd());
    }

    /**
     * A Point's name as a place, without the builder's arrival suffix (Adam: "the whole copy thing needs to be masked
     * from the user").
     */
    static String placeNameOf(Point point)
    {
        if (point == null) return "";

        return withoutArrivalSuffix(point.getName());
    }

    /** The words `AutonomyBuilder.heading` names a square's copies by, which this package cannot call. */
    private static final String[] ARRIVAL_HEADINGS = {"northbound", "southbound", "eastbound", "westbound"};

    /**
     * An emitted Point name without the builder's arrival suffix: " (northbound)", or " (northbound, reverse)", at the
     * very end.  A name ending in anything else, "Yard (old)" say, is left alone.  Null for null.
     */
    public static String withoutArrivalSuffix(String name)
    {
        if (name == null || !name.endsWith(")")) return name;

        int open = name.lastIndexOf(" (");

        if (open <= 0) return name;

        String inside = name.substring(open + 2, name.length() - 1);

        int comma = inside.indexOf(',');

        String heading = comma < 0 ? inside : inside.substring(0, comma);

        for (String known : ARRIVAL_HEADINGS)
        {
            if (known.equals(heading)) return name.substring(0, open);
        }

        return name;
    }

    /**
     * Fires callbacks to repaint the graph UI
     */
    public void refreshUI()
    {
        for (TriFunction<List<Edge>, Locomotive, Boolean, Void> callback : this.callbacks.values())
        {
            if (callback != null)
            {
                fireCallback(callback, new LinkedList<>(this.getEdges()), null, false);
            }
        }
    }
        
    /**
     * Marks all the edges in a path as occupied, effectively locking it
     * @param path a list of edges to traverse
     */
    public boolean configureAndLockPath(List<Edge> path, Locomotive loc)
    {
        return pathLocks.configureAndLockPath(path, loc, null, null);
    }

    /**
     * Current number of path validation failures accumulated on this Layout (never reset; exposed for
     * tests).
     * @return the failure count
     */
    public int getPathValidationFailureCount()
    {
        synchronized (this)
        {
            return pathValidationFailureCount;
        }
    }

    /**
     * Whether the one-time UI alert has already been shown for this Layout instance (exposed for tests).
     * @return true if the alert has fired
     */
    public boolean hasShownPathValidationAlert()
    {
        synchronized (this)
        {
            return pathValidationAlertShown;
        }
    }

    /**
     * Marks all the edges in a path as unoccupied, unlocking it so that other trains may pass
     * @return edges whose own occupancy flag was left alone because another locomotive has since claimed their end
     *        point; informational only, their lock edges are still released
     */
    synchronized public List<Edge> unlockPath(List<Edge> path, Locomotive loc)
    {
        // The claim on a slot goes with the path, or a lock-and-unlock without a run would lower the cap for good.
        this.takingPath.remove(loc);

        // The road follows what this run did, not the setting now.  By releasedEarly, not clearedEdges, which atomic
        // mode fills without releasing anything.
        Set<Edge> givenBackEarly = this.releasedEarly.get(loc);

        boolean heldItAll = givenBackEarly == null || givenBackEarly.isEmpty();

        List<Edge> output = new LinkedList<>();

        for (int i = 0; i < path.size(); i++)
        {
            Edge e = path.get(i);

            if (this.atomicRoutes && heldItAll)
            {            
                // The edge given back first, so the start's guards are asked without this path holding them (OB-340).
                e.setUnoccupied();

                if (i == 0)
                {
                    e.getStart().setLocomotive(null);
                }

                if (i < path.size() - 1)
                {
                    e.getEnd().setLocomotive(null);
                }
            }
            // With atomicRoutes disabled, we skip unlocking if a different locomotive now occupies the edge
            else
            {
                if (
                    // Edges may be out of sequence, so it's OK if another locomotive now occupies the start
                    //(loc.equals(e.getStart().getCurrentLocomotive()) || null == e.getStart().getCurrentLocomotive())
                       // &&
                    (loc.equals(e.getEnd().getCurrentLocomotive()) || null == e.getEnd().getCurrentLocomotive())
                )
                {
                    Set<Edge> alreadyGivenUp = this.releasedEarly.get(loc);

                    if (alreadyGivenUp != null && alreadyGivenUp.contains(e))
                    {
                          // Already released when the tail passed it (OB-164); occupancy counts, so not twice.
                    }
                    else
                    {
                        e.setUnoccupied();
                    }
                }
                else
                {
                    output.add(e);

                    // Another locomotive has taken the end point, so only the lock edges are released, unless the tail
                    // already gave this edge up with them (OB-164).  Occupancy counts: each claim is given back once.
                    Set<Edge> givenUp = this.releasedEarly.get(loc);

                    if (givenUp == null || !givenUp.contains(e))
                    {
                        for (Edge lockEdge : e.getLockEdges()) lockEdge.setLockedEdgeUnoccupied();
                    }

                    if (this.control.isDebug())
                    {
                        this.control.logf(
                            "autolayout.infoSkippingUnlockDueToNonAtomicPaths",
                            e.getName()
                        );
                    }
                }
                
                if ((i == 0 || i != path.size() - 1) && loc.equals(e.getStart().getCurrentLocomotive()))
                {
                    e.getStart().setLocomotive(null);
                }

                if (i < path.size() - 1 && loc.equals(e.getEnd().getCurrentLocomotive()))
                {
                    e.getEnd().setLocomotive(null);
                }
            }
        }
        
        return output;
    }
        
    /**
     * Finds the shortest path between two points using BFS, never through a terminus that is not its end (OB-229).
     * Excluded routes are passed over; null when there is none; throws when either point is not on this layout.
     */
    public List<Edge> bfs(Point start, Point end, List<List<Edge>> excludePaths) throws Exception
    {
        return routeSearch.bfs(start, end, excludePaths, false, false);
    }

    /**
     * Checks if any locomotive has been inactive longer than the threshold time, and returns the locomotive with the oldest timestamp
     * @param threshold seconds
     * @param currentLoc the current locomotive
     */
    public Locomotive checkForSlowerLoc(int threshold, Locomotive currentLoc)
    {
        // Calculate locomotive that has been inactive the longest
        Locomotive minLoc = null;
        
        for (Locomotive l : this.locomotivesToRun)
        {
            if (l.isAutonomyPaused()) continue;
            
            if (minLoc == null || l.getLastPathTime() < minLoc.getLastPathTime())
            {
                minLoc = l;
            }
        }
        
        if (minLoc != null && !currentLoc.equals(minLoc) && (currentLoc.getLastPathTime() - minLoc.getLastPathTime()) > threshold * 1000
                && routeSearch.hasAutonomousDestination(minLoc))
        {
            int waited = (int) ((currentLoc.getLastPathTime() - minLoc.getLastPathTime()) / 1000);
            
            this.control.logf(
                "autolayout.infoLocomotiveYieldingForInactive",
                currentLoc.getName(),
                YIELD_SECONDS,
                minLoc.getName(),
                waited
            );
            return minLoc;
        }
        
        return null;
    }
    
    /**
     * Continuously looks for a valid path for the given locomotive, and executes the path when found
     * @param speed how fast the locomotive should travel, 1-100
     * @throws java.lang.Exception
     */
    public void runLocomotive(Locomotive loc, int speed) throws Exception
    {
        if (speed < 1 || speed > 100)
        {
            throw new Exception(
                I18n.f("autolayout.errorInvalidSpeedSpecified")
            );
        }
        
        new Thread( () ->
        {    
            // Counted before the first check and released in the finally below, so a locomotive
            // choosing its next path is never invisible to isRunning()
            this.locomotiveThreads.incrementAndGet();

            try
            {
            while(running)
            {                
                // A railway made invalid or retired refuses every dispatch
                if (!this.isValid() || !this.isCurrentLayout())
                {
                    this.endTheRun(this.isValid() ? "autolayout.infoRunEndedRetired" : "autolayout.infoRunEndedInvalid");
                    break;
                }
                // Nothing chosen or sent while the track power is off; once it is back, ask again whether the run goes.
                if (this.waitWhileThePowerIsOff()) continue;

                // The stops counted before the choice: a Yes landing after the running check still binds the journey.
                final int stopsAtChoice = this.stopsOrdered.get();

                List<Edge> path = this.pickPath(loc);

                // And still running once the choice is made: a stop meanwhile sends nothing.
                if (path != null && running)
                {
                    // Guarded: an escaping exception would kill this thread with its track held.
                    try
                    {
                        this.journeys.executePath(path, loc, speed, null, ALWAYS_REVERSE, stopsAtChoice);
                    }
                    catch (Throwable e)
                    {
                        this.control.log(e instanceof Exception ? (Exception) e : new Exception(e));
                    }
                }
                else if (this.getMinDelay() <= 0)
                {
                    // Boxed in, and no delay configured to throttle the retry (see NO_PATH_IDLE_MS)
                    loc.delay(NO_PATH_IDLE_MS);
                }

                // Not after a stop: it would only delay the thread exiting, which isRunning() waits for.
                if (running) loc.delay(this.getMinDelay() * 1000);

                // If another locomotive is falling behind, attempt to yield to it
                if (this.isAutoRunning() && this.maxLocInactiveSeconds > 0)
                {
                    Locomotive yieldLoc = this.checkForSlowerLoc(this.maxLocInactiveSeconds, loc);

                    // running re-checked here: after a stop no train is going to move.
                    if (yieldLoc != null && running)
                    {
                        yieldLoc.blockUntilMotion(YIELD_SECONDS);
                    }
                }                   
            }
            }
            finally
            {
                // In a finally, or a thread killed by anything leaves the layout running for ever.
                if (this.locomotiveThreads.decrementAndGet() == 0) announceRunFinished();
            }
        }).start();
    }
    
    /**
     * Returns the current location of the given locomotive
     */
    public Point getLocomotiveLocation(Locomotive loc)
    {
        for (Point start : this.points.values())
        {
            if (loc.equals(start.getCurrentLocomotive()))
            {
                return start;
            }
        }

        return null;
    }

    /**
     * Where a train's body is (MT-438): its last milestone, else the start of the path it holds, else the Point
     * holding it.  getLocomotiveLocation answers "which Point holds it", and during a run a locked path holds several.
     * Null when nothing holds it.
     */
    public Point whereTheTrainIs(Locomotive loc)
    {
        Point reached = this.standingTrains.lastMilestone(loc);

        if (reached != null) return reached;

        // Then the start of the road it holds: a train that has locked its path has reported nothing yet.
        List<Edge> given = this.layoutExplanations.pathHeldBy(loc);

        if (given != null && !given.isEmpty() && given.get(0).getStart() != null) return given.get(0).getStart();

        return this.getLocomotiveLocation(loc);
    }

    /** A clear path for the locomotive by the path preference, or null. */
    public List<Edge> pickPath(Locomotive loc)
    {
        if (loc.isAutonomyPaused()) return null;
        List<Point> ends = new LinkedList<>(this.points.values());
        Collections.shuffle(ends);

        // Then by priority, with a stable sort, so the shuffle survives within a band; nothing may reorder `ends`
        // after.
        Collections.sort(ends, (Point p1, Point p2) ->
        {
            // Equal, always, for the rule that ignores priority (OB-156), so the shuffle survives untouched.
            if (this.pathPreference == PathPreference.RANDOM_ANY_STATION) return 0;

            if (p1.getPriority() == p2.getPriority())
            {
                return 0;
            }

            return p2.getPriority() < p1.getPriority() ? -1 : 1;
        });

        for (Point standing : this.points.values())
        {
            if (loc.equals(standing.getCurrentLocomotive()) 
                    && standing.isActive() && standing.isDestination()
            )
            {
                Point start = journeys.setsOffFrom(standing, loc);
                // The best route so far within one band of station priority: priority still wins between bands.
                List<Edge> best = null;
                RouteSearch.OnePass pass = routeSearch.new OnePass(loc);
                int bestCost = Integer.MAX_VALUE;
                Integer band = null;

                for (Point end : ends)
                {
                    // The band gate: a band is settled before the next, so priority is absolute (not for
                    // BALANCED_PRIORITY).
                    if (this.pathPreference != PathPreference.BALANCED_PRIORITY
                        && best != null && band != null && !band.equals(end.getPriority()))
                    {
                        return best;
                    }

                    band = end.getPriority();

                    // Filtering at selection, never refusing at execution: reversing stations are parking, chosen only
                    // by hand (a fence in isPathClear would also refuse Return Home); a terminus only for a train that
                    // can leave it at its length.  getBlockLocomotive, not isOccupied: a sibling copy is the same
                    // track.
                    if (!end.equals(start) && end.getBlockLocomotive() == null
                            && layoutExplanations.autonomyMayEndAt(end, loc)
                            && !end.excludes(loc))
                    {
                        try 
                        {
                            List<Edge> path;
                            List<List<Edge>> seenPaths = new LinkedList<>();

                            do
                            {
                                path = this.bfs(start, end, seenPaths);

                                if (path != null)
                                {
                                    if (!routeSearch.reversesAlongTheWay(path)
                                        && routeSearch.isPathClear(path, loc, false, false, false, pass))
                                    {
                                        // Random rules take whatever works at once; ranked rules weigh every one.
                                        if (this.pathPreference == PathPreference.RANDOM
                                            || this.pathPreference == PathPreference.RANDOM_ANY_STATION)
                                        {
                                            return path;
                                        }

                                        int cost = routeSearch.costOf(path);

                                        if (cost < bestCost)
                                        {
                                            bestCost = cost;
                                            best = path;
                                        }
                                    }

                                    // Recorded taken or refused, or bfs hands back the same route for ever.
                                    seenPaths.add(path);
                                }
                            } while (path != null);
                        }
                        catch (Exception e)
                        {
                            // Not silent: the "no free paths" message that follows would hide a failure.
                            this.control.logf("autolayout.errorPathSelectionFailed", loc.getName());
                            this.control.log(e);
                        }
                    }
                }

                // The last band, which has no successor to close it
                if (best != null) return best;

                break;
            }
        }

        this.control.logf(
            "autolayout.infoLocomotiveNoFreePaths",
            loc.getName()
        );          
        // Throttles the retry while running; after a stop it would only delay the thread's exit.
        if (running) loc.delay(minDelay, maxDelay);

        return null;
    }
    
    /**
     * Why this locomotive cannot leave at all, or null when it can.
     *
     * The reasons that have nothing to do with a particular destination (paused, off the graph, facing a way trains
     * may not arrive, not a station, switched off, no choosable station reachable: OB-299).
     *
     * @param loc the locomotive
     * @return the reason, ready to show, or null when the train is free to be given a route
     */
    public String explainCannotStart(Locomotive loc)
    {
        return layoutExplanations.explainCannotStart(loc);
    }

    /** The reasons and the grouping, taken together under this Layout's monitor, so they come from one state. */
    synchronized public Destinations explainDestinationsGrouped(Locomotive loc)
    {
        java.util.Map<String, List<Edge>> routes = new java.util.HashMap<>();

        Destinations out = new Destinations(layoutExplanations.explainDestinations(loc, false, routes),
            destinationsBarredFromAutonomy(loc));

        out.routes.putAll(routes);

        return out;
    }

    /** The same, for either tier (MT-434): by hand, no barred group.  Synchronized on this Layout. */
    synchronized public Destinations explainDestinationsGrouped(Locomotive loc, boolean byHand)
    {
        if (!byHand) return explainDestinationsGrouped(loc);

        java.util.Map<String, List<Edge>> routes = new java.util.HashMap<>();

        Destinations out = new Destinations(layoutExplanations.explainDestinations(loc, true, routes),
            new java.util.LinkedHashSet<String>());

        out.routes.putAll(routes);

        return out;
    }

    /** Why each station is unavailable, and which of them autonomy would never choose anyway, taken together. */
    public static class Destinations
    {
        private final java.util.Map<String, String> reasons;
        private final java.util.Set<String> barred;

        Destinations(java.util.Map<String, String> reasons, java.util.Set<String> barred)
        {
            this.reasons = reasons;
            this.barred = barred;
        }

        /**
         * @return point name to the reason it is unavailable, null where it is available
         */
        public java.util.Map<String, String> getReasons()
        {
            return reasons;
        }

        /**
         * @return the point names autonomy will never choose, whatever is happening on the railway
         */
        public java.util.Set<String> getBarred()
        {
            return barred;
        }

        /**
         * Files one point's reason under the station it is a copy of.  A station reachable by any copy is in `canGo`
         * and neither group; else it is choosable if any copy is, and barred only while none is.
         */
        public void fileUnderStation(String point, String station, java.util.Set<String> canGo,
            java.util.Map<String, String> choosable, java.util.Map<String, String> neverChosen)
        {
            if (reasons.get(point) == null)
            {
                canGo.add(station);
                choosable.remove(station);
                neverChosen.remove(station);
            }
            else if (canGo.contains(station))
            {
                return;
            }
            else if (barred.contains(point))
            {
                if (!choosable.containsKey(station) && !neverChosen.containsKey(station))
                {
                    neverChosen.put(station, reasons.get(point));
                }
            }
            else
            {
                neverChosen.remove(station);

                if (!choosable.containsKey(station)) choosable.put(station, reasons.get(point));
            }
        }

        /**
         * @return point name to the route the train would take there, for each point it may go to
         */
        public java.util.Map<String, List<Edge>> getRoutes()
        {
            return routes;
        }

        private final java.util.Map<String, List<Edge>> routes = new java.util.HashMap<>();
    }

    /**
     * Whether autonomy could ever choose this square as a destination: the standing bars only (inactive, reversing, not
     * an auto destination), through barredFromAutonomy.  Asked with no locomotive.  Synchronized on this Layout.
     */
    synchronized public boolean isChoosableByAutonomy(Point end)
    {
        return end != null && layoutExplanations.barredFromAutonomy(end, null) == null;
    }

    /**
     * Whether an operator should be offered this station for this train at all: all but a switched-off square (Adam:
     * "make the inactive stations disappear from the track diagram menu") and one that excludes this locomotive.  A
     * terminus is offered.  Synchronized on this Layout.
     */
    synchronized public boolean isOfferableToOperator(Point end, Locomotive loc)
    {
        return layoutExplanations.whyNotOfferedToOperator(end, loc) == null;
    }

    /**
     * Of the points explainDestinations reports on, the ones autonomy will never choose, by name (FR-017).  Empty,
     * never null.  Synchronized on this Layout.
     */
    synchronized public java.util.Set<String> destinationsBarredFromAutonomy(Locomotive loc)
    {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();

        if (loc == null) return out;

        Point start = this.getLocomotiveLocation(loc);

        if (start == null) return out;

        for (Point end : this.points.values())
        {
            // The same skips explainDestinations makes.
            if (!end.isDestination() || end.equals(start)) continue;

            if (start.getBlock() != null && start.getBlock().equals(end.getBlock())) continue;

            if (layoutExplanations.barredFromAutonomy(end, loc) != null) out.add(end.getName());
        }

        return out;
    }

    /**
     * Every station this locomotive might be sent to, and why each one is or is not available: the answer to "I pressed
     * start and nothing happened".  It asks pickPath's and isPathClear's questions in the same order, so it never
     * disagrees with the running layout.  Non-stations are left out.
     *
     * @param loc the locomotive
     * @return station name to reason, in priority order, with a null value where the train could go
     */
    synchronized public java.util.Map<String, String> explainDestinations(Locomotive loc)
    {
        return explainDestinations(loc, false);
    }

    /**
     * The same reasons, for a train a person sends rather than one autonomy picks (MT-434): autonomy's standing bars
     * are skipped.  Synchronized on this Layout.  A station's reason is null where the train may go.
     */
    synchronized public java.util.Map<String, String> explainDestinations(Locomotive loc, boolean byHand)
    {
        return layoutExplanations.explainDestinations(loc, byHand, null);
    }

    /** Whether a train holds a path, under way on it or still claiming it. */
    public boolean holdsAPath(Locomotive loc)
    {
        List<Edge> path = loc == null ? null : this.layoutExplanations.pathHeldBy(loc);

        return path != null && !path.isEmpty();
    }

    /**
     * Debugs a connection between two points.  Output value will be null for valid paths
     * @throws Exception 
     */
    public Map<List<Edge>, String> debugPath(Locomotive loc, Point start, Point end) throws Exception
    {
        Map<List<Edge>, String> output = new HashMap<>();
        
        List<Edge> path;
        List<List<Edge>> seenPaths = new LinkedList<>();

        // Get all possible paths
        do 
        {
            path = this.bfs(start, end, seenPaths);

            if (path != null)
            {
                seenPaths.add(path);
            }

        } while (path != null);
        
        for (List<Edge> p : seenPaths)
        {
            try
            {
                boolean result = this.isPathClear(p, loc, false);

                if (!result)
                {
                    output.put(p, lastError != null ? lastError : "");
                }
                else
                {
                    output.put(p, null);
                }
            }
            catch (Exception e)
            {
                output.put(p, e.getMessage());
            }
        }
        
        return output;
    }
    
    /**
     * Returns all possible paths for a given locomotive
     * @param uniqueDest - do we want to return multiple possible paths for the same start and end?
     */
    synchronized public List<List<Edge>> getPossiblePaths(Locomotive loc, boolean uniqueDest)
    {
        return routeSearch.getPossiblePaths(loc, uniqueDest, false);
    }

    /**
     * The same, as a leg of Return Home would find them, for `HomeStaging.auditAgainstRuntime` (FR-111): asked as one,
     * never by marking the train in `returningHome`, which a leg's own mark shares.
     */
    synchronized List<List<Edge>> getPossiblePathsGoingHome(Locomotive loc, boolean uniqueDest)
    {
        return routeSearch.getPossiblePaths(loc, uniqueDest, true);
    }

    /**
     * Marks all paths in the timetable as untraversed
     */
    public void resetTimetable()
    {
        for (int i = 0; i < this.timetable.size(); i++)
        {
            this.timetable.get(i).setExecutionTime(0);
        }
    }
    
    /**
     * Returns the index of the first unfinished path in the timetable, or -1 if every entry has finished.
     *
     * -1, not 0: entries finish out of order on their own threads, and the caller wipes every completion timestamp
     * when nothing is unfinished.
     * @return the index of the first unfinished entry, or -1 if there is none
     */
    public int getUnfinishedTimetablePathIndex()
    {
        for (int i = 0; i < this.timetable.size(); i++)
        {
            if (this.timetable.get(i).getExecutionTime() == 0)
            {
                return i;
            }
        }

        return -1;
    }
    
    /**
     * The timetable as it stands right now, for readers that only look at it.
     *
     * A copy taken under the monitor, for readers that want one consistent list.
     */
    synchronized public List<TimetablePath> getTimetableSnapshot()
    {
        return Collections.unmodifiableList(new ArrayList<>(this.timetable));
    }

    /**
     * Fetches the starting station for a given locomotive.  Not synchronized: the timetable is a copy-on-write list of
     * entries whose train and start never change, so the event thread reads this while a search holds the monitor
     * (OB-570).
     */
    public Point getTimetableStartingPoint(Locomotive l)
    {
        if (l != null)
        {
            for (TimetablePath ttp : this.timetable)
            {
                // Its first entry the railway can run - one through a page left out of autonomy starts nowhere on it
                if (l.equals(ttp.getLoc()) && ttp.isRunnable())
                {
                    return ttp.getStart();
                }
            }
        }
        
        return null;
    }
    
    /**
     * Checks whether the timetable has any unfinished paths
     */
    private boolean timetableHasUnfinishedPaths()
    {
        // >= 0, matching the -1 sentinel: any non-negative index names a real unfinished entry
        return getUnfinishedTimetablePathIndex() >= 0;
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
            this.pauseUnlessStopped(this.pacedWaitMillis());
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

        Point mustStopAt = ttp.isReturnHome() ? null : routeSearch.stopOnlyStationRunThrough(ttp.getPath());

        return mustStopAt == null ? null : RouteSearch.whyNotThroughStopOnly(mustStopAt);
    }

    /** The entries a run started now sends, by index: those not yet run (all once each has), up to where it stops. */
    private boolean[] entriesTheRunSends()
    {
        boolean[] sends = new boolean[this.timetable.size()];
        boolean fresh = !this.timetableHasUnfinishedPaths();
        for (int i = 0; i < sends.length; i++)
        {
            sends[i] = fresh || !this.timetable.get(i).isExecuted();
            if (sends[i] && whyEntryCannotRun(this.timetable.get(i)) != null) break;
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
            TimetablePath ttp = this.timetable.get(i);
            if (!sends[i] || seen.contains(ttp.getLoc()) || whyEntryCannotRun(ttp) != null) continue;

            // Its start copy, or another copy of that square facing the same way (the entry may name the turning one)
            if (journeys.pathFromWhereItStands(ttp.getPath(), ttp.getLoc()) == null) return ttp;

            seen.add(ttp.getLoc());
        }

        return null;
    }

    /**
     * Executes the paths in the timetable.
     *
     * Blocks until every train has arrived, not merely until the last one has set off.
     *
     * @return false if a move was abandoned because its path would not clear.  Reachable in BOTH
     *         modes: sequential gives up after a few attempts, parallel after TIMETABLE_STUCK_MS of
     *         being refused, or where a run holds the railway.  A graceful stop is not an abandonment and returns true,
     *         as does a refusal while Return Home plans.
     */
    public boolean executeTimetable()
    {
        return executeTimetable(this.stopsOrdered.get(), this.gracefulStops.get());
    }

    /** The same, with the stops counted where the run was chosen (the 3.1.4 form, kept for callers built against it). */
    public boolean executeTimetable(int stopsAtChoice)
    {
        return executeTimetable(stopsAtChoice, this.gracefulStops.get());
    }

    /**
     * The same, with the stops and Graceful Stops counted where the run was chosen: either since starts nothing.
     */
    public boolean executeTimetable(int stopsAtChoice, int gracefulAtChoice)
    {
        return this.executeTimetable(stopsAtChoice, gracefulAtChoice, 0);
    }
    /** The same, on the door's claim numbered by claimTheRun, or 0 to claim here. */
    public boolean executeTimetable(int stopsAtChoice, int gracefulAtChoice, int claim)
    {
        if (!this.takeTheClaim(claim)) return !this.isRunning();

        // The flag is set here rather than inside, so that nothing thrown from the run can leave it
        // set - which would silently disable timetable capture for the rest of the session.
        this.timetableExecuting = true;

        try
        {
            return executeTimetableInternal(stopsAtChoice, gracefulAtChoice);
        }
        finally
        {
            this.timetableExecuting = false;
        }
    }

    private boolean executeTimetableInternal(int stopsAtChoice, int gracefulAtChoice)
    {
        // With no entry no thread would give the claim back.
        if (this.timetable.isEmpty())
        {
            this.stopLocomotives();
            this.control.logf("autolayout.infoTimetableExecutionFinished");
            return true;
        }

        this.timetableStoppedBecause = null;

        // Not after a stop since the run was chosen: the counts are asked under stopLock, so no stop falls between.
        synchronized (this.stopLock)
        {
            if (this.stopsOrdered.get() != stopsAtChoice || this.gracefulStops.get() != gracefulAtChoice)
            {
                this.stopLocomotives();

                return true;
            }
        }

        // No signal sweep: see runLocomotives.
        
        // Written from an entry's own thread, read here once they have all finished
        final AtomicBoolean abandoned = new AtomicBoolean(false);

        // Capture start time
        long startTime = System.currentTimeMillis();

        // Reset all timestamps in the timetable
        if (!this.timetableHasUnfinishedPaths())
        {
            // this.control.log("Starting fresh timetable execution.");
            
            for (TimetablePath ttp : this.timetable)
            {
                ttp.setExecutionTime(0);
            }
        }
        
        // Resume after a graceful stop; clamped, since the index is -1 when nothing is unfinished.
        int startIndex = Math.max(0, getUnfinishedTimetablePathIndex());

        // Decided once here, since an entry listed twice is stamped by its first run; the last one sent ends the run.  On
        // the run's own copy, as a deleted train's entries leave the live list (FR-335).
        final boolean[] sends;
        final List<TimetablePath> entries;
        synchronized (this)
        {
            sends = entriesTheRunSends();
            entries = new ArrayList<>(this.timetable);
        }
        int last = sends.length - 1;
        while (!sends[last]) last--;
        final int lastToRun = last;
        final Runnable finish = () ->
        {
            synchronized (this.activeLocomotives)
            {
                this.stopLocomotives();
            }
            this.control.logf("autolayout.infoTimetableExecutionFinished");
        };
        TimetablePath previous = null;
            
        this.control.logf(
            "autolayout.infoExecutionStartedFromIndex",
            startIndex + 1
        );        
        
        // The loop is counted while it dispatches, as each entry is (see timetableEntries).
        this.timetableEntries.incrementAndGet();

      try
      {
        for (int i = startIndex; i < entries.size(); i++)
        {
            TimetablePath ttp = entries.get(i);
            if (!sends[i]) continue;
            final int index = i;

            // Until a graceful stop, or until this Layout is retired: nothing can stop a retired Layout after a reload.
            while (this.running && this.isCurrentLayout())
            {
                // No entry started while the track power is off; the run waits, then asks again.
                if (this.waitWhileThePowerIsOff()) continue;

                if (previous != null && (System.currentTimeMillis() - startTime) < ttp.getSecondsToNext())
                {
                    this.control.logf(
                        "autolayout.infoWaitingForNextTimetableEntry",
                        (ttp.getSecondsToNext() - (System.currentTimeMillis() - startTime)) / 1000
                    );
                }
                else if (previous != null && !previous.isExecuted())
                {
                    this.control.logf(
                        "autolayout.infoWaitingForPreviousRouteToStart"
                    );
                }
                else if (previous != null && this.timetableSequential
                    && this.activeLocomotives.containsKey(previous.getLoc()))
                {
                    // Sequential mode waits for the train ahead to ARRIVE, not merely to set off
                    this.control.logf(
                        "autolayout.infoWaitingForPreviousRouteToFinish"
                    );
                }
                else if (!this.timetable.contains(ttp))
                {
                    // Its train was deleted: skipped, and said as a saved entry naming a missing train is.
                    this.control.logf("autolayout.warnTimetableEntry",
                        I18n.f("autolayout.errorLocomotiveDoesNotExist", ttp.getLoc().getName()));
                    if (index == lastToRun) finish.run();
                    break;
                }
                else if (whyEntryCannotRun(ttp) != null)
                {
                    // A path through a point the railway does not have stops the run, and says why (Adam: "stop the
                    // timetable run upon encountering an invalid path, and let the user know").
                    this.control.logf("autolayout.errorTimetableEntryNotRun", ttp.toString(), whyEntryCannotRun(ttp));

                    this.timetableStoppedBecause = whyEntryCannotRun(ttp);

                    abandoned.set(true);

                    synchronized (this.activeLocomotives)
                    {
                        this.stopLocomotives();
                    }

                    break;
                }
                else
                {
                    this.control.logf(
                        "autolayout.infoStartingTimetableRoute",
                        ttp.toString()
                    );
                    startTime = System.currentTimeMillis();

                    // Counted before it starts, until it leaves (see timetableEntries).
                    this.timetableEntries.incrementAndGet();

                    new Thread(() ->
                    {
                      try
                      {
                        try
                        {
                            int attempts = 0;

                            // When this entry first refused, so a parallel run can give up on time
                            long refusingSince = 0;

                            // The power's and the connection's epochs as this attempt began; see below.
                            int powerAtAttempt = this.control.getPowerEpoch();
                            int replacementsAtAttempt = this.control.getReplacementEpoch();

                            while (this.running && !this.journeys.executePath(ttp.getPath(), ttp.getLoc(),
                                ttp.getLoc().getPreferredSpeed(), ttp, journeys.playedBack(ttp), stopsAtChoice))
                            {
                                // A bad speed is not a busy track: skip this locomotive and say so, as runLocomotives
                                // does.
                                if (ttp.getLoc().getPreferredSpeed() < 1
                                    || ttp.getLoc().getPreferredSpeed() > 100)
                                {
                                    this.control.logf("autolayout.errorFailedToRunLocomotive",
                                        ttp.getLoc().getName());

                                    // Stamped, or the next entry would wait forever on "the previous route has not
                                    // started yet".
                                    ttp.setExecutionTime(System.currentTimeMillis());

                                    break;
                                }

                                // An attempt the power cut, or a connection being replaced held (FR-186), is no
                                // refusal, nor the start of a parallel run's clock.
                                boolean cut = this.control.getPowerEpoch() != powerAtAttempt || !this.control.getPowerState()
                                    || this.control.isReplacingConnection()
                                    || this.control.getReplacementEpoch() != replacementsAtAttempt;

                                if (!cut)
                                {
                                    attempts++;

                                    if (refusingSince == 0) refusingSince = System.currentTimeMillis();
                                }

                                // A parallel timetable gives up on time, a sequential one on attempts: the pause
                                // between attempts follows the user's delay settings, so attempts would bound different
                                // waits.
                                boolean stuck = !cut && (this.timetableSequential
                                    ? attempts >= STAGING_MAX_ATTEMPTS
                                    : System.currentTimeMillis() - refusingSince >= TIMETABLE_STUCK_MS);

                                if (stuck)
                                {
                                    // Nothing will free the path: stop and say so rather than spin.
                                    this.control.logf(
                                        this.timetableSequential
                                            ? "autolayout.errorReturnToHomeEntryStuck"
                                            : "autolayout.errorTimetableEntryStuck",
                                        ttp.toString()
                                    );

                                    // Recorded so the caller can say so, rather than the operator
                                    // having to notice a log line and work out that the run ended early
                                    abandoned.set(true);

                                    synchronized (this.activeLocomotives)
                                    {
                                        this.stopLocomotives();
                                    }

                                    break;
                                }

                                this.control.logf(
                                    "autolayout.infoTimetableEntryNotYetExecutable",
                                    ttp.toString()
                                );

                                // A pause any stop cuts short.  A sequential run is paced on its own, as the delay
                                // settings may be zero.
                                try
                                {
                                    this.pauseUnlessStopped(this.timetableSequential ? STAGING_RETRY_PAUSE
                                        : this.pacedWaitMillis());
                                }
                                catch (InterruptedException ie)
                                {
                                    Thread.currentThread().interrupt();
                                    break;
                                }

                                // Nor tried again with the power off; that wait is not refusing, so the giving-up clock
                                // restarts.
                                if (this.waitWhileThePowerIsOff()) refusingSince = 0;

                                powerAtAttempt = this.control.getPowerEpoch();
                                replacementsAtAttempt = this.control.getReplacementEpoch();
                            }

                            this.control.logf("autolayout.infoTimetablePathFinished");
                        }
                        // Throwable: an Error escaping here would skip the block below that clears `running`.
                        catch (Throwable e)
                        {
                            this.control.logf(
                                "autolayout.errorTimetableExecutionFailed",
                                e.toString()
                            );

                            // Abandoned (OB-072), set before the trains are stopped, so the return never reports a
                            // normal finish.
                            abandoned.set(true);

                            // Stop execution
                            synchronized (this.activeLocomotives)
                            {
                                this.stopLocomotives();
                            }

                            control.log(e instanceof Exception ? (Exception) e : new Exception(e));
                        }

                        // When we are done, exit in this thread to avoid disrupting the final path
                        if (index == lastToRun) finish.run();
                      }
                      finally
                      {
                        this.timetableEntries.decrementAndGet();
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
        this.timetableEntries.decrementAndGet();
      }

        // Wait for every train to finish before returning, since callers re-enable their buttons on return.
        // isCurrentLayout too: a fence-abandoned path leaves its entry on a retired Layout on purpose.
        while (this.isRunning() && this.isCurrentLayout())
        {
            try
            {
                Thread.sleep(COMPLETION_POLL);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                break;
            }
        }

        // Now the railway is idle, so say so: a turn recorded on a Return Home arrival would otherwise never be
        // reconciled into the setup.  Not gated on `abandoned`: a run that gave up part way still moved trains.
        announceRunFinished();

        return !abandoned.get();
    }
    
    /**
     * If targetS88 is the nextS88 for the given locomotive, this method will wait until it isn't
     */
    public void waitForS88Reached(Locomotive l, String targetS88)
    {
        if (l == null) return;

        boolean interrupted = false;

        while (this.locomotivePendingS88.get(l) != null && this.locomotivePendingS88.get(l).equals(targetS88))
        {
            synchronized (pendingS88Monitor)
            {
                while (this.locomotivePendingS88.get(l) != null && this.locomotivePendingS88.get(l).equals(targetS88))
                {
                    try
                    {
                        pendingS88Monitor.wait();
                    }
                    catch (InterruptedException ex)
                    {
                        // Remembered, not re-armed: re-arming makes the next wait() throw at once and spin.
                        interrupted = true;
                    }
                }
            }
        }

        // Put back so that whoever interrupted this thread still gets their answer
        if (interrupted) Thread.currentThread().interrupt();
    }
    
    /**
     * Updates the pending S88 state so we can track what s88 each locomotive is waiting for
     */
    void updatePendingS88(Locomotive loc, String s88)
    {
        // On pendingS88Monitor rather than on the layout - see the field
        synchronized (pendingS88Monitor)
        {
            if (s88 == null)
            {
                this.locomotivePendingS88.remove(loc);
            }
            else
            {
                this.locomotivePendingS88.put(loc, s88);
            }

            pendingS88Monitor.notifyAll();
        }
    }
    
    /**
     * Asked before a train is turned around at a point it may reverse at.  Intent cannot be inferred (Adam: "in manual
     * mode, the system has no way of knowing that the intention is to reverse into a berth on the next turn."), so the
     * caller decides: autonomy always says yes, a hand-driven send asks the operator.
     */
    public interface ReversalPolicy
    {
        /** Whether to turn the train round at the point it has just reached. */
        boolean shouldReverse(Locomotive loc, Point at);

        /**
         * Whether this point is one the operator has a say over at all.
         *
         * It must be cheap, silent and independent of the answer: it runs at every point on every path, and
         * shouldReverseAt reads it to tell a compulsory turn from a choice.  shouldReverse may be called while the
         * train is moving, so it must not block.  The default answers `at.isReversing()`, which is also true at every
         * copy of a compulsory turn, so a real door must override it (mayTurnTiles() records the optional squares).
         *
         * @return whether the operator has a say about turning here
         */
        default boolean asksAbout(Point at)
        {
            return at != null && at.isReversing();
        }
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
     * The edges a running train has already given back behind it under non-atomic routes (none under atomic routes),
     * for the diagram (FR-106).  A copy, taken without the monitor: the diagram's worker must not wait on a dispatch.
     * Never null.
     */
    public Set<Edge> releasedBehind(Locomotive loc)
    {
        Set<Edge> given = loc == null ? null : this.releasedEarly.get(loc);

        return given == null ? java.util.Collections.<Edge>emptySet() : new java.util.HashSet<>(given);
    }

    /**
     * The track behind every standing train, which nothing else may run over.
     *
     * Adam: **"if a train protrudes far behind where it is standing, those edges it reaches need to be considered
     * blocked."**
     *
     * Edges, not points (Adam: "because the points are technically unoccupied.  But the blocked edges should prevent
     * routing to the covered points.").
     *
     * Derived, never stored, so it corrects itself the moment a train moves.
     *
     * It stops early on purpose (Adam's rulings): at a fork entered from the split side ("just end locking at the
     * switch and call it a day."), and at an unmeasured segment ("Only segments with a positive length are
     * determinate.").
     *
     * @return every covered edge, with the locomotive whose tail covers it
     */
    synchronized public Map<Edge, Locomotive> edgesCoveredByStandingTrains()
    {
        Map<Edge, Locomotive> covered = new LinkedHashMap<>();

        standingTrains.walkStandingTrains(covered, new LinkedHashMap<String, Locomotive>());

        return covered;
    }

    /**
     * Each standing train's covered edges and claimed places, walked one train at a time: the combined maps keep one
     * train per place, so a question about every train on a place (Return Home's) reads these.  Synchronized.
     *
     * @return for each standing train, its covered edges (index 0) and its claimed places (index 1)
     */
    synchronized public Map<Locomotive, Object[]> tailsOfEachStandingTrain()
    {
        Map<Locomotive, Object[]> out = new LinkedHashMap<>();

        for (Point standing : this.points.values())
        {
            final Locomotive train = standing.getCurrentLocomotive();

            if (train == null || out.containsKey(train)) continue;

            Map<Edge, Locomotive> covered = new LinkedHashMap<>();
            Map<String, Locomotive> places = new LinkedHashMap<>();

            standingTrains.walkStandingTrains(covered, places, other -> other.equals(train));

            if (!covered.isEmpty() || !places.isEmpty()) out.put(train, new Object[] {covered, places});
        }

        return out;
    }

    /**
     * The same walk, answered in places rather than whole edges (OB-207), so a short train at the far end of a long
     * edge does not foul all of it.  Empty for edges the build did not describe in places.  Synchronized on this
     * Layout.
     */
    synchronized public Map<String, Locomotive> placesCoveredByStandingTrains()
    {
        Map<String, Locomotive> places = new LinkedHashMap<>();

        standingTrains.walkStandingTrains(new LinkedHashMap<Edge, Locomotive>(), places);

        return places;
    }

    /**
     * The edges a train would cover standing at the end of this road, having driven it (OB-228): what the Return Home
     * planner asks of a train its plan has moved.  Synchronized on this Layout.
     */
    synchronized public Map<Edge, Locomotive> edgesATailWouldCover(Point standing, Locomotive loc, List<Edge> road)
    {
        Map<Edge, Locomotive> covered = new LinkedHashMap<>();

        standingTrains.tailAlong(standing, loc, road, covered, new LinkedHashMap<String, Locomotive>());

        return covered;
    }

    /** The same, in places - see `placesCoveredByStandingTrains`. */
    synchronized public Map<String, Locomotive> placesATailWouldCover(Point standing, Locomotive loc, List<Edge> road)
    {
        Map<String, Locomotive> places = new LinkedHashMap<>();

        standingTrains.tailAlong(standing, loc, road, new LinkedHashMap<Edge, Locomotive>(), places);

        return places;
    }

    /**
     * Which compass side of `from` the point `to` lies on: the sign of the larger coordinate difference, a tie to the
     * horizontal.  Null when either point has no coordinates.
     *
     * @param from the point being stood on
     * @param to a neighbor
     * @return "N", "S", "E", "W", or null
     */
    public String sideTowards(Point from, Point to)
    {
        if (from == null || to == null) return null;

        int dx = to.getX() - from.getX();
        int dy = to.getY() - from.getY();

        if (dx == 0 && dy == 0) return null;

        if (Math.abs(dx) >= Math.abs(dy)) return dx > 0 ? "E" : "W";

        // Y grows downwards on the diagram, so a larger y is south.
        return dy > 0 ? "S" : "N";
    }
    /**
     * What autonomy uses: the four-argument executePath, taken by autonomy's own loop and by the timetable.  A new
     * caller inherits it by writing four arguments, so choose it deliberately.
     */
    public static final ReversalPolicy ALWAYS_REVERSE = (loc, at) -> true;

    /**
     * Locks a path and runs the locomotive from the start to the end, turning it wherever the flags say; `ttp` is
     * null when not running a timetable route.  Returns whether the train got there, and true when a program deleted it
     * before it set off.
     */
    public boolean executePath(List<Edge> path, Locomotive loc, int speed, TimetablePath ttp)
    {
        return journeys.executePath(path, loc, speed, ttp, ALWAYS_REVERSE);
    }

    /**
     * Takes off the graph whatever an edit to this locomotive has made conflict with it: the train itself where it
     * stands, and every standing multi-unit that drives it.  The head is never asked whether it is compatible with its
     * own member (MT-149).
     */
    public void sanitizeMultiUnits(Locomotive l)
    {
        if (l == null) return;

        if (this.getLocomotiveLocation(l) != null) clearMultiUnitConflictsWith(l);

        // Every standing multi-unit that drives it - a consist linked here, or one the Central Station holds.
        List<Locomotive> heads = new ArrayList<>();

        for (Point p : this.getPoints())
        {
            Locomotive head = p.getCurrentLocomotive();

            if (head != null && !head.equals(l) && !heads.contains(head)
                && (head.isLinkedTo(l) || head.getModelMultiUnitLocomotives().contains(l)))
            {
                heads.add(head);
            }
        }

        for (Locomotive head : heads)
        {
            if (this.getLocomotiveLocation(head) != null) clearMultiUnitConflictsWith(head);
        }
    }

    /**
     * Takes off the graph every train that cannot stand on it with this one: a member of its consist, or one with an
     * equivalent address.
     */
    void clearMultiUnitConflictsWith(Locomotive l)
    {
        if (l != null)
        {
            for (Point p : this.getPoints())
            {
                // Never the locomotive asked about (MT-149): compared with itself it reads as incompatible.
                if (l.equals(p.getCurrentLocomotive())) continue;

                if (
                    // Is the locomotive present in any active multi-unit?
                    p.getCurrentLocomotive() != null && !p.getCurrentLocomotive().isSimultaneousMultiUnitCompatible(l)
                    // Or are we linked to the current locomotive?
                    || p.getCurrentLocomotive() != null && !l.isSimultaneousMultiUnitCompatible(p.getCurrentLocomotive())
                )
                {
                    // Through the bundles, like the other warnings in this class.
                    this.control.logf("autolayout.warnRemovedConflictingLocomotive",
                        p.getCurrentLocomotive().getName(), p.getName(), l.getName());
                    p.setLocomotive(null);
                }          
            }
        }
    }
    
    /**
     * Requests to move a locomotive to a new station.  Called from the UI.
     * @param purge if locomotive is null, do we also permanently remove it from the list to run?
     */
    synchronized public boolean moveLocomotive(String locomotive, String targetPoint, boolean purge)
    {
        return moveLocomotive(locomotive, targetPoint, purge, false);
    }

    /**
     * Moves a locomotive to a station, as moveLocomotive(String, String, boolean) does, and with evenOntoABarredCopy
     * also onto a barred copy of a station square, so a rebuild can put a turned train back.  Synchronized on this
     * Layout.  Returns whether it was placed.
     */
    synchronized public boolean moveLocomotive(String locomotive, String targetPoint, boolean purge,
        boolean evenOntoABarredCopy)
    {
        return moveLocomotive(locomotive, targetPoint, purge, evenOntoABarredCopy, false);
    }

    /**
     * The same, and, for putting trains back after a rebuild only, onto a copy that is no station at all
     * (`evenOntoANonStation`); autonomy then refuses to start it and says why.
     */
    synchronized public boolean moveLocomotive(String locomotive, String targetPoint, boolean purge,
        boolean evenOntoABarredCopy, boolean evenOntoANonStation)
    {
        boolean result = false;
        
        if (this.isRunning())
        {                
            this.control.logf(
                "autolayout.errorCannotEditWhileRunning"
            );
            return result;
        }
        
        if (locomotive != null && this.control.getLocByName(locomotive) != null)
        {
            Locomotive l = this.control.getLocByName(locomotive);
            
            // Add the locomotive to our list if needed
            if (!this.locomotivesToRun.contains(l))
            {
                this.locomotivesToRun.add(l);
            }

            // And a speed, if nobody has ever given it one (MT-233), as parseAuto does on load; only when the default
            // is usable.
            if (l.getPreferredSpeed() < 1 && this.defaultLocSpeed >= 1)
            {
                l.setPreferredSpeed(this.defaultLocSpeed);

                this.control.logf("autolayout.warnLocomotiveDefaultSpeedApplied",
                    l.getName(), this.defaultLocSpeed);
            }
            
            Point target = this.getPoint(targetPoint);

            if (target == null)
            {
                this.control.logf(
                    "autolayout.errorPointDoesNotExist",
                    targetPoint
                );
                return result;
            }

            // Can only place loc on a station, or put one back on a barred copy of one
            if (!target.isDestination() && !(evenOntoABarredCopy && journeys.isABarredCopyOfAStation(target)) && !evenOntoANonStation)
            {
                this.control.logf(
                    "autolayout.errorPointIsNotStation",
                    targetPoint
                );
                return result;
            }
            
            // Can only place reversible trains on a terminus
            /* if (!this.getPoint(targetPoint).isTerminus() && !this.reversibleLocs.contains(locomotive))
            {
                this.control.log(locomotive + " is not reversible, but " + targetPoint + " is a terminus station.");
                return result;
            }*/
            
            // Removing from elsewhere is setLocomotive's own job, and it clears every copy, not the first: a square is several Points.
            
            // Ensure no multi-unit conflicts, before the train is put down.
            this.clearMultiUnitConflictsWith(l);

            // Placing by hand displaces whoever was there, across the whole square: two trains on two copies of one
            // platform would share one piece of track.  Only here, not in setLocomotive, where it would collapse path
            // reservations.
            this.standingTrains.clearBlockExcept(target);

            // Set new location
            target.setLocomotive(l);

            // A locomotive placed by hand claims this station if it has no home and the station is
            // free of claims.  Placing an already-homed locomotive somewhere else does not re-home it.
            this.claimHome(l, target);

            // A hand placement supersedes a turn the window has not written yet: it is a newer answer about the train.
            this.reversedOnArrival.remove(locomotive);

            result = true;
        }
        
        if (locomotive == null && this.getPoint(targetPoint) != null)
        {
            if (purge && this.getPoint(targetPoint).getCurrentLocomotive() != null)
            {
                this.locomotivesToRun.remove(this.getPoint(targetPoint).getCurrentLocomotive());
            }
            
            // Set new location
            this.getPoint(targetPoint).setLocomotive(null);
             
            result = true;
        }
        
        if (result)
        {
            // Fire callbacks to repaint UI
            for (TriFunction<List<Edge>, Locomotive, Boolean, Void> callback : this.callbacks.values())
            {
                if (callback != null)
                {
                    fireCallback(callback, new LinkedList<>(this.getEdges()), locomotive == null ? null : this.control.getLocByName(locomotive), false);
                }
            }
        }
        
        return result; 
    }
    
    /**
     * Returns all edges in the graph
     *
     * Not synchronized and not a copy: a live view, read off-thread by the staging planner.  Taking this monitor on
     * the event thread would freeze the window behind a dispatch and deadlock against the UI monitor.
     */
    public Collection<Edge> getEdges()
    {
        return this.edges.values();   
    }
    
    /**
     * Returns all points in the graph
     *
     * Live and unsynchronized, as getEdges is.
     */
    public Collection<Point> getPoints()
    {
        return this.points.values();
    }

    /**
     * Tells whoever is watching that the last locomotive thread has gone.
     * Nothing reads isRunning() on a timer, so without this the buttons would stay grayed after a Stop.
     *
     * An empty edge list rather than null, because the registered callback walks it.
     */
    void announceRunFinished()
    {
        for (TriFunction<List<Edge>, Locomotive, Boolean, Void> callback : this.callbacks.values())
        {
            fireCallback(callback, new LinkedList<Edge>(), null, false);
        }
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
            this.control.log(e instanceof Exception ? (Exception) e : new Exception(e));
        }
    }

    /**
     * The copy of its destination a train will stand on, on its way or while its route is set (OB-314), or null for a
     * train holding no path: a train that will not turn is moved to the plain copy only on arrival.  Changes nothing.
     */
    public Point copyItWillStandOn(Locomotive loc)
    {
        List<Edge> path = loc == null ? null : this.layoutExplanations.pathHeldBy(loc);

        if (path == null || path.isEmpty()) return null;

        Point end = path.get(path.size() - 1).getEnd();

        java.util.Optional<ReversalPolicy> answer = this.runPolicies.get(loc);

        ReversalPolicy policy = answer == null ? null : answer.orElse(null);

        // Turned: the copy it will face on from, for a turn the operator answered; a plan's turned train stays put.
        if (journeys.turnsOnArrival(end, loc, policy))
        {
            if (policy == null || policy == ALWAYS_REVERSE) return end;

            Point onto = journeys.copyAfterTheTurn(end, standingTrains.entrySideOf(path.get(path.size() - 1), end));

            return onto != null ? onto : end;
        }

        Point plain = journeys.plainSiblingFor(end, path);

        return plain != null ? plain : end;
    }

    /**
     * Whether a locomotive holds a point only because its locked path runs through it, neither its start nor its
     * destination (OB-315, OB-316).  Includes a path still being locked: the reservation refreshes the signal first.
     */
    boolean onlyPassing(Locomotive loc, Point point)
    {
        // Through pathHeldBy, claims first, as every reader of one train's path.
        List<Edge> path = this.layoutExplanations.pathHeldBy(loc);

        if (path == null || path.isEmpty()) return false;

        if (point == path.get(0).getStart() || point == path.get(path.size() - 1).getEnd()) return false;

        for (Edge e : path)
        {
            if (e.getEnd() == point) return true;
        }

        return false;
    }

    /**
     * A lock per signal, so a protection refresh reads and commands as one step against a departure setting the
     * signal GREEN (OB-340).  Taken last: under it only the edges', the accessory database's, the accessory's,
     * Locomotive.accessoryMonitor and NetworkProxy's monitors; none is held while this is waited for.
     */
    final Map<Accessory, Object> signalLocks = new ConcurrentHashMap<>();

    /** The aspect each protecting signal was last commanded to show, by accessory: one signal, one aspect. */
    final java.util.Map<String, Boolean> signalAspects =
        new java.util.concurrent.ConcurrentHashMap<>();

    /** Each block's copies, kept by Point.setBlock and deletePoint, rebuilt by reindexBlocks; by identity (renames). */
    volatile Map<String, List<Point>> copiesByBlock = new ConcurrentHashMap<>();

    /**
     * Whether this point is somewhere autonomy may send a train at all: a destination, in service, one autonomy may
     * choose, and a plain copy rather than a turning one.
     *
     * The clauses shared by every site that chooses; per-locomotive ones stay at the call.  Occupancy and locking are
     * not included: canReachAnyDestination asks what the railway allows.
     *
     * @param end the point being considered
     * @return true when autonomy may end a journey there
     */
    public boolean isSendableDestination(Point end)
    {
        return end != null && end.isDestination() && end.isActive()
            && end.isAutoDestination() && !end.isReversing();
    }
    /**
     * Checks if the specified callback has been defined
     */
    public boolean hasCallback(String callbackName)
    {
        return this.callbacks.containsKey(callbackName);
    }
    
    /**
     * Returns the requested callback function
     */
    public TriFunction<List<Edge>, Locomotive, Boolean, Void> getCallback(String callbackName)
    {
        return this.callbacks.get(callbackName);
    }
    
    /**
     * Sets a new callback function for a given name
     */
    public void setCallback(String callbackName, TriFunction<List<Edge>, Locomotive, Boolean, Void> callback)
    {
        this.callbacks.put(callbackName, callback);
    }
    
    /**
     * Lambda with 3 arguments
     */
    @FunctionalInterface
    public interface TriFunction<T, U, V, R>
    {
        public R apply(T t, U u, V v);
    }
    
    public int getMinDelay()
    {
        return minDelay;
    }

    public void setMinDelay(int minDelay) throws Exception
    {
        if (minDelay > this.maxDelay || minDelay < 0)
        {
            throw new IllegalArgumentException(
                I18n.f("autolayout.errorMinDelayRange")
            );
        }
        
        this.minDelay = minDelay;
    }

    public int getMaxDelay()
    {
        return maxDelay;
    }

    public void setMaxDelay(int maxDelay) throws Exception
    {
        if (maxDelay < this.minDelay || maxDelay < 0)
        {
            throw new IllegalArgumentException(
                I18n.f("autolayout.errorMaxDelayRange")
            );
        }
        
        this.maxDelay = maxDelay;
    }

    public int getDefaultLocSpeed()
    {
        return defaultLocSpeed;
    }

    public void setDefaultLocSpeed(int defaultLocSpeed) throws Exception
    {
        if (defaultLocSpeed <= 0 || defaultLocSpeed > 100)
        {
            throw new IllegalArgumentException(
                I18n.f("autolayout.errorDefaultLocSpeedRange")
            );
        }
        
        this.defaultLocSpeed = defaultLocSpeed;
    }

    public boolean isTurnOffFunctionsOnArrival()
    {
        return turnOffFunctionsOnArrival;
    }

    public void setTurnOffFunctionsOnArrival(boolean turnOffFunctionsOnArrival)
    {
        this.turnOffFunctionsOnArrival = turnOffFunctionsOnArrival;
    }

    public boolean isTurnOnFunctionsOnDeparture()
    {
        return turnOnFunctionsOnDeparture;
    }

    public void setTurnOnFunctionsOnDeparture(boolean turnOnFunctionsOnDeparture)
    {
        this.turnOnFunctionsOnDeparture = turnOnFunctionsOnDeparture;
    }
     
    public boolean isAtomicRoutes()
    {
        return atomicRoutes;
    }

    /**
     * Turns the early release of passed track off (true: a route holds all its track until it finishes) or on.  A run
     * the setting changes under is unlocked by what it did, so no edge is given back twice.  Not locked: a click must
     * not wait behind a route being thrown.  Switching true to false mid-run can leave one edge held; the interface
     * refuses the change while running.
     */
    public void setAtomicRoutes(boolean atomicRoutes)
    {
        this.atomicRoutes = atomicRoutes;
    }
    
    /**
     * Removes the timetable entry the operator chose, only if the row `index` still holds the entry they were shown
     * (OB-260).  Synchronized on this Layout, which capture appends under.  Returns whether it was removed.
     */
    synchronized public boolean removeTimetableEntry(int index, TimetablePath shown)
    {
        if (shown == null || index < 0 || index >= this.timetable.size() || this.timetable.get(index) != shown) return false;

        this.timetable.remove(index);

        return true;
    }

    /**
     * Empties the timetable, for Clear Timetable; synchronized, as the remove is (OB-260).  Not named clearTimetable,
     * the window's door: the monitor guard reads callers by name.
     */
    synchronized public void emptyTimetable()
    {
        this.setTimetable(new java.util.LinkedList<>());
    }

    /**
     * Replaces the timetable with the one passed
     * Used when loading from JSON
     */
    public void setTimetable(List<TimetablePath> lst)
    {
        this.timetable.clear();
        this.timetable.addAll(lst);

        // Overlapping is the norm; only a staging plan opts out, after calling this
        this.timetableSequential = false;

        // And nothing is on loan: this is the timetable, or the one a plan hands back.
        this.timetableOnLoan = null;
    }

    /**
     * Works out whether every locomotive can be sent back to its home station, and how.  Read-only: nothing is moved or
     * loaded.  The outcome distinguishes "nothing to do", "impossible" and "no plan found".  Meaningful only with the
     * layout at rest, since a train in motion has no position.
     *
     * @return the plan, whose outcome says which of the three cases applies
     */
    public HomeStaging.Plan planReturnToHome()
    {
        HomeStaging staging = HomeStaging.snapshot(this);

        // Debug only: the audit logs every path it rejects, thousands of lines.
        if (this.control.isDebug()) this.control.logf("autolayout.infoStagingAudit", staging.auditAgainstRuntime());

        HomeStaging.Plan plan = staging.plan();

        // Always logged: "nothing happened" is reachable several ways, which look identical from outside.
        this.control.logf(
            "autolayout.infoReturnToHomePlan",
            plan.getOutcome().toString(),
            plan.getMoves().size(),
            this.homeStations.size()
        );

        for (HomeStaging.Move move : plan.getMoves())
        {
            this.control.logf("autolayout.infoReturnToHomeMove", move.toString());
        }

        // A search cut short says so (OB-413).
        if (plan.ranOutOfSearch()) this.control.logf("autolayout.infoReturnToHomeSearchRanOut");

        // AND WHY NOT, for each train it could not bring home (Adam, FR-078: "state the reason why
        // the layout doesn't allow a locomotive to go to its home in the log").
        for (Map.Entry<Locomotive, List<String>> entry : plan.getReasons().entrySet())
        {
            for (String why : entry.getValue())
            {
                this.control.logf("autolayout.infoReturnToHomeWhy", entry.getKey().getName(), why);
            }
        }

        // And each paused train it leaves away from its home (FR-117), which is not a failure.
        for (Locomotive paused : staging.getPausedAwayFromHome())
        {
            this.control.logf("autolayout.infoReturnToHomePaused", paused.getName());
        }

        return plan;
    }

    /**
     * Whether a feedback sensor is reporting occupied right now.  The staging planner needs the real sensor rather than
     * a deduction from who is standing where: in simulation the feedback is pulsed and clears behind a train, so a
     * stationary locomotive does not hold its sensor.
     *
     * @param s88 the sensor address
     * @return true if it is occupied
     */
    public boolean isFeedbackOccupied(String s88)
    {
        return s88 != null && this.control.getFeedbackState(s88);
    }

    /**
     * Whether there is anything to send home at all, answered without planning.
     *
     * Cheap - it reads the occupancy and nothing else.  Ask this before anything a user has to respond
     * to: there is no point confirming that the timetable will be replaced when the run is not going
     * to happen.
     *
     * @return the outcome, or null when only a plan can say more
     */
    public HomeStaging.Outcome triageReturnToHome()
    {
        return triageReturnToHome(null);
    }

    /**
     * The same, and the paused trains standing away from their homes (into `pausedAway`, or null for none), taken from
     * the one snapshot so the outcome and the trains it names cannot differ (OB-355).
     */
    public HomeStaging.Outcome triageReturnToHome(List<Locomotive> pausedAway)
    {
        HomeStaging staging = HomeStaging.snapshot(this);

        if (pausedAway != null) pausedAway.addAll(staging.getPausedAwayFromHome());

        return staging.triage();
    }

    /**
     * Plans the return home and, if one exists, loads it into the timetable ready to execute.
     *
     * <b>This replaces the current timetable.</b>  Save it first if it matters: a captured or hand-built timetable is
     * persisted in the autonomy file, so overwriting it and then saving loses it for good.
     *
     * The moves are emitted in the planner's order with no delay, and that order must not be rearranged:
     * executeTimetable dispatches entry i+1 once entry i has started and holds a move back while the train ahead is
     * still on the path it needs, which turns a sequential plan into as much parallelism as the layout allows.  Capture
     * is not touched: addTimetableEntry keeps the moves out of the timetable while timetableExecuting is set.
     *
     * @return the plan, whether or not it could be loaded - check isPossible()
     */
    public HomeStaging.Plan loadReturnToHomeTimetable()
    {
        HomeStaging.Plan plan = planReturnToHome();

        if (!plan.isPossible()) return plan;

        if (this.isRunning())
        {
            this.control.logf("autolayout.errorCannotEditWhileRunning");
            return new HomeStaging.Plan(HomeStaging.Outcome.LOCOMOTIVES_RUNNING,
                new LinkedList<>(), new LinkedList<>());
        }

        List<TimetablePath> staged = new LinkedList<>();

        for (HomeStaging.Move move : plan.getMoves())
        {
            TimetablePath entry = new TimetablePath(move.getLocomotive(), move.getPath(), 0);

            // No delay: held back only by the path being occupied
            entry.setSecondsToNext(0);

            entry.setReturnHome(true);

            staged.add(entry);
        }

        // The owner's own, for a fold to write while the plan occupies the timetable
        List<TimetablePath> owners = new ArrayList<>(this.timetable);

        this.setTimetable(staged);

        // After setTimetable, which clears it.  The plan assumes nothing else moves, so its moves run one at a time:
        // overlapping, two could contend for an edge the planner never considered.
        this.timetableSequential = true;

        this.timetableOnLoan = owners;

        this.control.logf("autolayout.infoReturnToHomeLoaded", staged.size());

        return plan;
    }
        
    /**
     * Says whether the timetable's entries must run one at a time (each waits for the one before to arrive).
     * setTimetable clears it; the application does not call this; tests use it to set the flag by hand.
     */
    public void setTimetableSequential(boolean sequential)
    {
        this.timetableSequential = sequential;
    }

    /**
     * Whether the loaded timetable must run one train at a time: true only for a staging plan, built on a model in
     * which nothing else moves.
     */
    public boolean isTimetableSequential()
    {
        return this.timetableSequential;
    }

    public boolean isTimetableCapture()
    {
        return timetableCapture;
    }

    public void setTimetableCapture(boolean timetableCapture)
    {
        this.timetableCapture = timetableCapture;
    }
    
    public void setMaxLocInactiveSeconds(int sec) throws Exception
    {
        if (sec < 0)
        {
            throw new IllegalArgumentException(
                I18n.f("autolayout.errorMaxLocInactiveSecondsNegative")
            );
        }
        
        this.maxLocInactiveSeconds = sec;
    }
    
    /**
     * If false, we skip route-related settings
     */
    public boolean isActivateRoutes()
    {
        return activateRoutes;
    }

    /**
     * Route IDs to activate with this layout (those listed are deactivated)
     */
    public List<Integer> getActivateRouteIDs()
    {
        return activateRouteIDs;
    }

    public void setActivateRoutes(boolean activateRoutes)
    {
        this.activateRoutes = activateRoutes;
    }

    public void setActivateRouteIDs(List<Integer> activateRouteIDs)
    {
        // Copied, not adopted: deleteRoute mutates this list, and one caller passes an immutable
        // Collections.singletonList.
        this.activateRouteIDs =
            activateRouteIDs == null ? new LinkedList<>() : new LinkedList<>(activateRouteIDs);
    }
    
    /**
     * Returns a concise string representing a path
     */
    public String pathToString(List<Edge> path)
    {
        List<String> pieces = new ArrayList<>();
        
        for (int i = 0; i < path.size(); i++)
        {
            if (i == 0)
            {
                pieces.add(path.get(i).getStart().getName());
                
                // Single edge only - include end
                if (path.size() == 1)
                {
                    pieces.add(path.get(i).getEnd().getName());
                }
            }
            else
            {
                pieces.add(path.get(i).getEnd().getName());
            }
        }
        
        return "[" + String.join(" -> ", pieces) + "]";
    }
    
    /**
     * Applies a default set of callbacks for the given locomotive.  
     * Will turn on preset functions on departure and disable them on arrival
     */
    public void applyDefaultLocCallbacks(Locomotive l)
    {        
        l.setCallback(Layout.CB_ROUTE_START, (lc) -> 
        {
            // Optionally skip turning on the functions.  Asked, not built: this runs on the train's thread, after
            // Unload too, and asking for the railway would build an empty one.
            Layout layout = lc.getModel().getAutoLayoutIfLoaded();
            
            if (layout != null && layout.isTurnOnFunctionsOnDeparture())
            {
                lc.applyPreferredFunctions().delay(minDelay, maxDelay);
            }
            
            if (lc.hasDepartureFunc())
            {
                lc.toggleF(lc.getDepartureFunc()).delay(minDelay, maxDelay);
            }
        });
        
        // Always set callback in case of future edits
        l.setCallback(Layout.CB_PRE_ARRIVAL, (lc) -> 
        {
            if (lc.hasArrivalFunc())
            {
                lc.toggleF(lc.getArrivalFunc());
            }
        }); 

        l.setCallback(Layout.CB_ROUTE_END, (lc) ->
        {
            // Optionally disable the arrival functions.  Asked, not built, as above
            Layout layout = lc.getModel().getAutoLayoutIfLoaded();
            
            if (layout != null && layout.isTurnOffFunctionsOnArrival())
            {
                lc.delay(minDelay, maxDelay).functionsOff().delay(minDelay, maxDelay);
            }
            else
            {
                lc.delay(minDelay, maxDelay);
            }
        });
    }
    
    /**
     * Returns the layout configuration as a JSON string
     * @throws java.lang.IllegalAccessException 
     * @throws java.lang.NoSuchFieldException 
     */
    synchronized public String toJSON() throws IllegalArgumentException, IllegalAccessException, NoSuchFieldException
    {
        return toJSON(Collections.<Locomotive, Point>emptyMap());
    }

    /**
     * The same, with each train under way written on the one point it is kept at (getLastPointsReached), since a
     * configuration refuses a train in several places.  Synchronized.  `keptAt` is empty for a railway at rest.
     */
    synchronized public String toJSON(Map<Locomotive, Point> keptAt) throws IllegalArgumentException,
        IllegalAccessException, NoSuchFieldException
    {        
        return LayoutFile.toJSON(this, keptAt);
    }
    
    /**
     * The key a configuration lists its paused trains under (FR-117), by name: written by `toJSON`, read by `fromJSON`,
     * and kept by the setup with the rest of a configuration's settings.
     */
    public static final String PAUSED_LOCOMOTIVES = "pausedLocomotives";

    /**
     * Parses TrainControl's autonomous operation configuration file
     */
    public static Layout fromJSON(String config, ViewListener control)
    {           
        return LayoutFile.fromJSON(config, control);
    }

    public int getMaxActiveTrains()
    {
        return maxActiveTrains;
    }

    public void setMaxActiveTrains(int maxActiveTrains)
    {
        if (maxActiveTrains >= 0)
        {
            this.maxActiveTrains = maxActiveTrains;
        }
    }
    
    public static String getLastError()
    {
        return Layout.lastError;
    }
}